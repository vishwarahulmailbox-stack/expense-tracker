package com.expensetracker.sms

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.time.YearMonth
import java.time.ZoneId

/** Tells the UI that data changed (new SMS, edits...). */
object DataBus {
    val version = MutableStateFlow(0)
    fun bump() = version.update { it + 1 }
}

class Db private constructor(ctx: Context, name: String = "expenses.db") : SQLiteOpenHelper(ctx, name, null, 9) {

    companion object {
        @Volatile private var inst: Db? = null
        fun get(ctx: Context): Db = inst ?: synchronized(this) {
            inst ?: Db(ctx.applicationContext).also { inst = it }
        }

        /** A separate database file (tests: upgrading an old file). */
        internal fun openFile(ctx: Context, name: String) = Db(ctx.applicationContext, name)

        fun monthRange(ym: YearMonth): Pair<Long, Long> {
            val z = ZoneId.systemDefault()
            val start = ym.atDay(1).atStartOfDay(z).toInstant().toEpochMilli()
            val end = ym.plusMonths(1).atDay(1).atStartOfDay(z).toInstant().toEpochMilli()
            return start to end
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE txns(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sms_key TEXT UNIQUE,
                amount REAL NOT NULL,
                is_debit INTEGER NOT NULL,
                merchant TEXT NOT NULL,
                account TEXT,
                category TEXT NOT NULL,
                ts INTEGER NOT NULL,
                body TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                ignored INTEGER NOT NULL DEFAULT 0)"""
        )
        db.execSQL("CREATE INDEX idx_ts ON txns(ts)")
        db.execSQL("CREATE TABLE budgets(category TEXT PRIMARY KEY, amount REAL NOT NULL)")
        db.execSQL("CREATE TABLE rules(merchant TEXT PRIMARY KEY, category TEXT NOT NULL)")
        upgradeToV2(db)
        upgradeToV3(db)
        upgradeToV4(db)
        upgradeToV5(db)
        upgradeToV6(db)
        upgradeToV7(db)
        upgradeToV8(db)
        upgradeToV9(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) upgradeToV2(db)
        if (oldVersion < 3) upgradeToV3(db)
        if (oldVersion < 4) upgradeToV4(db)
        if (oldVersion < 5) upgradeToV5(db)
        if (oldVersion < 6) upgradeToV6(db)
        if (oldVersion < 7) upgradeToV7(db)
        if (oldVersion < 8) upgradeToV8(db)
        if (oldVersion < 9) upgradeToV9(db)
    }

    /** v9: budgets per month (history kept), saving goals, manual balance per account. */
    private fun upgradeToV9(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS budget_history(category TEXT NOT NULL, from_month TEXT NOT NULL, amount REAL NOT NULL, PRIMARY KEY(category, from_month))")
        // Budgets set before this version apply to every month, as they did.
        db.execSQL("INSERT OR IGNORE INTO budget_history(category, from_month, amount) SELECT category, '0000-01', amount FROM budgets")
        db.execSQL("CREATE TABLE IF NOT EXISTS goals(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, target REAL NOT NULL, saved REAL NOT NULL DEFAULT 0, created INTEGER NOT NULL, deadline TEXT)")
        db.execSQL("ALTER TABLE accounts ADD COLUMN manual_balance REAL")
    }

    /** v7: your own tags on transactions. */
    /** v8: per-account type override (e.g. "this is a loan account") and hide flag. */
    private fun upgradeToV8(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE accounts ADD COLUMN type TEXT")
        db.execSQL("ALTER TABLE accounts ADD COLUMN hidden INTEGER NOT NULL DEFAULT 0")
    }

    private fun upgradeToV7(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE txns ADD COLUMN tags TEXT NOT NULL DEFAULT ''")
    }

    /** Search all months by merchant, note, category, tag or amount. */
    fun search(q: String, limit: Int = 200): List<Txn> {
        val like = "%" + q.trim().replace("%", "") + "%"
        val amt = q.trim().replace(",", "").removePrefix("₹").trim().toDoubleOrNull()
        val sql = if (amt != null) "SELECT * FROM txns WHERE merchant LIKE ? OR note LIKE ? OR category LIKE ? OR tags LIKE ? OR ABS(amount - ?) < 1 ORDER BY ts DESC LIMIT $limit"
        else "SELECT * FROM txns WHERE merchant LIKE ? OR note LIKE ? OR category LIKE ? OR tags LIKE ? ORDER BY ts DESC LIMIT $limit"
        val args = if (amt != null) arrayOf(like, like, like, like, amt.toString()) else arrayOf(like, like, like, like)
        return readableDatabase.rawQuery(sql, args).use { c -> buildList { while (c.moveToNext()) add(c.toTxn()) } }
    }

    /** v6: on-device AI — confidence per transaction and the user's own learning. */
    private fun upgradeToV6(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE txns ADD COLUMN ai_conf REAL")
        db.execSQL("ALTER TABLE txns ADD COLUMN ai_reviewed INTEGER NOT NULL DEFAULT 0")
        db.execSQL("CREATE TABLE IF NOT EXISTS ml_user(bucket INTEGER NOT NULL, cls TEXT NOT NULL, count REAL NOT NULL, PRIMARY KEY(bucket, cls))")
        db.execSQL("CREATE TABLE IF NOT EXISTS ml_user_docs(cls TEXT PRIMARY KEY, docs REAL NOT NULL)")
    }

    /** v5: bills & reminders. */
    private fun upgradeToV5(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS bills(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                series TEXT NOT NULL,
                name TEXT NOT NULL,
                kind TEXT NOT NULL,
                amount REAL NOT NULL,
                min_due REAL,
                due INTEGER NOT NULL,
                recurrence TEXT NOT NULL,
                paid INTEGER NOT NULL DEFAULT 0,
                paid_ts INTEGER,
                paid_txn INTEGER,
                autopay INTEGER NOT NULL DEFAULT 0,
                vpa TEXT,
                last4 TEXT,
                hint TEXT,
                source TEXT NOT NULL,
                sms_key TEXT,
                notified INTEGER NOT NULL DEFAULT 0,
                note TEXT NOT NULL DEFAULT '')"""
        )
        db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS bills_series_due ON bills(series, due)")
    }

    private fun Bill.toCv() = ContentValues().apply {
        put("series", series); put("name", name); put("kind", kind.name); put("amount", amount); put("min_due", minDue)
        put("due", dueDate.toEpochDay()); put("recurrence", recurrence.name); put("paid", if (paid) 1 else 0)
        put("paid_ts", paidTs); put("paid_txn", paidTxnId); put("autopay", if (autopay) 1 else 0); put("vpa", payeeVpa)
        put("last4", last4); put("hint", hint); put("source", source); put("sms_key", smsKey); put("notified", notified)
        put("note", note)
    }

    private fun Cursor.toBill(): Bill {
        fun str(n: String) = getString(getColumnIndexOrThrow(n))
        fun lng(n: String) = getColumnIndexOrThrow(n).let { if (isNull(it)) null else getLong(it) }
        fun dbl(n: String) = getColumnIndexOrThrow(n).let { if (isNull(it)) null else getDouble(it) }
        return Bill(
            id = getLong(getColumnIndexOrThrow("id")),
            series = str("series"),
            name = str("name"),
            kind = BillKind.entries.firstOrNull { it.name == str("kind") } ?: BillKind.OTHER,
            amount = getDouble(getColumnIndexOrThrow("amount")),
            minDue = dbl("min_due"),
            dueDate = java.time.LocalDate.ofEpochDay(getLong(getColumnIndexOrThrow("due"))),
            recurrence = Recurrence.entries.firstOrNull { it.name == str("recurrence") } ?: Recurrence.NONE,
            paid = getInt(getColumnIndexOrThrow("paid")) == 1,
            paidTs = lng("paid_ts"),
            paidTxnId = lng("paid_txn"),
            autopay = getInt(getColumnIndexOrThrow("autopay")) == 1,
            payeeVpa = str("vpa"),
            last4 = str("last4"),
            hint = str("hint"),
            source = str("source"),
            smsKey = str("sms_key"),
            notified = getInt(getColumnIndexOrThrow("notified")),
            note = str("note"),
        )
    }

    fun bills(): List<Bill> =
        readableDatabase.rawQuery("SELECT * FROM bills ORDER BY due ASC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toBill()) }
        }

    fun bill(id: Long): Bill? =
        readableDatabase.rawQuery("SELECT * FROM bills WHERE id=?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toBill() else null
        }

    /** Insert a new bill (returns -1 if that series already has a bill on that date) or update by id. */
    fun saveBill(b: Bill): Long {
        val w = writableDatabase
        if (b.id == 0L) return w.insertWithOnConflict("bills", null, b.toCv(), SQLiteDatabase.CONFLICT_IGNORE)
        // A bill series can have only one bill per date. Moving a bill onto a date that already has one
        // (usually the auto-created next month's bill) used to crash: drop that unpaid copy instead.
        w.rawQuery(
            "SELECT id, paid FROM bills WHERE series=? AND due=? AND id<>?",
            arrayOf(b.series, b.dueDate.toEpochDay().toString(), b.id.toString()),
        ).use { c ->
            if (c.moveToFirst()) {
                if (c.getInt(1) == 0) w.delete("bills", "id=?", arrayOf(c.getLong(0).toString()))
                else throw IllegalStateException("${b.name} is already paid for that date. Pick another date.")
            }
        }
        w.update("bills", b.toCv(), "id=?", arrayOf(b.id.toString()))
        return b.id
    }

    /** A payment-app copy was merged into the bank's transaction: keep bills pointing at the survivor. */
    fun repointBillTxn(oldId: Long, newId: Long) {
        writableDatabase.update("bills", ContentValues().apply { put("paid_txn", newId) }, "paid_txn=?", arrayOf(oldId.toString()))
    }

    fun deleteBill(id: Long) {
        writableDatabase.delete("bills", "id=?", arrayOf(id.toString()))
    }

    fun billsInSeries(series: String): List<Bill> =
        readableDatabase.rawQuery("SELECT * FROM bills WHERE series=? ORDER BY due ASC", arrayOf(series)).use { c ->
            buildList { while (c.moveToNext()) add(c.toBill()) }
        }

    fun txn(id: Long): Txn? =
        readableDatabase.rawQuery("SELECT * FROM txns WHERE id=?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toTxn() else null
        }

    /** v4: where each transaction came from (bank vs payment app) and the skipped-SMS list. */
    private fun upgradeToV4(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE txns ADD COLUMN source TEXT")
        db.execSQL("CREATE TABLE IF NOT EXISTS skipped(key TEXT PRIMARY KEY, sender TEXT NOT NULL, body TEXT NOT NULL, ts INTEGER NOT NULL, reason TEXT NOT NULL)")
        db.rawQuery("SELECT id, sms_key FROM txns WHERE sms_key IS NOT NULL", null).use { c ->
            while (c.moveToNext()) {
                val kind = Banks.senderKind(c.getString(1).substringBefore('|'))
                val cv = ContentValues().apply { put("source", if (kind == SenderKind.APP) "app" else "bank") }
                db.update("txns", cv, "id=?", arrayOf(c.getLong(0).toString()))
            }
        }
    }

    fun addSkipped(key: String, sender: String, body: String, ts: Long, reason: SkipReason) {
        val cv = ContentValues().apply {
            put("key", key); put("sender", sender); put("body", body); put("ts", ts); put("reason", reason.name)
        }
        writableDatabase.insertWithOnConflict("skipped", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun skipped(limit: Int = 300): List<SkippedSms> =
        readableDatabase.rawQuery("SELECT key, sender, body, ts, reason FROM skipped ORDER BY ts DESC LIMIT $limit", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val reason = SkipReason.entries.firstOrNull { it.name == c.getString(4) } ?: continue
                    add(SkippedSms(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), reason))
                }
            }
        }

    fun deleteSkipped(key: String) {
        writableDatabase.delete("skipped", "key=?", arrayOf(key))
    }

    fun clearSkipped() {
        writableDatabase.delete("skipped", null, null)
    }

    /** Keep the skipped list small: drop entries older than [days]. */
    fun pruneSkipped(days: Int = 400) {
        val cutoff = System.currentTimeMillis() - days * 86_400_000L
        writableDatabase.delete("skipped", "ts<?", arrayOf(cutoff.toString()))
    }

    fun deleteTxn(id: Long) = delete(id)

    /** v3: bank / account type / balance per transaction, account nicknames, smarter categories. */
    private fun upgradeToV3(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE txns ADD COLUMN bank TEXT")
        db.execSQL("ALTER TABLE txns ADD COLUMN acct_type TEXT")
        db.execSQL("ALTER TABLE txns ADD COLUMN balance REAL")
        db.execSQL("CREATE TABLE IF NOT EXISTS accounts(key TEXT PRIMARY KEY, nickname TEXT)")
        Categories.builtins.forEach { db.insertWithOnConflict("categories", null, it.toCv(), SQLiteDatabase.CONFLICT_IGNORE) }

        val rules = HashMap<String, String>()
        db.rawQuery("SELECT merchant, category FROM rules", null).use { c -> while (c.moveToNext()) rules[c.getString(0)] = c.getString(1) }
        val redo = setOf(Categories.OTHERS, "Transfers", Categories.OTHER_INCOME)

        db.rawQuery("SELECT id, sms_key, body, account, merchant, category, is_debit FROM txns", null).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(1) ?: continue // manual entries
                val sender = key.substringBefore('|')
                val body = c.getString(2)
                val info = SmsParser.accountInfo(sender, body, c.getString(3))
                val cv = ContentValues().apply {
                    put("bank", info.bank)
                    put("acct_type", info.type?.name)
                    put("balance", info.balance)
                }
                // Give "Others" & co. a second chance with the smarter categoriser.
                val merchant = c.getString(4)
                val category = c.getString(5)
                if (category in redo && rules[merchant.lowercase()] == null) {
                    val better = Categorizer.categorize(merchant, body, c.getInt(6) == 1, null)
                    if (better != category) {
                        cv.put("category", better)
                        if (better == Categories.SELF) cv.put("ignored", 1)
                    }
                }
                db.update("txns", cv, "id=?", arrayOf(c.getLong(0).toString()))
            }
        }
    }

    /** v2: categories table (built-in + custom) and income categories. */
    private fun upgradeToV2(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE IF NOT EXISTS categories(
                name TEXT PRIMARY KEY,
                type INTEGER NOT NULL,
                icon TEXT NOT NULL,
                color INTEGER NOT NULL,
                builtin INTEGER NOT NULL,
                sort INTEGER NOT NULL)"""
        )
        Categories.builtins.forEach { db.insertWithOnConflict("categories", null, it.toCv(), SQLiteDatabase.CONFLICT_IGNORE) }
        // Old single "Income" category -> specific income categories
        db.rawQuery("SELECT id, merchant, body FROM txns WHERE category=?", arrayOf(Categories.LEGACY_INCOME)).use { c ->
            while (c.moveToNext()) {
                val cat = Categorizer.incomeCategory(c.getString(1), c.getString(2))
                db.update("txns", ContentValues().apply { put("category", cat) }, "id=?", arrayOf(c.getLong(0).toString()))
            }
        }
        db.update("rules", ContentValues().apply { put("category", Categories.OTHER_INCOME) }, "category=?", arrayOf(Categories.LEGACY_INCOME))
    }

    private fun CategoryDef.toCv() = ContentValues().apply {
        put("name", name)
        put("type", type.ordinal)
        put("icon", icon)
        put("color", color)
        put("builtin", if (builtin) 1 else 0)
        put("sort", sort)
    }

    fun categories(): List<CategoryDef> =
        readableDatabase.rawQuery("SELECT name, type, icon, color, builtin, sort FROM categories", null).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        CategoryDef(
                            name = c.getString(0),
                            type = CatType.entries.getOrElse(c.getInt(1)) { CatType.EXPENSE },
                            icon = c.getString(2),
                            color = c.getLong(3),
                            builtin = c.getInt(4) == 1,
                            sort = c.getInt(5),
                        )
                    )
                }
            }
        }

    /** Insert or update a category. Renaming moves its transactions, budgets and rules along. */
    fun saveCategory(def: CategoryDef, oldName: String?) {
        val w = writableDatabase
        w.beginTransaction()
        try {
            if (oldName != null && oldName != def.name) {
                w.delete("categories", "name=?", arrayOf(oldName))
                val cv = ContentValues().apply { put("category", def.name) }
                w.update("txns", cv, "category=?", arrayOf(oldName))
                w.update("budgets", cv, "category=?", arrayOf(oldName))
                w.update("rules", cv, "category=?", arrayOf(oldName))
            }
            w.insertWithOnConflict("categories", null, def.toCv(), SQLiteDatabase.CONFLICT_REPLACE)
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
    }

    /** Deletes a custom category; its transactions go to Others / Other income. */
    fun deleteCategory(def: CategoryDef) {
        if (def.builtin) return
        val w = writableDatabase
        w.beginTransaction()
        try {
            w.delete("categories", "name=?", arrayOf(def.name))
            w.update("txns", ContentValues().apply { put("category", Categories.OTHERS) }, "category=? AND is_debit=1", arrayOf(def.name))
            w.update("txns", ContentValues().apply { put("category", Categories.OTHER_INCOME) }, "category=? AND is_debit=0", arrayOf(def.name))
            w.delete("budgets", "category=?", arrayOf(def.name))
            w.delete("rules", "category=?", arrayOf(def.name))
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
    }

    fun txnsBetween(start: Long, end: Long): List<Txn> =
        readableDatabase.rawQuery("SELECT * FROM txns WHERE ts>=? AND ts<=?", arrayOf(start.toString(), end.toString())).use { c ->
            buildList { while (c.moveToNext()) add(c.toTxn()) }
        }

    fun nicknames(): Map<String, String> =
        readableDatabase.rawQuery("SELECT key, nickname FROM accounts WHERE nickname IS NOT NULL", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }

    /** Update one account's settings without wiping the others (nickname, type, hidden). */
    private fun upsertAccount(key: String, cv: ContentValues) {
        val w = writableDatabase
        if (w.update("accounts", cv, "key=?", arrayOf(key)) == 0) {
            cv.put("key", key)
            w.insert("accounts", null, cv)
        }
    }

    fun setNickname(key: String, nickname: String?) =
        upsertAccount(key, ContentValues().apply { put("nickname", nickname?.trim()?.ifBlank { null }) })

    /** null = guess from SMS again. */
    fun setAccountType(key: String, type: AcctType?) =
        upsertAccount(key, ContentValues().apply { put("type", type?.name) })

    fun setAccountHidden(key: String, hidden: Boolean) =
        upsertAccount(key, ContentValues().apply { put("hidden", if (hidden) 1 else 0) })

    /** The bank most SMS for this account number came from (payment-app SMS don't say). */
    fun bankForAccount(account: String): String? =
        readableDatabase.rawQuery(
            "SELECT bank, COUNT(*) n FROM txns WHERE account=? AND bank IS NOT NULL GROUP BY bank ORDER BY n DESC LIMIT 1",
            arrayOf(account),
        ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    /** Give bank-less transactions (e.g. a PhonePe "received in a/c XX1234" SMS) the bank of that account. */
    fun fillMissingBanks(): Int {
        val accts = readableDatabase.rawQuery("SELECT DISTINCT account FROM txns WHERE bank IS NULL AND account IS NOT NULL", null)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        var n = 0
        accts.forEach { a ->
            val bank = bankForAccount(a) ?: return@forEach
            n += writableDatabase.update("txns", ContentValues().apply { put("bank", bank) }, "account=? AND bank IS NULL", arrayOf(a))
        }
        return n
    }

    private data class AcctPrefs(val type: AcctType?, val hidden: Boolean, val manual: Double?)

    private fun accountPrefs(): Map<String, AcctPrefs> =
        readableDatabase.rawQuery("SELECT key, type, hidden, manual_balance FROM accounts", null).use { c ->
            buildMap {
                while (c.moveToNext()) {
                    val t = c.getString(1)?.let { n -> AcctType.entries.firstOrNull { it.name == n } }
                    put(c.getString(0), AcctPrefs(t, c.getInt(2) == 1, if (c.isNull(3)) null else c.getDouble(3)))
                }
            }
        }

    private val loanRx = Regex("""\bloan\b""", RegexOption.IGNORE_CASE)

    /** Every account / card seen in SMS, with this month's activity and the latest known balance. */
    /** [all] = every transaction, if the caller already loaded them (saves a second full read). */
    fun accounts(ym: YearMonth, all: List<Txn>? = null): List<Account> {
        val (start, end) = monthRange(ym)
        val names = nicknames()
        val prefs = accountPrefs()
        return (all ?: allTxns()).filter { it.accountKey != null }.groupBy { it.accountKey!! }.map { (key, list) ->
            val latest = list.maxBy { it.timestamp }
            val withBal = list.filter { it.balance != null }.maxByOrNull { it.timestamp }
            val pref = prefs[key]
            // Most SMS for this number talk about a loan → it's a loan account, not a bank account.
            val looksLoan = list.count { loanRx.containsMatchIn(it.body) } * 2 > list.size
            val type = pref?.type
                ?: if (looksLoan) AcctType.LOAN
                else list.mapNotNull { it.acctType }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: AcctType.BANK
            val month = list.filter { it.timestamp in start until end && !it.ignored }
            Account(
                key = key,
                bank = latest.bank ?: "Account",
                last4 = latest.account!!,
                type = type,
                nickname = names[key],
                balance = withBal?.balance,
                balanceTs = withBal?.timestamp,
                monthSpent = month.filter { it.isDebit }.sumOf { it.amount },
                monthReceived = month.filter { !it.isDebit }.sumOf { it.amount },
                monthCount = list.count { it.timestamp in start until end },
                totalCount = list.size,
                lastTs = latest.timestamp,
                hidden = pref?.hidden == true,
                typeSet = pref?.type != null,
                manualBalance = pref?.manual,
            )
        }.sortedWith(compareBy<Account>({ it.type.ordinal }, { -it.lastTs }))
    }

    /** Last digits of every account / card seen in your SMS. */
    fun knownAccounts(): Set<String> =
        readableDatabase.rawQuery("SELECT DISTINCT account FROM txns WHERE account IS NOT NULL", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0).takeLast(4)) }
        }

    private fun Txn.toCv() = ContentValues().apply {
        put("sms_key", smsKey)
        put("amount", amount)
        put("is_debit", if (isDebit) 1 else 0)
        put("merchant", merchant)
        put("account", account)
        put("category", category)
        put("ts", timestamp)
        put("body", body)
        put("note", note)
        put("ignored", if (ignored) 1 else 0)
        put("bank", bank)
        put("acct_type", acctType?.name)
        put("balance", balance)
        put("source", source)
        put("ai_conf", aiConf)
        put("ai_reviewed", if (aiReviewed) 1 else 0)
        put("tags", tags.joinToString(","))
    }

    private fun Cursor.toTxn() = Txn(
        id = getLong(getColumnIndexOrThrow("id")),
        smsKey = getString(getColumnIndexOrThrow("sms_key")),
        amount = getDouble(getColumnIndexOrThrow("amount")),
        isDebit = getInt(getColumnIndexOrThrow("is_debit")) == 1,
        merchant = getString(getColumnIndexOrThrow("merchant")),
        account = getString(getColumnIndexOrThrow("account")),
        category = getString(getColumnIndexOrThrow("category")),
        timestamp = getLong(getColumnIndexOrThrow("ts")),
        body = getString(getColumnIndexOrThrow("body")),
        note = getString(getColumnIndexOrThrow("note")),
        ignored = getInt(getColumnIndexOrThrow("ignored")) == 1,
        bank = getString(getColumnIndexOrThrow("bank")),
        acctType = getString(getColumnIndexOrThrow("acct_type"))?.let { n -> AcctType.entries.firstOrNull { it.name == n } },
        balance = getColumnIndexOrThrow("balance").let { if (isNull(it)) null else getDouble(it) },
        source = getString(getColumnIndexOrThrow("source")),
        aiConf = getColumnIndexOrThrow("ai_conf").let { if (isNull(it)) null else getDouble(it) },
        aiReviewed = getInt(getColumnIndexOrThrow("ai_reviewed")) == 1,
        tags = getString(getColumnIndexOrThrow("tags")).orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() },
    )

    /** Returns -1 if this SMS was already saved. */
    fun insert(t: Txn): Long =
        writableDatabase.insertWithOnConflict("txns", null, t.toCv(), SQLiteDatabase.CONFLICT_IGNORE)

    /** Put a deleted transaction back with its old id (Undo). */
    fun restoreTxn(t: Txn) {
        val cv = t.toCv().apply { put("id", t.id) }
        writableDatabase.insertWithOnConflict("txns", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun update(t: Txn) {
        writableDatabase.update("txns", t.toCv(), "id=?", arrayOf(t.id.toString()))
    }

    fun delete(id: Long) {
        writableDatabase.delete("txns", "id=?", arrayOf(id.toString()))
    }

    fun txnsInMonth(ym: YearMonth): List<Txn> {
        val (start, end) = monthRange(ym)
        return readableDatabase.rawQuery(
            "SELECT * FROM txns WHERE ts>=? AND ts<? ORDER BY ts DESC",
            arrayOf(start.toString(), end.toString()),
        ).use { c ->
            buildList { while (c.moveToNext()) add(c.toTxn()) }
        }
    }

    fun allTxns(): List<Txn> =
        readableDatabase.rawQuery("SELECT * FROM txns ORDER BY ts DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toTxn()) }
        }

    fun clearAll() {
        writableDatabase.delete("txns", null, null)
        writableDatabase.delete("budgets", null, null)
        writableDatabase.delete("budget_history", null, null)
        writableDatabase.delete("goals", null, null)
        writableDatabase.delete("rules", null, null)
        writableDatabase.delete("accounts", null, null)
        writableDatabase.delete("skipped", null, null)
        writableDatabase.delete("bills", null, null)
        writableDatabase.delete("ml_user", null, null)
        writableDatabase.delete("ml_user_docs", null, null)
    }

    /**
     * Budgets in force for [ym]: for each category the latest amount set in or before that month.
     * Changing a budget in December leaves November's history alone. 0 = no budget from then on.
     */
    fun budgets(ym: YearMonth = YearMonth.now()): Map<String, Double> {
        val key = ym.toString()
        val out = HashMap<String, Double>()
        readableDatabase.rawQuery(
            "SELECT category, amount FROM budget_history WHERE from_month<=? ORDER BY from_month",
            arrayOf(key),
        ).use { c -> while (c.moveToNext()) out[c.getString(0)] = c.getDouble(1) }
        return out.filterValues { it > 0.0 }
    }

    /** Set (or with 0 remove) a budget from [from] onwards. */
    fun setBudget(category: String, amount: Double, from: YearMonth = YearMonth.now()) {
        val cv = ContentValues().apply {
            put("category", category); put("from_month", from.toString()); put("amount", amount.coerceAtLeast(0.0))
        }
        writableDatabase.insertWithOnConflict("budget_history", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ------------------------------------------------------------ saving goals

    fun goals(): List<Goal> =
        readableDatabase.rawQuery("SELECT id, name, target, saved, created, deadline FROM goals ORDER BY created", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    Goal(c.getLong(0), c.getString(1), c.getDouble(2), c.getDouble(3), c.getLong(4), c.getString(5)?.let { java.time.LocalDate.parse(it) }),
                )
            }
        }

    fun saveGoal(g: Goal): Long {
        val cv = ContentValues().apply {
            put("name", g.name); put("target", g.target); put("saved", g.saved)
            put("created", if (g.created == 0L) System.currentTimeMillis() else g.created)
            put("deadline", g.deadline?.toString())
        }
        return if (g.id == 0L) writableDatabase.insert("goals", null, cv)
        else { writableDatabase.update("goals", cv, "id=?", arrayOf(g.id.toString())); g.id }
    }

    fun deleteGoal(id: Long) { writableDatabase.delete("goals", "id=?", arrayOf(id.toString())) }

    /** Your own balance / amount owed for an account (null = use the SMS balance). */
    fun setManualBalance(key: String, amount: Double?) =
        upsertAccount(key, ContentValues().apply { if (amount == null) putNull("manual_balance") else put("manual_balance", amount) })

    fun rulesSnapshot(): Map<String, String> = allRules()

    /** Undo: put the rules table back exactly as it was. */
    fun replaceRules(rules: Map<String, String>) {
        val w = writableDatabase
        w.beginTransaction()
        try {
            w.delete("rules", null, null)
            rules.forEach { (m, c) -> w.insert("rules", null, ContentValues().apply { put("merchant", m); put("category", c) }) }
            w.setTransactionSuccessful()
        } finally {
            w.endTransaction()
        }
    }

    private fun allRules(): Map<String, String> =
        readableDatabase.rawQuery("SELECT merchant, category FROM rules", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }

    /**
     * The saved category for a merchant. Matches name variants too ("Vikas" ↔ "Vikas Yadav",
     * "LALIT KU" ↔ "Lalit Kumar"), because each bank writes the payee its own way.
     */
    fun ruleFor(merchant: String): String? = MerchantMatch.best(merchant, allRules())?.second

    /**
     * Remember merchant -> category and apply it to past transactions of that payee, including
     * other spellings of the name. A payment you set by hand to something else is left alone,
     * unless it is exactly the same name.
     */
    fun setRule(merchant: String, category: String) {
        val key = merchant.lowercase()
        val cv = ContentValues().apply { put("merchant", key); put("category", category) }
        writableDatabase.insertWithOnConflict("rules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        applyRule(key, category, allRules())
    }

    private fun applyRule(ruleKey: String, category: String, rules: Map<String, String>) {
        val first = MerchantMatch.tokens(ruleKey).firstOrNull()?.take(4) ?: return
        val up = ContentValues().apply { put("category", category) }
        val exactKey = MerchantMatch.key(ruleKey)
        readableDatabase.rawQuery(
            "SELECT id, merchant, category, ai_reviewed FROM txns WHERE LOWER(merchant) LIKE ?",
            arrayOf("%$first%"),
        ).use { c ->
            buildList { while (c.moveToNext()) add(listOf(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3))) }
        }.forEach { (id, m, cat, reviewed) ->
            m as String
            if (cat == category) return@forEach
            val exact = MerchantMatch.key(m) == exactKey
            if (!exact && (reviewed as Int) == 1) return@forEach       // you chose this one yourself
            if (MerchantMatch.best(m, rules)?.first != ruleKey) return@forEach // a closer rule owns it
            writableDatabase.update("txns", up, "id=?", arrayOf(id.toString()))
        }
    }

    /** One-time: card-bill payment credits that were counted as income become own transfers. */
    fun fixCardPaymentCredits(): Int {
        var n = 0
        readableDatabase.rawQuery(
            "SELECT id, merchant, body FROM txns WHERE is_debit=0 AND category<>? AND ai_reviewed=0 AND sms_key IS NOT NULL",
            arrayOf(Categories.SELF),
        ).use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) } }
            .forEach { (id, m, body) ->
                if (Categorizer.incomeCategory(m, body) == Categories.SELF) {
                    n += writableDatabase.update("txns", ContentValues().apply { put("category", Categories.SELF); put("ignored", 1) }, "id=?", arrayOf(id.toString()))
                }
            }
        return n
    }

    /** Re-apply every saved rule to name variants (one-time after the matching got smarter). */
    fun reapplyRules() {
        val rules = allRules()
        rules.forEach { (k, v) -> applyRule(k, v, rules) }
    }
}
