package com.github.kr328.clash

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.view.WindowInsets
import android.webkit.*
import android.widget.FrameLayout
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One packaged document. There are no remote scripts, file URLs, frames or arbitrary intents. */
@SuppressLint("SetJavaScriptEnabled")
class GlassHome(private val activity: Activity, dark: Boolean, scope: CoroutineScope, private val action: (String, String) -> Unit) {
    private val root = activity.findViewById<FrameLayout>(R.id.aster_scene)
    private val web = runCatching { WebView(activity) }.getOrNull()
    private var loaded = false
    private var lastStatus: String? = null
    private val state = JSONObject().put("dark", dark)
        .put("zh", activity.resources.configuration.locale.language == "zh")

    init {
        if (web == null) {
            openConsole()
        } else {
            web.setBackgroundColor(if (dark) Color.rgb(15, 15, 17) else Color.rgb(245, 245, 247))
            web.isVerticalScrollBarEnabled = false
            web.settings.apply {
                javaScriptEnabled = true
                allowContentAccess = false
                allowFileAccess = false
                blockNetworkLoads = true
                javaScriptCanOpenWindowsAutomatically = false
                textZoom = (activity.resources.configuration.fontScale * 100).toInt()
            }
            web.webViewClient = object : WebViewClient() {
                @Deprecated("For Android 5 and 6")
                override fun shouldOverrideUrlLoading(view: WebView, url: String) = true
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = true
            }
            web.addJavascriptInterface(Bridge(), "AsterNative")
            // Keep the scrolling surface edge to edge. Only the fixed controls need safe areas.
            if (Build.VERSION.SDK_INT >= 35) {
                val density = activity.resources.displayMetrics.density
                root.setOnApplyWindowInsetsListener { view, insets ->
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    view.setPadding(bars.left, 0, bars.right, 0)
                    update("insets", JSONObject().put("top", bars.top / density).put("bottom", bars.bottom / density))
                    WindowInsets.CONSUMED
                }
            }
            root.addView(web, FrameLayout.LayoutParams(-1, -1))
            scope.launch {
                val html = withContext(Dispatchers.IO) {
                    activity.resources.openRawResource(R.raw.aster_glass).bufferedReader().use { it.readText() }
                }
                web.loadDataWithBaseURL("https://appassets.androidplatform.net/", html, "text/html", "UTF-8", null)
            }
            root.postDelayed({ if (!loaded && !activity.isDestroyed && !activity.isFinishing && activity.hasWindowFocus()) openConsole() }, 6500)
        }
    }

    private fun openConsole() {
        activity.startActivity(Intent(activity, MainActivity::class.java))
        activity.finish()
    }

    private inner class Bridge {
        @JavascriptInterface
        fun send(command: String, value: String) {
            root.post {
                if (activity.isDestroyed || activity.isFinishing) return@post
                if (command == "ready") {
                    loaded = true
                    publish(state)
                    if (BuildConfig.DEBUG) {
                        root.postDelayed({
                            if (!activity.isDestroyed) web?.evaluateJavascript(
                                "document.querySelectorAll('[data-glass-ready]').length"
                            ) { android.util.Log.d("AsterHome", "Active glass surfaces: $it") }
                        }, 4500)
                    }
                } else if (loaded && activity.hasWindowFocus()) {
                    action(command, value)
                }
            }
        }
    }

    fun update(key: String, value: Any) {
        if (key == "status") {
            val next = value.toString()
            if (next == lastStatus && !state.optBoolean("retry")) return
            lastStatus = next
        }
        state.put(key, value)
        val patch = JSONObject().put(key, value)
        if (key == "status") {
            state.put("retry", false)
            patch.put("retry", false)
        }
        if (loaded) publish(patch)
    }

    private fun publish(data: JSONObject) {
        val encoded = JSONObject.quote(data.toString())
        web?.evaluateJavascript("window.asterUpdate(JSON.parse($encoded))", null)
    }

    fun destroy() {
        root.removeAllViews()
        web?.removeJavascriptInterface("AsterNative")
        web?.destroy()
    }
}
