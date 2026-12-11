package moe.https.syncthing.core

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.https.syncthing.MainActivity
import moe.https.syncthing.R
import moe.https.syncthing.SyncthingApplication
import moe.https.syncthing.storage.AppSettingsStorage
import moe.https.syncthing.ui.util.AutoStartCondition
import moe.https.syncthing.ui.util.AutoStartModeType
import moe.https.syncthing.ui.util.loadAutoStartCondition
import kotlin.math.min
import kotlin.time.Duration.Companion.milliseconds

class SyncthingCoreService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val preferences by lazy {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE)
    }
    private val applicationState: SyncthingApplication
        get() = application as SyncthingApplication
    private val coreRuntime: CoreRuntime
        get() = applicationState.coreRuntime

    private var supervisorJob: Job? = null
    private var stoppingJob: Job? = null
    private var foregroundStarted = false
    private var wakeLock: PowerManager.WakeLock? = null
    private var automaticControlActive = false
    private var runSource: RunSource? = null
    private var runStartedAt: Long? = null
    private var appliedAutoStartMode: AutoStartModeType? = null
    private var automationCondition: AutoStartCondition? = null
    private val intermittentRule
        get() = automationCondition?.intermittent?.takeIf { it.enabled }
    private var intermittentJob: Job? = null
    private var destroyed = false
    private lateinit var conditionMonitor: AutoStartConditionMonitor
    private val intermittentClockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            // Elapsed time includes sleep even when the coroutine's delay is deferred.
            if (intermittentJob != null) refreshIntermittentCycle()
        }
    }

    override fun onCreate() {
        super.onCreate()
        automaticControlActive = preferences.getBoolean(KEY_AUTOMATIC_CONTROL_ACTIVE, false)
        automationCondition = loadAutoStartCondition(applicationState.appSettingsStorage)
        conditionMonitor = AutoStartConditionMonitor(
            context = this,
            appSettingsStorage = applicationState.appSettingsStorage,
            onConditionChanged = { shouldRun ->
                serviceScope.launch { requestAutomaticRun(shouldRun) }
            },
            onStartTriggered = {
                serviceScope.launch {
                    if (intermittentPaused) resetRun()
                    requestAutomaticRun(true)
                }
            },
            onStopTriggered = { serviceScope.launch { requestAutomaticRun(false) } },
        )
        registerReceiver(intermittentClockReceiver, IntentFilter(Intent.ACTION_TIME_TICK))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            createNotificationChannel()
        }
        serviceScope.launch {
            coreRuntime.snapshot.collectLatest { snapshot ->
                if (snapshot.state == CoreState.RUNNING) recordCoreStart()
                if (foregroundStarted) {
                    getSystemService(NotificationManager::class.java)
                        .notify(NOTIFICATION_ID, buildNotification(snapshot))
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> requestManualStop()
            ACTION_START -> startRun(RunSource.MANUAL)
            ACTION_RESTART -> requestManagedRestart()
            ACTION_REEVALUATE_AUTO_START -> applyAutomationSettings()
            else -> restoreDesiredMode()
        }
        return if (!shouldRemainStarted()) {
            START_NOT_STICKY
        } else {
            START_STICKY
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        destroyed = true
        conditionMonitor.stop()
        unregisterReceiver(intermittentClockReceiver)
        serviceScope.cancel()
        setIntermittentPaused(false)
        releaseWakeLock()
        super.onDestroy()
    }

    private fun startRun(source: RunSource) {
        resetRun()
        runSource = source
        requestCoreRunning(true)
        if (coreRuntime.snapshot.value.state == CoreState.RUNNING) recordCoreStart()
    }

    private fun requestManualStop() {
        resetRun()
        requestCoreRunning(false)
    }

    private fun requestManagedRestart() {
        if (!preferences.getBoolean(KEY_DESIRED_RUNNING, false)) return
        val runningSupervisor = supervisorJob
        if (runningSupervisor == null) {
            requestCoreRunning(true)
        } else {
            stopCore()
        }
    }

    private fun restoreDesiredMode() {
        when {
            preferences.getBoolean(KEY_AUTOMATIC_CONTROL_ACTIVE, false) ->
                applyAutomationSettings()
            preferences.getBoolean(KEY_DESIRED_RUNNING, false) -> startRun(RunSource.MANUAL)
            else -> stopSelf()
        }
    }

    private fun applyAutomationSettings() {
        val mode = loadAutoStartMode()
        val condition = loadAutoStartCondition(applicationState.appSettingsStorage)
        val previous = automationCondition
        val intermittentChanged = previous?.intermittent != condition.intermittent
        automationCondition = condition

        val autoStartChanged = appliedAutoStartMode != mode ||
            previous?.copy(intermittent = condition.intermittent) != condition
        if (autoStartChanged) {
            appliedAutoStartMode = mode
            configureAutomaticControl(mode)
        }
        if (intermittentChanged) {
            if (intermittentRule == null && intermittentPaused) requestCoreRunning(true)
            refreshIntermittentCycle()
        }
    }

    private fun configureAutomaticControl(mode: AutoStartModeType) {
        val wasAutomatic = automaticControlActive
        setAutomaticControlActive(mode != AutoStartModeType.DISABLED)
        when (mode) {
            AutoStartModeType.DISABLED -> {
                conditionMonitor.stop()
                if (wasAutomatic && runSource != RunSource.MANUAL) {
                    resetRun()
                    requestCoreRunning(false)
                } else if (!shouldRemainStarted()) {
                    stopSelf()
                }
            }
            AutoStartModeType.ENABLED -> {
                conditionMonitor.stop()
                requestAutomaticRun(true)
            }
            AutoStartModeType.WITH_CONDITION -> {
                ensureForeground()
                conditionMonitor.start()
            }
        }
    }

    private fun requestAutomaticRun(shouldRun: Boolean) {
        if (!automaticControlActive) return
        if (!shouldRun) {
            resetRun()
            requestCoreRunning(false)
            return
        }
        if (runSource == null) {
            startRun(RunSource.AUTOMATIC)
        } else if (intermittentRule == null || runStartedAt == null) {
            requestCoreRunning(true)
        }
    }

    private fun recordCoreStart() {
        if (runSource == null || runStartedAt != null || stoppingJob?.isActive == true) return
        runStartedAt = SystemClock.elapsedRealtime()
        refreshIntermittentCycle()
    }

    private fun resetRun() {
        runSource = null
        runStartedAt = null
        intermittentJob?.cancel()
        intermittentJob = null
    }

    private fun refreshIntermittentCycle() {
        intermittentJob?.cancel()
        intermittentJob = null
        val rule = intermittentRule ?: return
        val startedAt = runStartedAt ?: return
        val runMillis = rule.runMinutes * 60_000L
        val cycleMillis = runMillis + rule.pauseMinutes * 60_000L
        intermittentJob = serviceScope.launch {
            while (isActive) {
                val phaseMillis = (SystemClock.elapsedRealtime() - startedAt) % cycleMillis
                val shouldRun = phaseMillis < runMillis
                if (shouldRun != preferences.getBoolean(KEY_DESIRED_RUNNING, false)) {
                    requestCoreRunning(shouldRun, pauseForInterval = !shouldRun)
                }
                val nextBoundary = if (shouldRun) runMillis else cycleMillis
                delay((nextBoundary - phaseMillis).milliseconds)
            }
        }
    }

    private fun setAutomaticControlActive(active: Boolean) {
        automaticControlActive = active
        preferences.edit { putBoolean(KEY_AUTOMATIC_CONTROL_ACTIVE, active) }
    }

    private fun requestCoreRunning(
        shouldRun: Boolean,
        pauseForInterval: Boolean = false,
    ) {
        if (pauseForInterval) setIntermittentPaused(true)
        preferences.edit { putBoolean(KEY_DESIRED_RUNNING, shouldRun) }
        if (!pauseForInterval) setIntermittentPaused(false)
        if (!shouldRun) {
            stopCore()
            return
        }

        ensureForeground()
        if (stoppingJob?.isActive == true || supervisorJob?.isActive == true) return
        launchCoreSupervisor()
    }

    private fun setIntermittentPaused(paused: Boolean) {
        if (intermittentPaused == paused) return
        intermittentPaused = paused
        coreRuntime.updateIntermittentPause()
    }

    private fun ensureForeground() {
        if (!foregroundStarted) {
            foregroundStarted = true
            startForeground(NOTIFICATION_ID, buildNotification(coreRuntime.snapshot.value))
        } else {
            getSystemService(NotificationManager::class.java)
                .notify(NOTIFICATION_ID, buildNotification(coreRuntime.snapshot.value))
        }
    }

    private fun launchCoreSupervisor() {
        acquireWakeLock()
        supervisorJob = serviceScope.launch(Dispatchers.IO) {
            var failures = 0
            while (preferences.getBoolean(KEY_DESIRED_RUNNING, false)) {
                val result = try {
                    coreRuntime.runSession()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    coreRuntime.fail(
                        message = error.localizedUserMessageOrNull() ?: error.javaClass.simpleName,
                        logMessage = "Core supervisor caught an unhandled exception",
                        error = error,
                        includeCoreLogs = true,
                    )
                    CoreRuntime.SessionResult(
                        started = false,
                        runtimeMillis = 0,
                        exitCode = null,
                    )
                }

                if (!preferences.getBoolean(KEY_DESIRED_RUNNING, false)) break

                failures = if (result.runtimeMillis >= STABLE_SESSION_MILLIS) 0 else failures + 1
                if (!result.started || failures >= MAX_RESTART_ATTEMPTS) {
                    preferences.edit { putBoolean(KEY_DESIRED_RUNNING, false) }
                    coreRuntime.fail(
                        message = getString(R.string.core_retries_stopped),
                        logMessage = "Core failed to start repeatedly; automatic retries have stopped",
                        includeCoreLogs = true,
                    )
                    break
                }

                val backoff = min(
                    INITIAL_BACKOFF_MILLIS * (1L shl (failures - 1).coerceAtLeast(0)),
                    MAX_BACKOFF_MILLIS,
                )
                delay(backoff.milliseconds)
            }

            val finishedJob = coroutineContext[Job]
            withContext(NonCancellable + Dispatchers.Main.immediate) {
                if (finishedJob != null && supervisorJob === finishedJob && stoppingJob == null) {
                    supervisorJob = null
                    resetRun()
                    if (!destroyed) onCoreStopped()
                }
            }
        }
    }

    private fun stopCore() {
        val runningSupervisor = supervisorJob
        if (runningSupervisor == null) {
            onCoreStopped()
            return
        }
        if (stoppingJob?.isActive == true) return
        stoppingJob = serviceScope.launch {
            runningSupervisor.cancelAndJoin()
            withContext(Dispatchers.IO) {
                coreRuntime.stop()
            }
            if (supervisorJob === runningSupervisor) supervisorJob = null
            stoppingJob = null
            if (preferences.getBoolean(KEY_DESIRED_RUNNING, false)) {
                launchCoreSupervisor()
            } else {
                onCoreStopped()
            }
        }
    }

    private fun onCoreStopped() {
        releaseWakeLock()
        if (destroyed) return
        if (automaticControlActive || intermittentPaused) {
            ensureForeground()
            return
        }
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelf()
    }

    private fun loadAutoStartMode(): AutoStartModeType {
        val appSettingsStorage = applicationState.appSettingsStorage
        return appSettingsStorage.getString(AppSettingsStorage.KEY_AUTO_START_MODE)
            ?.let { stored -> AutoStartModeType.entries.firstOrNull { it.name == stored } }
            ?: AutoStartModeType.DISABLED
    }

    private fun shouldRemainStarted(): Boolean =
        automaticControlActive || intermittentPaused || preferences.getBoolean(KEY_DESIRED_RUNNING, false)

    @Suppress("WakelockTimeout")
    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val powerManager = getSystemService(PowerManager::class.java)
        wakeLock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "$packageName:SyncthingCore",
        ).apply { acquire() }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    @RequiresApi(Build.VERSION_CODES.O)
    private fun createNotificationChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.core_notification_channel_core),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.core_notification_channel_core_description)
                setShowBadge(false)
            },
        )
    }

    private fun buildNotification(snapshot: CoreSnapshot): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, SyncthingCoreService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(
                if (intermittentPaused ||
                    (automaticControlActive && !preferences.getBoolean(KEY_DESIRED_RUNNING, false))
                ) {
                    getString(R.string.core_notification_waiting_for_conditions)
                } else {
                    snapshot.notificationText(this)
                },
            )
            .setContentIntent(contentIntent)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .addAction(0, getString(R.string.core_action_stop), stopIntent)
            .build()
    }

    private enum class RunSource { MANUAL, AUTOMATIC }

    companion object {
        const val ACTION_START = "moe.https.syncthing.action.START_CORE"
        const val ACTION_STOP = "moe.https.syncthing.action.STOP_CORE"
        private const val ACTION_RESTART = "moe.https.syncthing.action.RESTART_CORE"
        const val ACTION_REEVALUATE_AUTO_START =
            "moe.https.syncthing.action.REEVALUATE_AUTO_START"

        private const val PREFERENCES = "core_service"
        private const val KEY_DESIRED_RUNNING = "desired_running"
        private const val KEY_AUTOMATIC_CONTROL_ACTIVE = "automatic_control_active"
        private const val NOTIFICATION_CHANNEL_ID = "syncthing_core"
        private const val NOTIFICATION_ID = 1001
        private const val MAX_RESTART_ATTEMPTS = 3
        private const val INITIAL_BACKOFF_MILLIS = 1_000L
        private const val MAX_BACKOFF_MILLIS = 30_000L
        private const val STABLE_SESSION_MILLIS = 60_000L

        @Volatile
        internal var intermittentPaused = false
            private set

        internal fun isDesiredRunning(context: Context): Boolean =
            intermittentPaused || context.getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                .getBoolean(KEY_DESIRED_RUNNING, false)

        internal fun requestRestart(context: Context): Boolean {
            if (intermittentPaused || !isDesiredRunning(context)) return false
            return runCatching {
                context.startService(
                    Intent(context, SyncthingCoreService::class.java).setAction(ACTION_RESTART),
                )
            }.isSuccess
        }
    }
}

private fun CoreSnapshot.notificationText(context: android.content.Context): String {
    val deviceCount = onlineDeviceCount
    val completionPercent = syncCompletionPercent
    return when (state) {
        CoreState.RUNNING -> when {
            deviceCount == 0 -> context.getString(R.string.core_notification_no_remote_devices)
            deviceCount != null && completionPercent == 100 ->
                context.resources.getQuantityString(
                    R.plurals.core_notification_devices_up_to_date,
                    deviceCount,
                    deviceCount,
                )
            deviceCount != null && completionPercent != null ->
                context.resources.getQuantityString(
                    R.plurals.core_notification_syncing_devices,
                    deviceCount,
                    completionPercent,
                    deviceCount,
                )
            else -> context.getString(R.string.core_notification_running)
        }
        CoreState.STARTING -> context.getString(R.string.core_notification_starting)
        CoreState.STOPPING -> context.getString(R.string.core_notification_stopping)
        CoreState.FAILED -> context.getString(R.string.core_notification_failed)
        else -> context.getString(R.string.core_notification_waiting_to_start)
    }
}
