package com.myanim.kondi.util

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

object WebHtmlFetcher {
    private const val TAG = "WebHtmlFetcher"
    private const val DEFAULT_TIMEOUT_MS = 16000L

    /**
     * Loads a web page in a hidden background WebView, waits for JavaScript/Cloudflare
     * to resolve, extracts the rendered DOM HTML, and saves any updated session cookies
     * (including cf_clearance) back into the shared OkHttp cookie store.
     */
    @SuppressLint("SetJavaScriptEnabled")
    suspend fun fetchHtml(
        context: Context,
        url: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS
    ): String? = withContext(Dispatchers.Main) {
        val deferred = CompletableDeferred<String?>()
        var webView: WebView? = null

        try {
            Log.d(TAG, "Fetching HTML via background WebView for: $url")
            val appCtx = context.applicationContext
            webView = WebView(appCtx)
            val settings = webView.settings
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)

            webView.webViewClient = object : WebViewClient() {
                private var isResolved = false

                override fun onPageFinished(view: WebView?, loadedUrl: String?) {
                    super.onPageFinished(view, loadedUrl)
                    if (isResolved) return

                    // Check cookies and DOM HTML after a short settling delay
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (isResolved || deferred.isCompleted) return@postDelayed

                        // Sync cookies from WebView to NetworkUtils cookie store
                        try {
                            val cookiesString = cookieManager.getCookie(loadedUrl ?: url)
                            if (!cookiesString.isNullOrBlank()) {
                                val uri = android.net.Uri.parse(loadedUrl ?: url)
                                val host = uri.host ?: ""
                                if (host.isNotBlank()) {
                                    val cookieMap = cookiesString.split(";")
                                        .mapNotNull {
                                            val parts = it.trim().split("=", limit = 2)
                                            if (parts.size == 2) parts[0].trim() to parts[1].trim() else null
                                        }.toMap()
                                    NetworkUtils.cookieJar.addSessionCookies(host, cookieMap)
                                }
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Error syncing cookies from WebView: ${e.message}")
                        }

                        // Evaluate full document HTML
                        view?.evaluateJavascript(
                            "(function() { return document.documentElement.outerHTML; })();"
                        ) { rawJson ->
                            if (!deferred.isCompleted && !rawJson.isNullOrBlank() && rawJson != "null") {
                                val html = try {
                                    org.json.JSONTokener(rawJson).nextValue() as? String ?: rawJson
                                } catch (_: Exception) {
                                    rawJson
                                }

                                // Check if page is real content or still challenge
                                val isChallenge = html.contains("<title>Just a moment...</title>") ||
                                        html.contains("id=\"challenge-running\"") ||
                                        html.contains("class=\"cf-browser-verification\"")

                                if (!isChallenge && html.length > 500) {
                                    isResolved = true
                                    deferred.complete(html)
                                } else {
                                    // Give it another 3 seconds if still challenging
                                    Handler(Looper.getMainLooper()).postDelayed({
                                        if (!deferred.isCompleted) {
                                            view.evaluateJavascript(
                                                "(function() { return document.documentElement.outerHTML; })();"
                                            ) { delayedJson ->
                                                val delayedHtml = try {
                                                    org.json.JSONTokener(delayedJson).nextValue() as? String ?: delayedJson
                                                } catch (_: Exception) {
                                                    delayedJson
                                                }
                                                deferred.complete(delayedHtml)
                                            }
                                        }
                                    }, 3500L)
                                }
                            }
                        }
                    }, 1200L)
                }
            }

            webView.loadUrl(url)

            withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception during WebView fetchHtml: ${e.message}", e)
            null
        } finally {
            try {
                webView?.stopLoading()
                webView?.destroy()
            } catch (_: Exception) {}
        }
    }
}
