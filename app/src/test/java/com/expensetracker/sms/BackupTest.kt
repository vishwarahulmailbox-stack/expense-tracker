package com.expensetracker.sms

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Backup → wipe → restore brings everything back; a wrong password changes nothing. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class BackupTest {
    private val ctx: Context get() = RuntimeEnvironment.getApplication()

    @Test fun roundTrip() {
        val db = Db.get(ctx)
        db.clearAll()
        db.insert(Txn(smsKey = "b1", amount = 249.0, isDebit = true, merchant = "Swiggy", account = "1234", category = "Food", timestamp = 1_700_000_000_000, body = "Rs 249 debited", tags = listOf("Office")))
        db.setRule("Vikas", "Junk Food")
        db.setBudget(Categories.TOTAL, 30000.0)
        ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putString("my_names", "Rahul V").putStringSet("recurring_dismissed", setOf("netflix")).commit()

        val file = Backup.export(ctx, "secret123")
        assertFalse(String(file, Charsets.ISO_8859_1).contains("Swiggy")) // encrypted, not readable

        db.clearAll()
        ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().clear().commit()
        assertTrue(db.allTxns().isEmpty())

        val bad = runCatching { Backup.restore(ctx, file, "wrong-pass") }.exceptionOrNull()
        assertTrue(bad is Backup.WrongPassword)
        assertTrue(db.allTxns().isEmpty())

        val s = Backup.restore(ctx, file, "secret123")
        assertEquals(1, s.txns)
        val t = db.allTxns().single()
        assertEquals("Swiggy", t.merchant)
        assertEquals(listOf("Office"), t.tags)
        assertEquals("Junk Food", db.ruleFor("Vikas Yadav"))
        assertEquals(30000.0, db.budgets()[Categories.TOTAL]!!, 0.01)
        val p = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE)
        assertEquals("Rahul V", p.getString("my_names", null))
        assertEquals(setOf("netflix"), p.getStringSet("recurring_dismissed", null))
    }

    @Test fun notABackup() {
        val e = runCatching { Backup.restore(ctx, "hello world, not a backup at all....................".toByteArray(), "x") }.exceptionOrNull()
        assertTrue(e is Backup.BadFile)
    }
}
