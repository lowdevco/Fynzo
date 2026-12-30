package com.lowdevco.fynzo.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lowdevco.fynzo.ui.categories.CategoryIcons
import com.lowdevco.fynzo.ui.categories.iconFor
import com.lowdevco.fynzo.ui.categories.lastEmoji
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CategoryIconTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun upgradeFromV7KeepsCategoriesAndV7BackupsStillRestore() = runBlocking {
        val name = "upgrade-v7.db"
        createOldDatabase(context, name, 7) {
            it.execSQL("INSERT INTO categories (id, name, type, color, updatedAt) VALUES ('default-expense-food', 'Food', 'EXPENSE', 1, 0)")
        }
        val db = FynzoDatabase.build(context, name)
        try {
            val food = db.categories().observeAll().first().single()
            assertNull(food.icon)
            assertEquals("food", iconFor(food.icon, food.id))

            db.categories().upsert(food.copy(icon = "🍕", updatedAt = 1))
            val backup = exportBackup(db)
            val old = JSONObject(backup).put("schemaVersion", 7)
            old.getJSONObject("tables").getJSONArray("categories").getJSONObject(0).run { remove("icon"); put("name", "Meals"); put("updatedAt", 2) }

            // An older phone's edit renames it but keeps the icon chosen here.
            mergeSnapshot(db, old.toString())
            assertEquals(listOf("Meals", "🍕"), db.categories().observeAll().first().single().let { listOf(it.name, it.icon) })
            restoreBackup(db, old.toString())
            assertNull(db.categories().observeAll().first().single().icon)
            restoreBackup(db, backup)
            assertEquals("🍕", db.categories().observeAll().first().single().icon)
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }

    @Test fun lastEmojiKeepsOneWholeEmoji() {
        assertEquals("😂", lastEmoji("😀😂"))
        assertEquals("👨‍👩‍👧", lastEmoji("👨‍👩‍👧")) // joined sequence stays whole
        assertEquals("❤️", lastEmoji("❤️ab "))
        assertNull(lastEmoji("abc 12"))
        assertNull(lastEmoji(""))
    }

    @Test fun everyBuiltInIconParses() {
        assertEquals(35, CategoryIcons.size)
        assertTrue(CategoryIcons.values.all { it.root.size == 1 })
    }
}
