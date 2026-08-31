package click.alchemist.cook.service.store.index

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert

/**
 * Bookkeeping for [click.alchemist.cook.service.store.SyncEngine]: the remote ETag/mtime a given
 * local file was last synced against, so a future PROPFIND diff can tell "changed since last sync"
 * apart from "changed on both sides" (a conflict). Never itself synced to the WebDAV server.
 *
 * A row with [isDirectory] set is a different thing entirely: not a synced file, but the last-seen
 * state of a *folder* itself, used only by [click.alchemist.cook.service.store.SyncEngine.walkSync]'s
 * directory short-circuit (gated by [click.alchemist.cook.service.store.LibraryConnection.skipUnchangedFolders])
 * to decide whether that folder needs listing at all. [remoteEtag]/[remoteLastModified] there are the
 * *folder's own* reported values (not any child's); [localMtime] is unused (always 0); and
 * [hasSubdirectories] records whether the folder was last seen to contain a subfolder of its own — a
 * folder's own last-modified only reliably reflects a *direct* child changing on a typical
 * filesystem-backed WebDAV server, not something several levels further down, so only a folder that's
 * never been seen to contain a subfolder is trusted this way. File rows and directory rows share this
 * table (rather than two) because they're both "what did the remote side last look like", loaded and
 * upserted together in the same sync pass — see [loadAllFiles]/[loadAllDirectories] for querying just
 * one kind, which every caller wants: mixing the two together, as a plain "everything" query would,
 * risks treating a folder's own row as if it were a file's (see [click.alchemist.cook.service.store.SyncEngine]).
 */
@Entity(tableName = "sync_file_state", primaryKeys = ["libraryId", "path"])
data class SyncFileStateEntity(
	val libraryId: String,
	val path: String,
	val remoteEtag: String?,
	val remoteLastModified: Long?,
	val localMtime: Long,
	val isDirectory: Boolean,
	val hasSubdirectories: Boolean = false
)

@Dao
interface SyncFileStateDao {
	@Query("SELECT * FROM sync_file_state WHERE libraryId = :libraryId AND isDirectory = 0")
	suspend fun loadAllFiles(libraryId: String): List<SyncFileStateEntity>

	@Query("SELECT * FROM sync_file_state WHERE libraryId = :libraryId AND isDirectory = 1")
	suspend fun loadAllDirectories(libraryId: String): List<SyncFileStateEntity>

	@Query("SELECT * FROM sync_file_state WHERE libraryId = :libraryId AND path = :path LIMIT 1")
	suspend fun load(libraryId: String, path: String): SyncFileStateEntity?

	@Upsert
	suspend fun upsert(entity: SyncFileStateEntity)

	@Query("DELETE FROM sync_file_state WHERE libraryId = :libraryId AND path = :path")
	suspend fun delete(libraryId: String, path: String)
}
