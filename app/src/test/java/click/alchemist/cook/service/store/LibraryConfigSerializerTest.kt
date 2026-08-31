package click.alchemist.cook.service.store

import click.alchemist.cook.service.webdav.WebDavConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryConfigSerializerTest {

	@Test
	fun `blank or empty input deserializes to no libraries`() {
		assertTrue(LibraryConfigSerializer.deserialize("").isEmpty())
		assertTrue(LibraryConfigSerializer.deserialize(LibraryConfigSerializer.EMPTY).isEmpty())
	}

	@Test
	fun `a serialized library round-trips through every connection kind`() {
		val libraries = listOf(
			LibraryConfig("personal", "Personal", LibraryRole.PERSONAL, LibraryConnection.WebDav(WebDavConfig("https://dav.example.com", "me", "secret"))),
			LibraryConfig("family", "Family", LibraryRole.SHARED, LibraryConnection.Nextcloud(WebDavConfig("https://cloud.example.com/remote.php/dav/files/family", "family", "token"), "https://cloud.example.com")),
			LibraryConfig("camping", "Camping", LibraryRole.SHARED, LibraryConnection.LocalFolder("content://example/tree/camping", "Camping"))
		)

		val roundTripped = LibraryConfigSerializer.deserialize(LibraryConfigSerializer.serialize(libraries))

		assertEquals(libraries, roundTripped)
	}

	@Test
	fun `a picked subfolder round-trips as its own rootPath, not folded into baseUrl`() {
		val libraries = listOf(
			LibraryConfig("personal", "Personal", LibraryRole.PERSONAL, LibraryConnection.WebDav(WebDavConfig("https://dav.example.com", "me", "secret"), rootPath = "recipes")),
			LibraryConfig("family", "Family", LibraryRole.SHARED, LibraryConnection.Nextcloud(WebDavConfig("https://cloud.example.com/remote.php/dav/files/family", "family", "token"), "https://cloud.example.com", rootPath = "shared/recipes"))
		)

		val roundTripped = LibraryConfigSerializer.deserialize(LibraryConfigSerializer.serialize(libraries))

		assertEquals(libraries, roundTripped)
		assertEquals("recipes", (roundTripped[0].connection as LibraryConnection.WebDav).rootPath)
		assertEquals("https://dav.example.com/recipes", roundTripped[0].connection.webDavConfig?.baseUrl)
		assertEquals("https://dav.example.com", roundTripped[0].connection.accountConfig?.baseUrl)
	}

	@Test
	fun `a legacy flat-WebDavConfig library shape migrates to LibraryConnection_WebDav instead of being wiped`() {
		val legacyYaml = """
			- id: "personal"
			  label: "Personal"
			  role: "PERSONAL"
			  webDav:
			    baseUrl: "https://dav.example.com"
			    username: "me"
			    password: "secret"
			- id: "family"
			  label: "Family"
			  role: "SHARED"
			  webDav:
			    baseUrl: "https://cloud.example.com/dav"
			    username: "family"
			    password: ""
		""".trimIndent()

		val libraries = LibraryConfigSerializer.deserialize(legacyYaml)

		assertEquals(
			listOf(
				LibraryConfig("personal", "Personal", LibraryRole.PERSONAL, LibraryConnection.WebDav(WebDavConfig("https://dav.example.com", "me", "secret"))),
				LibraryConfig("family", "Family", LibraryRole.SHARED, LibraryConnection.WebDav(WebDavConfig("https://cloud.example.com/dav", "family", "")))
			),
			libraries
		)
	}

	@Test
	fun `unparseable input resets to no libraries rather than throwing`() {
		assertTrue(LibraryConfigSerializer.deserialize("not: [valid, at, all: -").isEmpty())
	}

	@Test
	fun `skipUnchangedFolders round-trips, defaulting to true for an install that predates it`() {
		val libraries = listOf(
			LibraryConfig(
				"personal", "Personal", LibraryRole.PERSONAL,
				LibraryConnection.WebDav(WebDavConfig("https://dav.example.com", "me", "secret"), skipUnchangedFolders = false)
			)
		)

		val roundTripped = LibraryConfigSerializer.deserialize(LibraryConfigSerializer.serialize(libraries))

		assertEquals(libraries, roundTripped)
		assertEquals(false, (roundTripped[0].connection as LibraryConnection.WebDav).skipUnchangedFolders)

		// A config persisted before this field existed has no "skipUnchangedFolders" key at all —
		// falling back to the default rather than failing to parse is what keeps an existing install's
		// libraries from being wiped the way the legacy-shape migration above guards against.
		val preExistingYaml = """
			- id: "personal"
			  label: "Personal"
			  role: "PERSONAL"
			  connection:
			    kind: "webdav"
			    config:
			      baseUrl: "https://dav.example.com"
			      username: "me"
			      password: "secret"
		""".trimIndent()
		val migrated = LibraryConfigSerializer.deserialize(preExistingYaml)
		assertEquals(true, (migrated[0].connection as LibraryConnection.WebDav).skipUnchangedFolders)
	}
}
