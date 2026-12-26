package com.unravel.lifelab.nativeapp

import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FinanceMigrationRoomTest {
    @Test fun populatedSevenPreservesRevisionsLifecycleAndFileBytesAcrossReopen() = populated(7)
    @Test fun populatedEightKeepsLedgerMetricsAndLiveEdgesWithoutSeedingPersonalData() = populated(8)

    @Test fun populatedNineGetsDefaultMetricPresentationAndKeepsTheOriginalReading() = populated(9)

    private fun populated(version: Int) = runBlocking<Unit> {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "synthetic-upgrade-" + UUID.randomUUID() + ".db"
        val space = UUID(0, 1)
        val metric = UUID(0, 3)
        val callback = object : SupportSQLiteOpenHelper.Callback(version) {
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    title TEXT NOT NULL, body TEXT NOT NULL, starred INTEGER NOT NULL, updatedAt INTEGER NOT NULL)""")
                db.execSQL("""CREATE TABLE tasks (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    title TEXT NOT NULL, summary TEXT NOT NULL, body TEXT NOT NULL, starred INTEGER NOT NULL,
                    status TEXT NOT NULL)""")
                with(LifeDatabase) {
                    listOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                        MIGRATION_6_7).forEach { it.migrate(db) }
                }
                db.execSQL("""INSERT INTO notes(id,title,body,starred,updatedAt,lifecycle,lifecycleRevision,writeRevision)
                    VALUES(7,'Keep','Body',1,42,'archived',3,9)""")
                db.execSQL("""INSERT INTO tasks(id,title,summary,body,starred,status,deadlineDate,writeRevision)
                    VALUES(8,'Deadline','','',0,'done','2026-12-27',4)""")
                db.execSQL("INSERT INTO subtasks VALUES (9,8,'Keep child',1,0)")
                db.execSQL("INSERT INTO stored_files VALUES ('00:a','File','text/plain',1,'fixture',1,42)")
                db.execSQL("INSERT INTO stored_file_chunks VALUES ('00:a',0,X'61')")
                db.execSQL("INSERT INTO lifecycle_events(action,occurredAt,memberCount) VALUES ('ARCHIVE',42,1)")
                if (version >= 8) {
                    LifeDatabase.MIGRATION_7_8.migrate(db)
                    db.execSQL("INSERT INTO finance_accounts VALUES ('$space','${UUID(0, 2)}','Opening','JPY',-500,-1,0,NULL)")
                    db.execSQL("INSERT INTO metric_versions VALUES ('$space','$metric',1,'Duration','minutes',NULL,NULL,NULL,NULL)")
                    db.execSQL("INSERT INTO metric_display VALUES ('$space','$metric',1,'Duration',NULL,0)")
                    db.execSQL("INSERT INTO metric_readings VALUES ('$space','${UUID(0, 4)}','$metric',1,'Duration',NULL,0,'fixture','0',NULL)")
                    db.execSQL("INSERT INTO record_edges VALUES ('${UUID(0, 5)}','$space',NULL,'file:00:a','task:8',42,NULL,1,NULL)")
                }
                if (version == 9) LifeDatabase.MIGRATION_8_9.migrate(db)
            }
        }
        fun open() = Room.databaseBuilder(context, LifeDatabase::class.java, name)
            .addMigrations(LifeDatabase.MIGRATION_7_8, LifeDatabase.MIGRATION_8_9, LifeDatabase.MIGRATION_9_10, LifeDatabase.MIGRATION_10_11, LifeDatabase.MIGRATION_11_12, LifeDatabase.MIGRATION_12_13).build()
        val account = FinanceLedger.Account(UUID(0, 2), space, "Opening", "JPY", -500, LocalDate.ofEpochDay(-1))
        try {
            val config = SupportSQLiteOpenHelper.Configuration.builder(context).name(name).callback(callback).build()
            FrameworkSQLiteOpenHelperFactory().create(config).use { it.writableDatabase }
            val upgraded = open()
            try {
                assertEquals(13, upgraded.openHelper.writableDatabase.version)
                if (version == 7) FinanceRepository(upgraded, space).addAccount(account)
            } finally { upgraded.close() }
            val db = open()
            try {
                assertEquals(account, FinanceRepository(db, space).snapshot().accounts.single())
                assertTrue(PersonalRepository(db, PersonalSpace.HEALTH).snapshot().isEmpty())
                assertTrue(db.personalDao().batches(PersonalSpace.MENTAL.id).isEmpty())
                if (version >= 8) {
                    val snapshot = MetricRepository(db, space).snapshot()
                    assertEquals(MetricValue.Minutes(0), snapshot.observations.single().value)
                    assertEquals(MetricIcon.TREND, snapshot.definitions.single().icon)
                    assertEquals(MetricOverview.LATEST, snapshot.definitions.single().overview)
                    assertEquals(42L, db.financeDao().connected(space, "task:8").single().createdAt)
                    assertEquals("File", FinanceRepository(db, space).links.relatedTo(RecordId.Task(8)).single().title)
                }
                val note = db.noteDao().observeByLifecycle("archived").first().single()
                assertEquals(42L, note.updatedAt)
                assertEquals("Body", note.body)
                assertEquals(3, note.lifecycleRevision)
                assertEquals(9L, note.writeRevision)
                val task = db.taskDao().observeByLifecycle("active").first().single()
                assertEquals("2026-12-27", task.deadlineDate)
                assertEquals(4L, task.writeRevision)
                assertEquals("done", task.status)
                assertEquals(Subtask(9, 8, "Keep child", true, 0), db.subtaskDao().getForTask(8L).single())
                assertEquals(97, db.storedFileDao().getChunks("00:a").single().bytes.single().toInt())
                assertTrue(db.legacyArchiveDao().hasLifecycleHistory())
                db.openHelper.writableDatabase.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
            } finally { db.close() }
        } finally { context.deleteDatabase(name) }
    }
}
