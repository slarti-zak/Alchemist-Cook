package click.alchemist.cook.service.webdav

import click.alchemist.cook.USER_AGENT
import click.alchemist.cook.logDebug
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.util.concurrent.TimeUnit

/**
 * Minimal WebDAV client covering the operations a folder/file sync engine needs:
 * listing a directory (PROPFIND), reading/writing files (GET/PUT), removing entries
 * (DELETE) and creating directories (MKCOL). Paths are always relative to [WebDavConfig.baseUrl]
 * and use forward slashes, without a leading slash (e.g. "recipes/pasta/recipe.md").
 */
class WebDavClient(
	private val config: WebDavConfig,
	private val httpClient: OkHttpClient = defaultHttpClient
) {
	private val baseUrl = config.baseUrl.trimEnd('/').toHttpUrl()
	private val basePath = baseUrl.encodedPath
	private val authHeader = Credentials.basic(config.username, config.password)

	suspend fun propfind(path: String, depth: Int = 1): List<WebDavResource> = withContext(Dispatchers.IO) {
		val request = requestBuilder(path)
			.method("PROPFIND", WebDavMultistatus.PROPFIND_BODY.toRequestBody("application/xml".toMediaType()))
			.header("Depth", depth.toString())
			.build()

		execute(request) { response ->
			if (response.code == 404) return@execute emptyList()
			requireSuccess(response, "PROPFIND $path")
			WebDavMultistatus.parse(response.body.bytes(), path, basePath)
		}
	}

	/**
	 * `sync-collection` REPORT (RFC 6578): everything under [path] that changed since [syncToken] was
	 * issued (or, for a blank/null [syncToken], everything currently there — an "initial sync"), in one
	 * request instead of walking the tree folder by folder. Returns null, rather than throwing, when
	 * the server doesn't support this REPORT type at all — callers fall back to walking the tree with
	 * [propfind] instead (see [click.alchemist.cook.service.store.SyncEngine.walkSync]). A rejected/
	 * expired [syncToken] (410 Gone, RFC 6578 §3.10) is different from "unsupported" and surfaces as a
	 * [WebDavException] instead, so a caller can tell "give up on sync-collection" apart from "this
	 * token needs to be dropped and reissued".
	 */
	suspend fun syncCollection(path: String, syncToken: String?): WebDavSyncCollectionResult? = withContext(Dispatchers.IO) {
		val request = requestBuilder(path)
			.method("REPORT", WebDavMultistatus.syncCollectionBody(syncToken.orEmpty()).toRequestBody("application/xml".toMediaType()))
			.build()

		execute(request) { response ->
			if (response.code in UNSUPPORTED_REPORT_CODES) return@execute null
			requireSuccess(response, "REPORT (sync-collection) $path")
			WebDavMultistatus.parseSyncCollection(response.body.bytes(), basePath)
		}
	}

	suspend fun exists(path: String): Boolean = withContext(Dispatchers.IO) {
		val request = requestBuilder(path)
			.method("PROPFIND", WebDavMultistatus.PROPFIND_BODY.toRequestBody("application/xml".toMediaType()))
			.header("Depth", "0")
			.build()

		execute(request) { response -> response.code != 404 }
	}

	suspend fun get(path: String): ByteArray = withContext(Dispatchers.IO) {
		val request = requestBuilder(path).get().build()
		execute(request) { response ->
			requireSuccess(response, "GET $path")
			response.body.bytes()
		}
	}

	suspend fun put(path: String, content: ByteArray, contentType: String = "application/octet-stream") =
		withContext(Dispatchers.IO) {
			val request = requestBuilder(path)
				.put(content.toRequestBody(contentType.toMediaType()))
				.build()
			execute(request) { response -> requireSuccess(response, "PUT $path") }
		}

	suspend fun delete(path: String) = withContext(Dispatchers.IO) {
		val request = requestBuilder(path).delete().build()
		execute(request) { response ->
			if (response.code == 404) return@execute
			requireSuccess(response, "DELETE $path")
		}
	}

	/** Creates the directory at [path]. Assumes the parent already exists; see [mkcolRecursive]. */
	suspend fun mkcol(path: String) = withContext(Dispatchers.IO) {
		val request = requestBuilder(path).method("MKCOL", null).build()
		execute(request) { response ->
			// 405 = already exists, which is fine for our idempotent "ensure directory" use case.
			if (response.code == 405) return@execute
			requireSuccess(response, "MKCOL $path")
		}
	}

	/** Ensures every path segment of [path] exists as a collection, creating any that are missing. */
	suspend fun mkcolRecursive(path: String) {
		val segments = path.trim('/').split('/').filter { it.isNotBlank() }
		var current = ""
		for (segment in segments) {
			current = if (current.isEmpty()) segment else "$current/$segment"
			if (!exists(current)) {
				mkcol(current)
			}
		}
	}

	private fun requestBuilder(path: String): Request.Builder {
		val url = baseUrl.newBuilder().apply {
			path.trim('/').split('/').filter { it.isNotBlank() }.forEach { addPathSegment(it) }
		}.build()

		return Request.Builder()
			.url(url)
			.header("Authorization", authHeader)
	}

	private fun <T> execute(request: Request, block: (Response) -> T): T {
		logDebug(TAG, "${request.method} ${request.url}")
		return httpClient.newCall(request).execute().use(block)
	}

	private fun requireSuccess(response: Response, description: String) {
		if (!response.isSuccessful) {
			throw WebDavException("$description failed: HTTP ${response.code}", response.code)
		}
	}

	companion object {
		private const val TAG = "WebDavClient"

		/**
		 * HTTP codes a server uses to say "I don't understand this REPORT type" rather than "your
		 * request against it failed": 405/501 for a server that doesn't implement REPORT (or this
		 * report type) at all, 400/404 for one that rejects the request body or the target path
		 * outright, and 415 for one that balks at a REPORT body it doesn't recognize as if it were a
		 * content-type problem (seen in practice against plain WebDAV servers with no sync-collection
		 * support — they never get far enough to notice it's an unsupported *method*, just an XML body
		 * their generic handler doesn't like). Distinct from 410 Gone (an expired sync-token, RFC 6578
		 * §3.10), which means the opposite — sync-collection *is* supported, just not with that token
		 * any more.
		 */
		private val UNSUPPORTED_REPORT_CODES = setOf(400, 404, 405, 415, 501)

		private val defaultHttpClient = OkHttpClient.Builder()
			.addInterceptor { chain -> chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build()) }
			.connectTimeout(30, TimeUnit.SECONDS)
			.readTimeout(60, TimeUnit.SECONDS)
			.writeTimeout(60, TimeUnit.SECONDS)
			.build()
	}
}
