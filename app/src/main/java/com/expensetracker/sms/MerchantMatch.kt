package com.expensetracker.sms

/**
 * Banks write the same payee differently: Kotak "Vikas Yadav", Union Bank "Fv.Vikas",
 * another "LALIT KU" for "Lalit Kumar". A category rule saved for one form should also
 * catch the others. Pure functions, unit-tested.
 */
object MerchantMatch {
    private val titles = setOf("mr", "mrs", "ms", "miss", "dr", "shri", "smt", "sri")
    private val suffixes = setOf("pvt", "ltd", "private", "limited", "llp", "inc", "co", "the", "india")

    fun tokens(name: String): List<String> {
        val t = name.lowercase().replace(Regex("[^a-z0-9 ]"), " ").split(' ').filter { it.isNotBlank() }
        return t.dropWhile { it in titles }.dropLastWhile { it in suffixes }.ifEmpty { t }
    }

    fun key(name: String) = tokens(name).joinToString(" ")

    /**
     * Same payee? Equal after cleaning, or the shorter name is the start of the longer one:
     * all its words equal, except the last which may be cut short ("ku" → "kumar", "v" → "vishwakarma").
     * Needs at least 4 letters so very short names don't catch everything.
     */
    fun matches(a: String, b: String): Boolean {
        val x = tokens(a)
        val y = tokens(b)
        if (x.isEmpty() || y.isEmpty()) return false
        if (x == y) return true
        val (s, l) = if (x.size <= y.size) x to y else y to x
        if (s.joinToString("").length < 4) return false
        for (i in s.indices) {
            val last = i == s.lastIndex
            if (last) {
                // an initial is fine after a full name ("Rahul Ravindra V"), a lone letter is not
                val min = if (s.size >= 2) 1 else 2
                if (s[i].length < min || !l[i].startsWith(s[i])) return false
            } else if (s[i] != l[i]) return false
        }
        return true
    }

    /** Best rule for a merchant: the exact one, else the longest that matches. */
    fun best(merchant: String, rules: Map<String, String>): Pair<String, String>? {
        val k = key(merchant)
        rules.entries.firstOrNull { key(it.key) == k }?.let { return it.key to it.value }
        return rules.entries.filter { matches(it.key, merchant) }
            .maxByOrNull { key(it.key).length }?.let { it.key to it.value }
    }
}
