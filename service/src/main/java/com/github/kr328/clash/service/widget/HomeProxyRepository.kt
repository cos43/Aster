package com.github.kr328.clash.service.widget

import android.content.Context
import android.os.Bundle
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.data.ImportedDao
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.store.ServiceStore
import com.github.kr328.clash.service.util.importedDir
import org.json.JSONArray
import org.json.JSONObject

/** Node metadata only; the private cache contains no subscription URL or proxy credentials. */
object HomeProxyRepository {
    suspend fun read(context: Context): Bundle {
        val id = ServiceStore(context).activeProfile ?: return empty()
        if (ImportedDao().queryByUUID(id) == null) return empty()
        val key = "$id:${context.importedDir.resolve(id.toString()).resolve("config.yaml").lastModified()}"
        val prefs = context.getSharedPreferences("home_proxy_cache", Context.MODE_PRIVATE)
        val live = StatusProvider.serviceRunning && StatusProvider.currentProfile != null
        val groups: JSONArray
        if (live) {
            groups = JSONArray()
            for (name in Clash.queryGroupNames(false)) {
                val group = Clash.queryGroup(name, ProxySort.Default)
                if (group.proxies.isEmpty()) continue
                val nodes = JSONArray()
                group.proxies.forEach {
                    nodes.put(JSONObject().put("name", it.name).put("type", it.type)
                        .put("delay", it.delay).put("group", it.isGroup))
                }
                groups.put(JSONObject().put("name", name).put("type", group.type)
                    .put("selected", group.now).put("nodes", nodes))
            }
            prefs.edit().putString("key", key).putString("groups", groups.toString()).apply()
        } else {
            groups = if (prefs.getString("key", null) == key)
                runCatching { JSONArray(prefs.getString("groups", "[]")) }.getOrDefault(JSONArray())
            else JSONArray()
            val selections = SelectionDao().querySelections(id).associate { it.proxy to it.selected }
            for (i in 0 until groups.length()) {
                val group = groups.getJSONObject(i)
                selections[group.getString("name")]?.let { group.put("selected", it) }
            }
        }
        return Bundle().apply {
            putString("profile", id.toString()); putString("groups", groups.toString()); putBoolean("live", live)
        }
    }

    suspend fun select(context: Context, request: Bundle): Bundle {
        val id = ServiceStore(context).activeProfile ?: return result(false)
        if (request.getString("profile") != id.toString()) return result(false)
        val groupName = request.getString("group") ?: return result(false)
        val nodeName = request.getString("node") ?: return result(false)
        val data = read(context)
        val groups = JSONArray(data.getString("groups") ?: "[]")
        val group = (0 until groups.length()).map { groups.getJSONObject(it) }
            .firstOrNull { it.getString("name") == groupName && it.getString("type") == "Selector" }
            ?: return result(false)
        val nodes = group.getJSONArray("nodes")
        if ((0 until nodes.length()).none { nodes.getJSONObject(it).getString("name") == nodeName }) return result(false)
        if (data.getBoolean("live") && !Clash.patchSelector(groupName, nodeName)) return result(false)
        SelectionDao().setSelected(Selection(id, groupName, nodeName))
        ConnectionWidget.requestUpdate(context)
        return result(true)
    }
    private fun empty() = Bundle().apply { putString("groups", "[]"); putBoolean("live", false) }
    private fun result(selected: Boolean) = Bundle().apply { putBoolean("selected", selected) }
}
