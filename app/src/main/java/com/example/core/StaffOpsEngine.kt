package com.example.core

import com.example.data.Bill
import com.example.data.Expense
import com.example.data.RefundRecord
import com.example.data.SplitPaymentRecord
import com.example.data.StaffAttendanceEntry
import com.example.data.StaffMember
import com.example.data.StaffShiftRecord
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Pure offline-first Staff Operations & Cash Drawer Shift engine (Wave 4).
 *
 * Guarantees:
 * - Daily attendance history is idempotent per `(staffId, dateIso)`.
 * - Payable salary calculations are explicitly framed as estimates based on logged days.
 * - Cash drawer expected closing uses live recorded CASH bills, refunds, and expenses only.
 * - Variance is flagged honestly as SHORTAGE / EXCESS / BALANCED — never silently written to any ledger.
 */
object StaffOpsEngine {

    val SUPPORTED_ROLES = listOf("OWNER", "MANAGER", "CASHIER", "STOCK_KEEPER", "HELPER")
    val ATTENDANCE_STATUSES = listOf("PRESENT", "ABSENT", "LEAVE")

    data class RolePreset(
        val role: String,
        val defaultPermissions: String,
        val description: String
    )

    val ROLE_PRESETS = listOf(
        RolePreset("OWNER", "ALL", "Full shop control, backup & reports"),
        RolePreset("MANAGER", "POS,KHATA,STOCK,REPORTS", "Billing, stock, Khata & reports"),
        RolePreset("CASHIER", "POS,KHATA", "Billing, receipts & customer lookup"),
        RolePreset("STOCK_KEEPER", "STOCK,ORDERS", "Inventory, batches & supplier orders"),
        RolePreset("HELPER", "ASSIST", "Packing & floor support only")
    )

    fun presetForRole(role: String): RolePreset {
        return ROLE_PRESETS.firstOrNull { it.role.equals(role.trim(), ignoreCase = true) }
            ?: ROLE_PRESETS.first { it.role == "CASHIER" }
    }

    fun todayDateIso(nowMillis: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
    }

    fun currentYearMonth(nowMillis: Long = System.currentTimeMillis()): String {
        return SimpleDateFormat("yyyy-MM", Locale.US).format(Date(nowMillis))
    }

    fun upsertDailyAttendance(
        existing: List<StaffAttendanceEntry>,
        staff: StaffMember,
        status: String,
        dateIso: String = todayDateIso(),
        note: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): List<StaffAttendanceEntry> {
        if (staff.id.isBlank() || dateIso.isBlank()) return existing
        val safeStatus = if (status.uppercase() in ATTENDANCE_STATUSES) status.uppercase() else "PRESENT"
        val key = IdempotencyKeys.deterministicDocId("att", "${staff.id}|$dateIso")
        val updatedEntry = StaffAttendanceEntry(
            id = key,
            staffId = staff.id,
            staffName = staff.name,
            dateIso = dateIso,
            status = safeStatus,
            note = note.trim().take(120),
            updatedAtMillis = nowMillis
        )
        val others = existing.filterNot { it.staffId == staff.id && it.dateIso == dateIso }
        return (listOf(updatedEntry) + others).sortedByDescending { it.updatedAtMillis }
    }

    data class StaffMonthlyAttendanceSummary(
        val staffId: String,
        val yearMonth: String,
        val presentDays: Int,
        val absentDays: Int,
        val leaveDays: Int,
        val recordedDays: Int,
        val estimatedPayableSalary: Double
    )

    fun summarizeMonthlyAttendance(
        staff: StaffMember,
        entries: List<StaffAttendanceEntry>,
        yearMonth: String = currentYearMonth(),
        daysBasis: Int = 30
    ): StaffMonthlyAttendanceSummary {
        val monthEntries = entries.filter {
            it.staffId == staff.id && it.dateIso.startsWith(yearMonth)
        }
        val present = monthEntries.count { it.status == "PRESENT" }
        val absent = monthEntries.count { it.status == "ABSENT" }
        val leave = monthEntries.count { it.status == "LEAVE" }
        val recorded = monthEntries.size
        val payable = if (staff.monthlySalary <= 0.0 || recorded == 0 || daysBasis <= 0) {
            0.0
        } else {
            val paidUnits = (present + leave).toDouble().coerceAtMost(daysBasis.toDouble())
            roundTwo((paidUnits / daysBasis.toDouble()) * staff.monthlySalary)
        }
        return StaffMonthlyAttendanceSummary(
            staffId = staff.id,
            yearMonth = yearMonth,
            presentDays = present,
            absentDays = absent,
            leaveDays = leave,
            recordedDays = recorded,
            estimatedPayableSalary = payable
        )
    }

    data class ShiftCashBreakdown(
        val cashSalesIn: Double,
        val cashRefundsOut: Double,
        val cashExpensesOut: Double,
        val expectedClosingCash: Double
    )

    fun computeExpectedShiftCash(
        openingCash: Double,
        bills: List<Bill>,
        splitPayments: List<SplitPaymentRecord>,
        refunds: List<RefundRecord>,
        expenses: List<Expense>,
        openedAtMillis: Long,
        closedAtMillis: Long = System.currentTimeMillis()
    ): ShiftCashBreakdown {
        val safeStart = openedAtMillis
        val safeEnd = maxOf(openedAtMillis, closedAtMillis)
        val splitsByBillId = splitPayments.filter { it.billId.isNotBlank() }.associateBy { it.billId }

        val cashSalesIn = bills
            .filter { b ->
                val ts = b.createdAt?.toDate()?.time ?: 0L
                ts in safeStart..safeEnd
            }
            .sumOf { b ->
                val split = splitsByBillId[b.id]
                when {
                    split != null -> split.cashAmount.coerceAtLeast(0.0)
                    b.paymentMode.equals("CASH", ignoreCase = true) -> b.paidAmount.coerceAtLeast(0.0)
                    b.paymentMode.equals("PARTIAL", ignoreCase = true) -> b.paidAmount.coerceAtLeast(0.0)
                    else -> 0.0
                }
            }

        val cashRefundsOut = refunds
            .filter { r ->
                r.timestampMillis in safeStart..safeEnd &&
                    r.paymentMode.equals("CASH", ignoreCase = true)
            }
            .sumOf { it.refundAmount.coerceAtLeast(0.0) }

        val cashExpensesOut = expenses
            .filter { e ->
                val ts = e.createdAt?.toDate()?.time ?: 0L
                ts in safeStart..safeEnd && e.paymentMode.equals("CASH", ignoreCase = true)
            }
            .sumOf { it.amount.coerceAtLeast(0.0) }

        val expected = roundTwo(openingCash.coerceAtLeast(0.0) + cashSalesIn - cashRefundsOut - cashExpensesOut)
        return ShiftCashBreakdown(
            cashSalesIn = roundTwo(cashSalesIn),
            cashRefundsOut = roundTwo(cashRefundsOut),
            cashExpensesOut = roundTwo(cashExpensesOut),
            expectedClosingCash = expected
        )
    }

    fun openShift(
        existingShifts: List<StaffShiftRecord>,
        staffId: String,
        staffName: String,
        openingCash: Double,
        note: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): Result<StaffShiftRecord> {
        if (existingShifts.any { it.status == "OPEN" }) {
            return Result.failure(IllegalStateException("A cash drawer shift is already open. Close it first."))
        }
        val safeOpening = roundTwo(openingCash.coerceAtLeast(0.0))
        val dateIso = todayDateIso(nowMillis)
        val idemKey = IdempotencyKeys.sha256Hex("shift_open|$staffId|$dateIso|$nowMillis")
        val shift = StaffShiftRecord(
            id = IdempotencyKeys.deterministicDocId("shf", idemKey),
            staffId = staffId,
            staffName = staffName.trim().ifBlank { "Owner" },
            dateIso = dateIso,
            openedAtMillis = nowMillis,
            closedAtMillis = 0L,
            openingCash = safeOpening,
            expectedClosingCash = safeOpening,
            actualClosingCash = 0.0,
            variance = 0.0,
            status = "OPEN",
            note = note.trim().take(200),
            idempotencyKey = idemKey
        )
        return Result.success(shift)
    }

    fun closeShift(
        shift: StaffShiftRecord,
        actualClosingCash: Double,
        bills: List<Bill>,
        splitPayments: List<SplitPaymentRecord>,
        refunds: List<RefundRecord>,
        expenses: List<Expense>,
        note: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ): Result<StaffShiftRecord> {
        if (shift.status != "OPEN") {
            return Result.failure(IllegalStateException("This shift is already closed."))
        }
        if (!actualClosingCash.isFinite() || actualClosingCash < 0.0) {
            return Result.failure(IllegalArgumentException("Counted cash cannot be negative."))
        }
        val breakdown = computeExpectedShiftCash(
            openingCash = shift.openingCash,
            bills = bills,
            splitPayments = splitPayments,
            refunds = refunds,
            expenses = expenses,
            openedAtMillis = shift.openedAtMillis,
            closedAtMillis = nowMillis
        )
        val safeActual = roundTwo(actualClosingCash)
        val variance = roundTwo(safeActual - breakdown.expectedClosingCash)
        val combinedNote = listOf(shift.note, note.trim())
            .filter { it.isNotBlank() }
            .joinToString(" | ")
            .take(240)
        return Result.success(
            shift.copy(
                closedAtMillis = nowMillis,
                cashSalesIn = breakdown.cashSalesIn,
                cashRefundsOut = breakdown.cashRefundsOut,
                cashExpensesOut = breakdown.cashExpensesOut,
                expectedClosingCash = breakdown.expectedClosingCash,
                actualClosingCash = safeActual,
                variance = variance,
                status = "CLOSED",
                note = combinedNote
            )
        )
    }

    fun varianceLabel(variance: Double): String = when {
        variance > 0.01 -> "Excess +${formatInr(variance, true)}"
        variance < -0.01 -> "Shortage -${formatInr(-variance, true)}"
        else -> "Balanced"
    }
}
