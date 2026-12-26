package com.unravel.lifelab.nativeapp

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal object Migration8To9 : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE trash_retention ADD COLUMN anchorWallMillis INTEGER")
        db.execSQL("ALTER TABLE trash_retention ADD COLUMN anchorElapsedMillis INTEGER")
        db.execSQL("""CREATE TABLE personal_batches (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, domain TEXT NOT NULL, source TEXT NOT NULL,
            namespace TEXT NOT NULL, fileHash TEXT, version INTEGER NOT NULL, itemCount INTEGER NOT NULL,
            committedAt INTEGER NOT NULL, undoneAt INTEGER, PRIMARY KEY(spaceId, id))""")
        db.execSQL("""CREATE TABLE personal_targets (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, batchId TEXT NOT NULL, rowKey TEXT NOT NULL,
            namespace TEXT NOT NULL, externalId TEXT, allowRepeat INTEGER NOT NULL,
            readingId TEXT, parentRevision INTEGER, PRIMARY KEY(spaceId, id),
            FOREIGN KEY(spaceId, batchId) REFERENCES personal_batches(spaceId, id),
            FOREIGN KEY(spaceId, readingId) REFERENCES metric_readings(spaceId, id))""")
        db.execSQL("""CREATE UNIQUE INDEX index_personal_targets_spaceId_batchId_rowKey
            ON personal_targets(spaceId, batchId, rowKey)""")
        db.execSQL("""CREATE UNIQUE INDEX index_personal_targets_spaceId_namespace_externalId
            ON personal_targets(spaceId, namespace, externalId)""")
        db.execSQL("""CREATE UNIQUE INDEX index_personal_targets_spaceId_readingId
            ON personal_targets(spaceId, readingId)""")
        db.execSQL("""CREATE TABLE personal_revisions (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, kind TEXT NOT NULL, revision INTEGER NOT NULL,
            lifecycle TEXT NOT NULL, lifecycleRevision INTEGER NOT NULL, trashedAt INTEGER, trashOrigin TEXT,
            createdAt INTEGER NOT NULL, changedAt INTEGER NOT NULL, source TEXT NOT NULL,
            observedDay INTEGER, clock TEXT, zone TEXT, context TEXT, parentId TEXT, wording TEXT,
            severity TEXT, bodyLocation TEXT, status TEXT, endDay INTEGER, endClock TEXT, endZone TEXT,
            institution TEXT, clinician TEXT, attribution TEXT, reference TEXT, uncertainty TEXT,
            dose TEXT, unit TEXT, labels TEXT, intensity TEXT, scaleId TEXT, scaleVersion INTEGER,
            scaleName TEXT, scaleMin TEXT, scaleMax TEXT,
            PRIMARY KEY(spaceId, id, revision),
            FOREIGN KEY(spaceId, id) REFERENCES personal_targets(spaceId, id),
            FOREIGN KEY(spaceId, parentId) REFERENCES personal_targets(spaceId, id))""")
        db.execSQL("CREATE INDEX index_personal_revisions_spaceId_parentId ON personal_revisions(spaceId, parentId)")
    }
}
