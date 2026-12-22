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

    @Test
    fun audioOutputHelper_resolveDecoderName_handlesMimeTypesAndCaches() {
        val opusFirst = com.example.player.AudioOutputHelper.resolveDecoderName("audio/opus")
        val webmSecond = com.example.player.AudioOutputHelper.resolveDecoderName("audio/webm")
        val cachedOpus = com.example.player.AudioOutputHelper.peekCachedDecoderName("OPUS")
        org.junit.Assert.assertTrue(opusFirst.isNotBlank())
        assertEquals(opusFirst, webmSecond)
        assertEquals(opusFirst, cachedOpus)
    }

    @Test
    fun selfHealingEngine_prefersCrossPlatformMatchBeforeWebView() {
        val engine = com.example.data.online.YouTubeSelfHealingEngine()
        val phases = engine.rankedTopLevelPhases()
        val crossIdx = phases.indexOf(com.example.data.online.YouTubeResolutionStrategy.CROSS_PLATFORM_MATCH)
        val webViewIdx = phases.indexOf(com.example.data.online.YouTubeResolutionStrategy.WEBVIEW_EXTRACTOR)
        org.junit.Assert.assertTrue(crossIdx in 0 until webViewIdx)
    }

    @Test
    fun webViewExtractor_tripSlowInitCircuitBreaker_disablesExtraction() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prev = com.example.data.online.YouTubeWebViewExtractor.slowInitDisabled.get()
        try {
            com.example.data.online.YouTubeWebViewExtractor.slowInitDisabled.set(true)
            val extractor = com.example.data.online.YouTubeWebViewExtractor(context)
            org.junit.Assert.assertFalse(extractor.isExtractionAvailable())
        } finally {
            com.example.data.online.YouTubeWebViewExtractor.slowInitDisabled.set(prev)
        }
    }

    @Test
    fun cassetteReelRadii_startsFullLeftEmptyRightAndTransfersToFullRightEmptyLeft() {
        val hub = 30f
        val maxPack = 80f
        val (leftStart, rightStart) = com.example.ui.screens.computeCassetteReelRadii(0f, hub, maxPack)
        assertEquals(maxPack, leftStart, 0.01f)
        assertEquals(hub, rightStart, 0.01f)

        val (leftEnd, rightEnd) = com.example.ui.screens.computeCassetteReelRadii(1f, hub, maxPack)
        assertEquals(hub, leftEnd, 0.01f)
        assertEquals(maxPack, rightEnd, 0.01f)

        val (leftMid, rightMid) = com.example.ui.screens.computeCassetteReelRadii(0.5f, hub, maxPack)
        assertEquals(leftMid, rightMid, 0.01f)
        org.junit.Assert.assertTrue(leftMid > hub && leftMid < maxPack)
    }

    @Test
    fun surroundAndSpatialAudio_modesParseAndComputeStrengthIndependently() {
        assertEquals(
            com.example.player.SurroundMode.SURROUND_7_1,
            com.example.player.SurroundMode.fromKey("SURROUND_7_1")
        )
        assertEquals(
            com.example.player.SpatialAudioMode.DOLBY_ATMOS,
            com.example.player.SpatialAudioMode.fromKey("DOLBY_ATMOS")
        )
        assertEquals(
            com.example.player.SpatialAudioMode.SONY_360_RA,
            com.example.player.SpatialAudioMode.fromKey("SONY_360_RA")
        )
        val strength51 = com.example.player.EqualizerManager.computeEffectiveVirtualizerStrength(
            baseStrength = 0,
            surroundMode = com.example.player.SurroundMode.SURROUND_5_1,
            spatialMode = com.example.player.SpatialAudioMode.OFF
        )
        val strength71 = com.example.player.EqualizerManager.computeEffectiveVirtualizerStrength(
            baseStrength = 0,
            surroundMode = com.example.player.SurroundMode.SURROUND_7_1,
            spatialMode = com.example.player.SpatialAudioMode.OFF
        )
        org.junit.Assert.assertTrue(strength51 in 600..700)
        org.junit.Assert.assertTrue(strength71 > strength51)

        val atmosAir = com.example.player.EqualizerManager.computeSpatialEqOffsetDb(
            centerFreqHz = 14000,
            surroundMode = com.example.player.SurroundMode.OFF,
            spatialMode = com.example.player.SpatialAudioMode.DOLBY_ATMOS
        )
        org.junit.Assert.assertTrue(atmosAir > 0f)
    }

    @Test
    fun aodVinylStyle_andUserAudioPreferences_haveSafeDefaults() {
        val prefs = com.example.data.local.UserAudioPreferences()
        assertEquals(false, prefs.aodEnabled)
        assertEquals("VINYL_SILHOUETTE", prefs.aodStyle)
        assertEquals("OFF", prefs.surroundMode)
        assertEquals("OFF", prefs.spatialAudioMode)
        assertEquals(
            com.example.ui.screens.AodVinylStyle.VINYL_SILHOUETTE,
            com.example.ui.screens.AodVinylStyle.fromKey("UNKNOWN")
        )
        assertEquals(
            com.example.ui.screens.AodVinylStyle.VINYL_GROOVE,
            com.example.ui.screens.AodVinylStyle.fromKey("VINYL_GROOVE")
        )
    }
}
