package com.example.ui.components

import android.annotation.SuppressLint
import android.os.Build
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.online.YouTubeAuthHelper
import com.example.data.online.YouTubeWebViewExtractor
import com.example.ui.theme.LocalAurumAccents
import kotlinx.coroutines.delay

private const val YOUTUBE_SIGNIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2Fsignin%3Faction_handle_signin%3Dtrue%26app%3Dm%26hl%3Did%26next%3Dhttps%253A%252F%252Fm.youtube.com%252F&hl=id"

private const val CLEAN_MOBILE_CHROME_UA =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/135.0.0.0 Mobile Safari/537.36"

@Composable
fun YouTubeLoginDialog(
    isSignedIn: Boolean,
    currentAccountLabel: String,
    onSaveSession: (cookies: String, accountLabel: String) -> Unit,
    onClearSession: () -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalAurumAccents.current
    val supportsBrowserWebView = remember {
        !YouTubeWebViewExtractor.rendererCrashed.get() &&
            !YouTubeWebViewExtractor.isUnsupportedRendererEnvironment()
    }
    var selectedTab by remember { mutableIntStateOf(if (supportsBrowserWebView) 0 else 1) }
    var browserCrashNotice by remember {
        mutableStateOf(
            if (supportsBrowserWebView) null
            else "Browser internal dinonaktifkan di emulator/perangkat ini agar tidak crash. Tempel cookie YouTube Anda di bawah atau coba browser langsung."
        )
    }
    var isLoadingPage by remember { mutableStateOf(true) }
    var detectedCookies by remember { mutableStateOf("") }
    var hasCommittedBrowserLogin by remember { mutableStateOf(false) }

    var manualCookieInput by remember { mutableStateOf("") }
    var manualLabelInput by remember { mutableStateOf(currentAccountLabel.ifBlank { "Akun YouTube" }) }
    var manualError by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 20.dp)
                .widthIn(max = 560.dp)
                .heightIn(min = 420.dp, max = 680.dp)
                .testTag("youtube_login_dialog"),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, accents.cardBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AccountCircle,
                        contentDescription = null,
                        tint = accents.goldAccent,
                        modifier = Modifier.size(26.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Sesi Login YouTube",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = accents.goldSoft
                        )
                        Text(
                            text = if (isSignedIn) {
                                "Terhubung: ${currentAccountLabel.ifBlank { "Sesi YouTube Aktif" }}"
                            } else {
                                "Masuk agar pemutaran YouTube berjalan tanpa blokir anti-bot"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("youtube_login_close")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = "Tutup"
                        )
                    }
                }

                // Active session badge + logout option
                if (isSignedIn) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = accents.hiResGoldBg,
                        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.CheckCircle,
                                contentDescription = null,
                                tint = accents.goldAccent,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Sesi YouTube aktif dan siap dipakai memutar audio",
                                style = MaterialTheme.typography.bodySmall,
                                color = accents.goldSoft,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = {
                                    runCatching {
                                        CookieManager.getInstance().removeAllCookies(null)
                                        CookieManager.getInstance().flush()
                                    }
                                    onClearSession()
                                },
                                modifier = Modifier.testTag("youtube_logout_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Logout,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.size(4.dp))
                                Text("Keluar")
                            }
                        }
                    }
                }

                // Mode selector chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Public,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Browser YouTube") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accents.goldAccent,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("youtube_login_tab_browser")
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Key,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        label = { Text("Tempel Cookie") },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = accents.goldAccent,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier.testTag("youtube_login_tab_cookie")
                    )
                }

                if (selectedTab == 0) {
                    if (isLoadingPage) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth(),
                            color = accents.goldAccent
                        )
                    }

                    val canRenderWebView = !YouTubeWebViewExtractor.rendererCrashed.get()
                    if (!canRenderWebView) {
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = browserCrashNotice
                                        ?: "Renderer browser perangkat tidak merespons. Gunakan tab \"Tempel Cookie\" di sebelah kanan.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        var webViewRef by remember { mutableStateOf<WebView?>(null) }

                        LaunchedEffect(webViewRef) {
                            while (!hasCommittedBrowserLogin) {
                                delay(1200L)
                                val combined = collectYouTubeCookiesFromManager()
                                if (YouTubeAuthHelper.hasValidYouTubeAuthCookies(combined)) {
                                    detectedCookies = combined
                                    val currentUrl = webViewRef?.url.orEmpty()
                                    if (currentUrl.contains("youtube.com", ignoreCase = true) &&
                                        !currentUrl.contains("accounts.google.", ignoreCase = true)
                                    ) {
                                        hasCommittedBrowserLogin = true
                                        runCatching { CookieManager.getInstance().flush() }
                                        onSaveSession(combined, "Akun YouTube Terhubung")
                                        onDismiss()
                                        break
                                    }
                                }
                            }
                        }

                        DisposableEffect(Unit) {
                            onDispose {
                                runCatching {
                                    webViewRef?.apply {
                                        webViewClient = WebViewClient()
                                        stopLoading()
                                        removeAllViews()
                                        destroy()
                                    }
                                }
                                webViewRef = null
                            }
                        }

                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    createInteractiveLoginWebView(
                                        context = ctx,
                                        onPageLoadingChanged = { isLoadingPage = it },
                                        onUrlOrCookiesUpdated = { url ->
                                            val combined = collectYouTubeCookiesFromManager()
                                            if (YouTubeAuthHelper.hasValidYouTubeAuthCookies(combined)) {
                                                detectedCookies = combined
                                                if (!hasCommittedBrowserLogin &&
                                                    url.contains("youtube.com", ignoreCase = true) &&
                                                    !url.contains("accounts.google.", ignoreCase = true)
                                                ) {
                                                    hasCommittedBrowserLogin = true
                                                    runCatching { CookieManager.getInstance().flush() }
                                                    onSaveSession(combined, "Akun YouTube Terhubung")
                                                    onDismiss()
                                                }
                                            }
                                        },
                                        onRendererCrashed = {
                                            YouTubeWebViewExtractor.rendererCrashed.set(true)
                                            browserCrashNotice =
                                                "Browser internal mengalami kendala renderer di perangkat/emulator ini. Silakan tempel cookie YouTube di sini."
                                            selectedTab = 1
                                        }
                                    ).also { webViewRef = it }
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (YouTubeAuthHelper.hasValidYouTubeAuthCookies(detectedCookies)) {
                                    "Login terdeteksi! Tekan Simpan Sesi."
                                } else {
                                    "Login dengan akun Google Anda di atas."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (YouTubeAuthHelper.hasValidYouTubeAuthCookies(detectedCookies)) {
                                    accents.goldSoft
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                onClick = {
                                    val combined = YouTubeAuthHelper.mergeCookieStrings(
                                        detectedCookies,
                                        collectYouTubeCookiesFromManager()
                                    )
                                    if (YouTubeAuthHelper.hasValidYouTubeAuthCookies(combined)) {
                                        runCatching { CookieManager.getInstance().flush() }
                                        onSaveSession(combined, "Akun YouTube Terhubung")
                                        onDismiss()
                                    } else {
                                        browserCrashNotice =
                                            "Sesi login belum lengkap. Selesaikan proses masuk di halaman YouTube terlebih dahulu."
                                    }
                                },
                                enabled = YouTubeAuthHelper.hasValidYouTubeAuthCookies(detectedCookies),
                                colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                                modifier = Modifier.testTag("youtube_browser_save_button")
                            ) {
                                Text("Simpan Sesi", color = MaterialTheme.colorScheme.onPrimary)
                            }
                        }
                    }
                } else {
                    // Tab 1: Manual Cookie / cookies.txt Import (Crash-proof everywhere, including headless emulators)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!browserCrashNotice.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.45f))
                            ) {
                                Text(
                                    text = browserCrashNotice!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = accents.goldSoft,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Cara mengambil Cookie YouTube:",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = accents.goldSoft
                                )
                                Text(
                                    text = "1. Buka youtube.com di Chrome/browser dan login ke akun Anda.\n" +
                                        "2. Salin isi header Cookie (atau ekspor cookies.txt) yang memiliki SAPISID / SID.\n" +
                                        "3. Tempel di kolom di bawah lalu tekan Simpan Sesi.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        OutlinedTextField(
                            value = manualLabelInput,
                            onValueChange = { manualLabelInput = it },
                            label = { Text("Label Akun (opsional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accents.goldAccent,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )

                        OutlinedTextField(
                            value = manualCookieInput,
                            onValueChange = {
                                manualCookieInput = it
                                manualError = null
                            },
                            label = { Text("Cookie YouTube / isi cookies.txt") },
                            placeholder = { Text("SAPISID=...; SID=...; __Secure-3PAPISID=...") },
                            minLines = 4,
                            maxLines = 7,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("youtube_cookie_input"),
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.ContentPaste,
                                    contentDescription = null,
                                    tint = accents.goldAccent
                                )
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = accents.goldAccent,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outline
                            )
                        )

                        if (!manualError.isNullOrBlank()) {
                            Text(
                                text = manualError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Batal")
                        }
                        Button(
                            onClick = {
                                val normalized = YouTubeAuthHelper.normalizeCookieInput(manualCookieInput)
                                if (YouTubeAuthHelper.hasValidYouTubeAuthCookies(normalized)) {
                                    onSaveSession(
                                        normalized,
                                        manualLabelInput.trim().ifBlank { "Akun YouTube" }
                                    )
                                    onDismiss()
                                } else {
                                    manualError = "Cookie tidak valid. Pastikan mengandung SAPISID atau SID YouTube."
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = accents.goldAccent),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("youtube_cookie_save_button")
                        ) {
                            Text("Simpan Sesi", color = MaterialTheme.colorScheme.onPrimary)
                        }
                    }
                }
            }
        }
    }
}

private fun collectYouTubeCookiesFromManager(): String {
    return runCatching {
        val cm = CookieManager.getInstance()
        YouTubeAuthHelper.mergeCookieStrings(
            cm.getCookie("https://www.youtube.com"),
            cm.getCookie("https://m.youtube.com"),
            cm.getCookie("https://music.youtube.com")
        )
    }.getOrDefault("")
}

@SuppressLint("SetJavaScriptEnabled")
private fun createInteractiveLoginWebView(
    context: android.content.Context,
    onPageLoadingChanged: (Boolean) -> Unit,
    onUrlOrCookiesUpdated: (String) -> Unit,
    onRendererCrashed: () -> Unit
): WebView {
    val wv = WebView(context)
    wv.layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        runCatching {
            wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
        }
    }
    runCatching {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)
    }

    wv.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        userAgentString = CLEAN_MOBILE_CHROME_UA
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        useWideViewPort = true
        loadWithOverviewMode = true
        builtInZoomControls = false
        displayZoomControls = false
    }

    wv.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean = false

        override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
            super.onPageStarted(view, url, favicon)
            onPageLoadingChanged(true)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            onPageLoadingChanged(false)
            if (!url.isNullOrBlank()) {
                onUrlOrCookiesUpdated(url)
            }
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            runCatching {
                view?.apply {
                    webViewClient = WebViewClient()
                    stopLoading()
                    removeAllViews()
                    destroy()
                }
            }
            onRendererCrashed()
            return true
        }
    }

    wv.loadUrl(YOUTUBE_SIGNIN_URL)
    return wv
}
