package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.LocalEnbeesAccents
import java.util.Locale

/**
 * Visual Layout Picker sheet displaying crisp miniature artwork previews of all 11
 * Enbees Music player layouts (Signature, Turntable, Cassette, Radio, MiniDisc, Poster, Woofer, Reel, Gunungan, Oscilloscope, Roda Klasik).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerLayoutPickerSheet(
    selectedLayout: PlayerLayoutStyle,
    onSelectLayout: (PlayerLayoutStyle) -> Unit,
    onDismiss: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val isIndonesian = strings.close.equals("Tutup", ignoreCase = true)
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isIndonesian) "Pilih Layout Pemutar" else "Choose Player Layout",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = if (isIndonesian) "Pratinjau langsung — pilihan tersimpan otomatis" else "Live previews — your choice is saved automatically",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(460.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(PlayerLayoutStyle.entries, key = { it.key }) { style ->
                    val isSelected = style == selectedLayout
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = if (isSelected) accents.hiResGoldBg else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 0.75.dp,
                            color = if (isSelected) accents.goldAccent else accents.cardBorder
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                onSelectLayout(style)
                                onDismiss()
                            }
                            .testTag("player_layout_${style.key.lowercase(Locale.US)}")
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(0.92f)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(
                                                MaterialTheme.colorScheme.surfaceContainerHigh,
                                                MaterialTheme.colorScheme.background
                                            )
                                        )
                                    )
                            ) {
                                PlayerLayoutMiniPreview(
                                    style = style,
                                    accent = accents.goldAccent,
                                    accentSoft = accents.goldSoft,
                                    modifier = Modifier.fillMaxSize()
                                )
                                if (isSelected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(accents.goldAccent),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }

                            Column {
                                Text(
                                    text = style.title(isIndonesian),
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) accents.goldSoft else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = style.subtitle(isIndonesian),
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Miniature stylized Canvas wireframe preview representing each player layout visually.
 */
@Composable
fun PlayerLayoutMiniPreview(
    style: PlayerLayoutStyle,
    accent: Color,
    accentSoft: Color,
    modifier: Modifier = Modifier
) {
    val mutedLine = Color.White.copy(alpha = 0.25f)
    Canvas(modifier = modifier.padding(6.dp)) {
        val w = size.width
        val h = size.height

        // Top handle
        drawLine(mutedLine, Offset(w * 0.4f, h * 0.05f), Offset(w * 0.6f, h * 0.05f), strokeWidth = 3f, cap = StrokeCap.Round)

        when (style) {
            PlayerLayoutStyle.ENBEES_SIGNATURE -> {
                // Large rounded artwork with a format chip, title lines, and a glass transport capsule.
                drawRoundRect(accent.copy(alpha = 0.78f), Offset(w * 0.12f, h * 0.12f), Size(w * 0.76f, w * 0.76f), CornerRadius(16f, 16f))
                drawRoundRect(Color.Black.copy(alpha = 0.42f), Offset(w * 0.18f, h * 0.12f + w * 0.62f), Size(w * 0.34f, 11f), CornerRadius(6f, 6f))
                drawCircle(Color.Black.copy(alpha = 0.42f), radius = 8f, center = Offset(w * 0.80f, h * 0.19f))
                drawLine(accentSoft, Offset(w * 0.12f, h * 0.68f), Offset(w * 0.66f, h * 0.68f), strokeWidth = 5f, cap = StrokeCap.Round)
                drawLine(mutedLine, Offset(w * 0.12f, h * 0.75f), Offset(w * 0.46f, h * 0.75f), strokeWidth = 3.5f, cap = StrokeCap.Round)
                drawRoundRect(Color.White.copy(alpha = 0.14f), Offset(w * 0.10f, h * 0.81f), Size(w * 0.80f, h * 0.11f), CornerRadius(16f, 16f))
                drawCircle(accentSoft, radius = 9f, center = Offset(w * 0.50f, h * 0.865f))
                drawCircle(mutedLine, radius = 5f, center = Offset(w * 0.28f, h * 0.865f))
                drawCircle(mutedLine, radius = 5f, center = Offset(w * 0.72f, h * 0.865f))
            }

            PlayerLayoutStyle.TURNTABLE -> {
                val r = w * 0.50f
                val c = Offset(w * 0.14f, h * 0.36f)
                drawCircle(Color(0xFF0C0B0D), radius = r, center = c)
                drawCircle(Color.White.copy(alpha = 0.12f), radius = r * 0.8f, center = c, style = Stroke(1.5f))
                drawCircle(accent.copy(alpha = 0.7f), radius = r * 0.46f, center = c)
                // Tonearm touching groove
                drawLine(Color(0xFFE5E7EB), Offset(w * 0.88f, h * 0.13f), Offset(w * 0.50f, h * 0.50f), strokeWidth = 4f, cap = StrokeCap.Round)
                drawCircle(Color(0xFFD1D5DB), radius = 5f, center = Offset(w * 0.88f, h * 0.13f))
                // Right vertical floating rail
                for (i in 0 until 5) {
                    drawCircle(
                        if (i == 3) accent.copy(alpha = 0.85f) else mutedLine,
                        radius = 5.5f,
                        center = Offset(w * 0.88f, h * (0.40f + i * 0.095f))
                    )
                }
                // Title lines bottom-left
                drawLine(accentSoft, Offset(w * 0.08f, h * 0.78f), Offset(w * 0.58f, h * 0.78f), strokeWidth = 5f, cap = StrokeCap.Round)
                drawLine(mutedLine, Offset(w * 0.08f, h * 0.85f), Offset(w * 0.40f, h * 0.85f), strokeWidth = 3.5f, cap = StrokeCap.Round)
            }

            PlayerLayoutStyle.CASSETTE -> {
                val top = h * 0.18f
                val shellH = h * 0.46f
                drawRoundRect(Color(0xFF1F1D1E), Offset(w * 0.06f, top), Size(w * 0.88f, shellH), CornerRadius(10f, 10f))
                drawRoundRect(Color(0xFFF3ECE0), Offset(w * 0.14f, top + 8f), Size(w * 0.72f, shellH * 0.65f), CornerRadius(6f, 6f))
                drawRoundRect(accent.copy(alpha = 0.9f), Offset(w * 0.14f, top + 8f), Size(w * 0.72f, 8f), CornerRadius(4f, 4f))
                drawRoundRect(Color(0xFF1C1917), Offset(w * 0.21f, top + shellH * 0.30f), Size(w * 0.58f, shellH * 0.33f), CornerRadius(10f, 10f))
                drawCircle(Color(0xFFE7E2D8), radius = 8f, center = Offset(w * 0.34f, top + shellH * 0.46f))
                drawCircle(Color(0xFFE7E2D8), radius = 8f, center = Offset(w * 0.66f, top + shellH * 0.46f))
                // VU bars
                for (i in 0 until 8) {
                    drawRoundRect(
                        if (i < 5) accentSoft else mutedLine,
                        Offset(w * (0.14f + i * 0.092f), h * 0.70f),
                        Size(w * 0.07f, 6f),
                        CornerRadius(2f, 2f)
                    )
                }
                drawRoundRect(accentSoft, Offset(w * 0.41f, h * 0.80f), Size(w * 0.18f, 12f), CornerRadius(5f, 5f))
            }

            PlayerLayoutStyle.VINTAGE_RADIO -> {
                drawRoundRect(Color(0xFF28211B), Offset(w * 0.06f, h * 0.15f), Size(w * 0.88f, h * 0.56f), CornerRadius(12f, 12f))
                // Glowing amber dial
                drawRoundRect(Color(0xFF3A2913), Offset(w * 0.12f, h * 0.21f), Size(w * 0.76f, h * 0.17f), CornerRadius(6f, 6f))
                drawLine(Color(0xFFE6B66E), Offset(w * 0.18f, h * 0.30f), Offset(w * 0.82f, h * 0.30f), strokeWidth = 2f)
                drawLine(Color(0xFFFF8A65), Offset(w * 0.54f, h * 0.21f), Offset(w * 0.54f, h * 0.38f), strokeWidth = 3f)
                // Speaker grille artwork + twin VU meters
                drawRoundRect(accent.copy(alpha = 0.65f), Offset(w * 0.12f, h * 0.43f), Size(w * 0.32f, h * 0.22f), CornerRadius(6f, 6f))
                drawRoundRect(Color(0xFFFAF3E0), Offset(w * 0.50f, h * 0.43f), Size(w * 0.18f, h * 0.11f), CornerRadius(3f, 3f))
                drawRoundRect(Color(0xFFFAF3E0), Offset(w * 0.70f, h * 0.43f), Size(w * 0.18f, h * 0.11f), CornerRadius(3f, 3f))
                drawCircle(Color(0xFFD6D3D1), radius = 6f, center = Offset(w * 0.59f, h * 0.61f))
                drawCircle(Color(0xFFD6D3D1), radius = 6f, center = Offset(w * 0.79f, h * 0.61f))
                drawRoundRect(accentSoft, Offset(w * 0.41f, h * 0.80f), Size(w * 0.18f, 12f), CornerRadius(5f, 5f))
            }

            PlayerLayoutStyle.MINIDISC -> {
                drawRoundRect(Color.White.copy(alpha = 0.16f), Offset(w * 0.15f, h * 0.13f), Size(w * 0.70f, h * 0.50f), CornerRadius(12f, 12f))
                val c = Offset(w * 0.50f, h * 0.38f)
                drawCircle(Color(0xFFCFD8DC), radius = w * 0.22f, center = c)
                drawCircle(accent.copy(alpha = 0.72f), radius = w * 0.10f, center = c)
                drawRoundRect(Color(0xFF101914), Offset(w * 0.14f, h * 0.68f), Size(w * 0.72f, h * 0.09f), CornerRadius(5f, 5f))
                drawLine(Color(0xFF6EE7B7), Offset(w * 0.20f, h * 0.725f), Offset(w * 0.66f, h * 0.725f), strokeWidth = 3f, cap = StrokeCap.Round)
                drawRoundRect(accentSoft, Offset(w * 0.41f, h * 0.82f), Size(w * 0.18f, 11f), CornerRadius(5f, 5f))
            }

            PlayerLayoutStyle.SPEAKER_CONE -> {
                // Oversized cropped woofer cone, art dust cap, right rail
                val c = Offset(w * 0.30f, h * 0.36f)
                val r = w * 0.58f
                drawCircle(Color(0xFF241D19), radius = r, center = c)
                drawCircle(accent.copy(alpha = 0.65f), radius = r - 2f, center = c, style = Stroke(2f))
                drawCircle(Color(0xFF171310), radius = r * 0.80f, center = c)
                drawCircle(Color.White.copy(alpha = 0.10f), radius = r * 0.62f, center = c, style = Stroke(1.6f))
                drawCircle(Color.White.copy(alpha = 0.08f), radius = r * 0.46f, center = c, style = Stroke(1.6f))
                drawCircle(accent.copy(alpha = 0.80f), radius = r * 0.30f, center = c)
                for (i in 0 until 6) {
                    drawCircle(
                        if (i == 4) accent.copy(alpha = 0.9f) else mutedLine,
                        radius = 5.5f,
                        center = Offset(w * 0.88f, h * (0.30f + i * 0.10f))
                    )
                }
                drawLine(accentSoft, Offset(w * 0.08f, h * 0.80f), Offset(w * 0.58f, h * 0.80f), strokeWidth = 5f, cap = StrokeCap.Round)
                drawLine(mutedLine, Offset(w * 0.08f, h * 0.87f), Offset(w * 0.40f, h * 0.87f), strokeWidth = 3.5f, cap = StrokeCap.Round)
            }

            PlayerLayoutStyle.REEL_TO_REEL -> {
                drawRoundRect(Color(0xFF2A1D13), Offset(w * 0.06f, h * 0.16f), Size(w * 0.88f, h * 0.52f), CornerRadius(12f, 12f))
                listOf(0.30f, 0.70f).forEach { fx ->
                    val c = Offset(w * fx, h * 0.38f)
                    drawCircle(Color(0xFF5E3323), radius = w * 0.15f, center = c)
                    drawCircle(Color(0xFFD6D0C6), radius = w * 0.19f, center = c, style = Stroke(3f))
                    drawCircle(Color(0xFF120D0A), radius = w * 0.055f, center = Offset(c.x, c.y - w * 0.11f))
                    drawCircle(Color(0xFF120D0A), radius = w * 0.055f, center = Offset(c.x - w * 0.10f, c.y + w * 0.07f))
                    drawCircle(Color(0xFF120D0A), radius = w * 0.055f, center = Offset(c.x + w * 0.10f, c.y + w * 0.07f))
                    drawCircle(accentSoft, radius = 4f, center = c)
                }
                drawLine(Color(0xFFC48A64), Offset(w * 0.30f, h * 0.55f), Offset(w * 0.70f, h * 0.55f), strokeWidth = 3f, cap = StrokeCap.Round)
                drawLine(accentSoft, Offset(w * 0.16f, h * 0.78f), Offset(w * 0.62f, h * 0.78f), strokeWidth = 5f, cap = StrokeCap.Round)
                drawCircle(accentSoft, radius = 9f, center = Offset(w * 0.50f, h * 0.90f))
            }

            PlayerLayoutStyle.GUNUNGAN -> {
                val arch = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.5f, h * 0.10f)
                    cubicTo(w * 0.72f, h * 0.18f, w * 0.82f, h * 0.34f, w * 0.82f, h * 0.52f)
                    cubicTo(w * 0.82f, h * 0.66f, w * 0.76f, h * 0.72f, w * 0.70f, h * 0.76f)
                    lineTo(w * 0.30f, h * 0.76f)
                    cubicTo(w * 0.24f, h * 0.72f, w * 0.18f, h * 0.66f, w * 0.18f, h * 0.52f)
                    cubicTo(w * 0.18f, h * 0.34f, w * 0.28f, h * 0.18f, w * 0.5f, h * 0.10f)
                    close()
                }
                drawPath(arch, Color(0xFF2A180B))
                drawPath(arch, accentSoft.copy(alpha = 0.9f), style = Stroke(2.4f))
                drawLine(accentSoft.copy(alpha = 0.8f), Offset(w * 0.5f, h * 0.22f), Offset(w * 0.5f, h * 0.50f), strokeWidth = 2.4f)
                drawLine(accentSoft.copy(alpha = 0.7f), Offset(w * 0.5f, h * 0.32f), Offset(w * 0.34f, h * 0.26f), strokeWidth = 2f)
                drawLine(accentSoft.copy(alpha = 0.7f), Offset(w * 0.5f, h * 0.32f), Offset(w * 0.66f, h * 0.26f), strokeWidth = 2f)
                // Pendopo roof + artwork doorway
                val roof = androidx.compose.ui.graphics.Path().apply {
                    moveTo(w * 0.36f, h * 0.60f); lineTo(w * 0.64f, h * 0.60f)
                    lineTo(w * 0.57f, h * 0.50f); lineTo(w * 0.43f, h * 0.50f); close()
                }
                drawPath(roof, accent.copy(alpha = 0.85f))
                drawRect(accentSoft, topLeft = Offset(w * 0.44f, h * 0.60f), size = androidx.compose.ui.geometry.Size(w * 0.12f, h * 0.13f))
                drawCircle(accentSoft, radius = 4f, center = Offset(w * 0.5f, h * 0.10f))
                drawLine(accentSoft, Offset(w * 0.28f, h * 0.86f), Offset(w * 0.72f, h * 0.86f), strokeWidth = 5f, cap = StrokeCap.Round)
            }

            PlayerLayoutStyle.OSCILLOSCOPE -> {
                drawRoundRect(Color(0xFF0A0F0C), Offset(w * 0.08f, h * 0.14f), Size(w * 0.84f, h * 0.48f), CornerRadius(10f, 10f))
                for (i in 1..3) {
                    drawLine(Color(0xFF2E4A36), Offset(w * (0.08f + i * 0.21f), h * 0.14f), Offset(w * (0.08f + i * 0.21f), h * 0.62f), strokeWidth = 1.4f)
                    drawLine(Color(0xFF2E4A36), Offset(w * 0.08f, h * (0.14f + i * 0.12f)), Offset(w * 0.92f, h * (0.14f + i * 0.12f)), strokeWidth = 1.4f)
                }
                val wave = androidx.compose.ui.graphics.Path()
                for (i in 0..40) {
                    val fx = i / 40f
                    val x = w * (0.12f + fx * 0.76f)
                    val y = h * 0.38f - kotlin.math.sin(fx * 18f) * h * 0.13f * kotlin.math.sin(fx * 3.14f)
                    if (i == 0) wave.moveTo(x, y) else wave.lineTo(x, y)
                }
                drawPath(wave, Color(0xFFFFD98A), style = Stroke(3f, cap = StrokeCap.Round))
                drawLine(accentSoft, Offset(w * 0.16f, h * 0.76f), Offset(w * 0.62f, h * 0.76f), strokeWidth = 5f, cap = StrokeCap.Round)
                drawCircle(accentSoft, radius = 9f, center = Offset(w * 0.50f, h * 0.90f))
            }

            PlayerLayoutStyle.RODA_KLASIK -> {
                // White classic body, small screen, click wheel below.
                drawRoundRect(Color(0xFFF7F7F4), Offset(w * 0.10f, h * 0.10f), Size(w * 0.80f, h * 0.84f), CornerRadius(18f, 18f))
                drawRoundRect(Color(0xFFEFF2EC), Offset(w * 0.18f, h * 0.16f), Size(w * 0.64f, h * 0.30f), CornerRadius(8f, 8f))
                drawRoundRect(accent.copy(alpha = 0.85f), Offset(w * 0.22f, h * 0.20f), Size(w * 0.20f, w * 0.20f), CornerRadius(5f, 5f))
                drawLine(Color(0xFF6E6E66), Offset(w * 0.47f, h * 0.24f), Offset(w * 0.76f, h * 0.24f), strokeWidth = 4f, cap = StrokeCap.Round)
                drawLine(Color(0xFFB9B9B0), Offset(w * 0.47f, h * 0.30f), Offset(w * 0.68f, h * 0.30f), strokeWidth = 3f, cap = StrokeCap.Round)
                val wheelCenter = Offset(w * 0.50f, h * 0.71f)
                drawCircle(Color(0xFFE3E3DD), radius = w * 0.27f, center = wheelCenter)
                drawCircle(Color(0xFFC9C9C0), radius = w * 0.27f, center = wheelCenter, style = Stroke(2f))
                drawCircle(Color.White, radius = w * 0.115f, center = wheelCenter)
                drawCircle(Color(0xFFC9C9C0), radius = w * 0.115f, center = wheelCenter, style = Stroke(1.6f))
                drawCircle(Color(0xFF6E6E66), radius = 3.5f, center = Offset(w * 0.50f, h * 0.51f))
                drawCircle(Color(0xFF6E6E66), radius = 3.5f, center = Offset(w * 0.28f, h * 0.71f))
                drawCircle(Color(0xFF6E6E66), radius = 3.5f, center = Offset(w * 0.72f, h * 0.71f))
                drawCircle(accentSoft, radius = 4.5f, center = wheelCenter)
            }

            PlayerLayoutStyle.FULL_POSTER -> {
                drawRoundRect(
                    Brush.verticalGradient(listOf(accent.copy(alpha = 0.85f), accent.copy(alpha = 0.28f), Color.Transparent)),
                    Offset(0f, 0f),
                    Size(w, h * 0.78f),
                    CornerRadius(10f, 10f)
                )
                // Overlaid lyrics on artwork (dim translucent top/bottom + crisp active center)
                drawLine(Color.White.copy(alpha = 0.34f), Offset(w * 0.14f, h * 0.24f), Offset(w * 0.62f, h * 0.24f), strokeWidth = 3.5f, cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.94f), Offset(w * 0.14f, h * 0.34f), Offset(w * 0.76f, h * 0.34f), strokeWidth = 5f, cap = StrokeCap.Round)
                drawLine(Color.White.copy(alpha = 0.30f), Offset(w * 0.14f, h * 0.44f), Offset(w * 0.56f, h * 0.44f), strokeWidth = 3.5f, cap = StrokeCap.Round)
                // Track title & controls at bottom
                drawLine(accentSoft, Offset(w * 0.10f, h * 0.66f), Offset(w * 0.68f, h * 0.66f), strokeWidth = 5.5f, cap = StrokeCap.Round)
                drawLine(mutedLine, Offset(w * 0.10f, h * 0.73f), Offset(w * 0.48f, h * 0.73f), strokeWidth = 3.5f, cap = StrokeCap.Round)
                drawCircle(accentSoft, radius = 9f, center = Offset(w * 0.50f, h * 0.87f))
            }
        }
    }
}
