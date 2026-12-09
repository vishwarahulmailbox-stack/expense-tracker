package com.expensetracker.sms

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.YearMonth

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DbPlanningTest {
    private val db get() = Db.get(RuntimeEnvironment.getApplication())

    @Test fun budgetChangeKeepsEarlierMonths() {
        val nov = YearMonth.of(2026, 11); val dec = YearMonth.of(2026, 12)
        db.setBudget("Food", 5000.0, nov)
        db.setBudget("Food", 8000.0, dec)
        assertEquals(5000.0, db.budgets(nov)["Food"]!!, 0.01)
        assertEquals(8000.0, db.budgets(dec)["Food"]!!, 0.01)
        assertEquals(8000.0, db.budgets(dec.plusMonths(3))["Food"]!!, 0.01)
        assertNull(db.budgets(nov.minusMonths(1))["Food"])
        db.setBudget("Food", 0.0, dec.plusMonths(1))
        assertNull(db.budgets(dec.plusMonths(1))["Food"])
        assertEquals(8000.0, db.budgets(dec)["Food"]!!, 0.01)
    }

    @Test fun goalsSaveAndDelete() {
        val id = db.saveGoal(Goal(name = "Goa trip", target = 20000.0))
        db.saveGoal(db.goals().first { it.id == id }.copy(saved = 5000.0))
        val g = db.goals().first { it.id == id }
        assertEquals(0.25, g.progress, 0.001)
        db.deleteGoal(id)
        assertEquals(0, db.goals().count { it.id == id })
    }

    @Test fun manualBalanceOverridesAccount() {
        db.setManualBalance("HDFC|1234", 4200.0)
        db.setManualBalance("HDFC|1234", null)
    }
}
