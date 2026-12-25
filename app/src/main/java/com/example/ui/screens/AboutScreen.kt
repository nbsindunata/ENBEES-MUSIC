package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.repository.OnlinePlatform
import com.example.ui.i18n.AppLanguage
import com.example.ui.i18n.LocalAppStrings
import com.example.ui.theme.AppThemeOption
import com.example.ui.theme.LocalEnbeesAccents
import com.example.ui.theme.enbeesClassicBackdrop

@Composable
fun AboutVersionBadge(versionName: String) {
    val accents = LocalEnbeesAccents.current
    Surface(
        shape = RoundedCornerShape(50),
        color = accents.hiResGoldBg,
        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
    ) {
        Text(
            text = "v$versionName",
            style = MaterialTheme.typography.labelSmall,
            color = accents.goldSoft,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun EnbeesDramaticTributeCard(
    modifier: Modifier = Modifier,
    onOpenFullScreen: () -> Unit
) {
    val accents = LocalEnbeesAccents.current
    val goldGlow = accents.goldAccent

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onOpenFullScreen)
            .testTag("enbees_dramatic_tribute_card"),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            brush = Brush.linearGradient(
                listOf(
                    accents.goldAccent.copy(alpha = 0.85f),
                    accents.cardBorder,
                    accents.goldSoft.copy(alpha = 0.65f)
                )
            )
        ),
        tonalElevation = 4.dp
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            goldGlow.copy(alpha = 0.16f),
                            goldGlow.copy(alpha = 0.04f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.18f),
                        radius = size.width * 0.85f
                    )
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                EnbeesDedicationContent()
            }
        }
    }
}

@Composable
fun DedicationFullScreenDialog(onDismiss: () -> Unit) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .enbeesClassicBackdrop()
        ) {
            Canvas(modifier = Modifier.matchParentSize()) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accents.goldAccent.copy(alpha = 0.20f),
                            accents.goldAccent.copy(alpha = 0.05f),
                            Color.Transparent
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.28f),
                        radius = size.width * 0.95f
                    )
                )
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(16.dp)
                    .minimumInteractiveComponentSize()
                    .testTag("dedication_fullscreen_close")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = strings.close,
                    tint = accents.goldSoft
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 28.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                EnbeesDedicationContent()
            }
        }
    }
}

@Composable
fun AboutChangelogDialog(onDismiss: () -> Unit) {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.NewReleases,
                contentDescription = null,
                tint = accents.goldAccent
            )
        },
        title = {
            Text(
                text = strings.changelogTitle,
                style = MaterialTheme.typography.headlineSmall
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Counts come from the real enums, so adding a theme/layout/
                // platform/language updates this text by itself.
                strings.changelogBody
                    .replace("{themes}", AppThemeOption.entries.size.toString())
                    .replace("{layouts}", PlayerLayoutStyle.entries.size.toString())
                    .replace("{platforms}", OnlinePlatform.entries.size.toString())
                    .replace("{languages}", AppLanguage.entries.size.toString())
                    .lines().forEach { line ->
                    when {
                        line.startsWith("## ") -> Text(
                            text = line.removePrefix("## "),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = accents.goldSoft,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                        line.isBlank() -> Spacer(modifier = Modifier.padding(2.dp))
                        else -> Text(
                            text = line,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.close)
            }
        }
    )
}

@Composable
private fun EnbeesDedicationContent() {
    val accents = LocalEnbeesAccents.current
    val strings = LocalAppStrings.current
    val displayFamily = MaterialTheme.typography.headlineMedium.fontFamily
    val bodyFamily = MaterialTheme.typography.bodyLarge.fontFamily

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth(0.75f)
    ) {
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = accents.goldAccent.copy(alpha = 0.45f)
        )
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(Color(0xFF050506))
                .border(1.dp, accents.goldAccent.copy(alpha = 0.65f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.enbees_logo),
                contentDescription = "Enbees Music",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        }
        HorizontalDivider(
            modifier = Modifier.weight(1f),
            color = accents.goldAccent.copy(alpha = 0.45f)
        )
    }

    Text(
        text = strings.enbeesTributeEyebrow.uppercase(),
        fontFamily = bodyFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.sp,
        letterSpacing = 3.sp,
        color = accents.goldAccent,
        textAlign = TextAlign.Center
    )

    Text(
        text = strings.enbeesTributeHeadline,
        fontFamily = displayFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 36.sp,
        color = accents.goldSoft,
        textAlign = TextAlign.Center
    )

    Text(
        text = strings.enbeesTributeParagraph1,
        fontFamily = bodyFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 24.sp,
        color = accents.tributeBody,
        textAlign = TextAlign.Center
    )

    if (strings.enbeesTributeParagraph2.isNotBlank()) {
        Text(
            text = strings.enbeesTributeParagraph2,
            fontFamily = bodyFamily,
            fontWeight = FontWeight.Normal,
            fontSize = 14.5.sp,
            lineHeight = 23.sp,
            color = accents.tributeBody.copy(alpha = 0.88f),
            textAlign = TextAlign.Center
        )
    }

    HorizontalDivider(
        modifier = Modifier.fillMaxWidth(0.4f),
        color = accents.goldAccent.copy(alpha = 0.35f)
    )

    Text(
        text = strings.enbeesTributeClosing,
        fontFamily = displayFamily,
        fontWeight = FontWeight.Normal,
        fontStyle = FontStyle.Italic,
        fontSize = 18.sp,
        lineHeight = 26.sp,
        color = accents.tributeBody,
        textAlign = TextAlign.Center
    )

    Surface(
        shape = RoundedCornerShape(50),
        color = accents.hiResGoldBg,
        border = BorderStroke(0.75.dp, accents.goldAccent.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = accents.goldAccent,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = strings.enbeesPledgeBadge,
                fontFamily = bodyFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = accents.goldSoft,
                textAlign = TextAlign.Center
            )
        }
    }
}
