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
    val tables = validateTables(db, root)
    var changed = 0
    db.runInTransaction {
        for (table in Tables) {
            val rows = tables.optJSONArray(table) ?: continue
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val id = row.optString("id")
                val remoteTime = row.optLong("updatedAt")
                var localTime: Long? = null
                var localCanon = ""
                sql.query("SELECT * FROM $table WHERE id = ?", arrayOf(id)).use { c ->
                    if (c.moveToFirst()) {
                        localTime = c.getLong(c.getColumnIndexOrThrow("updatedAt"))
                        localCanon = row.keys().asSequence().sorted().joinToString("\u0000") { k ->
                            val i = c.getColumnIndex(k)
                            if (i < 0 || c.isNull(i)) "null" else c.getString(i)
                        }
                    }
                }
                // Same timestamp on both phones: both must keep the same copy, so the larger content wins.
                val remoteCanon = row.keys().asSequence().sorted().joinToString("\u0000") { row.get(it).toString() }
                val lt = localTime
                if (lt == null || remoteTime > lt || (remoteTime == lt && remoteCanon > localCanon)) {
                    // Separate devices can create distinct IDs for the same unique budget.
                    if (table == "budgets") {
                        val winner = sql.query(
                            "SELECT id, updatedAt FROM budgets WHERE categoryId = ? AND month = ?",
                            arrayOf(row.getString("categoryId"), row.getString("month"))
                        ).use { c ->
                            c.moveToFirst() && (c.getLong(1) > remoteTime ||
                                (c.getLong(1) == remoteTime && c.getString(0) >= id))
                        }
                        if (winner) continue
                    }
                    // An older app sends fewer columns: update only those, so newer columns aren't wiped.
                    if (lt == null) sql.insert(table, SQLiteDatabase.CONFLICT_REPLACE, rowValues(row, table))
                    else sql.update(table, SQLiteDatabase.CONFLICT_REPLACE, rowValues(row, table), "id = ?", arrayOf(id))
                    changed++
                }
            }
        }
        if (version < 3) moveLegacyGoalsAndFds(sql)
    }
    return changed
}
