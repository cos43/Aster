package com.github.kr328.clash

import android.app.Activity
import android.app.AlertDialog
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
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.ScrollView
import com.github.kr328.clash.common.compat.registerReceiverCompat
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.constants.Permissions
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.R as ServiceR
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
    private var card: View? = null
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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.rgb(243, 247, 252)
        window.navigationBarColor = Color.rgb(243, 247, 252)
        if (Build.VERSION.SDK_INT >= 23) window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        setContentView(R.layout.aster_home)
        if (Build.VERSION.SDK_INT >= 35) {
            window.decorView.setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        findViewById<View>(R.id.aster_profiles).setOnClickListener { open(ProfilesActivity::class.java) }
        proxyPanel = HomeProxyPanel(this, this) { refreshes.trySend(Unit) }
        findViewById<View>(R.id.aster_console).setOnClickListener { open(MainActivity::class.java) }
        findViewById<View>(R.id.aster_settings).setOnClickListener { open(SettingsActivity::class.java) }
        findViewById<View>(R.id.aster_add_widget).setOnClickListener { addWidget() }
        findViewById<View>(R.id.aster_update_subscription).setOnClickListener { updateSubscription() }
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
                findViewById<TextView>(R.id.aster_update_subscription).apply {
                    isEnabled = false; setText(R.string.aster_subscription_updating)
                }
                withTimeout(5000) { withProfile { update(profile.uuid) } }
                subscriptionTimeout = launch { delay(60000); finishSubscriptionUpdate(false) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { finishSubscriptionUpdate(false) }
        }
    }
    private fun finishSubscriptionUpdate(success: Boolean) {
        updatingProfile = null
        subscriptionTimeout?.cancel()
        findViewById<TextView>(R.id.aster_update_subscription).apply {
            isEnabled = true; setText(R.string.aster_update_subscription)
        }
        Toast.makeText(this, if (success) R.string.aster_subscription_updated else R.string.aster_subscription_failed, Toast.LENGTH_LONG).show()
        refreshes.trySend(Unit); proxyPanel.refresh()
    }
    override fun onStart() {
        super.onStart()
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
                    if (pendingTarget == null) findViewById<TextView>(R.id.aster_home_status).setText(R.string.aster_home_retry)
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
        val views = ConnectionWidget.views(this, state)
        val parent = findViewById<FrameLayout>(R.id.aster_widget_preview)
        if (card == null) { card = views.apply(this, parent); parent.addView(card) }
        else views.reapply(this, card)
        card?.findViewById<View>(ServiceR.id.aster_node_area)?.setOnClickListener {
            findViewById<ScrollView>(R.id.aster_home_scroll).smoothScrollTo(0, findViewById<View>(R.id.aster_nodes_section).top)
        }
        // The in-app switch calls the controller directly. Only the launcher uses PendingIntents.
        card?.findViewById<View>(ServiceR.id.aster_power)?.apply {
            setOnClickListener { toggle() }
            isEnabled = pendingTarget == null
            alpha = if (pendingTarget == null) 1f else 0.5f
        }
        val message = when (pendingTarget) {
            true -> R.string.aster_starting
            false -> R.string.aster_stopping
            null -> if (state.ready) R.string.aster_home_online
                else if (state.running) R.string.aster_starting else R.string.aster_home_offline
        }
        findViewById<TextView>(R.id.aster_home_status).setText(message)
        if (pendingTarget != null) {
            card?.findViewById<TextView>(ServiceR.id.aster_status)?.setText(message)
            card?.findViewById<TextView>(ServiceR.id.aster_subtitle)?.setText(message)
        }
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
    override fun onDestroy() { cancel(); super.onDestroy() }
    private fun open(activity: Class<out Activity>) = startActivity(Intent(this, activity))
    private fun addWidget() {
        if (Build.VERSION.SDK_INT >= 26 && AppWidgetManager.getInstance(this).isRequestPinAppWidgetSupported) {
            AppWidgetManager.getInstance(this).requestPinAppWidget(ConnectionWidget.component(this), null, null)
        } else Toast.makeText(this, R.string.aster_add_widget_hint, Toast.LENGTH_LONG).show()
    }
}
