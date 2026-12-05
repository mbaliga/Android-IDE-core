package dev.fonebrew.data.device

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

internal class AndroidUsbHost(context: Context) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(UsbManager::class.java)

    fun attached(): List<UsbDevice> = manager?.deviceList?.values?.toList().orEmpty()

    /** True while this exact attachment (name, id, VID/PID) is still the one the system reports. */
    fun isStillAttached(device: UsbDevice): Boolean = manager?.let { isAttached(it, device) } == true

    fun hasPermission(device: UsbDevice): Boolean =
        manager?.let { mgr -> isAttached(mgr, device) && mgr.hasPermission(device) } == true

    suspend fun requestPermission(device: UsbDevice): Boolean {
        val mgr = manager ?: return false
        if (!isAttached(mgr, device)) return false
        if (mgr.hasPermission(device)) return true

        // A distinct action also gives each one-shot PendingIntent its own platform identity.
        val action = "${app.packageName}.USB_PERMISSION.${UUID.randomUUID()}"
        val pending = PendingIntent.getBroadcast(
            app,
            0,
            Intent(action).setPackage(app.packageName),
            PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_MUTABLE,
        )
        var receiver: BroadcastReceiver? = null
        try {
            return withTimeoutOrNull(60_000L) {
                suspendCancellableCoroutine { continuation ->
                    val completed = AtomicBoolean()
                    fun complete(granted: Boolean) {
                        if (completed.compareAndSet(false, true)) continuation.resume(granted)
                    }

                    val listener = object : BroadcastReceiver() {
                        override fun onReceive(context: Context, intent: Intent) {
                            if (!matches(device, intent.usbDevice())) return
                            val granted = when (intent.action) {
                                UsbManager.ACTION_USB_DEVICE_DETACHED -> false
                                action -> intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) &&
                                    hasPermission(device)
                                else -> return
                            }
                            complete(granted)
                        }
                    }
                    register(listener, IntentFilter(action).apply {
                        addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
                    })
                    receiver = listener
                    when {
                        !isAttached(mgr, device) -> complete(false)
                        mgr.hasPermission(device) -> complete(true)
                        else -> if (continuation.isActive && !completed.get()) mgr.requestPermission(device, pending)
                    }
                }
            } ?: false
        } finally {
            pending.cancel()
            receiver?.let(app::unregisterReceiver)
        }
    }

    /** Scope the link to the exact attachment and close it on detach, cancellation or return. */
    suspend fun <T> withCdcLink(
        device: UsbDevice,
        baud: Int = 115200,
        block: suspend (CdcUsbSerialLink) -> T,
    ): T {
        val mgr = manager ?: throw IOException("USB host service is unavailable")
        val lock = Any()
        var detached = false
        var link: CdcUsbSerialLink? = null
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action != UsbManager.ACTION_USB_DEVICE_DETACHED ||
                    !matches(device, intent.usbDevice())
                ) return
                val active = synchronized(lock) {
                    detached = true
                    link
                }
                active?.close()
            }
        }
        register(listener, IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED))
        try {
            if (!requestPermission(device)) throw IOException("USB permission denied or device disconnected")
            val opened = withContext(Dispatchers.IO) {
                if (synchronized(lock) { detached } || !hasPermission(device)) {
                    throw IOException("USB device disconnected")
                }
                if (!CdcUsbSerialLink.isCdc(device)) throw IOException("Device does not expose USB CDC")
                val serial = CdcUsbSerialLink.open(mgr, device, baud)
                    ?: throw IOException("Could not open USB device")
                synchronized(lock) {
                    link = serial
                    if (detached) throw IOException("USB device disconnected")
                }
                serial
            }
            return block(opened)
        } finally {
            try {
                synchronized(lock) { link }?.close()
            } finally {
                app.unregisterReceiver(listener)
            }
        }
    }

    private fun register(receiver: BroadcastReceiver, filter: IntentFilter) {
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(receiver, filter)
        }
    }

    private fun isAttached(manager: UsbManager, device: UsbDevice): Boolean =
        matches(device, manager.deviceList[device.deviceName])

    private fun matches(expected: UsbDevice, reported: UsbDevice?): Boolean =
        reported != null && expected.deviceName == reported.deviceName &&
            expected.deviceId == reported.deviceId && expected.vendorId == reported.vendorId &&
            expected.productId == reported.productId

    @Suppress("DEPRECATION")
    private fun Intent.usbDevice(): UsbDevice? = if (Build.VERSION.SDK_INT >= 33) {
        getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
    } else {
        getParcelableExtra(UsbManager.EXTRA_DEVICE)
    }
}
