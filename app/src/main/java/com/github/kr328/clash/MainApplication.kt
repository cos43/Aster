package com.github.kr328.clash

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import com.github.kr328.clash.service.widget.ConnectionWidget
import com.github.kr328.clash.common.Global
import com.github.kr328.clash.common.compat.currentProcessName
import com.github.kr328.clash.common.log.Log
import com.github.kr328.clash.remote.Remote
import com.github.kr328.clash.service.util.sendServiceRecreated
import com.github.kr328.clash.util.clashDir
import java.io.File
import java.io.FileOutputStream

@Suppress("unused")
class MainApplication : Application() {

    override fun attachBaseContext(base: Context?) {
        super.attachBaseContext(base)

        Global.init(this)
    }

    override fun onCreate() {
        super.onCreate()

        val processName = currentProcessName
        lastNight = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK

        Log.d("Process $processName started")

        if (processName == packageName) {
            Remote.launch()
        } else {
            // Only the service process owns the core. Never copy these assets on the UI thread
            // or race another process deleting a database while the core opens it.
            extractGeoFiles()
            sendServiceRecreated()
        }
    }

    private var lastNight = 0
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val night = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        if (night != lastNight) {
            lastNight = night
            ConnectionWidget.requestUpdate(this)
        }
    }

    private fun extractGeoFiles() {
        clashDir.mkdirs()
        val updateDate = packageManager.getPackageInfo(packageName, 0).lastUpdateTime
        for (name in listOf("geoip.metadb", "geosite.dat", "ASN.mmdb", "BundleMRS.7z")) {
            val target = File(clashDir, name)
            if (target.length() > 0 && target.lastModified() >= updateDate) continue
            val staging = File(clashDir, ".$name.tmp")
            assets.open(name).use { input ->
                FileOutputStream(staging).use { output -> input.copyTo(output, 65536) }
            }
            check(staging.renameTo(target)) { "Could not install $name" }
        }
    }

    fun finalize() {
        Global.destroy()
    }
}
