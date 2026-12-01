package com.aaryo.selfattendance.security

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.util.Log
import java.util.concurrent.TimeUnit

/**
 * Centralized, thread-safe, clock-manipulation-resistant Rate Limiter.
 *
 * Combines:
 * 1. Sliding-window quota enforcement (maxRequests within windowMs)
 * 2. Minimum inter-request debounce (minIntervalMs) to prevent double-tap/burst abuse
 * 3. Optional cooldown lockout (lockoutDurationMs) after hitting quota limits
 * 4. Monotonic [SystemClock.elapsedRealtime] tracking for in-process tamper resistance
 * 5. Persistent [SharedPreferences] backing for critical actions (auth, backup, reset,
 *    referral lookup) so force-closing or restarting the app cannot bypass limits,
 *    including backward wall-clock jump protection.
 */
object RateLimiter {

    private const val TAG = "RateLimiter"
    private const val PREFS_NAME = "app_rate_limiter_prefs"
    private const val CLOCK_ROLLBACK_TOLERANCE_MS = 60_000L

    /**
     * Predefined rate-limit policies across the application.
     */
    enum class Action(
        val maxRequests: Int,
        val windowMs: Long,
        val minIntervalMs: Long = 0L,
        val lockoutDurationMs: Long = 0L,
        val persist: Boolean = false,
        val label: String
    ) {
        // Authentication & sensitive identity operations
        AUTH_LOGIN(
            maxRequests = 5,
            windowMs = 5 * 60_000L,
            minIntervalMs = 1_000L,
            lockoutDurationMs = 2 * 60_000L,
            persist = true,
            label = "login"
        ),
        AUTH_REGISTER(
            maxRequests = 3,
            windowMs = 10 * 60_000L,
            minIntervalMs = 2_000L,
            lockoutDurationMs = 5 * 60_000L,
            persist = true,
            label = "registration"
        ),
        AUTH_GOOGLE(
            maxRequests = 5,
            windowMs = 2 * 60_000L,
            minIntervalMs = 1_500L,
            lockoutDurationMs = 60_000L,
            persist = false,
            label = "Google sign-in"
        ),
        AUTH_PASSWORD_RESET(
            maxRequests = 3,
            windowMs = 15 * 60_000L,
            minIntervalMs = 3_000L,
            lockoutDurationMs = 5 * 60_000L,
            persist = true,
            label = "password reset"
        ),
        AUTH_REAUTH(
            maxRequests = 5,
            windowMs = 5 * 60_000L,
            minIntervalMs = 1_000L,
            lockoutDurationMs = 2 * 60_000L,
            persist = true,
            label = "identity verification"
        ),

        // Cloud backup, restore & destructive resets
        CLOUD_BACKUP_RESTORE(
            maxRequests = 1,
            windowMs = 30 * 60_000L,
            minIntervalMs = 5_000L,
            lockoutDurationMs = 0L,
            persist = true,
            label = "cloud backup/restore"
        ),
        RESET_ATTENDANCE(
            maxRequests = 2,
            windowMs = 10 * 60_000L,
            minIntervalMs = 5_000L,
            lockoutDurationMs = 5 * 60_000L,
            persist = true,
            label = "attendance reset"
        ),
        EMPLOYER_BACKUP_SYNC(
            maxRequests = 1,
            windowMs = 5 * 60_000L,
            minIntervalMs = 5_000L,
            lockoutDurationMs = 0L,
            persist = true,
            label = "business cloud backup"
        ),

        // Core Firestore / Room write burst protection
        ATTENDANCE_WRITE(
            maxRequests = 15,
            windowMs = 60_000L,
            minIntervalMs = 400L,
            lockoutDurationMs = 15_000L,
            persist = false,
            label = "attendance updates"
        ),
        PROFILE_UPDATE(
            maxRequests = 5,
            windowMs = 2 * 60_000L,
            minIntervalMs = 2_000L,
            lockoutDurationMs = 30_000L,
            persist = false,
            label = "profile updates"
        ),

        // Referral anti-enumeration & reward collection throttling
        REFERRAL_SUBMIT(
            maxRequests = 5,
            windowMs = 10 * 60_000L,
            minIntervalMs = 2_000L,
            lockoutDurationMs = 5 * 60_000L,
            persist = true,
            label = "referral code submission"
        ),
        REFERRAL_COLLECT(
            maxRequests = 3,
            windowMs = 60_000L,
            minIntervalMs = 5_000L,
            lockoutDurationMs = 30_000L,
            persist = false,
            label = "reward collection"
        ),

        // Heavy I/O / PDF exports
        PDF_EXPORT(
            maxRequests = 3,
            windowMs = 2 * 60_000L,
            minIntervalMs = 3_000L,
            lockoutDurationMs = 30_000L,
            persist = false,
            label = "PDF export"
        ),

        // Employer payroll, advance & bulk staff operations
        EMPLOYER_MONEY_WRITE(
            maxRequests = 15,
            windowMs = 60_000L,
            minIntervalMs = 1_500L,
            lockoutDurationMs = 15_000L,
            persist = false,
            label = "payroll/advance entry"
        ),
        EMPLOYER_BULK_WRITE(
            maxRequests = 30,
            windowMs = 60_000L,
            minIntervalMs = 500L,
            lockoutDurationMs = 15_000L,
            persist = false,
            label = "staff operations"
        )
    }

    sealed class Result {
        object Allowed : Result()
        data class Blocked(
            val retryAfterMs: Long,
            val userMessage: String
        ) : Result()
    }

    private class ActionState {
        val timestampsMono: ArrayDeque<Long> = ArrayDeque()
        var lockoutUntilMono: Long = 0L
        var hydrated: Boolean = false
    }

    private val lock = Any()
    private val states = mutableMapOf<Action, ActionState>()

    @Volatile
    private var prefs: SharedPreferences? = null

    /**
     * Initializes persistent storage for rate limits. Call once in [android.app.Application.onCreate].
     * Safe to call multiple times or from any thread.
     */
    fun init(context: Context) {
        if (prefs != null) return
        synchronized(lock) {
            if (prefs == null) {
                prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
        }
    }

    /**
     * Atomically checks whether [action] is permitted and, if allowed, records the attempt.
     * If blocked, activates lockout (if configured) and returns [Result.Blocked] with a
     * user-friendly wait message.
     */
    fun checkAndConsume(action: Action): Result = synchronized(lock) {
        val nowMono = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val state = getOrHydrateStateLocked(action, nowMono, nowWall)

        pruneExpiredLocked(state, action, nowMono)

        // 1. Active lockout check
        if (state.lockoutUntilMono > nowMono) {
            val remaining = state.lockoutUntilMono - nowMono
            Log.w(TAG, "Blocked ${action.name}: lockout active (${remaining}ms remaining)")
            return@synchronized Result.Blocked(
                retryAfterMs = remaining,
                userMessage = buildBlockedMessage(action, remaining)
            )
        }

        // 2. Minimum inter-request interval (double-tap / rapid-fire debounce)
        val lastMono = state.timestampsMono.lastOrNull()
        if (lastMono != null && action.minIntervalMs > 0L) {
            val elapsedSinceLast = nowMono - lastMono
            if (elapsedSinceLast in 0L until action.minIntervalMs) {
                val waitMs = action.minIntervalMs - elapsedSinceLast
                return@synchronized Result.Blocked(
                    retryAfterMs = waitMs,
                    userMessage = buildBlockedMessage(action, waitMs)
                )
            }
        }

        // 3. Sliding-window quota check
        if (state.timestampsMono.size >= action.maxRequests) {
            val retryMs = if (action.lockoutDurationMs > 0L) {
                state.lockoutUntilMono = nowMono + action.lockoutDurationMs
                // Clear window timestamps on lockout entry so user gets a clean
                // retry budget after serving the lockout penalty.
                state.timestampsMono.clear()
                persistStateLocked(action, state, nowMono, nowWall)
                action.lockoutDurationMs
            } else {
                val oldest = state.timestampsMono.first()
                ((oldest + action.windowMs) - nowMono).coerceAtLeast(1_000L)
            }
            Log.w(TAG, "Rate limit exceeded for ${action.name}: retry in ${retryMs}ms")
            return@synchronized Result.Blocked(
                retryAfterMs = retryMs,
                userMessage = buildBlockedMessage(action, retryMs)
            )
        }

        // 4. Allowed — record attempt
        state.timestampsMono.addLast(nowMono)
        persistStateLocked(action, state, nowMono, nowWall)
        Result.Allowed
    }

    /**
     * Checks if [action] is currently allowed WITHOUT consuming a request slot.
     * Useful for UI status badges and operations that only consume quota on success
     * (e.g., cloud backup/restore).
     */
    fun checkOnly(action: Action): Result = synchronized(lock) {
        val nowMono = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val state = getOrHydrateStateLocked(action, nowMono, nowWall)

        pruneExpiredLocked(state, action, nowMono)

        if (state.lockoutUntilMono > nowMono) {
            val remaining = state.lockoutUntilMono - nowMono
            return@synchronized Result.Blocked(
                retryAfterMs = remaining,
                userMessage = buildBlockedMessage(action, remaining)
            )
        }

        val lastMono = state.timestampsMono.lastOrNull()
        if (lastMono != null && action.minIntervalMs > 0L) {
            val elapsed = nowMono - lastMono
            if (elapsed in 0L until action.minIntervalMs) {
                val waitMs = action.minIntervalMs - elapsed
                return@synchronized Result.Blocked(
                    retryAfterMs = waitMs,
                    userMessage = buildBlockedMessage(action, waitMs)
                )
            }
        }

        if (state.timestampsMono.size >= action.maxRequests) {
            val oldest = state.timestampsMono.first()
            val retryMs = ((oldest + action.windowMs) - nowMono).coerceAtLeast(1_000L)
            return@synchronized Result.Blocked(
                retryAfterMs = retryMs,
                userMessage = buildBlockedMessage(action, retryMs)
            )
        }

        Result.Allowed
    }

    /**
     * Explicitly records an attempt (e.g., after a backup or restore succeeds).
     */
    fun recordAttempt(action: Action) = synchronized(lock) {
        val nowMono = SystemClock.elapsedRealtime()
        val nowWall = System.currentTimeMillis()
        val state = getOrHydrateStateLocked(action, nowMono, nowWall)
        pruneExpiredLocked(state, action, nowMono)
        state.timestampsMono.addLast(nowMono)
        persistStateLocked(action, state, nowMono, nowWall)
    }

    /**
     * Clears the sliding window and lockout for [action] (e.g., after successful login).
     */
    fun reset(action: Action) = synchronized(lock) {
        val state = states.getOrPut(action) { ActionState() }
        state.timestampsMono.clear()
        state.lockoutUntilMono = 0L
        state.hydrated = true
        if (action.persist) {
            prefs?.edit()
                ?.remove("ts_${action.name}")
                ?.remove("lock_${action.name}")
                ?.remove("last_wall_${action.name}")
                ?.apply()
        }
    }

    /**
     * Returns remaining milliseconds until [action] is allowed again, or 0L if allowed now.
     */
    fun remainingCooldownMs(action: Action): Long {
        return when (val res = checkOnly(action)) {
            is Result.Allowed -> 0L
            is Result.Blocked -> res.retryAfterMs
        }
    }

    /**
     * Formats milliseconds into a concise, human-readable duration string.
     */
    fun formatWaitTime(ms: Long): String {
        val safeMs = ms.coerceAtLeast(1_000L)
        return if (safeMs < 60_000L) {
            val secs = ((safeMs + 999L) / 1_000L).coerceAtLeast(1L)
            if (secs == 1L) "1 second" else "$secs seconds"
        } else {
            val mins = TimeUnit.MILLISECONDS.toMinutes(safeMs + 59_999L).coerceAtLeast(1L)
            if (mins == 1L) "1 minute" else "$mins minutes"
        }
    }

    // ── Internal helpers (all called under `lock`) ──────────────────────────

    private fun buildBlockedMessage(action: Action, retryAfterMs: Long): String {
        val waitText = formatWaitTime(retryAfterMs)
        return "Too many ${action.label} attempts. Please wait $waitText and try again."
    }

    private fun pruneExpiredLocked(state: ActionState, action: Action, nowMono: Long) {
        if (state.lockoutUntilMono in 1L..nowMono) {
            state.lockoutUntilMono = 0L
        }
        while (state.timestampsMono.isNotEmpty()) {
            val oldest = state.timestampsMono.first()
            if (nowMono - oldest >= action.windowMs || oldest > nowMono) {
                state.timestampsMono.removeFirst()
            } else {
                break
            }
        }
    }

    private fun getOrHydrateStateLocked(action: Action, nowMono: Long, nowWall: Long): ActionState {
        val state = states.getOrPut(action) { ActionState() }
        if (state.hydrated || !action.persist) {
            state.hydrated = true
            return state
        }

        val sp = prefs ?: return state
        state.hydrated = true

        val lastWall = sp.getLong("last_wall_${action.name}", 0L)
        // If user rolled the system clock backward significantly, evaluate remaining
        // windows against the last known wall time so clock tampering cannot clear lockouts.
        val effectiveNowWall = if (lastWall > 0L && nowWall < lastWall - CLOCK_ROLLBACK_TOLERANCE_MS) {
            Log.w(TAG, "Clock rollback detected for ${action.name}; preserving cooldown")
            lastWall
        } else {
            nowWall
        }

        val maxLock = maxOf(action.lockoutDurationMs, action.windowMs)
        val lockUntilWall = sp.getLong("lock_${action.name}", 0L)
        if (lockUntilWall > effectiveNowWall) {
            val remaining = (lockUntilWall - effectiveNowWall).coerceIn(0L, maxLock)
            if (remaining > 0L) {
                state.lockoutUntilMono = nowMono + remaining
            }
        }

        val rawCsv = sp.getString("ts_${action.name}", null)
        if (!rawCsv.isNullOrBlank()) {
            rawCsv.split(",")
                .mapNotNull { it.toLongOrNull() }
                .sorted()
                .forEach { tsWall ->
                    val age = effectiveNowWall - tsWall
                    if (age in 0L until action.windowMs) {
                        val mappedMono = (nowMono - age).coerceAtLeast(0L)
                        state.timestampsMono.addLast(mappedMono)
                    }
                }
        }

        return state
    }

    private fun persistStateLocked(action: Action, state: ActionState, nowMono: Long, nowWall: Long) {
        if (!action.persist) return
        val sp = prefs ?: return

        val wallTimestamps = state.timestampsMono.map { tsMono ->
            val age = (nowMono - tsMono).coerceAtLeast(0L)
            nowWall - age
        }
        val lockUntilWall = if (state.lockoutUntilMono > nowMono) {
            nowWall + (state.lockoutUntilMono - nowMono)
        } else {
            0L
        }

        sp.edit()
            .putString("ts_${action.name}", wallTimestamps.joinToString(","))
            .putLong("lock_${action.name}", lockUntilWall)
            .putLong("last_wall_${action.name}", nowWall)
            .apply()
    }
}
