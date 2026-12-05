package id.sky70.skyagent

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Process
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.refresh.RefreshScheduler

/** Application entry. Only the main process schedules background
 *  work — the :pN slot processes exist purely to host WebViews. */
class SkyAgentApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (isMainProcess() && ProfileStore.autoRefreshEnabled(this)) {
            RefreshScheduler.schedulePeriodic(this)
        }
    }

    private fun isMainProcess(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return getProcessName() == packageName
        }
        val am = getSystemService(ActivityManager::class.java) ?: return true
        val pid = Process.myPid()
        return am.runningAppProcesses?.firstOrNull { it.pid == pid }?.processName == packageName
    }
}
