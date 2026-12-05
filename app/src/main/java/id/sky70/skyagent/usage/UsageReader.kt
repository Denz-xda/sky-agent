package id.sky70.skyagent.usage

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.webkit.WebViewClient
import id.sky70.skyagent.data.Profile
import id.sky70.skyagent.data.ProfileStore
import id.sky70.skyagent.data.Usage
import id.sky70.skyagent.util.AppLog
import id.sky70.skyagent.web.ProfileWeb
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reads one profile's muse.ai usage through the profile's own WebView
 * session — the server-action technique proven by the 叠号 study and
 * Mampir v0.11/v0.12:
 *
 *   1. POST /api/auth/check {} validates the session.
 *   2. POST / with header Next-Action: <fetchSubscriptionAction id>,
 *      Accept: text/x-component, body [{"includeAgreement":true}]
 *      returns an RSC stream carrying the subscription object.
 *   3. The action ID is a per-deploy hash: a known default ships in
 *      code; on a no-subscription answer the reader re-discovers the
 *      current ID from the site's own JS chunks (up to 40), persists
 *      it app-wide and retries ONCE.
 *
 * Classification rules (Mampir v0.12, mandatory):
 *   - 401 from the auth check is the ONLY conclusive "not logged in".
 *     A 403 means the session exists but ACCESS is denied — the
 *     runner proceeds regardless.
 *   - Waitlist is concluded ONLY from the profile landing on the
 *     /access page (that page's own heading corroborates). Page or
 *     chat text is NEVER evidence.
 *   - There is deliberately NO DOM menu-driving fallback in Sky
 *     Agent: when the action path fails, the card shows an honest
 *     "Belum terbaca" state and the full diagnosis lands in
 *     Download/sky-agent-log.txt.
 */
class UsageReader(
    private val context: Context,
    private val profile: Profile,
    private val webView: WebView,
    private val onDone: () -> Unit,
) {
    companion object {
        private const val DEFAULT_ACTION_ID = "40e0249eeae158685b6a8d0c3b203f53dd4f2c7d63"
        private const val PROBE_POLLS = 40          // ~20 s for the shell
        private const val ACTION_POLLS = 90         // ~45 s for the runner
        private const val POLL_MS = 500L
        private val MONTHS_ID = arrayOf(
            "Jan", "Feb", "Mar", "Apr", "Mei", "Jun",
            "Jul", "Agu", "Sep", "Okt", "Nov", "Des"
        )
        private val PCT = Regex("""(\d+(?:[.,]\d+)?)\s*%""")
    }

    private val handler = Handler(Looper.getMainLooper())
    private var finished = false
    private var startedAt = 0L

    private var actionId: String = DEFAULT_ACTION_ID
    private var actionIdSource: String = "default"
    private var waitlistSeen = false
    private var loadRetries = 0

    private val logBuf = StringBuilder()

    // ------------------------------------------------------------ log

    private fun logLine(s: String) {
        logBuf.append(s).append('\n')
    }

    private fun flushLog(resultLine: String) {
        val ts = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val secs = (System.currentTimeMillis() - startedAt) / 1000
        val rec = StringBuilder()
        rec.append("=== Refresh penggunaan ").append(ts)
            .append(" — profil \"").append(profile.name)
            .append("\" (slot ").append(profile.slot).append(") ===\n")
        rec.append(logBuf)
        rec.append("Hasil: ").append(resultLine).append(" (").append(secs).append(" dtk)\n")
        rec.append("url terakhir: ").append(webView.url ?: "-").append("\n---\n")
        AppLog.append(context, rec.toString())
    }

    // ------------------------------------------------------------ flow

    fun start() {
        startedAt = System.currentTimeMillis()
        ProfileStore.loadActionId(context)?.let {
            actionId = it
            actionIdSource = "cache"
        }
        // Pending marker: drives the card's loading state in the UI.
        try {
            ProfileStore.pendingFile(context, profile.slot)
                .writeText(startedAt.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            // Non-fatal.
        }
        logLine("Reader Sky Agent v0.1: server-action fetchSubscriptionAction")
        webView.webViewClient = object : WebViewClient() {}
        webView.loadUrl(ProfileWeb.HOME)
        handler.postDelayed({ probe(0) }, 800)
    }

    fun destroy() {
        finished = true
        handler.removeCallbacksAndMessages(null)
    }

    /** Waits for any muse.ai page to be usable as a fetch context and
     *  latches the (hard-scoped) waitlist evidence on the way. */
    private fun probe(poll: Int) {
        if (finished) return
        webView.evaluateJavascript(PROBE_JS) { raw ->
            if (finished) return@evaluateJavascript
            val json = unquoteJs(raw)
            var url = ""
            var bodyLen = 0
            if (json != null) {
                try {
                    val o = JSONObject(json)
                    url = o.optString("url", "")
                    bodyLen = o.optInt("len", 0)
                } catch (e: Exception) {
                    // Keep defaults; keep polling.
                }
            }
            val urlLower = url.lowercase(Locale.US)
            if (urlLower.startsWith("chrome-error")) {
                if (loadRetries < 2) {
                    loadRetries++
                    logLine("  halaman error jaringan — muat ulang ($loadRetries)")
                    webView.loadUrl(ProfileWeb.HOME)
                    handler.postDelayed({ probe(0) }, 1200)
                } else {
                    fail("GAGAL BACA", "  jaringan gagal terus-menerus (chrome-error)")
                }
                return@evaluateJavascript
            }
            // Waitlist evidence — ONLY the /access landing (v0.12 scope).
            if (urlLower.contains("/access")) waitlistSeen = true

            val onOrigin = urlLower.startsWith("https://muse.ai")
            if (onOrigin && bodyLen > 120) {
                logLine("  halaman siap: $url — coba server-action")
                runAction()
                return@evaluateJavascript
            }
            if (poll >= PROBE_POLLS) {
                if (onOrigin) {
                    // The action only needs the origin's page context;
                    // proceed even if the shell looks thin.
                    logLine("  shell tipis setelah $poll poll — server-action tetap dicoba")
                    runAction()
                } else {
                    fail("GAGAL BACA", "  halaman muse.ai tidak termuat ($poll poll)")
                }
                return@evaluateJavascript
            }
            handler.postDelayed({ probe(poll + 1) }, POLL_MS)
        }
    }

    private fun runAction() {
        logLine("  server-action: POST fetchSubscriptionAction, id " +
            first8(actionId) + "… (" + actionIdSource + ")")
        webView.evaluateJavascript(actionStartJs(actionId, actionIdSource), null)
        handler.postDelayed({ pollAction(0) }, POLL_MS)
    }

    private fun pollAction(poll: Int) {
        if (finished) return
        webView.evaluateJavascript(ACTION_POLL_JS) { raw ->
            if (finished) return@evaluateJavascript
            val json = unquoteJs(raw)
            if (json == null || json == "none") {
                if (poll > 6) {
                    fail("GAGAL BACA", "  server-action: konteks halaman hilang di tengah jalan")
                } else if (poll >= ACTION_POLLS) {
                    fail("GAGAL BACA", "  server-action: timeout")
                } else {
                    handler.postDelayed({ pollAction(poll + 1) }, POLL_MS)
                }
                return@evaluateJavascript
            }
            val r = try {
                JSONObject(json)
            } catch (e: Exception) {
                handler.postDelayed({ pollAction(poll + 1) }, POLL_MS)
                return@evaluateJavascript
            }
            val status = r.optString("status", "")
            if (status == "run" || status.isEmpty()) {
                if (poll >= ACTION_POLLS) {
                    fail("GAGAL BACA", "  server-action: tidak ada hasil setelah $poll poll")
                } else {
                    handler.postDelayed({ pollAction(poll + 1) }, POLL_MS)
                }
                return@evaluateJavascript
            }
            onActionResult(r, status)
        }
    }

    private fun onActionResult(r: JSONObject, status: String) {
        // A freshly discovered ID is persisted app-wide whenever the
        // script found one, even if the retry then failed.
        val discovered = r.optString("discoveredId", "")
        if (discovered.isNotEmpty() && discovered != actionId) {
            ProfileStore.saveActionId(context, discovered)
            logLine("  server-action: action id baru " + first8(discovered) + "… ditemukan & disimpan")
        }
        val authNote = r.optString("authNote", "")
        if (authNote.isNotEmpty()) {
            logLine("  server-action: auth check http " + r.optInt("authHttp", 0) +
                " (" + authNote + ") — bukan kesimpulan; action tetap dicoba")
        }
        when (status) {
            "ok" -> {
                val u = mapActionResult(r)
                if (u == null) {
                    fail("GAGAL BACA", "  server-action: jawaban ada tapi tidak terpetakan")
                    return
                }
                logLine("  server-action OK — plan=" + u.plan +
                    ", mingguan=" + (if (u.weeklyPct == -2) "Tanpa batas" else u.weeklyPct.toString() + "%") +
                    ", reset=" + u.resetText +
                    ", token tambahan=" + u.extraPct + "%, sisa=" + u.extraLeft +
                    " (id " + first8(r.optString("idUsed", actionId)) + "…, " +
                    r.optString("idSource", actionIdSource) + ")")
                val snippet = r.optString("snippet", "")
                if (snippet.isNotEmpty()) logLine("  cuplikan subscription: " + snippet.replace('\n', ' '))
                val prev = ProfileStore.loadUsage(context, profile.slot)
                u.loginState = 1
                u.state = null
                u.ts = System.currentTimeMillis()
                u.failTs = prev.failTs
                ProfileStore.saveUsage(context, profile.slot, u)
                finish("BERHASIL via=server-action")
            }
            "authfail" -> {
                // The runner reports authfail ONLY for a 401 — the one
                // conclusive "no session" answer (v0.12).
                logLine("  server-action: auth check 401 — sesi tidak valid")
                val prev = ProfileStore.loadUsage(context, profile.slot)
                prev.loginState = 2
                ProfileStore.saveUsage(context, profile.slot, prev)
                finish("BELUM LOGIN")
            }
            "nosub" -> {
                // Full diagnosis, exactly so a stale-ID error digest is
                // distinguishable from an empty payload.
                var actHttp = r.optInt("actHttp", 0)
                if (actHttp == 0) actHttp = r.optInt("http", 0)
                val actBody = r.optString("actBody", "").replace('\n', ' ')
                logLine("  server-action: tidak ada subscription — action http " + actHttp +
                    (if (actBody.isNotEmpty()) ", isi awal: $actBody" else ", isi kosong"))
                val retryHttp = r.optInt("retryHttp", 0)
                logLine("  server-action: discovery — " + r.optInt("discChunks", 0) +
                    " chunk kandidat, " + r.optInt("discFetched", 0) + " diunduh, id " +
                    (if (discovered.isNotEmpty()) "ketemu " + first8(discovered) + "…" else "tidak ketemu") +
                    (if (retryHttp > 0) ", retry http $retryHttp" else ", retry tidak jalan"))
                if (waitlistSeen) {
                    logLine("  server-action: tidak ada subscription + bukti daftar tunggu (dari /access)")
                    logLine("  akun dalam daftar tunggu — belum ada seksi Penggunaan")
                    val prev = ProfileStore.loadUsage(context, profile.slot)
                    prev.state = "waitlist"
                    prev.loginState = 1
                    prev.ts = System.currentTimeMillis()
                    ProfileStore.saveUsage(context, profile.slot, prev)
                    finish("DAFTAR TUNGGU")
                } else {
                    fail("GAGAL BACA", "  server-action: tetap tanpa subscription")
                }
            }
            else -> {
                fail("GAGAL BACA", "  server-action gagal (" + status +
                    (if (r.optInt("http", 0) > 0) ", http " + r.optInt("http", 0) else "") + ")")
            }
        }
    }

    // ------------------------------------------------------------ outcomes

    private fun fail(result: String, logMsg: String) {
        if (logMsg.isNotEmpty()) logLine(logMsg)
        val prev = ProfileStore.loadUsage(context, profile.slot)
        prev.failTs = System.currentTimeMillis()
        ProfileStore.saveUsage(context, profile.slot, prev)
        finish(result)
    }

    private fun finish(resultLine: String) {
        if (finished) return
        finished = true
        try {
            ProfileStore.pendingFile(context, profile.slot).delete()
        } catch (e: Exception) {
            // Non-fatal.
        }
        flushLog(resultLine)
        handler.removeCallbacksAndMessages(null)
        onDone()
    }

    // ------------------------------------------------------------ mapping

    /** Maps the runner's extracted subscription fields onto the card
     *  model — the exact mapping Mampir v0.11 uses. */
    private fun mapActionResult(r: JSONObject): Usage? {
        val s = r.optJSONObject("sub") ?: return null
        val p = Usage()
        val subType = s.optString("subscriptionType", "")
        val tierName = s.optString("tierName", "")
        when {
            subType.equals("FREE", ignoreCase = true) -> p.plan = "Gratis"
            tierName.isNotEmpty() -> p.plan = tierName
            subType.equals("PAID", ignoreCase = true) -> p.plan = "Berbayar"
            subType.equals("COMPLIMENTARY", ignoreCase = true) -> p.plan = "Hadiah"
        }
        val state = s.optString("state", "")
        val qStatus = s.optString("quotaStatus", "")
        if (state.equals("UNLIMITED", ignoreCase = true)) {
            p.weeklyPct = -2
        } else if (s.has("percentUsed") && !s.isNull("percentUsed")) {
            val pv = s.optDouble("percentUsed", -1.0)
            if (pv >= 0) p.weeklyPct = max(0, min(100, pv.roundToInt()))
        }
        if (p.weeklyPct < 0 && qStatus.equals("DEPLETED", ignoreCase = true)) {
            p.weeklyPct = 100
        }
        if (s.has("resetsAt") && !s.isNull("resetsAt")) {
            p.resetText = resetLabelFromEpoch(s.optDouble("resetsAt", 0.0))
        }
        val hasBal = s.has("topupBalance") && !s.isNull("topupBalance")
        val hasTot = s.has("topupTotal") && !s.isNull("topupTotal")
        if (hasBal && hasTot) {
            val bal = s.optDouble("topupBalance", 0.0)
            val tot = s.optDouble("topupTotal", 0.0)
            if (tot > 0) {
                p.extraPct = max(0, min(100, ((tot - bal) / tot * 100.0).roundToInt()))
            }
            p.extraLeft = formatTokenAmount(bal)
        } else if (hasBal) {
            p.extraLeft = formatTokenAmount(s.optDouble("topupBalance", 0.0))
        }
        // The site's own pre-rendered topup label wins for the % — it is
        // what the real panel shows.
        val topupLabel = s.optString("topupRowValueLabel", "")
        if (topupLabel.isNotEmpty()) {
            val m = PCT.find(topupLabel)
            if (m != null) {
                val v = m.groupValues[1].replace(',', '.').toDoubleOrNull()
                if (v != null) p.extraPct = max(0, min(100, v.roundToInt()))
            }
        }
        val found = p.weeklyPct >= 0 || p.weeklyPct == -2 || p.extraPct >= 0 || p.resetText != null
        return if (found) p else null
    }

    private fun resetLabelFromEpoch(raw: Double): String? {
        if (raw <= 1_000_000_000.0) return null
        val secs = if (raw > 100_000_000_000.0) (raw / 1000.0).roundToInt().toLong() else raw.roundToInt().toLong()
        val cal = Calendar.getInstance()
        cal.timeInMillis = secs * 1000L
        return cal.get(Calendar.DAY_OF_MONTH).toString() + " " + MONTHS_ID[cal.get(Calendar.MONTH)]
    }

    /** 9900000 → "9,9 M"; 30 → "30" (the card appends " token"). */
    private fun formatTokenAmount(v: Double): String? {
        if (v < 0) return null
        return when {
            v >= 1_000_000_000.0 -> trimAmount(v / 1_000_000_000.0) + " B"
            v >= 1_000_000.0 -> trimAmount(v / 1_000_000.0) + " M"
            v >= 1_000.0 -> trimAmount(v / 1_000.0) + " K"
            else -> v.roundToInt().toString()
        }
    }

    private fun trimAmount(v: Double): String {
        var s = String.format(Locale.US, "%.1f", v)
        if (s.endsWith(".0")) s = s.substring(0, s.length - 2)
        return s.replace('.', ',')
    }

    private fun first8(id: String?): String {
        if (id == null) return "?"
        return if (id.length > 8) id.substring(0, 8) else id
    }

    private fun unquoteJs(raw: String?): String? {
        if (raw == null) return null
        return try {
            JSONArray("[$raw]").getString(0)
        } catch (e: Exception) {
            null
        }
    }

    // ------------------------------------------------------------ JS

    private val PROBE_JS = """
            (function(){try{return JSON.stringify({
              url: location.href,
              len: (document.body ? document.body.innerText.length : 0)
            });}catch(e){return '{"url":"","len":0}';}})()
        """.trimIndent()

        private val ACTION_POLL_JS = """
            (function(){var r=window.__skyAgentSa;if(!r)return 'none';
            try{return JSON.stringify(r);}catch(e){return 'none';}})()
        """.trimIndent()

        /**
         * The server-action runner — a faithful port of Mampir
         * v0.11/v0.12's actionStartJs (itself mirroring 叠号's
         * protocol_muse.rs). Runs fully async in the page and reports
         * through window.__skyAgentSa:
         *   {status:'run', phase} while working, then one of
         *   {status:'ok', idUsed, idSource, discoveredId, sub, snippet},
         *   {status:'authfail', http}, {status:'nosub', ...diagnosis},
         *   {status:'neterr'|'error', msg}.
         * Only extracted fields cross back into Kotlin — never the raw
         * response, never any cookie. The auth check ABORTS only on a
         * 401; a 403 / ok!=true is recorded (authHttp/authNote) and the
         * runner proceeds to the action regardless.
         */
        fun actionStartJs(id: String, source: String): String =
            ACTION_RUNNER_JS.replace("__ACTION_ID__", id).replace("__ACTION_SOURCE__", source)

        private val ACTION_RUNNER_JS = """
(function(){
var START_ID='__ACTION_ID__',START_SOURCE='__ACTION_SOURCE__';
var R={status:'run',phase:'auth',idUsed:START_ID,idSource:START_SOURCE,discoveredId:'',sub:null,snippet:'',
authHttp:0,authNote:'',actHttp:0,actBody:'',discChunks:0,discFetched:0,retryHttp:0};
window.__skyAgentSa=R;
function num(v){return (typeof v==='number'&&isFinite(v))?v:null;}
function findSub(v,d){
  if(!v||typeof v!=='object'||d>4)return null;
  var s=null;
  if(v.subscription&&typeof v.subscription==='object'&&v.subscription.usage)s=v.subscription;
  else if(v.usage&&typeof v.usage==='object')s=v;
  if(s){var u=s.usage;
    if(('state' in u)||('percentUsed' in u)||('percent_used' in u)
      ||('quotaStatus' in u)||('quota_status' in u))return s;}
  var ks=Object.keys(v);
  for(var i=0;i<ks.length;i++){var r=findSub(v[ks[i]],d+1);if(r)return r;}
  return null;}
function parseBody(body){
  var lines=String(body||'').split('\n');
  for(var i=0;i<lines.length;i++){var t=lines[i].trim();var st=-1;
    for(var j=0;j<t.length;j++){if(t.charAt(j)==='{'||t.charAt(j)==='['){st=j;break;}}
    if(st<0)continue;
    try{var val=JSON.parse(t.substring(st));var s=findSub(val,0);if(s)return s;}catch(e){}}
  return null;}
function extractId(js){
  var pos=js.indexOf('fetchSubscriptionAction');if(pos<0)return null;
  var slice=js.substring(Math.max(0,pos-220),pos);
  var ri=slice.lastIndexOf('createServerReference');
  var parts=(ri>=0?slice.substring(ri):slice).split('"');
  for(var i=parts.length-1;i>=0;i--){var p=parts[i];
    if(p.length>=32&&p.length<=64&&/^[0-9a-fA-F]+$/.test(p))return p;}
  return null;}
function postAction(id){
  return fetch('/',{method:'POST',credentials:'include',
    headers:{'Next-Action':id,'Accept':'text/x-component',
    'Content-Type':'text/plain;charset=UTF-8'},
    body:'[{"includeAgreement":true}]'})
  .then(function(r){return r.text().then(function(t){return {http:r.status,body:t};});});}
function discover(){
  return fetch('/',{credentials:'include'}).then(function(r){return r.text();})
  .then(function(html){
    var paths=[],seen={},idx=0;
    while(paths.length<40){var i=html.indexOf('/_next/static/',idx);if(i<0)break;
      var end=i;while(end<html.length&&html.charAt(end)!=='"'&&html.charAt(end)!=='\\')end++;
      var p=html.substring(i,end);idx=end;
      if(p.slice(-3)==='.js'&&!seen[p]){seen[p]=1;paths.push(p);}}
    R.discChunks=paths.length;
    var chain=Promise.resolve(null);
    paths.forEach(function(p){chain=chain.then(function(found){
      if(found)return found;
      R.discFetched++;
      return fetch(p,{credentials:'include'}).then(function(r){return r.text();})
      .then(function(js){return extractId(js);}).catch(function(){return null;});});});
    return chain;});}
function finishOk(s,idUsed,idSource){
  var u=s.usage||{};
  R.status='ok';R.idUsed=idUsed;R.idSource=idSource;
  R.sub={
    subscriptionType:s.subscriptionType||s.subscription_type||'',
    tierName:(s.tier&&s.tier.name)||'',
    state:u.state||'',
    percentUsed:num(u.percentUsed)!==null?num(u.percentUsed):num(u.percent_used),
    quotaStatus:u.quotaStatus||u.quota_status||'',
    resetsAt:num(u.resetsAt)!==null?num(u.resetsAt):num(u.resets_at),
    topupBalance:num(s.topupBalance)!==null?num(s.topupBalance):num(s.topup_balance),
    topupTotal:num(s.topupTotal)!==null?num(s.topupTotal):num(s.topup_total),
    usageRowValueLabel:s.usageRowValueLabel||s.usage_row_value_label||'',
    topupRowValueLabel:s.topupRowValueLabel||s.topup_row_value_label||''};
  try{R.snippet=JSON.stringify(s).substring(0,400);}catch(e){R.snippet='';}}
fetch('/api/auth/check',{method:'POST',credentials:'include',
  headers:{'Content-Type':'application/json'},body:'{}'})
.then(function(r){return r.text().then(function(t){
  R.authHttp=r.status;
  if(r.status===401){R.status='authfail';R.http=r.status;return null;}
  var ok=false,parsed=false;
  try{var j=JSON.parse(t);parsed=true;ok=(!!j&&j.ok===true);}catch(e){}
  if(!parsed){R.status='error';R.msg='auth check tidak ter-parse';return null;}
  if(r.status===403){R.authNote='forbidden';}
  else if(!ok){R.authNote='ok!=true';}
  R.phase='action';
  return postAction(START_ID).then(function(res){
    R.actHttp=res.http;R.actBody=String(res.body||'').substring(0,200);
    if(res.http>=200&&res.http<300){var s=parseBody(res.body);
      if(s){finishOk(s,START_ID,START_SOURCE);return;}}
    R.phase='discover';
    return discover().then(function(fresh){
      if(fresh)R.discoveredId=fresh;
      if(fresh&&fresh!==START_ID){
        R.phase='retry';
        return postAction(fresh).then(function(res2){
          R.retryHttp=res2.http;
          if(res2.http>=200&&res2.http<300){var s2=parseBody(res2.body);
            if(s2){finishOk(s2,fresh,'discovered');return;}}
          R.status='nosub';R.http=res2.http;});}
      R.status='nosub';R.http=res.http;});
  }).catch(function(e){R.status='neterr';R.msg=String((e&&e.message)||e);});
});})
.catch(function(e){if(R.status==='run'){R.status='neterr';
  R.msg=String((e&&e.message)||e);}});
return 'started';})()
        """.trimIndent()
}
