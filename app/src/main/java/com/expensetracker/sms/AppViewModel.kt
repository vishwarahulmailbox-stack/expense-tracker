@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package com.expensetracker.sms

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

data class UiState(
    val month: YearMonth = YearMonth.now(),
    val txns: List<Txn> = emptyList(),
    val budgets: Map<String, Double> = emptyMap(),
    val accounts: List<Account> = emptyList(),
    val bills: List<Bill> = emptyList(),
    /** Every transaction (all months), for trends, drill-downs and recurring detection. */
    val all: List<Txn> = emptyList(),
    val recurring: List<RecurringSuggestion> = emptyList(),
    /** null = all accounts. */
    val accountFilter: String? = null,
    val busy: Boolean = false,
    val message: String? = null,
    /** Unspent part of last month's total budget, added to this month's (when rollover is on). */
    val carryOver: Double = 0.0,
    val goals: List<Goal> = emptyList(),
) {
    val active: List<Txn> get() = txns.filter { !it.ignored }
    /** Spent after refunds. */
    val spent: Double get() = Spend.spent(txns)
    val refunded: Double get() = Spend.refunds(txns).sumOf { it.amount }
    /** Income without refunds or own transfers. */
    val income: Double get() = Spend.income(txns)
    val byCategory: Map<String, Double> get() = Spend.byCategory(txns, all.ifEmpty { txns })
    val incomeByCategory: Map<String, Double> get() = Spend.incomeByCategory(txns)
    val selfTransfers: List<Txn> get() = txns.filter { it.category == Categories.SELF }
}

enum class ExportRange(val label: String, val fileTag: String) {
    THIS_MONTH("This month", "month"),
    LAST_3("Last 3 months", "3m"),
    LAST_12("Last 12 months", "12m"),
    THIS_YEAR("This year", "year"),
    ALL("Everything", "all");

    /** First day included; null = everything on the phone. */
    fun start(today: LocalDate): LocalDate? = when (this) {
        THIS_MONTH -> today.withDayOfMonth(1)
        LAST_3 -> today.minusMonths(3).plusDays(1)
        LAST_12 -> today.minusMonths(12).plusDays(1)
        THIS_YEAR -> today.withDayOfYear(1)
        ALL -> null
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val db = Db.get(app)
    private val prefs = app.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    var state by mutableStateOf(UiState())
        private set

    var myNames by mutableStateOf(SelfTransfer.namesText(app))
        private set

    // ---- Income privacy: hidden until the phone's screen lock is used; locks again when the app leaves the screen.
    /** First name for the greeting, from "Your names" in Settings. */
    val firstName: String?
        get() = myNames.split(',').firstOrNull()?.trim()?.split(' ')?.firstOrNull()
            ?.takeIf { it.length >= 2 }?.lowercase()?.replaceFirstChar { it.uppercase() }

    var dailyOn by mutableStateOf(DailySummary.isOn(app))
        private set
    var dailyMinutes by mutableStateOf(DailySummary.minutes(app))
        private set
    fun setDailySummary(on: Boolean, minutes: Int) {
        dailyOn = on; dailyMinutes = minutes
        DailySummary.set(getApplication(), on, minutes)
    }

    var hideIncome by mutableStateOf(prefs.getBoolean("hide_income", true))
        private set
    var incomeUnlocked by mutableStateOf(false)
        private set
    val incomeLocked: Boolean get() = hideIncome && !incomeUnlocked

    fun unlockIncome() { incomeUnlocked = true }
    fun lockIncome() { incomeUnlocked = false }
    fun setHideIncomePref(on: Boolean) {
        hideIncome = on
        prefs.edit().putBoolean("hide_income", on).apply()
    }

    var skipped by mutableStateOf<List<SkippedSms>>(emptyList())
        private set

    fun toast(msg: String) { state = state.copy(message = msg) }

    var appLock by mutableStateOf(prefs.getBoolean(MainActivity.PREF_APP_LOCK, false))
        private set
    fun setAppLockPref(on: Boolean) { appLock = on; prefs.edit().putBoolean(MainActivity.PREF_APP_LOCK, on).apply() }
    var hideInRecents by mutableStateOf(prefs.getBoolean(MainActivity.PREF_SECURE, false))
        private set
    fun setHideInRecentsPref(on: Boolean) { hideInRecents = on; prefs.edit().putBoolean(MainActivity.PREF_SECURE, on).apply() }

    init {
        // Many quick changes (an import, auto-save while typing) → one reload, not dozens.
        viewModelScope.launch { DataBus.version.debounce(150).collect { reload() } }
        // Load the on-device model in the background so the first suggestion is instant.
        viewModelScope.launch(Dispatchers.IO) { runCatching { CategoryAI.predict(app, "warm up") } }
        // v6: let the on-device AI sort existing "Others" once.
        if (prefs.getBoolean("imported", false) && !prefs.getBoolean("ai_v6", false)) {
            viewModelScope.launch {
                val n = withContext(Dispatchers.IO) { runCatching { CategoryAI.sortOthers(app) }.getOrDefault(0) }
                prefs.edit().putBoolean("ai_v6", true).apply()
                if (n > 0) state = state.copy(message = "AI sorted $n transactions from Others")
                DataBus.bump()
            }
        }
        // v8: SMS-text model + better payee reading ("Fvg: …", "wallet for …"): sort "Others" again.
        if (prefs.getBoolean("imported", false) && !prefs.getBoolean("ai_sms_v1", false)) {
            viewModelScope.launch {
                val n = withContext(Dispatchers.IO) { runCatching { CategoryAI.sortOthers(app, reparse = true) }.getOrDefault(0) }
                prefs.edit().putBoolean("ai_sms_v1", true).apply()
                if (n > 0) state = state.copy(message = "AI sorted $n more transactions from Others")
                DataBus.bump()
            }
        }
        // v11: card-bill payment credits were counted as income.
        if (!prefs.getBoolean("card_credit_v1", false)) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { db.fixCardPaymentCredits() } }
                prefs.edit().putBoolean("card_credit_v1", true).apply()
                DataBus.bump()
            }
        }
        // v10: category rules also match other spellings of the same payee ("Vikas" / "Vikas Yadav").
        if (!prefs.getBoolean("rule_variants_v1", false)) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { db.reapplyRules() } }
                prefs.edit().putBoolean("rule_variants_v1", true).apply()
                DataBus.bump()
            }
        }
        // v9: payment-app SMS (PhonePe, GPay…) now take the bank of their account, so income and spends
        // show under the right account in filters.
        if (!prefs.getBoolean("bank_fill_v1", false)) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { runCatching { db.fillMissingBanks() } }
                prefs.edit().putBoolean("bank_fill_v1", true).apply()
                DataBus.bump()
            }
        }
        // v4 upgrade: re-read the inbox with the new filters (recovers mandate debits etc.),
        // fill the skipped list and remove payment-app duplicates.
        if (prefs.getBoolean("imported", false) && !prefs.getBoolean("rescan_v4", false)) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) {
                    SmsImporter.importInbox(app, 365)
                    Dedupe.scanAll(app)
                }
                prefs.edit().putBoolean("rescan_v4", true).apply()
                DataBus.bump()
            }
        }
        // One-time pass after upgrading: find self transfers in already-saved data.
        if (!prefs.getBoolean("self_scan_v2", false)) {
            viewModelScope.launch {
                withContext(Dispatchers.IO) { SelfTransfer.scanAll(app) }
                prefs.edit().putBoolean("self_scan_v2", true).apply()
                DataBus.bump()
            }
        }
    }

    private fun reload() {
        val m = state.month
        viewModelScope.launch {
            val data = withContext(Dispatchers.IO) {
                SpendWidget.refresh(getApplication())
                val all = db.allTxns()
                val bills = db.bills()
                val dismissed = prefs.getStringSet("recurring_dismissed", emptySet()).orEmpty()
                val billKeys = bills.flatMap { listOfNotNull(Insights.merchantKey(it.name), it.hint?.let(Insights::merchantKey)) }.toSet()
                val recurring = runCatching {
                    Insights.detectRecurring(all, java.time.LocalDate.now(), { k -> billKeys.any { b -> b.isNotEmpty() && (k.contains(b) || b.contains(k)) } }, dismissed)
                }.getOrDefault(emptyList())
                // One full read of the table, shared by the month view, accounts and insights.
                val (start, end) = Db.monthRange(m)
                val month = all.filter { it.timestamp in start until end }
                val budgets = db.budgets(m)
                // Rollover: what was left of last month's total budget is added to this month's.
                val carry = if (prefs.getBoolean("budget_rollover", false)) {
                    val prevM = m.minusMonths(1)
                    db.budgets(prevM)[Categories.TOTAL]?.let { pb ->
                        val (ps, pe) = Db.monthRange(prevM)
                        (pb - Spend.spent(all.filter { it.timestamp in ps until pe })).coerceAtLeast(0.0)
                    } ?: 0.0
                } else 0.0
                listOf(month, budgets, db.categories(), db.accounts(m, all), bills, all, recurring, carry, db.goals())
            }
            @Suppress("UNCHECKED_CAST")
            Categories.set(data[2] as List<CategoryDef>)
            @Suppress("UNCHECKED_CAST")
            if (state.month == m) {
                state = state.copy(
                    txns = data[0] as List<Txn>,
                    budgets = data[1] as Map<String, Double>,
                    accounts = data[3] as List<Account>,
                    bills = data[4] as List<Bill>,
                    all = data[5] as List<Txn>,
                    recurring = data[6] as List<RecurringSuggestion>,
                    carryOver = data[7] as Double,
                    goals = data[8] as List<Goal>,
                )
            }
        }
    }

    fun prevMonth() {
        state = state.copy(month = state.month.minusMonths(1))
        reload()
    }

    fun nextMonth() {
        if (state.month < YearMonth.now()) {
            state = state.copy(month = state.month.plusMonths(1))
            reload()
        }
    }

    fun importIfFirstRun() {
        if (!prefs.getBoolean("imported", false) && !SampleData.isOn(getApplication())) importSms(firstTime = true)
    }

    fun loadSample(then: () -> Unit) {
        viewModelScope.launch { withContext(Dispatchers.IO) { runCatching { SampleData.load(getApplication()) } }; then() }
    }

    fun removeSample(then: () -> Unit) {
        viewModelScope.launch { withContext(Dispatchers.IO) { SampleData.remove(getApplication()) }; then() }
    }

    /** First run reads the last 12 months; "Scan SMS again" lets you pick how far back. */
    fun importSms(firstTime: Boolean, days: Int = 365) {
        if (state.busy) return
        state = state.copy(busy = true, message = if (days > 120) "Reading your SMS… this can take a minute" else null)
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) {
                runCatching { SmsImporter.importInbox(getApplication(), days = days) }.getOrDefault(0)
            }
            prefs.edit().putBoolean("imported", true).apply()
            state = state.copy(
                busy = false,
                message = if (n > 0) "$n new transactions found" else "No new transactions found",
            )
            DataBus.bump()
        }
    }

    fun clearMessage() {
        state = state.copy(message = null)
    }

    /** Background work; an error shows as a message instead of closing the app. */
    private fun io(block: () -> Unit) {
        viewModelScope.launch {
            val err = withContext(Dispatchers.IO) { runCatching { block() }.exceptionOrNull() }
            if (err != null) state = state.copy(message = err.message ?: "Something went wrong, please try again")
            DataBus.bump()
        }
    }

    /** Self transfers are never counted; leaving Self transfer counts the transaction again. */
    private fun normalized(original: Txn, e: Txn): Txn = when {
        e.category == Categories.SELF -> e.copy(ignored = true)
        original.category == Categories.SELF && e.ignored == original.ignored -> e.copy(ignored = false)
        else -> e
    }

    /** Auto-save while the edit sheet is open (no learning yet). */
    fun liveUpdate(original: Txn, edited: Txn) = io { db.update(normalized(original, edited)) }

    /** The edit sheet closed: save the final state, apply "always use" and teach the AI once. */
    fun finishEdit(original: Txn, final0: Txn, applyToMerchant: Boolean) {
        if (final0 == original) return
        val changed = original.category != final0.category
        val final = if (changed) final0.copy(aiReviewed = true, aiConf = null) else final0
        val t = normalized(original, final)
        if (!changed) { io { db.update(t) }; return }
        // Category changed: undoable (also undoes "always use" spreading to other payments).
        undoable({ n -> if (n > 1) "$n payments moved to ${t.category}" else "${t.merchant} moved to ${t.category}" }, include = listOf(original)) {
            db.update(t)
            CategoryAI.learn(getApplication(), t.merchant, t.category, 1f)
            if (applyToMerchant) db.setRule(t.merchant, t.category)
        }
    }

    // ------------------------------------------------------------ undo

    /** What the last change did, so the snackbar's Undo can put it back. */
    data class UndoAction(val label: String, val before: List<Txn>, val deleted: List<Txn>, val rules: Map<String, String>?, val added: List<Long> = emptyList())

    var undo by mutableStateOf<UndoAction?>(null)
        private set

    /**
     * Run [block], remembering every transaction and rule it changed. [include] = transactions
     * already saved earlier in the same edit (auto-save), restored to these versions on Undo.
     */
    private fun undoable(label: (Int) -> String, include: List<Txn> = emptyList(), block: () -> Unit) {
        viewModelScope.launch {
            val action = withContext(Dispatchers.IO) {
                runCatching {
                    val before = db.allTxns().associateBy { it.id }.toMutableMap()
                    include.forEach { before[it.id] = it }
                    val rulesBefore = db.rulesSnapshot()
                    block()
                    val after = db.allTxns().associateBy { it.id }
                    val changed = before.values.filter { b -> after[b.id]?.let { it != b } == true }
                    val deleted = before.values.filter { it.id !in after }
                    val added = after.keys.filter { it !in before }
                    val rules = db.rulesSnapshot().takeIf { it != rulesBefore }?.let { rulesBefore }
                    if (changed.isEmpty() && deleted.isEmpty() && added.isEmpty() && rules == null) null
                    else UndoAction(label(changed.size + deleted.size), changed, deleted, rules, added)
                }
            }
            action.exceptionOrNull()?.let { state = state.copy(message = it.message ?: "Something went wrong") }
            action.getOrNull()?.let { undo = it }
            DataBus.bump()
        }
    }

    fun performUndo() {
        val u = undo ?: return
        undo = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                runCatching {
                    u.before.forEach { db.update(it) }
                    u.deleted.forEach { db.restoreTxn(it) }
                    u.added.forEach { db.delete(it) }
                    u.rules?.let { db.replaceRules(it) }
                }
            }
            state = state.copy(message = "Undone")
            DataBus.bump()
        }
    }

    fun clearUndo(u: UndoAction) { if (undo === u) undo = null }

    /**
     * Split one payment into categories: [t] keeps what's left, each part becomes its own
     * entry (same payee, time and account). Totals don't change. Undo puts it back.
     */
    fun splitTxn(original: Txn, t: Txn, parts: List<Pair<String, Double>>) {
        val sum = parts.sumOf { it.second }
        if (parts.isEmpty() || sum <= 0 || sum >= t.amount) return
        undoable({ "Split into ${parts.size + 1} parts" }, include = listOf(original)) {
            db.update(t.copy(amount = Math.round((t.amount - sum) * 100) / 100.0))
            parts.forEach { (cat, amt) ->
                db.insert(
                    Txn(
                        smsKey = null, amount = amt, isDebit = t.isDebit, merchant = t.merchant, account = t.account,
                        category = cat, timestamp = t.timestamp, body = "Split from a payment to ${t.merchant}",
                        bank = t.bank, acctType = t.acctType, aiReviewed = true, tags = t.tags,
                    ),
                )
            }
        }
    }

    // ------------------------------------------------------------ AI

    var aiCorrections by mutableStateOf(0)
        private set

    fun refreshAiStats() {
        viewModelScope.launch { aiCorrections = withContext(Dispatchers.IO) { CategoryAI.corrections(getApplication()) } }
    }

    /** Transactions the AI isn't sure about, plus leftover "Others", for the review card. */
    val reviewQueue: List<Txn>
        get() = state.txns.filter { !it.ignored && it.isDebit && (it.needsReview || (it.category == Categories.OTHERS && !it.aiReviewed)) }

    /** Review card: keep or change the category; either way the model learns. */
    fun reviewTxn(t: Txn, category: String) {
        val changed = category != t.category
        val apply = {
            CategoryAI.learn(getApplication(), t.merchant, category, if (changed) 1f else 0.5f)
            db.update(t.copy(category = category, aiReviewed = true, aiConf = if (changed) null else t.aiConf))
        }
        if (changed) undoable({ "${t.merchant} moved to $category" }) { apply() } else io { apply() }
    }

    fun aiTop(merchant: String): List<Pair<String, Double>> =
        runCatching { CategoryAI.predict(getApplication(), merchant) }.getOrDefault(emptyList())

    /** Guesses for one payment, reading its SMS too. */
    fun aiTopFor(t: Txn): List<Pair<String, Double>> =
        runCatching { CategoryAI.predict(getApplication(), t.merchant, t.body) }.getOrDefault(emptyList())

    // ------------------------------------------------------------ backup

    /** Write an encrypted backup to the file the user picked. */
    fun backup(uri: Uri, password: String) {
        if (state.busy) return
        state = state.copy(busy = true, message = "Making backup…")
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val bytes = Backup.export(app, password)
                    app.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                    db.allTxns().size
                }
            }
            state = state.copy(
                busy = false,
                message = r.fold({ "Backup saved: $it transactions. Keep the password safe, it can't be recovered." }, { "Backup failed: ${it.message}" }),
            )
        }
    }

    /** Replace everything with the backup in the file. Nothing changes if the password is wrong. */
    fun restore(uri: Uri, password: String) {
        if (state.busy) return
        state = state.copy(busy = true, message = "Restoring…")
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val bytes = app.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    Backup.restore(app, bytes, password)
                }
            }
            r.onSuccess {
                myNames = SelfTransfer.namesText(getApplication())
                hideIncome = prefs.getBoolean("hide_income", true)
                dailyOn = DailySummary.isOn(getApplication()); dailyMinutes = DailySummary.minutes(getApplication())
                DailySummary.schedule(getApplication(), replace = true)
                refreshAiStats()
            }
            state = state.copy(
                busy = false,
                message = r.fold({ "Restored ${it.txns} transactions and ${it.bills} bills" }, { it.message ?: "Restore failed" }),
            )
            DataBus.bump()
        }
    }

    fun resetAi() {
        io { CategoryAI.reset(getApplication()) }
        aiCorrections = 0
        state = state.copy(message = "AI learning reset")
    }

    fun saveCategory(def: CategoryDef, oldName: String?) {
        // Update the in-memory list right away so the new category can be picked immediately.
        Categories.set(Categories.allDefs().filter { it.name != oldName && it.name != def.name } + def)
        io { db.saveCategory(def, oldName) }
    }

    fun deleteCategory(def: CategoryDef) = io { db.deleteCategory(def) }

    fun renameAccount(key: String, nickname: String?) = io { db.setNickname(key, nickname) }
    fun setAccountType(key: String, type: AcctType?) = io { db.setAccountType(key, type) }
    fun setAccountHidden(key: String, hidden: Boolean) {
        if (hidden && state.accountFilter == key) setAccountFilter(null)
        io { db.setAccountHidden(key, hidden) }
    }

    // ------------------------------------------------------------- bills

    fun saveBill(bill: Bill) = io {
        val b = if (bill.id == 0L && bill.series.isBlank()) bill.copy(series = BillEngine.newSeries()) else bill
        val id = db.saveBill(b)
        val saved = if (b.id == 0L) b.copy(id = id) else b
        if (id > 0) BillEngine.matchExisting(getApplication(), saved)
        BillReminders.checkNow(getApplication())
    }

    fun deleteBill(bill: Bill) = io { db.deleteBill(bill.id) }

    fun setBillPaid(bill: Bill, paid: Boolean) {
        io { if (paid) BillEngine.markPaid(getApplication(), bill, null) else BillEngine.markUnpaid(getApplication(), bill) }
        state = state.copy(message = if (paid) "${bill.name} marked as paid" else "${bill.name} marked as unpaid")
    }

    /** UPI app reported success: mark paid now; the bank SMS will be linked when it arrives. */
    fun onUpiResult(bill: Bill, response: String?) {
        when (Upi.isSuccess(response)) {
            true -> setBillPaid(bill, true)
            false -> state = state.copy(message = "Payment didn't go through")
            null -> state = state.copy(message = "We'll mark it paid when the bank SMS arrives")
        }
    }

    // ------------------------------------------------------- insights

    fun setAccountFilter(key: String?) {
        state = state.copy(accountFilter = key)
    }

    fun selectMonth(m: YearMonth) {
        if (m <= YearMonth.now()) {
            state = state.copy(month = m)
            reload()
        }
    }

    /** "Set reminder? Yes" on a detected recurring payment → a bill in the Bills tab. */
    fun acceptRecurring(r: RecurringSuggestion) {
        val kind = when (r.category) {
            "EMI/Loan" -> BillKind.LOAN_EMI
            "Insurance" -> BillKind.INSURANCE
            "Entertainment" -> BillKind.SUBSCRIPTION
            "Rent" -> BillKind.RENT
            else -> BillKind.OTHER
        }
        saveBill(
            Bill(
                series = "recurring:" + r.key, name = r.name, kind = kind, amount = r.amount, dueDate = r.nextDue,
                recurrence = Recurrence.MONTHLY, autopay = r.autopay, hint = r.key, source = "recurring",
            )
        )
        state = state.copy(message = "Reminder set for ${r.name}")
    }

    fun dismissRecurring(r: RecurringSuggestion) {
        val set = prefs.getStringSet("recurring_dismissed", emptySet()).orEmpty() + r.key
        prefs.edit().putStringSet("recurring_dismissed", set).apply()
        state = state.copy(recurring = state.recurring - r)
    }

    /** Categorise every transaction of a merchant at once (and remember it). */
    fun categoriseMerchant(txns: List<Txn>, category: String) {
        if (txns.isEmpty()) return
        undoable({ n -> "$n payment${if (n == 1) "" else "s"} from ${txns.first().merchant} moved to $category" }) {
            txns.forEach { db.update(normalized(it, it.copy(category = category, aiReviewed = true, aiConf = null))) }
            db.setRule(txns.first().merchant, category)
            CategoryAI.learn(getApplication(), txns.first().merchant, category, 1f)
        }
    }

    var searchResults by mutableStateOf<List<Txn>>(emptyList())
        private set

    fun search(q: String) {
        if (q.isBlank()) { searchResults = emptyList(); return }
        viewModelScope.launch { searchResults = withContext(Dispatchers.IO) { db.search(q) } }
    }

    /** PDF report of a month (optionally one account), shared via the system sheet. */
    fun exportPdf(month: YearMonth, accountKey: String?, includeIncome: Boolean, onReady: (Uri?) -> Unit) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val txns = Insights.filterAccount(state.all, accountKey).filter { YearMonth.from(toLocalDate(it.timestamp)) == month }
                    val file = ReportPdf.write(app, month, txns, state.budgets[Categories.TOTAL], includeIncome,
                        accountKey?.let { k -> state.accounts.firstOrNull { it.key == k }?.let { a -> a.nickname ?: "${a.bank} ••${a.last4}" } })
                    FileProvider.getUriForFile(app, app.packageName + ".files", file)
                }.getOrNull()
            }
            onReady(uri)
        }
    }

    fun loadSkipped() {
        viewModelScope.launch { skipped = withContext(Dispatchers.IO) { db.skipped() } }
    }

    fun addSkippedAsTxn(item: SkippedSms) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { SmsImporter.addSkipped(getApplication(), item) }
            state = state.copy(message = if (ok) "Added as a transaction" else "Couldn't read an amount — add it with the + button")
            loadSkipped()
            DataBus.bump()
        }
    }

    /** "This is my bank": read this sender's messages from now on, and the skipped ones again. */
    fun trustSender(item: SkippedSms) {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { SmsImporter.trustSender(getApplication(), item.sender) }
            state = state.copy(message = "${SmsParser.senderName(item.sender)} will be read from now on" + if (n > 0) " · $n added" else "")
            loadSkipped()
            DataBus.bump()
        }
    }

    fun dismissSkipped(item: SkippedSms) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.deleteSkipped(item.key) }
            loadSkipped()
        }
    }

    fun clearSkipped() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.clearSkipped() }
            loadSkipped()
        }
    }

    fun saveMyNames(text: String) {
        SelfTransfer.setNames(getApplication(), text)
        myNames = text.trim()
        detectSelfTransfers()
    }

    fun detectSelfTransfers() {
        viewModelScope.launch {
            val n = withContext(Dispatchers.IO) { SelfTransfer.scanAll(getApplication()) }
            state = state.copy(message = if (n > 0) "$n self transfers found and excluded" else "No new self transfers found")
            DataBus.bump()
        }
    }

    fun deleteTxn(t: Txn) = undoable({ "Deleted ${t.merchant} · ${fmt(t.amount)}" }) { db.delete(t.id) }

    fun addManual(t: Txn) = io { db.insert(t) }

    /** Applies from the month on screen onwards; earlier months keep their budget. */
    fun setBudget(category: String, amount: Double) { val m = state.month; io { db.setBudget(category, amount, m) } }

    var rolloverOn by mutableStateOf(prefs.getBoolean("budget_rollover", false))
        private set
    fun setRollover(on: Boolean) { rolloverOn = on; prefs.edit().putBoolean("budget_rollover", on).apply(); DataBus.bump() }

    // ---- Cash wallet
    var cashWalletOn by mutableStateOf(prefs.getBoolean("cash_wallet", false).also { Spend.cashWallet = it })
        private set
    fun setCashWallet(on: Boolean) {
        cashWalletOn = on; Spend.cashWallet = on
        val ed = prefs.edit().putBoolean("cash_wallet", on)
        if (on && !prefs.contains("cash_since")) ed.putLong("cash_since", System.currentTimeMillis())
        ed.apply(); DataBus.bump()
    }
    /** Cash in hand = opening amount + ATM withdrawals − cash spends, since tracking started. */
    fun cashInHand(all: List<Txn>): Double {
        val since = prefs.getLong("cash_since", Long.MAX_VALUE)
        val opening = prefs.getFloat("cash_opening", 0f).toDouble()
        val inn = all.filter { it.timestamp >= since && it.isDebit && !it.ignored && it.category == "ATM/Cash" }.sumOf { it.amount }
        val out = all.filter { it.timestamp >= since && it.isDebit && !it.ignored && Spend.isCashSpend(it) }.sumOf { it.amount }
        return opening + inn - out
    }
    fun setCashInHand(amount: Double, all: List<Txn>) {
        val current = cashInHand(all) - prefs.getFloat("cash_opening", 0f)
        prefs.edit().putFloat("cash_opening", (amount - current).toFloat()).apply(); DataBus.bump()
    }

    // ---- Saving goals and account balances
    fun saveGoal(g: Goal) = io { db.saveGoal(g) }
    fun deleteGoal(g: Goal) = io { db.deleteGoal(g.id) }
    fun addToGoal(g: Goal, amount: Double) = io { db.saveGoal(g.copy(saved = (g.saved + amount).coerceAtLeast(0.0))) }
    fun setManualBalance(key: String, amount: Double?) = io { db.setManualBalance(key, amount) }

    fun clearAll() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { db.clearAll() }
            prefs.edit().putBoolean("imported", false).apply()
            state = state.copy(message = "All data cleared")
            DataBus.bump()
        }
    }

    /** Writes all transactions to a CSV in the cache folder and returns a shareable Uri. */
    fun exportCsv(onReady: (Uri?) -> Unit) = exportCsv(null, null, onReady)

    /**
     * Settings → Export: any period, optionally with the original SMS text and the skipped
     * (non-transaction) bank messages. Scans older SMS first when the period goes further back
     * than what was imported. OTPs and personal messages are never stored, so never exported.
     */
    fun exportData(range: ExportRange, includeSms: Boolean, includeSkipped: Boolean, onReady: (Uri?) -> Unit) {
        if (state.busy) return
        val today = LocalDate.now()
        val start = range.start(today)
        val days = start?.let { java.time.temporal.ChronoUnit.DAYS.between(it, today).toInt() + 1 } ?: 3650
        state = state.copy(busy = true, message = if (days > 90) "Reading SMS for ${range.label.lowercase()}…" else null)
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    if (days > 90) SmsImporter.importInbox(app, days)
                    val fromTs = start?.atStartOfDay(java.time.ZoneId.systemDefault())?.toInstant()?.toEpochMilli() ?: 0L
                    val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                    val file = File(dir, "expenses-${range.fileTag}-$today.csv")
                    fun q(v: String) = "\"" + v.replace("\"", "\"\"") + "\""
                    file.bufferedWriter().use { w ->
                        val head = mutableListOf("Date", "Time", "Type", "Amount", "Merchant", "Category", "Picked by", "Bank", "Account", "Tags", "Note", "Excluded")
                        if (includeSms) head += "SMS"
                        w.write("\uFEFF" + head.joinToString(",") + "\n") // BOM so Excel shows ₹ and Hindi text correctly
                        val tf = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
                        db.allTxns().filter { it.timestamp >= fromTs }.sortedBy { it.timestamp }.forEach { t ->
                            val at = java.time.Instant.ofEpochMilli(t.timestamp).atZone(java.time.ZoneId.systemDefault())
                            val cells = mutableListOf(
                                at.toLocalDate().toString(), at.format(tf),
                                if (t.isDebit) "Expense" else "Income",
                                "%.2f".format(Locale.US, t.amount),
                                t.merchant, t.category,
                                when {
                                    t.smsKey == null -> "Manual"
                                    t.aiReviewed -> "You"
                                    t.aiConf != null -> "AI " + Math.round(t.aiConf * 100) + "%"
                                    else -> "Auto"
                                },
                                t.bank ?: "", t.account ?: "",
                                t.tags.joinToString(" ") { "#$it" }, t.note,
                                if (t.ignored) "Yes" else "No",
                            )
                            if (includeSms) cells += t.body.replace('\n', ' ')
                            w.write(cells.joinToString(",") { q(it) } + "\n")
                        }
                        if (includeSkipped) {
                            db.skipped(100_000).filter { it.timestamp >= fromTs }.sortedBy { it.timestamp }.forEach { k ->
                                val at = java.time.Instant.ofEpochMilli(k.timestamp).atZone(java.time.ZoneId.systemDefault())
                                val cells = mutableListOf(
                                    at.toLocalDate().toString(), at.format(tf), "Skipped", "", k.sender, k.reason.label,
                                    "Auto", "", "", "", "", "Yes",
                                )
                                if (includeSms) cells += k.body.replace('\n', ' ')
                                w.write(cells.joinToString(",") { q(it) } + "\n")
                            }
                        }
                    }
                    FileProvider.getUriForFile(app, app.packageName + ".files", file)
                }.getOrNull()
            }
            state = state.copy(busy = false, message = if (uri == null) "Export failed" else null)
            DataBus.bump()
            onReady(uri)
        }
    }

    /** CSV of everything, or of one month / one account. */
    fun exportCsv(month: YearMonth?, accountKey: String?, onReady: (Uri?) -> Unit) {
        viewModelScope.launch {
            val uri = withContext(Dispatchers.IO) {
                runCatching {
                    val app = getApplication<Application>()
                    val dir = File(app.cacheDir, "exports").apply { mkdirs() }
                    val file = File(dir, "expenses-${LocalDate.now()}.csv")
                    file.bufferedWriter().use { w ->
                        w.write("Date,Type,Amount,Merchant,Category,Account,Note,Tags,Excluded\n")
                        Insights.filterAccount(db.allTxns(), accountKey)
                            .filter { month == null || YearMonth.from(toLocalDate(it.timestamp)) == month }
                            .forEach { t ->
                            val cells = listOf(
                                toLocalDate(t.timestamp).toString(),
                                if (t.isDebit) "Expense" else "Income",
                                "%.2f".format(Locale.US, t.amount),
                                t.merchant, t.category, t.account ?: "", t.note, t.tags.joinToString(" ") { "#$it" },
                                if (t.ignored) "Yes" else "No",
                            )
                            w.write(cells.joinToString(",") { "\"" + it.replace("\"", "\"\"") + "\"" } + "\n")
                        }
                    }
                    FileProvider.getUriForFile(app, app.packageName + ".files", file)
                }.getOrNull()
            }
            onReady(uri)
        }
    }
}
