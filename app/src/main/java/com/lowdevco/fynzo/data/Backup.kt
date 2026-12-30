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
fun exportBackup(db: FynzoDatabase): String = db.runInTransaction(java.util.concurrent.Callable {
    snapshot(db)
})

private fun snapshot(db: FynzoDatabase): String {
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
    val tables = validateTables(db, root)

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

// All supported schemas are additive. Require even empty arrays and explicit nulls
// as written by exportBackup, but exclude fields introduced after the source version.
internal fun validateTables(db: FynzoDatabase, root: JSONObject): JSONObject {
    val version = root.opt("schemaVersion") as? Int ?: throw BackupException("Missing backup version.")
    val sql = db.openHelper.readableDatabase
    if (version !in 1..sql.version) throw BackupException("Unsupported backup version.")
    val tables = root.optJSONObject("tables") ?: throw BackupException("Missing backup tables.")
    val required = if (version == 1) Tables.take(6) else Tables
    if (tables.length() != required.size) throw BackupException("Incomplete backup.")
    for (table in required) {
        var at: JSONObject? = null
        var index = -1
        fun invalid(): Nothing {
            val label = at?.let { r -> listOf("name", "person").firstNotNullOfOrNull { r.optString(it).ifBlank { null } } }
            val where = if (index < 0) "" else " (record ${index + 1}${label?.let { ": \"$it\"" } ?: ""})"
            throw BackupException("Invalid or incomplete $table data$where.")
        }
        val rows = tables.optJSONArray(table) ?: invalid()
        val omitted = buildSet {
            if (table == "accounts") {
                if (version < 9) add("color")
                if (version < 7) addAll(listOf("loanTotal", "loanMonths"))
                if (version < 2) addAll(listOf("statementDay", "dueDay"))
                if (version < 3) addAll(listOf("creditLimit", "securedByFdId", "fdLimitPercent",
                    "interestRate", "startDate", "maturityDate", "targetAmount", "deadline"))
            }
            if (table == "categories" && version < 8) add("icon")
            if (table == "subscriptions") {
                if (version < 2) addAll(listOf("type", "categoryId", "remaining", "autoAdd"))
                if (version < 4) add("totalPayments")
                if (version < 5) addAll(listOf("anchorDay", "finalExtra"))
                if (version < 6) add("loanAccountId")
            }
        }
        val columns = mutableMapOf<String, String>()
        val mandatory = mutableSetOf<String>()
        sql.query("PRAGMA table_info($table)").use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1)
                if (name in omitted) continue
                columns[name] = cursor.getString(2)
                if (cursor.getInt(3) == 1) mandatory.add(name)
            }
        }
        val ids = mutableSetOf<String>()
        for (i in 0 until rows.length()) {
            index = i
            val row = rows.optJSONObject(i) ?: invalid()
            at = row
            if (row.length() != columns.size || row.optString("id").isBlank() || !ids.add(row.optString("id"))) invalid()
            for ((name, type) in columns) {
                val value = row.opt(name) ?: invalid()
                when {
                    value === JSONObject.NULL -> if (name in mandatory) invalid()
                    type == "INTEGER" -> if (value !is Long && value !is Int) invalid()
                    else -> if (value !is String) invalid()
                }
            }
            when (table) {
                "accounts" -> {
                    if (!row.isNull("loanTotal") && row.optLong("loanTotal") <= 0) invalid()
                    if (!row.isNull("loanMonths") && row.optLong("loanMonths") !in 1L..600L) invalid()
                    if (AccountType.entries.none { it.name == row.optString("type") }) invalid()
                    if (runCatching { java.util.Currency.getInstance(row.getString("currency")) }.isFailure) invalid()
                }
                "categories" -> if (CategoryType.entries.none { it.name == row.optString("type") }) invalid()
                "transactions" -> if (TxnType.entries.none { it.name == row.optString("type") }) invalid()
                "debts" -> if (DebtDirection.entries.none { it.name == row.optString("direction") }) invalid()
                "assets" -> if (AssetKind.entries.none { it.name == row.optString("kind") }) invalid()
            }
            if (table == "subscriptions") {
                if (version >= 2 && row.optString("type") !in listOf("EXPENSE", "INCOME")) invalid()
                val extra = row.optLong("finalExtra", 0)
                if (!row.isNull("anchorDay") && row.optLong("anchorDay") !in 1L..31L) invalid()
                if (extra !in 0L..599L || row.optLong("amount") !in 1L..(Long.MAX_VALUE - extra)) invalid()
                if (Cycle.entries.none { it.name == row.optString("cycle") }) invalid()
            }
        }
    }
    return tables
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
