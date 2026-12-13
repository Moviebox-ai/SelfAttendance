package com.aaryo.selfattendance.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.Locale

/**
 * Stores explicit user-confirmed monthly salary receipts.
 *
 * Uniqueness is enforced at both the primary key (`id`) and SQLite unique index
 * `(userId, month, year)` levels so duplicate receipts for the same user/month
 * are impossible, while each month independently retains its own receipt status.
 */
@Entity(
    tableName = "salary_receipts",
    indices = [
        Index(value = ["userId", "month", "year"], unique = true),
        Index(value = ["userId"])
    ]
)
data class SalaryReceiptEntity(
    @PrimaryKey
    val id: String,
    val userId: String,
    val month: Int,              // 1..12
    val year: Int,               // e.g. 2026
    val expectedSalary: Double,
    val receivedAmount: Double,
    val receivedDate: String,    // ISO YYYY-MM-DD (independent of attendance dates)
    val status: String = STATUS_RECEIVED,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    val isReceived: Boolean
        get() = status == STATUS_RECEIVED

    companion object {
        const val STATUS_RECEIVED = "RECEIVED"
        const val STATUS_UNCONFIRMED = "UNCONFIRMED"

        fun monthKey(year: Int, month: Int): String =
            String.format(Locale.US, "%04d-%02d", year, month)

        fun buildId(userId: String, year: Int, month: Int): String =
            "${userId}_${monthKey(year, month)}"
    }
}
