package com.aaryo.selfattendance.update

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import com.aaryo.selfattendance.BuildConfig
import com.aaryo.selfattendance.data.remote.RemoteConfigManager
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.ktx.isFlexibleUpdateAllowed
import com.google.android.play.core.ktx.isImmediateUpdateAllowed
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * InAppUpdateManager — Automated & Enforced Play Store App Update System.
 *
 * Ensures users are instantly prompted or transitioned to the latest app version
 * as soon as an internet connection or update notification is available.
 */
class InAppUpdateManager(private val activity: Activity) {

    private val appUpdateManager: AppUpdateManager by lazy {
        AppUpdateManagerFactory.create(activity)
    }

    private val _isForceUpdateBlocked = MutableStateFlow(false)
    val isForceUpdateBlocked: StateFlow<Boolean> = _isForceUpdateBlocked.asStateFlow()

    private val _isDownloading = MutableStateFlow(false)
    val isDownloading: StateFlow<Boolean> = _isDownloading.asStateFlow()

    private var onUpdateDownloaded: (() -> Unit)? = null

    @Volatile
    private var isCheckInFlight = false

    @Volatile
    private var isUpdateFlowActive = false

    @Volatile
    private var lastLaunchAttemptMs = 0L

    private val installStateListener = InstallStateUpdatedListener { state ->
        when (state.installStatus()) {
            InstallStatus.DOWNLOADING -> {
                _isDownloading.value = true
                Log.d(TAG, "Update downloading in background: ${state.bytesDownloaded()}/${state.totalBytesToDownload()}")
            }
            InstallStatus.DOWNLOADED -> {
                _isDownloading.value = false
                isUpdateFlowActive = false
                Log.d(TAG, "Update downloaded — ready to install")
                onUpdateDownloaded?.invoke() ?: completeUpdate()
            }
            InstallStatus.FAILED, InstallStatus.CANCELED -> {
                _isDownloading.value = false
                isUpdateFlowActive = false
            }
            else -> {}
        }
    }

    /**
     * Checks for available updates and starts immediate or flexible update flows.
     * Always fetches a fresh AppUpdateInfo instance and prevents concurrent duplicate launches.
     */
    fun checkForUpdate(
        forceUpdate: Boolean = false,
        autoInstallOnDownload: Boolean = true,
        onDownloaded: (() -> Unit)? = null
    ) {
        if (BuildConfig.IS_AMAZON) {
            Log.d(TAG, "Amazon build — skipping Play in-app update check")
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return

        // 1. Check if Firebase Remote Config mandates a force update
        val remoteConfig = RemoteConfigManager.getInstance()
        val minVersion = remoteConfig.getMinRequiredVersion()
        val currentVersion = BuildConfig.VERSION_CODE.toLong()
        val isForcedByConfig = remoteConfig.isForceUpdateRequired() || (minVersion > 0 && currentVersion < minVersion)

        val mustForce = forceUpdate || isForcedByConfig
        _isForceUpdateBlocked.value = mustForce

        onUpdateDownloaded = onDownloaded

        if (isCheckInFlight || isUpdateFlowActive) {
            Log.d(TAG, "Update check/flow already active — skipping duplicate call")
            return
        }

        isCheckInFlight = true
        try {
            appUpdateManager.unregisterListener(installStateListener)
            appUpdateManager.registerListener(installStateListener)
        } catch (e: Exception) {
            Log.w(TAG, "Failed to register install state listener: ${e.message}")
        }

        appUpdateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                isCheckInFlight = false
                handleUpdateInfo(info, mustForce)
            }
            .addOnFailureListener { e ->
                isCheckInFlight = false
                Log.w(TAG, "Play Store Update check failed: ${e.message}")
                if (mustForce) {
                    _isForceUpdateBlocked.value = true
                }
            }
    }

    private fun handleUpdateInfo(info: AppUpdateInfo, forceUpdate: Boolean) {
        if (activity.isFinishing || activity.isDestroyed) return

        val isAvailable = info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
        val isDeveloperTriggered = info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS

        if (!isAvailable && !isDeveloperTriggered) {
            Log.d(TAG, "No Google Play update available at this time")
            // If remote config still mandates force update, keep blocking
            val remoteConfig = RemoteConfigManager.getInstance()
            val minVersion = remoteConfig.getMinRequiredVersion()
            if (minVersion > 0 && BuildConfig.VERSION_CODE < minVersion) {
                _isForceUpdateBlocked.value = true
            } else if (!remoteConfig.isForceUpdateRequired()) {
                _isForceUpdateBlocked.value = false
            }
            return
        }

        when {
            forceUpdate && info.isImmediateUpdateAllowed -> {
                Log.d(TAG, "Starting IMMEDIATE Play Store update")
                _isForceUpdateBlocked.value = true
                launchUpdateFlow(info, AppUpdateType.IMMEDIATE, isForced = true)
            }
            forceUpdate -> {
                // Immediate in-app update not allowed directly by Play Core, but update is mandated:
                // Keep blocking UI so user is forced to tap "Update Now" and go to Play Store
                Log.d(TAG, "Force update mandated: keeping UI blocked for Play Store update")
                _isForceUpdateBlocked.value = true
            }
            isDeveloperTriggered && info.isImmediateUpdateAllowed -> {
                Log.d(TAG, "Resuming DEVELOPER_TRIGGERED immediate update")
                _isForceUpdateBlocked.value = true
                launchUpdateFlow(info, AppUpdateType.IMMEDIATE, isForced = true)
            }
            info.isImmediateUpdateAllowed && !BuildConfig.DEBUG -> {
                // Prioritize immediate update so user's app updates without delay
                Log.d(TAG, "Starting IMMEDIATE update flow for fast synchronization")
                launchUpdateFlow(info, AppUpdateType.IMMEDIATE, isForced = false)
            }
            info.isFlexibleUpdateAllowed -> {
                Log.d(TAG, "Starting FLEXIBLE background update download")
                launchUpdateFlow(info, AppUpdateType.FLEXIBLE, isForced = false)
            }
        }
    }

    /**
     * Safely launches the Play Core update flow with lifecycle checks, single-flight
     * protection, cooldown, and SendIntentException handling (Play Core's underlying
     * PendingIntent uses FLAG_ONE_SHOT and throws SendIntentException if reused or
     * consumed across rapid callbacks/configuration changes).
     */
    private fun launchUpdateFlow(
        info: AppUpdateInfo,
        @AppUpdateType updateType: Int,
        isForced: Boolean
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val now = System.currentTimeMillis()
        if (isUpdateFlowActive || (now - lastLaunchAttemptMs) < LAUNCH_COOLDOWN_MS) {
            Log.d(TAG, "Skipping duplicate startUpdateFlowForResult attempt")
            return
        }

        val options = AppUpdateOptions.newBuilder(updateType).build()
        isUpdateFlowActive = true
        lastLaunchAttemptMs = now

        try {
            val started = appUpdateManager.startUpdateFlowForResult(
                info,
                activity,
                options,
                UPDATE_REQUEST_CODE
            )
            if (!started) {
                isUpdateFlowActive = false
                Log.w(TAG, "startUpdateFlowForResult returned false (type=$updateType)")
                if (isForced) {
                    _isForceUpdateBlocked.value = true
                }
            }
        } catch (e: android.content.IntentSender.SendIntentException) {
            // PendingIntent was already consumed (FLAG_ONE_SHOT) or canceled by the OS
            isUpdateFlowActive = false
            Log.w(TAG, "SendIntentException starting update flow (type=$updateType): ${e.message}")
            runCatching {
                com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().recordException(e)
            }
            if (isForced) {
                _isForceUpdateBlocked.value = true
            }
        } catch (e: IllegalStateException) {
            isUpdateFlowActive = false
            Log.w(TAG, "IllegalStateException starting update flow: ${e.message}")
            if (isForced) {
                _isForceUpdateBlocked.value = true
            }
        } catch (e: Exception) {
            isUpdateFlowActive = false
            Log.e(TAG, "Unexpected error starting update flow", e)
            runCatching {
                com.google.firebase.crashlytics.FirebaseCrashlytics.getInstance().recordException(e)
            }
            if (isForced) {
                _isForceUpdateBlocked.value = true
            }
        }
    }

    /**
     * Must be forwarded from Activity.onActivityResult when requestCode == UPDATE_REQUEST_CODE
     * so subsequent update prompts can fetch a fresh AppUpdateInfo cleanly.
     */
    fun onUpdateResult(resultCode: Int) {
        isUpdateFlowActive = false
        if (resultCode == Activity.RESULT_CANCELED) {
            Log.d(TAG, "User canceled in-app update dialog")
        } else if (resultCode == Activity.RESULT_OK) {
            Log.d(TAG, "In-app update flow accepted")
        } else {
            Log.w(TAG, "In-app update flow failed with resultCode=$resultCode")
        }
    }

    fun completeUpdate() {
        if (BuildConfig.IS_AMAZON) return
        try {
            appUpdateManager.completeUpdate()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to complete update", e)
        }
    }

    fun resumeImmediateUpdateIfNeeded() {
        if (BuildConfig.IS_AMAZON) return
        if (activity.isFinishing || activity.isDestroyed) return
        if (isCheckInFlight || isUpdateFlowActive) return

        isCheckInFlight = true
        appUpdateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                isCheckInFlight = false
                if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                    Log.d(TAG, "Resuming interrupted immediate update")
                    _isForceUpdateBlocked.value = true
                    launchUpdateFlow(info, AppUpdateType.IMMEDIATE, isForced = true)
                } else if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    Log.d(TAG, "Update already downloaded — completing installation now")
                    completeUpdate()
                }
            }
            .addOnFailureListener { e ->
                isCheckInFlight = false
                Log.w(TAG, "Failed to resume immediate update check: ${e.message}")
            }
    }

    fun unregister() {
        if (BuildConfig.IS_AMAZON) return
        isCheckInFlight = false
        isUpdateFlowActive = false
        try {
            appUpdateManager.unregisterListener(installStateListener)
        } catch (_: Exception) {}
    }

    companion object {
        private const val TAG = "InAppUpdateManager"
        private const val LAUNCH_COOLDOWN_MS = 3_000L
        const val UPDATE_REQUEST_CODE = 500

        /**
         * Opens Google Play Store directly to this app's page.
         */
        fun openPlayStore(context: Context) {
            val packageName = context.packageName
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                }
                context.startActivity(intent)
            } catch (e: ActivityNotFoundException) {
                val webIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("https://play.google.com/store/apps/details?id=$packageName")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(webIntent)
            }
        }
    }
}
