package id.sky70.skyagent.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import id.sky70.skyagent.data.Profile
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.ui.theme.SkyAgentTheme
import id.sky70.skyagent.web.ProfileWeb

/** Full-screen profile browser for MULTI_PROFILE devices (main
 *  process; the named WebView profile isolates the session). */
class BrowserActivity : ComponentActivity() {

    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val profileId = intent.getStringExtra(EXTRA_PROFILE_ID)
        val profile = ProfileStore.loadProfiles(this).firstOrNull { it.id == profileId }
        if (profile == null) {
            finish()
            return
        }
        val wv = ProfileWeb.createWebView(this, profile, applyProfile = true)
        webView = wv
        setContent {
            SkyAgentTheme {
                BrowserScreen(profileName = profile.name, webView = wv, onClose = { finish() })
            }
        }
    }

    override fun onDestroy() {
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_PROFILE_ID = "profile_id"

        fun intent(context: Context, profile: Profile): Intent =
            Intent(context, BrowserActivity::class.java).putExtra(EXTRA_PROFILE_ID, profile.id)
    }
}
