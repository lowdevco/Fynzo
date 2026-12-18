package com.lowdevco.fynzo.data

import android.database.sqlite.SQLiteDatabase
import org.json.JSONException
import org.json.JSONObject

/**
 * Merges another device's snapshot (same JSON as a backup) into this database, row by row:
 * whichever copy of a row was edited last wins. Deletions travel too, because they are edits
 * (deletedAt is set). Returns how many local rows changed. All or nothing.
 */
fun mergeSnapshot(db: FynzoDatabase, json: String): Int {
    val root = try {
        JSONObject(json)
    } catch (e: JSONException) {
        throw BackupException("The synced file is damaged.")
    }
    if (root.optString("format") != FORMAT) throw BackupException("The synced file isn't Fynzo data.")
    val sql = db.openHelper.writableDatabase
    val version = root.optInt("schemaVersion")
    if (version > sql.version) throw BackupException("Another phone uses a newer Fynzo. Update this app to keep syncing.")
    val tables = root.optJSONObject("tables") ?: return 0
    var changed = 0
    db.runInTransaction {
        for (table in Tables) {
            val rows = tables.optJSONArray(table) ?: continue
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val id = row.optString("id")
                val remoteTime = row.optLong("updatedAt")
                val localTime = sql.query("SELECT updatedAt FROM $table WHERE id = ?", arrayOf(id)).use { c ->
                    if (c.moveToFirst()) c.getLong(0) else null
                }
                if (localTime == null || remoteTime > localTime) {
                    // shortcut: two phones adding a budget for the same category and month keep the one merged last.
                    sql.insert(table, SQLiteDatabase.CONFLICT_REPLACE, rowValues(row, table))
                    changed++
                }
            }
        }
        if (version < 3) moveLegacyGoalsAndFds(sql)
    }
    return changed
}
