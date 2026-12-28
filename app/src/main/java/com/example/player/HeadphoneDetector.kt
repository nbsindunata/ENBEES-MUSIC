package com.example.player

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build

/**
 * A headphone/TWS/DAC output the phone currently reports as connected.
 * [name] is the product name Android exposes (for Bluetooth TWS this is
 * usually the device name, e.g. "soundcore A20i"); it can be blank or
 * generic for wired/USB gear, in which case [hasUsableName] is false and
 * no AutoEq matching is attempted.
 */
data class DetectedHeadphone(
    val name: String,
    val kindLabel: String,
    val hasUsableName: Boolean
)

/**
 * Detects the connected headphone/TWS from AudioManager output devices.
 * No Bluetooth permission is requested: only the product name Android
 * already exposes to audio apps is read. Original Enbees code.
 */
object HeadphoneDetector {

    private val genericNames = setOf(
        "", "bluetooth", "bluetooth headset", "headset", "headphones",
        "headphone", "earbuds", "usb audio", "usb headset", "usb device",
        "wired headset", "wired headphones", "audio device"
    )

    fun detect(context: Context): DetectedHeadphone? {
        val audioManager =
            context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                ?: return null
        val outputs = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        }.getOrNull() ?: return null

        // Bluetooth TWS first, then USB, then wired: when several are
        // plugged in the wireless one is almost always the one in use.
        val ranked = outputs
            .filter { it.isSink }
            .mapNotNull { info ->
                val rank = when (info.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> 0
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE -> 1
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> 2
                    else -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            info.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                        ) {
                            0
                        } else {
                            return@mapNotNull null
                        }
                    }
                }
                rank to info
            }
            .sortedBy { it.first }

        val best = ranked.firstOrNull()?.second ?: return null
        val kindLabel = when (best.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth"
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> "USB"
            else -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    best.type == AudioDeviceInfo.TYPE_BLE_HEADSET
                ) {
                    "Bluetooth"
                } else {
                    "Kabel"
                }
            }
        }
        val name = best.productName?.toString()?.trim().orEmpty()
        return DetectedHeadphone(
            name = name,
            kindLabel = kindLabel,
            hasUsableName = name.lowercase() !in genericNames
        )
    }
}
