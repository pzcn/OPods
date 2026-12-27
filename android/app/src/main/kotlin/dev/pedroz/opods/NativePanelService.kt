package dev.pedroz.opods

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.RemoteException
import androidx.core.graphics.drawable.toBitmap

private const val API = "com.android.settingslib.bluetooth.devicesettings."
private const val HOST = "com.android.settings"

private fun IBinder.callback(name: String, fill: Parcel.() -> Unit): Boolean {
    val parcel = Parcel.obtain()
    return try {
        parcel.writeInterfaceToken(API + name)
        parcel.fill()
        transact(IBinder.FIRST_CALL_TRANSACTION, parcel, null, IBinder.FLAG_ONEWAY)
    } catch (_: RemoteException) {
        false
    } finally {
        parcel.recycle()
    }
}

/** The framework permission protects binding, and the Settings UID is checked
 * again on every transaction. Only the main looper touches Live or submits commands. */
internal abstract class NativePanelService : Service() {
    protected val main = Handler(Looper.getMainLooper())
    private val hostUid by lazy { packageManager.getApplicationInfo(HOST, 0).uid }

    protected fun endpoint(name: String, dispatch: (Int, Parcel, Parcel?) -> Boolean) =
        object : Binder() {
            init { attachInterface(null, API + name) }

            override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                if (code !in FIRST_CALL_TRANSACTION..LAST_CALL_TRANSACTION) {
                    return super.onTransact(code, data, reply, flags)
                }
                if (getCallingUid() != hostUid) throw SecurityException("Settings only")
                data.enforceInterface(API + name)
                return dispatch(code, data, reply)
            }
        }

    protected fun panel(address: String): BluetoothPanel.Panel? {
        if (!btGranted() || Live.service == null || Live.status != "connected" ||
            !Live.address.equals(address, true) || !DeviceStore.selectedAddress(this).equals(address, true) ||
            !PrivilegeSession.nativeControlsRegistered(address, Live.session)) return null
        return BluetoothPanel.forDevice(address, Live.session)
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}

// Keep the component names stable across upgrades from the original Clip2 experiment.
internal class ClipSettingsConfig : NativePanelService() {
    private val binder = endpoint("IDeviceSettingsConfigProviderService") { code, data, reply ->
        if (code !in 1..2) return@endpoint false
        val address = NativePanelConfig.readDevice(data) ?: return@endpoint false
        val callback = data.readStrongBinder() ?: return@endpoint false
        if (!NativePanelConfig.readOptions(code, data)) return@endpoint false
        main.post {
            callback.callback("IGetDeviceSettingsConfigCallback") {
                NativePanelConfig.writeConfiguration(this, panel(address) != null)
            }
        }
        reply?.writeNoException()
        true
    }

    override fun onBind(intent: Intent) =
        binder.takeIf { NativePanelConfig.supported() && intent.action == NativePanelConfig.CONFIG_ACTION }
}

internal class ClipSettingsProvider : NativePanelService() {
    private class Subscription(
        val address: String, val session: Long, val death: IBinder.DeathRecipient,
        var visible: List<NativeControl>? = null,
    )

    private val listeners = mutableMapOf<IBinder, Subscription>()
    private val icons = mutableMapOf<Int, Bitmap>()
    private val changes: () -> Unit = { if (listeners.isNotEmpty()) refresh() }

    private val binder = endpoint("IDeviceSettingsProviderService") { code, data, reply ->
        when (code) {
            1 -> {
                if (reply == null) return@endpoint false
                reply.writeNoException()
                NativePanelConfig.writeStatus(reply, NativePanelConfig.supported())
            }
            2, 3 -> {
                val address = NativePanelConfig.readDevice(data) ?: return@endpoint false
                val listener = data.readStrongBinder() ?: return@endpoint false
                if (data.dataAvail() != 0) return@endpoint false
                main.post {
                    if (code == 2) subscribe(address, listener)
                    else if (listeners[listener]?.address == address) remove(listener)
                    refresh()
                }
            }
            4 -> {
                val address = NativePanelConfig.readDevice(data) ?: return@endpoint false
                val request = PanelParcel.readUpdate(data) ?: return@endpoint false
                main.post { update(address, request) }
            }
            else -> return@endpoint false
        }
        true
    }

    private fun subscribe(address: String, listener: IBinder) {
        val session = panel(address)?.session ?: return
        remove(listener)
        val death = IBinder.DeathRecipient { main.post { listeners.remove(listener); refresh() } }
        try {
            listener.linkToDeath(death, 0)
            listeners[listener] = Subscription(address, session, death)
        } catch (_: RemoteException) {
            // The Settings page was closed before its queued subscription ran.
        }
    }

    private fun remove(listener: IBinder) {
        val sub = listeners.remove(listener) ?: return
        listener.unlinkToDeath(sub.death, 0)
    }

    private fun update(address: String, request: PanelParcel.Update) {
        val session = panel(address)?.session ?: return
        val rows = listeners.values.firstOrNull { it.address == address && it.session == session }?.visible ?: return
        NativePanelConfig.command(Live.snapshot, rows, request)?.let { Live.service?.command(it) }
        // Reflect the last confirmed reading even when a stale or conflicting click was rejected.
        refresh(force = true)
    }

    private fun icon(id: Int): Bitmap = icons.getOrPut(id) {
        val drawable = requireNotNull(getDrawable(id)).mutate()
        drawable.setTint(getColor(R.color.widget_ink))
        drawable.toBitmap()
    }

    private fun writeControl(data: Parcel, control: NativeControl) {
        val id = NativePanelConfig.ids.getValue(control.id)
        if (control.options.isEmpty()) {
            val image = when (control.id) {
                "game" -> R.drawable.ic_tile_latency
                "wind" -> R.drawable.ic_tile_wind
                "hires" -> R.drawable.ic_card_hires
                else -> R.drawable.ic_tile_spatial
            }
            PanelParcel.writeSwitch(data, id, control.title, icon(image), control.index == 1, control.enabled, control.summary)
        } else {
            val images = control.targets.map { value ->
                icon(if (control.id == "anc") when (noiseFamily(value)) {
                    1 -> R.drawable.ic_panel_off
                    2 -> R.drawable.ic_card_wear
                    10 -> R.drawable.ic_dash_stars
                    else -> R.drawable.ic_tile_noise
                } else when (value) {
                    0 -> R.drawable.ic_panel_off
                    1 -> R.drawable.ic_tile_spatial
                    else -> R.drawable.ic_panel_tracking
                })
            }
            PanelParcel.writeMulti(data, id, control.title, control.options, images, control.index, control.enabled)
        }
    }

    private fun refresh(force: Boolean = false) {
        var inline: Long? = null
        for ((listener, sub) in listeners.toMap()) {
            val active = panel(sub.address)?.takeIf { it.session == sub.session }
            val rows = active?.let { NativeControls.rows(Live.snapshot) }
            if (force || sub.visible != rows) {
                val sent = listener.callback("IDeviceSettingsListener") {
                    if (rows == null) {
                        writeInt(0)
                        return@callback
                    }
                    writeInt(rows.size + 1)
                    for (row in rows) {
                        writeInt(1)
                        writeControl(this, row)
                    }
                    writeInt(1)
                    PanelParcel.writeLink(this, NativePanelConfig.MORE,
                        tr("更多耳机设置", "More earbud settings"), icon(R.drawable.ic_dash_sliders),
                        active.open(this@ClipSettingsProvider, "control"))
                }
                if (!sent) {
                    remove(listener)
                    continue
                }
                sub.visible = rows
            }
            if (rows != null) inline = sub.session
        }
        BluetoothPanel.showInline(this, inline)
    }

    override fun onCreate() {
        super.onCreate()
        BluetoothPanel.nativeObserver = changes
    }

    override fun onDestroy() {
        if (BluetoothPanel.nativeObserver === changes) {
            BluetoothPanel.nativeObserver = null
            BluetoothPanel.showInline(this, null)
        }
        listeners.keys.toList().forEach(::remove)
        icons.clear()
        super.onDestroy()
    }

    override fun onBind(intent: Intent) =
        binder.takeIf { NativePanelConfig.supported() && intent.action == NativePanelConfig.PROVIDER_ACTION }
}
