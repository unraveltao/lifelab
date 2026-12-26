package com.unravel.lifelab.nativeapp

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Presentation belongs to the current definition. Historical readings keep their original interpretation. */
internal object Migration9To10 : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE metric_display ADD COLUMN icon TEXT NOT NULL DEFAULT 'TREND'")
        db.execSQL("ALTER TABLE metric_display ADD COLUMN overview TEXT NOT NULL DEFAULT 'LATEST'")
    }
}
