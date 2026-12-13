package com.aaryo.selfattendance.data.repository

import com.aaryo.selfattendance.data.local.SalaryReceiptDao
import com.aaryo.selfattendance.data.model.SalaryReceiptEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SalaryReceiptRepositoryTest {

    /**
     * In-memory fake DAO enforcing the same composite uniqueness on (userId, month, year)
     * as the Room `@Entity` unique index.
     */
    private class FakeSalaryReceiptDao : SalaryReceiptDao {
        private val store = MutableStateFlow<Map<String, SalaryReceiptEntity>>(emptyMap())

        override fun observeReceipt(userId: String, month: Int, year: Int): Flow<SalaryReceiptEntity?> =
            store.map { map -> map.values.firstOrNull { it.userId == userId && it.month == month && it.year == year } }

        override fun observeAllReceipts(userId: String): Flow<List<SalaryReceiptEntity>> =
            store.map { map ->
                map.values.filter { it.userId == userId }
                    .sortedWith(compareByDescending<SalaryReceiptEntity> { it.year }.thenByDescending { it.month })
            }

        override suspend fun getReceiptOnce(userId: String, month: Int, year: Int): SalaryReceiptEntity? =
            store.value.values.firstOrNull { it.userId == userId && it.month == month && it.year == year }

        override suspend fun getAllReceiptsOnce(userId: String): List<SalaryReceiptEntity> =
            store.value.values.filter { it.userId == userId }

        override suspend fun upsertReceipt(receipt: SalaryReceiptEntity) {
            val next = store.value.toMutableMap()
            // Enforce unique (userId, month, year) just like Room's REPLACE strategy
            val existingKey = next.entries.firstOrNull {
                it.value.userId == receipt.userId &&
                    it.value.month == receipt.month &&
                    it.value.year == receipt.year
            }?.key
            if (existingKey != null && existingKey != receipt.id) {
                next.remove(existingKey)
            }
            next[receipt.id] = receipt
            store.value = next
        }

        override suspend fun upsertReceipts(receipts: List<SalaryReceiptEntity>) {
            receipts.forEach { upsertReceipt(it) }
        }

        override suspend fun deleteReceipt(userId: String, month: Int, year: Int) {
            val next = store.value.toMutableMap()
            next.entries.removeIf {
                it.value.userId == userId && it.value.month == month && it.value.year == year
            }
            store.value = next
        }

        fun totalCount(): Int = store.value.size
    }

    @Test
    fun confirmSalaryReceipt_persistsOffline_andPreservesActualAmountSeparatelyFromExpected() = runBlocking {
        val dao = FakeSalaryReceiptDao()
        val repo = SalaryReceiptRepository(dao = dao, firestoreProvider = { null })

        val result = repo.confirmOrUpdateReceipt(
            userId = "user_1",
            month = 3,
            year = 2026,
            expectedSalary = 18000.0,
            receivedAmount = 17500.50,
            receivedDate = "2026-04-05"
        )

        assertTrue(result.isSuccess)
        val saved = repo.observeReceipt("user_1", 3, 2026).first()
        assertNotNull(saved)
        assertEquals(SalaryReceiptEntity.STATUS_RECEIVED, saved!!.status)
        assertTrue(saved.isReceived)
        assertEquals(18000.0, saved.expectedSalary, 0.001)
        assertEquals(17500.50, saved.receivedAmount, 0.001)
        assertEquals("2026-04-05", saved.receivedDate)
    }

    @Test
    fun duplicatePrevention_updatingSameMonthReplacesSingleRecordAndKeepsCreatedAt() = runBlocking {
        val dao = FakeSalaryReceiptDao()
        val repo = SalaryReceiptRepository(dao = dao, firestoreProvider = { null })

        val first = repo.confirmOrUpdateReceipt(
            userId = "user_1",
            month = 4,
            year = 2026,
            expectedSalary = 20000.0,
            receivedAmount = 19000.0,
            receivedDate = "2026-05-01"
        ).getOrThrow()

        val second = repo.confirmOrUpdateReceipt(
            userId = "user_1",
            month = 4,
            year = 2026,
            expectedSalary = 20000.0,
            receivedAmount = 20500.0,
            receivedDate = "2026-05-03"
        ).getOrThrow()

        assertEquals(1, dao.totalCount())
        assertEquals(first.id, second.id)
        assertEquals(first.createdAt, second.createdAt)
        assertEquals(20500.0, second.receivedAmount, 0.001)
        assertEquals("2026-05-03", second.receivedDate)
    }

    @Test
    fun monthWiseIsolation_previousMonthsRetainStatus_andNewMonthsStartUnconfirmed() = runBlocking {
        val dao = FakeSalaryReceiptDao()
        val repo = SalaryReceiptRepository(dao = dao, firestoreProvider = { null })

        repo.confirmOrUpdateReceipt(
            userId = "user_1",
            month = 2,
            year = 2026,
            expectedSalary = 15000.0,
            receivedAmount = 15000.0,
            receivedDate = "2026-03-02"
        )

        val febReceipt = repo.observeReceipt("user_1", 2, 2026).first()
        val marReceipt = repo.observeReceipt("user_1", 3, 2026).first()
        val otherUserFeb = repo.observeReceipt("user_2", 2, 2026).first()

        assertNotNull(febReceipt)
        assertTrue(febReceipt!!.isReceived)
        assertNull(marReceipt)
        assertNull(otherUserFeb)
    }

    @Test
    fun removeReceipt_revertsMonthToUnconfirmed_andNegativeAmountFailsValidation() = runBlocking {
        val dao = FakeSalaryReceiptDao()
        val repo = SalaryReceiptRepository(dao = dao, firestoreProvider = { null })

        val invalid = repo.confirmOrUpdateReceipt(
            userId = "user_1",
            month = 5,
            year = 2026,
            expectedSalary = 15000.0,
            receivedAmount = -100.0,
            receivedDate = "2026-06-01"
        )
        assertFalse(invalid.isSuccess)
        assertEquals(0, dao.totalCount())

        repo.confirmOrUpdateReceipt(
            userId = "user_1",
            month = 5,
            year = 2026,
            expectedSalary = 15000.0,
            receivedAmount = 15000.0,
            receivedDate = "2026-06-01"
        )
        assertNotNull(repo.getReceiptOnce("user_1", 5, 2026))

        val removed = repo.removeReceipt("user_1", 5, 2026)
        assertTrue(removed.isSuccess)
        assertNull(repo.getReceiptOnce("user_1", 5, 2026))
    }
}
