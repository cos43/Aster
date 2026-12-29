package com.github.kr328.clash.service.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.VpnService
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.RemoteViews
import android.widget.Toast
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.service.R
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.data.ImportedDao
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.sendOverrideChanged
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Runs beside the core in :background, so widget state never depends on a visible Activity. */
class ConnectionWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context)
    override fun onEnabled(context: Context) = refresh(context)
    override fun onRestored(context: Context, old: IntArray, new: IntArray) = refresh(context)

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_LOCALE_CHANGED, Intent.ACTION_MY_PACKAGE_REPLACED -> refresh(context)
            ACTION_REFRESH, ACTION_MODE -> {
                val pending = goAsync()
                scope.launch {
                    try {
                        withTimeout(8000) {
                            if (intent.action == ACTION_MODE) {
                                val mode = when (intent.getStringExtra("mode")) {
                                    "rule" -> TunnelState.Mode.Rule
                                    "global" -> TunnelState.Mode.Global
                                    "direct" -> TunnelState.Mode.Direct
                                    else -> return@withTimeout
                                }
                                if (mode == TunnelState.Mode.Global && StatusProvider.serviceRunning) {
                                    GlobalRoute.useProxyGroupIfDirect(context)
                                }
                                // Preserve DNS, ports and other persistent user overrides.
                                val override = Clash.queryOverride(Clash.OverrideSlot.Persist)
                                override.mode = mode
                                Clash.patchOverride(Clash.OverrideSlot.Persist, override)
                                context.sendOverrideChanged()
                                delay(250)
                            }
                            updateAll(context)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w("Widget action failed", e)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, R.string.aster_widget_error, Toast.LENGTH_SHORT).show()
                        }
                    } finally { pending.finish() }
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    private fun refresh(context: Context) {
        val pending = goAsync()
        scope.launch {
            try { withTimeout(8000) { updateAll(context) } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Log.w("Widget refresh failed", e) }
            finally { pending.finish() }
        }
    }

    companion object {
        const val ACTION_TOGGLE = "io.github.cos43.aster.widget.TOGGLE"
        const val ACTION_REFRESH = "io.github.cos43.aster.widget.REFRESH"
        const val ACTION_MODE = "io.github.cos43.aster.widget.MODE"
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val updateMutex = Mutex()
        private val activeColor = Color.rgb(18, 37, 58)
        private val mutedColor = Color.rgb(95, 119, 142)

        fun component(context: Context) = ComponentName(context, ConnectionWidget::class.java)
        fun hasWidgets(context: Context) = AppWidgetManager.getInstance(context).getAppWidgetIds(component(context)).isNotEmpty()
        fun requestUpdate(context: Context) {
            if (hasWidgets(context)) context.sendBroadcast(Intent(context, ConnectionWidget::class.java).setAction(ACTION_REFRESH))
        }

        suspend fun snapshot(context: Context): WidgetState {
            val active = ServiceStore(context).activeProfile
            val profile = active?.let { ImportedDao().queryByUUID(it)?.name }
            val running = StatusProvider.serviceRunning
            val loaded = running && StatusProvider.currentProfile != null
            val mode = if (loaded) Clash.queryTunnelState().mode else
                Clash.queryOverride(Clash.OverrideSlot.Persist).mode ?: TunnelState.Mode.Rule
            if (!loaded) return WidgetState(
                title = profile ?: context.getString(R.string.aster_widget_name),
                subtitle = context.getString(if (running) R.string.aster_connecting else if (profile == null) R.string.aster_import_first else R.string.aster_disconnected),
                mode = mode, running = running, hasProfile = profile != null
            )
            val selection = selectedNode(mode)
            val now = Clash.queryTrafficNow()
            val total = Clash.queryTrafficTotal()
            return WidgetState(
                title = selection.first.ifBlank { StatusProvider.currentProfile ?: "Aster" },
                subtitle = profile ?: context.getString(R.string.aster_connected),
                mode = mode, running = true, ready = true, hasProfile = profile != null, delay = selection.second,
                downloaded = WidgetFormatting.download(total), uploaded = WidgetFormatting.upload(total),
                downRate = WidgetFormatting.download(now), upRate = WidgetFormatting.upload(now)
            )
        }

        /** Follow nested selectors without treating a group name as an actual node. */
        private fun selectedNode(mode: TunnelState.Mode): Pair<String, Int> {
            if (mode == TunnelState.Mode.Direct) return "DIRECT" to 0
            val groups = Clash.queryGroupNames(false)
            var groupName = if (mode == TunnelState.Mode.Global) "GLOBAL" else
                groups.firstOrNull { it != "GLOBAL" } ?: "GLOBAL"
            val visited = mutableSetOf<String>()
            repeat(12) {
                if (!visited.add(groupName)) return groupName to 0
                val group = Clash.queryGroup(groupName, ProxySort.Default)
                val selected = group.proxies.firstOrNull { it.name == group.now }
                    ?: return group.now.ifBlank { groupName } to 0
                if (!selected.isGroup) return selected.name to selected.delay
                groupName = selected.name
            }
            return groupName to 0
        }

        suspend fun updateAll(context: Context) = updateMutex.withLock {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(component(context))
            if (ids.isEmpty()) return@withLock
            val state = snapshot(context)
            for (id in ids) manager.updateAppWidget(id, views(context, state, manager.getAppWidgetOptions(id)))
        }

        fun views(context: Context, state: WidgetState, options: Bundle = Bundle()): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.aster_connection_widget)
            views.setInt(R.id.aster_card, "setBackgroundResource", if (state.running) R.drawable.aster_widget_background else R.drawable.aster_widget_background_off)
            views.setTextViewText(R.id.aster_node, state.title)
            views.setTextViewText(R.id.aster_subtitle, state.subtitle)
            views.setTextViewText(R.id.aster_down_total, "↓  ${WidgetFormatting.bytes(state.downloaded)}")
            views.setTextViewText(R.id.aster_up_total, "↑  ${WidgetFormatting.bytes(state.uploaded)}")
            views.setTextViewText(R.id.aster_down_rate, "↓  ${WidgetFormatting.rate(state.downRate)}")
            views.setTextViewText(R.id.aster_up_rate, "↑  ${WidgetFormatting.rate(state.upRate)}")
            views.setTextViewText(R.id.aster_status, context.getString(if (state.ready) R.string.aster_connected else if (state.running) R.string.aster_connecting else R.string.aster_disconnected))
            views.setTextViewText(R.id.aster_latency, if (state.delay in 1..65534) "${state.delay} ms" else "— ms")
            views.setImageViewResource(R.id.aster_power, if (state.running) R.drawable.aster_power_on else R.drawable.aster_power_off)
            views.setContentDescription(R.id.aster_power, context.getString(if (state.running) R.string.aster_disconnect else R.string.aster_connect))
            // Routine toggles never launch an Activity. Consent/setup keeps a direct Activity
            // PendingIntent, so Android can show its permission screen without a trampoline.
            val backgroundToggle = state.running || (state.hasProfile && VpnService.prepare(context) == null)
            val power = if (backgroundToggle) PendingIntent.getBroadcast(
                context, 100,
                Intent(ACTION_TOGGLE).setComponent(ComponentName(context.packageName, "com.github.kr328.clash.WidgetToggleReceiver")),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ) else activity(context, 1, "com.github.kr328.clash.WidgetControlActivity")
            views.setOnClickPendingIntent(R.id.aster_power, power)
            views.setOnClickPendingIntent(R.id.aster_node_area, activity(context, 2, "com.github.kr328.clash.AsterActivity"))
            views.setOnClickPendingIntent(R.id.aster_card, activity(context, 3, "com.github.kr328.clash.AsterActivity"))
            views.setOnClickPendingIntent(R.id.aster_refresh, broadcast(context, 4, ACTION_REFRESH))
            val modes = listOf(Triple(R.id.aster_rule, TunnelState.Mode.Rule, "rule"), Triple(R.id.aster_global, TunnelState.Mode.Global, "global"), Triple(R.id.aster_direct, TunnelState.Mode.Direct, "direct"))
            modes.forEachIndexed { i, (view, mode, name) ->
                val label = context.getString(when (mode) {
                    TunnelState.Mode.Global -> R.string.aster_mode_global
                    TunnelState.Mode.Direct -> R.string.aster_mode_direct
                    else -> R.string.aster_mode_rule
                })
                val selected = state.mode == mode
                val text = SpannableString(label + if (selected) "\n▴" else "\n ")
                if (selected) text.setSpan(ForegroundColorSpan(Color.rgb(7, 139, 255)), label.length + 1, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                views.setTextViewText(view, text)
                views.setTextColor(view, if (selected) activeColor else mutedColor)
                views.setContentDescription(view, label + if (selected) context.getString(R.string.aster_selected) else "")
                views.setOnClickPendingIntent(view, broadcast(context, 10 + i, ACTION_MODE, name))
            }
            // Narrow launchers get a readable two-column layout, never clipped status labels.
            val landscape = context.resources.configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val width = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH else AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 300)
            views.setViewVisibility(R.id.aster_status_column, if (width < 280) View.GONE else View.VISIBLE)
            val height = options.getInt(if (landscape) AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT else AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 160)
            views.setViewVisibility(R.id.aster_subtitle, if (height < 145) View.GONE else View.VISIBLE)
            return views
        }
        private fun activity(context: Context, request: Int, name: String): PendingIntent = PendingIntent.getActivity(
            context, request, Intent().setComponent(ComponentName(context.packageName, name)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        private fun broadcast(context: Context, request: Int, action: String, mode: String? = null): PendingIntent = PendingIntent.getBroadcast(
            context, request, Intent(context, ConnectionWidget::class.java).setAction(action).putExtra("mode", mode),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

data class WidgetState(
    val title: String, val subtitle: String, val mode: TunnelState.Mode,
    val running: Boolean, val ready: Boolean = false, val hasProfile: Boolean = false, val delay: Int = 0,
    val downloaded: Long = 0, val uploaded: Long = 0, val downRate: Long = 0, val upRate: Long = 0
) {
    fun toBundle() = Bundle().apply {
        putString("title", title); putString("subtitle", subtitle); putString("mode", mode.name)
        putBoolean("running", running); putBoolean("ready", ready); putBoolean("hasProfile", hasProfile); putInt("delay", delay)
        putLong("downloaded", downloaded); putLong("uploaded", uploaded)
        putLong("downRate", downRate); putLong("upRate", upRate)
    }
    companion object {
        fun fromBundle(bundle: Bundle) = WidgetState(
            bundle.getString("title") ?: "Aster", bundle.getString("subtitle") ?: "",
            runCatching { TunnelState.Mode.valueOf(bundle.getString("mode") ?: "Rule") }.getOrDefault(TunnelState.Mode.Rule),
            bundle.getBoolean("running"), bundle.getBoolean("ready"), bundle.getBoolean("hasProfile"), bundle.getInt("delay"),
            bundle.getLong("downloaded"), bundle.getLong("uploaded"), bundle.getLong("downRate"), bundle.getLong("upRate")
        )
    }
}
