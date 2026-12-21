package com.example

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
import com.example.ui.EnbeesApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        val startupTheme = PreferencesRepository.readCachedThemeOption(this)
        window.setBackgroundDrawable(ColorDrawable(startupTheme.previewBg.toArgb()))
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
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
}
