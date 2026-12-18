package com.lowdevco.fynzo.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject

/** Creates a real database file at an old schema [version] from its exported JSON, then runs [fill] on it. */
fun createOldDatabase(context: Context, name: String, version: Int, fill: (SQLiteDatabase) -> Unit) {
    context.deleteDatabase(name)
    val schema = InstrumentationRegistry.getInstrumentation().context.assets
        .open("com.lowdevco.fynzo.data.FynzoDatabase/$version.json").use { JSONObject(it.readBytes().decodeToString()) }
        .getJSONObject("database")
    SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(name), null).use { db ->
        val entities = schema.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val e = entities.getJSONObject(i)
            val table = e.getString("tableName")
            db.execSQL(e.getString("createSql").replace("\${TABLE_NAME}", table))
            e.optJSONArray("indices")?.let { idx ->
                for (j in 0 until idx.length()) db.execSQL(idx.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = schema.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        fill(db)
        db.version = version
    }
}
