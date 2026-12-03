package org.hiperfoco.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CatalogBackupTest {
    @Test
    fun restoresExistingExportFormatAndRoundTripsCatalog() = runBlocking {
        withCatalog { dao ->
            val backup = """
                {
                  "exportedAt": "2026-11-07T15:30:00",
                  "universes": [{
                    "name": "Astronáutica",
                    "icon": "🚀",
                    "color": 4284822692,
                    "topics": [{"name": "Lua", "note": "linha 1\n\"linha 2\" \\", "done": true}]
                  }]
                }
            """.trimIndent()
            val entries = CatalogBackup.decode(backup)
            dao.restoreCatalog(entries)

            val catalog = dao.observeUniverses().first()
            val restored = catalog.single()
            assertEquals("Astronáutica", restored.universe.name)
            assertEquals("🚀", restored.universe.icon)
            assertEquals(4284822692L, restored.universe.color)
            assertEquals("linha 1\n\"linha 2\" \\", restored.topics.single().note)
            assertEquals(true, restored.topics.single().done)
            assertEquals(entries, CatalogBackup.decode(CatalogBackup.encode(catalog)))
        }
    }

    @Test
    fun invalidBackupsAreRejectedBeforeRestoration() {
        assertThrows(Exception::class.java) { CatalogBackup.decode("""{"universes":[""") }
        assertThrows(IllegalArgumentException::class.java) {
            CatalogBackup.decode(
                """{"universes":[{"name":"Lua","icon":null,"color":0,"topics":[]},
                    {"name":"LUA","icon":null,"color":0,"topics":[]}]}""",
            )
        }
    }

    @Test
    fun failedInsertRollsBackCatalogReplacement() = runBlocking {
        withCatalog { dao ->
            val original = dao.observeUniverses().first()
            val duplicate = UniverseWithTopics(Universe("Universo"), emptyList())
            val failure = runCatching { dao.restoreCatalog(listOf(duplicate, duplicate)) }
            assertEquals(true, failure.isFailure)
            assertEquals(original, dao.observeUniverses().first())
        }
    }

    private suspend fun withCatalog(block: suspend (UniverseDao) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "backup-test-${UUID.randomUUID()}.db"
        val database = HiperFocoDatabase.build(context, name)
        try {
            block(database.universeDao())
        } finally {
            database.close()
            context.deleteDatabase(name)
        }
    }
}
