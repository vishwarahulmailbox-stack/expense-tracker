package com.expensetracker.sms

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.YearMonth

/** A phone with the very first version of the database must upgrade to the latest without losing data. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DbUpgradeTest {
    @Test fun upgradesFromVersion1() {
        val ctx = RuntimeEnvironment.getApplication()
        val file = ctx.getDatabasePath("upgrade_v1.db")
        file.parentFile?.mkdirs(); file.delete()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("""CREATE TABLE txns(id INTEGER PRIMARY KEY AUTOINCREMENT, sms_key TEXT UNIQUE, amount REAL NOT NULL, is_debit INTEGER NOT NULL, merchant TEXT NOT NULL, account TEXT, category TEXT NOT NULL, ts INTEGER NOT NULL, body TEXT NOT NULL, note TEXT NOT NULL DEFAULT '', ignored INTEGER NOT NULL DEFAULT 0)""")
            db.execSQL("CREATE INDEX idx_ts ON txns(ts)")
            db.execSQL("CREATE TABLE budgets(category TEXT PRIMARY KEY, amount REAL NOT NULL)")
            db.execSQL("CREATE TABLE rules(merchant TEXT PRIMARY KEY, category TEXT NOT NULL)")
            db.insert("txns", null, ContentValues().apply {
                put("sms_key", "HDFCBK|1|10"); put("amount", 250.0); put("is_debit", 1); put("merchant", "Swiggy")
                put("account", "1234"); put("category", "Food"); put("ts", System.currentTimeMillis())
                put("body", "Rs 250 debited from A/c XX1234 to Swiggy")
            })
            db.insert("budgets", null, ContentValues().apply { put("category", "Food"); put("amount", 5000.0) })
            db.insert("rules", null, ContentValues().apply { put("merchant", "swiggy"); put("category", "Food") })
            db.version = 1
        }

        val db = Db.openFile(ctx, "upgrade_v1.db")
        assertEquals(9, db.readableDatabase.version)
        val all = db.allTxns()
        assertEquals(1, all.size)
        assertEquals("Swiggy", all[0].merchant)
        assertEquals(250.0, all[0].amount, 0.01)
        // Old budgets apply to every month, past and future.
        assertEquals(5000.0, db.budgets(YearMonth.now())["Food"]!!, 0.01)
        assertEquals(5000.0, db.budgets(YearMonth.of(2020, 1))["Food"]!!, 0.01)
        assertTrue(db.goals().isEmpty())
        db.setManualBalance("HDFC|1234", 100.0)
        db.saveGoal(Goal(name = "Bike", target = 90000.0))
        assertTrue(db.categories().isNotEmpty())
        db.close()
    }
}
