package id.sky70.skyagent.web

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.webkit.WebView
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import id.sky70.skyagent.data.Profile
import java.io.File

/**
 * Per-profile WebView session isolation, two mechanisms:
 *
 *  PREFERRED — AndroidX WebKit MULTI_PROFILE (WebViewFeature): every
 *  profile gets its own named WebView profile ("skyagent_<slot>") with
 *  fully separate cookies/storage, all inside the main process.
 *
 *  FALLBACK — the Mampir architecture: the profile's browser activity
 *  and refresh service live in a dedicated process (:p<slot>) that
 *  calls WebView.setDataDirectorySuffix("skyagent_slot_<slot>") before
 *  any WebView exists there. [createWebView] must then be called with
 *  applyProfile=false (the process data directory already isolates).
 *
 * Which mechanism a device uses is decided once, by feature support.
 */
object ProfileWeb {
    const val HOME = "https://muse.ai/"

    fun multiProfileSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    fun profileName(slot: Int): String = "skyagent_$slot"

    fun dataDirSuffix(slot: Int): String = "skyagent_slot_$slot"

    /** Must be called in a fresh :pN process before any WebView. */
    fun applyDataDirectorySuffix(slot: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                WebView.setDataDirectorySuffix(dataDirSuffix(slot))
            } catch (e: Exception) {
                // Already set in this process — nothing more to do.
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun createWebView(context: Context, profile: Profile, applyProfile: Boolean): WebView {
        val wv = WebView(context)
        if (applyProfile && multiProfileSupported()) {
            try {
                WebViewCompat.setProfile(wv, profileName(profile.slot))
            } catch (e: Exception) {
                // If the WebView refuses the profile, the default profile
                // is used; isolation then degrades, never crashes.
            }
        }
        setup(wv)
        return wv
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun setup(wv: WebView) {
        val s = wv.settings
        s.javaScriptEnabled = true
        s.domStorageEnabled = true
        s.databaseEnabled = true
        s.loadWithOverviewMode = true
        s.useWideViewPort = true
        s.setSupportMultipleWindows(false)
        s.mediaPlaybackRequiresUserGesture = false
    }

    /** Best-effort wipe of a deleted profile's WebView data. */
    fun wipeProfileData(context: Context, slot: Int) {
        if (multiProfileSupported()) {
            try {
                ProfileStore.getInstance().deleteProfile(profileName(slot))
            } catch (t: Throwable) {
                // Profile store unavailable — fall through to dir wipe.
            }
        }
        // Fallback data directory lives at dataDir/app_webview_<suffix>.
        try {
            val dir = File(context.dataDir, "app_webview_" + dataDirSuffix(slot))
            if (dir.exists()) dir.deleteRecursively()
        } catch (e: Exception) {
            // Best effort only; the slot is already unassigned.
        }
    }

    /** Whether this profile plausibly holds a browser session already
     *  (used to skip never-opened profiles in auto-refresh). */
    fun hasSessionData(context: Context, slot: Int): Boolean {
        if (multiProfileSupported()) {
            try {
                if (ProfileStore.getInstance().getAllProfileNames().contains(profileName(slot))) {
                    return true
                }
            } catch (t: Throwable) {
                // fall through
            }
        }
        return try {
            File(context.dataDir, "app_webview_" + dataDirSuffix(slot)).exists()
        } catch (e: Exception) {
            false
        }
    }
}
