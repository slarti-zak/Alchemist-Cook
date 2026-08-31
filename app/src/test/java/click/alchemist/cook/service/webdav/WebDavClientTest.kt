package click.alchemist.cook.service.webdav

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebDavClientTest {

	private lateinit var server: MockWebServer
	private lateinit var client: WebDavClient

	@Before
	fun setUp() {
		server = MockWebServer()
		server.start()
		client = WebDavClient(WebDavConfig(server.url("/").toString(), "user", "pass"))
	}

	@After
	fun tearDown() {
		server.shutdown()
	}

	private val multistatusBody = """
		<?xml version="1.0" encoding="utf-8"?>
		<D:multistatus xmlns:D="DAV:">
			<D:response>
				<D:href>/recipes/</D:href>
				<D:propstat>
					<D:prop>
						<D:resourcetype><D:collection/></D:resourcetype>
					</D:prop>
					<D:status>HTTP/1.1 200 OK</D:status>
				</D:propstat>
			</D:response>
			<D:response>
				<D:href>/recipes/pasta/recipe.md</D:href>
				<D:propstat>
					<D:prop>
						<D:getetag>"abc123"</D:getetag>
						<D:getlastmodified>Mon, 12 Jan 2024 10:00:00 GMT</D:getlastmodified>
						<D:getcontentlength>42</D:getcontentlength>
						<D:resourcetype/>
					</D:prop>
					<D:status>HTTP/1.1 200 OK</D:status>
				</D:propstat>
			</D:response>
		</D:multistatus>
	""".trimIndent()

	@Test
	fun `propfind parses collections and files, skipping the queried resource itself`() = runTest {
		server.enqueue(MockResponse().setResponseCode(207).setBody(multistatusBody))

		val resources = client.propfind("recipes")

		assertEquals(1, resources.size)
		val file = resources[0]
		assertEquals("recipes/pasta/recipe.md", file.path)
		assertEquals(false, file.isCollection)
		assertEquals("abc123", file.etag)
		assertEquals(42L, file.contentLength)
	}

	@Test
	fun `propfind resolves hrefs relative to a non-trivial WebDAV base path, e_g_ Nextcloud`() = runTest {
		// Real servers (Nextcloud, ownCloud, ...) mount WebDAV under a path of their own, and echo
		// that full absolute path back in every <href>, not one relative to our configured root.
		val nextcloudClient = WebDavClient(
			WebDavConfig(server.url("/remote.php/dav/files/testuser/").toString(), "user", "pass")
		)
		val body = """
			<?xml version="1.0" encoding="utf-8"?>
			<D:multistatus xmlns:D="DAV:">
				<D:response>
					<D:href>/remote.php/dav/files/testuser/recipes/</D:href>
					<D:propstat>
						<D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
						<D:status>HTTP/1.1 200 OK</D:status>
					</D:propstat>
				</D:response>
				<D:response>
					<D:href>/remote.php/dav/files/testuser/recipes/pasta/recipe.md</D:href>
					<D:propstat>
						<D:prop>
							<D:getetag>"abc123"</D:getetag>
							<D:resourcetype/>
						</D:prop>
						<D:status>HTTP/1.1 200 OK</D:status>
					</D:propstat>
				</D:response>
			</D:multistatus>
		""".trimIndent()
		server.enqueue(MockResponse().setResponseCode(207).setBody(body))

		val resources = nextcloudClient.propfind("recipes")

		assertEquals(1, resources.size)
		assertEquals("recipes/pasta/recipe.md", resources[0].path)
	}

	@Test
	fun `propfind resolves absolute-URI hrefs (scheme and host), not just paths`() = runTest {
		// RFC 4918 allows <href> to be a full absolute URI, and some servers (e.g. plain Apache
		// mod_dav) send it that way rather than Nextcloud/ownCloud's absolute-path-only style.
		val body = """
			<?xml version="1.0" encoding="utf-8"?>
			<D:multistatus xmlns:D="DAV:">
				<D:response>
					<D:href>${server.url("/recipes/")}</D:href>
					<D:propstat>
						<D:prop><D:resourcetype><D:collection/></D:resourcetype></D:prop>
						<D:status>HTTP/1.1 200 OK</D:status>
					</D:propstat>
				</D:response>
				<D:response>
					<D:href>${server.url("/recipes/pasta/recipe.md")}</D:href>
					<D:propstat>
						<D:prop>
							<D:getetag>"abc123"</D:getetag>
							<D:resourcetype/>
						</D:prop>
						<D:status>HTTP/1.1 200 OK</D:status>
					</D:propstat>
				</D:response>
			</D:multistatus>
		""".trimIndent()
		server.enqueue(MockResponse().setResponseCode(207).setBody(body))

		val resources = client.propfind("recipes")

		assertEquals(1, resources.size)
		assertEquals("recipes/pasta/recipe.md", resources[0].path)
	}

	@Test
	fun `propfind returns empty list on 404 instead of throwing`() = runTest {
		server.enqueue(MockResponse().setResponseCode(404))

		val resources = client.propfind("does-not-exist")

		assertTrue(resources.isEmpty())
	}

	@Test
	fun `get returns response body bytes`() = runTest {
		server.enqueue(MockResponse().setResponseCode(200).setBody("hello world"))

		val bytes = client.get("recipes/pasta/recipe.md")

		assertEquals("hello world", String(bytes))
	}

	@Test
	fun `put sends request body and succeeds on 2xx`() = runTest {
		server.enqueue(MockResponse().setResponseCode(201))

		client.put("recipes/pasta/recipe.md", "content".toByteArray())

		val recorded = server.takeRequest()
		assertEquals("PUT", recorded.method)
		assertEquals("content", recorded.body.readUtf8())
	}

	@Test(expected = WebDavException::class)
	fun `put throws on non-2xx response`() = runTest {
		server.enqueue(MockResponse().setResponseCode(500))

		client.put("recipes/pasta/recipe.md", "content".toByteArray())
	}

	@Test
	fun `delete treats 404 as already-deleted, not an error`() = runTest {
		server.enqueue(MockResponse().setResponseCode(404))

		client.delete("recipes/pasta/recipe.md")
	}

	@Test
	fun `syncCollection sends the sync-token and parses changed and removed entries`() = runTest {
		val body = """
			<?xml version="1.0" encoding="utf-8"?>
			<D:multistatus xmlns:D="DAV:">
				<D:response>
					<D:href>/recipes/pasta/recipe.md</D:href>
					<D:propstat>
						<D:prop>
							<D:getetag>"abc123"</D:getetag>
							<D:resourcetype/>
						</D:prop>
						<D:status>HTTP/1.1 200 OK</D:status>
					</D:propstat>
				</D:response>
				<D:response>
					<D:href>/recipes/curry/recipe.md</D:href>
					<D:status>HTTP/1.1 404 Not Found</D:status>
				</D:response>
				<D:sync-token>opaque-token-2</D:sync-token>
			</D:multistatus>
		""".trimIndent()
		server.enqueue(MockResponse().setResponseCode(207).setBody(body))

		val result = client.syncCollection("", "opaque-token-1")

		val recorded = server.takeRequest()
		assertEquals("REPORT", recorded.method)
		assertTrue(recorded.body.readUtf8().contains("opaque-token-1"))

		assertEquals("opaque-token-2", result?.syncToken)
		assertEquals(2, result?.changes?.size)
		val changed = result?.changes?.filterIsInstance<WebDavSyncChange.Changed>()?.single()
		assertEquals("recipes/pasta/recipe.md", changed?.resource?.path)
		assertEquals("abc123", changed?.resource?.etag)
		val removed = result?.changes?.filterIsInstance<WebDavSyncChange.Removed>()?.single()
		assertEquals("recipes/curry/recipe.md", removed?.path)
	}

	@Test
	fun `syncCollection returns null when the server doesn't support the REPORT`() = runTest {
		server.enqueue(MockResponse().setResponseCode(501))

		val result = client.syncCollection("", null)

		assertEquals(null, result)
	}

	@Test
	fun `syncCollection treats a 415 as unsupported rather than a hard failure`() = runTest {
		// Seen in practice against plain WebDAV servers with no sync-collection support: they reject
		// the REPORT body as an unrecognized content type instead of the method itself as unimplemented.
		server.enqueue(MockResponse().setResponseCode(415))

		val result = client.syncCollection("", null)

		assertEquals(null, result)
	}

	@Test(expected = WebDavException::class)
	fun `syncCollection throws on an expired sync-token instead of treating it as unsupported`() = runTest {
		server.enqueue(MockResponse().setResponseCode(410))

		client.syncCollection("", "stale-token")
	}
}
