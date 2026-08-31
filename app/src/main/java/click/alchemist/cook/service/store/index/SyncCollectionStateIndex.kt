package click.alchemist.cook.service.store.index

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Query
import androidx.room.Upsert

/**
 * Per-library bookkeeping for [click.alchemist.cook.service.store.SyncEngine]'s `sync-collection`
 * REPORT support (RFC 6578, see [click.alchemist.cook.service.webdav.WebDavClient.syncCollection]):
 * [syncToken] is what to pass on the next REPORT to get just the delta since, and [supported] records
 * whether the server answered a REPORT at all the last time one was tried, so an unsupported server
 * isn't re-probed with a doomed REPORT on every single sync — a plain PROPFIND walk is used instead
 * (see [click.alchemist.cook.service.store.SyncEngine.tryReportSync]).
 *
 * Row absent = never tried. Cleared (not just token-nulled) when a token is rejected as expired (410
 * Gone) so the next sync re-probes from scratch — the same server that expired one token might still
 * support the mechanism, just not resume from that particular point.
 *
 * Like [SyncFileStateEntity], this is a rebuildable cache of remote-derived state, not a source of
 * truth, and isn't itself synced anywhere.
 */
@Entity(tableName = "sync_collection_state", primaryKeys = ["libraryId"])
data class SyncCollectionStateEntity(
	val libraryId: String,
	val syncToken: String?,
	val supported: Boolean
)

@Dao
interface SyncCollectionStateDao {
	@Query("SELECT * FROM sync_collection_state WHERE libraryId = :libraryId LIMIT 1")
	suspend fun load(libraryId: String): SyncCollectionStateEntity?

	@Upsert
	suspend fun upsert(entity: SyncCollectionStateEntity)

	@Query("DELETE FROM sync_collection_state WHERE libraryId = :libraryId")
	suspend fun delete(libraryId: String)
}
