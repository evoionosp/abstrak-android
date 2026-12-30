package org.evoionosp.abstrak.data.library.local.db
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.google.gson.JsonParser
import org.evoionosp.abstrak.data.test.TestDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A released schema never changes, so the pull request that adds a schema version pins its identity hash here. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReleasedSchemasTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun `the app's schema is pinned and unchanged`() {
        val (version, identityHash) = appSchema()
        val pinned = RELEASED_IDENTITY_HASHES[version]
        assertNotNull("Schema version $version is new: pin its identity hash, \"$identityHash\", in RELEASED_IDENTITY_HASHES", pinned)
        assertEquals(changedInPlace(version), pinned, identityHash)
    }

    @Test
    fun `the exported schemas are the pinned ones, unchanged`() {
        val exported =
            context.assets
                .list(SCHEMAS)
                .orEmpty()
                .map { it.removeSuffix(".json").toInt() }
                .toSet()
        assertEquals(
            "Every exported schema needs its identity hash pinned in RELEASED_IDENTITY_HASHES, and every pinned one its file",
            RELEASED_IDENTITY_HASHES.keys,
            exported,
        )
        RELEASED_IDENTITY_HASHES.forEach { (version, identityHash) ->
            assertEquals(changedInPlace(version), identityHash, exportedIdentityHash(version))
        }
    }

    /** The version and identity hash Room compiled the app's database with. */
    private fun appSchema(): Pair<Int, String> {
        val database = TestDatabase.create()
        try {
            val db = database.openHelper.writableDatabase
            val identityHash =
                db.query("SELECT identity_hash FROM room_master_table").use { cursor ->
                    cursor.moveToFirst()
                    cursor.getString(0)
                }
            return db.version to identityHash
        } finally {
            database.close()
        }
    }

    private fun exportedIdentityHash(version: Int): String =
        context.assets
            .open("$SCHEMAS/$version.json")
            .reader()
            .use { JsonParser.parseReader(it) }
            .asJsonObject
            .getAsJsonObject("database")
            .get("identityHash")
            .asString

    private fun changedInPlace(version: Int) =
        "Schema version $version is released and must not change. Bump the version in AbstrakDatabase and add a migration, " +
            "then restore $version.json and run ./gradlew clean, which drops the build's copy of the changed file (AGENTS.md section 8)"

    private companion object {
        val SCHEMAS: String = AbstrakDatabase::class.java.name

        val RELEASED_IDENTITY_HASHES =
            mapOf(
                1 to "2f6d25ae0cecddffe31e5c7a8bfe3870",
                2 to "aafaf398bea53cd546d004f497b698d2",
                3 to "d5b80d61510a267c4a3c1d166b1a8be8",
            )
    }
}
