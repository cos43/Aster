package com.github.kr328.clash.service.clash.module

import android.app.Service
import android.content.Context
import android.os.PowerManager
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.service.widget.ConnectionWidget
import kotlinx.coroutines.*

/** Only the existing VPN service owns this ticker; the widget adds no foreground service. */
class WidgetModule(service: Service) : Module<Unit>(service) {
    override suspend fun run() {
        val power = service.getSystemService(Context.POWER_SERVICE) as? PowerManager
        try {
            while (currentCoroutineContext().isActive) {
                if (power?.isInteractive != false && ConnectionWidget.hasWidgets(service)) {
                    try { ConnectionWidget.updateAll(service) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Log.w("Widget state unavailable", e) }
                }
                delay(2000)
            }
        } finally { ConnectionWidget.requestUpdate(service) }
    }
}
