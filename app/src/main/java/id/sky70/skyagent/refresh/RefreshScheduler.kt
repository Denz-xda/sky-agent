package id.sky70.skyagent.refresh

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import id.sky70.skyagent.data.Profile
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.web.ProfileWeb
import java.util.concurrent.TimeUnit

/**
 * Refresh triggers:
 *  - manual, per card (MainActivity → [refreshProfile]);
 *  - on app open, for profiles whose data is stale (> 10 min);
 *  - WorkManager periodic (~1 h, inexact) via [RefreshWorker].
 *
 * Guards (same as Mampir): the toggle must be ON, the profile must
 * plausibly hold a session (never-opened profiles are skipped
 * silently), no fetch may already be in flight for the slot (pending
 * marker), and the global per-profile minimum interval is 10 minutes
 * across ALL triggers, counted from the last attempt (max of the
 * success and failure timestamps, so manual fetches space out the
 * automatic ones too).
 */
object RefreshScheduler {
    const val STALE_MS = 10 * 60 * 1000L
    private const val PERIODIC_NAME = "skyagent-periodic-refresh"

    fun schedulePeriodic(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val request = PeriodicWorkRequestBuilder<RefreshWorker>(1, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_NAME, ExistingPeriodicWorkPolicy.KEEP, request
        )
    }

    fun cancelPeriodic(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_NAME)
    }

    /** Starts a refresh for one profile, respecting the in-flight
     *  guard. Returns true when a service was started. */
    fun refreshProfile(context: Context, profile: Profile): Boolean {
        if (ProfileStore.pendingFile(context, profile.slot).exists()) return false
        val intent = if (ProfileWeb.multiProfileSupported()) {
            Intent(context, MultiRefreshService::class.java)
                .putExtra(BaseRefreshService.EXTRA_SLOT, profile.slot)
        } else {
            Intent(context, slotServiceClass(profile.slot))
        }
        return try {
            ContextCompat.startForegroundService(context, intent)
            true
        } catch (e: Exception) {
            // Background-start restrictions can refuse this on some
            // devices/states; the on-open refresh covers the gap.
            false
        }
    }

    /** Refreshes every due profile (stale or never read, with a
     *  session). Used on app open and by the periodic worker. */
    fun refreshStale(context: Context) {
        if (!ProfileStore.autoRefreshEnabled(context)) return
        val now = System.currentTimeMillis()
        for (p in ProfileStore.loadProfiles(context)) {
            val u = ProfileStore.loadUsage(context, p.slot)
            val lastAttempt = maxOf(u.ts, u.failTs)
            val due = lastAttempt == 0L || now - lastAttempt > STALE_MS
            if (!due) continue
            val hasSession = u.loginState == 1 || ProfileWeb.hasSessionData(context, p.slot)
            if (!hasSession) continue
            refreshProfile(context, p)
        }
    }

    private fun slotServiceClass(slot: Int): Class<*> = when (slot) {
        0 -> Slot0RefreshService::class.java
        1 -> Slot1RefreshService::class.java
        2 -> Slot2RefreshService::class.java
        3 -> Slot3RefreshService::class.java
        4 -> Slot4RefreshService::class.java
        5 -> Slot5RefreshService::class.java
        6 -> Slot6RefreshService::class.java
        else -> Slot7RefreshService::class.java
    }

    /** SDK check kept for call sites that branch on foreground-service
     *  availability; startForegroundService is used unconditionally via
     *  ContextCompat, which handles pre-26 devices. */
    fun fgsSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
}
