package com.example.engine

import java.net.URI
import java.util.Locale

enum class RedirectGuardMode(val label: String, val description: String) {
    BALANCED("Balanced", "Block ads & spam redirects; allow direct taps"),
    SMART("Smart Guard", "Block spam & ask before untrusted cross-site jumps"),
    STRICT("Strict", "Always ask before leaving the current site")
}

data class ShieldEvent(
    val id: String,
    val url: String,
    val host: String,
    val reason: String,
    val type: ShieldEventType,
    val timestamp: Long = System.currentTimeMillis()
)

enum class ShieldEventType {
    AD_TRACKER,
    OVERLAY_TRAP,
    POPUP_BLOCKED,
    SPAM_REDIRECT,
    CROSS_SITE_PROMPT
}

data class PendingRedirectPrompt(
    val id: String,
    val tabId: String,
    val fromHost: String,
    val targetUrl: String,
    val targetHost: String,
    val isSuspicious: Boolean,
    val reason: String,
    val hasGesture: Boolean,
    val isServerRedirect: Boolean
)

object AdShield {

    private val blockedHosts = hashSetOf(
        // Major ad & popunder networks
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "partner.googleadservices.com",
        "adnxs.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "propellerclick.com",
        "exoclick.com",
        "exosrv.com",
        "juicyads.com",
        "trafficjunky.com",
        "trafficfactory.biz",
        "adsterra.com",
        "highperformanceformat.com",
        "highcpmgate.com",
        "highcpmrevenuegate.com",
        "profitableratecpm.com",
        "profitabledisplaynetwork.com",
        "profitablegatecpm.com",
        "effectivegatecpm.com",
        "monetag.com",
        "clickadu.com",
        "clickaine.com",
        "hilltopads.net",
        "admaven.com",
        "ad-maven.com",
        "popunder.net",
        "onclickads.net",
        "onclickmax.com",
        "onclickperformance.com",
        "syndication.realsrv.com",
        "realsrv.com",
        "a.realsrv.com",
        "magsrv.com",
        "pemsrv.com",
        "outbrain.com",
        "taboola.com",
        "mgid.com",
        "revcontent.com",
        "adsrvr.org",
        "criteo.com",
        "criteo.net",
        "rubiconproject.com",
        "pubmatic.com",
        "openx.net",
        "smartadserver.com",
        "scorecardresearch.com",
        "quantserve.com",
        "advertising.com",
        "adroll.com",
        "adcolony.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "media.net",
        "bidvertiser.com",
        "infolinks.com",
        "yllix.com",
        "adcash.com",
        "acscdn.com",
        "acint.net",
        "a-ads.com",
        "coinzilla.com",
        "bitmedia.io",
        "adreactor.com",
        "adspyglass.com",
        "tsyndicate.com",
        "tsdtocl.com",
        "boudja.com",
        "nap5k.com",
        "alwingulla.com",
        "izooto.com",
        "onesignal.com",
        "pushance.com",
        "notifpush.com",
        "pushwelcome.com",
        "pushwoosh.com",
        "webpushs.com",
        "sendpulse.com",
        "propush.me",
        "grunoaph.net",
        "otnolatr.com",
        "vebadu.com",
        "whos.amung.us",
        "histats.com",
        "amung.us",
        "statcounter.com",
        "hotjar.com",
        "clarity.ms",
        "mixpanel.com",
        "segment.io",
        "branch.io",
        "app.link",
        "doubleverify.com",
        "adsafeprotected.com",
        "moatads.com",
        "amazon-adsystem.com",
        "serving-sys.com",
        "casalemedia.com",
        "indexww.com",
        "yieldmo.com",
        "sharethrough.com",
        "teads.tv",
        "33across.com",
        "triplelift.com",
        "adform.net",
        "zedo.com",
        "chitika.net",
        "ero-advertising.com",
        "plugrush.com",
        "trafficholder.com",
        "trafficstars.com",
        "richads.com",
        "richpush.co",
        "evadav.com",
        "galaksion.com",
        "kadam.net",
        "adskeeper.com",
        "bidswitch.net",
        "betrad.com",
        "bluekai.com",
        "demdex.net",
        "rlcdn.com",
        "tapad.com",
        "agkn.com",
        "coinhive.com",
        "coin-hive.com",
        "crypto-loot.com",
        "jsecoin.com",
        "minero.cc",
        "webminepool.com",
        // Aggressive movie-site pop/redirect farms
        "topcreativeformat.com",
        "bauction.com",
        "dolohen.com",
        "gloaphoo.net",
        "stoampaliy.net",
        "phicir.com",
        "ouo.press",
        "linkvertise.com",
        "adf.ly",
        "bc.vc",
        "shorte.st",
        "sh.st",
        "cpmlink.net",
        "shrinkearn.com",
        "shrinkme.io",
        "exe.io",
        "za.gl",
        "clks.pro",
        "gplinks.in",
        "droplink.co",
        "mdiskshortner.link",
        "v2links.com",
        "atglinks.com",
        "tnlink.in",
        "pdiskshortener.com",
        "way4link.com",
        "oii.la",
        "earnpaytm.com",
        "linkjust.com",
        "bitcotasks.com",
        "cuty.io",
        "sub2unlock.com",
        "rekonise.com",
        "loot-link.com",
        "lootdest.org",
        "lootlinks.co",
        "deloplen.com",
        "augtour.com",
        "bvtpk.com",
        "ptapjmp.com",
        "s7j8.com",
        "jads.co",
        "cdn.popmyads.com",
        "popmyads.com",
        "popunderjs.com",
        "adfly.com"
    )

    private val blockedPathHints = listOf(
        "/pagead/",
        "/adserver",
        "/popunder",
        "/pop.js",
        "/ads.js",
        "/adsbygoogle.js",
        "/adframe",
        "/adclick",
        "/click.php?",
        "/vast.xml",
        "/vpaid",
        "/interstitial",
        "/banner_ad",
        "/invoke.js",
        "/aclib.js",
        "/sw.js?zone",
        "/pn_push"
    )

    private val suspiciousHostKeywords = listOf(
        "popunder", "popads", "adserver", "clicktrack", "bannerad",
        "betting", "casino", "jackpot", "doubleclick", "highcpm",
        "profitablecpm", "profitablerate", "adsterra", "propellerads",
        "exoclick", "monetag", "admaven", "hilltopads"
    )

    private val multiPartTlds = setOf(
        "co.uk", "org.uk", "ac.uk", "com.au", "net.au", "co.in",
        "org.in", "net.in", "co.jp", "co.kr", "com.br", "co.za"
    )

    // Essential services that must never be blocked so pages, captchas, and players stay smooth
    private val safeEssentialHosts = hashSetOf(
        "challenges.cloudflare.com",
        "static.cloudflareinsights.com",
        "www.google.com",
        "www.recaptcha.net",
        "www.gstatic.com",
        "fonts.googleapis.com",
        "fonts.gstatic.com",
        "cdn.jsdelivr.net",
        "cdnjs.cloudflare.com",
        "unpkg.com",
        "ajax.googleapis.com",
        "hcaptcha.com",
        "newassets.hcaptcha.com",
        "virustotal.com"
    )

    private val mediaSafeExtensions = setOf(
        ".mp4", ".mkv", ".webm", ".m3u8", ".mpd", ".ts", ".m4s", ".mov", ".avi", ".mp3", ".flac"
    )

    @Volatile
    var dynamicFilterEngine: FilterListEngine? = null

    val builtInRuleCount: Int
        get() = blockedHosts.size + blockedPathHints.size + suspiciousHostKeywords.size

    fun isEssentialSafeHost(host: String): Boolean {
        if (host.isBlank()) return false
        if (safeEssentialHosts.contains(host)) return true
        for (safe in safeEssentialHosts) {
            if (host.endsWith(".$safe")) return true
        }
        return false
    }

    fun shouldBlock(url: String, isMainFrame: Boolean = false): Boolean {
        if (url.isBlank()) return false
        val lower = url.lowercase(Locale.US)
        val uri = runCatching { URI(url) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.US)?.removePrefix("www.") ?: return false

        // Never block essential verification, fonts, JS libraries, or VirusTotal checks
        if (isEssentialSafeHost(host)) return false

        val pathOnly = uri.path?.lowercase(Locale.US).orEmpty()
        // Never break actual video/audio stream segments on non-ad hosts
        val isStreamAsset = !isMainFrame && mediaSafeExtensions.any { pathOnly.endsWith(it) }

        // 1. Check built-in high-confidence ad/popunder/spam blocklist
        if (blockedHosts.contains(host)) return true
        for (blocked in blockedHosts) {
            if (host.endsWith(".$blocked")) return true
        }

        // 2. Check live EasyList / EasyPrivacy / uBlock Badware subscriptions
        if (!isStreamAsset && dynamicFilterEngine?.isBlockedByDynamicRules(url, host) == true) {
            return true
        }

        val pathAndQuery = buildString {
            append(pathOnly)
            val q = uri.rawQuery?.lowercase(Locale.US)
            if (!q.isNullOrBlank()) {
                append('?')
                append(q)
            }
        }
        if (!isMainFrame || !isStreamAsset) {
            for (hint in blockedPathHints) {
                if (pathAndQuery.contains(hint)) return true
            }
        }

        // Apply keyword heuristics only on subresources or cross-site spam traps to protect browsing UX
        if (!isMainFrame && !isStreamAsset && suspiciousHostKeywords.any { host.contains(it) }) {
            return true
        }

        if (lower.startsWith("javascript:") && lower.contains("window.open")) {
            return true
        }
        return false
    }

    fun isKnownSpamRedirect(url: String): Boolean = shouldBlock(url)

    fun extractHost(url: String): String {
        return runCatching {
            URI(url).host?.lowercase(Locale.US)?.removePrefix("www.").orEmpty()
        }.getOrDefault("")
    }

    fun extractRootDomain(urlOrHost: String): String {
        val rawHost = if (urlOrHost.contains("://")) {
            extractHost(urlOrHost)
        } else {
            urlOrHost.lowercase(Locale.US).removePrefix("www.").substringBefore('/')
        }
        if (rawHost.isBlank()) return ""
        val parts = rawHost.split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return rawHost
        val lastTwo = "${parts[parts.size - 2]}.${parts[parts.size - 1]}"
        return if (lastTwo in multiPartTlds && parts.size >= 3) {
            "${parts[parts.size - 3]}.$lastTwo"
        } else {
            lastTwo
        }
    }

    fun isSameSite(urlA: String, urlB: String): Boolean {
        val rootA = extractRootDomain(urlA)
        val rootB = extractRootDomain(urlB)
        if (rootA.isBlank() || rootB.isBlank()) return false
        return rootA == rootB
    }

    fun isHostPaused(urlOrHost: String, pausedHosts: Set<String>): Boolean {
        if (urlOrHost.isBlank() || pausedHosts.isEmpty()) return false
        return isTrustedHost(urlOrHost, pausedHosts)
    }

    fun isTrustedHost(url: String, trustedHosts: Set<String>): Boolean {
        val root = extractRootDomain(url)
        val host = extractHost(url)
        return trustedHosts.any { allowed ->
            val clean = allowed.lowercase(Locale.US).removePrefix("www.")
            clean == root || clean == host || host.endsWith(".$clean")
        }
    }

    fun classifyRedirect(
        currentUrl: String,
        targetUrl: String,
        mode: RedirectGuardMode,
        trustedHosts: Set<String>,
        hasGesture: Boolean,
        isServerRedirect: Boolean,
        recentUserLinkTap: Boolean,
        recentHitTestIsLink: Boolean,
        overlayRecentlyBlocked: Boolean
    ): RedirectDecision {
        if (!FormatUtils.isSafeHttpUrl(targetUrl)) {
            return RedirectDecision.BlockSpam("Blocked non-web scheme redirect")
        }
        if (shouldBlock(targetUrl)) {
            return RedirectDecision.BlockSpam("Matched ad/popunder spam blocklist")
        }
        if (currentUrl.isBlank() || isSameSite(currentUrl, targetUrl)) {
            return RedirectDecision.Allow
        }
        if (isTrustedHost(targetUrl, trustedHosts)) {
            return RedirectDecision.Allow
        }

        // Cross-site navigation analysis: was this caused by the user or a trap/script?
        val suspiciousReason = when {
            overlayRecentlyBlocked -> "Invisible overlay trap attempted redirect"
            isServerRedirect -> "Automatic server redirect to another site"
            !hasGesture -> "Scripted redirect without user gesture"
            !recentUserLinkTap && !recentHitTestIsLink -> "No direct link tap detected (possible hijack)"
            else -> null
        }

        return when (mode) {
            RedirectGuardMode.BALANCED -> {
                if (suspiciousReason != null) {
                    RedirectDecision.Prompt(isSuspicious = true, reason = suspiciousReason)
                } else {
                    RedirectDecision.Allow
                }
            }
            RedirectGuardMode.SMART -> {
                if (suspiciousReason != null) {
                    RedirectDecision.Prompt(isSuspicious = true, reason = suspiciousReason)
                } else {
                    RedirectDecision.Prompt(
                        isSuspicious = false,
                        reason = "Direct link tap going to an external site"
                    )
                }
            }
            RedirectGuardMode.STRICT -> {
                RedirectDecision.Prompt(
                    isSuspicious = suspiciousReason != null,
                    reason = suspiciousReason ?: "Strict mode asks before leaving the site"
                )
            }
        }
    }

    fun buildFlagSyncScript(
        adBlockEnabled: Boolean,
        popupBlockEnabled: Boolean,
        overlayKillEnabled: Boolean
    ): String {
        return """
            window.__aeroAdBlock = $adBlockEnabled;
            window.__aeroPopupBlock = $popupBlockEnabled;
            window.__aeroOverlayKill = $overlayKillEnabled;
            (function(){
              var css = document.getElementById('__aero_adblock_css');
              if (css) css.disabled = !$adBlockEnabled;
              var elCss = document.getElementById('__aero_easylist_css');
              if (elCss) elCss.disabled = !$adBlockEnabled;
            })();
        """.trimIndent()
    }

    /**
     * Injected into every page with live runtime toggle flags, trusted-tap pass-through for
     * legitimate target="_blank" / window.open download buttons, and debounced overlay sweeps
     * so scrolling stays locked at 60/120Hz.
     */
    val SHIELD_SCRIPT: String = """
        (function() {
          if (typeof window.__aeroAdBlock === 'undefined') window.__aeroAdBlock = true;
          if (typeof window.__aeroPopupBlock === 'undefined') window.__aeroPopupBlock = true;
          if (typeof window.__aeroOverlayKill === 'undefined') window.__aeroOverlayKill = true;
          if (window.__aeroShieldInstalled) return;
          window.__aeroShieldInstalled = true;

          var lastTrustedTapMs = 0;
          var sweepTimer = null;

          function debugLog(ctx, e) {
            try {
              if (window.console && typeof console.debug === 'function') {
                console.debug('[AeroShield:' + ctx + ']', e);
              }
            } catch (_ignored) {
              // console unavailable in restricted frames
            }
          }

          function report(type, detail) {
            try {
              if (window.AeroShieldBridge && window.AeroShieldBridge.onShieldEvent) {
                window.AeroShieldBridge.onShieldEvent(type, String(detail || ''));
              }
            } catch (e) { debugLog('report', e); }
          }

          // 1. Precision cosmetic ad hiding stylesheet (avoids broad selectors that break normal UI)
          try {
            var style = document.createElement('style');
            style.id = '__aero_adblock_css';
            style.textContent = [
              'ins.adsbygoogle, [id^="div-gpt-ad"], [id^="google_ads_"],',
              '.adsbygoogle, .ad-banner, .ad-container, .ad-wrapper, .ad-box,',
              '.ad-slot, .popunder, .popup-overlay, .overlay-ad, .floating-ad,',
              '.sticky-ad, .bottom-ad, .sponsor-banner, [data-ad-slot],',
              '[data-google-query-id], iframe[src*="doubleclick"],',
              'iframe[src*="googlesyndication"], iframe[src*="adsterra"],',
              'iframe[src*="exoclick"], iframe[src*="popads"],',
              'iframe[src*="propellerads"], iframe[src*="monetag"],',
              'iframe[src*="hilltopads"] { display: none !important; visibility: hidden !important; pointer-events: none !important; }'
            ].join(' ');
            style.disabled = !window.__aeroAdBlock;
            (document.head || document.documentElement).appendChild(style);
          } catch (e) { debugLog('cosmetic-css', e); }

          // 2. Popup blocker: blocks automatic popups while letting real user-tapped window.open pass to WebChromeClient
          try {
            var origOpen = window.open;
            window.open = function(url, target, features) {
              var fromUserTap = (Date.now() - lastTrustedTapMs) < 900;
              if (window.__aeroPopupBlock && !fromUserTap) {
                report('popup', url || 'window.open');
                return null;
              }
              return origOpen ? origOpen.apply(window, arguments) : null;
            };
          } catch (e) { debugLog('window-open', e); }

          // 3. Careful invisible overlay trap detection (never touches video players, modals, search or nav)
          function isOverlayTrap(el) {
            if (!window.__aeroOverlayKill) return false;
            if (!el || el === document.body || el === document.documentElement) return false;
            var tag = (el.tagName || '').toUpperCase();
            if (tag === 'VIDEO' || tag === 'AUDIO' || tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT' || tag === 'BUTTON' || tag === 'NAV' || tag === 'HEADER' || tag === 'FORM') return false;
            if (el.getAttribute && (el.getAttribute('role') === 'dialog' || el.getAttribute('role') === 'menu')) return false;
            var cs = window.getComputedStyle(el);
            if (!cs) return false;
            if (cs.position !== 'fixed' && cs.position !== 'absolute') return false;
            var z = parseInt(cs.zIndex, 10);
            if (isNaN(z) || z < 200) return false;
            var rect = el.getBoundingClientRect();
            var vw = window.innerWidth || 1;
            var vh = window.innerHeight || 1;
            var coversMost = (rect.width >= vw * 0.72 && rect.height >= vh * 0.58);
            if (!coversMost) return false;
            var opacity = parseFloat(cs.opacity);
            var bg = cs.backgroundColor || '';
            var isTransparentBg = (bg === 'transparent' || bg === 'rgba(0, 0, 0, 0)' || bg.indexOf(', 0)') !== -1);
            var hasVisibleText = (el.innerText || '').trim().length > 10;
            var hasMediaOrControls = !!el.querySelector('video, iframe[src*="captcha"], iframe[src*="turnstile"], input, form, button, nav');
            if (hasMediaOrControls) return false;
            if (tag === 'A' && coversMost && (opacity < 0.25 || isTransparentBg)) return true;
            if ((opacity < 0.08 || isTransparentBg) && !hasVisibleText) return true;
            if (z >= 999999 && !hasVisibleText) return true;
            return false;
          }

          function sweepOverlays() {
            sweepTimer = null;
            if (!window.__aeroOverlayKill) return;
            try {
              var nodes = document.querySelectorAll('a, div, section, span');
              for (var i = 0; i < nodes.length; i++) {
                var el = nodes[i];
                if (el.dataset && el.dataset.__aeroKilled) continue;
                if (isOverlayTrap(el)) {
                  el.dataset.__aeroKilled = '1';
                  el.style.setProperty('pointer-events', 'none', 'important');
                  el.style.setProperty('display', 'none', 'important');
                  el.style.setProperty('visibility', 'hidden', 'important');
                  var hint = el.getAttribute('href') || el.id || el.className || 'overlay-layer';
                  report('overlay', hint);
                }
              }
            } catch (e) { debugLog('sweep', e); }
          }

          function scheduleSweep() {
            if (!window.__aeroOverlayKill || sweepTimer !== null) return;
            sweepTimer = setTimeout(function() {
              if (typeof requestAnimationFrame === 'function') {
                requestAnimationFrame(sweepOverlays);
              } else {
                sweepOverlays();
              }
            }, 450);
          }

          // 4. Capture-phase click inspection: blocks invisible traps & records real visible user taps
          document.addEventListener('pointerdown', function(ev) {
            try {
              var target = ev.target;
              if (target && isOverlayTrap(target)) {
                ev.preventDefault();
                ev.stopPropagation();
                ev.stopImmediatePropagation();
                target.style.setProperty('pointer-events', 'none', 'important');
                target.style.setProperty('display', 'none', 'important');
                report('overlay', target.getAttribute && (target.getAttribute('href') || 'click-trap'));
                return false;
              }
              if (ev.isTrusted) {
                lastTrustedTapMs = Date.now();
              }
              var anchor = target && target.closest ? target.closest('a[href]') : null;
              if (anchor) {
                var rect = anchor.getBoundingClientRect();
                var cs = window.getComputedStyle(anchor);
                var visible = rect.width > 4 && rect.height > 4 && parseFloat(cs.opacity) > 0.15;
                if (visible) {
                  report('user_link_tap', anchor.href || '');
                } else if (window.__aeroOverlayKill) {
                  report('overlay', anchor.href || 'hidden-anchor');
                  ev.preventDefault();
                  ev.stopPropagation();
                  return false;
                }
              }
            } catch (e) { debugLog('pointerdown', e); }
          }, true);

          // 5. Block synthetic programmatic clicks on detached/hidden anchors when Popup Block is active
          try {
            var origClick = HTMLAnchorElement.prototype.click;
            HTMLAnchorElement.prototype.click = function() {
              var fromUserTap = (Date.now() - lastTrustedTapMs) < 900;
              if (window.__aeroPopupBlock && !fromUserTap) {
                try {
                  var rect = this.getBoundingClientRect();
                  var connected = document.body && document.body.contains(this);
                  if (!connected || rect.width === 0 || rect.height === 0) {
                    var href = (this.getAttribute && this.getAttribute('href')) || '';
                    if (href.indexOf('http') === 0) {
                      report('popup', href);
                      return;
                    }
                  }
                } catch (e) { debugLog('anchor-click-check', e); }
              }
              return origClick.apply(this, arguments);
            };
          } catch (e) { debugLog('anchor-click-hook', e); }

          scheduleSweep();
          setInterval(scheduleSweep, 2200);
          try {
            var mo = new MutationObserver(function() { scheduleSweep(); });
            mo.observe(document.documentElement, { childList: true, subtree: true });
          } catch (e) { debugLog('mutation-observer', e); }
        })();
    """.trimIndent()
}

sealed class RedirectDecision {
    data object Allow : RedirectDecision()
    data class BlockSpam(val reason: String) : RedirectDecision()
    data class Prompt(val isSuspicious: Boolean, val reason: String) : RedirectDecision()
}
