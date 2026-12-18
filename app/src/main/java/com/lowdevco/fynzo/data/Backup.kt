package com.lowdevco.fynzo.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Every table in the backup, parents first. Rows are copied column-for-column, deleted rows included. */
internal val Tables = listOf(
    "accounts", "categories", "transactions", "budgets", "goals", "subscriptions", "debts", "debt_payments", "assets",
)
internal const val FORMAT = "fynzo-backup"

class BackupException(message: String) : Exception(message)

/** The whole database as JSON text. */
fun exportBackup(db: FynzoDatabase): String {
    val sql = db.openHelper.readableDatabase
    val tables = JSONObject()
    for (table in Tables) {
        val rows = JSONArray()
        sql.query("SELECT * FROM $table").use { c ->
            while (c.moveToNext()) {
                val row = JSONObject()
                for (i in 0 until c.columnCount) {
                    row.put(
                        c.getColumnName(i),
                        when (c.getType(i)) {
                            Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                            Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                            else -> c.getString(i)
                        },
                    )
                }
                rows.put(row)
            }
        }
        tables.put(table, rows)
    }
    return JSONObject()
        .put("format", FORMAT)
        .put("schemaVersion", db.openHelper.readableDatabase.version)
        .put("exportedAt", now())
        .put("tables", tables)
        .toString()
}

/**
 * Replaces everything in the app with the backup in [json]. All or nothing: if the file is
 * not a Fynzo backup or any row fails to insert, the current data is left untouched.
 */
fun restoreBackup(db: FynzoDatabase, json: String) {
    val root = try {
        JSONObject(json)
    } catch (e: JSONException) {
        throw BackupException("This file isn't a Fynzo backup.")
    }
    if (root.optString("format") != FORMAT) throw BackupException("This file isn't a Fynzo backup.")
    val sql = db.openHelper.writableDatabase
    if (root.optInt("schemaVersion") > sql.version) {
        throw BackupException("This backup is from a newer version of Fynzo. Update the app first.")
    }
    val tables = root.optJSONObject("tables") ?: throw BackupException("The backup has no data.")

    db.runInTransaction {
        // Children first so nothing points at a deleted row mid-way.
        for (table in Tables.reversed()) sql.execSQL("DELETE FROM $table")
        for (table in Tables) {
            val rows = tables.optJSONArray(table) ?: continue
            for (i in 0 until rows.length()) {
                val values = rowValues(rows.getJSONObject(i), table)
                try {
                    sql.insert(table, SQLiteDatabase.CONFLICT_ABORT, values)
                } catch (e: android.database.SQLException) {
                    throw BackupException("The backup is damaged ($table could not be restored).")
                }
            }
        }
        // Older backups still have goals and FD assets in their v2 form.
        if (root.optInt("schemaVersion") < 3) moveLegacyGoalsAndFds(sql)
    }
}

/** One exported row back into insertable values. */
internal fun rowValues(row: JSONObject, table: String): ContentValues {
    val values = ContentValues()
    for (key in row.keys()) {
        when (val v = row.get(key)) {
            JSONObject.NULL -> values.putNull(key)
            is Int -> values.put(key, v.toLong())
            is Long -> values.put(key, v)
            is String -> values.put(key, v)
            else -> throw BackupException("The backup has an unexpected value in $table.")
        }
    }
    return values
}
