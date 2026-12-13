package com.aaryo.selfattendance.ui.calendar

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aaryo.selfattendance.data.model.SalaryReceiptEntity
import com.aaryo.selfattendance.data.repository.SalaryReceiptRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.YearMonth

data class SalaryReceiptUiState(
    val selectedMonth: YearMonth = YearMonth.now(),
    val receipt: SalaryReceiptEntity? = null,
    val isSaving: Boolean = false,
    val message: String? = null,
    val error: String? = null
) {
    val isReceived: Boolean
        get() = receipt?.isReceived == true
}

@OptIn(ExperimentalCoroutinesApi::class)
class SalaryReceiptViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = SalaryReceiptRepository(application)

    private val _selectedMonth = MutableStateFlow(YearMonth.now())
    private val _isSaving = MutableStateFlow(false)
    private val _message = MutableStateFlow<String?>(null)
    private val _error = MutableStateFlow<String?>(null)

    private fun resolveUserId(): String =
        FirebaseAuth.getInstance().currentUser?.uid
            ?.takeIf { it.isNotBlank() }
            ?: "local_user"

    private val currentReceiptFlow = _selectedMonth.flatMapLatest { ym ->
        repository.observeReceipt(
            userId = resolveUserId(),
            month = ym.monthValue,
            year = ym.year
        )
    }

    val uiState: StateFlow<SalaryReceiptUiState> = combine(
        _selectedMonth,
        currentReceiptFlow,
        _isSaving,
        _message,
        _error
    ) { month, receipt, isSaving, message, error ->
        SalaryReceiptUiState(
            selectedMonth = month,
            receipt = receipt,
            isSaving = isSaving,
            message = message,
            error = error
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = SalaryReceiptUiState()
    )

    init {
        syncFromCloudIfSignedIn()
    }

    fun setMonth(month: YearMonth) {
        if (_selectedMonth.value != month) {
            _selectedMonth.value = month
        }
    }

    fun syncFromCloudIfSignedIn() {
        val uid = resolveUserId()
        if (uid == "local_user") return
        viewModelScope.launch {
            repository.syncWithCloud(uid)
        }
    }

    fun confirmSalaryReceived(
        month: Int,
        year: Int,
        expectedSalary: Double,
        receivedAmount: Double,
        receivedDate: String,
        onConfirmed: () -> Unit = {}
    ) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            _error.value = null
            val result = repository.confirmOrUpdateReceipt(
                userId = resolveUserId(),
                month = month,
                year = year,
                expectedSalary = expectedSalary,
                receivedAmount = receivedAmount,
                receivedDate = receivedDate
            )
            _isSaving.value = false
            result.fold(
                onSuccess = {
                    _message.value = "Salary receipt confirmed"
                    onConfirmed()
                },
                onFailure = { e ->
                    _error.value = e.message ?: "Could not save salary receipt"
                }
            )
        }
    }

    fun removeSalaryReceipt(
        month: Int,
        year: Int,
        onRemoved: () -> Unit = {}
    ) {
        if (_isSaving.value) return
        viewModelScope.launch {
            _isSaving.value = true
            _error.value = null
            val result = repository.removeReceipt(
                userId = resolveUserId(),
                month = month,
                year = year
            )
            _isSaving.value = false
            result.fold(
                onSuccess = {
                    _message.value = "Salary receipt removed"
                    onRemoved()
                },
                onFailure = { e ->
                    _error.value = e.message ?: "Could not remove salary receipt"
                }
            )
        }
    }

    fun clearMessage() {
        _message.value = null
    }

    fun clearError() {
        _error.value = null
    }
}
