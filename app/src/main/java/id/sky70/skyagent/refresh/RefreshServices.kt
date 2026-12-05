package id.sky70.skyagent.refresh

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.web.ProfileWeb

/**
 * Headless refresh hosts. Design (the simplest reliable one, chosen
 * for v0.1): a short-lived FOREGROUND service per refresh, so Android
 * 12+ background-start rules are satisfied whenever the app itself
 * initiates the refresh, and the process stays alive for the ~10-45 s
 * the reader needs.
 *
 *  - MULTI_PROFILE devices: [MultiRefreshService] in the main process;
 *    the slot arrives as an intent extra and the WebView profile does
 *    the isolation.
 *  - Fallback devices: one [BaseSlotRefreshService] subclass per slot,
 *    each in the slot's own :pN process, where the data-directory
 *    suffix set in onCreate (before any WebView exists) isolates it.
 */
abstract class BaseRefreshService : Service() {

    protected abstract fun slotFor(intent: Intent?): Int
    protected abstract val applyProfile: Boolean

    private var refresher: HeadlessRefresher? = null
    private var running = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        if (running) return START_NOT_STICKY
        val slot = slotFor(intent)
        val profile = ProfileStore.bySlot(this, slot)
        if (profile == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        val r = HeadlessRefresher(this, profile, applyProfile) {
            running = false
            stopSelf()
        }
        refresher = r
        r.start()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        refresher = null
        super.onDestroy()
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Penyegaran penggunaan", NotificationManager.IMPORTANCE_MIN)
            )
        }
        val notif: Notification = Notification.Builder(this, CHANNEL_ID)
            .setContentTitle("Sky Agent")
            .setContentText("Menyegarkan penggunaan…")
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    companion object {
        const val EXTRA_SLOT = "extra_slot"
        private const val CHANNEL_ID = "refresh"
        private const val NOTIF_ID = 42
    }
}

/** Main-process refresh service for MULTI_PROFILE devices. */
class MultiRefreshService : BaseRefreshService() {
    override val applyProfile: Boolean = true
    override fun slotFor(intent: Intent?): Int = intent?.getIntExtra(EXTRA_SLOT, -1) ?: -1
}

/** Fallback refresh service base: the suffix goes on in onCreate,
 *  before any WebView can exist in this fresh process. */
abstract class BaseSlotRefreshService : BaseRefreshService() {
    protected abstract val slot: Int
    override val applyProfile: Boolean = false
    override fun slotFor(intent: Intent?): Int = slot

    override fun onCreate() {
        super.onCreate()
        ProfileWeb.applyDataDirectorySuffix(slot)
    }
}

class Slot0RefreshService : BaseSlotRefreshService() { override val slot = 0 }
class Slot1RefreshService : BaseSlotRefreshService() { override val slot = 1 }
class Slot2RefreshService : BaseSlotRefreshService() { override val slot = 2 }
class Slot3RefreshService : BaseSlotRefreshService() { override val slot = 3 }
class Slot4RefreshService : BaseSlotRefreshService() { override val slot = 4 }
class Slot5RefreshService : BaseSlotRefreshService() { override val slot = 5 }
class Slot6RefreshService : BaseSlotRefreshService() { override val slot = 6 }
class Slot7RefreshService : BaseSlotRefreshService() { override val slot = 7 }
