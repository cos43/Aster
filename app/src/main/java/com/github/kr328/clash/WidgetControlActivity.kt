package com.github.kr328.clash

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.github.kr328.clash.remote.StatusClient
import com.github.kr328.clash.service.widget.ConnectionWidget
import com.github.kr328.clash.util.startClashService
import com.github.kr328.clash.util.stopClashService
import com.github.kr328.clash.util.withProfile
import kotlinx.coroutines.*

/** A direct widget Activity PendingIntent is compatible with Android 12+ launch restrictions. */
class WidgetControlActivity : Activity(), CoroutineScope by MainScope() {
    private var operation: Job? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Android restores the pending VPN consent result to this Activity after recreation.
        awaitingVpn = savedInstanceState?.getBoolean("awaitingVpn") == true
        if (awaitingVpn) return
        toggle()
    }
    private var awaitingVpn = false
    private fun toggle() {
        operation = launch {
            try {
                withTimeout(7000) {
                    if (withContext(Dispatchers.IO) { StatusClient(this@WidgetControlActivity).isRunning() }) {
                        stopClashService()
                        finish()
                        return@withTimeout
                    }
                    val active = withProfile { queryActive() }
                    if (active == null || !active.imported) {
                        Toast.makeText(this@WidgetControlActivity, R.string.aster_choose_profile, Toast.LENGTH_LONG).show()
                        startActivity(Intent(this@WidgetControlActivity, ProfilesActivity::class.java))
                        finish()
                        return@withTimeout
                    }
                    val request = startClashService()
                    if (request == null) finish() else {
                        awaitingVpn = true
                        @Suppress("DEPRECATION")
                        startActivityForResult(request, VPN_REQUEST)
                    }
                }
            } catch (e: TimeoutCancellationException) {
                showError()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showError()
            }
        }
    }
    private fun showError() {
        Toast.makeText(this, R.string.aster_control_error, Toast.LENGTH_LONG).show()
        startActivity(Intent(this, AsterActivity::class.java))
        finish()
    }
    @Deprecated("Platform Activity consent callback")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_REQUEST) {
            awaitingVpn = false
            if (resultCode == RESULT_OK) {
                try { startClashService() } catch (e: Exception) { showError(); return }
            }
            ConnectionWidget.requestUpdate(this)
            finish()
        }
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean("awaitingVpn", awaitingVpn)
        super.onSaveInstanceState(outState)
    }
    override fun onDestroy() { cancel(); super.onDestroy() }
    companion object { private const val VPN_REQUEST = 700 }
}
