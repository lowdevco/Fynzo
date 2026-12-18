package com.lowdevco.fynzo.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v2 kept goals in their own table with a typed-in "saved" number, and FDs as manual assets. v3 makes
 * both real accounts so money can be transferred in and out. Moves old rows over; safe to run twice.
 * Used by the 2 -> 3 upgrade and after restoring a v1/v2 backup.
 */
fun moveLegacyGoalsAndFds(db: SupportSQLiteDatabase) {
    val currency = "COALESCE((SELECT currency FROM accounts LIMIT 1), 'INR')"
    db.execSQL(
        """INSERT OR IGNORE INTO accounts (id, name, type, openingBalance, currency, createdAt, updatedAt, deletedAt, targetAmount, deadline)
           SELECT id, name, 'GOAL', savedAmount, $currency, updatedAt, updatedAt, deletedAt, targetAmount, deadline FROM goals"""
    )
    db.execSQL("DELETE FROM goals")
    // v2 never stored an FD start date; the day it was last edited (UTC) is the best guess. Users can correct it.
    db.execSQL(
        """INSERT OR IGNORE INTO accounts (id, name, type, openingBalance, currency, createdAt, updatedAt, deletedAt, startDate)
           SELECT id, name, 'FD', value, $currency, updatedAt, updatedAt, deletedAt, updatedAt / 86400000 FROM assets WHERE kind = 'FD'"""
    )
    db.execSQL("DELETE FROM assets WHERE kind = 'FD'")
}

val Migration2To3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (column in listOf(
            "creditLimit INTEGER", "securedByFdId TEXT", "fdLimitPercent INTEGER", "interestRate INTEGER",
            "startDate INTEGER", "maturityDate INTEGER", "targetAmount INTEGER", "deadline INTEGER",
        )) db.execSQL("ALTER TABLE accounts ADD COLUMN $column")
        moveLegacyGoalsAndFds(db)
    }
}
