package com.example.digitaldetox.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.PowerManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import com.example.digitaldetox.data.repository.AppRepository
import com.example.digitaldetox.data.repository.SettingsRepository
import com.example.digitaldetox.data.repository.UsageStatsRepository
import com.example.digitaldetox.presentation.intervention.CooldownActivity
import com.example.digitaldetox.presentation.intervention.MindfulInterventionActivity
import com.example.digitaldetox.util.DeviceCompatHelper
import com.example.digitaldetox.util.PaymentAppHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

@AndroidEntryPoint
class AppBlockingService : AccessibilityService() {

    @Inject
    lateinit var appRepository: AppRepository

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var usageStatsRepository: UsageStatsRepository

    private val serviceScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var blockedPackageNames: Set<String> = emptySet()
    private var isNightModeEnabled: Boolean = false
    private var isOneSecEnabled: Boolean = true
    private var isPaymentProtectionEnabled: Boolean = true
    private var dailyOpenLimit: Int = 5
    private var microSessionMinutes: Int = 5
    private var cooldownMinutes: Int = 30

    private var currentForegroundPackage: String? = null
    private var lastInterceptedPackage: String? = null
    private var lastInterceptTime: Long = 0L

    private var lastScopedAllApps: Boolean? = null
    private var lastScopedPackages: Set<String>? = null

    private var sessionWatcherJob: Job? = null
    private var foregroundWatcherJob: Job? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        MindfulInterventionManager.init(applicationContext)
        serviceScope.launch {
            val initialBlockedApps = appRepository.getBlockedApps()
            blockedPackageNames = initialBlockedApps.map { it.packageName }.toSet()
            updateAccessibilityScopeIfNeeded()

            appRepository.getBlockedAppsFlow().collect { apps ->
                blockedPackageNames = apps.map { it.packageName }.toSet()
                updateAccessibilityScopeIfNeeded()
            }
        }
        serviceScope.launch {
            settingsRepository.getBooleanFlow("night_mode", false).collect { enabled ->
                isNightModeEnabled = enabled
                updateAccessibilityScopeIfNeeded()
            }
        }
        serviceScope.launch {
            settingsRepository.getBooleanFlow("one_sec_enabled", true).collect { enabled ->
                isOneSecEnabled = enabled
            }
        }
        serviceScope.launch {
            settingsRepository.getBooleanFlow("protect_payment_apps", true).collect { enabled ->
                isPaymentProtectionEnabled = enabled
                updateAccessibilityScopeIfNeeded()
            }
        }
        serviceScope.launch {
            settingsRepository.getIntFlow("daily_open_limit", 5).collect { limit ->
                dailyOpenLimit = limit
            }
        }
        serviceScope.launch {
            settingsRepository.getIntFlow("micro_session_minutes", 5).collect { mins ->
                microSessionMinutes = mins
            }
        }
        serviceScope.launch {
            settingsRepository.getIntFlow("cooldown_minutes", 30).collect { mins ->
                cooldownMinutes = mins
            }
        }

        startForegroundWindowWatcher()
    }

    /**
     * Dynamically limits AccessibilityServiceInfo.packageNames to only blocked apps
     * (plus launcher) outside active Nighttime Detox hours, so Digital Detox does not
     * attach to UPI/payment/banking apps.
     */
    @Synchronized
    private fun updateAccessibilityScopeIfNeeded() {
        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val isNightTime = currentHour >= 22 || currentHour < 7
        val shouldMonitorAllApps = isNightModeEnabled && isNightTime

        val targetPackages: Set<String>? = if (shouldMonitorAllApps) {
            null
        } else {
            val filteredBlocked = if (isPaymentProtectionEnabled) {
                blockedPackageNames.filterNot { PaymentAppHelper.isPaymentOrBankingApp(it) }
            } else {
                blockedPackageNames
            }
            val scoped = filteredBlocked.toMutableSet()
            getDefaultLauncherPackage()?.let { scoped.add(it) }
            if (scoped.isEmpty()) setOf(packageName) else scoped
        }

        if (lastScopedAllApps == shouldMonitorAllApps && lastScopedPackages == targetPackages) {
            return
        }

        lastScopedAllApps = shouldMonitorAllApps
        lastScopedPackages = targetPackages

        serviceScope.launch(Dispatchers.Main) {
            try {
                val info = serviceInfo ?: return@launch
                info.eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                info.feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
                info.flags = AccessibilityServiceInfo.DEFAULT
                info.notificationTimeout = 50
                info.packageNames = targetPackages?.toTypedArray()
                serviceInfo = info
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Lightweight fallback watcher using UsageStatsManager.queryEvents() when Usage Access
     * is granted, avoiding Accessibility window-content inspection that triggers banking blocks.
     */
    private fun startForegroundWindowWatcher() {
        foregroundWatcherJob?.cancel()
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        foregroundWatcherJob = serviceScope.launch {
            while (isActive) {
                delay(1000L)
                updateAccessibilityScopeIfNeeded()
                if (powerManager?.isInteractive == false) continue
                if (blockedPackageNames.isEmpty() && !isNightModeEnabled) continue

                val topPackage = usageStatsRepository.getRecentForegroundPackage(windowMillis = 3000L)
                    ?: continue
                handleForegroundPackage(topPackage)
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return

        val packageName = event.packageName?.toString() ?: return
        handleForegroundPackage(packageName)
    }

    @Synchronized
    private fun handleForegroundPackage(packageName: String) {
        if (packageName == this.packageName) {
            currentForegroundPackage = packageName
            return
        }
        if (isHomeLauncher(packageName)) {
            currentForegroundPackage = packageName
            return
        }
        if (isIgnoredSystemShell(packageName) ||
            PaymentAppHelper.isSystemPaymentOrAuthOverlay(packageName)
        ) {
            return
        }
        if (isPaymentProtectionEnabled && PaymentAppHelper.isPaymentOrBankingApp(packageName)) {
            currentForegroundPackage = packageName
            return
        }

        currentForegroundPackage = packageName

        // Avoid redundant rapid events within 1.5 seconds for the same package
        val now = System.currentTimeMillis()
        if (packageName == lastInterceptedPackage && (now - lastInterceptTime) < 1500L) {
            return
        }

        val currentHour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val isNightTime = currentHour >= 22 || currentHour < 7

        val isUserBlocked = blockedPackageNames.contains(packageName)
        val isNightModeActive = isNightModeEnabled && isNightTime
        val isBlockableNightApp = !isSystemApp(packageName) && !isHomeLauncher(packageName)

        if (isUserBlocked || (isNightModeActive && isBlockableNightApp)) {
            val appLabel = try {
                val appInfo = packageManager.getApplicationInfo(packageName, 0)
                packageManager.getApplicationLabel(appInfo).toString()
            } catch (_: Exception) {
                packageName
            }

            // Check Micro-Session & Cooldown Status
            val accessStatus = MindfulInterventionManager.checkAccessStatus(packageName, dailyOpenLimit)
            when (accessStatus) {
                AccessStatus.ACTIVE_SESSION -> {
                    // User is within their allowed micro-session window; watch for expiry
                    watchSessionExpiration(packageName, appLabel)
                    return
                }

                AccessStatus.IN_COOLDOWN -> {
                    lastInterceptedPackage = packageName
                    lastInterceptTime = now
                    evictToHomeAndLaunch {
                        CooldownActivity.start(
                            context = this@AppBlockingService,
                            packageName = packageName,
                            appLabel = appLabel,
                            isDailyLimit = false
                        )
                    }
                }

                AccessStatus.DAILY_LIMIT_REACHED -> {
                    lastInterceptedPackage = packageName
                    lastInterceptTime = now
                    evictToHomeAndLaunch {
                        CooldownActivity.start(
                            context = this@AppBlockingService,
                            packageName = packageName,
                            appLabel = appLabel,
                            isDailyLimit = true
                        )
                    }
                }

                AccessStatus.ALLOWED_TO_REQUEST -> {
                    lastInterceptedPackage = packageName
                    lastInterceptTime = now

                    if (isOneSecEnabled) {
                        // Always push user to Home first so blocked apps cannot remain open
                        // even if an OEM (e.g., Xiaomi MIUI/HyperOS) blocks background popups.
                        evictToHomeAndLaunch {
                            MindfulInterventionActivity.start(
                                context = this@AppBlockingService,
                                packageName = packageName,
                                appLabel = appLabel
                            )
                        }
                        if (DeviceCompatHelper.isXiaomiDevice() &&
                            !DeviceCompatHelper.isMiuiBackgroundPopupAllowed(this) &&
                            !DeviceCompatHelper.canDrawOverlays(this)
                        ) {
                            serviceScope.launch(Dispatchers.Main) {
                                Toast.makeText(
                                    this@AppBlockingService,
                                    "$appLabel blocked. Enable 'Display pop-up windows in background' in Settings for Mindful Pause.",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    } else {
                        performGlobalAction(GLOBAL_ACTION_HOME)
                        val toastMessage = if (isNightModeActive && isBlockableNightApp && !isUserBlocked) {
                            "$appLabel is blocked during Nighttime Detox!"
                        } else {
                            "$appLabel is currently blocked by Digital Detox!"
                        }
                        serviceScope.launch(Dispatchers.Main) {
                            Toast.makeText(this@AppBlockingService, toastMessage, Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }

    /**
     * Immediately minimizes the blocked app via GLOBAL_ACTION_HOME, then launches the
     * intervention/cooldown screen after a short delay so launcher home transitions on
     * MIUI/HyperOS do not swallow the incoming activity.
     */
    private fun evictToHomeAndLaunch(launchAction: () -> Unit) {
        performGlobalAction(GLOBAL_ACTION_HOME)
        serviceScope.launch(Dispatchers.Main) {
            delay(180L)
            launchAction()
        }
    }

    private fun watchSessionExpiration(packageName: String, appLabel: String) {
        sessionWatcherJob?.cancel()
        sessionWatcherJob = serviceScope.launch {
            val remainingMs = MindfulInterventionManager.getRemainingSessionMillis(packageName)
            if (remainingMs > 0) {
                delay(remainingMs)
            }
            val topNow = usageStatsRepository.getRecentForegroundPackage(
                windowMillis = microSessionMinutes * 60_000L + 15_000L
            )
            val stillInBlockedApp = if (topNow != null) {
                topNow == packageName
            } else {
                currentForegroundPackage == packageName
            }
            if (stillInBlockedApp) {
                evictToHomeAndLaunch {
                    CooldownActivity.start(
                        context = this@AppBlockingService,
                        packageName = packageName,
                        appLabel = appLabel,
                        isDailyLimit = false
                    )
                }
            }
        }
    }

    private fun isIgnoredSystemShell(packageName: String): Boolean {
        return packageName == "com.android.systemui" ||
            packageName == "com.miui.home" ||
            packageName == "android"
    }

    private fun getDefaultLauncherPackage(): String? {
        return try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolveInfo = packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            resolveInfo?.activityInfo?.packageName
        } catch (_: Exception) {
            null
        }
    }

    private fun isHomeLauncher(packageName: String): Boolean {
        if (packageName == "com.miui.home") return true
        return getDefaultLauncherPackage() == packageName
    }

    private fun isSystemApp(packageName: String): Boolean {
        return try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
        } catch (_: Exception) {
            false
        }
    }

    override fun onInterrupt() {
        // Required override for AccessibilityService
    }

    override fun onDestroy() {
        super.onDestroy()
        foregroundWatcherJob?.cancel()
        sessionWatcherJob?.cancel()
        serviceScope.cancel()
    }
}
