package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Bespoke minimalist monoline icon set for Enbees Music.
 * Designed around clean architectural geometry and fine 1.65-stroke proportions
 * inspired by precision hi-fi hardware engravings rather than generic stock glyphs.
 */
object EnbeesIcons {

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = "Enbees_$name",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply(block).build()
    }

    private fun ImageVector.Builder.stroke(
        strokeWidth: Float = 1.65f,
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit
    ) {
        path(
            fill = null,
            stroke = SolidColor(Color.Black),
            strokeLineWidth = strokeWidth,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block
        )
    }

    private fun ImageVector.Builder.filled(
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit
    ) {
        path(
            fill = SolidColor(Color.Black),
            pathBuilder = block
        )
    }

    // --- Navigation ---
    val Library: ImageVector by lazy {
        icon("Library") {
            stroke {
                // Album spines on a shelf with a leaning vinyl disc
                moveTo(4.5f, 5f); lineTo(4.5f, 18.5f)
                moveTo(8f, 5f); lineTo(8f, 18.5f)
                moveTo(4.5f, 5f); lineTo(8f, 5f)
                moveTo(11f, 6.5f); lineTo(11f, 18.5f)
                moveTo(19.8f, 12.8f)
                arcToRelative(5.3f, 5.3f, 0f, true, true, -10.6f, 0f)
                arcToRelative(5.3f, 5.3f, 0f, true, true, 10.6f, 0f)
                moveTo(3.5f, 20f); lineTo(20.5f, 20f)
            }
            filled {
                moveTo(15.6f, 12.8f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, -2.2f, 0f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, 2.2f, 0f)
            }
        }
    }

    val LibraryFilled: ImageVector by lazy {
        icon("LibraryFilled") {
            stroke(strokeWidth = 2.0f) {
                // Album spines on a shelf with a leaning vinyl disc
                moveTo(4.5f, 5f); lineTo(4.5f, 18.5f)
                moveTo(8f, 5f); lineTo(8f, 18.5f)
                moveTo(4.5f, 5f); lineTo(8f, 5f)
                moveTo(11f, 6.5f); lineTo(11f, 18.5f)
                moveTo(19.8f, 12.8f)
                arcToRelative(5.3f, 5.3f, 0f, true, true, -10.6f, 0f)
                arcToRelative(5.3f, 5.3f, 0f, true, true, 10.6f, 0f)
                moveTo(3.5f, 20f); lineTo(20.5f, 20f)
            }
            filled {
                moveTo(15.6f, 12.8f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, -2.2f, 0f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, 2.2f, 0f)
            }
        }
    }

    val Playlists: ImageVector by lazy {
        icon("Playlists") {
            stroke {
                // Stacked playlist cards with a play mark
                moveTo(7.5f, 4.5f); lineTo(17.5f, 4.5f)
                curveTo(18.9f, 4.5f, 20f, 5.6f, 20f, 7f)
                lineTo(20f, 15f)
                moveTo(4.5f, 8f); lineTo(15f, 8f)
                curveTo(16.4f, 8f, 17.5f, 9.1f, 17.5f, 10.5f)
                lineTo(17.5f, 17.5f)
                curveTo(17.5f, 18.9f, 16.4f, 20f, 15f, 20f)
                lineTo(7f, 20f)
                curveTo(5.6f, 20f, 4.5f, 18.9f, 4.5f, 17.5f)
                lineTo(4.5f, 8f)
                close()
            }
            filled {
                moveTo(9.8f, 11.2f); lineTo(14.6f, 14f); lineTo(9.8f, 16.8f)
                close()
            }
        }
    }

    val Equalizer: ImageVector by lazy {
        icon("Equalizer") {
            stroke {
                // Four fader rails with round knobs at musical heights
                moveTo(5.5f, 4.5f); lineTo(5.5f, 19.5f)
                moveTo(10.2f, 4.5f); lineTo(10.2f, 19.5f)
                moveTo(14.8f, 4.5f); lineTo(14.8f, 19.5f)
                moveTo(19.5f, 4.5f); lineTo(19.5f, 19.5f)
            }
            filled {
                moveTo(7.4f, 9f); arcToRelative(1.9f, 1.9f, 0f, true, true, -3.8f, 0f)
                arcToRelative(1.9f, 1.9f, 0f, true, true, 3.8f, 0f)
                moveTo(12.1f, 15f); arcToRelative(1.9f, 1.9f, 0f, true, true, -3.8f, 0f)
                arcToRelative(1.9f, 1.9f, 0f, true, true, 3.8f, 0f)
                moveTo(16.7f, 7f); arcToRelative(1.9f, 1.9f, 0f, true, true, -3.8f, 0f)
                arcToRelative(1.9f, 1.9f, 0f, true, true, 3.8f, 0f)
                moveTo(21.4f, 12.5f); arcToRelative(1.9f, 1.9f, 0f, true, true, -3.8f, 0f)
                arcToRelative(1.9f, 1.9f, 0f, true, true, 3.8f, 0f)
            }
        }
    }

    val Insights: ImageVector by lazy {
        icon("Insights") {
            stroke {
                moveTo(4.5f, 18.5f)
                lineTo(19.5f, 18.5f)
                moveTo(6.5f, 15.5f)
                lineTo(6.5f, 12.5f)
                moveTo(11f, 15.5f)
                lineTo(11f, 7.5f)
                moveTo(15.5f, 15.5f)
                lineTo(15.5f, 10.5f)
                moveTo(18.5f, 15.5f)
                lineTo(18.5f, 5.5f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            stroke {
                // Tuning gear: ring, eight spokes, centre hub
                moveTo(16.4f, 12f)
                arcToRelative(4.4f, 4.4f, 0f, true, true, -8.8f, 0f)
                arcToRelative(4.4f, 4.4f, 0f, true, true, 8.8f, 0f)
                moveTo(12f, 3.6f); lineTo(12f, 6.2f)
                moveTo(12f, 17.8f); lineTo(12f, 20.4f)
                moveTo(3.6f, 12f); lineTo(6.2f, 12f)
                moveTo(17.8f, 12f); lineTo(20.4f, 12f)
                moveTo(6.1f, 6.1f); lineTo(7.9f, 7.9f)
                moveTo(16.1f, 16.1f); lineTo(17.9f, 17.9f)
                moveTo(17.9f, 6.1f); lineTo(16.1f, 7.9f)
                moveTo(7.9f, 16.1f); lineTo(6.1f, 17.9f)
            }
            filled {
                moveTo(13.2f, 12f)
                arcToRelative(1.2f, 1.2f, 0f, true, true, -2.4f, 0f)
                arcToRelative(1.2f, 1.2f, 0f, true, true, 2.4f, 0f)
            }
        }
    }

    // --- Transport & Player Controls ---
    val Play: ImageVector by lazy {
        icon("Play") {
            filled {
                moveTo(8.2f, 5.6f)
                curveTo(8.2f, 4.7f, 9.2f, 4.2f, 9.9f, 4.7f)
                lineTo(18.7f, 11.1f)
                curveTo(19.3f, 11.5f, 19.3f, 12.5f, 18.7f, 12.9f)
                lineTo(9.9f, 19.3f)
                curveTo(9.2f, 19.8f, 8.2f, 19.3f, 8.2f, 18.4f)
                close()
            }
        }
    }

    val Pause: ImageVector by lazy {
        icon("Pause") {
            filled {
                moveTo(7.3f, 5.2f)
                lineTo(9.8f, 5.2f)
                arcToRelative(1f, 1f, 0f, false, true, 1f, 1f)
                lineTo(10.8f, 17.8f)
                arcToRelative(1f, 1f, 0f, false, true, -1f, 1f)
                lineTo(7.3f, 18.8f)
                arcToRelative(1f, 1f, 0f, false, true, -1f, -1f)
                lineTo(6.3f, 6.2f)
                arcToRelative(1f, 1f, 0f, false, true, 1f, -1f)
                close()

                moveTo(14.2f, 5.2f)
                lineTo(16.7f, 5.2f)
                arcToRelative(1f, 1f, 0f, false, true, 1f, 1f)
                lineTo(17.7f, 17.8f)
                arcToRelative(1f, 1f, 0f, false, true, -1f, 1f)
                lineTo(14.2f, 18.8f)
                arcToRelative(1f, 1f, 0f, false, true, -1f, -1f)
                lineTo(13.2f, 6.2f)
                arcToRelative(1f, 1f, 0f, false, true, 1f, -1f)
                close()
            }
        }
    }

    val SkipNext: ImageVector by lazy {
        icon("SkipNext") {
            filled {
                moveTo(6.2f, 6.2f)
                curveTo(6.2f, 5.4f, 7.1f, 5.0f, 7.7f, 5.5f)
                lineTo(15.2f, 11.2f)
                curveTo(15.7f, 11.6f, 15.7f, 12.4f, 15.2f, 12.8f)
                lineTo(7.7f, 18.5f)
                curveTo(7.1f, 19.0f, 6.2f, 18.6f, 6.2f, 17.8f)
                close()
            }
            stroke(strokeWidth = 1.9f) {
                moveTo(17.5f, 6.2f)
                lineTo(17.5f, 17.8f)
            }
        }
    }

    val SkipPrevious: ImageVector by lazy {
        icon("SkipPrevious") {
            filled {
                moveTo(17.8f, 6.2f)
                curveTo(17.8f, 5.4f, 16.9f, 5.0f, 16.3f, 5.5f)
                lineTo(8.8f, 11.2f)
                curveTo(8.3f, 11.6f, 8.3f, 12.4f, 8.8f, 12.8f)
                lineTo(16.3f, 18.5f)
                curveTo(16.9f, 19.0f, 17.8f, 18.6f, 17.8f, 17.8f)
                close()
            }
            stroke(strokeWidth = 1.9f) {
                moveTo(6.5f, 6.2f)
                lineTo(6.5f, 17.8f)
            }
        }
    }

    val HeartOutline: ImageVector by lazy {
        icon("HeartOutline") {
            stroke {
                moveTo(12f, 19.2f)
                curveTo(12f, 19.2f, 4.5f, 14.3f, 4.5f, 9.2f)
                curveTo(4.5f, 6.4f, 6.6f, 4.6f, 8.9f, 4.6f)
                curveTo(10.3f, 4.6f, 11.4f, 5.4f, 12f, 6.6f)
                curveTo(12.6f, 5.4f, 13.7f, 4.6f, 15.1f, 4.6f)
                curveTo(17.4f, 4.6f, 19.5f, 6.4f, 19.5f, 9.2f)
                curveTo(19.5f, 14.3f, 12f, 19.2f, 12f, 19.2f)
                close()
            }
        }
    }

    val HeartFilled: ImageVector by lazy {
        icon("HeartFilled") {
            filled {
                moveTo(12f, 19.2f)
                curveTo(12f, 19.2f, 4.5f, 14.3f, 4.5f, 9.2f)
                curveTo(4.5f, 6.4f, 6.6f, 4.6f, 8.9f, 4.6f)
                curveTo(10.3f, 4.6f, 11.4f, 5.4f, 12f, 6.6f)
                curveTo(12.6f, 5.4f, 13.7f, 4.6f, 15.1f, 4.6f)
                curveTo(17.4f, 4.6f, 19.5f, 6.4f, 19.5f, 9.2f)
                curveTo(19.5f, 14.3f, 12f, 19.2f, 12f, 19.2f)
                close()
            }
        }
    }

    val Lyrics: ImageVector by lazy {
        icon("Lyrics") {
            stroke {
                moveTo(5.2f, 5.5f)
                lineTo(18.8f, 5.5f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, 2.2f, 2.2f)
                lineTo(21f, 14.3f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, -2.2f, 2.2f)
                lineTo(10.8f, 16.5f)
                lineTo(6.5f, 19.8f)
                lineTo(6.5f, 16.5f)
                lineTo(5.2f, 16.5f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, -2.2f, -2.2f)
                lineTo(3f, 7.7f)
                arcToRelative(2.2f, 2.2f, 0f, false, true, 2.2f, -2.2f)
                close()
            }
            stroke(strokeWidth = 1.6f) {
                moveTo(8f, 9.7f)
                lineTo(16f, 9.7f)
                moveTo(8f, 12.8f)
                lineTo(13.2f, 12.8f)
            }
        }
    }

    val Queue: ImageVector by lazy {
        icon("Queue") {
            stroke {
                moveTo(4.5f, 7f)
                lineTo(19.5f, 7f)
                moveTo(4.5f, 12f)
                lineTo(16f, 12f)
                moveTo(4.5f, 17f)
                lineTo(12.5f, 17f)
            }
            filled {
                moveTo(19.5f, 17f)
                arcToRelative(1.35f, 1.35f, 0f, true, true, -2.7f, 0f)
                arcToRelative(1.35f, 1.35f, 0f, true, true, 2.7f, 0f)
            }
        }
    }

    val MoreDots: ImageVector by lazy {
        icon("MoreDots") {
            filled {
                moveTo(7.4f, 12f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, -2.9f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, 2.9f, 0f)
                moveTo(13.45f, 12f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, -2.9f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, 2.9f, 0f)
                moveTo(19.5f, 12f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, -2.9f, 0f)
                arcToRelative(1.45f, 1.45f, 0f, true, true, 2.9f, 0f)
            }
        }
    }

    val Shuffle: ImageVector by lazy {
        icon("Shuffle") {
            stroke {
                moveTo(4.5f, 8f)
                lineTo(8.2f, 8f)
                lineTo(15.6f, 16f)
                lineTo(19.5f, 16f)
                moveTo(4.5f, 16f)
                lineTo(8.2f, 16f)
                lineTo(10.8f, 13.2f)
                moveTo(13.2f, 10.8f)
                lineTo(15.6f, 8f)
                lineTo(19.5f, 8f)
                moveTo(17.5f, 6f)
                lineTo(19.7f, 8f)
                lineTo(17.5f, 10f)
                moveTo(17.5f, 14f)
                lineTo(19.7f, 16f)
                lineTo(17.5f, 18f)
            }
        }
    }

    val SmartShuffle: ImageVector by lazy {
        icon("SmartShuffle") {
            stroke {
                moveTo(4.2f, 8.8f)
                lineTo(7.8f, 8.8f)
                lineTo(14.8f, 16.2f)
                lineTo(19.2f, 16.2f)
                moveTo(4.2f, 16.2f)
                lineTo(7.8f, 16.2f)
                lineTo(10.3f, 13.6f)
                moveTo(12.8f, 11f)
                lineTo(14.8f, 8.8f)
                lineTo(19.2f, 8.8f)
                moveTo(17.2f, 14.3f)
                lineTo(19.3f, 16.2f)
                lineTo(17.2f, 18.1f)
            }
            // Minimal crisp diamond spark top-right
            filled {
                moveTo(18f, 2.8f)
                lineTo(19.1f, 5.2f)
                lineTo(21.5f, 6.2f)
                lineTo(19.1f, 7.2f)
                lineTo(18f, 9.6f)
                lineTo(16.9f, 7.2f)
                lineTo(14.5f, 6.2f)
                lineTo(16.9f, 5.2f)
                close()
            }
        }
    }

    val Repeat: ImageVector by lazy {
        icon("Repeat") {
            stroke {
                moveTo(16.8f, 5.8f)
                lineTo(19.2f, 8f)
                lineTo(16.8f, 10.2f)
                moveTo(4.8f, 11.5f)
                lineTo(4.8f, 9.8f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, 1.8f, -1.8f)
                lineTo(19f, 8f)

                moveTo(7.2f, 18.2f)
                lineTo(4.8f, 16f)
                lineTo(7.2f, 13.8f)
                moveTo(19.2f, 12.5f)
                lineTo(19.2f, 14.2f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, -1.8f, 1.8f)
                lineTo(5f, 16f)
            }
        }
    }

    val RepeatOne: ImageVector by lazy {
        icon("RepeatOne") {
            stroke {
                moveTo(16.8f, 5.8f)
                lineTo(19.2f, 8f)
                lineTo(16.8f, 10.2f)
                moveTo(4.8f, 11.5f)
                lineTo(4.8f, 9.8f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, 1.8f, -1.8f)
                lineTo(19f, 8f)

                moveTo(7.2f, 18.2f)
                lineTo(4.8f, 16f)
                lineTo(7.2f, 13.8f)
                moveTo(19.2f, 12.5f)
                lineTo(19.2f, 14.2f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, -1.8f, 1.8f)
                lineTo(5f, 16f)
            }
            stroke(strokeWidth = 1.6f) {
                moveTo(12.2f, 14.2f)
                lineTo(12.2f, 9.9f)
                lineTo(11f, 10.8f)
            }
        }
    }

    val VolumeLow: ImageVector by lazy {
        icon("VolumeLow") {
            stroke {
                moveTo(5.5f, 9.8f)
                lineTo(8.5f, 9.8f)
                lineTo(12.5f, 6.2f)
                lineTo(12.5f, 17.8f)
                lineTo(8.5f, 14.2f)
                lineTo(5.5f, 14.2f)
                close()
                moveTo(15.6f, 9.6f)
                curveTo(16.6f, 10.6f, 16.6f, 13.4f, 15.6f, 14.4f)
            }
        }
    }

    val VolumeHigh: ImageVector by lazy {
        icon("VolumeHigh") {
            stroke {
                moveTo(4.5f, 9.8f)
                lineTo(7.5f, 9.8f)
                lineTo(11.5f, 6.2f)
                lineTo(11.5f, 17.8f)
                lineTo(7.5f, 14.2f)
                lineTo(4.5f, 14.2f)
                close()
                moveTo(14.5f, 9.6f)
                curveTo(15.6f, 10.6f, 15.6f, 13.4f, 14.5f, 14.4f)
                moveTo(17.2f, 7.2f)
                curveTo(19.5f, 9.5f, 19.5f, 14.5f, 17.2f, 16.8f)
            }
        }
    }

    // --- Smart Audio Output Device Icons ---
    val OutputPhone: ImageVector by lazy {
        icon("OutputPhone") {
            stroke {
                moveTo(8f, 3.2f)
                lineTo(16f, 3.2f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, 2f)
                lineTo(18f, 18.8f)
                arcToRelative(2f, 2f, 0f, false, true, -2f, 2f)
                lineTo(8f, 20.8f)
                arcToRelative(2f, 2f, 0f, false, true, -2f, -2f)
                lineTo(6f, 5.2f)
                arcToRelative(2f, 2f, 0f, false, true, 2f, -2f)
                close()
            }
            stroke(strokeWidth = 1.5f) {
                moveTo(10.5f, 17.6f)
                lineTo(13.5f, 17.6f)
            }
        }
    }

    val OutputTws: ImageVector by lazy {
        icon("OutputTws") {
            // Left earbud stem + rounded bud
            stroke {
                moveTo(7.8f, 5.5f)
                curveTo(5.6f, 5.5f, 4.2f, 7f, 4.2f, 9f)
                curveTo(4.2f, 10.7f, 5.4f, 11.9f, 7.0f, 12.1f)
                lineTo(7.0f, 18.6f)
                curveTo(7.0f, 19.4f, 7.6f, 19.8f, 8.2f, 19.8f)
                curveTo(8.9f, 19.8f, 9.4f, 19.4f, 9.4f, 18.6f)
                lineTo(9.4f, 10.4f)
                curveTo(10.2f, 9.8f, 10.6f, 8.8f, 10.6f, 7.8f)
                curveTo(10.6f, 6.4f, 9.4f, 5.5f, 7.8f, 5.5f)
                close()
            }
            // Right earbud stem + rounded bud
            stroke {
                moveTo(16.2f, 5.5f)
                curveTo(18.4f, 5.5f, 19.8f, 7f, 19.8f, 9f)
                curveTo(19.8f, 10.7f, 18.6f, 11.9f, 17.0f, 12.1f)
                lineTo(17.0f, 18.6f)
                curveTo(17.0f, 19.4f, 16.4f, 19.8f, 15.8f, 19.8f)
                curveTo(15.1f, 19.8f, 14.6f, 19.4f, 14.6f, 18.6f)
                lineTo(14.6f, 10.4f)
                curveTo(13.8f, 9.8f, 13.4f, 8.8f, 13.4f, 7.8f)
                curveTo(13.4f, 6.4f, 14.6f, 5.5f, 16.2f, 5.5f)
                close()
            }
        }
    }

    val OutputHeadphones: ImageVector by lazy {
        icon("OutputHeadphones") {
            stroke {
                moveTo(4.5f, 14.2f)
                lineTo(4.5f, 11.8f)
                curveTo(4.5f, 7.5f, 7.8f, 4.2f, 12f, 4.2f)
                curveTo(16.2f, 4.2f, 19.5f, 7.5f, 19.5f, 11.8f)
                lineTo(19.5f, 14.2f)
            }
            stroke {
                moveTo(4.5f, 12.8f)
                lineTo(6.3f, 12.8f)
                arcToRelative(1.4f, 1.4f, 0f, false, true, 1.4f, 1.4f)
                lineTo(7.7f, 17.4f)
                arcToRelative(1.4f, 1.4f, 0f, false, true, -1.4f, 1.4f)
                lineTo(5.6f, 18.8f)
                arcToRelative(1.5f, 1.5f, 0f, false, true, -1.5f, -1.5f)
                lineTo(4.1f, 14.2f)
                close()

                moveTo(19.5f, 12.8f)
                lineTo(17.7f, 12.8f)
                arcToRelative(1.4f, 1.4f, 0f, false, false, -1.4f, 1.4f)
                lineTo(16.3f, 17.4f)
                arcToRelative(1.4f, 1.4f, 0f, false, false, 1.4f, 1.4f)
                lineTo(18.4f, 18.8f)
                arcToRelative(1.5f, 1.5f, 0f, false, false, 1.5f, -1.5f)
                lineTo(19.9f, 14.2f)
                close()
            }
        }
    }

    val OutputCar: ImageVector by lazy {
        icon("OutputCar") {
            stroke {
                // Sleek minimalist front car cabin & grille silhouette
                moveTo(5.6f, 11.2f)
                lineTo(7.4f, 6.8f)
                curveTo(7.8f, 5.9f, 8.6f, 5.3f, 9.6f, 5.3f)
                lineTo(14.4f, 5.3f)
                curveTo(15.4f, 5.3f, 16.2f, 5.9f, 16.6f, 6.8f)
                lineTo(18.4f, 11.2f)
                moveTo(4.2f, 12.8f)
                curveTo(4.2f, 11.9f, 4.9f, 11.2f, 5.8f, 11.2f)
                lineTo(18.2f, 11.2f)
                curveTo(19.1f, 11.2f, 19.8f, 11.9f, 19.8f, 12.8f)
                lineTo(19.8f, 16.2f)
                curveTo(19.8f, 16.9f, 19.2f, 17.4f, 18.6f, 17.4f)
                lineTo(5.4f, 17.4f)
                curveTo(4.8f, 17.4f, 4.2f, 16.9f, 4.2f, 16.2f)
                close()
                moveTo(6.2f, 17.4f)
                lineTo(6.2f, 19.3f)
                moveTo(17.8f, 17.4f)
                lineTo(17.8f, 19.3f)
                moveTo(7.4f, 14.2f)
                lineTo(8.6f, 14.2f)
                moveTo(15.4f, 14.2f)
                lineTo(16.6f, 14.2f)
            }
        }
    }

    val OutputUsbDac: ImageVector by lazy {
        icon("OutputUsbDac") {
            stroke {
                moveTo(9.2f, 4.5f)
                lineTo(14.8f, 4.5f)
                lineTo(14.8f, 8.2f)
                lineTo(9.2f, 8.2f)
                close()
                moveTo(7.2f, 8.2f)
                lineTo(16.8f, 8.2f)
                arcToRelative(1.6f, 1.6f, 0f, false, true, 1.6f, 1.6f)
                lineTo(18.4f, 14.5f)
                curveTo(18.4f, 17.3f, 16.2f, 19.5f, 13.4f, 19.5f)
                lineTo(10.6f, 19.5f)
                curveTo(7.8f, 19.5f, 5.6f, 17.3f, 5.6f, 14.5f)
                lineTo(5.6f, 9.8f)
                arcToRelative(1.6f, 1.6f, 0f, false, true, 1.6f, -1.6f)
                close()
                moveTo(12f, 12.2f)
                lineTo(12f, 15.6f)
            }
        }
    }

    val OutputSpeaker: ImageVector by lazy {
        icon("OutputSpeaker") {
            stroke {
                moveTo(6.8f, 3.8f)
                lineTo(17.2f, 3.8f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, 1.8f, 1.8f)
                lineTo(19f, 18.4f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, -1.8f, 1.8f)
                lineTo(6.8f, 20.2f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, -1.8f, -1.8f)
                lineTo(5f, 5.6f)
                arcToRelative(1.8f, 1.8f, 0f, false, true, 1.8f, -1.8f)
                close()
            }
            stroke {
                moveTo(15.2f, 14.2f)
                arcToRelative(3.2f, 3.2f, 0f, true, true, -6.4f, 0f)
                arcToRelative(3.2f, 3.2f, 0f, true, true, 6.4f, 0f)
            }
            filled {
                moveTo(13.1f, 7.6f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, -2.2f, 0f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, 2.2f, 0f)
            }
        }
    }

    val Pipeline: ImageVector by lazy {
        icon("Pipeline") {
            stroke {
                moveTo(7f, 6f)
                lineTo(7f, 18f)
                moveTo(11f, 6f)
                lineTo(19f, 6f)
                moveTo(11f, 12f)
                lineTo(17f, 12f)
                moveTo(11f, 18f)
                lineTo(19f, 18f)
            }
            filled {
                moveTo(8.8f, 6f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, -3.6f, 0f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, 3.6f, 0f)
                moveTo(8.8f, 12f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, -3.6f, 0f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, 3.6f, 0f)
                moveTo(8.8f, 18f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, -3.6f, 0f)
                arcToRelative(1.8f, 1.8f, 0f, true, true, 3.6f, 0f)
            }
        }
    }

    val Globe: ImageVector by lazy {
        icon("Globe") {
            stroke {
                moveTo(20f, 12f)
                arcToRelative(8f, 8f, 0f, true, true, -16f, 0f)
                arcToRelative(8f, 8f, 0f, true, true, 16f, 0f)
                moveTo(4.5f, 12f)
                lineTo(19.5f, 12f)
                moveTo(12f, 4f)
                curveTo(14.5f, 6.6f, 14.5f, 17.4f, 12f, 20f)
                moveTo(12f, 4f)
                curveTo(9.5f, 6.6f, 9.5f, 17.4f, 12f, 20f)
            }
        }
    }

    val LayoutGrid: ImageVector by lazy {
        icon("LayoutGrid") {
            stroke {
                moveTo(4.5f, 4.5f)
                lineTo(10.5f, 4.5f)
                lineTo(10.5f, 12.5f)
                lineTo(4.5f, 12.5f)
                close()
                moveTo(13.5f, 4.5f)
                lineTo(19.5f, 4.5f)
                lineTo(19.5f, 9.5f)
                lineTo(13.5f, 9.5f)
                close()
                moveTo(4.5f, 15.5f)
                lineTo(10.5f, 15.5f)
                lineTo(10.5f, 19.5f)
                lineTo(4.5f, 19.5f)
                close()
                moveTo(13.5f, 12.5f)
                lineTo(19.5f, 12.5f)
                lineTo(19.5f, 19.5f)
                lineTo(13.5f, 19.5f)
                close()
            }
        }
    }

    // --- Library & Settings stage 2: unified monoline set ---
    val Palette: ImageVector by lazy {
        icon("Palette") {
            stroke {
                moveTo(12f, 4f)
                arcToRelative(8f, 8f, 0f, true, true, -8f, 8f)
                curveTo(4f, 16.5f, 7f, 20f, 11f, 20f)
                curveTo(12.6f, 20f, 13f, 18.8f, 12.4f, 17.4f)
                curveTo(11.9f, 16.2f, 12.8f, 15f, 14.2f, 15f)
                lineTo(16.5f, 15f)
                curveTo(18.4f, 15f, 20f, 13.4f, 20f, 11.4f)
                curveTo(20f, 7.3f, 16.4f, 4f, 12f, 4f)
                close()
            }
            filled {
                moveTo(8.6f, 9.4f); arcToRelative(1.15f, 1.15f, 0f, true, true, -2.3f, 0f)
                arcToRelative(1.15f, 1.15f, 0f, true, true, 2.3f, 0f)
                moveTo(13.6f, 7.6f); arcToRelative(1.15f, 1.15f, 0f, true, true, -2.3f, 0f)
                arcToRelative(1.15f, 1.15f, 0f, true, true, 2.3f, 0f)
                moveTo(17.4f, 11.2f); arcToRelative(1.15f, 1.15f, 0f, true, true, -2.3f, 0f)
                arcToRelative(1.15f, 1.15f, 0f, true, true, 2.3f, 0f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") {
            stroke {
                moveTo(9.5f, 5.5f); lineTo(15.5f, 12f); lineTo(9.5f, 18.5f)
            }
        }
    }

    val ArrowBack: ImageVector by lazy {
        icon("ArrowBack") {
            stroke {
                moveTo(19f, 12f); lineTo(5.5f, 12f)
                moveTo(11f, 6f); lineTo(5f, 12f); lineTo(11f, 18f)
            }
        }
    }

    val HiRes: ImageVector by lazy {
        icon("HiRes") {
            stroke {
                moveTo(5f, 7f); lineTo(5f, 17f)
                moveTo(5f, 12f); lineTo(10f, 12f)
                moveTo(10f, 7f); lineTo(10f, 17f)
                moveTo(14.5f, 17f); lineTo(14.5f, 7f)
                curveTo(17.5f, 7f, 19f, 8.6f, 19f, 10.4f)
                curveTo(19f, 12.2f, 17.5f, 13.6f, 14.5f, 13.6f)
                moveTo(16.8f, 13.6f); lineTo(19.2f, 17f)
            }
        }
    }

    val VinylDisc: ImageVector by lazy {
        icon("VinylDisc") {
            stroke {
                moveTo(20f, 12f)
                arcToRelative(8f, 8f, 0f, true, true, -16f, 0f)
                arcToRelative(8f, 8f, 0f, true, true, 16f, 0f)
                moveTo(16.6f, 12f)
                arcToRelative(4.6f, 4.6f, 0f, true, true, -9.2f, 0f)
                arcToRelative(4.6f, 4.6f, 0f, true, true, 9.2f, 0f)
            }
            filled {
                moveTo(13.1f, 12f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, -2.2f, 0f)
                arcToRelative(1.1f, 1.1f, 0f, true, true, 2.2f, 0f)
            }
        }
    }

    val MusicNote: ImageVector by lazy {
        icon("MusicNote") {
            stroke {
                moveTo(9.5f, 18.2f); lineTo(9.5f, 6f); lineTo(18.5f, 4.2f); lineTo(18.5f, 16.2f)
                moveTo(9.5f, 9.2f); lineTo(18.5f, 7.4f)
            }
            filled {
                moveTo(9.5f, 18.2f)
                arcToRelative(2.6f, 2.1f, 0f, true, true, -5.2f, 0f)
                arcToRelative(2.6f, 2.1f, 0f, true, true, 5.2f, 0f)
                moveTo(18.5f, 16.2f)
                arcToRelative(2.6f, 2.1f, 0f, true, true, -5.2f, 0f)
                arcToRelative(2.6f, 2.1f, 0f, true, true, 5.2f, 0f)
            }
        }
    }

    val Sparkles: ImageVector by lazy {
        icon("Sparkles") {
            stroke {
                moveTo(10f, 4.5f)
                curveTo(10.8f, 8f, 12f, 9.2f, 15.5f, 10f)
                curveTo(12f, 10.8f, 10.8f, 12f, 10f, 15.5f)
                curveTo(9.2f, 12f, 8f, 10.8f, 4.5f, 10f)
                curveTo(8f, 9.2f, 9.2f, 8f, 10f, 4.5f)
                close()
                moveTo(17.5f, 14.5f)
                curveTo(17.9f, 16.3f, 18.7f, 17.1f, 20.5f, 17.5f)
                curveTo(18.7f, 17.9f, 17.9f, 18.7f, 17.5f, 20.5f)
                curveTo(17.1f, 18.7f, 16.3f, 17.9f, 14.5f, 17.5f)
                curveTo(16.3f, 17.1f, 17.1f, 16.3f, 17.5f, 14.5f)
                close()
            }
        }
    }

    val UpdateArrow: ImageVector by lazy {
        icon("UpdateArrow") {
            stroke {
                moveTo(12f, 4.5f); lineTo(12f, 14.5f)
                moveTo(7.5f, 10.5f); lineTo(12f, 15f); lineTo(16.5f, 10.5f)
                moveTo(5f, 17.5f); lineTo(5f, 19.5f); lineTo(19f, 19.5f); lineTo(19f, 17.5f)
            }
        }
    }

    val RestoreArrow: ImageVector by lazy {
        icon("RestoreArrow") {
            stroke {
                moveTo(5.2f, 9.5f)
                arcToRelative(7.2f, 7.2f, 0f, true, true, 1.6f, 7.6f)
                moveTo(4.8f, 4.8f); lineTo(5.2f, 9.5f); lineTo(9.8f, 9.2f)
                moveTo(12f, 8.5f); lineTo(12f, 12.5f); lineTo(15f, 14.2f)
            }
        }
    }

    val BadgeCheck: ImageVector by lazy {
        icon("BadgeCheck") {
            stroke {
                moveTo(19.5f, 12f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, -15f, 0f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, 15f, 0f)
                moveTo(8.8f, 12.4f); lineTo(11.2f, 14.8f); lineTo(15.6f, 9.6f)
            }
        }
    }

    val Coffee: ImageVector by lazy {
        icon("Coffee") {
            stroke {
                moveTo(5f, 9.5f); lineTo(16f, 9.5f)
                curveTo(16f, 14.5f, 14f, 18f, 10.5f, 18f)
                curveTo(7f, 18f, 5f, 14.5f, 5f, 9.5f)
                close()
                moveTo(16f, 11f)
                curveTo(18.2f, 11f, 19.5f, 12.2f, 19.5f, 13.8f)
                curveTo(19.5f, 15.4f, 18.2f, 16.4f, 16.2f, 16.4f)
                moveTo(8.5f, 3.8f); curveTo(7.8f, 5f, 9.2f, 5.6f, 8.5f, 6.8f)
                moveTo(12.5f, 3.8f); curveTo(11.8f, 5f, 13.2f, 5.6f, 12.5f, 6.8f)
            }
        }
    }

    val SearchLens: ImageVector by lazy {
        icon("SearchLens") {
            stroke {
                moveTo(16.8f, 10.8f)
                arcToRelative(6f, 6f, 0f, true, true, -12f, 0f)
                arcToRelative(6f, 6f, 0f, true, true, 12f, 0f)
                moveTo(15.4f, 15.4f); lineTo(20f, 20f)
            }
        }
    }

    val CloseX: ImageVector by lazy {
        icon("CloseX") {
            stroke {
                moveTo(6.5f, 6.5f); lineTo(17.5f, 17.5f)
                moveTo(17.5f, 6.5f); lineTo(6.5f, 17.5f)
            }
        }
    }

    val CheckMark: ImageVector by lazy {
        icon("CheckMark") {
            stroke {
                moveTo(5f, 12.8f); lineTo(9.8f, 17.2f); lineTo(19f, 7f)
            }
        }
    }

    val SortLines: ImageVector by lazy {
        icon("SortLines") {
            stroke {
                moveTo(5f, 6.5f); lineTo(15f, 6.5f)
                moveTo(5f, 12f); lineTo(12f, 12f)
                moveTo(5f, 17.5f); lineTo(9f, 17.5f)
                moveTo(17.5f, 9f); lineTo(17.5f, 18f)
                moveTo(14.8f, 15.4f); lineTo(17.5f, 18.1f); lineTo(20.2f, 15.4f)
            }
        }
    }

    val Artist: ImageVector by lazy {
        icon("Artist") {
            stroke {
                moveTo(15.8f, 8.2f)
                arcToRelative(3.8f, 3.8f, 0f, true, true, -7.6f, 0f)
                arcToRelative(3.8f, 3.8f, 0f, true, true, 7.6f, 0f)
                moveTo(5f, 20f)
                curveTo(5.8f, 16.4f, 8.6f, 14.6f, 12f, 14.6f)
                curveTo(15.4f, 14.6f, 18.2f, 16.4f, 19f, 20f)
            }
        }
    }

    val Folder: ImageVector by lazy {
        icon("Folder") {
            stroke {
                moveTo(4f, 7f)
                curveTo(4f, 5.9f, 4.9f, 5f, 6f, 5f)
                lineTo(9.5f, 5f); lineTo(11.5f, 7.5f); lineTo(18f, 7.5f)
                curveTo(19.1f, 7.5f, 20f, 8.4f, 20f, 9.5f)
                lineTo(20f, 17f)
                curveTo(20f, 18.1f, 19.1f, 19f, 18f, 19f)
                lineTo(6f, 19f)
                curveTo(4.9f, 19f, 4f, 18.1f, 4f, 17f)
                close()
            }
        }
    }

    val Clock: ImageVector by lazy {
        icon("Clock") {
            stroke {
                moveTo(19.5f, 12f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, -15f, 0f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, 15f, 0f)
                moveTo(12f, 7.5f); lineTo(12f, 12.5f); lineTo(15.4f, 14.4f)
            }
        }
    }

    val SyncArrows: ImageVector by lazy {
        icon("SyncArrows") {
            stroke {
                moveTo(19.2f, 9.5f)
                arcToRelative(7.4f, 7.4f, 0f, false, false, -13.4f, -3.4f)
                moveTo(19.6f, 4.6f); lineTo(19.2f, 9.5f); lineTo(14.4f, 9f)
                moveTo(4.8f, 14.5f)
                arcToRelative(7.4f, 7.4f, 0f, false, false, 13.4f, 3.4f)
                moveTo(4.4f, 19.4f); lineTo(4.8f, 14.5f); lineTo(9.6f, 15f)
            }
        }
    }

    val HomeMark: ImageVector by lazy {
        icon("HomeMark") {
            stroke {
                moveTo(5f, 11.5f); lineTo(12f, 5f); lineTo(19f, 11.5f)
                moveTo(7f, 9.8f); lineTo(7f, 19f); lineTo(17f, 19f); lineTo(17f, 9.8f)
                moveTo(10.2f, 19f); lineTo(10.2f, 14.5f); lineTo(13.8f, 14.5f); lineTo(13.8f, 19f)
            }
        }
    }

    val HistoryClock: ImageVector by lazy {
        icon("HistoryClock") {
            stroke {
                moveTo(4.8f, 12.5f)
                arcToRelative(7.4f, 7.4f, 0f, true, true, 2.2f, 5.2f)
                moveTo(4.4f, 7.8f); lineTo(4.8f, 12.5f); lineTo(9.4f, 12.2f)
                moveTo(12f, 8.5f); lineTo(12f, 12.5f); lineTo(15f, 14.2f)
            }
        }
    }

    val TrendingChart: ImageVector by lazy {
        icon("TrendingChart") {
            stroke {
                moveTo(4.5f, 18.5f); lineTo(9.5f, 12.5f); lineTo(13f, 15.5f); lineTo(19f, 8f)
                moveTo(14.6f, 7.8f); lineTo(19.2f, 7.8f); lineTo(19.2f, 12.4f)
            }
        }
    }

    val LibraryAdd: ImageVector by lazy {
        icon("LibraryAdd") {
            stroke {
                moveTo(5.5f, 4.5f); lineTo(5.5f, 19.5f)
                moveTo(10f, 5.5f); lineTo(10f, 19.5f)
                moveTo(16.5f, 9f); lineTo(16.5f, 16f)
                moveTo(13f, 12.5f); lineTo(20f, 12.5f)
            }
        }
    }

    val Plus: ImageVector by lazy {
        icon("Plus") {
            stroke {
                moveTo(12f, 5.5f); lineTo(12f, 18.5f)
                moveTo(5.5f, 12f); lineTo(18.5f, 12f)
            }
        }
    }

    val MinusCircle: ImageVector by lazy {
        icon("MinusCircle") {
            stroke {
                moveTo(19.5f, 12f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, -15f, 0f)
                arcToRelative(7.5f, 7.5f, 0f, true, true, 15f, 0f)
                moveTo(8.5f, 12f); lineTo(15.5f, 12f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash") {
            stroke {
                moveTo(5f, 7f); lineTo(19f, 7f)
                moveTo(9.5f, 7f); lineTo(9.8f, 4.8f); lineTo(14.2f, 4.8f); lineTo(14.5f, 7f)
                moveTo(7f, 7f); lineTo(7.8f, 19.2f); lineTo(16.2f, 19.2f); lineTo(17f, 7f)
                moveTo(10.2f, 10.5f); lineTo(10.5f, 16f)
                moveTo(13.8f, 10.5f); lineTo(13.5f, 16f)
            }
        }
    }
}
