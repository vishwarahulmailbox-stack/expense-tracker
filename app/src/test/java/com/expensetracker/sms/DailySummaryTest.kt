package com.expensetracker.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DailySummaryTest {
    private val day = LocalDate.of(2026, 12, 2)
    private fun t(amount: Double, cat: String, date: LocalDate = day, debit: Boolean = true, ignored: Boolean = false) = Txn(
        id = amount.toLong(), smsKey = null, amount = amount, isDebit = debit, merchant = "M", account = "1234", category = cat,
        timestamp = date.atTime(13, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), body = "", ignored = ignored,
    )

    @Test fun summarisesTodayOnly() {
        val (title, text) = DailySummary.message(
            listOf(t(500.0, "Food"), t(300.0, "Travel"), t(200.0, "Food"), t(999.0, "Food", day.minusDays(1)),
                t(5000.0, "Salary", debit = false), t(700.0, Categories.SELF, ignored = true)),
            day,
        )
        assertEquals("Today you spent ${fmt(1000.0)}", title)
        assertTrue(text.startsWith("3 payments · Food ${fmt(700.0)}, Travel ${fmt(300.0)}"))
    }

    @Test fun noSpendDay() {
        assertEquals("No spends tracked today", DailySummary.message(emptyList(), day).first)
    }
}
