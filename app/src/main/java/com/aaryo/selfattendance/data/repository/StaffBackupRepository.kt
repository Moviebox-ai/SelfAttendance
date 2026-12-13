package com.aaryo.selfattendance.data.repository

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.aaryo.selfattendance.data.local.AttendanceDatabase
import com.aaryo.selfattendance.data.local.PreferencesManager
import com.aaryo.selfattendance.data.model.Employee
import com.aaryo.selfattendance.data.model.StaffAdvance
import com.aaryo.selfattendance.data.model.StaffAttendance
import com.aaryo.selfattendance.data.model.StaffSalaryPayout
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Firestore collection / document mapping & fire-and-forget real-time sync
 * for Business (Employer) Mode staff records.
 *
 * Structure:
 *   staffBackup/{uid}                          -> meta doc + business profile map
 *   staffBackup/{uid}/employees/{id}           -> Employee
 *   staffBackup/{uid}/attendance/{empId}_{dt}  -> StaffAttendance
 *   staffBackup/{uid}/advances/{id}            -> StaffAdvance
 *   staffBackup/{uid}/payouts/{empId}_{ym}     -> StaffSalaryPayout
 */
object StaffCloudSync {

    private const val TAG = "StaffCloudSync"
    internal const val COLLECTION_ROOT = "staffBackup"
    internal const val SUB_EMPLOYEES = "employees"
    internal const val SUB_ATTENDANCE = "attendance"
    internal const val SUB_ADVANCES = "advances"
    internal const val SUB_PAYOUTS = "payouts"
    internal const val BATCH_LIMIT = 400

    private val db: FirebaseFirestore
        get() = FirebaseFirestore.getInstance()

    private fun currentUid(): String? = try {
        FirebaseAuth.getInstance().currentUser?.uid?.takeIf { it.isNotBlank() }
    } catch (e: Exception) {
        Log.e(TAG, "FirebaseAuth unavailable: ${e.message}")
        null
    }

    internal fun rootDoc(db: FirebaseFirestore, uid: String): DocumentReference =
        db.collection(COLLECTION_ROOT).document(uid)

    internal fun attendanceDocId(employeeId: Long, date: String): String = "${employeeId}_${date}"

    internal fun payoutDocId(employeeId: Long, monthYear: String): String = "${employeeId}_${monthYear}"

    // ───────────────── Manual Entity <-> Map Converters ─────────────────
    // toObject() intentionally avoid kiya gaya hai kyunki Employee.name ka default value nahi hai.

    internal fun employeeToMap(emp: Employee): Map<String, Any> = hashMapOf(
        "id" to emp.id.coerceAtLeast(0L),
        "name" to emp.name.trim().take(100).ifBlank { "Staff" },
        "phone" to emp.phone.trim().take(40),
        "designation" to emp.designation.trim().take(100),
        "salaryType" to emp.salaryType.trim().take(30).ifBlank { Employee.SALARY_TYPE_MONTHLY },
        "baseSalary" to emp.baseSalary.coerceAtLeast(0.0),
        "hourlyRate" to emp.hourlyRate.coerceAtLeast(0.0),
        "overtimeRatePerHour" to emp.overtimeRatePerHour.coerceAtLeast(0.0),
        "shiftName" to emp.shiftName.trim().take(100),
        "shiftStartTime" to emp.shiftStartTime.trim().take(20),
        "shiftEndTime" to emp.shiftEndTime.trim().take(20),
        "standardShiftHours" to emp.standardShiftHours.coerceIn(0.0, 24.0),
        "fixedAllowance" to emp.fixedAllowance.coerceAtLeast(0.0),
        "pfDeduction" to emp.pfDeduction.coerceAtLeast(0.0),
        "esiDeduction" to emp.esiDeduction.coerceAtLeast(0.0),
        "joiningDate" to emp.joiningDate.trim().take(30),
        "weeklyOffDay" to emp.weeklyOffDay.trim().take(20).ifBlank { Employee.WEEKLY_OFF_SUNDAY },
        "isActive" to emp.isActive,
        "notes" to emp.notes.take(1000),
        "createdAt" to emp.createdAt.coerceAtLeast(0L)
    )

    internal fun employeeFromDoc(doc: DocumentSnapshot): Employee? {
        val data = doc.data ?: return null
        val id = (data["id"] as? Number)?.toLong() ?: doc.id.toLongOrNull() ?: return null
        val name = (data["name"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return Employee(
            id = id,
            name = name,
            phone = (data["phone"] as? String) ?: "",
            designation = (data["designation"] as? String) ?: "Staff",
            salaryType = (data["salaryType"] as? String) ?: Employee.SALARY_TYPE_MONTHLY,
            baseSalary = (data["baseSalary"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            hourlyRate = (data["hourlyRate"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            overtimeRatePerHour = (data["overtimeRatePerHour"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            shiftName = (data["shiftName"] as? String) ?: "Day Shift (9AM - 6PM)",
            shiftStartTime = (data["shiftStartTime"] as? String) ?: "09:00",
            shiftEndTime = (data["shiftEndTime"] as? String) ?: "18:00",
            standardShiftHours = (data["standardShiftHours"] as? Number)?.toDouble()?.coerceIn(0.0, 24.0) ?: 8.0,
            fixedAllowance = (data["fixedAllowance"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            pfDeduction = (data["pfDeduction"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            esiDeduction = (data["esiDeduction"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            joiningDate = (data["joiningDate"] as? String) ?: "",
            weeklyOffDay = (data["weeklyOffDay"] as? String)?.trim()?.ifBlank { Employee.WEEKLY_OFF_SUNDAY } ?: Employee.WEEKLY_OFF_SUNDAY,
            isActive = (data["isActive"] as? Boolean) ?: true,
            notes = (data["notes"] as? String) ?: "",
            createdAt = (data["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    internal fun attendanceToMap(att: StaffAttendance): Map<String, Any?> = hashMapOf(
        "id" to att.id.coerceAtLeast(0L),
        "employeeId" to att.employeeId,
        "date" to att.date.trim(),
        "status" to att.status.trim().take(40).ifBlank { StaffAttendance.STATUS_PRESENT },
        "shiftName" to att.shiftName.trim().take(100),
        "checkInTime" to att.checkInTime?.trim()?.take(30),
        "checkOutTime" to att.checkOutTime?.trim()?.take(30),
        "overtimeHours" to att.overtimeHours.coerceIn(0.0, 24.0),
        "notes" to att.notes.take(1000),
        "updatedAt" to att.updatedAt.coerceAtLeast(0L)
    )

    internal fun attendanceFromDoc(doc: DocumentSnapshot): StaffAttendance? {
        val data = doc.data ?: return null
        val employeeId = (data["employeeId"] as? Number)?.toLong() ?: return null
        val date = (data["date"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val status = (data["status"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return StaffAttendance(
            id = (data["id"] as? Number)?.toLong() ?: 0L,
            employeeId = employeeId,
            date = date,
            status = status,
            shiftName = (data["shiftName"] as? String) ?: "General",
            checkInTime = data["checkInTime"] as? String,
            checkOutTime = data["checkOutTime"] as? String,
            overtimeHours = (data["overtimeHours"] as? Number)?.toDouble()?.coerceIn(0.0, 24.0) ?: 0.0,
            notes = (data["notes"] as? String) ?: "",
            updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    internal fun advanceToMap(adv: StaffAdvance): Map<String, Any?> = hashMapOf(
        "id" to adv.id.coerceAtLeast(0L),
        "employeeId" to adv.employeeId,
        "amount" to adv.amount.coerceAtLeast(0.0),
        "date" to adv.date.trim(),
        "reason" to adv.reason.trim().take(500),
        "isDeducted" to adv.isDeducted,
        "deductionMonthYear" to adv.deductionMonthYear?.trim()?.take(20),
        "createdAt" to adv.createdAt.coerceAtLeast(0L)
    )

    internal fun advanceFromDoc(doc: DocumentSnapshot): StaffAdvance? {
        val data = doc.data ?: return null
        val id = (data["id"] as? Number)?.toLong() ?: doc.id.toLongOrNull() ?: return null
        val employeeId = (data["employeeId"] as? Number)?.toLong() ?: return null
        val amount = (data["amount"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: return null
        val date = (data["date"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return StaffAdvance(
            id = id,
            employeeId = employeeId,
            amount = amount,
            date = date,
            reason = (data["reason"] as? String) ?: "Advance",
            isDeducted = (data["isDeducted"] as? Boolean) ?: false,
            deductionMonthYear = data["deductionMonthYear"] as? String,
            createdAt = (data["createdAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    internal fun payoutToMap(p: StaffSalaryPayout): Map<String, Any?> = hashMapOf(
        "id" to p.id.coerceAtLeast(0L),
        "employeeId" to p.employeeId,
        "monthYear" to p.monthYear.trim().take(20),
        "totalPresentDays" to p.totalPresentDays.coerceAtLeast(0.0),
        "totalHalfDays" to p.totalHalfDays.coerceAtLeast(0.0),
        "totalAbsentDays" to p.totalAbsentDays.coerceAtLeast(0.0),
        "totalPaidLeaveDays" to p.totalPaidLeaveDays.coerceAtLeast(0.0),
        "totalWeeklyOffDays" to p.totalWeeklyOffDays.coerceAtLeast(0.0),
        "totalOvertimeHours" to p.totalOvertimeHours.coerceAtLeast(0.0),
        "totalOvertimePay" to p.totalOvertimePay.coerceAtLeast(0.0),
        "allowance" to p.allowance.coerceAtLeast(0.0),
        "grossSalary" to p.grossSalary.coerceAtLeast(0.0),
        "totalAdvancesDeducted" to p.totalAdvancesDeducted.coerceAtLeast(0.0),
        "bonus" to p.bonus.coerceAtLeast(0.0),
        "otherDeductions" to p.otherDeductions.coerceAtLeast(0.0),
        "netPayable" to p.netPayable.coerceAtLeast(0.0),
        "paidAmount" to p.paidAmount.coerceAtLeast(0.0),
        "paymentStatus" to p.paymentStatus.trim().take(30).ifBlank { StaffSalaryPayout.STATUS_PENDING },
        "paymentDate" to p.paymentDate?.trim()?.take(30),
        "paymentMode" to p.paymentMode.trim().take(40).ifBlank { "CASH" },
        "notes" to p.notes.take(1000),
        "isAllowanceOverridden" to p.isAllowanceOverridden,
        "isBonusOverridden" to p.isBonusOverridden,
        "isOtherDeductionsOverridden" to p.isOtherDeductionsOverridden,
        "updatedAt" to p.updatedAt.coerceAtLeast(0L)
    )

    internal fun payoutFromDoc(doc: DocumentSnapshot): StaffSalaryPayout? {
        val data = doc.data ?: return null
        val employeeId = (data["employeeId"] as? Number)?.toLong() ?: return null
        val monthYear = (data["monthYear"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        return StaffSalaryPayout(
            id = (data["id"] as? Number)?.toLong() ?: 0L,
            employeeId = employeeId,
            monthYear = monthYear,
            totalPresentDays = (data["totalPresentDays"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            totalHalfDays = (data["totalHalfDays"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            totalAbsentDays = (data["totalAbsentDays"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            totalPaidLeaveDays = (data["totalPaidLeaveDays"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            totalWeeklyOffDays = (data["totalWeeklyOffDays"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            totalOvertimeHours = (data["totalOvertimeHours"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            totalOvertimePay = (data["totalOvertimePay"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            allowance = (data["allowance"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            grossSalary = (data["grossSalary"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            totalAdvancesDeducted = (data["totalAdvancesDeducted"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            bonus = (data["bonus"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            otherDeductions = (data["otherDeductions"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            netPayable = (data["netPayable"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            paidAmount = (data["paidAmount"] as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0,
            paymentStatus = (data["paymentStatus"] as? String) ?: StaffSalaryPayout.STATUS_PENDING,
            paymentDate = data["paymentDate"] as? String,
            paymentMode = (data["paymentMode"] as? String) ?: "CASH",
            notes = (data["notes"] as? String) ?: "",
            isAllowanceOverridden = (data["isAllowanceOverridden"] as? Boolean) ?: false,
            isBonusOverridden = (data["isBonusOverridden"] as? Boolean) ?: false,
            isOtherDeductionsOverridden = (data["isOtherDeductionsOverridden"] as? Boolean) ?: false,
            updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()
        )
    }

    internal fun businessProfileToMap(prefs: PreferencesManager): Map<String, Any> = hashMapOf(
        "name" to prefs.businessName.trim().take(150),
        "owner" to prefs.businessOwnerName.trim().take(150),
        "phone" to prefs.businessPhone.trim().take(40),
        "email" to prefs.businessEmail.trim().take(200),
        "address" to prefs.businessAddress.trim().take(400),
        "gstin" to prefs.businessGstin.trim().take(50),
        "currency" to prefs.businessCurrency.trim().take(10).ifBlank { "₹" }
    )

    // ───────────────── Fire-and-forget Real-time Writes ─────────────────

    fun syncEmployee(employee: Employee) {
        val uid = currentUid() ?: return
        if (employee.id <= 0L) return
        try {
            rootDoc(db, uid)
                .collection(SUB_EMPLOYEES)
                .document(employee.id.toString())
                .set(employeeToMap(employee))
                .addOnFailureListener { e ->
                    Log.e(TAG, "syncEmployee(${employee.id}) failed: ${e.message}", e)
                }
        } catch (e: Exception) {
            Log.e(TAG, "syncEmployee(${employee.id}) exception: ${e.message}", e)
        }
    }

    fun deleteEmployeeWithChildren(
        employeeId: Long,
        attendanceDates: List<String>,
        advanceIds: List<Long>,
        payoutMonths: List<String>
    ) {
        val uid = currentUid() ?: return
        if (employeeId <= 0L) return
        try {
            val root = rootDoc(db, uid)
            val refsToDelete = mutableListOf<DocumentReference>()
            refsToDelete += root.collection(SUB_EMPLOYEES).document(employeeId.toString())
            attendanceDates.forEach { date ->
                refsToDelete += root.collection(SUB_ATTENDANCE).document(attendanceDocId(employeeId, date))
            }
            advanceIds.forEach { advId ->
                refsToDelete += root.collection(SUB_ADVANCES).document(advId.toString())
            }
            payoutMonths.forEach { ym ->
                refsToDelete += root.collection(SUB_PAYOUTS).document(payoutDocId(employeeId, ym))
            }

            refsToDelete.chunked(BATCH_LIMIT).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { ref -> batch.delete(ref) }
                batch.commit().addOnFailureListener { e ->
                    Log.e(TAG, "deleteEmployeeWithChildren($employeeId) batch failed: ${e.message}", e)
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "deleteEmployeeWithChildren($employeeId) exception: ${e.message}", e)
        }
    }

    fun syncAttendance(attendance: StaffAttendance) {
        val uid = currentUid() ?: return
        if (attendance.employeeId <= 0L || attendance.date.isBlank()) return
        try {
            val docId = attendanceDocId(attendance.employeeId, attendance.date)
            rootDoc(db, uid)
                .collection(SUB_ATTENDANCE)
                .document(docId)
                .set(attendanceToMap(attendance))
                .addOnFailureListener { e ->
                    Log.e(TAG, "syncAttendance($docId) failed: ${e.message}", e)
                }
        } catch (e: Exception) {
            Log.e(TAG, "syncAttendance exception: ${e.message}", e)
        }
    }

    fun syncAttendanceBatch(records: List<StaffAttendance>) {
        val uid = currentUid() ?: return
        if (records.isEmpty()) return
        try {
            val attCol = rootDoc(db, uid).collection(SUB_ATTENDANCE)
            records.filter { it.employeeId > 0L && it.date.isNotBlank() }
                .chunked(BATCH_LIMIT)
                .forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { att ->
                        val ref = attCol.document(attendanceDocId(att.employeeId, att.date))
                        batch.set(ref, attendanceToMap(att))
                    }
                    batch.commit().addOnFailureListener { e ->
                        Log.e(TAG, "syncAttendanceBatch failed: ${e.message}", e)
                    }
                }
        } catch (e: Exception) {
            Log.e(TAG, "syncAttendanceBatch exception: ${e.message}", e)
        }
    }

    fun deleteAttendance(employeeId: Long, date: String) {
        val uid = currentUid() ?: return
        if (employeeId <= 0L || date.isBlank()) return
        try {
            val docId = attendanceDocId(employeeId, date)
            rootDoc(db, uid)
                .collection(SUB_ATTENDANCE)
                .document(docId)
                .delete()
                .addOnFailureListener { e ->
                    Log.e(TAG, "deleteAttendance($docId) failed: ${e.message}", e)
                }
        } catch (e: Exception) {
            Log.e(TAG, "deleteAttendance exception: ${e.message}", e)
        }
    }

    fun syncAdvance(advance: StaffAdvance) {
        val uid = currentUid() ?: return
        if (advance.id <= 0L || advance.employeeId <= 0L) return
        try {
            rootDoc(db, uid)
                .collection(SUB_ADVANCES)
                .document(advance.id.toString())
                .set(advanceToMap(advance))
                .addOnFailureListener { e ->
                    Log.e(TAG, "syncAdvance(${advance.id}) failed: ${e.message}", e)
                }
        } catch (e: Exception) {
            Log.e(TAG, "syncAdvance(${advance.id}) exception: ${e.message}", e)
        }
    }

    fun syncAdvancesBatch(advances: List<StaffAdvance>) {
        val uid = currentUid() ?: return
        if (advances.isEmpty()) return
        try {
            val advCol = rootDoc(db, uid).collection(SUB_ADVANCES)
            advances.filter { it.id > 0L && it.employeeId > 0L }
                .chunked(BATCH_LIMIT)
                .forEach { chunk ->
                    val batch = db.batch()
                    chunk.forEach { adv ->
                        val ref = advCol.document(adv.id.toString())
                        batch.set(ref, advanceToMap(adv))
                    }
                    batch.commit().addOnFailureListener { e ->
                        Log.e(TAG, "syncAdvancesBatch failed: ${e.message}", e)
                    }
                }
        } catch (e: Exception) {
            Log.e(TAG, "syncAdvancesBatch exception: ${e.message}", e)
        }
    }

    fun deleteAdvance(advanceId: Long) {
        val uid = currentUid() ?: return
        if (advanceId <= 0L) return
        try {
            rootDoc(db, uid)
                .collection(SUB_ADVANCES)
                .document(advanceId.toString())
                .delete()
                .addOnFailureListener { e ->
                    Log.e(TAG, "deleteAdvance($advanceId) failed: ${e.message}", e)
                }
        } catch (e: Exception) {
            Log.e(TAG, "deleteAdvance($advanceId) exception: ${e.message}", e)
        }
    }

    fun syncPayout(payout: StaffSalaryPayout) {
        val uid = currentUid() ?: return
        if (payout.employeeId <= 0L || payout.monthYear.isBlank()) return
        try {
            val docId = payoutDocId(payout.employeeId, payout.monthYear)
            rootDoc(db, uid)
                .collection(SUB_PAYOUTS)
                .document(docId)
                .set(payoutToMap(payout))
                .addOnFailureListener { e ->
                    Log.e(TAG, "syncPayout($docId) failed: ${e.message}", e)
                }
        } catch (e: Exception) {
            Log.e(TAG, "syncPayout exception: ${e.message}", e)
        }
    }

    fun syncBusinessProfile(prefs: PreferencesManager) {
        val uid = currentUid() ?: return
        try {
            val metaUpdate = hashMapOf<String, Any>(
                "uid" to uid,
                "lastBackupAtMs" to (prefs.lastStaffBackupTime.takeIf { it > 0L } ?: System.currentTimeMillis()),
                "business" to businessProfileToMap(prefs)
            )
            rootDoc(db, uid)
                .set(metaUpdate, SetOptions.merge())
                .addOnFailureListener { e ->
                    Log.e(TAG, "syncBusinessProfile failed: ${e.message}", e)
                }
        } catch (e: Exception) {
            Log.e(TAG, "syncBusinessProfile exception: ${e.message}", e)
        }
    }
}

/**
 * Full Cloud Backup & Restore Repository for Business (Employer) Mode.
 * Handles uploading all Room staff tables + Business profile to Firestore
 * and atomically restoring them from Firestore Server into Room.
 */
class StaffBackupRepository(context: Context) {

    private val appContext = context.applicationContext
    private val db = FirebaseFirestore.getInstance()
    private val room = AttendanceDatabase.getDatabase(appContext)
    private val staffDao = room.staffDao()
    private val prefs = PreferencesManager(appContext)

    companion object {
        private const val TAG = "StaffBackupRepository"
        private const val BATCH_LIMIT = StaffCloudSync.BATCH_LIMIT
    }

    private sealed class BatchOp {
        data class Set(val ref: DocumentReference, val data: Map<String, Any?>) : BatchOp()
        data class Delete(val ref: DocumentReference) : BatchOp()
    }

    /**
     * Uploads all local Room staff data (employees, attendance, advances, payouts)
     * and Business profile to Firestore, and cleans up stale cloud documents.
     *
     * Safety guard: Agar local me koi employee nahi hai to 0 return karta hai
     * aur cloud backup ko touch nahi karta (fresh install safe).
     *
     * @return Total number of records backed up (0 if no local employees exist).
     */
    suspend fun backupAll(uid: String): Int = withContext(Dispatchers.IO) {
        if (uid.isBlank()) throw IllegalArgumentException("User not logged in")

        val employees = staffDao.getAllEmployeesOnce()
        if (employees.isEmpty()) {
            Log.d(TAG, "No local employees found — skipping cloud backup to protect existing cloud data")
            return@withContext 0
        }

        val attendance = staffDao.getAllAttendanceOnce()
        val advances = staffDao.getAllAdvancesOnce()
        val payouts = staffDao.getAllPayoutsOnce()

        val root = StaffCloudSync.rootDoc(db, uid)
        val empCol = root.collection(StaffCloudSync.SUB_EMPLOYEES)
        val attCol = root.collection(StaffCloudSync.SUB_ATTENDANCE)
        val advCol = root.collection(StaffCloudSync.SUB_ADVANCES)
        val payCol = root.collection(StaffCloudSync.SUB_PAYOUTS)

        val ops = mutableListOf<BatchOp>()

        // 1. Prepare local upsert operations & track active doc IDs
        val localEmpIds = HashSet<String>(employees.size)
        employees.forEach { emp ->
            val docId = emp.id.toString()
            localEmpIds += docId
            ops += BatchOp.Set(empCol.document(docId), StaffCloudSync.employeeToMap(emp))
        }

        val localAttIds = HashSet<String>(attendance.size)
        attendance.forEach { att ->
            val docId = StaffCloudSync.attendanceDocId(att.employeeId, att.date)
            localAttIds += docId
            ops += BatchOp.Set(attCol.document(docId), StaffCloudSync.attendanceToMap(att))
        }

        val localAdvIds = HashSet<String>(advances.size)
        advances.forEach { adv ->
            val docId = adv.id.toString()
            localAdvIds += docId
            ops += BatchOp.Set(advCol.document(docId), StaffCloudSync.advanceToMap(adv))
        }

        val localPayIds = HashSet<String>(payouts.size)
        payouts.forEach { pay ->
            val docId = StaffCloudSync.payoutDocId(pay.employeeId, pay.monthYear)
            localPayIds += docId
            ops += BatchOp.Set(payCol.document(docId), StaffCloudSync.payoutToMap(pay))
        }

        // 2. Detect and queue deletes for stale cloud docs no longer present locally
        try {
            val remoteEmpSnap = empCol.get(Source.SERVER).await()
            remoteEmpSnap.documents.forEach { doc ->
                if (doc.id !in localEmpIds) ops += BatchOp.Delete(doc.reference)
            }
            val remoteAttSnap = attCol.get(Source.SERVER).await()
            remoteAttSnap.documents.forEach { doc ->
                if (doc.id !in localAttIds) ops += BatchOp.Delete(doc.reference)
            }
            val remoteAdvSnap = advCol.get(Source.SERVER).await()
            remoteAdvSnap.documents.forEach { doc ->
                if (doc.id !in localAdvIds) ops += BatchOp.Delete(doc.reference)
            }
            val remotePaySnap = payCol.get(Source.SERVER).await()
            remotePaySnap.documents.forEach { doc ->
                if (doc.id !in localPayIds) ops += BatchOp.Delete(doc.reference)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // If server read for stale cleanup fails, throw so caller knows backup didn't fully sync
            Log.e(TAG, "Failed fetching existing cloud docs for cleanup: ${e.message}", e)
            throw e
        }

        // 3. Queue root meta doc last so lastBackupAtMs is committed after all records
        val nowMs = System.currentTimeMillis()
        val metaData = hashMapOf<String, Any>(
            "uid" to uid,
            "lastBackupAtMs" to nowMs,
            "employeeCount" to employees.size,
            "attendanceCount" to attendance.size,
            "advanceCount" to advances.size,
            "payoutCount" to payouts.size,
            "business" to StaffCloudSync.businessProfileToMap(prefs)
        )
        ops += BatchOp.Set(root, metaData)

        // 4. Commit in 400-operation chunks (Firestore limit is 500)
        ops.chunked(BATCH_LIMIT).forEach { chunk ->
            val batch = db.batch()
            chunk.forEach { op ->
                when (op) {
                    is BatchOp.Set -> batch.set(op.ref, op.data)
                    is BatchOp.Delete -> batch.delete(op.ref)
                }
            }
            batch.commit().await()
        }

        prefs.lastStaffBackupTime = nowMs

        val totalCount = employees.size + attendance.size + advances.size + payouts.size
        Log.d(
            TAG,
            "Staff backup complete: ${employees.size} staff, ${attendance.size} attendance, " +
                "${advances.size} advances, ${payouts.size} payouts"
        )
        totalCount
    }

    /**
     * Restores all Business Mode staff data and business profile from Firestore SERVER
     * into Room inside a single atomic transaction.
     *
     * Safety guard: Agar cloud me koi staff backup nahi hai to 0 return karta hai
     * aur local Room database ko bilkul touch nahi karta.
     *
     * @return Total number of records restored (0 if no cloud backup exists).
     */
    suspend fun restoreAll(uid: String): Int = withContext(Dispatchers.IO) {
        if (uid.isBlank()) throw IllegalArgumentException("User not logged in")

        val root = StaffCloudSync.rootDoc(db, uid)

        // Fetch directly from SERVER to guarantee fresh cloud truth after reinstall
        val empSnap = root.collection(StaffCloudSync.SUB_EMPLOYEES).get(Source.SERVER).await()
        val employees = empSnap.documents.mapNotNull { doc ->
            runCatching { StaffCloudSync.employeeFromDoc(doc) }
                .onFailure { Log.e(TAG, "Failed parsing employee ${doc.id}", it) }
                .getOrNull()
        }

        if (employees.isEmpty()) {
            Log.d(TAG, "No staff backup found in cloud for uid=$uid — keeping local data untouched")
            return@withContext 0
        }

        val metaSnap = runCatching { root.get(Source.SERVER).await() }.getOrNull()
        val attSnap = root.collection(StaffCloudSync.SUB_ATTENDANCE).get(Source.SERVER).await()
        val advSnap = root.collection(StaffCloudSync.SUB_ADVANCES).get(Source.SERVER).await()
        val paySnap = root.collection(StaffCloudSync.SUB_PAYOUTS).get(Source.SERVER).await()

        val validEmployeeIds = employees.map { it.id }.toHashSet()

        // Orphan records filter karo taaki Room ForeignKey constraints kabhi fail na hon
        val validAttendance = attSnap.documents.mapNotNull { doc ->
            runCatching { StaffCloudSync.attendanceFromDoc(doc) }
                .onFailure { Log.e(TAG, "Failed parsing attendance ${doc.id}", it) }
                .getOrNull()
        }.filter { it.employeeId in validEmployeeIds }

        val validAdvances = advSnap.documents.mapNotNull { doc ->
            runCatching { StaffCloudSync.advanceFromDoc(doc) }
                .onFailure { Log.e(TAG, "Failed parsing advance ${doc.id}", it) }
                .getOrNull()
        }.filter { it.employeeId in validEmployeeIds }

        val validPayouts = paySnap.documents.mapNotNull { doc ->
            runCatching { StaffCloudSync.payoutFromDoc(doc) }
                .onFailure { Log.e(TAG, "Failed parsing payout ${doc.id}", it) }
                .getOrNull()
        }.filter { it.employeeId in validEmployeeIds }

        // Atomic Room transaction: deleteAllEmployees (FK cascade) -> insert in strict FK order
        room.withTransaction {
            staffDao.deleteAllEmployees()
            staffDao.insertEmployees(employees)
            if (validAttendance.isNotEmpty()) {
                staffDao.insertOrUpdateAttendanceList(validAttendance)
            }
            if (validAdvances.isNotEmpty()) {
                staffDao.insertAdvances(validAdvances)
            }
            if (validPayouts.isNotEmpty()) {
                staffDao.insertPayouts(validPayouts)
            }
        }

        // Restore business profile & last backup timestamp from meta doc if available
        if (metaSnap != null && metaSnap.exists()) {
            @Suppress("UNCHECKED_CAST")
            val bizMap = metaSnap.get("business") as? Map<String, Any?>
            if (bizMap != null) {
                (bizMap["name"] as? String)?.takeIf { it.isNotBlank() }?.let { prefs.businessName = it }
                (bizMap["owner"] as? String)?.let { prefs.businessOwnerName = it }
                (bizMap["phone"] as? String)?.let { prefs.businessPhone = it }
                (bizMap["email"] as? String)?.let { prefs.businessEmail = it }
                (bizMap["address"] as? String)?.let { prefs.businessAddress = it }
                (bizMap["gstin"] as? String)?.let { prefs.businessGstin = it }
                (bizMap["currency"] as? String)?.takeIf { it.isNotBlank() }?.let { prefs.businessCurrency = it }
            }
            val cloudLastBackup = (metaSnap.get("lastBackupAtMs") as? Number)?.toLong() ?: 0L
            if (cloudLastBackup > 0L) {
                prefs.lastStaffBackupTime = cloudLastBackup
            }
        }

        val totalRestored = employees.size + validAttendance.size + validAdvances.size + validPayouts.size
        Log.d(
            TAG,
            "Staff restore complete: ${employees.size} staff, ${validAttendance.size} attendance, " +
                "${validAdvances.size} advances, ${validPayouts.size} payouts"
        )
        totalRestored
    }

    /**
     * Checks Firestore SERVER whether a staff backup exists for [uid].
     * Checks both the meta doc and the employees subcollection (so real-time synced
     * staff records are also detected even if a manual full backup was never triggered).
     */
    suspend fun hasBackup(uid: String): Boolean = withContext(Dispatchers.IO) {
        if (uid.isBlank()) return@withContext false
        val root = StaffCloudSync.rootDoc(db, uid)

        val metaSnap = runCatching { root.get(Source.SERVER).await() }.getOrNull()
        val metaCount = (metaSnap?.get("employeeCount") as? Number)?.toInt() ?: 0
        if (metaCount > 0) return@withContext true

        val empProbe = root.collection(StaffCloudSync.SUB_EMPLOYEES)
            .limit(1)
            .get(Source.SERVER)
            .await()
        !empProbe.isEmpty
    }
}
