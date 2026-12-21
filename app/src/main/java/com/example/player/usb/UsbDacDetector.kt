package com.example.player.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Monitors USB Audio Class (DAC / headset) attachment, detachment, and official
 * Android USB permission grants without disrupting Bluetooth or built-in speakers.
 */
class UsbDacDetector(
    context: Context,
    private val onDacChanged: (UsbDevice?, UsbDacInfo?) -> Unit = { _, _ -> },
    private val onPermissionResult: (UsbDevice?, Boolean) -> Unit = { _, _ -> },
    private val onDetached: () -> Unit = {}
) {
    private val appContext = context.applicationContext
    private val usbManager: UsbManager? =
        appContext.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val permissionAction = "${appContext.packageName}.USB_AUDIO_PERMISSION"

    private val _connectedDac = MutableStateFlow<UsbDacInfo?>(null)
    val connectedDac: StateFlow<UsbDacInfo?> = _connectedDac.asStateFlow()

    @Volatile
    private var currentDevice: UsbDevice? = null

    @Volatile
    private var isRegistered: Boolean = false

    @Volatile
    private var permissionRequestedForDeviceId: Int? = null

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (device != null && isUsbAudioDac(device)) {
                        permissionRequestedForDeviceId = null
                        updateCurrentDevice(device)
                    } else {
                        scanConnectedDacs()
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    val tracked = currentDevice
                    if (device == null || tracked == null || device.deviceId == tracked.deviceId || isUsbAudioDac(device)) {
                        permissionRequestedForDeviceId = null
                        scanConnectedDacs()
                        if (currentDevice == null) {
                            onDetached()
                        }
                    }
                }
                permissionAction -> {
                    val device = IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                        ?: currentDevice
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    Log.i(TAG, "USB permission result granted=$granted device=${device?.productName}")
                    if (device != null) {
                        if (!granted) {
                            permissionRequestedForDeviceId = device.deviceId
                        }
                        updateCurrentDevice(device)
                    }
                    onPermissionResult(device, granted)
                }
            }
        }
    }

    fun start() {
        if (isRegistered) {
            scanConnectedDacs()
            return
        }
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(permissionAction)
        }
        runCatching {
            ContextCompat.registerReceiver(
                appContext,
                usbReceiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            isRegistered = true
        }.onFailure { t ->
            Log.w(TAG, "Failed to register USB receiver: ${t.message}")
        }
        scanConnectedDacs()
    }

    fun stop() {
        if (!isRegistered) return
        runCatching { appContext.unregisterReceiver(usbReceiver) }
        isRegistered = false
    }

    fun getCurrentDevice(): UsbDevice? = currentDevice

    fun getUsbManager(): UsbManager? = usbManager

    fun hasPermission(device: UsbDevice? = currentDevice): Boolean {
        val target = device ?: return false
        return runCatching { usbManager?.hasPermission(target) == true }.getOrDefault(false)
    }

    fun findConnectedDac(): UsbDevice? {
        val manager = usbManager ?: return null
        return runCatching {
            manager.deviceList.values.firstOrNull { isUsbAudioDac(it) }
        }.getOrNull()
    }

    fun scanConnectedDacs(): UsbDevice? {
        val found = findConnectedDac()
        updateCurrentDevice(found)
        return found
    }

    /**
     * Triggers Android's official USB host permission dialog for the detected DAC
     * when the User-Space driver path is required and permission has not yet been granted.
     */
    fun requestPermissionIfNeeded(device: UsbDevice? = currentDevice, force: Boolean = false): Boolean {
        val manager = usbManager ?: return false
        val target = device ?: findConnectedDac() ?: return false
        if (runCatching { manager.hasPermission(target) }.getOrDefault(false)) {
            return true
        }
        if (!force && permissionRequestedForDeviceId == target.deviceId) {
            return false
        }
        permissionRequestedForDeviceId = target.deviceId
        val intent = Intent(permissionAction).apply {
            setPackage(appContext.packageName)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(appContext, target.deviceId, intent, flags)
        runCatching {
            manager.requestPermission(target, pendingIntent)
            Log.i(TAG, "Requested USB permission for ${buildDisplayName(target)}")
        }.onFailure { t ->
            Log.w(TAG, "requestPermission failed: ${t.message}")
        }
        return false
    }

    private fun updateCurrentDevice(device: UsbDevice?) {
        val prevInfo = _connectedDac.value
        val nextInfo = device?.let { toDacInfo(it) }
        currentDevice = device
        val changed = prevInfo?.deviceId != nextInfo?.deviceId ||
            prevInfo?.deviceName != nextInfo?.deviceName ||
            prevInfo?.hasPermission != nextInfo?.hasPermission
        if (changed) {
            _connectedDac.value = nextInfo
            onDacChanged(device, nextInfo)
        }
    }

    private fun toDacInfo(device: UsbDevice): UsbDacInfo {
        val hasPerm = runCatching { usbManager?.hasPermission(device) == true }.getOrDefault(false)
        val uac2Likely = (0 until device.interfaceCount).any { idx ->
            val iface = device.getInterface(idx)
            iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO &&
                iface.interfaceSubclass == USB_SUBCLASS_AUDIO_STREAMING &&
                iface.interfaceProtocol == USB_PROTOCOL_UAC2
        }
        return UsbDacInfo(
            deviceId = device.deviceId,
            deviceName = device.deviceName,
            displayName = buildDisplayName(device),
            manufacturerName = device.manufacturerName,
            productName = device.productName,
            vendorId = device.vendorId,
            productId = device.productId,
            hasPermission = hasPerm,
            isUac2Likely = uac2Likely
        )
    }

    companion object {
        private const val TAG = "UsbDacDetector"
        private const val USB_SUBCLASS_AUDIO_STREAMING = 2
        private const val USB_PROTOCOL_UAC2 = 0x20

        fun isUsbAudioDac(device: UsbDevice): Boolean {
            if (device.deviceClass == UsbConstants.USB_CLASS_AUDIO) return true
            for (i in 0 until device.interfaceCount) {
                val iface = device.getInterface(i)
                if (iface.interfaceClass == UsbConstants.USB_CLASS_AUDIO &&
                    iface.interfaceSubclass == USB_SUBCLASS_AUDIO_STREAMING
                ) {
                    return true
                }
            }
            return (0 until device.interfaceCount).any { idx ->
                device.getInterface(idx).interfaceClass == UsbConstants.USB_CLASS_AUDIO
            }
        }

        fun buildDisplayName(device: UsbDevice): String {
            val product = device.productName?.trim().orEmpty()
            val manufacturer = device.manufacturerName?.trim().orEmpty()
            return when {
                product.isNotEmpty() && manufacturer.isNotEmpty() &&
                    !product.contains(manufacturer, ignoreCase = true) -> "$manufacturer $product"
                product.isNotEmpty() -> product
                manufacturer.isNotEmpty() -> "$manufacturer USB DAC"
                else -> "USB Audio DAC (%04X:%04X)".format(device.vendorId, device.productId)
            }
        }
    }
}
