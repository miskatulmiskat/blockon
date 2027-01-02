package com.miskatul.blockon

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.miskatul.blockon.ui.Ocean

/**
 * Adult Shield: bundled offline adult-domain blocklist + keyword
 * detection in the browser address/search bar. Instant full block
 * screen. Turning off needs the 5-minute wait. Emergency key =
 * unified rule (2/week, 1/day, 15 min). UI English; block-screen
 * motivational lines Bengali + English. No INTERNET.
 */
object AdultShield {
    fun on(c: Context) = Prefs.getBool(c, "adultShieldOn")

    // Curated well-known adult domains (offline, bundled).
    val DOMAINS = setOf(
        "pornhub.com", "xvideos.com", "xnxx.com", "xhamster.com",
        "redtube.com", "youporn.com", "porn.com", "sex.com",
        "tube8.com", "spankbang.com", "eporner.com", "beeg.com",
        "tnaflix.com", "drtuber.com", "nuvid.com", "porntrex.com",
        "hqporner.com", "vporn.com", "slutload.com", "anysex.com",
        "faphouse.com", "onlyfans.com", "fansly.com", "chaturbate.com",
        "stripchat.com", "livejasmin.com", "myfreecams.com",
        "bongacams.com", "camsoda.com", "cam4.com", "rule34.xxx",
        "e-hentai.org", "nhentai.net", "hanime.tv", "hentaihaven.xxx",
        "adultfriendfinder.com", "ashleymadison.com", "brazzers.com",
        "bangbros.com", "realitykings.com", "naughtyamerica.com",
        "mofos.com", "twistys.com", "babes.com", "playboy.com",
        "penthouse.com", "hustler.com", "literotica.com",
        "fetlife.com", "xart.com", "metart.com", "hegre.com",
        "pornmd.com", "txxx.com", "upornia.com", "fuq.com",
        "pornone.com", "tubev.sex", "yespornplease.com",
        "4tube.com", "sunporno.com", "pornktube.com", "xmoviesforyou.com",
        "streamate.com", "flirt4free.com", "imlive.com",
        "adultempire.com", "aebn.com", "gamelink.com")

    // Host fragments that are adult by construction.
    private val HOST_WORDS = listOf("porn", "xvideos", "xnxx", "hentai",
        "sexcam", "camgirl", "adultvideo", "fap", "xxx")

    // Search/address keywords (whole-word-ish, low false positive).
    val KEYWORDS = listOf("porn", "pornography", "xxx video",
        "sex video", "adult video", "hentai", "nude video",
        "naked video", "xnxx", "xvideos", "pornhub")

    fun hostBlocked(host: String): Boolean {
        val h = host.lowercase().removePrefix("www.")
        if (h in DOMAINS) return true
        if (DOMAINS.any { h.endsWith(".$it") }) return true
        return HOST_WORDS.any { it in h }
    }

    fun keywordHit(text: String): Boolean {
        val t = " " + text.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ") + " "
        return KEYWORDS.any { " $it " in t || " $it" in t }
    }
}

@Composable
fun AdultShieldCard(shieldLocked: Boolean,
                    guardedOff: (String, String, () -> Unit) -> Unit,
                    controlledOn: Boolean? = null,
                    onControlledChange: ((Boolean) -> Unit)? = null,
                    waitNote: @Composable (String) -> Unit) {
    val ctx = LocalContext.current
    var internalOn by remember { mutableStateOf(AdultShield.on(ctx)) }
    val on = controlledOn ?: internalOn
    fun setOn(v: Boolean) {
        if (controlledOn == null) internalOn = v
        onControlledChange?.invoke(v)
    }
    var guide by remember { mutableStateOf(false) }
    if (controlledOn == null)
        SectionTitle("Adult Shield", Icons.Filled.Shield, if (on) "On" else "Off")
    CompactCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Block adult sites", 17, Ocean.Text, true)
                T("Adult domains + search keywords", 12, Ocean.Muted)
            }
            if (controlledOn == null) OceanSwitch(on, "Adult Shield") {
                if (shieldLocked)
                    toast(ctx, "Locked while routine / focus is running")
                else if (it) {
                    Prefs.cancelTurnOff(ctx, "adult")
                    setOn(true); Prefs.setBool(ctx, "adultShieldOn", true)
                } else guardedOff("adult", "Adult Shield") {
                    setOn(false); Prefs.setBool(ctx, "adultShieldOn", false)
                }
            }
        }
        waitNote("adult")
        if (on) PermWarning(listOf("accessibility", "overlay"))
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .background(Ocean.Bg)
            .border(1.dp, Ocean.Border, RoundedCornerShape(14.dp))
            .clickable { guide = true }
            .semantics { contentDescription = "Private DNS family filter guide" }
            .padding(horizontal = 14.dp, vertical = 12.dp)) {
            T("🛡️ Stronger: Private DNS family filter ›", 14, Ocean.Orange, true)
        }
    }
    if (guide) Sheet("Private DNS filter", { guide = false }) {
        T("Blocks adult sites in every app, even without BlockOn open.",
            14, Ocean.Muted)
        Spacer(Modifier.height(14.dp))
        listOf(
            "1. Open phone Settings",
            "2. Search: Private DNS",
            "3. Choose: Private DNS provider hostname",
            "4. Type exactly:",
            "5. Tap Save").forEach {
            T(it, 15, Ocean.Text, false,
                Modifier.padding(vertical = 4.dp))
            if (it.startsWith("4."))
                Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .background(Ocean.Bg)
                    .border(1.dp, Ocean.Orange, RoundedCornerShape(14.dp))
                    .padding(14.dp)) {
                    T("family.cloudflare-dns.com", 16, Ocean.Orange, true)
                }
        }
        Spacer(Modifier.height(12.dp))
        T("Free, no account. To remove it later, set Private DNS back to Automatic.",
            13, Ocean.Muted)
        Spacer(Modifier.height(14.dp))
        PrimaryBtn("Done", Modifier.fillMaxWidth()) { guide = false }
    }
}
