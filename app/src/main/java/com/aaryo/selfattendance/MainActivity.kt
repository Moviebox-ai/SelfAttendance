package com.aaryo.selfattendance

  import android.content.Context
  import android.Manifest
  import android.app.AlertDialog
  import android.content.Intent
  import android.content.pm.PackageManager
  import android.content.res.Configuration
  import android.os.Build
  import android.os.Bundle
  import android.view.WindowManager
  import androidx.activity.SystemBarStyle
  import androidx.activity.compose.setContent
  import androidx.activity.enableEdgeToEdge
  import androidx.activity.result.contract.ActivityResultContracts
  import androidx.compose.foundation.layout.Box
  import androidx.compose.foundation.layout.fillMaxSize
  import androidx.compose.foundation.layout.navigationBarsPadding
  import androidx.compose.material3.SnackbarHost
  import androidx.compose.material3.SnackbarHostState
  import androidx.compose.material3.SnackbarResult
  import androidx.compose.runtime.*
  import androidx.compose.ui.Alignment
  import androidx.compose.ui.Modifier
  import androidx.core.content.ContextCompat
  import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
  import androidx.fragment.app.FragmentActivity
  import androidx.lifecycle.compose.collectAsStateWithLifecycle
  import androidx.lifecycle.lifecycleScope
  import kotlinx.coroutines.flow.MutableStateFlow
  import com.aaryo.selfattendance.ads.AdsController
  import com.aaryo.selfattendance.ads.ConsentManager
  import com.aaryo.selfattendance.data.local.PreferencesManager
  import com.aaryo.selfattendance.data.remote.RemoteConfigManager
  import com.aaryo.selfattendance.notifications.AppNotificationManager
  import com.aaryo.selfattendance.security.AntiDecompileGuard
import com.aaryo.selfattendance.security.BiometricGate
  import com.aaryo.selfattendance.security.IntegrityCheck
  import com.aaryo.selfattendance.security.RootDetector
  import com.aaryo.selfattendance.ui.navigation.AppNavGraph
  import com.aaryo.selfattendance.ui.navigation.Routes
  import com.aaryo.selfattendance.ui.theme.AppTheme
  import com.aaryo.selfattendance.ui.theme.SelfAttendanceTheme
  import com.aaryo.selfattendance.ui.update.ForceUpdateScreen
  import com.aaryo.selfattendance.update.InAppUpdateManager
  import com.aaryo.selfattendance.notifications.ReminderScheduler
  import com.aaryo.selfattendance.utils.LocaleManager
  import com.aaryo.selfattendance.utils.NetworkMonitor
  import com.google.firebase.crashlytics.FirebaseCrashlytics
  import kotlinx.coroutines.launch
  import com.aaryo.selfattendance.billing.BillingManager
  import com.aaryo.selfattendance.ui.components.SubscriptionCelebrationDialog

  class MainActivity : FragmentActivity() {

      override fun attachBaseContext(newBase: Context) {
          val lang = PreferencesManager(newBase).selectedLanguage
          super.attachBaseContext(LocaleManager.applyLocale(newBase, lang))
      }

      override fun onConfigurationChanged(newConfig: Configuration) {
          super.onConfigurationChanged(newConfig)
          val savedLang = PreferencesManager(this).selectedLanguage
          val activeLang = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N) {
              newConfig.locales.get(0)?.toLanguageTag() ?: "en"
          } else {
              @Suppress("DEPRECATION") newConfig.locale?.toLanguageTag() ?: "en"
          }
          if (activeLang != LocaleManager.normalizeLanguageTag(savedLang)) {
              recreate()
          }
      }

      private val remoteConfig      = RemoteConfigManager.getInstance()
      private lateinit var updateManager: InAppUpdateManager
      private lateinit var networkMonitor: NetworkMonitor
      private val snackbarHostState = SnackbarHostState()

      private val _notificationScreen = mutableStateOf<String?>(null)
      private var lastBackgroundTimeMs: Long = 0L
      private val _isAppLocked = MutableStateFlow(false)

      private val notificationPermissionLauncher =
          registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

      override fun onCreate(savedInstanceState: Bundle?) {
          installSplashScreen()
          super.onCreate(savedInstanceState)

          if (savedInstanceState == null) {
              com.aaryo.selfattendance.ui.dashboard.ReferPosterSession.reset()
          }

          val initialDarkMode = PreferencesManager(this).isDarkMode
          val systemBarStyle = if (initialDarkMode) {
              SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
          } else {
              SystemBarStyle.light(
                  android.graphics.Color.TRANSPARENT,
                  android.graphics.Color.TRANSPARENT
              )
          }
          enableEdgeToEdge(
              statusBarStyle = systemBarStyle,
              navigationBarStyle = systemBarStyle
          )
          if (Build.VERSION.SDK_INT in Build.VERSION_CODES.Q..Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
              window.isNavigationBarContrastEnforced = false
          }

          LocaleManager.syncSystemAppLocaleIfNeeded(this)

          updateManager = InAppUpdateManager(this)
          networkMonitor = NetworkMonitor(this)

          // Whenever internet becomes available, immediately check & trigger auto-update
          networkMonitor.setOnNetworkAvailableListener {
              runOnUiThread {
                  checkAndTriggerAutoUpdate()
              }
          }

          AppNotificationManager.setupChannels(this)

          _notificationScreen.value = resolveOpenScreen(intent)

          checkAndTriggerAutoUpdate()

          lifecycleScope.launch {
              try {
                  remoteConfig.fetch()
                  checkAndTriggerAutoUpdate()
              } catch (e: kotlinx.coroutines.CancellationException) {
                  throw e
              } catch (e: Exception) {
                  FirebaseCrashlytics.getInstance().recordException(e)
              }
          }

          val initialPrefs = PreferencesManager(this)
          if (biometricRequired()) {
              _isAppLocked.value = true
          }
          updateScreenSecurity(false)

          requestNotificationPermission()
          handleSecurityChecks()

          ConsentManager.requestConsent(this) { initAds() }

          setContent {
              val prefManager = remember { PreferencesManager(this@MainActivity) }
              val billingManager = remember { BillingManager.getInstance(this@MainActivity) }
              var darkMode  by remember { mutableStateOf(prefManager.isDarkMode) }
              var appTheme  by remember { mutableStateOf(AppTheme.fromKey(prefManager.selectedTheme)) }
              val isAppLocked by _isAppLocked.collectAsStateWithLifecycle()
              var celebrationSku by remember { mutableStateOf<String?>(null) }

              LaunchedEffect(billingManager) {
                  billingManager.purchaseCelebrationEvents.collect { sku ->
                      celebrationSku = sku
                  }
              }

              val notifScreen by _notificationScreen
              val isForceBlocked by updateManager.isForceUpdateBlocked.collectAsStateWithLifecycle()

              SelfAttendanceTheme(appTheme = appTheme, darkTheme = darkMode) {
                  Box(modifier = Modifier.fillMaxSize()) {
                      if (isForceBlocked) {
                          ForceUpdateScreen(
                              onRetryCheck = { checkAndTriggerAutoUpdate() }
                          )
                      } else if (biometricRequired() && isAppLocked) {
                          BiometricGate { _isAppLocked.value = false }
                      } else {
                          AppNavGraph(notificationStartScreen = notifScreen)
                      }

                      celebrationSku?.let { sku ->
                          SubscriptionCelebrationDialog(
                              sku = sku,
                              onDismiss = { celebrationSku = null }
                          )
                      }

                      SnackbarHost(
                          hostState = snackbarHostState,
                          modifier = Modifier
                              .align(Alignment.BottomCenter)
                              .navigationBarsPadding()
                      )
                  }
              }
          }
      }

      private fun checkAndTriggerAutoUpdate() {
          if (isFinishing || isDestroyed) return
          lifecycleScope.launch {
              try {
                  val minVersion = remoteConfig.getMinRequiredVersion()
                  val forceRequired = remoteConfig.isForceUpdateRequired()
                  val currentVersion = BuildConfig.VERSION_CODE.toLong()
                  val mustForce = forceRequired || (minVersion > 0 && currentVersion < minVersion)

                  updateManager.checkForUpdate(
                      forceUpdate = mustForce,
                      autoInstallOnDownload = true,
                      onDownloaded = {
                          lifecycleScope.launch {
                              val result = snackbarHostState.showSnackbar(
                                  message     = getString(R.string.update_ready_message),
                                  actionLabel = getString(R.string.update_restart_action)
                              )
                              if (result == SnackbarResult.ActionPerformed) {
                                  updateManager.completeUpdate()
                              }
                          }
                      }
                  )
              } catch (e: Exception) {
                  FirebaseCrashlytics.getInstance().recordException(e)
              }
          }
      }

      override fun onNewIntent(intent: Intent) {
          super.onNewIntent(intent)
          setIntent(intent)
          _notificationScreen.value = resolveOpenScreen(intent)
      }

      private fun resolveOpenScreen(intent: Intent?): String? {
          return when (intent?.getStringExtra("open_screen")) {
              "calendar"  -> Routes.CALENDAR
              "dashboard" -> Routes.DASHBOARD
              "settings"  -> Routes.SETTINGS   // Auto backup notification deep-links here
              else        -> null
          }
      }

      // ── Ads initialisation ────────────────────────────────────────────────

      private fun initAds() {
          try {
              // The UMP consent form was already shown by requestConsentAndInitAds().
              // If the user declined or consent is REQUIRED, AdMob internally serves
              // non-personalized ads — we must never block the entire ad pipeline.
              // canShowAds() returning false used to leave isOnboardingActive=true
              // permanently, silently blocking ALL full-screen ads for the entire session.
              lifecycleScope.launch {
                  // BUG FIX: Previously this only set isAdsEnabled = true when Remote Config
                  // said enabled, but never explicitly set it to false when disabled.
                  // If SelfAttendanceApp.initRemoteConfig() hadn't finished yet at this point,
                  // isAdsEnabled stayed true (the Application-level default) even when the
                  // server intended to disable ads. Now we read and apply the Remote Config
                  // value in both directions so the decision is always consistent.
                  val remote = RemoteConfigManager.getInstance()
                  val adsEnabled = remote.isAdsEnabled()
                  AdsController.isAdsEnabled = adsEnabled
                  if (!adsEnabled) {
                      android.util.Log.w("MainActivity", "initAds: ads disabled by Remote Config")
                  }
                  AdsController.preload(this@MainActivity)

                  window.decorView.post {
                      AdsController.isOnboardingActive = false

                      val app = application as? SelfAttendanceApp
                      app?.appOpenAdManager?.let { manager ->
                          manager.loadAd()
                          if (AdsController.isAdsEnabled && !biometricRequired()) manager.showOnColdStart()
                      }
                  }
              }
          } catch (e: Exception) { FirebaseCrashlytics.getInstance().recordException(e) }
      }

      // ── Lifecycle ─────────────────────────────────────────────────────────

      @Deprecated("Required to receive Play Core startUpdateFlowForResult completion")
      override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
          super.onActivityResult(requestCode, resultCode, data)
          if (requestCode == InAppUpdateManager.UPDATE_REQUEST_CODE && ::updateManager.isInitialized) {
              updateManager.onUpdateResult(resultCode)
          }
      }

      override fun onResume() {
          super.onResume()
          if (::updateManager.isInitialized) {
              updateManager.resumeImmediateUpdateIfNeeded()
          }
      }

      override fun onDestroy() {
          super.onDestroy()
          if (::updateManager.isInitialized) {
              updateManager.unregister()
          }
          if (::networkMonitor.isInitialized) {
              networkMonitor.unregister()
          }
      }

      // ── Security ──────────────────────────────────────────────────────────

      private fun handleSecurityChecks() {
          if (BuildConfig.DEBUG) {
              android.util.Log.d("MainActivity", "Debug build — running integrity checks in permissive logging mode")
              if (RootDetector.isDeviceRooted(this)) {
                  android.util.Log.w("MainActivity", "Root detected in debug build (non-blocking for development)")
              }
              return
          }

          try {
              // Comprehensive verification: Root, Hooking, Virtual/Cloned containers, and Play Integrity API
              IntegrityCheck(this).checkIntegrity { verdict ->
                  runOnUiThread {
                      when (verdict) {
                          is IntegrityCheck.IntegrityVerdict.Trusted -> {
                              android.util.Log.d("MainActivity", "Device integrity verified: Trusted environment")
                          }
                          is IntegrityCheck.IntegrityVerdict.Compromised -> {
                              val errorMsg = when (verdict.reason) {
                                  "ROOT_DETECTED" -> getString(R.string.security_rooted_device_msg)
                                  "VIRTUAL_CONTAINER_DETECTED" -> getString(R.string.security_virtual_env_msg)
                                  "HOOKING_FRAMEWORK_DETECTED" -> getString(R.string.security_tampered_device_msg)
                                  "EMPTY_INTEGRITY_TOKEN" -> getString(R.string.security_integrity_failed_msg)
                                  else -> getString(R.string.security_rooted_device_msg)
                              }
                              showCompromisedDeviceDialog(errorMsg)
                          }
                      }
                  }
              }
          } catch (e: Exception) {
              FirebaseCrashlytics.getInstance().recordException(e)
          }
      }

      private fun showCompromisedDeviceDialog(message: String) {
          if (isFinishing || isDestroyed) return
          try {
              AlertDialog.Builder(this)
                  .setTitle(R.string.device_compromised_title)
                  .setMessage(message)
                  .setCancelable(false)
                  .setPositiveButton(R.string.device_compromised_exit) { _, _ ->
                      finishAffinity()
                      android.os.Process.killProcess(android.os.Process.myPid())
                  }
                  .setNegativeButton(R.string.device_compromised_recheck) { dialog, _ ->
                      dialog.dismiss()
                      handleSecurityChecks()
                  }
                  .show()
          } catch (e: Exception) {
              FirebaseCrashlytics.getInstance().recordException(e)
              finishAffinity()
          }
      }

      // ── Notifications ─────────────────────────────────────────────────────

      private fun requestNotificationPermission() {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
              val perm = Manifest.permission.POST_NOTIFICATIONS
              if (ContextCompat.checkSelfPermission(this, perm)
                  != PackageManager.PERMISSION_GRANTED
              ) {
                  notificationPermissionLauncher.launch(perm)
              }
          }
      }

      // ── Biometric & Privacy ───────────────────────────────────────────────

      private fun biometricRequired() = PreferencesManager(this).isBiometricEnabled

      override fun onStop() {
          super.onStop()
          lastBackgroundTimeMs = System.currentTimeMillis()
      }

      override fun onStart() {
          super.onStart()
          val prefs = PreferencesManager(this)
          if (prefs.isBiometricEnabled && prefs.isAutoLockOnResumeEnabled) {
              if (lastBackgroundTimeMs > 0 && (System.currentTimeMillis() - lastBackgroundTimeMs) >= 1500L) {
                  _isAppLocked.value = true
              }
          }
      }

      fun updateScreenSecurity(isSecure: Boolean = false) {
          try {
              // Unconditionally clear FLAG_SECURE to permit screenshots and screen recordings for app promotion & marketing
              window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
          } catch (e: Exception) {
              FirebaseCrashlytics.getInstance().recordException(e)
          }
      }

      // ── Work ─────────────────────────────────────────────────────────────

      // centralised in SelfAttendanceApp.initNotifications() which already
      // respects prefs.isReminderEnabled. Calling it here too caused every
      // app launch to schedule the WorkManager task twice unnecessarily.
  }
  