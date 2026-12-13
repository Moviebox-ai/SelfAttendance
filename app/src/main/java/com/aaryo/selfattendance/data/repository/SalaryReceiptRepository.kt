package com.aaryo.selfattendance.data.repository

import android.content.Context
import android.util.Log
import com.aaryo.selfattendance.data.local.AttendanceDatabase
import com.aaryo.selfattendance.data.local.SalaryReceiptDao
import com.aaryo.selfattendance.data.model.SalaryReceiptEntity
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.time.LocalDate
import kotlin.math.round

/**
 * Offline-first repository for personal monthly salary receipt confirmations.
 *
 * - Room (`salary_receipts`) is the single source of truth for instant offline reads/writes.
 * - Firestore (`users/{uid}/salaryReceipts/{YYYY-MM}`) syncs automatically in the background
 *   whenever the user is authenticated, with offline write queueing.
 * - Duplicate records for the same `(userId, month, year)` are prevented via deterministic IDs
 *   and SQLite's composite unique index.
 */
class SalaryReceiptRepository(
    private val dao: SalaryReceiptDao,
    private val firestoreProvider: () -> FirebaseFirestore? = {
        runCatching { FirebaseFirestore.getInstance() }.getOrNull()
    }
) {

    constructor(context: Context) : this(
        dao = AttendanceDatabase.getDatabase(context.applicationContext).salaryReceiptDao()
    )

    companion object {
        private const val TAG = "SalaryReceiptRepository"
        private const val LOCAL_FALLBACK_UID = "local_user"
        private val ISO_DATE_REGEX = Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$")

        fun round2(value: Double): Double = round(value.coerceAtLeast(0.0) * 100.0) / 100.0

        fun buildValidatedReceipt(
            userId: String,
            month: Int,
            year: Int,
            expectedSalary: Double,
            receivedAmount: Double,
            receivedDate: String,
            existingCreatedAt: Long? = null,
            nowMs: Long = System.currentTimeMillis()
        ): SalaryReceiptEntity {
            require(userId.isNotBlank()) { "User ID must not be blank" }
            require(month in 1..12) { "Month must be between 1 and 12" }
            require(year in 2000..2100) { "Year out of supported range" }
            require(receivedAmount >= 0.0) { "Received amount cannot be negative" }

            val normalizedDate = if (ISO_DATE_REGEX.matches(receivedDate.trim())) {
                receivedDate.trim()
            } else {
                LocalDate.now().toString()
            }

            return SalaryReceiptEntity(
                id = SalaryReceiptEntity.buildId(userId, year, month),
                userId = userId,
                month = month,
                year = year,
                expectedSalary = round2(expectedSalary),
                receivedAmount = round2(receivedAmount),
                receivedDate = normalizedDate,
                status = SalaryReceiptEntity.STATUS_RECEIVED,
                createdAt = existingCreatedAt ?: nowMs,
                updatedAt = nowMs
            )
        }
    }

    fun observeReceipt(userId: String, month: Int, year: Int): Flow<SalaryReceiptEntity?> =
        dao.observeReceipt(userId, month, year)

    fun observeAllReceipts(userId: String): Flow<List<SalaryReceiptEntity>> =
        dao.observeAllReceipts(userId)

    suspend fun getReceiptOnce(userId: String, month: Int, year: Int): SalaryReceiptEntity? =
        withContext(Dispatchers.IO) {
            dao.getReceiptOnce(userId, month, year)
        }

    /**
     * Explicitly confirms or updates the user's received salary for [month]/[year].
     * Never modifies attendance records or treats expected salary as received automatically.
     */
    suspend fun confirmOrUpdateReceipt(
        userId: String,
        month: Int,
        year: Int,
        expectedSalary: Double,
        receivedAmount: Double,
        receivedDate: String
    ): Result<SalaryReceiptEntity> = withContext(Dispatchers.IO) {
        try {
            val existing = dao.getReceiptOnce(userId, month, year)
            val entity = buildValidatedReceipt(
                userId = userId,
                month = month,
                year = year,
                expectedSalary = expectedSalary,
                receivedAmount = receivedAmount,
                receivedDate = receivedDate,
                existingCreatedAt = existing?.createdAt
            )

            // 1. Persist locally first (works 100% offline, replaces existing month entry safely)
            dao.upsertReceipt(entity)

            // 2. Best-effort Firestore sync (offline cache queues writes when disconnected)
            syncSingleToCloud(entity)

            Result.success(entity)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("confirmOrUpdateReceipt failed for $year-$month: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Removes a confirmed receipt for [month]/[year] if the user wants to revert to unconfirmed.
     */
    suspend fun removeReceipt(
        userId: String,
        month: Int,
        year: Int
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            dao.deleteReceipt(userId, month, year)
            deleteSingleFromCloud(userId, year, month)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("removeReceipt failed for $year-$month: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Pulls salary receipts from Firestore and merges into Room without clobbering
     * newer local offline edits. Also pushes any local-only records up to cloud.
     */
    suspend fun syncWithCloud(userId: String) = withContext(Dispatchers.IO) {
        if (userId.isBlank() || userId == LOCAL_FALLBACK_UID) return@withContext
        val db = firestoreProvider() ?: return@withContext

        try {
            val snapshot = db.collection("users")
                .document(userId)
                .collection("salaryReceipts")
                .get()
                .await()

            val localMap = dao.getAllReceiptsOnce(userId).associateBy { it.id }
            val remoteList = snapshot.documents.mapNotNull { fromDocument(userId, it) }
            val remoteMap = remoteList.associateBy { it.id }

            val toUpsertLocal = mutableListOf<SalaryReceiptEntity>()
            remoteList.forEach { remote ->
                val local = localMap[remote.id]
                if (local == null || remote.updatedAt >= local.updatedAt) {
                    toUpsertLocal.add(remote)
                }
            }
            if (toUpsertLocal.isNotEmpty()) {
                dao.upsertReceipts(toUpsertLocal)
            }

            // Push any local-only or fresher offline records to Firestore
            localMap.values.forEach { local ->
                val remote = remoteMap[local.id]
                if (remote == null || local.updatedAt > remote.updatedAt) {
                    syncSingleToCloud(local)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            logError("syncWithCloud failed for $userId: ${e.message}", e)
        }
    }

    private fun syncSingleToCloud(entity: SalaryReceiptEntity) {
        if (entity.userId.isBlank() || entity.userId == LOCAL_FALLBACK_UID) return
        val db = firestoreProvider() ?: return
        val docId = SalaryReceiptEntity.monthKey(entity.year, entity.month)
        val payload = hashMapOf<String, Any>(
            "id" to entity.id,
            "userId" to entity.userId,
            "month" to entity.month,
            "year" to entity.year,
            "expectedSalary" to entity.expectedSalary,
            "receivedAmount" to entity.receivedAmount,
            "receivedDate" to entity.receivedDate,
            "status" to entity.status,
            "createdAt" to entity.createdAt,
            "updatedAt" to entity.updatedAt
        )
        db.collection("users")
            .document(entity.userId)
            .collection("salaryReceipts")
            .document(docId)
            .set(payload)
            .addOnFailureListener { e ->
                logError("Firestore sync failed for $docId: ${e.message}", e)
            }
    }

    private fun deleteSingleFromCloud(userId: String, year: Int, month: Int) {
        if (userId.isBlank() || userId == LOCAL_FALLBACK_UID) return
        val db = firestoreProvider() ?: return
        val docId = SalaryReceiptEntity.monthKey(year, month)
        db.collection("users")
            .document(userId)
            .collection("salaryReceipts")
            .document(docId)
            .delete()
            .addOnFailureListener { e ->
                logError("Firestore delete failed for $docId: ${e.message}", e)
            }
    }

    private fun fromDocument(userId: String, doc: DocumentSnapshot): SalaryReceiptEntity? {
        return try {
            val month = (doc.getLong("month") ?: return null).toInt()
            val year = (doc.getLong("year") ?: return null).toInt()
            if (month !in 1..12 || year !in 2000..2100) return null

            val receivedDate = doc.getString("receivedDate")
                ?.takeIf { ISO_DATE_REGEX.matches(it) }
                ?: LocalDate.now().toString()
            val status = doc.getString("status") ?: SalaryReceiptEntity.STATUS_RECEIVED
            val now = System.currentTimeMillis()

            SalaryReceiptEntity(
                id = doc.getString("id")?.takeIf { it.isNotBlank() }
                    ?: SalaryReceiptEntity.buildId(userId, year, month),
                userId = userId,
                month = month,
                year = year,
                expectedSalary = round2(doc.getDouble("expectedSalary") ?: 0.0),
                receivedAmount = round2(doc.getDouble("receivedAmount") ?: 0.0),
                receivedDate = receivedDate,
                status = status,
                createdAt = doc.getLong("createdAt") ?: now,
                updatedAt = doc.getLong("updatedAt") ?: now
            )
        } catch (e: Exception) {
            logError("Failed to parse salaryReceipt doc ${doc.id}: ${e.message}", e)
            null
        }
    }

    private fun logError(message: String, throwable: Throwable? = null) {
        runCatching {
            if (throwable != null) Log.e(TAG, message, throwable) else Log.e(TAG, message)
        }
    }
}
