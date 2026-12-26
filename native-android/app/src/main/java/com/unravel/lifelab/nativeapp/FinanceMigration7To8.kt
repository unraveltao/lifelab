package com.unravel.lifelab.nativeapp

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Adds empty tables and a nullable subtask removal timestamp. UUIDs are canonical text. Dates are LocalDate epoch days.
 * Money is INTEGER minor units (CNY/USD/EUR 2, JPY 0, KWD 3), never device-derived.
 */
internal object FinanceMigration7To8 : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE subtasks ADD COLUMN removedAt INTEGER")
        db.execSQL("""CREATE TABLE finance_accounts (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, currency TEXT NOT NULL,
            openingBalanceMinor INTEGER NOT NULL, openingAsOf INTEGER NOT NULL, archived INTEGER NOT NULL, accountType TEXT,
            PRIMARY KEY(spaceId, id))""")
        db.execSQL("""CREATE TABLE finance_categories (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, name TEXT NOT NULL, kind TEXT NOT NULL,
            archived INTEGER NOT NULL, icon TEXT, PRIMARY KEY(spaceId, id))""")
        db.execSQL("""CREATE TABLE finance_batches (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, domain TEXT NOT NULL, source TEXT NOT NULL,
            namespace TEXT NOT NULL, fileHash TEXT, version INTEGER NOT NULL, itemCount INTEGER NOT NULL,
            committedAt INTEGER NOT NULL, undoneAt INTEGER, PRIMARY KEY(spaceId, id))""")
        db.execSQL("""CREATE TABLE finance_targets (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, batchId TEXT NOT NULL, rowKey TEXT NOT NULL,
            namespace TEXT NOT NULL, externalId TEXT, allowRepeat INTEGER NOT NULL,
            PRIMARY KEY(spaceId, id), FOREIGN KEY(spaceId, batchId) REFERENCES finance_batches(spaceId, id))""")
        db.execSQL("""CREATE UNIQUE INDEX index_finance_targets_spaceId_batchId_rowKey
            ON finance_targets(spaceId, batchId, rowKey)""")
        db.execSQL("""CREATE UNIQUE INDEX index_finance_targets_spaceId_namespace_externalId
            ON finance_targets(spaceId, namespace, externalId)""")

        db.execSQL("""CREATE TABLE finance_revisions (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, revision INTEGER NOT NULL, kind TEXT NOT NULL,
            amountMinor INTEGER NOT NULL, currency TEXT NOT NULL, effectiveDate INTEGER NOT NULL,
            accountId TEXT NOT NULL, categoryId TEXT, destinationId TEXT, memo TEXT,
            voided INTEGER NOT NULL, changedAt INTEGER NOT NULL,
            PRIMARY KEY(spaceId, id, revision),
            FOREIGN KEY(spaceId, id) REFERENCES finance_targets(spaceId, id),
            FOREIGN KEY(spaceId, accountId) REFERENCES finance_accounts(spaceId, id),
            FOREIGN KEY(spaceId, categoryId) REFERENCES finance_categories(spaceId, id),
            FOREIGN KEY(spaceId, destinationId) REFERENCES finance_accounts(spaceId, id))""")
        db.execSQL("CREATE INDEX index_finance_revisions_spaceId_accountId ON finance_revisions(spaceId, accountId)")
        db.execSQL("CREATE INDEX index_finance_revisions_spaceId_categoryId ON finance_revisions(spaceId, categoryId)")
        db.execSQL("CREATE INDEX index_finance_revisions_spaceId_destinationId ON finance_revisions(spaceId, destinationId)")

        db.execSQL("""CREATE TABLE record_edges (
            id TEXT NOT NULL PRIMARY KEY, spaceId TEXT NOT NULL, transactionId TEXT,
            firstKey TEXT NOT NULL, secondKey TEXT NOT NULL, createdAt INTEGER NOT NULL, batchId TEXT,
            live INTEGER, unlinkedAt INTEGER,
            FOREIGN KEY(spaceId, transactionId) REFERENCES finance_targets(spaceId, id))""")
        db.execSQL("""CREATE UNIQUE INDEX index_record_edges_spaceId_firstKey_secondKey_live
            ON record_edges(spaceId, firstKey, secondKey, live)""")
        db.execSQL("""CREATE INDEX index_record_edges_spaceId_secondKey
            ON record_edges(spaceId, secondKey)""")
        db.execSQL("CREATE INDEX index_record_edges_spaceId_transactionId ON record_edges(spaceId, transactionId)")

        db.execSQL("""CREATE TABLE metric_versions (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, version INTEGER NOT NULL, name TEXT NOT NULL,
            kind TEXT NOT NULL, unit TEXT, firstName TEXT, secondName TEXT, choices TEXT,
            PRIMARY KEY(spaceId, id, version))""")
        db.execSQL("""CREATE TABLE metric_display (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, version INTEGER NOT NULL, name TEXT NOT NULL,
            pinOrder INTEGER, archived INTEGER NOT NULL, PRIMARY KEY(spaceId, id),
            FOREIGN KEY(spaceId, id, version) REFERENCES metric_versions(spaceId, id, version))""")
        db.execSQL("CREATE INDEX index_metric_display_spaceId_id_version ON metric_display(spaceId, id, version)")
        db.execSQL("""CREATE TABLE metric_readings (
            spaceId TEXT NOT NULL, id TEXT NOT NULL, definitionId TEXT NOT NULL, version INTEGER NOT NULL,
            name TEXT NOT NULL, pinOrder INTEGER, observedOn INTEGER NOT NULL, source TEXT NOT NULL,
            firstValue TEXT NOT NULL, secondValue TEXT, PRIMARY KEY(spaceId, id),
            FOREIGN KEY(spaceId, definitionId, version) REFERENCES metric_versions(spaceId, id, version))""")
        db.execSQL("""CREATE INDEX index_metric_readings_spaceId_definitionId_version
            ON metric_readings(spaceId, definitionId, version)""")
    }
}
