package id.sky70.skyagent.refresh

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.DisplayMetrics
import android.view.View
import android.webkit.WebView
import id.sky70.skyagent.data.Profile
import id.sky70.skyagent.usage.UsageReader
import id.sky70.skyagent.web.ProfileWeb

/**
 * Runs one usage refresh with a fully offscreen WebView: created with
 * the caller's context, measured/laid out at display size so the page
 * gets a realistic viewport, never attached to any window. Used by the
 * refresh services and by the WorkManager worker (main process,
 * MULTI_PROFILE devices). The caller owns the lifecycle: [onDone]
 * fires exactly once, or the hard stop does.
 */
class HeadlessRefresher(
    private val context: Context,
    private val profile: Profile,
    private val applyProfile: Boolean,
    private val onDone: () -> Unit,
) {
    private var webView: WebView? = null
    private var reader: UsageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var done = false

    private val hardStop = Runnable { finish() }

    fun start() {
        val wv = ProfileWeb.createWebView(context, profile, applyProfile)
        webView = wv
        val dm: DisplayMetrics = context.resources.displayMetrics
        val w = maxOf(320, dm.widthPixels)
        val h = maxOf(320, dm.heightPixels)
        wv.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        wv.layout(0, 0, w, h)
        try { wv.onResume() } catch (e: Exception) {}
        try { wv.resumeTimers() } catch (e: Exception) {}
        val r = UsageReader(context, profile, wv) { finish() }
        reader = r
        handler.postDelayed(hardStop, HARD_STOP_MS)
        r.start()
    }

    private fun finish() {
        if (done) return
        done = true
        handler.removeCallbacks(hardStop)
        try { reader?.destroy() } catch (e: Exception) {}
        try { webView?.destroy() } catch (e: Exception) {}
        webView = null
        onDone()
    }

    companion object {
        private const val HARD_STOP_MS = 120_000L
    }
}
