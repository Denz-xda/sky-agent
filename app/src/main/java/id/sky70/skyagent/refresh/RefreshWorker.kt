package id.sky70.skyagent.refresh

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.work.Worker
import androidx.work.WorkerParameters
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.web.ProfileWeb
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Periodic (~1 h) background refresh.
 *
 * On MULTI_PROFILE devices the worker does the headless refresh
 * itself: WorkManager runs it in the main process, so it can create
 * offscreen WebViews on the main looper and wait for them, one
 * profile at a time.
 *
 * On fallback devices the per-slot sessions live in other processes,
 * so the worker starts the slot foreground services instead (subject
 * to the platform's background-start rules; the on-open refresh is
 * the reliable path there — the same caveat Mampir documented).
 */
class RefreshWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val ctx = applicationContext
        if (!ProfileStore.autoRefreshEnabled(ctx)) return Result.success()
        val now = System.currentTimeMillis()
        val due = ProfileStore.loadProfiles(ctx).filter { p ->
            val u = ProfileStore.loadUsage(ctx, p.slot)
            val lastAttempt = maxOf(u.ts, u.failTs)
            (lastAttempt == 0L || now - lastAttempt > RefreshScheduler.STALE_MS) &&
                (u.loginState == 1 || ProfileWeb.hasSessionData(ctx, p.slot)) &&
                !ProfileStore.pendingFile(ctx, p.slot).exists()
        }
        if (due.isEmpty()) return Result.success()

        if (!ProfileWeb.multiProfileSupported()) {
            for (p in due) RefreshScheduler.refreshProfile(ctx, p)
            return Result.success()
        }

        // MULTI_PROFILE: refresh sequentially in-process.
        for (p in due) {
            val latch = CountDownLatch(1)
            Handler(Looper.getMainLooper()).post {
                try {
                    HeadlessRefresher(ctx, p, applyProfile = true) { latch.countDown() }.start()
                } catch (e: Exception) {
                    latch.countDown()
                }
            }
            try {
                latch.await(115, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
                return Result.retry()
            }
        }
        return Result.success()
    }
}
