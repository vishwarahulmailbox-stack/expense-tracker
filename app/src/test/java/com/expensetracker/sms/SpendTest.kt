package com.expensetracker.sms

import org.junit.Assert.assertEquals
import org.junit.Test

class SpendTest {
    private var id = 1L
    private fun t(amount: Double, merchant: String, cat: String, debit: Boolean = true, ts: Long = id * 1000, ignored: Boolean = false) =
        Txn(id = id++, smsKey = "k$id", amount = amount, isDebit = debit, merchant = merchant, account = "1", category = cat, timestamp = ts, body = "", ignored = ignored)

    @Test fun refundLowersSpendNotIncome() {
        val list = listOf(
            t(2000.0, "Amazon", "Shopping"),
            t(500.0, "Swiggy", "Food"),
            t(2000.0, "AMAZON", REFUND, debit = false),
            t(50000.0, "Acme", "Salary", debit = false),
            t(9000.0, "Me", Categories.SELF, debit = false, ignored = true),
        )
        assertEquals(500.0, Spend.spent(list), 0.01)
        assertEquals(50000.0, Spend.income(list), 0.01)
        assertEquals(mapOf("Food" to 500.0), Spend.byCategory(list)) // Shopping fully refunded
    }

    @Test fun unmatchedRefundOnlyLowersTotal() {
        val list = listOf(t(1000.0, "Croma", "Electronics"), t(300.0, "Paytm Cashback", REFUND, debit = false))
        assertEquals(700.0, Spend.spent(list), 0.01)
        assertEquals(1000.0, Spend.byCategory(list)["Electronics"]!!, 0.01)
    }

    @Test fun cardBillPaymentCreditIsOwnTransfer() {
        assertEquals(Categories.SELF, Categorizer.incomeCategory("HDFC Bank", "PAYMENT OF Rs 15,000.00 RECEIVED TOWARDS YOUR CREDIT CARD ENDING 8422 ON 02-12-2026"))
        assertEquals(Categories.SELF, Categorizer.incomeCategory("ICICI", "Dear Customer, payment of INR 4,500 has been credited to your card ending 1234. Thank you"))
        assertEquals(REFUND, Categorizer.incomeCategory("Amazon", "Refund of Rs 499.00 credited to your credit card ending 8422"))
        assertEquals("Salary", Categorizer.incomeCategory("Acme", "Rs 50,000 credited to A/c XX12 towards SALARY NOV"))
    }
}
