package com.example.ui.components

import android.graphics.Bitmap
import android.text.format.DateFormat
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.GlassMode
import com.example.MainUiState
import com.example.PreviewBackdrop
import com.example.R
import com.example.WidgetLayoutMode
import com.example.ui.theme.BodyFontFamily
import com.example.ui.theme.DisplayFontFamily
import com.example.ui.theme.LocalGlassPalette
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun WidgetPreviewCard(
    uiState: MainUiState,
    isDarkSystem: Boolean,
    onSelectBackdrop: (PreviewBackdrop) -> Unit,
    onMinuteTick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalGlassPalette.current
    val settings = uiState.settings

    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            val delayToNextMinute = 60_000L - (nowMillis % 60_000L)
            delay(delayToNextMinute.coerceIn(1_000L, 60_000L))
            onMinuteTick()
        }
    }

    val is24h = remember(context, nowMillis) { DateFormat.is24HourFormat(context) }
    val timeParts = remember(nowMillis, is24h) {
        val date = Date(nowMillis)
        val locale = Locale.getDefault()
        val hh = SimpleDateFormat(if (is24h) "HH" else "hh", locale).format(date)
        val mm = SimpleDateFormat("mm", locale).format(date)
        val full = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale).format(date)
        val dateStr = SimpleDateFormat("EEE, d MMM", locale).format(date).uppercase(locale).replace(".", "")
        Pair(full, Pair(hh to mm, dateStr))
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(276.dp)
                .clip(RoundedCornerShape(28.dp))
                .border(1.dp, palette.cardBorder, RoundedCornerShape(28.dp))
                .testTag("live_preview_container"),
            contentAlignment = Alignment.Center
        ) {
            BackdropLayer(
                backdrop = uiState.backdrop,
                wallpaperBitmap = uiState.wallpaperPreviewBitmap,
                modifier = Modifier.fillMaxSize()
            )

            // Мягкая верхняя виньетка для бейджей
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.24f),
                            0.24f to Color.Transparent,
                            0.82f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.22f)
                        )
                    )
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.44f),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.30f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (uiState.isRenderingPreview) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                color = Color.White,
                                strokeWidth = 1.6.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (uiState.isModeBFallingBack) Icons.Rounded.Info else Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (uiState.isModeBFallingBack) Color(0xFFFFD885) else Color(0xFF9BE4FF),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when {
                                uiState.isModeBFallingBack -> "Откат на Режим A (нет фото)"
                                settings.glassMode == GlassMode.EXPERIMENTAL -> "Режим B • Преломление"
                                else -> "Режим A • Жидкое стекло"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = Color.White
                        )
                    }
                }
            }

            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.38f),
                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.24f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
            ) {
                Text(
                    text = "${settings.layoutMode.cellsW}×${settings.layoutMode.cellsH} • ${settings.plateStyle.shortLabel}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }

            // WYSIWYG: показываем точно тот же Bitmap из GlassRenderer, что попадёт на рабочий стол!
            val widthConstraint = when (settings.layoutMode) {
                WidgetLayoutMode.HORIZONTAL -> 312.dp
                WidgetLayoutMode.GRID_2X1 -> 220.dp
                WidgetLayoutMode.GRID_3X2 -> 268.dp
                WidgetLayoutMode.VERTICAL -> 184.dp
                WidgetLayoutMode.GRID_2X3 -> 150.dp
                WidgetLayoutMode.GRID_1X2 -> 108.dp
            }

            Box(
                modifier = Modifier
                    .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                    .padding(horizontal = 18.dp, vertical = 38.dp)
                    .widthIn(max = widthConstraint)
                    .fillMaxWidth()
                    .aspectRatio(settings.layoutMode.aspectRatio),
                contentAlignment = Alignment.Center
            ) {
                val frame = uiState.renderedPreviewBitmap
                if (frame != null) {
                    Image(
                        bitmap = frame.asImageBitmap(),
                        contentDescription = "Точное превью виджета Liquid Clock",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Если пользователь отключил Liquid Digits, показываем наложенный системный текст
                if (!settings.glassDigitsEnabled) {
                    val textColor = Color(settings.tintPreset.textColorArgb(isDarkSystem))
                        .copy(alpha = settings.digitOpacity.coerceIn(0.25f, 1f))
                    val dateColor = Color(settings.tintPreset.dateColorArgb(isDarkSystem))
                        .copy(alpha = settings.dateOpacity.coerceIn(0f, 1f))

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(8.dp)
                    ) {
                        if (settings.layoutMode.isStacked) {
                            Text(
                                text = timeParts.second.first.first,
                                fontFamily = DisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 40.sp,
                                lineHeight = 38.sp,
                                color = textColor
                            )
                            Text(
                                text = timeParts.second.first.second,
                                fontFamily = DisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 40.sp,
                                lineHeight = 38.sp,
                                color = textColor
                            )
                        } else {
                            Text(
                                text = timeParts.first,
                                fontFamily = DisplayFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 42.sp,
                                color = textColor
                            )
                        }
                        if (settings.dateOpacity > 0.03f) {
                            Text(
                                text = timeParts.second.second,
                                fontFamily = BodyFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 11.sp,
                                color = dateColor,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(PreviewBackdrop.entries, key = { it.name }) { item ->
                val enabled = item != PreviewBackdrop.CUSTOM_PHOTO || uiState.hasCustomWallpaper
                val selected = item == uiState.backdrop && enabled
                Surface(
                    shape = CircleShape,
                    color = when {
                        selected -> MaterialTheme.colorScheme.primaryContainer
                        enabled -> MaterialTheme.colorScheme.surfaceVariant
                        else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.04f)
                    },
                    border = BorderStroke(
                        width = if (selected) 1.2.dp else 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary else palette.subtleDivider
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .clickable(
                            enabled = enabled,
                            role = Role.RadioButton,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple()
                        ) { onSelectBackdrop(item) }
                        .testTag("backdrop_${item.name.lowercase()}_chip")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(
                                    when (item) {
                                        PreviewBackdrop.LIGHT -> Brush.linearGradient(listOf(Color(0xFFFFFFFF), Color(0xFFBDDAF6)))
                                        PreviewBackdrop.DARK -> Brush.linearGradient(listOf(Color(0xFF1A2840), Color(0xFF0A1424)))
                                        PreviewBackdrop.GRADIENT -> Brush.linearGradient(listOf(Color(0xFF2E6FF2), Color(0xFFFF7D6B)))
                                        PreviewBackdrop.CUSTOM_PHOTO -> Brush.linearGradient(listOf(Color(0xFF26C6DA), Color(0xFF9C27B0)))
                                    }
                                )
                                .border(0.6.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = when {
                                selected -> MaterialTheme.colorScheme.onPrimaryContainer
                                enabled -> MaterialTheme.colorScheme.onSurface
                                else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.48f)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackdropLayer(
    backdrop: PreviewBackdrop,
    wallpaperBitmap: Bitmap?,
    modifier: Modifier = Modifier
) {
    when {
        backdrop == PreviewBackdrop.CUSTOM_PHOTO && wallpaperBitmap != null -> {
            Image(
                bitmap = wallpaperBitmap.asImageBitmap(),
                contentDescription = "Выбранные обои для превью",
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        backdrop == PreviewBackdrop.LIGHT -> {
            Image(
                painter = painterResource(id = R.drawable.img_backdrop_light),
                contentDescription = "Светлые встроенные обои",
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        backdrop == PreviewBackdrop.DARK -> {
            Image(
                painter = painterResource(id = R.drawable.img_backdrop_dark),
                contentDescription = "Тёмные встроенные обои",
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
        else -> {
            Image(
                painter = painterResource(id = R.drawable.img_backdrop_gradient),
                contentDescription = "Яркий градиентный фон",
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        }
    }
}
