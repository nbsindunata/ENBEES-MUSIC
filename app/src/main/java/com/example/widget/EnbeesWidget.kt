package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.view.View
import android.widget.RemoteViews
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.MainActivity
import com.example.R
import com.example.data.local.TrackEntity
import com.example.data.local.UserAudioPreferences
import com.example.data.scanner.AlbumArtResolver
import com.example.player.AudioEngineBridge
import com.example.player.PlaybackService
import com.example.player.PlaybackUiState
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.CustomWallpaperSlot
import com.example.ui.theme.CustomWallpaperStore
import com.example.ui.theme.WidgetThemeColors
import com.example.ui.theme.widgetColorsFor
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/**
 * Home-screen widgets: 4x1 slim strip with a big Enbees emblem outside
 * the strip, 4x2 player card, and 4x4 strip + emblem + floating
 * next-up list. The slim and large widgets have a transparent
 * background; only the strip, emblem, and list box float over the
 * wallpaper, tinted by the selected theme (or the artwork in ARTWORK
 * mode). The emblem keeps its exact shape, recolored to the theme
 * accent, with the current artwork in its smallest center circle.
 *
 * The widget never reads the playback engine directly. The view model
 * publishes a small snapshot (current track, next rows, theme, background
 * mode) into SharedPreferences whenever something the widget shows
 * changes, and rendering happens from that snapshot, so the widget stays
 * correct after the app process dies. Controls go through a
 * MediaController bound to PlaybackService, the same session the
 * notification uses.
 *
 * Artwork is always downscaled before it crosses to the launcher
 * (256px player, 96px rows, blurred copy for the artwork background):
 * a full-size FLAC cover sent raw can exceed the RemoteViews parcel
 * budget and blank the widget.
 */

private const val WIDGET_PREFS = "enbees_widget"
private const val ACTION_PLAY_PAUSE = "com.example.widget.PLAY_PAUSE"
private const val ACTION_NEXT = "com.example.widget.NEXT"
private const val ACTION_PREV = "com.example.widget.PREV"
private const val ACTION_PLAY_ROW = "com.example.widget.PLAY_ROW"
private const val EXTRA_STABLE_ID = "stable_id"
private const val MAX_ROWS = 12

data class WidgetRow(
    val stableId: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val albumId: Long,
    val filePath: String,
    val uriString: String
) {
    fun toTrackEntity(): TrackEntity = TrackEntity(
        uriString = uriString.ifBlank { stableId },
        canonicalUri = stableId,
        title = title,
        artist = artist,
        album = "",
        albumId = albumId,
        durationMs = durationMs,
        filePath = filePath
    )

    companion object {
        fun fromTrack(track: TrackEntity): WidgetRow = WidgetRow(
            stableId = track.stableId,
            title = track.title,
            artist = track.artist,
            durationMs = track.durationMs,
            albumId = track.albumId,
            filePath = track.filePath,
            uriString = track.uriString
        )
    }
}

/** Next-up rows: queue after the current track, else the fallback list. */
fun widgetNextRows(
    queue: List<TrackEntity>,
    currentIndex: Int,
    currentStableId: String?,
    fallback: List<TrackEntity>,
    maxRows: Int = MAX_ROWS
): List<WidgetRow> {
    val next = if (currentIndex in queue.indices) {
        queue.drop(currentIndex + 1)
    } else {
        emptyList()
    }
    // Queue first, then favorites/recent top the list up so a tall
    // dragged widget does not show empty slots under four rows.
    val source = next + fallback.filterNot { it.stableId == currentStableId }
    return source.distinctBy { it.stableId }.take(maxRows).map { WidgetRow.fromTrack(it) }
}

object EnbeesWidgetUpdater {

    private val renderExecutor = Executors.newSingleThreadExecutor()

    fun publish(
        context: Context,
        playback: PlaybackUiState,
        preferences: UserAudioPreferences,
        fallbackTracks: List<TrackEntity>
    ) {
        val appContext = context.applicationContext
        val current = playback.currentTrack
        val rows = widgetNextRows(
            queue = playback.queue,
            currentIndex = playback.currentIndex,
            currentStableId = current?.stableId,
            fallback = fallbackTracks
        )
        val rowsJson = JSONArray().apply {
            rows.forEach { row ->
                put(
                    JSONObject()
                        .put("stableId", row.stableId)
                        .put("title", row.title)
                        .put("artist", row.artist)
                        .put("durationMs", row.durationMs)
                        .put("albumId", row.albumId)
                        .put("filePath", row.filePath)
                        .put("uriString", row.uriString)
                )
            }
        }
        appContext.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString("title", current?.title ?: "Enbees Music")
            .putString("artist", current?.artist ?: "Ketuk untuk membuka")
            .putBoolean("isPlaying", playback.isPlaying || playback.isBuffering)
            .putLong("positionMs", playback.positionMs.coerceAtLeast(0L))
            .putLong(
                "durationMs",
                (playback.durationMs.takeIf { it > 0L } ?: current?.durationMs ?: 0L)
                    .coerceAtLeast(0L)
            )
            .putString("stableId", current?.stableId ?: "")
            .putLong("albumId", current?.albumId ?: 0L)
            .putString("filePath", current?.filePath ?: "")
            .putString("uriString", current?.uriString ?: "")
            .putString("themeId", preferences.selectedThemeId)
            .putBoolean("themeDark", preferences.darkTheme)
            .putString("bgMode", preferences.widgetBackgroundMode)
            .putLong("customWallpaperVersion", preferences.customThemeWallpaperVersion)
            .putString("rows", rowsJson.toString())
            .apply()
        updateAll(appContext)
    }

    fun updateAll(context: Context) {
        val appContext = context.applicationContext
        val manager = AppWidgetManager.getInstance(appContext)
        val slimIds = manager.getAppWidgetIds(
            ComponentName(appContext, EnbeesWidgetSlimProvider::class.java)
        )
        val smallIds = manager.getAppWidgetIds(
            ComponentName(appContext, EnbeesWidgetSmallProvider::class.java)
        )
        val largeIds = manager.getAppWidgetIds(
            ComponentName(appContext, EnbeesWidgetLargeProvider::class.java)
        )
        if (slimIds.isEmpty() && smallIds.isEmpty() && largeIds.isEmpty()) return
        renderExecutor.execute {
            runCatching {
                val snapshot = WidgetSnapshot.read(appContext)
                slimIds.forEach { id ->
                    manager.updateAppWidget(
                        id, buildRemoteViews(appContext, snapshot, WidgetKind.SLIM)
                    )
                }
                smallIds.forEach { id ->
                    manager.updateAppWidget(
                        id, buildRemoteViews(appContext, snapshot, WidgetKind.SMALL)
                    )
                }
                largeIds.forEach { id ->
                    manager.updateAppWidget(
                        id,
                        buildRemoteViews(
                            appContext, snapshot, WidgetKind.LARGE,
                            rowCapacity = rowCapacityFor(appContext, id)
                        )
                    )
                }
            }
        }
    }
}

private data class WidgetSnapshot(
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val stableId: String,
    val albumId: Long,
    val filePath: String,
    val uriString: String,
    val themeId: String,
    val themeDark: Boolean,
    val bgMode: String,
    val customWallpaperVersion: Long,
    val rows: List<WidgetRow>
) {
    fun currentAsTrack(): TrackEntity = TrackEntity(
        uriString = uriString.ifBlank { stableId },
        canonicalUri = stableId,
        title = title,
        artist = artist,
        album = "",
        albumId = albumId,
        durationMs = durationMs,
        filePath = filePath
    )

    companion object {
        fun read(context: Context): WidgetSnapshot {
            val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            val rows = runCatching {
                val array = JSONArray(prefs.getString("rows", "[]") ?: "[]")
                buildList {
                    for (i in 0 until min(array.length(), MAX_ROWS)) {
                        val item = array.optJSONObject(i) ?: continue
                        add(
                            WidgetRow(
                                stableId = item.optString("stableId"),
                                title = item.optString("title"),
                                artist = item.optString("artist"),
                                durationMs = item.optLong("durationMs"),
                                albumId = item.optLong("albumId"),
                                filePath = item.optString("filePath"),
                                uriString = item.optString("uriString")
                            )
                        )
                    }
                }
            }.getOrDefault(emptyList())
            return WidgetSnapshot(
                title = prefs.getString("title", "Enbees Music") ?: "Enbees Music",
                artist = prefs.getString("artist", "Ketuk untuk membuka") ?: "Ketuk untuk membuka",
                isPlaying = prefs.getBoolean("isPlaying", false),
                positionMs = prefs.getLong("positionMs", 0L),
                durationMs = prefs.getLong("durationMs", 0L),
                stableId = prefs.getString("stableId", "") ?: "",
                albumId = prefs.getLong("albumId", 0L),
                filePath = prefs.getString("filePath", "") ?: "",
                uriString = prefs.getString("uriString", "") ?: "",
                themeId = prefs.getString("themeId", "ENBEES_SIGNATURE") ?: "ENBEES_SIGNATURE",
                themeDark = prefs.getBoolean("themeDark", true),
                bgMode = prefs.getString("bgMode", "THEME") ?: "THEME",
                customWallpaperVersion = prefs.getLong("customWallpaperVersion", 0L),
                rows = rows
            )
        }
    }
}

enum class WidgetKind { SLIM, SMALL, LARGE }

abstract class EnbeesWidgetProviderBase : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        saveRowCapacities(context, manager, ids)
        EnbeesWidgetUpdater.updateAll(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        manager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        // The user dragged the widget taller or shorter: how many
        // next-up rows fit follows the new height.
        saveRowCapacities(context, manager, intArrayOf(appWidgetId))
        EnbeesWidgetUpdater.updateAll(context)
    }

    override fun onEnabled(context: Context) {
        EnbeesWidgetUpdater.updateAll(context)
    }
}

class EnbeesWidgetSlimProvider : EnbeesWidgetProviderBase()
class EnbeesWidgetSmallProvider : EnbeesWidgetProviderBase()
class EnbeesWidgetLargeProvider : EnbeesWidgetProviderBase()


/** Rows that fit a large widget of this height: header + label + rows. */
fun widgetRowCapacity(heightDp: Int): Int =
    ((heightDp - 138) / 44).coerceIn(1, MAX_ROWS)

private fun saveRowCapacities(context: Context, manager: AppWidgetManager, ids: IntArray) {
    val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
    val editor = prefs.edit()
    ids.forEach { id ->
        val options = runCatching { manager.getAppWidgetOptions(id) }.getOrNull()
        val height = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
        if (height > 0) {
            editor.putInt("rows_$id", widgetRowCapacity(height))
        }
    }
    editor.apply()
}

private fun rowCapacityFor(context: Context, appWidgetId: Int): Int =
    context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
        .getInt("rows_$appWidgetId", 4)
        .coerceIn(1, MAX_ROWS)

class EnbeesWidgetActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val stableId = intent.getStringExtra(EXTRA_STABLE_ID).orEmpty()
        val pending = goAsync()
        val appContext = context.applicationContext
        val token = SessionToken(
            appContext,
            ComponentName(appContext, PlaybackService::class.java)
        )
        // Handle on a background looper: a widget tap must never do
        // queue work on the main thread inside the broadcast window
        // (ANR report 2026-12-30, PLAY_ROW).
        val thread = HandlerThread("enbees-widget-action").apply { start() }
        val handler = Handler(thread.looper)
        // Build the controller on the background looper itself; this
        // media3 version has no Builder.setLooper.
        handler.post {
            val future = runCatching {
                MediaController.Builder(appContext, token).buildAsync()
            }.getOrElse {
                if (action == ACTION_PLAY_ROW && stableId.isNotBlank()) {
                    AudioEngineBridge.requestWidgetPlay(stableId)
                }
                pending.finish()
                thread.quitSafely()
                return@post
            }
            future.addListener(
            {
                runCatching {
                    val controller = future.get()
                    try {
                        handleAction(appContext, controller, action, stableId)
                    } finally {
                        controller.release()
                    }
                }.onFailure {
                    if (action == ACTION_PLAY_ROW && stableId.isNotBlank()) {
                        AudioEngineBridge.requestWidgetPlay(stableId)
                    }
                }
                EnbeesWidgetUpdater.updateAll(appContext)
                pending.finish()
                thread.quitSafely()
            },
                Executor { command -> handler.post(command) }
            )
        }
    }

    private fun handleAction(
        context: Context,
        controller: MediaController,
        action: String,
        stableId: String
    ) {
        when (action) {
            ACTION_PLAY_PAUSE -> {
                if (controller.isPlaying) {
                    controller.pause()
                } else {
                    if (controller.playbackState == Player.STATE_IDLE &&
                        controller.mediaItemCount > 0
                    ) {
                        controller.prepare()
                    }
                    controller.play()
                }
            }
            ACTION_NEXT -> controller.seekToNext()
            ACTION_PREV -> {
                if (controller.currentPosition > 3_500L) {
                    controller.seekTo(0L)
                } else {
                    controller.seekToPrevious()
                }
            }
            ACTION_PLAY_ROW -> {
                if (stableId.isBlank()) return
                val index = (0 until controller.mediaItemCount).firstOrNull { i ->
                    controller.getMediaItemAt(i).mediaId == stableId
                }
                if (index != null) {
                    controller.seekTo(index, 0L)
                    controller.prepare()
                    controller.play()
                } else {
                    // Favorite/recent fallback row, or a queue entry outside
                    // the controller window: the view model resolves it.
                    AudioEngineBridge.requestWidgetPlay(stableId)
                    val open = Intent(context, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                        putExtra(AudioEngineBridge.EXTRA_WIDGET_PLAY_STABLE_ID, stableId)
                    }
                    runCatching { context.startActivity(open) }
                }
            }
        }
    }
}

private fun actionPendingIntent(
    context: Context,
    action: String,
    requestCode: Int,
    stableId: String = ""
): PendingIntent {
    val intent = Intent(context, EnbeesWidgetActionReceiver::class.java).apply {
        this.action = action
        if (stableId.isNotBlank()) {
            putExtra(EXTRA_STABLE_ID, stableId)
            data = Uri.parse("enbees://widget/row/${stableId.hashCode()}")
        }
    }
    return PendingIntent.getBroadcast(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

private fun openAppPendingIntent(context: Context): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        putExtra(AudioEngineBridge.EXTRA_OPEN_NOW_PLAYING, true)
    }
    return PendingIntent.getActivity(
        context,
        900,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )
}

private fun formatTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    return "%d:%02d".format(totalSec / 60, totalSec % 60)
}

private fun buildRemoteViews(
    context: Context,
    snapshot: WidgetSnapshot,
    kind: WidgetKind,
    rowCapacity: Int = 4
): RemoteViews {
    val theme = AppThemeOption.fromKey(snapshot.themeId, snapshot.themeDark)
    val colors = widgetColorsFor(theme)
    val artworkMode = snapshot.bgMode == "ARTWORK"
    val artwork = loadArtworkBitmap(context, snapshot.currentAsTrack(), 256)
    val textColor = if (artworkMode && artwork != null) Color.WHITE else colors.text
    val mutedColor = if (artworkMode && artwork != null) {
        Color.argb(210, 255, 255, 255)
    } else {
        colors.mutedText
    }
    val accent = colors.accent
    val onAccent = colors.onAccent

    if (kind != WidgetKind.SMALL) {
        return buildStripRemoteViews(
            context, snapshot, kind, artwork, colors, textColor, mutedColor, rowCapacity
        )
    }
    val views = RemoteViews(context.packageName, R.layout.widget_enbees_small)
    views.setImageViewBitmap(
        R.id.widget_background,
        backgroundBitmap(
            context, snapshot, artwork,
            colors.bgTop, colors.bgMid, colors.bgBottom, large = false
        )
    )
    views.setImageViewBitmap(
        R.id.widget_artwork,
        roundedBitmap(artwork ?: logoBitmap(context), 256, 42f)
    )
    views.setTextViewText(R.id.widget_title, snapshot.title)
    views.setTextViewText(R.id.widget_artist, snapshot.artist)
    views.setTextColor(R.id.widget_brand, mutedColor)
    views.setTextColor(R.id.widget_title, textColor)
    views.setTextColor(R.id.widget_artist, mutedColor)
    views.setTextColor(R.id.widget_position, mutedColor)
    views.setTextColor(R.id.widget_duration, mutedColor)
    views.setTextViewText(R.id.widget_position, formatTime(snapshot.positionMs))
    views.setTextViewText(R.id.widget_duration, formatTime(snapshot.durationMs))
    val progress = if (snapshot.durationMs > 0L) {
        ((snapshot.positionMs.coerceIn(0L, snapshot.durationMs) * 1000L) /
            snapshot.durationMs).toInt()
    } else {
        0
    }
    views.setProgressBar(R.id.widget_progress, 1000, progress, false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        views.setColorStateList(
            R.id.widget_progress,
            "setProgressTintList",
            ColorStateList.valueOf(accent)
        )
    }
    views.setImageViewBitmap(
        R.id.widget_play,
        playButtonBitmap(snapshot.isPlaying, accent, onAccent)
    )
    // RemoteViews has no setColorFilter; reflection setInt is the
    // documented route to ImageView.setColorFilter(int).
    views.setInt(R.id.widget_prev, "setColorFilter", textColor)
    views.setInt(R.id.widget_next, "setColorFilter", textColor)

    val open = openAppPendingIntent(context)
    views.setOnClickPendingIntent(R.id.widget_artwork, open)
    views.setOnClickPendingIntent(R.id.widget_title_block, open)
    views.setOnClickPendingIntent(
        R.id.widget_play,
        actionPendingIntent(context, ACTION_PLAY_PAUSE, 901)
    )
    views.setOnClickPendingIntent(
        R.id.widget_next,
        actionPendingIntent(context, ACTION_NEXT, 902)
    )
    views.setOnClickPendingIntent(
        R.id.widget_prev,
        actionPendingIntent(context, ACTION_PREV, 903)
    )

    return views
}

/**
 * Slim 4x1 and large 4x4: transparent background, a slim glass strip
 * (title left, prev/next pill), the Enbees emblem big at the right as
 * if outside the strip, square play button overlapping its lower
 * left, and on large a floating glass list box below. Everything
 * follows the selected theme; ARTWORK mode tints the glass with the
 * blurred artwork instead.
 */
private fun buildStripRemoteViews(
    context: Context,
    snapshot: WidgetSnapshot,
    kind: WidgetKind,
    artwork: Bitmap?,
    colors: WidgetThemeColors,
    textColor: Int,
    mutedColor: Int,
    rowCapacity: Int = 4
): RemoteViews {
    val large = kind == WidgetKind.LARGE
    val views = RemoteViews(
        context.packageName,
        if (large) R.layout.widget_enbees_large else R.layout.widget_enbees_slim
    )
    views.setImageViewBitmap(
        R.id.widget_paper,
        glassBitmap(context, snapshot, artwork, colors, 640, 112, 30f)
    )
    views.setImageViewBitmap(
        R.id.widget_pill_bg,
        solidRoundedBitmap(withAlpha(colors.bgMid, 238), 220, 96, 48f)
    )
    views.setImageViewBitmap(
        R.id.widget_logo_disc,
        emblemBitmap(context, colors.accent, artwork)
    )
    views.setTextViewText(R.id.widget_title, snapshot.title)
    views.setTextViewText(R.id.widget_artist, snapshot.artist)
    views.setTextColor(R.id.widget_title, textColor)
    views.setTextColor(R.id.widget_artist, mutedColor)
    views.setImageViewBitmap(
        R.id.widget_play,
        playSquareBitmap(snapshot.isPlaying, colors.accent, colors.onAccent)
    )
    views.setInt(R.id.widget_prev, "setColorFilter", textColor)
    views.setInt(R.id.widget_next, "setColorFilter", textColor)

    val open = openAppPendingIntent(context)
    views.setOnClickPendingIntent(R.id.widget_logo_disc, open)
    views.setOnClickPendingIntent(R.id.widget_title_block, open)
    views.setOnClickPendingIntent(
        R.id.widget_play,
        actionPendingIntent(context, ACTION_PLAY_PAUSE, 901)
    )
    views.setOnClickPendingIntent(
        R.id.widget_next,
        actionPendingIntent(context, ACTION_NEXT, 902)
    )
    views.setOnClickPendingIntent(
        R.id.widget_prev,
        actionPendingIntent(context, ACTION_PREV, 903)
    )

    if (large) {
        views.setImageViewBitmap(
            R.id.widget_list_bg,
            glassBitmap(context, snapshot, artwork, colors, 640, 460, 36f)
        )
        views.setTextColor(R.id.widget_queue_label, mutedColor)
        views.setTextColor(R.id.widget_queue_empty, mutedColor)
        views.setViewVisibility(
            R.id.widget_queue_empty,
            if (snapshot.rows.isEmpty()) View.VISIBLE else View.GONE
        )
        val rowIds = listOf(
            R.id.widget_row_0, R.id.widget_row_1, R.id.widget_row_2, R.id.widget_row_3, R.id.widget_row_4, R.id.widget_row_5, R.id.widget_row_6, R.id.widget_row_7, R.id.widget_row_8, R.id.widget_row_9, R.id.widget_row_10, R.id.widget_row_11
        )
        val thumbIds = listOf(
            R.id.widget_row_thumb_0, R.id.widget_row_thumb_1, R.id.widget_row_thumb_2, R.id.widget_row_thumb_3, R.id.widget_row_thumb_4, R.id.widget_row_thumb_5, R.id.widget_row_thumb_6, R.id.widget_row_thumb_7, R.id.widget_row_thumb_8, R.id.widget_row_thumb_9, R.id.widget_row_thumb_10, R.id.widget_row_thumb_11
        )
        val titleIds = listOf(
            R.id.widget_row_title_0, R.id.widget_row_title_1, R.id.widget_row_title_2, R.id.widget_row_title_3, R.id.widget_row_title_4, R.id.widget_row_title_5, R.id.widget_row_title_6, R.id.widget_row_title_7, R.id.widget_row_title_8, R.id.widget_row_title_9, R.id.widget_row_title_10, R.id.widget_row_title_11
        )
        val artistIds = listOf(
            R.id.widget_row_artist_0, R.id.widget_row_artist_1, R.id.widget_row_artist_2, R.id.widget_row_artist_3, R.id.widget_row_artist_4, R.id.widget_row_artist_5, R.id.widget_row_artist_6, R.id.widget_row_artist_7, R.id.widget_row_artist_8, R.id.widget_row_artist_9, R.id.widget_row_artist_10, R.id.widget_row_artist_11
        )
        val durationIds = listOf(
            R.id.widget_row_duration_0, R.id.widget_row_duration_1, R.id.widget_row_duration_2, R.id.widget_row_duration_3, R.id.widget_row_duration_4, R.id.widget_row_duration_5, R.id.widget_row_duration_6, R.id.widget_row_duration_7, R.id.widget_row_duration_8, R.id.widget_row_duration_9, R.id.widget_row_duration_10, R.id.widget_row_duration_11
        )
        rowIds.forEachIndexed { index, rowId ->
            val row = if (index < rowCapacity) snapshot.rows.getOrNull(index) else null
            if (row == null) {
                views.setViewVisibility(rowId, View.GONE)
            } else {
                views.setViewVisibility(rowId, View.VISIBLE)
                views.setTextViewText(titleIds[index], row.title)
                views.setTextViewText(artistIds[index], row.artist)
                views.setTextViewText(durationIds[index], formatTime(row.durationMs))
                views.setTextColor(titleIds[index], textColor)
                views.setTextColor(artistIds[index], mutedColor)
                views.setTextColor(durationIds[index], mutedColor)
                val thumb = loadArtworkBitmap(context, row.toTrackEntity(), 96)
                    ?: initialBitmap(row.title, colors.accent, colors.onAccent)
                views.setImageViewBitmap(thumbIds[index], roundedBitmap(thumb, 96, 48f))
                views.setOnClickPendingIntent(
                    rowId,
                    actionPendingIntent(context, ACTION_PLAY_ROW, 910 + index, row.stableId)
                )
            }
        }
    }
    return views
}

private fun withAlpha(color: Int, alpha: Int): Int =
    Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

/** Translucent glass: theme gradient, or blurred artwork / custom photo. */
private fun glassBitmap(
    context: Context,
    snapshot: WidgetSnapshot,
    artwork: Bitmap?,
    colors: WidgetThemeColors,
    width: Int,
    height: Int,
    radiusPx: Float
): Bitmap {
    val photo = when {
        snapshot.bgMode == "ARTWORK" -> artwork
        snapshot.customWallpaperVersion > 0L -> runCatching {
            val file = CustomWallpaperStore.fileFor(context, CustomWallpaperSlot.THEME)
            if (file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
        }.getOrNull()
        else -> null
    }
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val clip = Path().apply {
        addRoundRect(
            RectF(0f, 0f, width.toFloat(), height.toFloat()),
            radiusPx, radiusPx, Path.Direction.CW
        )
    }
    canvas.clipPath(clip)
    if (photo != null) {
        val tiny = Bitmap.createScaledBitmap(photo, 48, 48, true)
        val blurred = Bitmap.createScaledBitmap(tiny, width, height, true)
        canvas.drawBitmap(
            blurred, 0f, 0f,
            Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = 205 }
        )
        val shade = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                Color.argb(80, 10, 6, 3),
                Color.argb(150, 10, 6, 3),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
    } else {
        val gradient = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width * 0.3f, height.toFloat(),
                intArrayOf(
                    withAlpha(colors.bgTop, 198),
                    withAlpha(colors.bgMid, 198),
                    withAlpha(colors.bgBottom, 198)
                ),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), gradient)
    }
    return out
}

private fun solidRoundedBitmap(color: Int, width: Int, height: Int, radiusPx: Float): Bitmap {
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawRoundRect(
        RectF(0f, 0f, width.toFloat(), height.toFloat()),
        radiusPx, radiusPx,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    )
    return out
}

private fun playSquareBitmap(isPlaying: Boolean, accent: Int, onAccent: Int): Bitmap {
    val size = 144
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawRoundRect(
        RectF(2f, 2f, size - 2f, size - 2f), 62f, 62f,
        Paint(Paint.ANTI_ALIAS_FLAG).apply { color = withAlpha(accent, 232) }
    )
    val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(onAccent, 242)
    }
    if (isPlaying) {
        canvas.drawRoundRect(RectF(48f, 42f, 64f, 102f), 5f, 5f, glyph)
        canvas.drawRoundRect(RectF(80f, 42f, 96f, 102f), 5f, 5f, glyph)
    } else {
        val path = Path().apply {
            moveTo(56f, 40f)
            lineTo(104f, 72f)
            lineTo(56f, 104f)
            close()
        }
        canvas.drawPath(path, glyph)
    }
    return out
}

/**
 * The Enbees emblem with its black surround removed and enlarged,
 * recolored to the theme accent while keeping its shading, with the
 * current artwork inside its smallest center circle.
 */
private fun emblemBitmap(context: Context, accent: Int, artwork: Bitmap?): Bitmap {
    val size = 320
    val logo = logoBitmap(context)
    val side = min(logo.width, logo.height)
    val inset = (side * 0.18f).toInt()
    val cropped = Bitmap.createBitmap(
        logo,
        (logo.width - side) / 2 + inset,
        (logo.height - side) / 2 + inset,
        side - inset * 2,
        side - inset * 2
    )
    val scaled = Bitmap.createScaledBitmap(cropped, size, size, true)
    val pixels = IntArray(size * size)
    scaled.getPixels(pixels, 0, size, 0, 0, size, size)
    val ar = Color.red(accent)
    val ag = Color.green(accent)
    val ab = Color.blue(accent)
    for (i in pixels.indices) {
        val px = pixels[i]
        val lum = max(Color.red(px), max(Color.green(px), Color.blue(px)))
        val alpha = ((lum - 18) * 3.2f).toInt().coerceIn(0, 255)
        val shade = 0.5f + 0.5f * (lum / 255f)
        pixels[i] = Color.argb(
            alpha,
            (ar * shade).toInt().coerceIn(0, 255),
            (ag * shade).toInt().coerceIn(0, 255),
            (ab * shade).toInt().coerceIn(0, 255)
        )
    }
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, size, 0, 0, size, size)
    if (artwork != null) {
        val canvas = Canvas(out)
        val center = size / 2f
        val radius = size * 0.115f
        canvas.save()
        val circle = Path().apply {
            addCircle(center, center, radius, Path.Direction.CW)
        }
        canvas.clipPath(circle)
        val art = centerCropSquare(artwork, (radius * 2).toInt().coerceAtLeast(8))
        canvas.drawBitmap(
            art, center - radius, center - radius,
            Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        )
        canvas.restore()
        canvas.drawCircle(
            center, center, radius,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 5f
                color = Color.argb(220, 20, 14, 8)
            }
        )
    }
    return out
}

private fun loadArtworkBitmap(context: Context, track: TrackEntity, sizePx: Int): Bitmap? {
    if (track.stableId.isBlank() && track.albumId <= 0L && track.filePath.isBlank()) {
        return null
    }
    val bytes = runCatching {
        runBlocking {
            withTimeoutOrNull(4_000L) {
                AlbumArtResolver.getArtworkBytes(context, track)
            }
        }
    }.getOrNull() ?: return null
    return decodeDownscaled(bytes, sizePx)
}

private fun decodeDownscaled(bytes: ByteArray, sizePx: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= sizePx) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options) ?: return null
    return centerCropSquare(decoded, sizePx)
}

private fun centerCropSquare(source: Bitmap, sizePx: Int): Bitmap {
    val side = min(source.width, source.height)
    val x = (source.width - side) / 2
    val y = (source.height - side) / 2
    val cropped = Bitmap.createBitmap(source, x, y, side, side)
    return if (cropped.width == sizePx) {
        cropped
    } else {
        Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true)
    }
}

private fun roundedBitmap(source: Bitmap, sizePx: Int, radiusPx: Float): Bitmap {
    val square = centerCropSquare(source, sizePx)
    val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val path = Path().apply {
        addRoundRect(
            RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()),
            radiusPx,
            radiusPx,
            Path.Direction.CW
        )
    }
    canvas.clipPath(path)
    canvas.drawBitmap(square, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    return out
}

private fun logoBitmap(context: Context): Bitmap {
    val decoded = runCatching {
        BitmapFactory.decodeResource(context.resources, R.drawable.enbees_logo)
    }.getOrNull()
    if (decoded != null) return decoded
    val out = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
    Canvas(out).drawColor(Color.rgb(43, 26, 16))
    return out
}

private fun initialBitmap(title: String, accent: Int, onAccent: Int): Bitmap {
    val size = 96
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(accent)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = onAccent
        textSize = 44f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    val letter = title.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "E"
    val bounds = Rect()
    paint.getTextBounds(letter, 0, letter.length, bounds)
    canvas.drawText(letter, size / 2f, size / 2f + bounds.height() / 2f, paint)
    return out
}

private fun playButtonBitmap(isPlaying: Boolean, accent: Int, onAccent: Int): Bitmap {
    val size = 144
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(accent, 232)
    }
    canvas.drawCircle(size / 2f, size / 2f, size / 2f - 2f, circle)
    val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = withAlpha(onAccent, 242)
    }
    if (isPlaying) {
        canvas.drawRoundRect(RectF(48f, 42f, 64f, 102f), 5f, 5f, glyph)
        canvas.drawRoundRect(RectF(80f, 42f, 96f, 102f), 5f, 5f, glyph)
    } else {
        val path = Path().apply {
            moveTo(56f, 40f)
            lineTo(104f, 72f)
            lineTo(56f, 104f)
            close()
        }
        canvas.drawPath(path, glyph)
    }
    return out
}

private fun backgroundBitmap(
    context: Context,
    snapshot: WidgetSnapshot,
    artwork: Bitmap?,
    bgTop: Int,
    bgMid: Int,
    bgBottom: Int,
    large: Boolean
): Bitmap {
    val width = 640
    val height = if (large) 640 else 320
    val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    val artworkBackground = if (snapshot.bgMode == "ARTWORK") artwork else null
    val customPhoto = if (snapshot.bgMode != "ARTWORK" &&
        snapshot.customWallpaperVersion > 0L
    ) {
        runCatching {
            val file = CustomWallpaperStore.fileFor(context, CustomWallpaperSlot.THEME)
            if (file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
        }.getOrNull()
    } else {
        null
    }

    val photo = artworkBackground ?: customPhoto
    if (photo != null) {
        // Cheap blur: shrink hard, then stretch back with filtering.
        val tiny = Bitmap.createScaledBitmap(photo, 48, 48, true)
        val blurred = Bitmap.createScaledBitmap(tiny, width, height, true)
        canvas.drawBitmap(blurred, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        val shade = Paint().apply {
            shader = LinearGradient(
                0f, 0f, 0f, height.toFloat(),
                Color.argb(70, 10, 6, 3),
                Color.argb(175, 10, 6, 3),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), shade)
    } else {
        val gradient = Paint().apply {
            shader = LinearGradient(
                0f, 0f, width * 0.25f, height.toFloat(),
                intArrayOf(bgTop, bgMid, bgBottom),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), gradient)
    }
    return roundedCorners(out, 56f)
}

private fun roundedCorners(source: Bitmap, radiusPx: Float): Bitmap {
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val path = Path().apply {
        addRoundRect(
            RectF(0f, 0f, source.width.toFloat(), source.height.toFloat()),
            radiusPx,
            radiusPx,
            Path.Direction.CW
        )
    }
    canvas.clipPath(path)
    canvas.drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    return out
}
