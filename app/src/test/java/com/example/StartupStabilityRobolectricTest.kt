package com.example

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Looper
import androidx.media3.session.MediaSessionService
import androidx.test.core.app.ApplicationProvider
import com.example.player.AudioEngineBridge
import com.example.player.AudioPlayerManager
import com.example.player.PlaybackService
import com.example.player.usb.UsbBitPerfectStatus
import com.example.player.usb.UsbDacDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StartupStabilityRobolectricTest {

    @Test
    fun usbDacDetector_scanDoesNotRecurseIntoRefreshPath() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        var callbackCount = 0
        val detector = UsbDacDetector(
            context = context,
            onDacChanged = { _, _ ->
                callbackCount += 1
            }
        )
        detector.start()
        assertNull(detector.scanConnectedDacs())
        assertNull(detector.findConnectedDac())
        assertEquals(0, callbackCount)
        detector.stop()
    }

    @Test
    fun playbackService_createAndDestroy_doesNotCrashWithStandardOrUsbExclusiveDriver() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        AudioEngineBridge.updateSelectedDriverKey("AAUDIO")
        val serviceController = Robolectric.buildService(PlaybackService::class.java).create()
        shadowOf(Looper.getMainLooper()).idle()
        assertNotNull(serviceController.get())

        AudioEngineBridge.updateSelectedDriverKey("USB_EXCLUSIVE")
        AudioPlayerManager.refreshUsbBitPerfectPath(context, null)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(UsbBitPerfectStatus.INACTIVE, AudioEngineBridge.usbBitPerfectState.value.status)

        AudioEngineBridge.updateSelectedDriverKey("AAUDIO")
        serviceController.destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun mainActivity_coldLaunch_bindsPlaybackServiceWithoutForceClose() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val serviceController = Robolectric.buildService(PlaybackService::class.java).create()
        val service = serviceController.get()
        val serviceBinder = service.onBind(Intent(MediaSessionService.SERVICE_INTERFACE))
        assertNotNull(serviceBinder)
        shadowOf(app).setComponentNameAndServiceForBindService(
            ComponentName(app, PlaybackService::class.java),
            serviceBinder
        )

        val activityController = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        val activity = activityController.get()
        assertNotNull(activity)

        activityController.pause().stop().destroy()
        serviceController.destroy()
        shadowOf(Looper.getMainLooper()).idle()
    }
}
