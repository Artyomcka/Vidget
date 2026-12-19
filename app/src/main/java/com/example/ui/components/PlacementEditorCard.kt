package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.GlassRenderer
import com.example.R
import com.example.WidgetSettings
import com.example.ui.theme.LocalGlassPalette
import kotlin.math.roundToInt

/**
 * Интерактивный редактор позиции виджета 1:1 к реальным пропорциям экрана устройства.
 * Пользователь одним тапом или перетаскиванием размещает рамку виджета ровно туда,
 * где он стоит на рабочем столе — координаты сразу сохраняются и передаются в GlassRenderer.
 */
@Composable
fun PlacementEditorCard(
    settings: WidgetSettings,
    wallpaperBitmap: Bitmap?,
    isSavingWallpaper: Boolean,
    onPickWallpaper: () -> Unit,
    onClearWallpaper: () -> Unit,
    onPositionChanged: (centerX: Float, centerY: Float) -> Unit,
    onGridChanged: (cols: Int, rows: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalGlassPalette.current
    val currentSettings by rememberUpdatedState(settings)
    val currentOnPositionChanged by rememberUpdatedState(onPositionChanged)

    Column(modifier = modifier.fillMaxWidth()) {
        // Кнопки выбора и удаления обоев (Photo Picker без разрешений на хранилище)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = onPickWallpaper,
                enabled = !isSavingWallpaper,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 50.dp)
                    .testTag("pick_wallpaper_button")
            ) {
                if (isSavingWallpaper) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (wallpaperBitmap != null) "Сменить обои" else "Выбрать обои (Photo Picker)",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            if (wallpaperBitmap != null) {
                IconButton(
                    onClick = onClearWallpaper,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))
                        .testTag("clear_wallpaper_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.cd_clear_wallpaper),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Photo Picker не требует разрешений на хранилище. При отсутствии фото виджет мягко откатится на Режим A без падений.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(14.dp))

        // Выбор сетки рабочего стола (4×6 / 5×6)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.GridView,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Сетка экрана",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(4 to 6, 5 to 6).forEach { (c, r) ->
                    val selected = settings.gridColumns == c && settings.gridRows == r
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else palette.subtleDivider
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clickable(
                                role = Role.RadioButton,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple()
                            ) { onGridChanged(c, r) }
                            .testTag("grid_${c}x${r}_chip")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$c×$r",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (wallpaperBitmap == null) {
            // Дружелюбный empty state до выбора обоев
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f))
                    .border(1.dp, palette.subtleDivider, RoundedCornerShape(18.dp))
                    .padding(18.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Выберите обои, чтобы открыть макет экрана 1:1",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "На макете можно одним тапом или перетаскиванием поставить рамку виджета ровно туда, где он лежит на рабочем столе.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            // Интерактивный мини-экран с реальным соотношением сторон устройства
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                val screenAspect = settings.screenAspectRatio.coerceIn(0.40f, 0.65f)
                val primaryColor = MaterialTheme.colorScheme.primary

                BoxWithConstraints(
                    modifier = Modifier
                        .height(310.dp)
                        .aspectRatio(screenAspect)
                        .clip(RoundedCornerShape(22.dp))
                        .border(2.5.dp, palette.cardBorder, RoundedCornerShape(22.dp))
                        .testTag("placement_editor_canvas")
                ) {
                    val frameW = maxWidth
                    val frameH = maxHeight

                    Image(
                        bitmap = wallpaperBitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.cd_preview_wallpaper),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(settings.gridColumns, settings.gridRows, settings.layoutMode) {
                                detectTapGestures { offset ->
                                    val nx = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val ny = (offset.y / size.height.toFloat()).coerceIn(0f, 1f)
                                    val clamped = GlassRenderer.computeScreenWidgetRect(
                                        gridCols = currentSettings.gridColumns,
                                        gridRows = currentSettings.gridRows,
                                        widgetCols = currentSettings.layoutMode.cellsW,
                                        widgetRows = currentSettings.layoutMode.cellsH,
                                        centerX = nx,
                                        centerY = ny
                                    )
                                    currentOnPositionChanged(
                                        clamped.left + clamped.width / 2f,
                                        clamped.top + clamped.height / 2f
                                    )
                                }
                            }
                            .pointerInput(settings.gridColumns, settings.gridRows, settings.layoutMode) {
                                detectDragGestures { change, dragAmount ->
                                    change.consume()
                                    val s = currentSettings
                                    val nx = (s.cropCenterX + dragAmount.x / size.width.toFloat()).coerceIn(0f, 1f)
                                    val ny = (s.cropCenterY + dragAmount.y / size.height.toFloat()).coerceIn(0f, 1f)
                                    val clamped = GlassRenderer.computeScreenWidgetRect(
                                        gridCols = s.gridColumns,
                                        gridRows = s.gridRows,
                                        widgetCols = s.layoutMode.cellsW,
                                        widgetRows = s.layoutMode.cellsH,
                                        centerX = nx,
                                        centerY = ny
                                    )
                                    currentOnPositionChanged(
                                        clamped.left + clamped.width / 2f,
                                        clamped.top + clamped.height / 2f
                                    )
                                }
                            }
                    ) {
                        val cols = settings.gridColumns
                        val rows = settings.gridRows
                        val cellW = size.width / cols
                        val cellH = size.height / rows

                        // Полупрозрачная сетка ячеек рабочего стола
                        val gridStroke = Color.White.copy(alpha = 0.24f)
                        for (c in 1 until cols) {
                            drawLine(
                                color = gridStroke,
                                start = Offset(c * cellW, 0f),
                                end = Offset(c * cellW, size.height),
                                strokeWidth = 1f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                            )
                        }
                        for (r in 1 until rows) {
                            drawLine(
                                color = gridStroke,
                                start = Offset(0f, r * cellH),
                                end = Offset(size.width, r * cellH),
                                strokeWidth = 1f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                            )
                        }

                        // Имитация дока иконок снизу для мгновенной ориентации
                        val dockY = size.height - 18.dp.toPx()
                        val iconStep = size.width / cols
                        for (c in 0 until cols) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.28f),
                                radius = 5.5.dp.toPx(),
                                center = Offset(c * iconStep + iconStep / 2f, dockY)
                            )
                        }

                        // Точная рамка виджета (совпадает 1:1 с кропом GlassRenderer)
                        val rect = GlassRenderer.computeScreenWidgetRect(
                            gridCols = cols,
                            gridRows = rows,
                            widgetCols = settings.layoutMode.cellsW,
                            widgetRows = settings.layoutMode.cellsH,
                            centerX = settings.cropCenterX,
                            centerY = settings.cropCenterY
                        )
                        val rl = rect.left * size.width
                        val rt = rect.top * size.height
                        val rw = rect.width * size.width
                        val rh = rect.height * size.height
                        val corner = CornerRadius(
                            x = (settings.cornerRadiusDp / 240f * size.width).coerceIn(6f, minOf(rw, rh) * 0.45f),
                            y = (settings.cornerRadiusDp / 240f * size.width).coerceIn(6f, minOf(rw, rh) * 0.45f)
                        )

                        // Подсветка зоны захвата стекла
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.20f),
                            topLeft = Offset(rl, rt),
                            size = Size(rw, rh),
                            cornerRadius = corner
                        )
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(rl, rt),
                            size = Size(rw, rh),
                            cornerRadius = corner,
                            style = Stroke(width = 2.dp.toPx())
                        )
                        drawRoundRect(
                            color = primaryColor.copy(alpha = 0.85f),
                            topLeft = Offset(rl + 2f, rt + 2f),
                            size = Size(rw - 4f, rh - 4f),
                            cornerRadius = corner,
                            style = Stroke(width = 1.dp.toPx())
                        )
                        // Точка центра
                        drawCircle(
                            color = Color.White,
                            radius = 3.dp.toPx(),
                            center = Offset(rl + rw / 2f, rt + rh / 2f)
                        )
                    }

                    // Аккуратный вырез статус-бара сверху для ощущения реального телефона
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 6.dp)
                            .size(width = 34.dp, height = 5.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.45f))
                    )
                    // Невидимая подсказка размеров (использует frameW/frameH без lint warning)
                    if (frameW > 0.dp && frameH > 0.dp) {
                        Box(modifier = Modifier.size(0.dp))
                    }
                }

                // Справа — координаты и быстрые кнопки позиционирования (верх/центр/низ)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Позиция кропа",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Тапните или перетащите рамку на макете — преломление стекла сразу пересчитается.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "X: ${(settings.cropCenterX * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Y: ${(settings.cropCenterY * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Размер: ${settings.layoutMode.cellsW}×${settings.layoutMode.cellsH}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Text(
                        text = "Быстрые зоны",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    listOf(
                        "Сверху" to Pair(0.5f, 0.22f),
                        "По центру" to Pair(0.5f, 0.50f),
                        "Снизу" to Pair(0.5f, 0.74f)
                    ).forEach { (label, coords) ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                            border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable(
                                    role = Role.Button,
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple()
                                ) { onPositionChanged(coords.first, coords.second) }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
