package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class OnlineSourceBrand(val displayName: String) {
    ARCHIVE("Internet Archive"),
    CCMIXTER("ccMixter"),
    JIOSAAVN("JioSaavn"),
    AUDIUS("Audius"),
    HEARTHIS("Hearthis"),
    BANDCAMP("Bandcamp"),
    SOUNDCLOUD("SoundCloud"),
    YOUTUBE("YouTube");

    companion object {
        fun fromKey(key: String?): OnlineSourceBrand? {
            if (key.isNullOrBlank()) return null
            return entries.firstOrNull { it.name.equals(key, ignoreCase = true) }
        }

        fun fromFolderName(folderName: String?): OnlineSourceBrand? {
            if (folderName.isNullOrBlank() || !folderName.startsWith("ONLINE:", ignoreCase = true)) return null
            return fromKey(folderName.substringAfter(':'))
        }
    }
}

@Composable
fun PlatformAppIconBadge(
    platform: OnlineSourceBrand,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp
) {
    val bgColor = when (platform) {
        OnlineSourceBrand.YOUTUBE -> Color(0xFFFF0033)
        OnlineSourceBrand.SOUNDCLOUD -> Color(0xFFFF5500)
        OnlineSourceBrand.ARCHIVE -> Color(0xFF2B2B2B)
        OnlineSourceBrand.AUDIUS -> Color(0xFF7E1BCC)
        OnlineSourceBrand.HEARTHIS -> Color(0xFFE63946)
        OnlineSourceBrand.CCMIXTER -> Color(0xFF0E7C7B)
        OnlineSourceBrand.JIOSAAVN -> Color(0xFF19B58F)
        OnlineSourceBrand.BANDCAMP -> Color(0xFF1DA0C3)
    }

    val borderColor = when (platform) {
        OnlineSourceBrand.ARCHIVE -> Color(0xFF8C8C8C).copy(alpha = 0.7f)
        else -> Color.White.copy(alpha = 0.16f)
    }

    Surface(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = platform.displayName },
        shape = RoundedCornerShape(size * 0.28f),
        color = bgColor,
        border = BorderStroke(0.75.dp, borderColor),
        shadowElevation = 2.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(size * 0.18f),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = this.size.width
                val h = this.size.height
                when (platform) {
                    OnlineSourceBrand.YOUTUBE -> {
                        val playPath = Path().apply {
                            moveTo(w * 0.34f, h * 0.22f)
                            lineTo(w * 0.78f, h * 0.50f)
                            lineTo(w * 0.34f, h * 0.78f)
                            close()
                        }
                        drawPath(playPath, color = Color.White)
                    }
                    OnlineSourceBrand.SOUNDCLOUD -> {
                        val barHeights = listOf(0.32f, 0.48f, 0.62f, 0.72f)
                        val barWidth = w * 0.085f
                        barHeights.forEachIndexed { index, frac ->
                            val x = w * (0.08f + index * 0.12f)
                            val bh = h * frac
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(x, h * 0.80f - bh),
                                size = Size(barWidth, bh),
                                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                            )
                        }
                        drawCircle(
                            color = Color.White,
                            radius = h * 0.24f,
                            center = Offset(w * 0.68f, h * 0.56f)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = h * 0.16f,
                            center = Offset(w * 0.82f, h * 0.64f)
                        )
                        drawRect(
                            color = Color.White,
                            topLeft = Offset(w * 0.56f, h * 0.58f),
                            size = Size(w * 0.28f, h * 0.22f)
                        )
                    }
                    OnlineSourceBrand.ARCHIVE -> {
                        val stroke = (w * 0.08f).coerceAtLeast(1.2f)
                        val roof = Path().apply {
                            moveTo(w * 0.10f, h * 0.30f)
                            lineTo(w * 0.50f, h * 0.10f)
                            lineTo(w * 0.90f, h * 0.30f)
                            close()
                        }
                        drawPath(roof, color = Color.White)
                        listOf(0.24f, 0.50f, 0.76f).forEach { px ->
                            drawLine(
                                color = Color.White,
                                start = Offset(w * px, h * 0.37f),
                                end = Offset(w * px, h * 0.76f),
                                strokeWidth = stroke * 1.35f,
                                cap = StrokeCap.Butt
                            )
                        }
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(w * 0.08f, h * 0.80f),
                            size = Size(w * 0.84f, h * 0.12f),
                            cornerRadius = CornerRadius(2f, 2f)
                        )
                    }
                    OnlineSourceBrand.AUDIUS -> {
                        val stroke = (w * 0.15f).coerceAtLeast(1.6f)
                        val aPath = Path().apply {
                            moveTo(w * 0.16f, h * 0.82f)
                            lineTo(w * 0.50f, h * 0.16f)
                            lineTo(w * 0.84f, h * 0.82f)
                        }
                        drawPath(
                            path = aPath,
                            color = Color.White,
                            style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(w * 0.34f, h * 0.62f),
                            end = Offset(w * 0.66f, h * 0.62f),
                            strokeWidth = stroke * 0.85f,
                            cap = StrokeCap.Round
                        )
                    }
                    OnlineSourceBrand.HEARTHIS -> {
                        val bars = listOf(0.45f, 0.82f, 0.55f, 0.82f, 0.45f)
                        val barW = w * 0.12f
                        bars.forEachIndexed { idx, frac ->
                            val x = w * (0.10f + idx * 0.17f)
                            val bh = h * frac
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(x, (h - bh) / 2f),
                                size = Size(barW, bh),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                    }
                    OnlineSourceBrand.CCMIXTER -> {
                        val stroke = (w * 0.12f).coerceAtLeast(1.4f)
                        drawCircle(
                            color = Color.White,
                            radius = h * 0.25f,
                            center = Offset(w * 0.36f, h * 0.50f),
                            style = Stroke(width = stroke)
                        )
                        drawCircle(
                            color = Color.White,
                            radius = h * 0.25f,
                            center = Offset(w * 0.64f, h * 0.50f),
                            style = Stroke(width = stroke)
                        )
                    }
                    OnlineSourceBrand.JIOSAAVN -> {
                        val stroke = (w * 0.13f).coerceAtLeast(1.5f)
                        drawCircle(
                            color = Color.White,
                            radius = h * 0.16f,
                            center = Offset(w * 0.50f, h * 0.50f)
                        )
                        drawArc(
                            color = Color.White,
                            startAngle = -55f,
                            sweepAngle = 110f,
                            useCenter = false,
                            topLeft = Offset(w * 0.18f, h * 0.18f),
                            size = Size(w * 0.64f, h * 0.64f),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = Color.White,
                            startAngle = 125f,
                            sweepAngle = 110f,
                            useCenter = false,
                            topLeft = Offset(w * 0.18f, h * 0.18f),
                            size = Size(w * 0.64f, h * 0.64f),
                            style = Stroke(width = stroke, cap = StrokeCap.Round)
                        )
                    }
                    OnlineSourceBrand.BANDCAMP -> {
                        val prism = Path().apply {
                            moveTo(w * 0.26f, h * 0.22f)
                            lineTo(w * 0.90f, h * 0.22f)
                            lineTo(w * 0.74f, h * 0.78f)
                            lineTo(w * 0.10f, h * 0.78f)
                            close()
                        }
                        drawPath(prism, color = Color.White)
                    }
                }
            }
        }
    }
}
