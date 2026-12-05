package id.sky70.skyagent.ui

import android.os.Bundle
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.ui.theme.SkyAgentTheme
import id.sky70.skyagent.web.ProfileWeb

/**
 * Fallback profile browsers (WebView without MULTI_PROFILE): one
 * activity per slot, each declared in its own :pN process. The
 * data-directory suffix is applied first thing in onCreate — before
 * any WebView can exist in this process — which is what gives the
 * profile its own cookie/data store.
 */
abstract class BaseSlotActivity : ComponentActivity() {

    protected abstract val slot: Int

    private var webView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        ProfileWeb.applyDataDirectorySuffix(slot)
        super.onCreate(savedInstanceState)
        val profile = ProfileStore.bySlot(this, slot)
        if (profile == null) {
            finish()
            return
        }
        val wv = ProfileWeb.createWebView(this, profile, applyProfile = false)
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
}

class Slot0Activity : BaseSlotActivity() { override val slot = 0 }
class Slot1Activity : BaseSlotActivity() { override val slot = 1 }
class Slot2Activity : BaseSlotActivity() { override val slot = 2 }
class Slot3Activity : BaseSlotActivity() { override val slot = 3 }
class Slot4Activity : BaseSlotActivity() { override val slot = 4 }
class Slot5Activity : BaseSlotActivity() { override val slot = 5 }
class Slot6Activity : BaseSlotActivity() { override val slot = 6 }
class Slot7Activity : BaseSlotActivity() { override val slot = 7 }
