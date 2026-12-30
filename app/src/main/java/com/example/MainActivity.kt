package com.example

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.ui.graphics.toArgb
import com.example.data.local.PreferencesRepository
import com.example.data.online.configureAppCheck
import com.example.player.AudioEngineBridge
import com.example.ui.EnbeesApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val startupTheme = PreferencesRepository.readCachedThemeOption(this)
        window.setBackgroundDrawable(ColorDrawable(startupTheme.previewBg.toArgb()))
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        // Redraw home-screen widgets on open so a design change in an
        // app update shows immediately instead of the old bitmap.
        com.example.widget.EnbeesWidgetUpdater.updateAll(this)
        handleOpenNowPlayingIntent(intent)
        val barStyle = if (startupTheme.isDark) {
            SystemBarStyle.dark(Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        }
        enableEdgeToEdge(
            statusBarStyle = barStyle,
            navigationBarStyle = barStyle
        )
        setContent {
            EnbeesApp(initialTheme = startupTheme)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleOpenNowPlayingIntent(intent)
    }

    private fun handleOpenNowPlayingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AudioEngineBridge.EXTRA_OPEN_NOW_PLAYING, false) == true) {
            intent.removeExtra(AudioEngineBridge.EXTRA_OPEN_NOW_PLAYING)
            AudioEngineBridge.requestOpenNowPlaying()
        }
        val widgetPlayId = intent?.getStringExtra(AudioEngineBridge.EXTRA_WIDGET_PLAY_STABLE_ID)
        if (!widgetPlayId.isNullOrBlank()) {
            intent.removeExtra(AudioEngineBridge.EXTRA_WIDGET_PLAY_STABLE_ID)
            AudioEngineBridge.requestWidgetPlay(widgetPlayId)
            AudioEngineBridge.requestOpenNowPlaying()
        }
    }
}
