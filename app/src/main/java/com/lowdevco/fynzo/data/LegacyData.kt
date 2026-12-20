package com.lowdevco.fynzo.data

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * v2 kept goals in their own table with a typed-in "saved" number, and FDs as manual assets. v3 makes
 * both real accounts so money can be transferred in and out. Moves old rows over; safe to run twice.
 * Used by the 2 -> 3 upgrade and after restoring a v1/v2 backup.
 */
fun moveLegacyGoalsAndFds(db: SupportSQLiteDatabase) {
    val currency = "COALESCE((SELECT currency FROM accounts WHERE deletedAt IS NULL ORDER BY createdAt LIMIT 1), 'INR')"
    // A synced v2 row may be a newer edit (or deletion) of an account moved earlier: apply it before
    // INSERT OR IGNORE skips it. (Correlated subqueries: UPSERT needs SQLite 3.24, minSdk 26 has 3.18.)
    db.execSQL(
        """UPDATE accounts SET
             name = (SELECT g.name FROM goals g WHERE g.id = accounts.id),
             openingBalance = (SELECT g.savedAmount FROM goals g WHERE g.id = accounts.id),
             targetAmount = (SELECT g.targetAmount FROM goals g WHERE g.id = accounts.id),
             deadline = (SELECT g.deadline FROM goals g WHERE g.id = accounts.id),
             deletedAt = (SELECT g.deletedAt FROM goals g WHERE g.id = accounts.id),
             updatedAt = (SELECT g.updatedAt FROM goals g WHERE g.id = accounts.id)
           WHERE id IN (SELECT g.id FROM goals g WHERE g.updatedAt > accounts.updatedAt)"""
    )
    db.execSQL(
        """UPDATE accounts SET
             name = (SELECT f.name FROM assets f WHERE f.id = accounts.id),
             openingBalance = (SELECT f.value FROM assets f WHERE f.id = accounts.id),
             deletedAt = (SELECT f.deletedAt FROM assets f WHERE f.id = accounts.id),
             updatedAt = (SELECT f.updatedAt FROM assets f WHERE f.id = accounts.id)
           WHERE id IN (SELECT f.id FROM assets f WHERE f.kind = 'FD' AND f.updatedAt > accounts.updatedAt)"""
    )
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
