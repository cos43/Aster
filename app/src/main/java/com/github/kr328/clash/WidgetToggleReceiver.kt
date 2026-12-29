package com.github.kr328.clash

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.service.StatusProvider
import com.github.kr328.clash.service.widget.ConnectionWidget
import com.github.kr328.clash.util.startClashService
import com.github.kr328.clash.util.stopClashService

/** User-initiated widget broadcasts can start the VPN foreground service without a window. */
class WidgetToggleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ConnectionWidget.ACTION_TOGGLE) return
        try {
            // This private IPC call also checks that the selected profile still exists.
            // Keep the start in this callback to retain Android's widget interaction exemption.
            val state = context.contentResolver.call(
                Uri.parse("content://${context.packageName}.status"),
                StatusProvider.METHOD_WIDGET_STATE, null, null
            ) ?: return refreshForSetup(context)
            if (state.getBoolean("running")) {
                context.stopClashService()
            } else if (!state.getBoolean("hasProfile") || context.startClashService() != null) {
                // Consent/profile may have changed since the launcher cached its PendingIntent.
                // Rebind to a direct setup Activity for the next tap; never launch a trampoline.
                refreshForSetup(context)
            }
        } catch (e: Exception) {
            Log.w("Widget toggle failed", e)
            ConnectionWidget.requestUpdate(context)
            Toast.makeText(context, R.string.aster_control_error, Toast.LENGTH_LONG).show()
        }
    }
    private fun refreshForSetup(context: Context) {
        ConnectionWidget.requestUpdate(context)
        Toast.makeText(context, R.string.aster_widget_setup_again, Toast.LENGTH_LONG).show()
    }
}
