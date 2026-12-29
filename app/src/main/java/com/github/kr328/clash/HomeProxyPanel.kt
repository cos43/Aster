package com.github.kr328.clash

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray

/** Homepage node list. VPN state rendering never waits for node or health-check work. */
class HomeProxyPanel(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val onSelectionChanged: () -> Unit,
) {
    private data class Node(val name: String, val type: String, val delay: Int)
    private data class Group(val name: String, val type: String, val selected: String, val nodes: List<Node>)
    private val refreshes = Channel<Unit>(Channel.CONFLATED)
    private var updates: Job? = null
    private var operation: Job? = null
    private var groups: List<Group> = emptyList()
    private var profile: String? = null
    private var activeGroup: String? = null
    private var live = false
    private var selecting: String? = null
    private var testing = false
    private var renderedKey: Any? = null
    private val endpoint get() = Uri.parse("content://${activity.packageName}.status")

    init { activity.findViewById<View>(R.id.aster_nodes_test).setOnClickListener { test() } }

    fun start() {
        refresh()
        updates = scope.launch {
            launch { while (isActive) { delay(3000); refresh() } }
            while (isActive) {
                refreshes.receive()
                try {
                    val bundle = withContext(Dispatchers.IO) {
                        activity.contentResolver.call(endpoint, StatusProvider.METHOD_HOME_PROXIES, null, null)
                    } ?: continue
                    val array = JSONArray(bundle.getString("groups") ?: "[]")
                    val fresh = (0 until array.length()).map { i ->
                        val g = array.getJSONObject(i)
                        val nodes = g.getJSONArray("nodes")
                        Group(g.getString("name"), g.getString("type"), g.getString("selected"),
                            (0 until nodes.length()).map { j ->
                                val n = nodes.getJSONObject(j)
                                Node(n.getString("name"), n.getString("type"), n.optInt("delay"))
                            })
                    }
                    if (profile != bundle.getString("profile")) activeGroup = null
                    profile = bundle.getString("profile")
                    groups = fresh
                    live = bundle.getBoolean("live")
                    if (groups.none { it.name == activeGroup }) activeGroup = groups.firstOrNull { it.name != "GLOBAL" }?.name ?: groups.firstOrNull()?.name
                    render()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (groups.isEmpty()) activity.findViewById<TextView>(R.id.aster_nodes_hint).setText(R.string.aster_nodes_retry)
                }
            }
        }
    }
    fun stop() { updates?.cancel(); operation?.cancel(); testing = false; selecting = null; renderedKey = null }
    fun refresh() { refreshes.trySend(Unit) }

    private fun render() {
        val key = listOf(groups, activeGroup, live, selecting, testing)
        if (renderedKey == key) return
        renderedKey = key
        val group = groups.firstOrNull { it.name == activeGroup }
        activity.findViewById<TextView>(R.id.aster_nodes_hint).setText(when {
            group == null -> R.string.aster_nodes_empty
            !live -> R.string.aster_nodes_cached
            group.type != "Selector" -> R.string.aster_nodes_auto
            else -> R.string.aster_nodes_live
        })
        activity.findViewById<TextView>(R.id.aster_nodes_test).apply {
            setText(if (testing) R.string.aster_testing_nodes else R.string.aster_test_nodes)
            isEnabled = live && group != null && !testing
            alpha = if (isEnabled) 1f else 0.45f
        }
        val tabs = activity.findViewById<LinearLayout>(R.id.aster_node_groups)
        tabs.removeAllViews()
        tabs.visibility = if (groups.size > 1) View.VISIBLE else View.GONE
        groups.forEach { item ->
            tabs.addView(TextView(activity).apply {
                text = item.name; textSize = 13f; gravity = Gravity.CENTER
                setPadding(dp(14), 0, dp(14), 0)
                setTextColor(if (item.name == activeGroup) Color.WHITE else Color.rgb(96, 124, 150))
                background = background(if (item.name == activeGroup) Color.rgb(7, 139, 255) else Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(-2, dp(38)).apply { marginEnd = dp(8); bottomMargin = dp(10) }
                setOnClickListener { activeGroup = item.name; render() }
            })
        }
        val grid = activity.findViewById<LinearLayout>(R.id.aster_node_grid)
        grid.removeAllViews()
        group?.nodes?.chunked(2)?.forEach { row ->
            grid.addView(LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }
                row.forEachIndexed { index, node -> addView(cell(group, node), LinearLayout.LayoutParams(0, -1, 1f).apply {
                    if (index == 0) marginEnd = dp(5) else marginStart = dp(5)
                }) }
                if (row.size == 1) addView(View(activity), LinearLayout.LayoutParams(0, 1, 1f).apply { marginStart = dp(5) })
            })
        }
    }

    private fun cell(group: Group, node: Node): View {
        val selected = group.selected == node.name
        val foreground = if (selected) Color.WHITE else Color.rgb(18, 37, 58)
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            minimumHeight = dp(102); setPadding(dp(14), dp(14), dp(14), dp(12))
            background = background(if (selected) Color.rgb(7, 139, 255) else Color.WHITE)
            addView(TextView(activity).apply {
                text = node.name; textSize = 14f; setTextColor(foreground)
                setTypeface(null, Typeface.BOLD); maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(LinearLayout(activity).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(TextView(activity).apply {
                    text = if (selecting == node.name) activity.getString(R.string.aster_selecting_node) else node.type
                    textSize = 11f; maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setTextColor(if (selected) Color.rgb(225, 241, 255) else Color.rgb(96, 124, 150))
                }, LinearLayout.LayoutParams(0, -2, 1f))
                addView(TextView(activity).apply {
                    text = when (node.delay) { 0 -> "— ms"; 65535 -> activity.getString(R.string.aster_node_timeout); else -> "${node.delay} ms" }
                    textSize = 11f
                    setTextColor(if (selected) Color.WHITE else when {
                        node.delay == 0 -> Color.rgb(127, 150, 170)
                        node.delay < 200 -> Color.rgb(32, 151, 114)
                        node.delay < 600 -> Color.rgb(195, 137, 37)
                        else -> Color.rgb(202, 82, 91)
                    })
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10) })
            isEnabled = group.type == "Selector" && selecting == null
            setOnClickListener { if (group.type == "Selector" && selecting == null && !selected) select(group, node) }
            contentDescription = node.name + if (selected) activity.getString(R.string.aster_node_selected) else ""
        }
    }

    private fun select(group: Group, node: Node) {
        val currentProfile = profile ?: return
        selecting = node.name; render()
        operation = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    activity.contentResolver.call(endpoint, StatusProvider.METHOD_SELECT_HOME_PROXY, null, Bundle().apply {
                        putString("profile", currentProfile); putString("group", group.name); putString("node", node.name)
                    })
                }
                if (result?.getBoolean("selected") != true) Toast.makeText(activity, R.string.aster_node_switch_failed, Toast.LENGTH_SHORT).show()
                onSelectionChanged()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(activity, R.string.aster_node_switch_failed, Toast.LENGTH_SHORT).show() }
            finally { selecting = null; renderedKey = null; refresh() }
        }
    }
    private fun test() {
        val group = groups.firstOrNull { it.name == activeGroup } ?: return
        if (!live || testing) return
        testing = true; render()
        operation = scope.launch {
            try { withTimeout(30000) { withClash { healthCheck(group.name) } } }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(activity, R.string.aster_node_test_failed, Toast.LENGTH_SHORT).show() }
            finally { testing = false; renderedKey = null; refresh() }
        }
    }
    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).toInt()
    private fun background(color: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(18).toFloat() }
}
