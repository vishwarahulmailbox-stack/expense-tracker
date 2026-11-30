package com.expensetracker.sms

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

/** Real SQLite (Robolectric): moving a bill onto a date that already has one used to crash. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class DbBillsTest {
    private val db get() = Db.get(RuntimeEnvironment.getApplication())

    @Test fun movingBillOntoNextOccurrenceDoesNotCrash() {
        val d1 = LocalDate.of(2026, 12, 5)
        val d2 = d1.plusMonths(1)
        val a = db.saveBill(Bill(series = "s1", name = "BESCOM", kind = BillKind.ELECTRICITY, amount = 900.0, dueDate = d1, recurrence = Recurrence.MONTHLY))
        db.saveBill(Bill(series = "s1", name = "BESCOM", kind = BillKind.ELECTRICITY, amount = 900.0, dueDate = d2, recurrence = Recurrence.MONTHLY))
        val bill = db.bill(a)!!
        db.saveBill(bill.copy(dueDate = d2)) // same series + same date as the other one
        val series = db.billsInSeries("s1")
        assertEquals(1, series.size)
        assertEquals(d2, series[0].dueDate)
    }

    @Test fun movingOntoAPaidBillGivesAMessage() {
        val d1 = LocalDate.of(2027, 1, 10)
        val a = db.saveBill(Bill(series = "s2", name = "LIC", kind = BillKind.INSURANCE, amount = 5000.0, dueDate = d1, recurrence = Recurrence.MONTHLY))
        db.saveBill(Bill(series = "s2", name = "LIC", kind = BillKind.INSURANCE, amount = 5000.0, dueDate = d1.plusMonths(1), recurrence = Recurrence.MONTHLY, paid = true))
        val err = runCatching { db.saveBill(db.bill(a)!!.copy(dueDate = d1.plusMonths(1))) }.exceptionOrNull()
        assertTrue(err is IllegalStateException)
    }
}
