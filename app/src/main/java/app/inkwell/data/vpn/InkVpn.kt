package app.inkwell.data.vpn

import android.content.Context
import android.content.Intent
import android.net.VpnService
import com.wireguard.android.backend.GoBackend
import com.wireguard.android.backend.Tunnel
import com.wireguard.config.Config
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Built-in WireGuard tunnel that carries only Inkwell's own traffic (the rest of the phone
 * is untouched). Uses a config the user imports, e.g. a free Proton VPN WireGuard file.
 * The config holds a private key, so it lives in no-backup storage and never leaves the device.
 */
class InkVpn(context: Context) {
    sealed interface State {
        data object Off : State
        data object Connecting : State
        data object On : State
        data class Error(val message: String) : State
    }

    private val app = context.applicationContext
    private val backend by lazy { GoBackend(app) }
    private val file = File(app.noBackupFilesDir, "wireguard.conf")
    private val prefs = app.getSharedPreferences("vpn", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()

    private val _state = MutableStateFlow<State>(State.Off)
    val state: StateFlow<State> = _state

    private val _hasConfig = MutableStateFlow(file.exists())
    val hasConfig: StateFlow<Boolean> = _hasConfig

    private val _configName = MutableStateFlow(prefs.getString("name", null))
    /** Endpoint host of the imported config, shown in settings. */
    val configName: StateFlow<String?> = _configName

    private val _autoFor18 = MutableStateFlow(prefs.getBoolean("auto18", true))
    /** Connect automatically when opening 18+ videos. */
    val autoFor18: StateFlow<Boolean> = _autoFor18
    fun setAutoFor18(v: Boolean) { _autoFor18.value = v; prefs.edit().putBoolean("auto18", v).apply() }

    private val tunnel = object : Tunnel {
        override fun getName() = "inkwell"
        override fun onStateChange(newState: Tunnel.State) {
            _state.value = if (newState == Tunnel.State.UP) State.On else State.Off
        }
    }

    val isOn get() = _state.value == State.On

    init {
        // The tunnel outlives the app process; pick its state back up after a restart.
        if (file.exists()) scope.launch {
            runCatching { if ("inkwell" in backend.runningTunnelNames) { _state.value = State.On; watch(true) } }
        }
    }

    /** Validates and stores a WireGuard config. Returns an error message, or null on success. */
    fun importConfig(text: String): String? {
        val cleaned = restrictToSelf(text)
        val cfg = runCatching { Config.parse(cleaned.byteInputStream()) }.getOrElse {
            return "That doesn't look like a WireGuard config (${it.message ?: "parse error"})."
        }
        if (cfg.peers.isEmpty()) return "The config has no [Peer] section."
        file.writeText(cleaned)
        val endpoint = cfg.peers.firstOrNull()?.endpoint?.orElse(null)?.host
        prefs.edit().putString("name", endpoint).apply()
        _configName.value = endpoint
        _hasConfig.value = true
        if (isOn) scope.launch { disconnect(); connect() }
        return null
    }

    fun removeConfig() {
        scope.launch {
            disconnect()
            file.delete()
            prefs.edit().remove("name").apply()
            _configName.value = null
            _hasConfig.value = false
        }
    }

    /** Non-null when Android still needs the user to approve the VPN; launch it, then call connect(). */
    fun permissionIntent(): Intent? = VpnService.prepare(app)

    suspend fun connect(): Boolean = withContext(Dispatchers.IO) {
        lock.withLock {
            if (isOn) return@withLock true
            if (!file.exists()) { _state.value = State.Error("Import a WireGuard config first."); return@withLock false }
            if (VpnService.prepare(app) != null) { _state.value = State.Error("VPN permission not granted."); return@withLock false }
            _state.value = State.Connecting
            runCatching {
                val cfg = Config.parse(file.inputStream())
                backend.setState(tunnel, Tunnel.State.UP, cfg)
            }.fold(
                onSuccess = { _state.value = State.On; watch(true); true },
                onFailure = { _state.value = State.Error(friendly(it)); false },
            )
        }
    }

    suspend fun disconnect() = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching { backend.setState(tunnel, Tunnel.State.DOWN, null) }
            _state.value = State.Off
            watch(false)
        }
    }

    /** Keeps [VpnCloseWatcher] running while the tunnel is up, so closing the app drops it. */
    private fun watch(on: Boolean) {
        val i = Intent(app, VpnCloseWatcher::class.java)
        runCatching { if (on) app.startService(i) else app.stopService(i) }
    }

    fun toggle(on: Boolean) { scope.launch { if (on) connect() else disconnect() } }

    private fun friendly(t: Throwable): String {
        val msg = t.message.orEmpty()
        return when {
            "VPN_NOT_AUTHORIZED" in msg || "not authorized" in msg.lowercase() ->
                "Android didn't allow the VPN. Another VPN app may be set to always-on."
            "DNS" in msg -> "Couldn't resolve the VPN server. Check the config's Endpoint."
            else -> "VPN failed to start: ${msg.ifBlank { t.javaClass.simpleName }}"
        }
    }

    /** Forces the tunnel to carry only this app: drops any app rules and adds ours. */
    private fun restrictToSelf(text: String): String {
        val out = StringBuilder()
        var inInterface = false
        var added = false
        for (raw in text.replace("\r", "").lines()) {
            val line = raw.trim()
            if (line.startsWith("[")) {
                if (inInterface && !added) { out.appendLine("IncludedApplications = ${app.packageName}"); added = true }
                inInterface = line.equals("[Interface]", ignoreCase = true)
            }
            val key = line.substringBefore('=').trim().lowercase()
            if (key == "includedapplications" || key == "excludedapplications") continue
            out.appendLine(raw)
        }
        if (inInterface && !added) out.appendLine("IncludedApplications = ${app.packageName}")
        return out.toString()
    }
}
