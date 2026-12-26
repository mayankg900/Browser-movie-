package com.example.engine

import java.net.URI
import java.util.Locale

object AdShield {
    private val blockedHosts = hashSetOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "exoclick.com",
        "juicyads.com",
        "trafficjunky.com",
        "adsterra.com",
        "highperformanceformat.com",
        "profitableratecpm.com",
        "profitabledisplaynetwork.com",
        "monetag.com",
        "clickadu.com",
        "hilltopads.net",
        "outbrain.com",
        "taboola.com",
        "mgid.com",
        "revcontent.com",
        "adsrvr.org",
        "criteo.com",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "smartadserver.com",
        "scorecardresearch.com",
        "quantserve.com",
        "advertising.com",
        "adroll.com",
        "onclickads.net",
        "syndication.realsrv.com",
        "pushance.com",
        "notifpush.com",
        "alwingulla.com",
        "a-ads.com",
        "coinzilla.com"
    )

    private val blockedPathHints = listOf(
        "/pagead/",
        "/adserver",
        "/popunder",
        "/ads.js",
        "/adsbygoogle.js"
    )

    fun shouldBlock(url: String): Boolean {
        if (url.isBlank()) return false
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: return false

        if (blockedHosts.contains(host)) return true
        for (blocked in blockedHosts) {
            if (host.endsWith(".$blocked")) return true
        }

        val path = uri.path?.lowercase(Locale.US).orEmpty()
        for (hint in blockedPathHints) {
            if (path.contains(hint)) return true
        }
        return false
    }
}
