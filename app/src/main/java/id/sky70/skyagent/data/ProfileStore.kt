package id.sky70.skyagent.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Profile + usage storage as plain JSON files in filesDir, so the main
 * process and the per-slot browser/refresh processes can share them
 * without IPC (the architecture Mampir proved):
 *   profiles.json       — written by the main process only
 *   usage_<slot>.json   — written by whichever process refreshed that slot
 *   usage_<slot>.pending — refresh-in-flight marker (start time inside)
 *   settings.json       — app settings (auto-refresh toggle)
 *   sub_action_id.txt   — the self-healed fetchSubscriptionAction ID,
 *                         shared app-wide across profiles
 */
object ProfileStore {
    const val MAX_SLOTS = 8
    private const val ACTION_ID_FILE = "sub_action_id.txt"

    // ---------- files ----------

    private fun read(file: File): String? = try {
        if (file.exists()) file.readText(Charsets.UTF_8) else null
    } catch (e: Exception) {
        null
    }

    private fun write(file: File, text: String) {
        try {
            file.writeText(text, Charsets.UTF_8)
        } catch (e: Exception) {
            // Storage failures must never crash a background refresh.
        }
    }

    fun profilesFile(c: Context) = File(c.filesDir, "profiles.json")
    fun usageFile(c: Context, slot: Int) = File(c.filesDir, "usage_$slot.json")
    fun pendingFile(c: Context, slot: Int) = File(c.filesDir, "usage_$slot.pending")
    private fun settingsFile(c: Context) = File(c.filesDir, "settings.json")

    // ---------- profiles ----------

    fun loadProfiles(c: Context): List<Profile> {
        val out = ArrayList<Profile>()
        val s = read(profilesFile(c)) ?: return out
        try {
            val arr = JSONArray(s)
            for ( i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val p = Profile(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    slot = o.optInt("slot", -1),
                )
                if (p.slot in 0 until MAX_SLOTS && p.name.isNotEmpty()) out.add(p)
            }
        } catch (e: Exception) {
            // Corrupt file → empty list; the user re-adds profiles.
        }
        return out
    }

    fun saveProfiles(c: Context, profiles: List<Profile>) {
        val arr = JSONArray()
        for (p in profiles) {
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            o.put("slot", p.slot)
            arr.put(o)
        }
        write(profilesFile(c), arr.toString())
    }

    fun bySlot(c: Context, slot: Int): Profile? =
        loadProfiles(c).firstOrNull { it.slot == slot }

    fun freeSlot(profiles: List<Profile>): Int {
        val used = BooleanArray(MAX_SLOTS)
        for (p in profiles) if (p.slot in 0 until MAX_SLOTS) used[p.slot] = true
        for (i in 0 until MAX_SLOTS) if (!used[i]) return i
        return -1
    }

    // ---------- usage ----------

    fun loadUsage(c: Context, slot: Int): Usage {
        val u = Usage()
        val s = read(usageFile(c, slot)) ?: return u
        try {
            val o = JSONObject(s)
            u.ts = o.optLong("ts", 0)
            u.loginState = o.optInt("loginState", 0)
            u.state = if (o.has("state") && !o.isNull("state")) o.getString("state") else null
            u.plan = if (o.has("plan") && !o.isNull("plan")) o.getString("plan") else null
            u.weeklyPct = o.optInt("weeklyPct", -1)
            u.resetText = if (o.has("resetText") && !o.isNull("resetText")) o.getString("resetText") else null
            u.extraPct = o.optInt("extraPct", -1)
            u.extraLeft = if (o.has("extraLeft") && !o.isNull("extraLeft")) o.getString("extraLeft") else null
            u.failTs = o.optLong("failTs", 0)
        } catch (e: Exception) {
            // Keep defaults.
        }
        return u
    }

    fun saveUsage(c: Context, slot: Int, u: Usage) {
        val o = JSONObject()
        o.put("ts", u.ts)
        o.put("loginState", u.loginState)
        o.put("state", u.state ?: JSONObject.NULL)
        o.put("plan", u.plan ?: JSONObject.NULL)
        o.put("weeklyPct", u.weeklyPct)
        o.put("resetText", u.resetText ?: JSONObject.NULL)
        o.put("extraPct", u.extraPct)
        o.put("extraLeft", u.extraLeft ?: JSONObject.NULL)
        o.put("failTs", u.failTs)
        write(usageFile(c, slot), o.toString())
    }

    fun deleteUsage(c: Context, slot: Int) {
        try { usageFile(c, slot).delete() } catch (e: Exception) {}
        try { pendingFile(c, slot).delete() } catch (e: Exception) {}
    }

    // ---------- settings ----------

    fun autoRefreshEnabled(c: Context): Boolean {
        val s = read(settingsFile(c)) ?: return true // default ON
        return try {
            JSONObject(s).optBoolean("autoRefresh", true)
        } catch (e: Exception) {
            true
        }
    }

    fun setAutoRefreshEnabled(c: Context, enabled: Boolean) {
        val o = JSONObject()
        o.put("autoRefresh", enabled)
        write(settingsFile(c), o.toString())
    }

    // ---------- persisted server-action ID ----------

    fun loadActionId(c: Context): String? {
        val id = read(File(c.filesDir, ACTION_ID_FILE))?.trim().orEmpty()
        return if (id.length >= 32) id else null
    }

    fun saveActionId(c: Context, id: String) {
        write(File(c.filesDir, ACTION_ID_FILE), id)
    }
}
