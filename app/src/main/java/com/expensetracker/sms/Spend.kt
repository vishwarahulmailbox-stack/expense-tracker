package com.expensetracker.sms

/** Money paid back to you (refund, cashback, reversal): it lowers spending, it isn't income. */
const val REFUND = "Refund & cashback"

val Txn.isRefund: Boolean get() = !isDebit && !ignored && category == REFUND

/**
 * One place that decides what counts as spent and earned, so Home, budgets, trends,
 * recap, PDF and alerts all agree.
 */
object Spend {
    /**
     * "Track cash as a wallet" (Settings): an ATM withdrawal is money moved to your pocket, not spent;
     * what you then pay in cash (added by hand, account "Cash") is the spending.
     */
    @Volatile var cashWallet = false
    const val CASH_BODY = "Added manually · paid in cash"
    fun isCashSpend(t: Txn) = t.isDebit && t.smsKey == null && t.body == CASH_BODY

    private fun counted(t: Txn) = !t.ignored && t.category != Categories.SELF && !(cashWallet && t.isDebit && t.category == "ATM/Cash")

    fun debits(txns: List<Txn>) = txns.filter { it.isDebit && counted(it) }
    fun refunds(txns: List<Txn>) = txns.filter { it.isRefund }

    /** Debits minus refunds, never below zero. */
    fun spent(txns: List<Txn>): Double =
        (debits(txns).sumOf { it.amount } - refunds(txns).sumOf { it.amount }).coerceAtLeast(0.0)

    /** Credits that are real income: not refunds, not your own transfers. */
    fun income(txns: List<Txn>): Double = incomeTxns(txns).sumOf { it.amount }
    fun incomeTxns(txns: List<Txn>) = txns.filter { !it.isDebit && counted(it) && !it.isRefund }

    /**
     * Spending per category. Each refund comes off the category of the payment it refunds
     * (same merchant, looked up in [history]); refunds that can't be matched only lower the total.
     */
    fun byCategory(txns: List<Txn>, history: List<Txn> = txns): Map<String, Double> {
        val out = debits(txns).groupBy { it.category }.mapValues { e -> e.value.sumOf { it.amount } }.toMutableMap()
        refunds(txns).forEach { r ->
            val cat = refundCategory(r, history) ?: return@forEach
            val v = out[cat] ?: return@forEach
            out[cat] = (v - r.amount).coerceAtLeast(0.0)
        }
        return out.filterValues { it > 0.0 }
    }

    /** Category of the earlier payment this refund belongs to, if one can be found. */
    fun refundCategory(r: Txn, history: List<Txn>): String? =
        history.asSequence()
            .filter { it.isDebit && counted(it) && it.timestamp <= r.timestamp && MerchantMatch.matches(it.merchant, r.merchant) }
            .maxByOrNull { it.timestamp }?.category

    fun incomeByCategory(txns: List<Txn>): Map<String, Double> =
        incomeTxns(txns).groupBy { it.category }.mapValues { e -> e.value.sumOf { it.amount } }
}
