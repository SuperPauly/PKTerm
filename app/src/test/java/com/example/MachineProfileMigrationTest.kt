package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.db.AppDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
class MachineProfileMigrationTest {
    @Test
    fun `opening version five preserves both profile sources in one table`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-${UUID.randomUUID()}"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        val schema = File("schemas/com.example.data.db.AppDatabase/5.json").readText()
        val entities = JSONObject(schema).getJSONObject("database").getJSONArray("entities")
        try {
            SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
                repeat(entities.length()) { index ->
                    val entity = entities.getJSONObject(index)
                    db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", entity.getString("tableName")))
                }
                db.execSQL("INSERT INTO saved_sessions VALUES ('both','Machine','example.org',22,'root','PRIVATE_KEY','cipher','key','alias','Work','#123456','','aztec',1,23,10)")
                db.execSQL("INSERT INTO ssh_hosts VALUES ('both','Machine','example.org',22,'root','PRIVATE_KEY','cipher','key','aztec',47,'','xterm-kitty',1,10,23)")
                db.execSQL("INSERT INTO ssh_hosts VALUES ('host','Host only','other.org',22,'root','PASSWORD','secret',NULL,'aztec',61,'','xterm-256color',0,20,0)")
                db.version = 5
            }
            val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
                .addMigrations(*AppDatabase.ALL_MIGRATIONS)
                .build()
            try {
                val profiles = db.savedSessionDao().getAllSessions().first().associateBy { it.id }
                assertEquals(setOf("both", "host"), profiles.keys)
                assertEquals("alias", profiles.getValue("both").privateKeyAlias)
                assertEquals("#123456", profiles.getValue("both").colorHex)
                val hosts = db.sshHostDao().getAllHosts().first().associateBy { it.id }
                assertEquals(47, hosts.getValue("both").keepAliveIntervalSeconds)
                assertEquals("xterm-kitty", hosts.getValue("both").terminalType)
                assertEquals(61, hosts.getValue("host").keepAliveIntervalSeconds)
                val saved = profiles.getValue("both")
                db.savedSessionDao().insertSession(saved.copy(name = "Renamed"))
                assertEquals("Renamed", db.sshHostDao().getHostById("both")?.label)
                assertEquals(47, db.sshHostDao().getHostById("both")?.keepAliveIntervalSeconds)
                db.sshHostDao().insertHost(hosts.getValue("both").copy(label = "Updated", keepAliveIntervalSeconds = 72))
                val updated = db.savedSessionDao().getAllSessions().first().first { it.id == "both" }
                assertEquals("Updated", updated.name)
                assertEquals(72, updated.keepAliveIntervalSeconds)
                assertEquals("alias", updated.privateKeyAlias)
                assertEquals("#123456", updated.colorHex)
                db.sshHostDao().insertHost(hosts.getValue("host").copy(id = "new"))
                assertEquals("Host only", db.savedSessionDao().getAllSessions().first().first { it.id == "new" }.name)
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
        Unit
    }
}
