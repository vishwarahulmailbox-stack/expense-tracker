package com.expensetracker.sms

import android.content.Context
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Made-up transactions so you (or a Play reviewer) can try the app without giving SMS access.
 * Every row is marked "sample|…" and is removed with "Remove sample data" in Settings.
 */
object SampleData {
    const val PREF = "sample_mode"
    private const val KEY = "sample|"

    private data class S(val merchant: String, val category: String, val min: Int, val max: Int, val perMonth: Int)

    private val spends = listOf(
        S("Swiggy", "Food", 180, 650, 6), S("Zomato", "Food", 200, 700, 4), S("Chai Point", "Food", 60, 180, 5),
        S("BigBasket", "Groceries", 600, 2400, 3), S("DMart", "Groceries", 900, 3200, 2),
        S("Uber", "Travel", 120, 480, 5), S("Indian Oil", "Fuel", 500, 2000, 2),
        S("Amazon", "Shopping", 300, 3500, 2), S("Myntra", "Shopping", 700, 2500, 1),
        S("Apollo Pharmacy", "Health", 150, 900, 1), S("PVR Cinemas", "Entertainment", 300, 900, 1),
    )
    private val monthly = listOf(
        Triple("Netflix", "Entertainment", 649.0), Triple("Airtel Postpaid", "Bills", 599.0),
        Triple("Spotify", "Entertainment", 119.0), Triple("House Rent", "Rent", 18000.0),
    )

    fun load(ctx: Context) {
        val db = Db.get(ctx)
        val rnd = Random(42)
        val today = LocalDate.now()
        var n = 0
        fun ts(d: LocalDate) = d.atTime(9 + rnd.nextInt(12), rnd.nextInt(60)).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        fun add(merchant: String, cat: String, amt: Double, d: LocalDate, debit: Boolean = true, acct: String = "4821", bank: String = "HDFC Bank") {
            if (d.isAfter(today)) return
            db.insert(
                Txn(
                    smsKey = KEY + (n++), amount = amt, isDebit = debit, merchant = merchant, account = acct,
                    category = cat, timestamp = ts(d), body = "Sample transaction (not a real SMS)",
                    bank = bank, acctType = AcctType.BANK, balance = if (debit) null else 84_250.0, source = "bank", aiReviewed = true,
                ),
            )
        }
        for (back in 2 downTo 0) {
            val m = today.minusMonths(back.toLong()).withDayOfMonth(1)
            val days = m.lengthOfMonth()
            add("Acme Technologies", "Salary", 85_000.0, m.withDayOfMonth(1), debit = false)
            monthly.forEachIndexed { i, (name, cat, amt) -> add(name, cat, amt, m.withDayOfMonth(3 + i * 2)) }
            spends.forEach { s ->
                repeat(s.perMonth) {
                    add(s.merchant, s.category, (s.min + rnd.nextInt(s.max - s.min)).toDouble(), m.withDayOfMonth(1 + rnd.nextInt(days)))
                }
            }
            add("ATM Withdrawal", "ATM/Cash", 3000.0, m.withDayOfMonth(12))
            add("Rahul Sharma", "Transfers", 1500.0, m.withDayOfMonth(20), acct = "9917", bank = "ICICI Bank")
        }
        db.setBudget(Categories.TOTAL, 60_000.0, java.time.YearMonth.from(today.minusMonths(2)))
        db.setBudget("Food", 6_000.0, java.time.YearMonth.from(today.minusMonths(2)))
        ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putBoolean(PREF, true).putBoolean("imported", true).apply()
        DataBus.bump()
    }

    fun remove(ctx: Context) {
        Db.get(ctx).writableDatabase.delete("txns", "sms_key LIKE ?", arrayOf("$KEY%"))
        ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).edit().putBoolean(PREF, false).putBoolean("imported", false).apply()
        DataBus.bump()
    }

    fun isOn(ctx: Context) = ctx.getSharedPreferences("prefs", Context.MODE_PRIVATE).getBoolean(PREF, false)
}
