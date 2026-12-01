package com.myanim.kondi.util

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class SniffResult(
    val url: String,
    val headers: Map<String, String>
)

object WebStreamSniffer {
    private const val TAG = "WebStreamSniffer"
    private const val DEFAULT_TIMEOUT_MS = 18000L

    // Blacklist patterns to ignore ad and tracking requests
    private val AD_DOMAINS = listOf(
        "googlesyndication", "doubleclick", "google-analytics", "analytics",
        "adservice", "popads", "onclickads", "adsterra", "exoclick", "yandex",
        "mc.yandex", "clarity.ms", "scorecardresearch", "facebook.net"
    )

    private val VIDEO_EXTENSIONS = listOf(
        ".m3u8", ".mp4", ".mkv", ".webm", ".ts", "/master.m3u8", "/playlist.m3u8", "/index.m3u8",
        "master.txt", "sublist", "/txt/master", "urlset/master"
    )

    /**
     * Loads the target web page in a hidden background WebView,
     * monitors network traffic, and intercepts the first valid video stream URL (.m3u8 / .mp4).
     */
    suspend fun sniff(
        context: Context,
        pageUrl: String,
        referer: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): SniffResult? = withContext(Dispatchers.Main) {
        val targetUrl = withContext(Dispatchers.IO) {
            if (pageUrl.contains("/video/") && (pageUrl.contains("hdfilmcehennemi") || pageUrl.contains("hdfilm"))) {
                com.myanim.kondi.data.film.HDFilmCehennemiScraper.resolveVideoEndpoint(pageUrl)
            } else {
                pageUrl
            }
        }
        val preloadedHtml = withContext(Dispatchers.IO) {
            try {
                val req = okhttp3.Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                    .apply { if (!referer.isNullOrBlank()) header("Referer", referer) }
                    .build()
                com.myanim.kondi.util.NetworkUtils.sharedDownloadClient.newCall(req).execute().use { resp ->
                    if (resp.isSuccessful) resp.body?.string() else null
                }
            } catch (_: Exception) { null }
        }

        val deferred = CompletableDeferred<SniffResult?>()
        var webView: WebView? = null

        try {
            Log.i(TAG, "Starting background stream sniff for: $targetUrl (preloaded=${preloadedHtml != null})")
            webView = WebView(context.applicationContext)
            setupWebView(webView)

            val capturedHeaders = mutableMapOf<String, String>()
            val effectiveRef = if (!referer.isNullOrBlank()) {
                if (referer.endsWith("/")) referer else "$referer/"
            } else {
                try {
                    val uri = Uri.parse(targetUrl)
                    "${uri.scheme}://${uri.host}/"
                } catch (_: Exception) { "" }
            }
            if (effectiveRef.isNotBlank()) {
                capturedHeaders["Referer"] = effectiveRef
            }
            try {
                val uri = Uri.parse(if (!referer.isNullOrBlank()) referer else targetUrl)
                capturedHeaders["Origin"] = "${uri.scheme}://${uri.host}"
            } catch (_: Exception) {}
            capturedHeaders["Sec-Fetch-Mode"] = "cors"
            capturedHeaders["Sec-Fetch-Dest"] = "empty"
            capturedHeaders["Sec-Fetch-Site"] = "cross-site"

            class SnifferBridge {
                @android.webkit.JavascriptInterface
                fun onStreamFound(foundUrl: String?) {
                    if (foundUrl.isNullOrBlank() || deferred.isCompleted) return
                    val lowerUrl = foundUrl.lowercase()
                    if (VIDEO_EXTENSIONS.any { lowerUrl.contains(it) } || lowerUrl.contains(".m3u8") || lowerUrl.contains(".mp4") || lowerUrl.contains("master") || lowerUrl.contains("sublist")) {
                        Log.i(TAG, "Bridge captured stream directly: $foundUrl")
                        val reqHeaders = capturedHeaders.toMutableMap()
                        try {
                            val cm = android.webkit.CookieManager.getInstance()
                            val cookies = cm.getCookie(targetUrl) ?: cm.getCookie(foundUrl)
                            if (!cookies.isNullOrBlank() && !reqHeaders.containsKey("Cookie")) {
                                reqHeaders["Cookie"] = cookies
                            }
                        } catch (_: Exception) {}
                        deferred.complete(SniffResult(foundUrl, reqHeaders))
                    }
                }
            }
            webView.addJavascriptInterface(SnifferBridge(), "SnifferBridge")

            webView.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return null
                    val lowerUrl = reqUrl.lowercase()

                    // Skip known ad domains
                    if (AD_DOMAINS.any { lowerUrl.contains(it) }) {
                        return null
                    }

                    // Check if request is a video stream
                    val isVideoStream = VIDEO_EXTENSIONS.any { lowerUrl.contains(it) } ||
                            (lowerUrl.contains("hls") && (lowerUrl.contains("manifest") || lowerUrl.contains("master") || lowerUrl.contains(".txt") || lowerUrl.contains("sublist"))) ||
                            (lowerUrl.contains("video.") && lowerUrl.contains(".mp4"))

                    if (isVideoStream && !deferred.isCompleted) {
                        Log.i(TAG, "Stream successfully intercepted: $reqUrl")
                        val reqHeaders = request.requestHeaders?.toMutableMap() ?: mutableMapOf()
                        if (!capturedHeaders.containsKey("Referer") && reqHeaders.containsKey("Referer")) {
                            capturedHeaders["Referer"] = reqHeaders["Referer"]!!
                        }
                        if (capturedHeaders.isNotEmpty()) {
                            capturedHeaders.forEach { (k, v) ->
                                if (!reqHeaders.containsKey(k)) reqHeaders[k] = v
                            }
                        }
                        try {
                            val cm = android.webkit.CookieManager.getInstance()
                            val cookies = cm.getCookie(reqUrl) ?: cm.getCookie(targetUrl)
                            if (!cookies.isNullOrBlank() && !reqHeaders.containsKey("Cookie")) {
                                reqHeaders["Cookie"] = cookies
                            }
                        } catch (_: Exception) {}
                        deferred.complete(SniffResult(reqUrl, reqHeaders))
                    }
                    return null
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    Log.d(TAG, "Page finished loading: $url. Injecting auto-play and packer decoder...")
                    
                    // Comprehensive JS injection: Dean Edwards Packer decoding, JWPlayer extraction, HTML5 video and click triggers
                    view?.evaluateJavascript(
                        """
                        (function() {
                            function tryExtract() {
                                if (!window.SnifferBridge) return false;

                                // 1. Direct Dean Edwards Packer extraction (used by Rapidrame, Vidmoly, etc.)
                                try {
                                    var scripts = document.querySelectorAll('script');
                                    for (var i = 0; i < scripts.length; i++) {
                                        var text = scripts[i].textContent || scripts[i].innerText || "";
                                        var pIdx = text.indexOf('eval(function(p,a,c,k,e,d)');
                                        if (pIdx !== -1) {
                                            var endIdx = text.indexOf(".split('|'),0,{}))", pIdx);
                                            if (endIdx === -1) endIdx = text.indexOf(".split('|'))", pIdx);
                                            if (endIdx !== -1) {
                                                var packerCall = text.substring(pIdx, endIdx + 18);
                                                var fnStr = packerCall.slice(4);
                                                var unpacked = eval(fnStr);
                                                if (unpacked) {
                                                    eval(unpacked);
                                                    var varMatches = unpacked.match(/var\s+([a-zA-Z0-9_${'$'}]+)\s*=/g);
                                                    if (varMatches) {
                                                        for (var j = 0; j < varMatches.length; j++) {
                                                            var varName = varMatches[j].replace('var', '').replace('=', '').trim();
                                                            try {
                                                                var val = eval(varName);
                                                                if (typeof val === 'string' && (val.indexOf('.m3u8') !== -1 || val.indexOf('.mp4') !== -1 || val.indexOf('master') !== -1)) {
                                                                    window.SnifferBridge.onStreamFound(val);
                                                                    return true;
                                                                }
                                                            } catch(e) {}
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } catch(e) {}

                                // 2. Check configs and jwplayer
                                try {
                                    if (typeof configs !== 'undefined' && configs.sources && configs.sources.length > 0) {
                                        var s0 = configs.sources[0];
                                        if (s0 && s0.file) {
                                            window.SnifferBridge.onStreamFound(s0.file);
                                            return true;
                                        }
                                    }
                                    if (typeof jwplayer !== 'undefined') {
                                        var jw = (typeof jwplayer === 'function') ? (jwplayer("player") || jwplayer("videoplayer") || jwplayer()) : null;
                                        if (jw) {
                                            if (jw.getPlaylist) {
                                                var pl = jw.getPlaylist();
                                                if (pl && pl[0] && pl[0].file) {
                                                    window.SnifferBridge.onStreamFound(pl[0].file);
                                                    return true;
                                                }
                                            }
                                            if (jw.getConfig) {
                                                var cfg = jw.getConfig();
                                                if (cfg && cfg.sources && cfg.sources[0] && cfg.sources[0].file) {
                                                    window.SnifferBridge.onStreamFound(cfg.sources[0].file);
                                                    return true;
                                                }
                                            }
                                            if (jw.play) jw.play();
                                        }
                                    }
                                } catch(e) {}

                                // 3. Click play buttons if any are visible
                                const selectors = [
                                    'button.play', '.play-btn', '.vjs-big-play-button',
                                    '.jw-display-icon-container', '[aria-label="Play"]',
                                    'div.play-button', '#play', '.plyr__control--overlaid',
                                    '.play-that-video', '[aria-label="Play video"]', '.play-icon',
                                    '.hdmv-play-container', '.video-player-container-here'
                                ];
                                for (const s of selectors) {
                                    const el = document.querySelector(s);
                                    if (el) { el.click(); break; }
                                }

                                // 4. Trigger play on HTML5 video elements
                                const videos = document.querySelectorAll('video');
                                videos.forEach(function(v) {
                                    try {
                                        if (v.src && (v.src.indexOf('.m3u8') !== -1 || v.src.indexOf('.mp4') !== -1)) {
                                            window.SnifferBridge.onStreamFound(v.src);
                                        }
                                        v.muted = true;
                                        v.play();
                                    } catch(e) {}
                                });

                                // 5. Unhide and populate lazy iframes
                                const iframes = document.querySelectorAll('iframe[data-src]');
                                iframes.forEach(function(f) {
                                    const dSrc = f.getAttribute('data-src');
                                    if (dSrc && (!f.src || f.src.includes('about:blank'))) {
                                        f.src = dSrc;
                                    }
                                });

                                return false;
                            }

                            if (!tryExtract()) {
                                var attempts = 0;
                                var timer = setInterval(function() {
                                    attempts++;
                                    if (tryExtract() || attempts > 25) {
                                        clearInterval(timer);
                                    }
                                }, 400);
                            }
                        })();
                        """.trimIndent(), null
                    )
                }
            }

            if (!preloadedHtml.isNullOrBlank()) {
                webView.loadDataWithBaseURL(targetUrl, preloadedHtml, "text/html", "UTF-8", null)
            } else {
                val loadHeaders = mutableMapOf<String, String>()
                if (capturedHeaders.containsKey("Referer")) {
                    loadHeaders["Referer"] = capturedHeaders["Referer"]!!
                }
                webView.loadUrl(targetUrl, loadHeaders)
            }

            // Wait for interception with timeout
            withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error sniffing stream: ${e.message}", e)
            null
        } finally {
            try {
                webView?.stopLoading()
                webView?.webViewClient = WebViewClient()
                webView?.destroy()
                Log.d(TAG, "Cleaned up background WebView.")
            } catch (e: Exception) {
                Log.w(TAG, "Error destroying WebView: ${e.message}")
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView(webView: WebView) {
        val settings = webView.settings
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.databaseEnabled = true
        settings.mediaPlaybackRequiresUserGesture = false
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
    }
}
