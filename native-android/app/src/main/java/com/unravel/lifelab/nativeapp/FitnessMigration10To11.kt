package com.unravel.lifelab.nativeapp

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

internal object FitnessMigration10To11 : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `fitness_exercises` (`spaceId` TEXT NOT NULL, `id` TEXT NOT NULL, `revision` INTEGER NOT NULL, `name` TEXT NOT NULL, `category` TEXT, `fieldsJson` TEXT NOT NULL, `lifecycle` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, PRIMARY KEY(`spaceId`,`id`,`revision`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_fitness_exercises_spaceId_lifecycle` ON `fitness_exercises` (`spaceId`, `lifecycle`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `fitness_plans` (`spaceId` TEXT NOT NULL, `id` TEXT NOT NULL, `revision` INTEGER NOT NULL, `title` TEXT NOT NULL, `lifecycle` TEXT NOT NULL, `version` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`spaceId`,`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_fitness_plans_spaceId_lifecycle` ON `fitness_plans` (`spaceId`, `lifecycle`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `fitness_plan_exercises` (`spaceId` TEXT NOT NULL, `planId` TEXT NOT NULL, `position` INTEGER NOT NULL, `exerciseId` TEXT NOT NULL, `exerciseRevision` INTEGER NOT NULL, PRIMARY KEY(`spaceId`,`planId`,`position`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_fitness_plan_exercises_spaceId_planId` ON `fitness_plan_exercises` (`spaceId`, `planId`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `fitness_sessions` (`spaceId` TEXT NOT NULL, `id` TEXT NOT NULL, `title` TEXT NOT NULL, `observedOn` TEXT, `durationMinutes` INTEGER, `source` TEXT NOT NULL, `planId` TEXT, `planRevision` INTEGER, `completedAt` INTEGER, `lifecycle` TEXT NOT NULL, `version` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`spaceId`,`id`))")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_fitness_sessions_spaceId_lifecycle` ON `fitness_sessions` (`spaceId`, `lifecycle`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_fitness_sessions_spaceId_completedAt` ON `fitness_sessions` (`spaceId`, `completedAt`)")
        db.execSQL("CREATE TABLE IF NOT EXISTS `fitness_session_snapshots` (`spaceId` TEXT NOT NULL, `sessionId` TEXT NOT NULL, `schemaVersion` INTEGER NOT NULL, `payloadJson` TEXT NOT NULL, PRIMARY KEY(`spaceId`,`sessionId`))")
    }
}
