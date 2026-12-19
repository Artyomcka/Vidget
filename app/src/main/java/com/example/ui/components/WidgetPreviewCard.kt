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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.GlassMode
import com.example.MainUiState
import com.example.PreviewBackdrop
import com.example.R
import com.example.TintPreset
import com.example.WidgetLayoutMode
import com.example.WidgetSettings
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
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalGlassPalette.current
    val settings = uiState.settings

    // Тикер живого времени в превью
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            val delayToNextMinute = 60_000L - (nowMillis % 60_000L)
            delay(delayToNextMinute.coerceIn(1_000L, 60_000L))
        }
    }

    val is24h = remember(context, nowMillis) { DateFormat.is24HourFormat(context) }
    val timeParts = remember(nowMillis, is24h) {
        val date = Date(nowMillis)
        val locale = Locale.getDefault()
        val hh = SimpleDateFormat(if (is24h) "HH" else "hh", locale).format(date)
        val mm = SimpleDateFormat("mm", locale).format(date)
        val full = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale).format(date)
        val dateStr = SimpleDateFormat("EEE, d MMM", locale).format(date).uppercase(locale)
        val dateSplit = "${SimpleDateFormat("EEE", locale).format(date).uppercase(locale)}\n" +
            SimpleDateFormat("d MMM", locale).format(date).uppercase(locale)
        ClockTexts(full = full, hours = hh, minutes = mm, dateLine = dateStr, dateStacked = dateSplit)
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Контейнер живого превью поверх обоев
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(268.dp)
                .clip(RoundedCornerShape(28.dp))
                .border(1.dp, palette.cardBorder, RoundedCornerShape(28.dp))
                .testTag("live_preview_container"),
            contentAlignment = Alignment.Center
        ) {
            // Слой фоновых обоев
            BackdropLayer(
                backdrop = uiState.backdrop,
                wallpaperBitmap = uiState.wallpaperPreviewBitmap,
                modifier = Modifier.fillMaxSize()
            )

            // Мягкая верхняя/нижняя виньетка для читаемости служебных чипов превью
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = 0.22f),
                            0.25f to Color.Transparent,
                            0.78f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.25f)
                        )
                    )
            )

            // Верхний статусный бейдж режима
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.42f),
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
                                settings.glassMode == GlassMode.EXPERIMENTAL -> "Режим B • Оптика активна"
                                else -> "Режим A • Классическое стекло"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = Color.White
                        )
                    }
                }
            }

            // Бейдж текущей раскладки справа сверху
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.36f),
                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.24f)),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(14.dp)
            ) {
                Text(
                    text = "${settings.layoutMode.cellsW}×${settings.layoutMode.cellsH}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                )
            }

            // Сам предпросмотр виджета с пропорциями выбранной компоновки
            LiveWidgetPlate(
                settings = settings,
                experimentalBitmap = uiState.experimentalPreviewBitmap,
                useExperimentalBitmap = settings.glassMode == GlassMode.EXPERIMENTAL &&
                    uiState.experimentalPreviewBitmap != null &&
                    !uiState.isModeBFallingBack,
                isDarkSystem = isDarkSystem,
                clockTexts = timeParts,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 42.dp)
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Переключатель фона превью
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

private data class ClockTexts(
    val full: String,
    val hours: String,
    val minutes: String,
    val dateLine: String,
    val dateStacked: String
)

@Composable
private fun LiveWidgetPlate(
    settings: WidgetSettings,
    experimentalBitmap: Bitmap?,
    useExperimentalBitmap: Boolean,
    isDarkSystem: Boolean,
    clockTexts: ClockTexts,
    modifier: Modifier = Modifier
) {
    val layout = settings.layoutMode
    val shape = RoundedCornerShape(settings.cornerRadiusDp.dp)
    val tintArgb = settings.tintPreset.tintColorArgb(isDarkSystem)
    val tintColor = Color(tintArgb)
    val textColor = Color(settings.tintPreset.textColorArgb(isDarkSystem))
    val dateColor = Color(settings.tintPreset.dateColorArgb(isDarkSystem))
        .copy(alpha = settings.dateOpacity.coerceIn(0f, 1f))

    // Ограничиваем размеры превью под выбранные пропорции сетки
    val widthConstraint = when (layout) {
        WidgetLayoutMode.HORIZONTAL -> 296.dp
        WidgetLayoutMode.GRID_2X1 -> 208.dp
        WidgetLayoutMode.GRID_3X2 -> 252.dp
        WidgetLayoutMode.VERTICAL -> 170.dp
        WidgetLayoutMode.GRID_2X3 -> 142.dp
        WidgetLayoutMode.GRID_1X2 -> 98.dp
    }

    val shadowColor = if (settings.tintPreset.usesDarkInk(isDarkSystem)) {
        Color.White.copy(alpha = 0.25f)
    } else {
        Color.Black.copy(alpha = 0.28f)
    }

    Box(
        modifier = modifier
            .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
            .widthIn(max = widthConstraint)
            .fillMaxWidth()
            .aspectRatio(layout.aspectRatio)
            .shadow(
                elevation = 16.dp,
                shape = shape,
                ambientColor = Color.Black.copy(alpha = 0.25f),
                spotColor = Color.Black.copy(alpha = 0.25f)
            )
            .clip(shape),
        contentAlignment = Alignment.Center
    ) {
        if (useExperimentalBitmap && experimentalBitmap != null) {
            // Реальный сгенерированный оптический фон (Режим B)
            Image(
                bitmap = experimentalBitmap.asImageBitmap(),
                contentDescription = "Оптический фон матового стекла Режима B",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Многослойный фон Режима A
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                tintColor.copy(alpha = (settings.glassOpacity * 1.15f).coerceIn(0.08f, 0.92f)),
                                tintColor.copy(alpha = (settings.glassOpacity * 0.78f).coerceIn(0.06f, 0.85f)),
                                tintColor.copy(alpha = (settings.glassOpacity * 0.92f).coerceIn(0.07f, 0.88f))
                            )
                        )
                    )
            )
            if (settings.highlightEnabled) {
                // Верхний диагональный блик
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                0f to Color.White.copy(alpha = 0.36f * settings.borderBrightness),
                                0.42f to Color.White.copy(alpha = 0.08f * settings.borderBrightness),
                                1f to Color.Transparent
                            )
                        )
                )
                // Тонкая внутренняя градиентная обводка-грань
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(
                            width = 1.4.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.90f * settings.borderBrightness),
                                    Color.White.copy(alpha = 0.22f * settings.borderBrightness),
                                    Color(0xFFCDE9FF).copy(alpha = 0.55f * settings.borderBrightness)
                                )
                            ),
                            shape = shape
                        )
                )
            }
        }

        // Слой цифр и даты с учётом 6 компоновок
        val scale = settings.digitScale.coerceIn(0.65f, 1.40f)
        val timeShadow = Shadow(color = shadowColor, offset = Offset(0f, 3f), blurRadius = 10f)
        val dateShadow = Shadow(color = shadowColor, offset = Offset(0f, 1f), blurRadius = 4f)

        val baseTimeSp = when (layout) {
            WidgetLayoutMode.HORIZONTAL -> 34f
            WidgetLayoutMode.GRID_2X1 -> 33f
            WidgetLayoutMode.GRID_3X2 -> 54f
            WidgetLayoutMode.VERTICAL -> 46f
            WidgetLayoutMode.GRID_2X3 -> 52f
            WidgetLayoutMode.GRID_1X2 -> 34f
        }
        val baseDateSp = when (layout) {
            WidgetLayoutMode.HORIZONTAL -> 10.5f
            WidgetLayoutMode.GRID_2X1 -> 10.5f
            WidgetLayoutMode.GRID_3X2 -> 12f
            WidgetLayoutMode.VERTICAL -> 11.5f
            WidgetLayoutMode.GRID_2X3 -> 12f
            WidgetLayoutMode.GRID_1X2 -> 9.5f
        }

        val timeStyle = TextStyle(
            fontFamily = DisplayFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = (baseTimeSp * scale).sp,
            lineHeight = (baseTimeSp * scale * 0.94f).sp,
            letterSpacing = (-1.6).sp,
            color = textColor,
            shadow = timeShadow
        )
        val dateStyle = TextStyle(
            fontFamily = BodyFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = baseDateSp.sp,
            letterSpacing = 1.2.sp,
            color = dateColor,
            shadow = dateShadow,
            textAlign = TextAlign.Center
        )

        if (layout == WidgetLayoutMode.HORIZONTAL) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(text = clockTexts.full, style = timeStyle, maxLines = 1)
                if (settings.dateOpacity > 0.03f) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(text = clockTexts.dateLine, style = dateStyle, maxLines = 1)
                }
            }
        } else if (layout.isStacked) {
            Column(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(text = clockTexts.hours, style = timeStyle, maxLines = 1)
                Text(text = clockTexts.minutes, style = timeStyle, maxLines = 1)
                if (settings.dateOpacity > 0.03f) {
                    Spacer(modifier = Modifier.height(if (layout == WidgetLayoutMode.GRID_2X3) 8.dp else 4.dp))
                    Text(
                        text = if (layout == WidgetLayoutMode.GRID_1X2) clockTexts.dateStacked else clockTexts.dateLine,
                        style = dateStyle,
                        maxLines = 2
                    )
                }
            }
        } else {
            Column(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(text = clockTexts.full, style = timeStyle, maxLines = 1)
                if (settings.dateOpacity > 0.03f) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(text = clockTexts.dateLine, style = dateStyle, maxLines = 1)
                }
            }
        }
    }
}
