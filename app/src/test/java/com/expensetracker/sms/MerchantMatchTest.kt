package com.expensetracker.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MerchantMatchTest {
    @Test fun sameNameDifferentBanks() {
        assertTrue(MerchantMatch.matches("Vikas", "Vikas Yadav"))          // Union "Fv.Vikas" vs Kotak "to Vikas Yadav"
        assertTrue(MerchantMatch.matches("LALIT KU", "Lalit Kumar"))      // cut-off last word
        assertTrue(MerchantMatch.matches("Mr. RAHUL RAVINDRA V", "rahul ravindra vishwakarma"))
        assertTrue(MerchantMatch.matches("Policyba", "Policybazaar Insurance"))
        assertTrue(MerchantMatch.matches("SWIGGY", "Swiggy Pvt Ltd"))
    }

    @Test fun differentPayeesDontMatch() {
        assertFalse(MerchantMatch.matches("Vikas Yadav", "Vikas Sharma"))
        assertFalse(MerchantMatch.matches("Ram", "Ramesh Kirana"))         // too short to guess
        assertFalse(MerchantMatch.matches("Uber", "Zomato"))
    }

    @Test fun bestPrefersExactThenLongest() {
        val rules = mapOf("vikas" to "Junk Food", "vikas yadav" to "Family Transfer")
        assertEquals("Family Transfer", MerchantMatch.best("Vikas Yadav", rules)?.second)
        assertEquals("Junk Food", MerchantMatch.best("Vikas", rules)?.second)
        assertEquals("Junk Food", MerchantMatch.best("VIKAS KUMAR", rules)?.second)
        assertEquals(null, MerchantMatch.best("Sunita", rules))
    }

    @Test fun personNamesKeepAlwaysUseOff() {
        assertTrue(Categorizer.looksLikeName("Vikas"))
        assertTrue(Categorizer.looksLikeName("Sunita Kanda"))
        assertFalse(Categorizer.looksLikeName("Swiggy"))
        assertFalse(Categorizer.looksLikeName("Jay Ambey General Store"))
        assertFalse(Categorizer.looksLikeName("UBER INDIA SYSTEMS"))
    }
}
