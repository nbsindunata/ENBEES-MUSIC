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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.online.OnlinePlatform

@Composable
fun PlatformAppIconBadge(
    platform: OnlinePlatform,
    modifier: Modifier = Modifier,
    size: Dp = 28.dp
) {
    val corner = size * 0.28f
    Surface(
        modifier = modifier
            .size(size)
            .semantics { contentDescription = platform.displayName },
        shape = RoundedCornerShape(corner),
        color = Color.Transparent,
        border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.24f)),
        shadowElevation = 2.dp
    ) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = this.size.width
                val h = this.size.height
                when (platform) {
                    OnlinePlatform.YOUTUBE -> {
                        drawRect(color = Color(0xFFFF0000))
                        val playPath = Path().apply {
                            moveTo(w * 0.39f, h * 0.30f)
                            lineTo(w * 0.72f, h * 0.50f)
                            lineTo(w * 0.39f, h * 0.70f)
                            close()
                        }
                        drawPath(playPath, color = Color.White)
                    }

                    OnlinePlatform.SOUNDCLOUD -> {
                        drawRect(
                            brush = Brush.verticalGradient(
                                listOf(Color(0xFFFF7700), Color(0xFFFF4800))
                            )
                        )
                        // SoundCloud waveform + cloud profile
                        val barXs = listOf(0.20f, 0.31f, 0.42f, 0.53f, 0.64f, 0.75f)
                        val barTops = listOf(0.55f, 0.42f, 0.34f, 0.30f, 0.38f, 0.48f)
                        val barBottom = 0.72f
                        val barWidth = w * 0.065f
                        barXs.forEachIndexed { idx, rx ->
                            drawRoundRect(
                                color = Color.White,
                                topLeft = Offset(w * rx, h * barTops[idx]),
                                size = Size(barWidth, h * (barBottom - barTops[idx])),
                                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                            )
                        }
                    }

                    OnlinePlatform.ARCHIVE -> {
                        drawRect(color = Color(0xFF262320))
                        val cream = Color(0xFFF3ECE0)
                        // Temple roof triangle
                        val roof = Path().apply {
                            moveTo(w * 0.50f, h * 0.20f)
                            lineTo(w * 0.80f, h * 0.34f)
                            lineTo(w * 0.20f, h * 0.34f)
                            close()
                        }
                        drawPath(roof, color = cream)
                        // Architrave + base
                        drawRect(
                            color = cream,
                            topLeft = Offset(w * 0.22f, h * 0.36f),
                            size = Size(w * 0.56f, h * 0.06f)
                        )
                        drawRect(
                            color = cream,
                            topLeft = Offset(w * 0.20f, h * 0.73f),
                            size = Size(w * 0.60f, h * 0.07f)
                        )
                        // 3 classic pillars
                        val pillarXs = listOf(0.27f, 0.465f, 0.66f)
                        pillarXs.forEach { px ->
                            drawRect(
                                color = cream,
                                topLeft = Offset(w * px, h * 0.44f),
                                size = Size(w * 0.07f, h * 0.27f)
                            )
                        }
                    }

                    OnlinePlatform.AUDIUS -> {
                        drawRect(
                            brush = Brush.linearGradient(
                                listOf(Color(0xFFCC0FE0), Color(0xFF7E1BCC))
                            )
                        )
                        // Stylized A wave emblem
                        val outer = Path().apply {
                            moveTo(w * 0.50f, h * 0.23f)
                            lineTo(w * 0.78f, h * 0.74f)
                            lineTo(w * 0.63f, h * 0.74f)
                            lineTo(w * 0.50f, h * 0.48f)
                            lineTo(w * 0.37f, h * 0.74f)
                            lineTo(w * 0.22f, h * 0.74f)
                            close()
                        }
                        drawPath(outer, color = Color.White)
                        drawCircle(
                            color = Color.White,
                            radius = w * 0.07f,
                            center = Offset(w * 0.50f, h * 0.68f)
                        )
                    }

                    OnlinePlatform.HEARTHIS -> {
                        drawRect(
                            brush = Brush.linearGradient(
                                listOf(Color(0xFF00C6D7), Color(0xFF007EA7))
                            )
                        )
                        // Stylized audio crest wave
                        val wave = Path().apply {
                            moveTo(w * 0.20f, h * 0.56f)
                            lineTo(w * 0.34f, h * 0.36f)
                            lineTo(w * 0.48f, h * 0.66f)
                            lineTo(w * 0.64f, h * 0.28f)
                            lineTo(w * 0.80f, h * 0.54f)
                        }
                        drawPath(
                            path = wave,
                            color = Color.White,
                            style = Stroke(
                                width = w * 0.095f,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }
            }
        }
    }
}
