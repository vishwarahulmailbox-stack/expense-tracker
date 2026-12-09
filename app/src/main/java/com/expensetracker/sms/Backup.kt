package com.expensetracker.sms

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Password-protected backup of everything the app keeps: transactions, categories, rules,
 * budgets, bills, accounts, skipped SMS, AI learning and settings. One file the user saves
 * wherever they like (Drive, Downloads…). No internet involved.
 *
 * File: "ETBK" + version(1) + salt(16) + iv(12) + AES-256-GCM(gzip(JSON)), key = PBKDF2-SHA256(password).
 */
object Backup {
    private val MAGIC = "ETBK".toByteArray()
    private const val VERSION: Byte = 1
    private const val ITERATIONS = 120_000
    private val TABLES = listOf("txns", "budgets", "budget_history", "goals", "rules", "categories", "accounts", "bills", "ml_user", "ml_user_docs", "skipped")
    private const val PREFS = "prefs"

    class WrongPassword : Exception("Wrong password, or the file is damaged")
    class BadFile(msg: String) : Exception(msg)

    data class Summary(val txns: Int, val bills: Int, val created: Long)

    // ------------------------------------------------------------ export

    fun export(ctx: Context, password: String): ByteArray {
        val db = Db.get(ctx).readableDatabase
        val root = JSONObject()
        root.put("format", 1)
        root.put("dbVersion", db.version)
        root.put("created", System.currentTimeMillis())
        val tables = JSONObject()
        TABLES.forEach { t ->
            val rows = JSONArray()
            runCatching {
                db.rawQuery("SELECT * FROM $t", null).use { c -> while (c.moveToNext()) rows.put(rowJson(c)) }
            }
            tables.put(t, rows)
        }
        root.put("tables", tables)
        root.put("prefs", prefsJson(ctx))
        return encrypt(gzip(root.toString().toByteArray(Charsets.UTF_8)), password)
    }

    private fun rowJson(c: Cursor): JSONObject {
        val o = JSONObject()
        for (i in 0 until c.columnCount) {
            val v: Any = when (c.getType(i)) {
                Cursor.FIELD_TYPE_NULL -> JSONObject.NULL
                Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
                Cursor.FIELD_TYPE_BLOB -> android.util.Base64.encodeToString(c.getBlob(i), android.util.Base64.NO_WRAP)
                else -> c.getString(i)
            }
            o.put(c.getColumnName(i), v)
        }
        return o
    }

    private fun prefsJson(ctx: Context): JSONObject {
        val o = JSONObject()
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all.forEach { (k, v) ->
            val e = JSONObject()
            when (v) {
                is Boolean -> { e.put("t", "b"); e.put("v", v) }
                is Int -> { e.put("t", "i"); e.put("v", v) }
                is Long -> { e.put("t", "l"); e.put("v", v) }
                is Float -> { e.put("t", "f"); e.put("v", v.toDouble()) }
                is String -> { e.put("t", "s"); e.put("v", v) }
                is Set<*> -> { e.put("t", "ss"); e.put("v", JSONArray(v.map { it.toString() })) }
                else -> return@forEach
            }
            o.put(k, e)
        }
        return o
    }

    // ------------------------------------------------------------ restore

    /** Reads the file first; nothing is replaced unless it decrypts and parses. */
    fun peek(bytes: ByteArray, password: String): Summary {
        val root = parse(bytes, password)
        val t = root.getJSONObject("tables")
        return Summary(t.optJSONArray("txns")?.length() ?: 0, t.optJSONArray("bills")?.length() ?: 0, root.optLong("created"))
    }

    fun restore(ctx: Context, bytes: ByteArray, password: String): Summary {
        val root = parse(bytes, password)
        val helper = Db.get(ctx)
        val db = helper.writableDatabase
        if (root.optInt("dbVersion") > db.version) throw BadFile("This backup was made by a newer version of the app. Update the app first.")
        val tables = root.getJSONObject("tables")
        db.beginTransaction()
        try {
            TABLES.forEach { t ->
                val rows = tables.optJSONArray(t) ?: return@forEach
                val cols = columns(db, t)
                if (cols.isEmpty()) return@forEach
                db.delete(t, null, null)
                for (i in 0 until rows.length()) {
                    val r = rows.getJSONObject(i)
                    val cv = ContentValues()
                    r.keys().forEach { k ->
                        if (k !in cols) return@forEach
                        when (val v = r.get(k)) {
                            JSONObject.NULL -> cv.putNull(k)
                            is Int -> cv.put(k, v.toLong())
                            is Long -> cv.put(k, v)
                            is Double -> cv.put(k, v)
                            is Boolean -> cv.put(k, if (v) 1 else 0)
                            else -> cv.put(k, v.toString())
                        }
                    }
                    db.insertWithOnConflict(t, null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        // Backups from before monthly budgets: their budgets apply to every month.
        if (!tables.has("budget_history")) {
            db.execSQL("INSERT OR IGNORE INTO budget_history(category, from_month, amount) SELECT category, '0000-01', amount FROM budgets")
        }
        restorePrefs(ctx, root.optJSONObject("prefs"))
        CategoryAI.reloadUser()
        return Summary(tables.optJSONArray("txns")?.length() ?: 0, tables.optJSONArray("bills")?.length() ?: 0, root.optLong("created"))
    }

    private fun columns(db: android.database.sqlite.SQLiteDatabase, table: String): Set<String> =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(c.getColumnIndexOrThrow("name"))) }
        }

    private fun restorePrefs(ctx: Context, o: JSONObject?) {
        o ?: return
        val ed = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        o.keys().forEach { k ->
            val e = o.getJSONObject(k)
            when (e.getString("t")) {
                "b" -> ed.putBoolean(k, e.getBoolean("v"))
                "i" -> ed.putInt(k, e.getInt("v"))
                "l" -> ed.putLong(k, e.getLong("v"))
                "f" -> ed.putFloat(k, e.getDouble("v").toFloat())
                "s" -> ed.putString(k, e.getString("v"))
                "ss" -> {
                    val a = e.getJSONArray("v")
                    ed.putStringSet(k, (0 until a.length()).map { a.getString(it) }.toSet())
                }
            }
        }
        ed.apply()
    }

    private fun parse(bytes: ByteArray, password: String): JSONObject {
        val json = try {
            String(gunzip(decrypt(bytes, password)), Charsets.UTF_8)
        } catch (e: WrongPassword) {
            throw e
        } catch (e: BadFile) {
            throw e
        } catch (e: Exception) {
            throw BadFile("This file isn't an Expense Tracker backup")
        }
        val root = JSONObject(json)
        if (!root.has("tables")) throw BadFile("This file isn't an Expense Tracker backup")
        return root
    }

    // ------------------------------------------------------------ crypto

    private fun key(password: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return SecretKeySpec(raw, "AES")
    }

    fun encrypt(data: ByteArray, password: String): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        val out = ByteArrayOutputStream()
        out.write(MAGIC); out.write(byteArrayOf(VERSION)); out.write(salt); out.write(iv); out.write(c.doFinal(data))
        return out.toByteArray()
    }

    fun decrypt(file: ByteArray, password: String): ByteArray {
        if (file.size < 4 + 1 + 16 + 12 + 16 || !file.copyOfRange(0, 4).contentEquals(MAGIC)) {
            throw BadFile("This file isn't an Expense Tracker backup")
        }
        val salt = file.copyOfRange(5, 21)
        val iv = file.copyOfRange(21, 33)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(password, salt), GCMParameterSpec(128, iv))
        return try {
            c.doFinal(file, 33, file.size - 33)
        } catch (e: AEADBadTagException) {
            throw WrongPassword()
        }
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }
}
