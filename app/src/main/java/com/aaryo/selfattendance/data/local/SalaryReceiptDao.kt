package com.aaryo.selfattendance.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.aaryo.selfattendance.data.model.SalaryReceiptEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SalaryReceiptDao {

    @Query(
        "SELECT * FROM salary_receipts WHERE userId = :userId AND month = :month AND year = :year LIMIT 1"
    )
    fun observeReceipt(userId: String, month: Int, year: Int): Flow<SalaryReceiptEntity?>

    @Query(
        "SELECT * FROM salary_receipts WHERE userId = :userId ORDER BY year DESC, month DESC"
    )
    fun observeAllReceipts(userId: String): Flow<List<SalaryReceiptEntity>>

    @Query(
        "SELECT * FROM salary_receipts WHERE userId = :userId AND month = :month AND year = :year LIMIT 1"
    )
    suspend fun getReceiptOnce(userId: String, month: Int, year: Int): SalaryReceiptEntity?

    @Query(
        "SELECT * FROM salary_receipts WHERE userId = :userId"
    )
    suspend fun getAllReceiptsOnce(userId: String): List<SalaryReceiptEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReceipt(receipt: SalaryReceiptEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertReceipts(receipts: List<SalaryReceiptEntity>)

    @Query(
        "DELETE FROM salary_receipts WHERE userId = :userId AND month = :month AND year = :year"
    )
    suspend fun deleteReceipt(userId: String, month: Int, year: Int)
}
