package id.sky70.skyagent.data

/** One Muse account profile. [slot] (0..7) is the isolation unit: it
 *  selects the WebView profile (MULTI_PROFILE devices) or the dedicated
 *  process + data-directory suffix (fallback devices). */
data class Profile(
    val id: String,
    val name: String,
    val slot: Int,
)

/**
 * Cached usage for one profile — the same card model Mampir proved:
 * numbers are only ever written from a real server-action answer;
 * unknown stays unknown (-1 / null), never invented.
 */
data class Usage(
    var ts: Long = 0,            // last successful fetch (epoch ms); 0 = never
    var loginState: Int = 0,     // 0 unknown, 1 logged in, 2 logged out
    var state: String? = null,   // null = normal; "waitlist" = on the muse.ai waitlist
    var plan: String? = null,    // display text, e.g. "Gratis"
    var weeklyPct: Int = -1,     // -1 unknown; -2 = unlimited ("Tanpa batas")
    var resetText: String? = null, // e.g. "11 Des"
    var extraPct: Int = -1,      // -1 unknown
    var extraLeft: String? = null, // e.g. "9,9 M"
    var failTs: Long = 0,        // last failed refresh attempt (0 = none)
)
