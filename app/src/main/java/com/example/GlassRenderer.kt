package com.example

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Чистый Kotlin-движок оптического рендеринга для Режима B («Максимальное стекло»).
 *
 * Реализует:
 * 1. Точный кроп обоев 1:1 по координатам сетки рабочего стола с запасом (bleed margin).
 * 2. Быстрый многопроходный StackBlur (без устаревшего RenderScript, API 24+).
 * 3. Поле расстояний скруглённого прямоугольника (SDF) + линзовое смещение граней (edge lens).
 * 4. Хроматическую аберрацию (раздельное смещение каналов R и B по нормали кромки).
 * 5. Детерминированный монохромный шум матового стекла.
 * 6. Цветовой тинт, направленную световую грань, верхний блик и сглаженную альфа-маску углов.
 */
object GlassRenderer {

    data class CropFractionRect(
        val left: Float,
        val top: Float,
        val width: Float,
        val height: Float
    )

    /**
     * Вычисляет нормализованную рамку виджета (в координатах экрана телефона 0..1)
     * с учётом соотношения сетки рабочего стола.
     * Используется и в редакторе позиции 1:1, и в генераторе фона — координаты совпадают.
     */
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

    /**
     * Преобразует экранную рамку виджета в прямоугольник пикселей исходного Bitmap обоев
     * (эмулирует centerCrop обоев на экране устройства).
     */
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
            // Обои шире экрана — обрезаются по краям слева/справа
            virtH = srcH.toFloat()
            virtW = virtH * screenAspect
            virtLeft = (srcW - virtW) * 0.5f
            virtTop = 0f
        } else {
            // Обои выше экрана — обрезаются сверху/снизу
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
     * Главная функция рендеринга Режима B.
     * Возвращает готовый ARGB_8888 Bitmap со скруглённой прозрачной маской, размытием,
     * линзовым искажением граней, хроматической аберрацией, шумом и световой кромкой.
     */
    fun renderExperimentalGlass(
        source: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        cornerRadiusPx: Float,
        settings: WidgetSettings,
        isDarkSystem: Boolean,
        widgetCols: Int = settings.layoutMode.cellsW,
        widgetRows: Int = settings.layoutMode.cellsH
    ): Bitmap {
        val outW = targetWidth.coerceIn(64, 720)
        val outH = targetHeight.coerceIn(64, 720)

        val screenRect = computeScreenWidgetRect(
            gridCols = settings.gridColumns,
            gridRows = settings.gridRows,
            widgetCols = widgetCols,
            widgetRows = widgetRows,
            centerX = settings.cropCenterX,
            centerY = settings.cropCenterY
        )

        // Запас вокруг рамки, чтобы при размытии и искажении граней не было чёрных краёв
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

        // 1. Кроп + ресайз до рабочего буфера
        val rawCrop = Bitmap.createBitmap(source, srcLeft, srcTop, srcCropW, srcCropH)
        val workBitmap = Bitmap.createScaledBitmap(rawCrop, workW, workH, true)
        if (rawCrop !== source && rawCrop !== workBitmap) rawCrop.recycle()

        val workPixels = IntArray(workW * workH)
        workBitmap.getPixels(workPixels, 0, workW, 0, 0, workW, workH)
        if (workBitmap !== source) workBitmap.recycle()

        // 2. Быстрый StackBlur (радиус адаптирован под разрешение буфера)
        val minOutSide = min(outW, outH).toFloat()
        val blurRadius = ((settings.blurRadius / 40f) * (minOutSide * 0.11f))
            .roundToInt()
            .coerceIn(1, 36)
        stackBlurInPlace(workPixels, workW, workH, blurRadius)

        // 3. Оптическая сборка каждого пикселя: SDF, линза граней, RGB-аберрация, шум, тинт, блики
        val outPixels = IntArray(outW * outH)
        val offsetX = (workW - outW) * 0.5f
        val offsetY = (workH - outH) * 0.5f
        val halfW = outW * 0.5f
        val halfH = outH * 0.5f
        val clampedRadius = cornerRadiusPx.coerceIn(4f, minOutSide * 0.48f)
        val boxHalfW = (halfW - clampedRadius).coerceAtLeast(0.5f)
        val boxHalfH = (halfH - clampedRadius).coerceAtLeast(0.5f)

        val lensBand = minOutSide * (0.09f + 0.17f * settings.lensDistortion)
        val maxLensShift = minOutSide * 0.11f * settings.lensDistortion
        val caMaxShift = minOutSide * 0.018f * settings.chromaticAberration

        val tintColor = settings.tintPreset.tintColorArgb(isDarkSystem)
        val tintR = Color.red(tintColor).toFloat()
        val tintG = Color.green(tintColor).toFloat()
        val tintB = Color.blue(tintColor).toFloat()
        val tintAlpha = settings.glassOpacity.coerceIn(0.04f, 0.88f)
        val invTintAlpha = 1f - tintAlpha

        val highlightActive = settings.highlightEnabled
        val rimStrength = if (highlightActive) settings.borderBrightness.coerceIn(0f, 1f) else 0f
        val rimWidthPx = max(1.4f, minOutSide * 0.011f)
        val noiseAmp = settings.noiseStrength.coerceIn(0f, 0.8f) * 24f

        val diagDenom = (outW + outH).toFloat().coerceAtLeast(1f)
        val darkInk = settings.tintPreset.usesDarkInk(isDarkSystem)

        for (y in 0 until outH) {
            val py = (y + 0.5f) - halfH
            val ay = abs(py)
            val dy = ay - boxHalfH
            val signY = if (py >= 0f) 1f else -1f
            val rowOffset = y * outW
            val wyBase = y + offsetY

            for (x in 0 until outW) {
                val px = (x + 0.5f) - halfW
                val ax = abs(px)
                val dx = ax - boxHalfW
                val signX = if (px >= 0f) 1f else -1f

                // Signed Distance Function (SDF) для скруглённого прямоугольника
                val qx = max(dx, 0f)
                val qy = max(dy, 0f)
                val outsideDist = hypot(qx, qy)
                val insideDist = min(max(dx, dy), 0f)
                val sdf = outsideDist + insideDist - clampedRadius

                // Антиалиасинг кромки угла
                if (sdf > 1.2f) {
                    outPixels[rowOffset + x] = Color.TRANSPARENT
                    continue
                }
                val edgeAlpha = ((0.6f - sdf) / 1.6f).coerceIn(0f, 1f)

                // Нормаль направленная наружу от центра к границе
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

                // Базовая координата выборки в размытом буфере
                val baseWx = x + offsetX
                val baseWy = wyBase

                var r: Float
                var g: Float
                var b: Float

                val distFromEdge = -sdf // 0 на границе, растёт к центру
                if (lensBand > 0.5f && distFromEdge < lensBand && (maxLensShift > 0.01f || caMaxShift > 0.01f)) {
                    // Кривая выпуклой стеклянной линзы на кромке (мениск)
                    val rimT = (1f - distFromEdge / lensBand).coerceIn(0f, 1f)
                    val curvedT = rimT * rimT * (0.35f + 0.65f * rimT)
                    val disp = curvedT * maxLensShift
                    val ca = curvedT * caMaxShift

                    // Смещаем выборку вдоль нормали (эффект преломления)
                    val rx = baseWx - nx * (disp + ca)
                    val ry = baseWy - ny * (disp + ca)
                    val gx = baseWx - nx * disp
                    val gy = baseWy - ny * disp
                    val bx = baseWx - nx * (disp - ca)
                    val by = baseWy - ny * (disp - ca)

                    r = sampleChannelBilinear(workPixels, workW, workH, rx, ry, 16)
                    g = sampleChannelBilinear(workPixels, workW, workH, gx, gy, 8)
                    b = sampleChannelBilinear(workPixels, workW, workH, bx, by, 0)

                    // Лёгкое внутреннее преломление света (каустический оттенок на самом крае)
                    if (highlightActive) {
                        val caustic = curvedT * curvedT * 0.14f * rimStrength
                        val diagBias = 1f - ((x + y) / diagDenom) * 0.55f
                        val boost = caustic * diagBias * 255f
                        r += boost * 0.92f
                        g += boost * 0.97f
                        b += boost * 1.05f
                    }
                } else {
                    val sx = baseWx.toInt().coerceIn(0, workW - 1)
                    val sy = baseWy.toInt().coerceIn(0, workH - 1)
                    val p = workPixels[sy * workW + sx]
                    r = ((p ushr 16) and 0xFF).toFloat()
                    g = ((p ushr 8) and 0xFF).toFloat()
                    b = (p and 0xFF).toFloat()
                }

                // Лёгкое повышение насыщенности, чтобы стекло не выглядело "грязным"
                val luma = 0.299f * r + 0.587f * g + 0.114f * b
                val sat = 1.14f
                r = luma + (r - luma) * sat
                g = luma + (g - luma) * sat
                b = luma + (b - luma) * sat

                // Детерминированный монохромный шум матового стекла
                if (noiseAmp > 0.2f) {
                    val hash = ((x * 374761393) xor (y * 668265263)) * 1274126177
                    val n = (((hash xor (hash ushr 13)) and 0xFF) / 127.5f) - 1f
                    val delta = n * noiseAmp
                    r += delta
                    g += delta
                    b += delta
                }

                // Наложение тинта стекла
                r = r * invTintAlpha + tintR * tintAlpha
                g = g * invTintAlpha + tintG * tintAlpha
                b = b * invTintAlpha + tintB * tintAlpha

                // Мягкий диагональный блик (specular sheen) сверху-слева
                if (highlightActive) {
                    val diag = 1f - ((x + y) / diagDenom)
                    val topSheen = (1f - y.toFloat() / outH.toFloat()).coerceIn(0f, 1f)
                    val sheen = (diag * diag * 0.10f + topSheen * topSheen * 0.07f) * rimStrength
                    val sheenAdd = (if (darkInk) 255f else 255f) * sheen
                    r += sheenAdd
                    g += sheenAdd
                    b += sheenAdd * 1.03f
                }

                // Тонкая направленная обводка-грань (ярче сверху-слева и слегка снизу-справа)
                if (rimStrength > 0.02f && distFromEdge < rimWidthPx * 2.1f) {
                    val rimMask = (1f - distFromEdge / (rimWidthPx * 2.1f)).coerceIn(0f, 1f)
                    // Скалярное произведение нормали с направлением света (-0.7, -0.7)
                    val lightDot = (-nx * 0.707f - ny * 0.707f)
                    val topLeftRim = max(0f, lightDot * 0.65f + 0.35f)
                    val backRim = max(0f, -lightDot) * 0.32f
                    val rimAlpha = (rimMask * rimMask * (topLeftRim * 0.85f + backRim) * rimStrength)
                        .coerceIn(0f, 0.92f)
                    val invRim = 1f - rimAlpha
                    // Лёгкий голубовато-белый оттенок грани
                    r = r * invRim + 245f * rimAlpha
                    g = g * invRim + 250f * rimAlpha
                    b = b * invRim + 255f * rimAlpha
                }

                val ri = r.toInt().coerceIn(0, 255)
                val gi = g.toInt().coerceIn(0, 255)
                val bi = b.toInt().coerceIn(0, 255)
                val ai = (edgeAlpha * 255f).toInt().coerceIn(0, 255)

                outPixels[rowOffset + x] = (ai shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }

        return Bitmap.createBitmap(outPixels, outW, outH, Bitmap.Config.ARGB_8888)
    }

    /**
     * Создаёт лёгкую уменьшенную копию Bitmap для безопасной прямой передачи
     * в RemoteViews через Binder IPC (защита от TransactionTooLargeException).
     */
    fun createBinderSafeCopy(source: Bitmap, maxPixels: Int = 115_000): Bitmap {
        val currentPixels = source.width * source.height
        if (currentPixels <= maxPixels) return source
        val scale = sqrt(maxPixels.toFloat() / currentPixels.toFloat())
        val newW = (source.width * scale).roundToInt().coerceAtLeast(32)
        val newH = (source.height * scale).roundToInt().coerceAtLeast(32)
        return Bitmap.createScaledBitmap(source, newW, newH, true)
    }

    /**
     * Сохраняет готовый PNG-фон во внутреннее хранилище и возвращает защищённый URI FileProvider.
     * Выдаёт временное разрешение на чтение текущему лаунчеру, чтобы RemoteViews.setImageViewUri
     * работал даже на строгих версиях Android 12–15 без лимита Binder 1 МБ.
     */
    fun savePlateAndGetUri(context: Context, appWidgetId: Int, bitmap: Bitmap): Uri? {
        return try {
            val cacheDir = File(context.filesDir, "widget_cache").apply { mkdirs() }
            // Сохраняем с уникальным именем (timestamp), чтобы лаунчер сбрасывал свой кэш картинки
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
            // Дополнительно выдаём право системному UI на случай превью в списке виджетов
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

    /**
     * Быстрый классический алгоритм StackBlur (Mario Klingemann), оптимизированный под Kotlin.
     * Работает полностью на CPU без RenderScript, не зависит от версии Android.
     */
    private fun stackBlurInPlace(pix: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1) return
        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var x: Int
        var y: Int
        var i: Int
        var p: Int
        var yp: Int
        var yi = 0
        var yw = 0
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (idx in dv.indices) {
            dv[idx] = idx / divsum
        }

        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = radius + 1
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int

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
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]
                    ginsum += sir[1]
                    binsum += sir[2]
                } else {
                    routsum += sir[0]
                    goutsum += sir[1]
                    boutsum += sir[2]
                }
                i++
            }
            stackpointer = radius

            x = 0
            while (x < w) {
                r[yi] = dv[rsum]
                g[yi] = dv[gsum]
                b[yi] = dv[bsum]

                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (y == 0) {
                    vmin[x] = min(x + radius + 1, wm)
                }
                p = pix[yw + vmin[x]]

                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]

                yi++
                x++
            }
            yw += w
            y++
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
                sir[0] = r[yi]
                sir[1] = g[yi]
                sir[2] = b[yi]
                rbs = r1 - abs(i)
                rsum += r[yi] * rbs
                gsum += g[yi] * rbs
                bsum += b[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]
                    ginsum += sir[1]
                    binsum += sir[2]
                } else {
                    routsum += sir[0]
                    goutsum += sir[1]
                    boutsum += sir[2]
                }
                if (i < hm) {
                    yp += w
                }
                i++
            }
            yi = x
            stackpointer = radius
            y = 0
            while (y < h) {
                pix[yi] = (-0x1000000 and pix[yi]) or
                    (dv[rsum] shl 16) or
                    (dv[gsum] shl 8) or
                    dv[bsum]

                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (x == 0) {
                    vmin[y] = min(y + r1, hm) * w
                }
                p = x + vmin[y]

                sir[0] = r[p]
                sir[1] = g[p]
                sir[2] = b[p]

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]

                yi += w
                y++
            }
            x++
        }
    }
}
