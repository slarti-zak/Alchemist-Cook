package click.alchemist.cook.service.webdav

import click.alchemist.cook.service.webdav.WebDavMultistatus.isRemovedResponse
import click.alchemist.cook.service.webdav.WebDavMultistatus.parse
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.URI
import java.net.URLDecoder
import java.text.SimpleDateFormat
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

private const val DAV_NS = "DAV:"

internal object WebDavMultistatus {
	val PROPFIND_BODY = """
		<?xml version="1.0" encoding="utf-8" ?>
		<D:propfind xmlns:D="DAV:">
			<D:prop>
				<D:getetag/>
				<D:getlastmodified/>
				<D:resourcetype/>
				<D:getcontentlength/>
			</D:prop>
		</D:propfind>
	""".trimIndent()

	/**
	 * Body for a `sync-collection` REPORT (RFC 6578). [syncToken] empty/blank means "initial sync" —
	 * the server returns everything currently in the collection (equivalent to a full recursive
	 * PROPFIND) along with a token to pass here next time to get just the delta since.
	 * `sync-level: infinite` asks for the whole subtree in one shot rather than one level at a time —
	 * the point of this REPORT over walking the tree with PROPFIND.
	 */
	fun syncCollectionBody(syncToken: String): String = """
		<?xml version="1.0" encoding="utf-8" ?>
		<D:sync-collection xmlns:D="DAV:">
			<D:sync-token>${syncToken.trim()}</D:sync-token>
			<D:sync-level>infinite</D:sync-level>
			<D:prop>
				<D:getetag/>
				<D:getlastmodified/>
				<D:resourcetype/>
				<D:getcontentlength/>
			</D:prop>
		</D:sync-collection>
	""".trimIndent()

	// RFC 1123 date format used by the WebDAV/HTTP "Last-Modified" property.
	private val httpDateFormat = ThreadLocal.withInitial {
		SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US)
	}

	/**
	 * @param basePath the WebDAV connection's own root path (e.g. Nextcloud's
	 * "/remote.php/dav/files/user"), so each response's absolute `href` can be turned into a path
	 * relative to that root — the same space [WebDavClient] callers, [requestPath], and everything
	 * downstream (local mirror, Room index) operate in. Without this, hrefs are absolute server
	 * paths and never match up with our relative paths, so nothing looks like it exists remotely.
	 */
	fun parse(xml: ByteArray, requestPath: String, basePath: String): List<WebDavResource> {
		val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
		val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))

		val responses = document.getElementsByTagNameNS(DAV_NS, "response")
		val resources = mutableListOf<WebDavResource>()
		val normalizedBasePath = basePath.trim('/')

		for (i in 0 until responses.length) {
			val response = responses.item(i) as? Element ?: continue
			val href = childText(response, "href") ?: continue
			val relativePath = relativeToBase(href, normalizedBasePath)

			val prop = firstDescendant(response, "prop") ?: continue
			val isCollection = firstDescendant(prop, "resourcetype")
				?.let { firstDescendant(it, "collection") != null } ?: false
			val etag = childText(prop, "getetag")?.trim('"')
			val lastModified = childText(prop, "getlastmodified")?.let(::parseHttpDate)
			val contentLength = childText(prop, "getcontentlength")?.toLongOrNull()

			// Skip the entry for the collection being queried itself; callers only want children.
			if (relativePath == requestPath.trim('/')) continue

			resources.add(WebDavResource(relativePath, isCollection, etag, lastModified, contentLength))
		}

		return resources
	}

	/**
	 * Parses a `sync-collection` REPORT response. Structurally a multistatus like [parse], with two
	 * differences: a response for a member removed since the sync-token has a `<D:status>` directly
	 * under `<D:response>` instead of nested in a `<D:propstat>` — there being no properties left to
	 * describe for something that's gone — so [isRemovedResponse] checks direct children only, never
	 * mistaking a normal propstat-shaped (changed) entry for a removal. The response also carries its
	 * own `<D:sync-token>`, the one to persist and pass next time.
	 */
	fun parseSyncCollection(xml: ByteArray, basePath: String): WebDavSyncCollectionResult {
		val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
		val document = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml))

		val syncToken = firstDescendant(document.documentElement, "sync-token")?.textContent?.trim().orEmpty()
		val responses = document.getElementsByTagNameNS(DAV_NS, "response")
		val normalizedBasePath = basePath.trim('/')
		val changes = mutableListOf<WebDavSyncChange>()

		for (i in 0 until responses.length) {
			val response = responses.item(i) as? Element ?: continue
			val href = childText(response, "href") ?: continue
			val relativePath = relativeToBase(href, normalizedBasePath)

			if (isRemovedResponse(response)) {
				changes.add(WebDavSyncChange.Removed(relativePath))
				continue
			}

			val prop = firstDescendant(response, "prop") ?: continue
			val isCollection = firstDescendant(prop, "resourcetype")
				?.let { firstDescendant(it, "collection") != null } ?: false
			val etag = childText(prop, "getetag")?.trim('"')
			val lastModified = childText(prop, "getlastmodified")?.let(::parseHttpDate)
			val contentLength = childText(prop, "getcontentlength")?.toLongOrNull()

			changes.add(WebDavSyncChange.Changed(WebDavResource(relativePath, isCollection, etag, lastModified, contentLength)))
		}

		return WebDavSyncCollectionResult(changes, syncToken)
	}

	private fun isRemovedResponse(response: Element): Boolean {
		val children = response.childNodes
		for (i in 0 until children.length) {
			val child = children.item(i)
			if (child is Element && child.localName == "status") {
				return child.textContent?.contains("404") == true
			}
		}
		return false
	}

	/** Strips [basePath] (still percent-encoded, matching [href]) before decoding the remainder. */
	private fun relativeToBase(href: String, basePath: String): String {
		val encodedPath = hrefPath(href).trim('/')
		val encodedRelative = if (basePath.isNotEmpty() && encodedPath.startsWith(basePath)) {
			encodedPath.removePrefix(basePath).trim('/')
		} else {
			encodedPath
		}
		return URLDecoder.decode(encodedRelative, "UTF-8")
	}

	/**
	 * RFC 4918 allows a `<href>` to be an absolute URI (scheme + host), not just a path — some WebDAV
	 * servers (e.g. plain Apache mod_dav) actually send it that way, unlike Nextcloud/ownCloud's
	 * absolute-path-only hrefs. Strip any scheme/authority down to the raw (still percent-encoded)
	 * path so it lines up with [basePath] either way; a malformed href just falls back to itself.
	 */
	private fun hrefPath(href: String): String {
		if (!href.contains("://")) return href
		return try {
			URI(href).rawPath ?: href
		} catch (e: Exception) {
			href
		}
	}

	private fun childText(element: Element, localName: String): String? {
		val node = firstDescendant(element, localName) ?: return null
		return node.textContent?.takeIf { it.isNotBlank() }
	}

	private fun firstDescendant(node: Node, localName: String): Element? {
		val children = node.childNodes
		for (i in 0 until children.length) {
			val child = children.item(i)
			if (child is Element && child.localName == localName) return child
		}
		// WebDAV props can be nested one level deeper (e.g. resourcetype/collection); search recursively.
		for (i in 0 until children.length) {
			val child = children.item(i)
			if (child is Element) {
				firstDescendant(child, localName)?.let { return it }
			}
		}
		return null
	}

	private fun parseHttpDate(value: String): Long? {
		return try {
			httpDateFormat.get()!!.parse(value)?.time
		} catch (e: Exception) {
			null
		}
	}
}
