package com.github.kr328.clash

import android.app.Activity
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import org.json.JSONObject
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONArray

/** Homepage node list. VPN state rendering never waits for node or health-check work. */
class HomeProxyPanel(
    private val activity: Activity,
    private val scope: CoroutineScope,
    private val display: (JSONObject) -> Unit,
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

    fun start() {
        refresh()
        updates = scope.launch {
            launch { while (isActive) { delay(3000); refresh() } }
            while (isActive) {
                refreshes.receive()
                try {
                    val (bundle, fresh) = withContext(Dispatchers.IO) {
                        val result = activity.contentResolver.call(endpoint, StatusProvider.METHOD_HOME_PROXIES, null, null)
                            ?: return@withContext null
                        val array = JSONArray(result.getString("groups") ?: "[]")
                        val fresh = (0 until array.length()).map { i ->
                            val g = array.getJSONObject(i)
                            val nodes = g.getJSONArray("nodes")
                            Group(g.getString("name"), g.getString("type"), g.getString("selected"),
                                (0 until nodes.length()).map { j ->
                                    val n = nodes.getJSONObject(j)
                                    Node(n.getString("name"), n.getString("type"), n.optInt("delay"))
                                })
                        }
                        result to fresh
                    } ?: continue
                    if (profile != bundle.getString("profile")) activeGroup = null
                    profile = bundle.getString("profile")
                    groups = fresh
                    live = bundle.getBoolean("live")
                    if (groups.none { it.name == activeGroup }) activeGroup = groups.firstOrNull { it.name != "GLOBAL" }?.name ?: groups.firstOrNull()?.name
                    render()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (groups.isEmpty()) {
                        renderedKey = null
                        display(JSONObject().put("error", true))
                    }
                }
            }
        }
    }
    fun stop() { updates?.cancel(); operation?.cancel(); testing = false; selecting = null; renderedKey = null }
    fun refresh() { refreshes.trySend(Unit) }

    private fun render() {
        val key = listOf(groups, activeGroup, profile, live, selecting, testing)
        if (renderedKey == key) return
        renderedKey = key
        val group = groups.firstOrNull { it.name == activeGroup }
        val nodes = JSONArray()
        group?.nodes?.forEach { node ->
            nodes.put(JSONObject().put("name", node.name).put("type", node.type).put("delay", node.delay))
        }
        display(JSONObject().put("groups", JSONArray(groups.map { it.name })).put("active", activeGroup)
            .put("nodes", nodes).put("selected", group?.selected).put("live", live)
            .put("manual", group?.type == "Selector").put("testing", testing).put("switching", selecting))
    }

    fun chooseGroup(name: String) {
        if (groups.any { it.name == name }) {
            activeGroup = name
            render()
        }
    }

    fun chooseNode(name: String) {
        val group = groups.firstOrNull { it.name == activeGroup } ?: return
        if (group.type != "Selector" || selecting != null || name == group.selected) return
        select(group, group.nodes.firstOrNull { it.name == name } ?: return)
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
    fun test() {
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
}
