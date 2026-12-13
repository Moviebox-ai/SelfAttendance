package com.aaryo.selfattendance.billing

import android.content.Context

/**
 * Single source of truth for Business (Employer) Mode write access.
 *
 * Allows write operations only when:
 *  - User has an active Business Pro subscription (`BillingManager.isBusinessPro`), OR
 *  - User's 7-day Business Trial is still active (`BusinessTrialManager.isTrialActive()`),
 *    which respects monotonic clock anti-tampering (`getEffectiveCurrentTime()`) and
 *    permanent expiry (`KEY_FORCE_EXPIRED`).
 *
 * Read operations and Cloud Backup / Restore are intentionally NOT gated so users
 * always retain read-only access to their existing records and can export/back up data.
 */
object BusinessAccess {

    fun isAllowed(
        trialManager: BusinessTrialManager,
        billingManager: BillingManager
    ): Boolean {
        return billingManager.isBusinessPro.value || trialManager.isTrialActive()
    }

    fun isAllowed(context: Context): Boolean {
        val appContext = context.applicationContext
        val trialManager = BusinessTrialManager(appContext)
        val billingManager = BillingManager.getInstance(appContext)
        return isAllowed(trialManager, billingManager)
    }
}

class BusinessAccessExpiredException(
    message: String = "Business trial expire ho chuka hai. Continue karne ke liye Business Pro plan activate karein."
) : IllegalStateException(message)
