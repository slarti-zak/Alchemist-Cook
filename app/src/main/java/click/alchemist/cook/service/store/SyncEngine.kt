package click.alchemist.cook.service.store

import click.alchemist.cook.logDebug
import click.alchemist.cook.logError
import click.alchemist.cook.service.store.index.AppDatabase
import click.alchemist.cook.service.store.index.SyncCollectionStateEntity
import click.alchemist.cook.service.store.index.SyncFileStateEntity
import click.alchemist.cook.service.webdav.WebDavClient
import click.alchemist.cook.service.webdav.WebDavException
import click.alchemist.cook.service.webdav.WebDavResource
import click.alchemist.cook.service.webdav.WebDavSyncChange
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.ConcurrentHashMap

sealed class SyncStatus {
	data object Idle : SyncStatus()
	data object Syncing : SyncStatus()
	data class Error(val message: String) : SyncStatus()
}

/**
 * Reconciles each library with its remote/canonical storage. For a [LibraryConnection.WebDav]/
 * [LibraryConnection.Nextcloud] library that means [privateMirror] against the WebDAV server: pulls
 * new/changed remote files, pushes new/changed local files, propagates deletions, and keeps both
 * sides of a conflicting change by writing the losing version to a sibling `*.conflict-<timestamp>`
 * file rather than discarding it. WebDAV has no push notifications, so this is invoked
 * periodically/on write/on resume rather than running continuously (see `WebDavSyncWork`). A
 * full-library reconcile prefers [tryReportSync] (one request for "what changed") over [walkSync]
 * (one PROPFIND per folder), falling back to the latter when the server doesn't support it; either
 * way the actual pull/push/conflict decision per file goes through the same [reconcile].
 *
 * For a [LibraryConnection.LocalFolder] library there's no remote to pull/push against — [safMirror]
 * *is* the canonical storage, already kept current by direct writes (see [WebDavService]) — so this
 * only has to notice edits made to that folder from *outside* the app (another app, a sync client)
 * and reindex accordingly; there's no conflict case, since there's only ever one copy of the data.
 */
class SyncEngine(
	private val privateMirror: LocalMirror,
	private val safMirror: LocalMirror,
	private val database: AppDatabase,
	private val indexer: FileIndexer,
	private val clientFactory: (LibraryConfig) -> WebDavClient = { WebDavClient(requireNotNull(it.connection.webDavConfig)) },
	/**
	 * Upper bound on concurrent network round trips, both across libraries in [syncAll] and across
	 * files/folders within a single library's [reconcileAll] — the two places sync work is naturally
	 * parallel (different libraries, and different recipes/shopping lists within one library, share no
	 * mutable state). Kept modest rather than unbounded: a shared Nextcloud instance can rate-limit or
	 * lock-contend under a flood of simultaneous requests, so this trades some throughput for being a
	 * polite client.
	 */
	private val parallelism: Int = DEFAULT_PARALLELISM
) {
	private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
	val status: StateFlow<SyncStatus> = _status.asStateFlow()

	/**
	 * "Sync now", app-resume, the once-a-minute foreground loop, and the periodic WorkManager job can
	 * all reach [sync]/[syncAll] independently, with no guarantee any two are mutually exclusive in
	 * time. Without a lock here, two of them racing the same library would both read the same
	 * knownState/local files and could interleave pulls/pushes/deletes against it. One [Mutex] per
	 * library (not a single global one) so unrelated libraries still sync concurrently.
	 */
	private val libraryLocks = ConcurrentHashMap<String, Mutex>()

	private fun lockFor(libraryId: String): Mutex = libraryLocks.getOrPut(libraryId) { Mutex() }

	/**
	 * Syncs every library, never throwing. Returns true iff all of them synced without error.
	 *
	 * Libraries are independent — each takes its own [lockFor] lock and touches its own slice of
	 * [database]/mirrors — so they're synced concurrently, up to [parallelism] at a time, rather than
	 * one after another. If more than one library fails, [SyncStatus.Error] surfaces whichever comes
	 * last in [libraries], same as the old sequential loop did; it's a status hint, not an aggregate.
	 */
	suspend fun syncAll(libraries: List<LibraryConfig>): Boolean = coroutineScope {
		_status.value = SyncStatus.Syncing
		val semaphore = Semaphore(parallelism)
		val error = libraries
			.map { library -> async { semaphore.withPermit { syncLibrary(library, scope = null) } } }
			.awaitAll()
			.lastOrNull { it != null }
		_status.value = if (error == null) SyncStatus.Idle else SyncStatus.Error(error)
		error == null
	}

	/**
	 * Syncs a single library, never throwing — a failure surfaces via [status], not an exception.
	 *
	 * [scope], when given, is a file or folder path (e.g. a single recipe's or shopping list's
	 * folder) that limits the reconcile to that subtree instead of walking the whole library — the
	 * normal case, since a single edit only ever touches one entity's files. Pass null (the default)
	 * for a full-library reconcile — "Sync now", the periodic background job, and anything else that
	 * needs to pick up out-of-band remote changes anywhere in the tree.
	 */
	suspend fun sync(library: LibraryConfig, scope: String? = null) {
		_status.value = SyncStatus.Syncing
		val error = syncLibrary(library, scope)
		_status.value = if (error == null) SyncStatus.Idle else SyncStatus.Error(error)
	}

	/** Returns an error message on failure, or null on success. Callers rely on this never throwing. */
	private suspend fun syncLibrary(library: LibraryConfig, scope: String?): String? = when (library.connection) {
		is LibraryConnection.WebDav, is LibraryConnection.Nextcloud -> syncWebDavLibrary(library, scope)
		// A local-folder library is already fully local — there's no remote round trip to scope down,
		// so a "single entity" sync request just does the (cheap, network-free) full rescan.
		is LibraryConnection.LocalFolder -> rescanLocalFolderLibrary(library)
	}

	/**
	 * Serialized per-library via [lockFor]: a second call for the same library blocks until the first
	 * finishes instead of running concurrently against it (see [libraryLocks]).
	 *
	 * For a full-library sync ([scope] null), tries [tryReportSync] first — an RFC 6578
	 * `sync-collection` REPORT, one request for "everything that changed" instead of a PROPFIND per
	 * folder — falling back to [walkSync] when the server doesn't support it (or hasn't been confirmed
	 * to). A scoped sync always uses [walkSync] directly: it's already as narrow as a single entity's
	 * own folder, so there's no tree-walk to shortcut, and a `sync-collection` token is only valid
	 * against the specific collection URL it was issued for — reusing the whole-library one for an
	 * arbitrary sub-scope isn't something the mechanism supports.
	 */
	private suspend fun syncWebDavLibrary(library: LibraryConfig, scope: String?): String? = lockFor(library.id).withLock {
		try {
			val client = clientFactory(library)
			deletePendingFolders(library, client)
			if (scope != null || !tryReportSync(library, client)) {
				walkSync(library, client, scope)
			}
			null
		} catch (e: Exception) {
			logError(TAG, "Sync failed for library ${library.id}", e)
			e.message ?: "Sync failed"
		}
	}

	/**
	 * Attempts a full sync via `sync-collection` REPORT (see [WebDavClient.syncCollection]). Returns
	 * false — meaning the caller should fall back to [walkSync] — when the server doesn't support this
	 * REPORT at all (remembered via `syncCollectionStateDao` so an unsupported server isn't re-probed
	 * with a doomed request on every single sync) or when the stored sync-token was rejected as
	 * expired (410 Gone, RFC 6578 §3.10), which clears it so the next attempt re-establishes one from
	 * scratch rather than retrying forever with a token the server has already discarded.
	 *
	 * A genuine transport failure (network error, a non-410 server error) is deliberately *not* caught
	 * here: there's no reason to believe [walkSync] would fare any better against the same failure, so
	 * it propagates straight to [syncWebDavLibrary]'s catch instead of masking a real error as "fall
	 * back and try again".
	 */
	private suspend fun tryReportSync(library: LibraryConfig, client: WebDavClient): Boolean {
		val state = database.syncCollectionStateDao().load(library.id)
		if (state?.supported == false) return false

		val result = try {
			client.syncCollection("", state?.syncToken)
		} catch (e: WebDavException) {
			if (e.statusCode != 410) throw e
			logDebug(TAG, "Sync-collection token expired for library ${library.id}, resetting")
			database.syncCollectionStateDao().delete(library.id)
			return false
		}

		if (result == null) {
			database.syncCollectionStateDao().upsert(SyncCollectionStateEntity(library.id, syncToken = null, supported = false))
			return false
		}

		val error = applyReportChanges(library, client, result.changes)
		database.syncCollectionStateDao().upsert(SyncCollectionStateEntity(library.id, result.syncToken, supported = true))
		if (error != null) throw Exception(error)
		return true
	}

	/**
	 * Reconciles the delta a `sync-collection` REPORT returned. Unlike [walkSync]'s full listing, this
	 * is deliberately partial — a path the server didn't mention is, by the REPORT's own contract,
	 * unchanged remotely since the token it was issued against, not gone (see [backfillTrustedState]).
	 * A local-only change (a write that hasn't reached the server yet) is still caught independently,
	 * the same way [walkSync] catches one: by comparing the local mirror's own listing/mtimes against
	 * last-known state, regardless of what the remote delta does or doesn't mention.
	 *
	 * Returns the last error message encountered, or null if every path reconciled cleanly — see
	 * [reconcileAll] for why one path's failure (e.g. a locked file) doesn't stop the rest from being
	 * processed.
	 */
	private suspend fun applyReportChanges(library: LibraryConfig, client: WebDavClient, changes: List<WebDavSyncChange>): String? {
		val changedFiles = changes.filterIsInstance<WebDavSyncChange.Changed>().map { it.resource }
			.filterNot { it.isCollection }
			.filter { EntityPaths.isSynced(it.path) }
			.associateBy { it.path }
		// A removed member's own href carries no properties (there's nothing left to describe), so
		// unlike a normal listing there's no resourcetype to filter a stray removed folder out by —
		// harmless here, since a folder's bare path never matches a file path we actually track.
		val removedPaths = changes.filterIsInstance<WebDavSyncChange.Removed>().map { it.path }
			.filter { EntityPaths.isSynced(it) }
			.toSet()

		val localPaths = privateMirror.listFiles(library.id).filter { EntityPaths.isSynced(it) }.toSet()
		val knownFiles = database.syncFileStateDao().loadAllFiles(library.id).associateBy { it.path }

		val effectiveRemote = backfillTrustedState(changedFiles, knownFiles) { it !in removedPaths }

		val targetPaths = (effectiveRemote.keys + localPaths + removedPaths).sortedBy(::syncPriority)
		return reconcileAll(library, client, targetPaths, effectiveRemote, localPaths, knownFiles)
	}

	/**
	 * Full or [scope]d reconcile by walking the tree with PROPFIND, one directory at a time — the
	 * fallback for whatever [tryReportSync] can't handle (an unsupported server, or any scoped sync).
	 *
	 * When [LibraryConnection.skipUnchangedFolders] is on (the default), a directory whose own
	 * reported `getetag`/`getlastmodified` matches what's stored for it from last time *and* that's
	 * never been seen to contain a subdirectory of its own is trusted unchanged without listing it —
	 * see [isDirectoryUnchanged]. The subdirectory condition matters: a directory's own last-modified
	 * reliably reflects a *direct* entry changing (a file added, removed, or replaced right under it)
	 * on a typical filesystem-backed WebDAV server, but says nothing about a change further down
	 * bubbling up to it — so this only ever trusts a directory empirically known to have nothing
	 * further down to bubble up from. Whether a directory has subdirectories is (re-)learned every
	 * time it's actually listed and remembered for next time via [SyncFileStateEntity.hasSubdirectories].
	 */
	private suspend fun walkSync(library: LibraryConfig, client: WebDavClient, scope: String?) {
		val skipUnchangedFolders = library.connection.skipUnchangedFolders
		val knownFiles = database.syncFileStateDao().loadAllFiles(library.id)
			.filter { inScope(it.path, scope) }.associateBy { it.path }
		val knownDirs = database.syncFileStateDao().loadAllDirectories(library.id)
			.filter { inScope(it.path, scope) }.associateBy { it.path }

		val remoteFiles = mutableMapOf<String, WebDavResource>()
		val skippedFolders = mutableListOf<String>()
		val visitedDirs = mutableMapOf<String, SyncFileStateEntity>()

		// Each queue entry carries the folder's own resource (etag/lastModified) as reported by its
		// *parent's* listing, since that's the only place a folder's own properties ever show up — a
		// PROPFIND of the folder itself lists its children, not itself. The root has none of its own.
		val queue = ArrayDeque<Pair<String, WebDavResource?>>().apply { add(scope.orEmpty() to null) }
		while (queue.isNotEmpty()) {
			val (current, ownResource) = queue.removeFirst()
			val children = client.propfind(current, depth = 1)
			val hasSubdirectories = children.any { it.isCollection }

			if (ownResource != null) {
				visitedDirs[current] = SyncFileStateEntity(
					library.id, current, ownResource.etag, ownResource.lastModified,
					localMtime = 0, isDirectory = true, hasSubdirectories = hasSubdirectories
				)
			}

			for (child in children) {
				if (child.isCollection) {
					val known = knownDirs[child.path]
					val trustedUnchanged = skipUnchangedFolders && known != null && !known.hasSubdirectories &&
						isDirectoryUnchanged(known, child)
					if (trustedUnchanged) skippedFolders += child.path else queue.add(child.path to child)
				} else if (EntityPaths.isSynced(child.path)) {
					remoteFiles[child.path] = child
				}
			}
		}

		val localPaths = privateMirror.listFiles(library.id).filter { EntityPaths.isSynced(it) }
			.filter { inScope(it, scope) }.toSet()

		val effectiveRemote = backfillTrustedState(remoteFiles, knownFiles) { path ->
			skippedFolders.any { path.startsWith("$it/") }
		}

		val allPaths = (effectiveRemote.keys + localPaths + knownFiles.keys).sortedBy(::syncPriority)
		val error = reconcileAll(library, client, allPaths, effectiveRemote, localPaths, knownFiles)

		// Only remembered once the reconcile above has actually run against everything this walk
		// observed: recording "this folder's up to date" any earlier would let a sync that fails
		// partway through leave a folder wrongly marked current for next time, before its contents —
		// possibly including real changes this very walk found — were ever actually reconciled.
		for (dirState in visitedDirs.values) {
			database.syncFileStateDao().upsert(dirState)
		}

		if (error != null) throw Exception(error)
	}

	/**
	 * Runs [reconcile] against every one of [paths], isolating each from the others: one path's
	 * failure (a locked file, a transient network error) is logged and remembered, but doesn't stop
	 * the remaining paths from being reconciled — a shared library's shopping list stuck behind a
	 * server-side lock on one file used to abort the *entire* sync for that library, leaving every
	 * recipe and other list that happened to sort after it in [syncPriority] order never pulled down
	 * that pass. Returns the last error message seen, or null if every path succeeded, so the caller
	 * can still surface/report a failed sync without having sacrificed the rest of it to do so.
	 *
	 * Different paths (a recipe's files, a shopping list's files, an unrelated image) share no mutable
	 * state with each other — only their own row in [database]'s sync-state tables — so they're
	 * reconciled concurrently, up to [parallelism] at a time, instead of one at a time. [syncPriority]'s
	 * ordering of [paths] still determines *submission* order (shopping lists still start first), but
	 * with more than one worker it's no longer a strict "every shopping list finishes before the first
	 * recipe starts" guarantee.
	 */
	private suspend fun reconcileAll(
		library: LibraryConfig,
		client: WebDavClient,
		paths: Collection<String>,
		remote: Map<String, WebDavResource>,
		localPaths: Set<String>,
		known: Map<String, SyncFileStateEntity>
	): String? = coroutineScope {
		val semaphore = Semaphore(parallelism)
		paths.map { path ->
			async {
				semaphore.withPermit {
					try {
						reconcile(library, client, path, remote[path], localPaths.contains(path), known[path])
						null
					} catch (e: Exception) {
						logError(TAG, "Reconcile failed for $path in library ${library.id}", e)
						e.message ?: "Sync failed"
					}
				}
			}
		}.awaitAll().lastOrNull { it != null }
	}

	/** See [walkSync]'s directory short-circuit. Etag preferred when either side has one — exact and
	 * content-derived where a server sends one for collections (Nextcloud does); last-modified is the
	 * portable fallback for a plain WebDAV server that doesn't. */
	private fun isDirectoryUnchanged(known: SyncFileStateEntity, current: WebDavResource): Boolean =
		if (current.etag != null || known.remoteEtag != null) current.etag == known.remoteEtag
		else current.lastModified != null && current.lastModified == known.remoteLastModified

	/**
	 * Fills in the remote side of the diff for any [knownState] path a (deliberately partial) listing
	 * didn't cover — a `sync-collection` delta that said nothing about it, or a directory the
	 * short-circuit above skipped listing — by trusting the last-known remote state for it rather than
	 * treating the gap as a deletion, which is what an absent entry means for a genuinely complete
	 * listing. [trustUnchanged] decides which gaps qualify; anything it rejects (e.g. a `sync-collection`
	 * removal) stays absent, so [reconcile] still sees it as gone.
	 */
	private fun backfillTrustedState(
		listed: Map<String, WebDavResource>,
		knownState: Map<String, SyncFileStateEntity>,
		trustUnchanged: (String) -> Boolean
	): Map<String, WebDavResource> {
		val backfilled = listed.toMutableMap()
		for ((path, known) in knownState) {
			if (path !in backfilled && trustUnchanged(path)) {
				backfilled[path] = WebDavResource(
					path = path, isCollection = false, etag = known.remoteEtag, lastModified = known.remoteLastModified, contentLength = null
				)
			}
		}
		return backfilled
	}

	/**
	 * Whether [path] falls under [scope] (null meaning "everything"). Checked against the full path
	 * segment, not a raw [String.startsWith] — otherwise folder `recipes/curry-ab1234567d` would wrongly
	 * swallow an unrelated sibling like `recipes/curry-ab1234567d-deluxe-<id>` just because its name
	 * happens to start with the same characters.
	 */
	private fun inScope(path: String, scope: String?): Boolean =
		scope == null || path == scope || path.startsWith("$scope/")

	/**
	 * Reconciliation order within a sync: shopping lists first, since they're the thing most likely
	 * to be acted on *right now* (e.g. still standing in the aisle) — recipes and everything else
	 * follow. This only reorders which pull/push happens first once the remote side of the diff is
	 * already known; it doesn't reduce round trips, it just gets the higher-priority data across
	 * before a slow or interrupted sync gets to the rest. A no-op for a single-entity scoped sync,
	 * where the reconcile set only ever contains one entity's own files anyway.
	 */
	private fun syncPriority(path: String): Int = if (path.startsWith("${EntityPaths.SHOPPING_LISTS_DIR}/")) 0 else 1

	/**
	 * A SAF folder can change from outside the app, so this walks it and reindexes anything whose
	 * mtime has moved since the last known state (or that's new/gone). There's no push/pull here —
	 * [safMirror] is already the canonical copy, kept current by direct writes elsewhere.
	 */
	private suspend fun rescanLocalFolderLibrary(library: LibraryConfig): String? = lockFor(library.id).withLock {
		try {
			val currentPaths = safMirror.listFiles(library.id).filter { EntityPaths.isSynced(it) }
			val currentMtimes = currentPaths.associateWith { safMirror.mtime(library.id, it) }.filterValues { it != null }.mapValues { it.value!! }
			val knownMtimes = database.syncFileStateDao().loadAllFiles(library.id).associate { it.path to it.localMtime }

			for (change in LocalFolderDiff.diff(currentMtimes, knownMtimes).sortedBy { syncPriority(it.path) }) {
				when (change) {
					is LocalFolderChange.Remove -> {
						indexer.onFileRemoved(library.id, change.path)
						database.syncFileStateDao().delete(library.id, change.path)
					}

					is LocalFolderChange.Reindex -> {
						val bytes = safMirror.read(library.id, change.path) ?: continue
						indexer.onFileChanged(library.id, change.path, bytes)
						database.syncFileStateDao().upsert(
							SyncFileStateEntity(library.id, change.path, remoteEtag = null, remoteLastModified = null, localMtime = change.mtime, isDirectory = false)
						)
					}
				}
			}
			null
		} catch (e: Exception) {
			logError(TAG, "Local folder rescan failed for library ${library.id}", e)
			e.message ?: "Sync failed"
		}
	}

	/**
	 * Removes collections [WebDavService.removeFolder][click.alchemist.cook.service.store.WebDavService]
	 * already dropped locally (a delete, or the stale side of a rename) — [reconcile] below only ever
	 * diffs individual files, so without this the now-empty directory would stay on the server forever.
	 * Run before the per-file diff so it doesn't waste round trips reconciling files about to vanish
	 * anyway. A failed delete is logged and left pending, retried on the next sync, rather than failing
	 * the whole library sync over one stale folder. Local-folder libraries never queue these — see
	 * [WebDavService.removeFolder], which deletes them synchronously instead.
	 */
	private suspend fun deletePendingFolders(library: LibraryConfig, client: WebDavClient) {
		for (pending in database.pendingFolderDeletionDao().loadAll(library.id)) {
			try {
				client.delete(pending.path)
				database.pendingFolderDeletionDao().delete(library.id, pending.path)
			} catch (e: Exception) {
				logError(TAG, "Could not delete remote folder ${pending.path}", e)
			}
		}
	}

	private suspend fun reconcile(
		library: LibraryConfig,
		client: WebDavClient,
		path: String,
		remote: WebDavResource?,
		localExists: Boolean,
		known: SyncFileStateEntity?
	) {
		val remoteChanged = remote != null && remote.etag != known?.remoteEtag
		val localMtime = if (localExists) privateMirror.mtime(library.id, path) else null
		val localChanged = localExists && localMtime != known?.localMtime

		logDebug(TAG, "reconcile $path: remote=${remote != null} local=$localExists remoteChanged=$remoteChanged localChanged=$localChanged")

		when {
			remote == null && !localExists ->
				known?.let { database.syncFileStateDao().delete(library.id, path) }

			// Deleted remotely, untouched locally since the last sync -> follow the deletion.
			remote == null && localExists && !localChanged -> {
				privateMirror.delete(library.id, path)
				indexer.onFileRemoved(library.id, path)
				database.syncFileStateDao().delete(library.id, path)
			}

			// Deleted remotely but edited locally since -> local edit wins, re-push it.
			remote == null && localExists && localChanged -> push(library, client, path)

			// Brand new remote file we've never seen -> pull.
			remote != null && !localExists && known == null -> pull(library, client, path, remote)

			// We knew about it before and it's gone locally now -> it was deleted locally, propagate.
			remote != null && !localExists && known != null -> {
				client.delete(path)
				indexer.onFileRemoved(library.id, path)
				database.syncFileStateDao().delete(library.id, path)
			}

			remote != null && localExists && !remoteChanged && !localChanged -> Unit // Nothing to do.
			remote != null && localExists && remoteChanged && !localChanged -> pull(library, client, path, remote)
			remote != null && localExists && !remoteChanged && localChanged -> push(library, client, path)
			remote != null && localExists && remoteChanged && localChanged -> resolveConflict(library, client, path)
		}
	}

	private suspend fun pull(library: LibraryConfig, client: WebDavClient, path: String, remote: WebDavResource) {
		val bytes = client.get(path)
		privateMirror.write(library.id, path, bytes)
		rememberState(library, path, remote.etag, remote.lastModified)
		indexer.onFileChanged(library.id, path, bytes)
	}

	private suspend fun push(library: LibraryConfig, client: WebDavClient, path: String) {
		val bytes = privateMirror.read(library.id, path) ?: return
		parentPath(path).takeIf { it.isNotBlank() }?.let { client.mkcolRecursive(it) }
		client.put(path, bytes, contentTypeFor(path))
		val remote = client.propfind(parentPath(path), depth = 1).firstOrNull { it.path == path }
		rememberState(library, path, remote?.etag, remote?.lastModified)
		indexer.onFileChanged(library.id, path, bytes)
	}

	private suspend fun resolveConflict(library: LibraryConfig, client: WebDavClient, path: String) {
		val remoteBytes = client.get(path)
		val conflictPath = conflictPathFor(path)

		privateMirror.write(library.id, conflictPath, remoteBytes)
		parentPath(conflictPath).takeIf { it.isNotBlank() }?.let { client.mkcolRecursive(it) }
		client.put(conflictPath, remoteBytes, contentTypeFor(conflictPath))
		val conflictRemote = client.propfind(parentPath(conflictPath), depth = 1).firstOrNull { it.path == conflictPath }
		rememberState(library, conflictPath, conflictRemote?.etag, conflictRemote?.lastModified)
		indexer.onFileChanged(library.id, conflictPath, remoteBytes)

		// The local edit stays canonical at `path`; push it so the remote catches up.
		push(library, client, path)
	}

	private suspend fun rememberState(library: LibraryConfig, path: String, remoteEtag: String?, remoteLastModified: Long?) {
		val localMtime = privateMirror.mtime(library.id, path) ?: System.currentTimeMillis()
		database.syncFileStateDao().upsert(
			SyncFileStateEntity(library.id, path, remoteEtag, remoteLastModified, localMtime, isDirectory = false)
		)
	}

	private fun conflictPathFor(path: String): String {
		val timestamp = System.currentTimeMillis()
		val dot = path.lastIndexOf('.')
		val slash = path.lastIndexOf('/')
		return if (dot > slash) "${path.substring(0, dot)}.conflict-$timestamp${path.substring(dot)}"
		else "$path.conflict-$timestamp"
	}

	private fun parentPath(path: String): String = path.substringBeforeLast('/', missingDelimiterValue = "")

	private fun contentTypeFor(path: String): String = when {
		path.endsWith(".md") -> "text/markdown"
		path.endsWith(".yaml") || path.endsWith(".yml") -> "application/yaml"
		path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
		path.endsWith(".png") -> "image/png"
		else -> "application/octet-stream"
	}

	companion object {
		private const val TAG = "SyncEngine"

		/** See [parallelism]. */
		private const val DEFAULT_PARALLELISM = 4
	}
}
