package com.github.kr328.clash

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import com.github.kr328.clash.common.compat.registerReceiverCompat
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.constants.Permissions
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.design.R as DesignR
import com.github.kr328.clash.design.model.DarkMode
import com.github.kr328.clash.design.store.UiStore
import com.github.kr328.clash.service.widget.TrafficHistory
import com.github.kr328.clash.service.widget.WidgetFormatting
import org.json.JSONArray
import org.json.JSONObject
import android.content.res.Configuration
import com.github.kr328.clash.util.startClashService
import com.github.kr328.clash.util.stopClashService
import com.github.kr328.clash.util.withProfile
import com.github.kr328.clash.service.model.Profile
import com.github.kr328.clash.service.widget.ConnectionWidget
import com.github.kr328.clash.service.widget.WidgetState
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel

class AsterActivity : Activity(), CoroutineScope by MainScope() {
    private var updates: Job? = null
    private var updatingProfile: String? = null
    private var subscriptionTimeout: Job? = null
    private lateinit var home: GlassHome
    private val traffic = TrafficHistory()
    private var dark = false
    private lateinit var proxyPanel: HomeProxyPanel
    private var lastState: WidgetState? = null
    private var pendingTarget: Boolean? = null
    private var pendingDeadline = 0L
    private val refreshes = Channel<Unit>(Channel.CONFLATED)
    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.`package` != packageName) return
            trace("event ${intent.action?.substringAfterLast('.')}")
            if (intent.action in listOf(Intents.ACTION_PROFILE_UPDATE_COMPLETED, Intents.ACTION_PROFILE_UPDATE_FAILED) &&
                updatingProfile != null && intent.getStringExtra(Intents.EXTRA_UUID) == updatingProfile) {
                finishSubscriptionUpdate(intent.action == Intents.ACTION_PROFILE_UPDATE_COMPLETED)
            }
            if (intent.action == Intents.ACTION_CLASH_STOPPED && pendingTarget == true) {
                pendingTarget = null
                Toast.makeText(this@AsterActivity, R.string.aster_start_failed, Toast.LENGTH_LONG).show()
            }
            refreshes.trySend(Unit)
            proxyPanel.refresh()
        }
    }
    private fun trace(message: String) {
        if (BuildConfig.DEBUG) android.util.Log.d("AsterHome", "${SystemClock.elapsedRealtime()} $message")
    }
    private fun nightMode() = when (UiStore(this).darkMode) {
        DarkMode.ForceLight -> false
        DarkMode.ForceDark -> true
        DarkMode.Auto -> resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        dark = nightMode()
        setTheme(if (dark) DesignR.style.AppThemeDark else DesignR.style.AppThemeLight)
        super.onCreate(savedInstanceState)
        window.statusBarColor = if (dark || Build.VERSION.SDK_INT < 23) Color.rgb(15, 15, 17) else Color.rgb(245, 245, 247)
        window.navigationBarColor = if (dark || Build.VERSION.SDK_INT < 27) Color.rgb(15, 15, 17) else Color.rgb(245, 245, 247)
        setContentView(R.layout.aster_home)
        proxyPanel = HomeProxyPanel(this, this, { home.update("proxies", it) }) { refreshes.trySend(Unit) }
        home = GlassHome(this, dark, this) { action, value ->
            when (action) {
                "power" -> toggle()
                "profiles" -> open(ProfilesActivity::class.java)
                "settings" -> open(SettingsActivity::class.java)
                "console" -> open(MainActivity::class.java)
                "widget" -> addWidget()
                "sync" -> updateSubscription()
                "group" -> proxyPanel.chooseGroup(value)
                "node" -> proxyPanel.chooseNode(value)
                "test" -> proxyPanel.test()
                "mode" -> if (value in listOf("rule", "global", "direct")) {
                    sendBroadcast(Intent(this, ConnectionWidget::class.java)
                        .setAction(ConnectionWidget.ACTION_MODE).putExtra("mode", value))
                }
            }
        }
    }
    private fun updateSubscription() {
        if (updatingProfile != null) return
        launch {
            try {
                val profile = withTimeout(5000) { withProfile { queryActive() } }
                if (profile == null || profile.type != Profile.Type.Url) {
                    Toast.makeText(this@AsterActivity, R.string.aster_subscription_missing, Toast.LENGTH_LONG).show()
                    return@launch
                }
                updatingProfile = profile.uuid.toString()
                home.update("syncing", true)
                withTimeout(5000) { withProfile { update(profile.uuid) } }
                subscriptionTimeout = launch { delay(60000); finishSubscriptionUpdate(false) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { finishSubscriptionUpdate(false) }
        }
    }
    private fun finishSubscriptionUpdate(success: Boolean) {
        updatingProfile = null
        subscriptionTimeout?.cancel()
        home.update("syncing", false)
        Toast.makeText(this, if (success) R.string.aster_subscription_updated else R.string.aster_subscription_failed, Toast.LENGTH_LONG).show()
        refreshes.trySend(Unit); proxyPanel.refresh()
    }
    override fun onStart() {
        super.onStart()
        if (dark != nightMode()) recreate()
        registerReceiverCompat(statusReceiver, IntentFilter().apply {
            addAction(Intents.ACTION_CLASH_STARTED)
            addAction(Intents.ACTION_CLASH_STOPPED)
            addAction(Intents.ACTION_SERVICE_RECREATED)
            addAction(Intents.ACTION_PROFILE_LOADED)
            addAction(Intents.ACTION_PROFILE_CHANGED)
            addAction(Intents.ACTION_OVERRIDE_CHANGED)
            addAction(Intents.ACTION_PROFILE_UPDATE_COMPLETED)
            addAction(Intents.ACTION_PROFILE_UPDATE_FAILED)
        }, Permissions.RECEIVE_SELF_BROADCASTS)
        refreshes.trySend(Unit)
        proxyPanel.start()
        updates = launch {
            // Polling is only for live traffic/fallback. State changes wake this loop immediately.
            launch {
                while (isActive) { delay(1000); refreshes.trySend(Unit) }
            }
            while (isActive) {
                refreshes.receive()
                try {
                    val bundle = withContext(Dispatchers.IO) {
                        contentResolver.call(Uri.parse("content://$packageName.status"), StatusProvider.METHOD_WIDGET_STATE, null, null)
                    }
                    if (bundle != null) render(WidgetState.fromBundle(bundle))
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (pendingTarget == null) home.update("retry", true)
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("notificationsAsked", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("notificationsAsked", true).apply()
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 701)
        }
    }

    private fun render(state: WidgetState) {
        lastState = state
        val target = pendingTarget
        if (target != null) {
            if ((target && state.ready) || (!target && !state.running)) {
                pendingTarget = null
                trace(if (target) "ui connected" else "ui disconnected")
            } else if (SystemClock.elapsedRealtime() >= pendingDeadline) {
                pendingTarget = null
                Toast.makeText(this, R.string.aster_control_timeout, Toast.LENGTH_LONG).show()
            }
        }
        traffic.record(SystemClock.elapsedRealtime(), state)
        val series = JSONArray()
        val now = traffic.samples.lastOrNull()?.time ?: 0L
        traffic.samples.forEach { point ->
            series.put(JSONArray().put(now - point.time).put(point.down).put(point.up))
        }
        home.update("status", JSONObject()
            .put("ready", state.ready).put("running", state.running).put("pending", pendingTarget)
            .put("title", state.title).put("profile", state.hasProfile).put("delay", state.delay)
            .put("mode", state.mode.name.lowercase()).put("series", series)
            .put("down", WidgetFormatting.rate(state.downRate)).put("up", WidgetFormatting.rate(state.upRate))
            .put("downloaded", WidgetFormatting.bytes(state.downloaded)).put("uploaded", WidgetFormatting.bytes(state.uploaded))
            .put("peak", WidgetFormatting.rate(traffic.peak())))
    }

    private fun toggle() {
        if (pendingTarget != null) return
        val state = lastState ?: return
        if (!state.running && !state.hasProfile) { open(ProfilesActivity::class.java); return }
        trace(if (state.running) "tap stop" else "tap start")
        pendingTarget = !state.running
        pendingDeadline = SystemClock.elapsedRealtime() + 10000
        render(state) // Immediate feedback before any Binder/service work.
        trace("ui pending")
        try {
            if (state.running) stopClashService()
            else if (startClashService() != null) {
                pendingTarget = null
                render(state)
                open(WidgetControlActivity::class.java)
                return
            }
            refreshes.trySend(Unit)
        } catch (e: Exception) {
            pendingTarget = null
            render(state)
            Toast.makeText(this, R.string.aster_control_error, Toast.LENGTH_LONG).show()
        }
    }

    override fun onStop() {
        unregisterReceiver(statusReceiver)
        updates?.cancel()
        proxyPanel.stop()
        super.onStop()
    }
    override fun onDestroy() { cancel(); home.destroy(); super.onDestroy() }
    private fun open(activity: Class<out Activity>) = startActivity(Intent(this, activity))
    private fun addWidget() {
        if (Build.VERSION.SDK_INT >= 26 && AppWidgetManager.getInstance(this).isRequestPinAppWidgetSupported) {
            AppWidgetManager.getInstance(this).requestPinAppWidget(ConnectionWidget.component(this), null, null)
        } else Toast.makeText(this, R.string.aster_add_widget_hint, Toast.LENGTH_LONG).show()
    }
}
