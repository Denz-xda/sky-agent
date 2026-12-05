package id.sky70.skyagent.ui

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.sky70.skyagent.data.Profile
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.data.Usage
import id.sky70.skyagent.refresh.RefreshScheduler
import id.sky70.skyagent.ui.theme.SkyAgentTheme
import id.sky70.skyagent.web.ProfileWeb
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {

    private var profiles by mutableStateOf<List<Profile>>(emptyList())
    private var usages by mutableStateOf<Map<Int, Usage>>(emptyMap())
    private var refreshing by mutableStateOf<Set<Int>>(emptySet())
    private var autoRefresh by mutableStateOf(true)

    private val handler = Handler(Looper.getMainLooper())
    private val usageMtimes = HashMap<Int, Long>()
    private val poller = object : Runnable {
        override fun run() {
            tick()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        autoRefresh = ProfileStore.autoRefreshEnabled(this)
        reload()
        setContent {
            SkyAgentTheme {
                MainScreen()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        reload()
        // Auto-refresh on open: profiles whose data is stale (> 10 min)
        // refresh headlessly; the loading state shows on their cards.
        RefreshScheduler.refreshStale(this)
        handler.removeCallbacks(poller)
        handler.postDelayed(poller, 1000)
    }

    override fun onPause() {
        handler.removeCallbacks(poller)
        super.onPause()
    }

    private fun reload() {
        profiles = ProfileStore.loadProfiles(this)
        val map = HashMap<Int, Usage>()
        for (p in profiles) {
            map[p.slot] = ProfileStore.loadUsage(this, p.slot)
            usageMtimes[p.slot] = ProfileStore.usageFile(this, p.slot).lastModified()
        }
        usages = map
        refreshPending()
    }

    private fun tick() {
        var changed = false
        for (p in profiles) {
            val m = ProfileStore.usageFile(this, p.slot).lastModified()
            if (usageMtimes[p.slot] != m) {
                usageMtimes[p.slot] = m
                changed = true
            }
        }
        if (changed) {
            val map = HashMap<Int, Usage>()
            for (p in profiles) map[p.slot] = ProfileStore.loadUsage(this, p.slot)
            usages = map
        }
        refreshPending()
    }

    private fun refreshPending() {
        val now = System.currentTimeMillis()
        val set = HashSet<Int>()
        for (p in profiles) {
            val f = ProfileStore.pendingFile(this, p.slot)
            if (f.exists()) {
                // A stale marker (> 130 s) means the fetcher died; the
                // card must never spin forever.
                val started = try {
                    f.readText().trim().toLong()
                } catch (e: Exception) {
                    0L
                }
                if (started > 0 && now - started > 130_000) {
                    f.delete()
                } else {
                    set.add(p.slot)
                }
            }
        }
        refreshing = set
    }

    // ------------------------------------------------------------ actions

    private fun addProfile(name: String) {
        val slot = ProfileStore.freeSlot(profiles)
        if (slot < 0) {
            Toast.makeText(this, "Maksimal 8 profil", Toast.LENGTH_SHORT).show()
            return
        }
        val p = Profile(id = UUID.randomUUID().toString(), name = name, slot = slot)
        ProfileStore.saveProfiles(this, profiles + p)
        reload()
    }

    private fun renameProfile(p: Profile, newName: String) {
        ProfileStore.saveProfiles(this, profiles.map {
            if (it.id == p.id) it.copy(name = newName) else it
        })
        reload()
    }

    private fun deleteProfile(p: Profile) {
        ProfileStore.saveProfiles(this, profiles.filter { it.id != p.id })
        ProfileStore.deleteUsage(this, p.slot)
        ProfileWeb.wipeProfileData(this, p.slot)
        reload()
    }

    private fun openProfile(p: Profile) {
        val intent = if (ProfileWeb.multiProfileSupported()) {
            BrowserActivity.intent(this, p)
        } else {
            Intent(this, slotActivityClass(p.slot))
        }
        startActivity(intent)
    }

    private fun slotActivityClass(slot: Int): Class<*> = when (slot) {
        0 -> Slot0Activity::class.java
        1 -> Slot1Activity::class.java
        2 -> Slot2Activity::class.java
        3 -> Slot3Activity::class.java
        4 -> Slot4Activity::class.java
        5 -> Slot5Activity::class.java
        6 -> Slot6Activity::class.java
        else -> Slot7Activity::class.java
    }

    private fun updateAutoRefresh(enabled: Boolean) {
        autoRefresh = enabled
        ProfileStore.setAutoRefreshEnabled(this, enabled)
        if (enabled) {
            RefreshScheduler.schedulePeriodic(this)
            RefreshScheduler.refreshStale(this)
        } else {
            RefreshScheduler.cancelPeriodic(this)
        }
    }

    // ------------------------------------------------------------ UI

    @Composable
    private fun MainScreen() {
        var showAdd by remember { mutableStateOf(false) }
        var renameTarget by remember { mutableStateOf<Profile?>(null) }
        var deleteTarget by remember { mutableStateOf<Profile?>(null) }
        var query by remember { mutableStateOf("") }
        val visible = if (query.isBlank()) profiles
            else profiles.filter { it.name.contains(query.trim(), ignoreCase = true) }

        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize()) {
                Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp)) {
                    Text("Sky Agent", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Manajer Multi-Akun Muse",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        placeholder = { Text("Cari profil…") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Refresh otomatis", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Penggunaan diperbarui sendiri, tanpa ketuk Segarkan",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = autoRefresh, onCheckedChange = { updateAutoRefresh(it) })
                    }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visible, key = { it.id }) { p ->
                        ProfileCard(
                            profile = p,
                            usage = usages[p.slot] ?: Usage(),
                            isRefreshing = refreshing.contains(p.slot),
                            onOpen = { openProfile(p) },
                            onRefresh = {
                                if (RefreshScheduler.refreshProfile(this@MainActivity, p)) {
                                    refreshing = refreshing + p.slot
                                }
                            },
                            onRename = { renameTarget = p },
                            onDelete = { deleteTarget = p }
                        )
                    }
                    item { Spacer(Modifier.height(4.dp)) }
                }
                Button(
                    onClick = { showAdd = true },
                    modifier = Modifier.fillMaxWidth().padding(16.dp)
                ) {
                    Text("+ Tambah Profil")
                }
            }
        }

        if (showAdd) {
            NameDialog(
                title = "Tambah akun Muse",
                initial = "",
                confirmLabel = "Tambah",
                onConfirm = { name ->
                    showAdd = false
                    if (name.isNotBlank()) addProfile(name.trim())
                },
                onDismiss = { showAdd = false }
            )
        }
        renameTarget?.let { p ->
            NameDialog(
                title = "Ganti nama profil",
                initial = p.name,
                confirmLabel = "Simpan",
                onConfirm = { name ->
                    renameTarget = null
                    if (name.isNotBlank()) renameProfile(p, name.trim())
                },
                onDismiss = { renameTarget = null }
            )
        }
        deleteTarget?.let { p ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("Hapus profil") },
                text = { Text("Hapus profil \"${p.name}\"? Sesi login dan data penggunaannya di perangkat ini ikut terhapus.") },
                confirmButton = {
                    TextButton(onClick = {
                        deleteTarget = null
                        deleteProfile(p)
                    }) { Text("Hapus") }
                },
                dismissButton = {
                    TextButton(onClick = { deleteTarget = null }) { Text("Batal") }
                }
            )
        }
    }

    @Composable
    private fun NameDialog(
        title: String,
        initial: String,
        confirmLabel: String,
        onConfirm: (String) -> Unit,
        onDismiss: () -> Unit,
    ) {
        var text by remember { mutableStateOf(initial) }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(title) },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text("Nama profil") },
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = { onConfirm(text) }) { Text(confirmLabel) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Batal") }
            }
        )
    }

    @Composable
    private fun ProfileCard(
        profile: Profile,
        usage: Usage,
        isRefreshing: Boolean,
        onOpen: () -> Unit,
        onRefresh: () -> Unit,
        onRename: () -> Unit,
        onDelete: () -> Unit,
    ) {
        var menuOpen by remember { mutableStateOf(false) }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier.size(48.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = profile.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?",
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier.size(9.dp).clip(CircleShape).background(
                                    when (usage.loginState) {
                                        1 -> MaterialTheme.colorScheme.primary
                                        2 -> MaterialTheme.colorScheme.error
                                        else -> MaterialTheme.colorScheme.outline
                                    }
                                )
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = profile.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(
                            modifier = Modifier.padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (usage.plan != null) {
                                AssistChip(onClick = {}, label = { Text(usage.plan!!) })
                            }
                            AssistChip(
                                onClick = {},
                                label = {
                                    Text(
                                        when (usage.loginState) {
                                            1 -> "Sudah login"
                                            2 -> "Belum login"
                                            else -> "Belum diketahui"
                                        }
                                    )
                                }
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Text("⋮", fontSize = 20.sp)
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Ganti Nama") },
                                onClick = { menuOpen = false; onRename() }
                            )
                            DropdownMenuItem(
                                text = { Text("Segarkan Penggunaan") },
                                onClick = { menuOpen = false; onRefresh() }
                            )
                            DropdownMenuItem(
                                text = { Text("Hapus Profil") },
                                onClick = { menuOpen = false; onDelete() }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(Modifier.weight(1f))
                    Button(onClick = onOpen) { Text("Buka") }
                }

                HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                if (isRefreshing) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text("Memuat...", style = MaterialTheme.typography.bodyMedium)
                    }
                } else if (usage.state == "waitlist") {
                    AssistChip(onClick = {}, label = { Text("Dalam daftar tunggu") })
                } else {
                    UsageRows(usage)
                }

                if (usage.ts > 0) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Diperbarui " + updatedLabel(usage.ts),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (usage.failTs > usage.ts) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (usage.ts == 0L)
                            "Belum terbaca — kirim log Download/sky-agent-log.txt"
                        else
                            "Refresh terakhir gagal — data di atas data terakhir yang terbaca",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }

    @Composable
    private fun UsageRows(usage: Usage) {
        Column {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text("Batas mingguan — digunakan", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(
                    when {
                        usage.weeklyPct == -2 -> "Tanpa batas"
                        usage.weeklyPct >= 0 -> usage.weeklyPct.toString() + "%"
                        else -> "—"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (usage.weeklyPct >= 0) {
                LinearProgressIndicator(
                    progress = { usage.weeklyPct / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
            }
            Text(
                text = "Reset " + (usage.resetText ?: "—"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                Text("Token tambahan — digunakan", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(
                    if (usage.extraPct >= 0) usage.extraPct.toString() + "%" else "—",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (usage.extraPct >= 0) {
                LinearProgressIndicator(
                    progress = { usage.extraPct / 100f },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
            }
            Text(
                text = if (usage.extraLeft != null)
                    "Sisa " + usage.extraLeft + " token · Tidak pernah kedaluwarsa"
                else "—",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }

    private fun updatedLabel(ts: Long): String {
        val then = Calendar.getInstance().apply { timeInMillis = ts }
        val now = Calendar.getInstance()
        val sameDay = then.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
            then.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR)
        return if (sameDay) {
            SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))
        } else {
            val months = arrayOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
            then.get(Calendar.DAY_OF_MONTH).toString() + " " + months[then.get(Calendar.MONTH)] +
                ", " + SimpleDateFormat("HH:mm", Locale.US).format(Date(ts))
        }
    }
}
