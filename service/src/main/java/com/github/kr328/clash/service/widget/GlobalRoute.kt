package com.github.kr328.clash.service.widget

import android.content.Context
import com.github.kr328.clash.core.Clash
import com.github.kr328.clash.core.model.ProxySort
import com.github.kr328.clash.service.data.Selection
import com.github.kr328.clash.service.data.SelectionDao
import com.github.kr328.clash.service.store.ServiceStore

object GlobalRoute {
    /** A fresh GLOBAL selector defaults to DIRECT even when Rule mode uses a proxy group. */
    fun useProxyGroupIfDirect(context: Context) {
        val global = Clash.queryGroup("GLOBAL", ProxySort.Default)
        if (global.now != "DIRECT" && global.now.isNotBlank()) return
        val proxy = global.proxies.firstOrNull { it.isGroup && it.name != "GLOBAL" }
            ?: global.proxies.firstOrNull { it.name !in setOf("DIRECT", "REJECT", "REJECT-DROP", "PASS") }
            ?: return
        if (Clash.patchSelector("GLOBAL", proxy.name)) {
            ServiceStore(context).activeProfile?.let { SelectionDao().setSelected(Selection(it, "GLOBAL", proxy.name)) }
        }
    }
}
