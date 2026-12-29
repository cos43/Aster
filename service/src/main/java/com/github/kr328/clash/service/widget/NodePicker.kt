package com.github.kr328.clash.service.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import android.widget.Toast
import com.github.kr328.clash.core.model.TunnelState
import com.github.kr328.clash.service.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** A snapshot per open widget. Traffic refreshes must not move rows under a user's finger. */
internal object NodePicker {
    const val ACTION = "io.github.cos43.aster.widget.PICK"
    private const val INDEX = "row"
    private data class Page(
        val profile: String, val groups: List<JSONObject>, val group: JSONObject?,
        val token: String = UUID.randomUUID().toString()
    ) {
        val rows = group?.getJSONArray("nodes")?.objects() ?: groups
    }
    private val pages = ConcurrentHashMap<Int, Page>()
    fun close(id: Int) { pages.remove(id) }
    fun showing(id: Int, profile: String?): Boolean {
        val page = pages[id] ?: return false
        if (profile == page.profile) return true
        close(id)
        return false
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
    private fun route(context: Context, id: Int, verb: String, token: String = "") =
        Intent(context, ConnectionWidget::class.java).setAction(ACTION)
            .setData(Uri.Builder().scheme("aster-widget").authority(id.toString())
                .appendPath(verb).appendQueryParameter("page", token).build())

    fun open(context: Context, id: Int): PendingIntent = PendingIntent.getBroadcast(
        context, id, route(context, id, "open"), PendingIntent.FLAG_IMMUTABLE)

    private suspend fun notify(context: Context, message: String) = withContext(Dispatchers.Main) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    suspend fun handle(context: Context, intent: Intent) {
        val uri = intent.data ?: return
        val id = uri.authority?.toIntOrNull() ?: return
        if (id !in AppWidgetManager.getInstance(context).getAppWidgetIds(ConnectionWidget.component(context))) return
        if (uri.lastPathSegment == "open" || uri.lastPathSegment == "refresh") {
            val previous = if (uri.lastPathSegment == "refresh") pages[id] else null
            if (previous != null && previous.token != uri.getQueryParameter("page")) return
            close(id)
            val data = HomeProxyRepository.read(context)
            val all = JSONArray(data.getString("groups") ?: "[]").objects()
            val groups = all.filter { it.getString("type") == "Selector" && it.getJSONArray("nodes").length() > 0 }
            if (groups.isEmpty()) {
                notify(context, context.getString(if (all.isEmpty() && !data.getBoolean("live"))
                    R.string.aster_picker_empty else R.string.aster_picker_auto))
                return
            }
            val global = ConnectionWidget.snapshot(context).mode == TunnelState.Mode.Global
            val group = if (previous != null && previous.group == null) null
                else groups.firstOrNull { it.getString("name") == previous?.group?.getString("name") }
                    ?: groups.firstOrNull { (it.getString("name") == "GLOBAL") == global } ?: groups.first()
            show(context, id, Page(data.getString("profile") ?: return, groups, group))
            return
        }
        val page = pages[id] ?: return
        if (uri.getQueryParameter("page") != page.token) return
        when (uri.lastPathSegment) {
            "done" -> close(id)
            "groups" -> show(context, id, Page(page.profile, page.groups, null))
            "select" -> {
                val row = page.rows.getOrNull(intent.getIntExtra(INDEX, -1)) ?: return
                if (page.group == null) {
                    show(context, id, Page(page.profile, page.groups, row))
                    return
                }
                close(id)
                val name = row.getString("name")
                // Revalidate the active profile, group type and node against the latest data.
                val result = HomeProxyRepository.select(context, Bundle().apply {
                    putString("profile", page.profile)
                    putString("group", page.group.getString("name"))
                    putString("node", name)
                })
                notify(context, if (result.getBoolean("selected"))
                    context.getString(R.string.aster_picker_selected, name)
                else context.getString(R.string.aster_picker_stale))
            }
        }
    }

    private fun show(context: Context, id: Int, page: Page) {
        val views = RemoteViews(context.packageName, R.layout.aster_picker)
        fun button(verb: String) = PendingIntent.getBroadcast(context, id,
            route(context, id, verb, page.token), PendingIntent.FLAG_IMMUTABLE)
        views.setTextViewText(R.id.aster_picker_title,
            page.group?.getString("name") ?: context.getString(R.string.aster_picker_groups))
        if (page.group != null && page.groups.size > 1) {
            views.setTextViewCompoundDrawables(R.id.aster_picker_title, 0, 0, R.drawable.aster_chevron, 0)
            views.setOnClickPendingIntent(R.id.aster_picker_title, button("groups"))
        } else {
            views.setTextViewCompoundDrawables(R.id.aster_picker_title, 0, 0, 0, 0)
        }
        views.setOnClickPendingIntent(R.id.aster_picker_done, button("done"))
        views.setOnClickPendingIntent(R.id.aster_refresh, button("refresh"))
        val profiles = Intent().setClassName(context.packageName, "com.github.kr328.clash.ProfilesActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        views.setOnClickPendingIntent(R.id.aster_widget_profiles,
            PendingIntent.getActivity(context, 5, profiles, PendingIntent.FLAG_IMMUTABLE))
        views.setInt(R.id.aster_picker_list, "setNumColumns", if (page.group == null) 1 else 2)
        val rows = route(context, id, "select", page.token)
        // A collection needs a fill-in intent. Only an index into this exact snapshot is accepted.
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        views.setPendingIntentTemplate(R.id.aster_picker_list, PendingIntent.getBroadcast(context, id, rows, flags))
        views.setRemoteAdapter(R.id.aster_picker_list, Intent(context, NodeListService::class.java).setData(rows.data))
        pages[id] = page
        AppWidgetManager.getInstance(context).updateAppWidget(id, views)
    }

    fun factory(context: Context, uri: Uri?) = object : RemoteViewsService.RemoteViewsFactory {
        private val page = uri?.authority?.toIntOrNull()?.let { pages[it] }
            ?.takeIf { it.token == uri.getQueryParameter("page") }
        override fun onCreate() {}
        override fun onDestroy() {}
        override fun onDataSetChanged() {}
        override fun getCount() = page?.rows?.size ?: 0
        override fun getLoadingView(): RemoteViews? = null
        override fun getViewTypeCount() = 1
        override fun getItemId(position: Int) = position.toLong()
        override fun hasStableIds() = false
        override fun getViewAt(position: Int): RemoteViews? {
            val item = page?.rows?.getOrNull(position) ?: return null
            val name = item.getString("name")
            val selected = page.group?.getString("selected") == name
            val delay = item.optInt("delay")
            val detail = when {
                page.group == null -> item.optString("selected")
                delay in 1..65534 -> "$delay ms"
                delay == 65535 -> context.getString(R.string.aster_widget_timeout)
                else -> ""
            }
            return RemoteViews(context.packageName, R.layout.aster_picker_row).apply {
                setTextViewText(R.id.aster_row_label, name)
                setTextViewText(R.id.aster_row_hint, detail)
                setViewVisibility(R.id.aster_row_hint, if (detail.isEmpty()) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.aster_row_check, if (selected) View.VISIBLE else View.GONE)
                setTextColor(R.id.aster_row_label, ContextCompat.getColor(context, if (selected) R.color.vela_down else R.color.vela_ink))
                setTextColor(R.id.aster_row_hint, ContextCompat.getColor(context, if (selected) R.color.vela_down else R.color.vela_muted))
                setInt(R.id.aster_row, "setBackgroundResource", if (selected) R.drawable.aster_mode_selected else R.drawable.aster_mode_track)
                setOnClickFillInIntent(R.id.aster_row, Intent().putExtra(INDEX, position))
            }
        }
    }
}

class NodeListService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent) = NodePicker.factory(applicationContext, intent.data)
}
