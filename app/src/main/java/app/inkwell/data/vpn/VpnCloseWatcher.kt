package app.inkwell.data.vpn

import android.app.Service
import android.content.Intent
import android.os.IBinder
import app.inkwell.InkwellApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Runs while Inkwell VPN is up only to notice the app being swiped away from recents,
 * so the tunnel goes down with the app instead of lingering.
 */
class VpnCloseWatcher : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    override fun onTaskRemoved(rootIntent: Intent?) {
        runCatching {
            val vpn = (application as InkwellApp).container.vpn
            runBlocking(Dispatchers.IO) { withTimeoutOrNull(3_000) { vpn.disconnect() } }
        }
        stopSelf()
    }
}
