package click.alchemist.cook.service.webdav

data class WebDavConfig(
	val baseUrl: String,
	val username: String,
	val password: String
)

data class WebDavResource(
	val path: String,
	val isCollection: Boolean,
	val etag: String?,
	val lastModified: Long?,
	val contentLength: Long?
)

/**
 * One entry of a `sync-collection` REPORT response (RFC 6578): either a resource that's new/changed
 * since the sync-token this REPORT was issued against, or one that's been removed. Unlike a PROPFIND
 * response, a removed entry carries no properties — the server has nothing left to describe — so
 * there's no [WebDavResource] (and in particular no way to know whether it used to be a collection)
 * for that case, only the [path] that's gone.
 */
sealed class WebDavSyncChange {
	data class Changed(val resource: WebDavResource) : WebDavSyncChange()
	data class Removed(val path: String) : WebDavSyncChange()
}

/**
 * The result of a `sync-collection` REPORT: everything that changed since [WebDavClient.syncCollection]
 * was last called with the sync-token this result superseded (or everything currently there, if that
 * token was empty/absent — the "initial sync" case), plus the new token to persist and pass next time.
 */
data class WebDavSyncCollectionResult(val changes: List<WebDavSyncChange>, val syncToken: String)

class WebDavException(message: String, val statusCode: Int? = null, cause: Throwable? = null) :
	Exception(message, cause)
