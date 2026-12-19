package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.format.DateFormat
import androidx.core.content.FileProvider
import androidx.core.content.res.ResourcesCompat
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Единый оптический движок для Liquid Clock (Режим A + Режим B + Liquid Glass цифры).
 *
 * Реализует:
 * 1. Авто-масштабирование по реальным границам чернил (getTextBounds) — ноль обрезаний
 *    даже в узких ячейках 1×2, 2×1 или при нестандартном ресайзе на HyperOS / MIUI.
 * 2. Подложку 3 стилей: компактная по размеру цифр (FIT_COMPACT), полная (FULL),
 *    либо без подложки — парящие стеклянные цифры прямо поверх обоев (NONE).
 * 3. Многослойную оптическую подложку Режима B: точный кроп 1:1, StackBlur,
 *    линзовое искажение граней (SDF), хроматическую аберрацию R/B, шум матового стекла.
 * 4. Настоящие полупрозрачные многослойные цифры Liquid Glass:
 *    тень глубины + преломлённые обои внутри контура цифр + полупрозрачный тинт +
 *    внутренний диагональный блик + хроматическая окантовка + объёмный specular rim.
 */
object GlassRenderer {

    data class CropFractionRect(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float
    )

    private data class TimeStrings(
        val fullTime: String,
        val hours: String,
        val minutes: String,
        val dateLine: String,
        val dateLine1: String,
        val dateLine2: String
    )

    private data class ResolvedGeometry(
        val isHorizontal: Boolean,
        val isStacked: Boolean,
        val isTwoLineDate: Boolean,
        val plateRect: RectF,
        val cornerRadiusPx: Float,
        val timeTextSize: Float,
        val dateTextSize: Float,
        val timeBounds1: Rect,
        val timeBounds2: Rect,
        val dateBounds1: Rect,
        val dateBounds2: Rect,
        val timeX1: Float,
        val timeBaselineY1: Float,
        val timeX2: Float,
        val timeBaselineY2: Float,
        val dateX1: Float,
        val dateBaselineY1: Float,
        val dateX2: Float,
        val dateBaselineY2: Float
    )

    fun computeScreenWidgetRect(
        gridCols: Int,
        gridRows: Int,
        widgetCols: Int,
        widgetRows: Int,
        centerX: Float,
        centerY: Float
    ): CropFractionRect {
        val cols = gridCols.coerceAtLeast(1).toFloat()
        val rows = gridRows.coerceAtLeast(1).toFloat()
        val wFrac = (widgetCols.toFloat() / cols).coerceIn(0.20f, 0.96f)
        val hFrac = (widgetRows.toFloat() / rows).coerceIn(0.14f, 0.85f)

        val minCx = wFrac / 2f
        val maxCx = 1f - wFrac / 2f
        val minCy = hFrac / 2f
        val maxCy = 1f - hFrac / 2f

        val cx = centerX.coerceIn(minCx, maxCx)
        val cy = centerY.coerceIn(minCy, maxCy)
        return CropFractionRect(
            left = cx - wFrac / 2f,
            top = cy - hFrac / 2f,
            width = wFrac,
            height = hFrac
        )
    }

    fun mapWidgetToSourceRect(
        srcW: Int,
        srcH: Int,
        screenAspect: Float,
        screenRect: CropFractionRect,
        bleedFraction: Float = 0.0f
    ): RectF {
        val srcAspect = srcW.toFloat() / max(1, srcH).toFloat()
        val virtLeft: Float
        val virtTop: Float
        val virtW: Float
        val virtH: Float

        if (srcAspect > screenAspect) {
            virtH = srcH.toFloat()
            virtW = virtH * screenAspect
            virtLeft = (srcW - virtW) * 0.5f
            virtTop = 0f
        } else {
            virtW = srcW.toFloat()
            virtH = virtW / screenAspect
            virtLeft = 0f
            virtTop = (srcH - virtH) * 0.5f
        }

        val cropL = virtLeft + screenRect.left * virtW
        val cropT = virtTop + screenRect.top * virtH
        val cropW = screenRect.width * virtW
        val cropH = screenRect.height * virtH

        val bleedX = cropW * bleedFraction
        val bleedY = cropH * bleedFraction

        val l = (cropL - bleedX).coerceIn(0f, srcW - 1f)
        val t = (cropT - bleedY).coerceIn(0f, srcH - 1f)
        val r = (cropL + cropW + bleedX).coerceIn(l + 1f, srcW.toFloat())
        val b = (cropT + cropH + bleedY).coerceIn(t + 1f, srcH.toFloat())
        return RectF(l, t, r, b)
    }

    /**
     * Рендерит ПОЛНЫЙ кадр виджета (подложка + Liquid Glass цифры + дата) в единый Bitmap.
     * Работает и для Режима A (классические градиентные слои + прозрачные стеклянные цифры),
     * и для Режима B (реальное преломление обоев внутри подложки И внутри цифр!).
     */
    fun renderWidgetFrame(
        context: Context,
        source: Bitmap?,
        targetWidth: Int,
        targetHeight: Int,
        settings: WidgetSettings,
        layoutMode: WidgetLayoutMode,
        isDarkSystem: Boolean,
        nowMillis: Long = System.currentTimeMillis(),
        renderDigits: Boolean = true,
        includeModeB: Boolean = (settings.glassMode == GlassMode.EXPERIMENTAL)
    ): Bitmap {
        val outW = targetWidth.coerceIn(96, 760)
        val outH = targetHeight.coerceIn(96, 760)
        val output = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)

        val useModeB = includeModeB && source != null
        val screenRect = computeScreenWidgetRect(
            gridCols = settings.gridColumns,
            gridRows = settings.gridRows,
            widgetCols = layoutMode.cellsW,
            widgetRows = layoutMode.cellsH,
            centerX = settings.cropCenterX,
            centerY = settings.cropCenterY
        )

        val timeTypeface = loadClockTypeface(context, isBold = true)
        val dateTypeface = loadClockTypeface(context, isBold = false)
        val texts = formatTimeStrings(context, nowMillis)

        // Точно решаем компоновку, размеры шрифта и компактную рамку подложки
        val geom = solveGeometry(
            outW = outW,
            outH = outH,
            settings = settings,
            layoutMode = layoutMode,
            texts = texts,
            timeTypeface = timeTypeface,
            dateTypeface = dateTypeface
        )

        // 1. Рисуем подложку (если не выбран режим «Без подложки»)
        if (settings.plateStyle != PlateStyle.NONE && geom.plateRect.width() > 8f && geom.plateRect.height() > 8f) {
            drawPlateLayer(
                canvas = canvas,
                outW = outW,
                outH = outH,
                plateRect = geom.plateRect,
                cornerRadius = geom.cornerRadiusPx,
                source = if (useModeB) source else null,
                screenRect = screenRect,
                settings = settings,
                isDarkSystem = isDarkSystem
            )
        }

        // 2. Рисуем многослойные полупрозрачные Liquid Glass цифры и дату
        if (renderDigits) {
            drawLiquidGlassClock(
                canvas = canvas,
                outW = outW,
                outH = outH,
                geom = geom,
                texts = texts,
                timeTypeface = timeTypeface,
                dateTypeface = dateTypeface,
                source = if (useModeB) source else null,
                screenRect = screenRect,
                settings = settings,
                isDarkSystem = isDarkSystem
            )
        }

        return output
    }

    private fun loadClockTypeface(context: Context, isBold: Boolean): Typeface {
        return try {
            val resId = if (isBold) R.font.misans_clock_bold else R.font.misans_clock_medium
            val loaded = ResourcesCompat.getFont(context, resId)
            if (loaded != null) {
                if (isBold) Typeface.create(loaded, Typeface.BOLD) else loaded
            } else {
                if (isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
        } catch (_: Exception) {
            if (isBold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private fun formatTimeStrings(context: Context, nowMillis: Long): TimeStrings {
        val date = Date(nowMillis)
        val locale = Locale.getDefault()
        val is24h = try {
            DateFormat.is24HourFormat(context)
        } catch (_: Exception) {
            true
        }
        val fullTime = SimpleDateFormat(if (is24h) "HH:mm" else "h:mm", locale).format(date)
        val hours = SimpleDateFormat(if (is24h) "HH" else "hh", locale).format(date)
        val minutes = SimpleDateFormat("mm", locale).format(date)
        val dayShort = SimpleDateFormat("EEE", locale).format(date).uppercase(locale).trimEnd('.')
        val dayMonth = SimpleDateFormat("d MMM", locale).format(date).uppercase(locale).trimEnd('.')
        val dateLine = "$dayShort, $dayMonth"
        return TimeStrings(
            fullTime = fullTime,
            hours = hours,
            minutes = minutes,
            dateLine = dateLine,
            dateLine1 = dayShort,
            dateLine2 = dayMonth
        )
    }

    /**
     * Математический авто-подбор размеров времени и даты по фактическим границам чернил.
     * Гарантирует нулевое обрезание и отсутствие наложения даты на цифры при любых размерах.
     */
    private fun solveGeometry(
        outW: Int,
        outH: Int,
        settings: WidgetSettings,
        layoutMode: WidgetLayoutMode,
        texts: TimeStrings,
        timeTypeface: Typeface,
        dateTypeface: Typeface
    ): ResolvedGeometry {
        val aspect = outW.toFloat() / max(1, outH).toFloat()
        val minSide = min(outW, outH).toFloat()

        // Запас снаружи, чтобы мягкая тень подложки и обводка никогда не резались краем View
        val shadowMargin = if (settings.plateStyle == PlateStyle.NONE) {
            (minSide * 0.045f).coerceIn(6f, 20f)
        } else {
            (minSide * 0.055f).coerceIn(8f, 24f)
        }
        val availW = (outW - shadowMargin * 2f).coerceAtLeast(32f)
        val availH = (outH - shadowMargin * 2f).coerceAtLeast(32f)

        val isHorizontal = when {
            layoutMode == WidgetLayoutMode.HORIZONTAL && aspect >= 1.9f -> true
            aspect >= 2.75f -> true
            else -> false
        }
        val isStacked = !isHorizontal && (layoutMode.isStacked || aspect < 0.88f)
        val isTwoLineDate = isStacked && (aspect < 0.62f || layoutMode == WidgetLayoutMode.GRID_1X2)
        val showDate = settings.dateOpacity > 0.03f

        // Внутренние отступы подложки (аккуратные, не раздутые)
        val padX = when (settings.plateStyle) {
            PlateStyle.NONE -> 0f
            PlateStyle.FIT_COMPACT -> (minSide * 0.095f).coerceIn(10f, 38f)
            PlateStyle.FULL -> (minSide * 0.08f).coerceIn(10f, 32f)
        }
        val padY = when (settings.plateStyle) {
            PlateStyle.NONE -> 0f
            PlateStyle.FIT_COMPACT -> (minSide * 0.075f).coerceIn(8f, 30f)
            PlateStyle.FULL -> (minSide * 0.07f).coerceIn(8f, 26f)
        }

        val maxInnerW = (availW - padX * 2f).coerceAtLeast(24f)
        val maxInnerH = (availH - padY * 2f).coerceAtLeast(24f)

        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = timeTypeface
            letterSpacing = -0.045f
        }
        val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = dateTypeface
            letterSpacing = 0.11f
        }

        // Измеряем базовые пропорции при referenceSize = 100f
        val refTime = 100f
        val refDateRatio = if (isHorizontal) 0.25f else if (isStacked) 0.22f else 0.21f
        timePaint.textSize = refTime
        datePaint.textSize = refTime * refDateRatio

        val tb1 = Rect()
        val tb2 = Rect()
        val db1 = Rect()
        val db2 = Rect()

        val timeStr1 = if (isStacked) texts.hours else texts.fullTime
        val timeStr2 = if (isStacked) texts.minutes else ""
        val dateStr1 = if (isTwoLineDate) texts.dateLine1 else texts.dateLine
        val dateStr2 = if (isTwoLineDate) texts.dateLine2 else ""

        timePaint.getTextBounds(timeStr1, 0, timeStr1.length, tb1)
        if (isStacked) timePaint.getTextBounds(timeStr2, 0, timeStr2.length, tb2)
        if (showDate) {
            datePaint.getTextBounds(dateStr1, 0, dateStr1.length, db1)
            if (isTwoLineDate) datePaint.getTextBounds(dateStr2, 0, dateStr2.length, db2)
        }

        val refLineGap = if (isStacked) refTime * 0.13f else 0f
        val refDateGap = if (showDate) refTime * (if (isHorizontal) 0.22f else 0.17f) else 0f
        val refDateLineGap = if (isTwoLineDate) refTime * 0.06f else 0f

        val refContentW: Float
        val refContentH: Float
        if (isHorizontal) {
            val dW = if (showDate) db1.width().toFloat() else 0f
            refContentW = tb1.width().toFloat() + refDateGap + dW
            refContentH = max(tb1.height().toFloat(), if (showDate) db1.height().toFloat() else 0f)
        } else if (isStacked) {
            val maxTW = max(tb1.width(), tb2.width()).toFloat()
            val maxDW = if (showDate) max(db1.width(), db2.width()).toFloat() else 0f
            refContentW = max(maxTW, maxDW)
            val dH = if (showDate) {
                db1.height().toFloat() + if (isTwoLineDate) (refDateLineGap + db2.height().toFloat()) else 0f
            } else {
                0f
            }
            refContentH = tb1.height().toFloat() + refLineGap + tb2.height().toFloat() + refDateGap + dH
        } else {
            val dW = if (showDate) db1.width().toFloat() else 0f
            refContentW = max(tb1.width().toFloat(), dW)
            refContentH = tb1.height().toFloat() + refDateGap + (if (showDate) db1.height().toFloat() else 0f)
        }

        val fitScaleW = maxInnerW / max(1f, refContentW)
        val fitScaleH = maxInnerH / max(1f, refContentH)
        val maxFitScale = min(fitScaleW, fitScaleH)

        // Пользовательский масштаб цифр применяется как доля от максимально возможного размера,
        // поэтому цифры НЕ МОГУТ вылезти за карточку ни при 135%, ни при 65%!
        val targetFraction = (settings.digitScale / 1.15f).coerceIn(0.56f, 0.98f)
        val finalScale = maxFitScale * targetFraction

        val finalTimeSize = (refTime * finalScale).coerceAtLeast(16f)
        val finalDateSize = (refTime * refDateRatio * finalScale).coerceAtLeast(9f)
        val lineGap = refLineGap * finalScale
        val dateGap = refDateGap * finalScale
        val dateLineGap = refDateLineGap * finalScale

        timePaint.textSize = finalTimeSize
        datePaint.textSize = finalDateSize

        timePaint.getTextBounds(timeStr1, 0, timeStr1.length, tb1)
        if (isStacked) timePaint.getTextBounds(timeStr2, 0, timeStr2.length, tb2)
        if (showDate) {
            datePaint.getTextBounds(dateStr1, 0, dateStr1.length, db1)
            if (isTwoLineDate) datePaint.getTextBounds(dateStr2, 0, dateStr2.length, db2)
        }

        // Вычисляем реальный габарит блока контента
        val contentW: Float
        val contentH: Float
        if (isHorizontal) {
            contentW = tb1.width().toFloat() + (if (showDate) dateGap + db1.width().toFloat() else 0f)
            contentH = max(tb1.height().toFloat(), if (showDate) db1.height().toFloat() else 0f)
        } else if (isStacked) {
            val maxTW = max(tb1.width(), tb2.width()).toFloat()
            val maxDW = if (showDate) max(db1.width(), db2.width()).toFloat() else 0f
            contentW = max(maxTW, maxDW)
            val dH = if (showDate) {
                db1.height().toFloat() + if (isTwoLineDate) (dateLineGap + db2.height().toFloat()) else 0f
            } else {
                0f
            }
            contentH = tb1.height().toFloat() + lineGap + tb2.height().toFloat() + dateGap + dH
        } else {
            contentW = max(tb1.width().toFloat(), if (showDate) db1.width().toFloat() else 0f)
            contentH = tb1.height().toFloat() + (if (showDate) dateGap + db1.height().toFloat() else 0f)
        }

        val cx = outW * 0.5f
        val cy = outH * 0.5f
        val contentLeft = cx - contentW * 0.5f
        val contentTop = cy - contentH * 0.5f

        var timeX1 = 0f
        var timeY1 = 0f
        var timeX2 = 0f
        var timeY2 = 0f
        var dateX1 = 0f
        var dateY1 = 0f
        var dateX2 = 0f
        var dateY2 = 0f

        if (isHorizontal) {
            timeX1 = contentLeft - tb1.left
            timeY1 = cy - tb1.exactCenterY()
            if (showDate) {
                dateX1 = contentLeft + tb1.width() + dateGap - db1.left
                dateY1 = cy - db1.exactCenterY()
            }
        } else if (isStacked) {
            timeX1 = cx - tb1.exactCenterX()
            timeY1 = contentTop - tb1.top
            timeX2 = cx - tb2.exactCenterX()
            timeY2 = contentTop + tb1.height() + lineGap - tb2.top
            if (showDate) {
                val dateTop = contentTop + tb1.height() + lineGap + tb2.height() + dateGap
                dateX1 = cx - db1.exactCenterX()
                dateY1 = dateTop - db1.top
                if (isTwoLineDate) {
                    dateX2 = cx - db2.exactCenterX()
                    dateY2 = dateTop + db1.height() + dateLineGap - db2.top
                }
            }
        } else {
            timeX1 = cx - tb1.exactCenterX()
            timeY1 = contentTop - tb1.top
            if (showDate) {
                val dateTop = contentTop + tb1.height() + dateGap
                dateX1 = cx - db1.exactCenterX()
                dateY1 = dateTop - db1.top
            }
        }

        // Вычисляем прямоугольник подложки
        val plateRect = when (settings.plateStyle) {
            PlateStyle.FIT_COMPACT -> {
                val pW = (contentW + padX * 2.15f).coerceAtMost(availW)
                val pH = (contentH + padY * 2.0f).coerceAtMost(availH)
                RectF(cx - pW * 0.5f, cy - pH * 0.5f, cx + pW * 0.5f, cy + pH * 0.5f)
            }
            PlateStyle.FULL -> {
                RectF(shadowMargin, shadowMargin, outW - shadowMargin, outH - shadowMargin)
            }
            PlateStyle.NONE -> {
                RectF(contentLeft, contentTop, contentLeft + contentW, contentTop + contentH)
            }
        }

        val plateMinSide = min(plateRect.width(), plateRect.height()).coerceAtLeast(16f)
        // Адаптивный радиус углов пропорционально реальному размеру подложки
        val radiusPx = ((settings.cornerRadiusDp / 48f) * (plateMinSide * 0.46f))
            .coerceIn(plateMinSide * 0.08f, plateMinSide * 0.46f)

        return ResolvedGeometry(
            isHorizontal = isHorizontal,
            isStacked = isStacked,
            isTwoLineDate = isTwoLineDate,
            plateRect = plateRect,
            cornerRadiusPx = radiusPx,
            timeTextSize = finalTimeSize,
            dateTextSize = finalDateSize,
            timeBounds1 = tb1,
            timeBounds2 = tb2,
            dateBounds1 = db1,
            dateBounds2 = db2,
            timeX1 = timeX1,
            timeBaselineY1 = timeY1,
            timeX2 = timeX2,
            timeBaselineY2 = timeY2,
            dateX1 = dateX1,
            dateBaselineY1 = dateY1,
            dateX2 = dateX2,
            dateBaselineY2 = dateY2
        )
    }

    private fun drawPlateLayer(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        plateRect: RectF,
        cornerRadius: Float,
        source: Bitmap?,
        screenRect: CropFractionRect,
        settings: WidgetSettings,
        isDarkSystem: Boolean
    ) {
        val pW = plateRect.width().roundToInt().coerceAtLeast(24)
        val pH = plateRect.height().roundToInt().coerceAtLeast(24)

        // Мягкая внешняя тень для отделения стекла от обоев
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(if (settings.tintPreset.usesDarkInk(isDarkSystem)) 42 else 68, 0, 0, 0)
            maskFilter = BlurMaskFilter((min(pW, pH) * 0.06f).coerceIn(4f, 18f), BlurMaskFilter.Blur.NORMAL)
        }
        val shadowRect = RectF(plateRect)
        shadowRect.offset(0f, (min(pW, pH) * 0.018f).coerceIn(2f, 8f))
        canvas.drawRoundRect(shadowRect, cornerRadius, cornerRadius, shadowPaint)

        if (source != null) {
            // РЕЖИМ B: реальный кроп подложки точно под координаты plateRect внутри widgetRect
            val subRect = CropFractionRect(
                left = screenRect.left + (plateRect.left / outW) * screenRect.width,
                top = screenRect.top + (plateRect.top / outH) * screenRect.height,
                width = (plateRect.width() / outW) * screenRect.width,
                height = (plateRect.height() / outH) * screenRect.height
            )
            val plateBitmap = renderOpticalGlassPlate(
                source = source,
                outW = pW,
                outH = pH,
                cornerRadiusPx = cornerRadius,
                screenRect = subRect,
                settings = settings,
                isDarkSystem = isDarkSystem
            )
            canvas.drawBitmap(plateBitmap, plateRect.left, plateRect.top, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
            plateBitmap.recycle()
        } else {
            // РЕЖИМ A: многослойное классическое стекло (градиент + верхний блик + двойная грань)
            val tint = settings.tintPreset.tintColorArgb(isDarkSystem)
            val op = settings.glassOpacity.coerceIn(0.05f, 0.88f)
            val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    plateRect.left, plateRect.top, plateRect.right, plateRect.bottom,
                    intArrayOf(
                        withAlpha(tint, (op * 1.18f).coerceAtMost(0.92f)),
                        withAlpha(tint, (op * 0.72f).coerceAtMost(0.84f)),
                        withAlpha(tint, (op * 0.96f).coerceAtMost(0.90f))
                    ),
                    floatArrayOf(0f, 0.52f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(plateRect, cornerRadius, cornerRadius, basePaint)

            if (settings.highlightEnabled) {
                val br = settings.borderBrightness.coerceIn(0f, 1f)
                val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        plateRect.left, plateRect.top,
                        plateRect.left + plateRect.width() * 0.55f, plateRect.top + plateRect.height() * 0.65f,
                        intArrayOf(
                            Color.argb((88 * br).roundToInt(), 255, 255, 255),
                            Color.argb((22 * br).roundToInt(), 255, 255, 255),
                            Color.TRANSPARENT
                        ),
                        floatArrayOf(0f, 0.48f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(plateRect, cornerRadius, cornerRadius, sheenPaint)

                // Внутренняя направленная световая обводка-грань
                val strokeW = max(1.6f, min(pW, pH) * 0.011f)
                val rimRect = RectF(plateRect).apply { inset(strokeW * 0.5f, strokeW * 0.5f) }
                val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = strokeW
                    shader = LinearGradient(
                        rimRect.left, rimRect.top, rimRect.right, rimRect.bottom,
                        intArrayOf(
                            Color.argb((220 * br).roundToInt(), 255, 255, 255),
                            Color.argb((55 * br).roundToInt(), 220, 240, 255),
                            Color.argb((120 * br).roundToInt(), 196, 228, 255)
                        ),
                        floatArrayOf(0f, 0.50f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                val innerR = (cornerRadius - strokeW * 0.5f).coerceAtLeast(2f)
                canvas.drawRoundRect(rimRect, innerR, innerR, rimPaint)
            }
        }
    }

    /**
     * Многослойная отрисовка настоящих полупрозрачных Liquid Glass цифр и даты.
     * Никакого плоского сплошного белого текста!
     */
    private fun drawLiquidGlassClock(
        canvas: Canvas,
        outW: Int,
        outH: Int,
        geom: ResolvedGeometry,
        texts: TimeStrings,
        timeTypeface: Typeface,
        dateTypeface: Typeface,
        source: Bitmap?,
        screenRect: CropFractionRect,
        settings: WidgetSettings,
        isDarkSystem: Boolean
    ) {
        val timePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = timeTypeface
            textSize = geom.timeTextSize
            letterSpacing = -0.045f
        }

        val timePath = Path()
        if (geom.isStacked) {
            val p1 = Path()
            val p2 = Path()
            timePaint.getTextPath(texts.hours, 0, texts.hours.length, geom.timeX1, geom.timeBaselineY1, p1)
            timePaint.getTextPath(texts.minutes, 0, texts.minutes.length, geom.timeX2, geom.timeBaselineY2, p2)
            timePath.addPath(p1)
            timePath.addPath(p2)
        } else {
            timePaint.getTextPath(texts.fullTime, 0, texts.fullTime.length, geom.timeX1, geom.timeBaselineY1, timePath)
        }

        val pathBounds = RectF()
        timePath.computeBounds(pathBounds, true)
        if (pathBounds.isEmpty) return

        val digitOp = settings.digitOpacity.coerceIn(0.18f, 0.96f)
        val darkInk = settings.tintPreset.usesDarkInk(isDarkSystem)
        val tintRgb = settings.tintPreset.textColorArgb(isDarkSystem)
        val br = if (settings.highlightEnabled) settings.borderBrightness.coerceIn(0.2f, 1f) else 0.35f

        // 1. Мягкая тень глубины под стеклянными цифрами
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(if (darkInk) 38 else 72, 0, 0, 0)
            maskFilter = BlurMaskFilter(
                (geom.timeTextSize * 0.08f).coerceIn(3f, 16f),
                BlurMaskFilter.Blur.NORMAL
            )
        }
        canvas.save()
        canvas.translate(0f, (geom.timeTextSize * 0.03f).coerceIn(1.5f, 6f))
        canvas.drawPath(timePath, shadowPaint)
        canvas.restore()

        // 2. ВНУТРЕННЕЕ ПРЕЛОМЛЕНИЕ ОБОЕВ ВНУТРИ ЦИФР (в Режиме B — настоящее жидкое стекло!)
        val layerId = canvas.saveLayer(
            pathBounds.left - 8f, pathBounds.top - 8f,
            pathBounds.right + 8f, pathBounds.bottom + 8f,
            null
        )
        canvas.clipPath(timePath)

        if (source != null) {
            val refracted = sampleRefractedWallpaperForRegion(
                source = source,
                outW = outW,
                outH = outH,
                region = pathBounds,
                screenRect = screenRect,
                settings = settings,
                blurFactor = 0.36f,
                zoomFactor = 1.14f,
                saturationBoost = 1.28f
            )
            if (refracted != null) {
                val imgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                    alpha = ((1f - digitOp * 0.42f) * 255f).roundToInt().coerceIn(90, 240)
                }
                canvas.drawBitmap(refracted, pathBounds.left, pathBounds.top, imgPaint)
                refracted.recycle()
            }
        }

        // 3. Полупрозрачный матово-кристаллический градиент тела цифр
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                pathBounds.left, pathBounds.top,
                pathBounds.right * 0.35f + pathBounds.left * 0.65f, pathBounds.bottom,
                intArrayOf(
                    withAlpha(tintRgb, (digitOp * 1.12f).coerceAtMost(0.92f)),
                    withAlpha(tintRgb, (digitOp * 0.56f).coerceAtMost(0.76f)),
                    withAlpha(if (darkInk) tintRgb else Color.rgb(198, 232, 255), (digitOp * 0.80f).coerceAtMost(0.86f))
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(timePath, bodyPaint)

        // 4. Диагональный внутренний световой блик (каустика внутри объёмного стекла)
        val causticPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                pathBounds.left, pathBounds.top,
                pathBounds.left + pathBounds.width() * 0.45f, pathBounds.top + pathBounds.height() * 0.62f,
                intArrayOf(
                    Color.argb((118 * br).roundToInt(), 255, 255, 255),
                    Color.argb((30 * br).roundToInt(), 220, 245, 255),
                    Color.TRANSPARENT
                ),
                floatArrayOf(0f, 0.42f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(pathBounds, causticPaint)

        // 5. Внутренняя светлая грань (Inner Specular Bevel)
        val innerRimW = max(2.2f, geom.timeTextSize * 0.045f)
        val innerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = innerRimW
            strokeJoin = Paint.Join.ROUND
            shader = LinearGradient(
                pathBounds.left, pathBounds.top, pathBounds.right, pathBounds.bottom,
                intArrayOf(
                    Color.argb((240 * br).roundToInt(), 255, 255, 255),
                    Color.argb((42 * br).roundToInt(), 255, 255, 255),
                    Color.argb((165 * br).roundToInt(), 182, 228, 255)
                ),
                floatArrayOf(0f, 0.48f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(timePath, innerRimPaint)
        canvas.restoreToCount(layerId)

        // 6. Хроматическая дисперсия (лёгкие голубой и розово-коралловый ореолы по контуру в Режиме B)
        if (source != null && settings.chromaticAberration > 0.05f) {
            val caShift = (geom.timeTextSize * 0.016f * settings.chromaticAberration).coerceIn(0.6f, 3.0f)
            val caAlpha = (95f * settings.chromaticAberration).roundToInt().coerceIn(20, 110)
            val caStroke = max(1.0f, geom.timeTextSize * 0.014f)

            canvas.save()
            canvas.translate(-caShift, -caShift * 0.6f)
            canvas.drawPath(timePath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = caStroke
                color = Color.argb(caAlpha, 80, 222, 255)
            })
            canvas.restore()

            canvas.save()
            canvas.translate(caShift, caShift * 0.6f)
            canvas.drawPath(timePath, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = caStroke
                color = Color.argb((caAlpha * 0.85f).roundToInt(), 255, 132, 200)
            })
            canvas.restore()
        }

        // 7. Тончайший внешний контур для читаемости на светлых участках обоев + crisp rim
        val outerContourPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(0.9f, geom.timeTextSize * 0.012f)
            color = Color.argb(if (darkInk) 48 else 64, if (darkInk) 255 else 10, if (darkInk) 255 else 20, if (darkInk) 255 else 38)
        }
        canvas.drawPath(timePath, outerContourPaint)

        val outerSpecPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1.2f, geom.timeTextSize * 0.016f)
            shader = LinearGradient(
                pathBounds.left, pathBounds.top, pathBounds.right, pathBounds.bottom,
                intArrayOf(
                    Color.argb((235 * br).roundToInt(), 255, 255, 255),
                    Color.argb((75 * br).roundToInt(), 230, 245, 255),
                    Color.argb((175 * br).roundToInt(), 188, 226, 255)
                ),
                floatArrayOf(0f, 0.50f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawPath(timePath, outerSpecPaint)

        // 8. Дата в стиле матового стекла под часами (или справа в горизонтальной раскладке)
        if (settings.dateOpacity > 0.03f) {
            val baseDateColor = settings.tintPreset.dateColorArgb(isDarkSystem)
            val dateAlpha = (settings.dateOpacity.coerceIn(0f, 1f) * 238f).roundToInt()
            val datePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = dateTypeface
                textSize = geom.dateTextSize
                letterSpacing = 0.11f
                color = Color.argb(
                    dateAlpha,
                    Color.red(baseDateColor),
                    Color.green(baseDateColor),
                    Color.blue(baseDateColor)
                )
                setShadowLayer(
                    (geom.dateTextSize * 0.30f).coerceIn(2f, 8f),
                    0f,
                    1.5f,
                    Color.argb(if (darkInk) 48 else 96, 0, 0, 0)
                )
            }
            if (geom.isTwoLineDate) {
                canvas.drawText(texts.dateLine1, geom.dateX1, geom.dateBaselineY1, datePaint)
                canvas.drawText(texts.dateLine2, geom.dateX2, geom.dateBaselineY2, datePaint)
            } else {
                canvas.drawText(texts.dateLine, geom.dateX1, geom.dateBaselineY1, datePaint)
            }
        }
    }

    /**
     * Выбирает участок обоев прямо под контуром цифр, слегка увеличивает (эффект линзы),
     * мягко размывает и усиливает насыщенность — так внутри цифр видно преломлённое фото.
     */
    private fun sampleRefractedWallpaperForRegion(
        source: Bitmap,
        outW: Int,
        outH: Int,
        region: RectF,
        screenRect: CropFractionRect,
        settings: WidgetSettings,
        blurFactor: Float,
        zoomFactor: Float,
        saturationBoost: Float
    ): Bitmap? {
        return try {
            val regW = region.width().roundToInt().coerceAtLeast(16)
            val regH = region.height().roundToInt().coerceAtLeast(16)
            val subRect = CropFractionRect(
                left = screenRect.left + (region.left / outW) * screenRect.width,
                top = screenRect.top + (region.top / outH) * screenRect.height,
                width = (region.width() / outW) * screenRect.width,
                height = (region.height() / outH) * screenRect.height
            )
            // Увеличение линзы: берём чуть меньший кусок обоев и растягиваем на цифры
            val insetFrac = (1f - 1f / zoomFactor) * 0.5f
            val zoomedRect = CropFractionRect(
                left = subRect.left + subRect.width * insetFrac,
                top = subRect.top + subRect.height * insetFrac,
                width = subRect.width / zoomFactor,
                height = subRect.height / zoomFactor
            )
            val srcRect = mapWidgetToSourceRect(
                srcW = source.width,
                srcH = source.height,
                screenAspect = settings.screenAspectRatio,
                screenRect = zoomedRect,
                bleedFraction = 0.04f
            )
            val sl = srcRect.left.toInt().coerceIn(0, source.width - 1)
            val st = srcRect.top.toInt().coerceIn(0, source.height - 1)
            val sw = srcRect.width().roundToInt().coerceIn(1, source.width - sl)
            val sh = srcRect.height().roundToInt().coerceIn(1, source.height - st)

            val raw = Bitmap.createBitmap(source, sl, st, sw, sh)
            val scaled = Bitmap.createScaledBitmap(raw, regW, regH, true)
            if (raw !== source && raw !== scaled) raw.recycle()

            val pixels = IntArray(regW * regH)
            scaled.getPixels(pixels, 0, regW, 0, 0, regW, regH)
            val rBlur = ((settings.blurRadius * blurFactor) * (min(regW, regH) / 140f))
                .roundToInt()
                .coerceIn(1, 14)
            stackBlurInPlace(pixels, regW, regH, rBlur)
            scaled.setPixels(pixels, 0, regW, 0, 0, regW, regH)

            // Поднимаем сочность цвета, чтобы стекло светилось оттенками обоев
            val satOut = Bitmap.createBitmap(regW, regH, Bitmap.Config.ARGB_8888)
            val satCanvas = Canvas(satOut)
            val cm = ColorMatrix().apply { setSaturation(saturationBoost) }
            val satPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(cm)
            }
            satCanvas.drawBitmap(scaled, 0f, 0f, satPaint)
            if (scaled !== satOut) scaled.recycle()
            satOut
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Оптический рендеринг стеклянной подложки Режима B (StackBlur + SDF Edge Lens + CA + Noise + Rim).
     */
    private fun renderOpticalGlassPlate(
        source: Bitmap,
        outW: Int,
        outH: Int,
        cornerRadiusPx: Float,
        screenRect: CropFractionRect,
        settings: WidgetSettings,
        isDarkSystem: Boolean
    ): Bitmap {
        val bleedFraction = 0.14f
        val srcRect = mapWidgetToSourceRect(
            srcW = source.width,
            srcH = source.height,
            screenAspect = settings.screenAspectRatio,
            screenRect = screenRect,
            bleedFraction = bleedFraction
        )

        val srcLeft = srcRect.left.toInt().coerceIn(0, source.width - 1)
        val srcTop = srcRect.top.toInt().coerceIn(0, source.height - 1)
        val srcCropW = srcRect.width().roundToInt().coerceIn(1, source.width - srcLeft)
        val srcCropH = srcRect.height().roundToInt().coerceIn(1, source.height - srcTop)

        val workW = (outW * (1f + bleedFraction * 2f)).roundToInt().coerceAtLeast(outW + 8)
        val workH = (outH * (1f + bleedFraction * 2f)).roundToInt().coerceAtLeast(outH + 8)

        val rawCrop = Bitmap.createBitmap(source, srcLeft, srcTop, srcCropW, srcCropH)
        val workBitmap = Bitmap.createScaledBitmap(rawCrop, workW, workH, true)
        if (rawCrop !== source && rawCrop !== workBitmap) rawCrop.recycle()

        val workPixels = IntArray(workW * workH)
        workBitmap.getPixels(workPixels, 0, workW, 0, 0, workW, workH)
        if (workBitmap !== source) workBitmap.recycle()

        val minOutSide = min(outW, outH).toFloat()
        val blurRadius = ((settings.blurRadius / 40f) * (minOutSide * 0.105f))
            .roundToInt()
            .coerceIn(1, 34)
        stackBlurInPlace(workPixels, workW, workH, blurRadius)

        val outPixels = IntArray(outW * outH)
        val offsetX = (workW - outW) * 0.5f
        val offsetY = (workH - outH) * 0.5f
        val halfW = outW * 0.5f
        val halfH = outH * 0.5f
        val clampedRadius = cornerRadiusPx.coerceIn(4f, minOutSide * 0.48f)
        val boxHalfW = (halfW - clampedRadius).coerceAtLeast(0.5f)
        val boxHalfH = (halfH - clampedRadius).coerceAtLeast(0.5f)

        val lensBand = minOutSide * (0.10f + 0.18f * settings.lensDistortion)
        val maxLensShift = minOutSide * 0.125f * settings.lensDistortion
        val caMaxShift = minOutSide * 0.022f * settings.chromaticAberration

        val tintColor = settings.tintPreset.tintColorArgb(isDarkSystem)
        val tintR = Color.red(tintColor).toFloat()
        val tintG = Color.green(tintColor).toFloat()
        val tintB = Color.blue(tintColor).toFloat()
        val tintAlpha = settings.glassOpacity.coerceIn(0.04f, 0.88f)
        val invTintAlpha = 1f - tintAlpha

        val highlightActive = settings.highlightEnabled
        val rimStrength = if (highlightActive) settings.borderBrightness.coerceIn(0f, 1f) else 0f
        val rimWidthPx = max(1.5f, minOutSide * 0.012f)
        val noiseAmp = settings.noiseStrength.coerceIn(0f, 0.8f) * 22f
        val diagDenom = (outW + outH).toFloat().coerceAtLeast(1f)

        for (y in 0 until outH) {
            val py = (y + 0.5f) - halfH
            val dy = abs(py) - boxHalfH
            val signY = if (py >= 0f) 1f else -1f
            val rowOffset = y * outW
            val wyBase = y + offsetY

            for (x in 0 until outW) {
                val px = (x + 0.5f) - halfW
                val dx = abs(px) - boxHalfW
                val signX = if (px >= 0f) 1f else -1f

                val qx = max(dx, 0f)
                val qy = max(dy, 0f)
                val outsideDist = hypot(qx, qy)
                val insideDist = min(max(dx, dy), 0f)
                val sdf = outsideDist + insideDist - clampedRadius

                if (sdf > 1.2f) {
                    outPixels[rowOffset + x] = Color.TRANSPARENT
                    continue
                }
                val edgeAlpha = ((0.6f - sdf) / 1.6f).coerceIn(0f, 1f)

                var nx = 0f
                var ny = 0f
                if (outsideDist > 0.0001f) {
                    nx = (qx / outsideDist) * signX
                    ny = (qy / outsideDist) * signY
                } else if (dx > dy) {
                    nx = signX
                } else {
                    ny = signY
                }

                val baseWx = x + offsetX
                val baseWy = wyBase
                val distFromEdge = -sdf

                var r: Float
                var g: Float
                var b: Float

                if (lensBand > 0.5f && distFromEdge < lensBand && (maxLensShift > 0.01f || caMaxShift > 0.01f)) {
                    val rimT = (1f - distFromEdge / lensBand).coerceIn(0f, 1f)
                    val curvedT = rimT * rimT * (0.35f + 0.65f * rimT)
                    val disp = curvedT * maxLensShift
                    val ca = curvedT * caMaxShift

                    r = sampleChannelBilinear(workPixels, workW, workH, baseWx - nx * (disp + ca), baseWy - ny * (disp + ca), 16)
                    g = sampleChannelBilinear(workPixels, workW, workH, baseWx - nx * disp, baseWy - ny * disp, 8)
                    b = sampleChannelBilinear(workPixels, workW, workH, baseWx - nx * (disp - ca), baseWy - ny * (disp - ca), 0)

                    if (highlightActive) {
                        val caustic = curvedT * curvedT * 0.18f * rimStrength
                        val diagBias = 1f - ((x + y) / diagDenom) * 0.52f
                        val boost = caustic * diagBias * 255f
                        r += boost * 0.94f
                        g += boost * 0.98f
                        b += boost * 1.06f
                    }
                } else {
                    val sx = baseWx.toInt().coerceIn(0, workW - 1)
                    val sy = baseWy.toInt().coerceIn(0, workH - 1)
                    val p = workPixels[sy * workW + sx]
                    r = ((p ushr 16) and 0xFF).toFloat()
                    g = ((p ushr 8) and 0xFF).toFloat()
                    b = (p and 0xFF).toFloat()
                }

                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val sat = 1.18f
                r = luma + (r - luma) * sat
                g = luma + (g - luma) * sat
                b = luma + (b - luma) * sat

                if (noiseAmp > 0.2f) {
                    val hash = ((x * 374761393) xor (y * 668265263)) * 1274126177
                    val n = (((hash xor (hash ushr 13)) and 0xFF) / 127.5f) - 1f
                    val delta = n * noiseAmp
                    r += delta
                    g += delta
                    b += delta
                }

                r = r * invTintAlpha + tintR * tintAlpha
                g = g * invTintAlpha + tintG * tintAlpha
                b = b * invTintAlpha + tintB * tintAlpha

                if (highlightActive) {
                    val diag = 1f - ((x + y) / diagDenom)
                    val topSheen = (1f - y.toFloat() / outH.toFloat()).coerceIn(0f, 1f)
                    val sheen = (diag * diag * 0.11f + topSheen * topSheen * 0.07f) * rimStrength
                    val sheenAdd = 255f * sheen
                    r += sheenAdd
                    g += sheenAdd
                    b += sheenAdd * 1.04f
                }

                if (rimStrength > 0.02f && distFromEdge < rimWidthPx * 2.2f) {
                    val rimMask = (1f - distFromEdge / (rimWidthPx * 2.2f)).coerceIn(0f, 1f)
                    val lightDot = (-nx * 0.707f - ny * 0.707f)
                    val topLeftRim = max(0f, lightDot * 0.65f + 0.35f)
                    val backRim = max(0f, -lightDot) * 0.35f
                    val rimAlpha = (rimMask * rimMask * (topLeftRim * 0.88f + backRim) * rimStrength)
                        .coerceIn(0f, 0.94f)
                    val invRim = 1f - rimAlpha
                    r = r * invRim + 246f * rimAlpha
                    g = g * invRim + 251f * rimAlpha
                    b = b * invRim + 255f * rimAlpha
                }

                outPixels[rowOffset + x] =
                    ((edgeAlpha * 255f).toInt().coerceIn(0, 255) shl 24) or
                        (r.toInt().coerceIn(0, 255) shl 16) or
                        (g.toInt().coerceIn(0, 255) shl 8) or
                        b.toInt().coerceIn(0, 255)
            }
        }

        return Bitmap.createBitmap(outPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    private fun withAlpha(color: Int, alpha: Float): Int = Color.argb(
        (alpha.coerceIn(0f, 1f) * 255f).roundToInt(),
        Color.red(color),
        Color.green(color),
        Color.blue(color)
    )

    fun createBinderSafeCopy(source: Bitmap, maxPixels: Int = 115_000): Bitmap {
        val currentPixels = source.width * source.height
        if (currentPixels <= maxPixels) return source
        val scale = sqrt(maxPixels.toFloat() / currentPixels.toFloat())
        val newW = (source.width * scale).roundToInt().coerceAtLeast(32)
        val newH = (source.height * scale).roundToInt().coerceAtLeast(32)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }

    fun savePlateAndGetUri(context: Context, appWidgetId: Int, bitmap: Bitmap): Uri? {
        return try {
            val cacheDir = File(context.filesDir, "widget_cache").apply { mkdirs() }
            cacheDir.listFiles()?.forEach { old ->
                if (old.name.startsWith("glass_bg_${appWidgetId}_")) {
                    old.delete()
                }
            }
            val file = File(cacheDir, "glass_bg_${appWidgetId}_${System.currentTimeMillis()}.png")
            FileOutputStream(file).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }

            val authority = "${context.packageName}.fileprovider"
            val uri = FileProvider.getUriForFile(context, authority, file)
            grantReadPermissionToLaunchers(context, uri)
            uri
        } catch (_: Exception) {
            null
        }
    }

    private fun grantReadPermissionToLaunchers(context: Context, uri: Uri) {
        try {
            val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolved = context.packageManager.queryIntentActivities(homeIntent, 0)
            for (info in resolved) {
                val pkg = info.activityInfo?.packageName ?: continue
                try {
                    context.grantUriPermission(pkg, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: Exception) {
                }
            }
            try {
                context.grantUriPermission("com.android.systemui", uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {
            }
        } catch (_: Exception) {
        }
    }

    private fun sampleChannelBilinear(
        pixels: IntArray,
        w: Int,
        h: Int,
        fx: Float,
        fy: Float,
        shift: Int
    ): Float {
        val x = fx.coerceIn(0f, (w - 1).toFloat())
        val y = fy.coerceIn(0f, (h - 1).toFloat())
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val x1 = min(x0 + 1, w - 1)
        val y1 = min(y0 + 1, h - 1)
        val tx = x - x0
        val ty = y - y0

        val c00 = (pixels[y0 * w + x0] ushr shift) and 0xFF
        val c10 = (pixels[y0 * w + x1] ushr shift) and 0xFF
        val c01 = (pixels[y1 * w + x0] ushr shift) and 0xFF
        val c11 = (pixels[y1 * w + x1] ushr shift) and 0xFF

        val top = c00 + (c10 - c00) * tx
        val bottom = c01 + (c11 - c01) * tx
        return top + (bottom - top) * ty
    }

    private fun stackBlurInPlace(pix: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1) return
        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int; var gsum: Int; var bsum: Int
        var x: Int; var y: Int; var i: Int; var p: Int; var yp: Int
        var yi = 0; var yw = 0
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (idx in dv.indices) {
            dv[idx] = idx / divsum
        }

        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int; var stackstart: Int
        var sir: IntArray; var rbs: Int
        val r1 = radius + 1
        var routsum: Int; var goutsum: Int; var boutsum: Int
        var rinsum: Int; var ginsum: Int; var binsum: Int

        y = 0
        while (y < h) {
            binsum = 0; ginsum = 0; rinsum = 0
            boutsum = 0; goutsum = 0; routsum = 0
            bsum = 0; gsum = 0; rsum = 0
            i = -radius
            while (i <= radius) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - abs(i)
                rsum += sir[0] * rbs; gsum += sir[1] * rbs; bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                i++
            }
            stackpointer = radius
            x = 0
            while (x < w) {
                r[yi] = dv[rsum]; g[yi] = dv[gsum]; b[yi] = dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (y == 0) vmin[x] = min(x + radius + 1, wm)
                p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi++; x++
            }
            yw += w; y++
        }

        x = 0
        while (x < w) {
            binsum = 0; ginsum = 0; rinsum = 0
            boutsum = 0; goutsum = 0; routsum = 0
            bsum = 0; gsum = 0; rsum = 0
            yp = -radius * w
            i = -radius
            while (i <= radius) {
                yi = max(0, yp) + x
                sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                rbs = r1 - abs(i)
                rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
                i++
            }
            yi = x; stackpointer = radius; y = 0
            while (y < h) {
                pix[yi] = (-0x1000000 and pix[yi]) or
                    (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (x == 0) vmin[y] = min(y + r1, hm) * w
                p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi += w; y++
            }
            x++
        }
    }
}
