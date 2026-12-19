package com.example

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

enum class GlassMode(val label: String, val shortLabel: String) {
    CLASSIC("Классическое стекло", "Режим A"),
    EXPERIMENTAL("Максимальное стекло", "Режим B")
}

enum class PlateStyle(val label: String, val shortLabel: String) {
    FIT_COMPACT("По размеру цифр", "Компакт"),
    FULL("На весь блок", "Полный"),
    NONE("Без подложки", "Чистые")
}

enum class WidgetLayoutMode(
    val label: String,
    val shortLabel: String,
    val cellsW: Int,
    val cellsH: Int,
    val isStacked: Boolean,
    val description: String
) {
    HORIZONTAL("Горизонтальный", "Гориз.", 4, 1, false, "Время и дата в компактную линию"),
    VERTICAL("Вертикальный", "Верт.", 2, 2, true, "Крупные часы над минутами"),
    GRID_1X2("Узкий 1×2", "1×2", 1, 2, true, "Минимальная колонка для бокового края"),
    GRID_2X1("Пилюля 2×1", "2×1", 2, 1, false, "Компактный блок на две ячейки"),
    GRID_3X2("Карточка 3×2", "3×2", 3, 2, false, "Сбалансированный крупный формат"),
    GRID_2X3("Постер 2×3", "2×3", 2, 3, true, "Высокий акцентный блок с крупной датой");

    val aspectRatio: Float get() = cellsW.toFloat() / cellsH.toFloat()
}

enum class TintPreset(val label: String, val shortLabel: String) {
    COOL_CLEAR("Холодный прозрачный", "Холодный"),
    WARM_MILKY("Тёплый молочный", "Тёплый"),
    DARK_SMOKED("Тёмное дымчатое", "Дымчатый"),
    AUTO_SYSTEM("Авто под тему", "Авто");

    fun tintColorArgb(isDarkSystem: Boolean): Int = when (this) {
        COOL_CLEAR -> Color.rgb(218, 238, 255)
        WARM_MILKY -> Color.rgb(255, 245, 232)
        DARK_SMOKED -> Color.rgb(18, 26, 40)
        AUTO_SYSTEM -> if (isDarkSystem) Color.rgb(22, 32, 50) else Color.rgb(240, 246, 255)
    }

    fun textColorArgb(isDarkSystem: Boolean): Int = when (this) {
        COOL_CLEAR -> Color.rgb(245, 251, 255)
        WARM_MILKY -> Color.rgb(255, 250, 242)
        DARK_SMOKED -> Color.rgb(232, 240, 252)
        AUTO_SYSTEM -> if (isDarkSystem) Color.rgb(242, 247, 255) else Color.rgb(24, 34, 52)
    }

    fun dateColorArgb(isDarkSystem: Boolean): Int = when (this) {
        COOL_CLEAR -> Color.rgb(232, 245, 255)
        WARM_MILKY -> Color.rgb(255, 243, 224)
        DARK_SMOKED -> Color.rgb(212, 224, 242)
        AUTO_SYSTEM -> if (isDarkSystem) Color.rgb(212, 226, 246) else Color.rgb(40, 54, 74)
    }

    fun usesDarkInk(isDarkSystem: Boolean): Boolean =
        this == AUTO_SYSTEM && !isDarkSystem
}

enum class PreviewBackdrop(val label: String) {
    LIGHT("Светлые"),
    DARK("Тёмные"),
    GRADIENT("Градиент"),
    CUSTOM_PHOTO("Моё фото")
}

data class WidgetSettings(
    val glassMode: GlassMode = GlassMode.CLASSIC,
    val plateStyle: PlateStyle = PlateStyle.FIT_COMPACT,
    val glassDigitsEnabled: Boolean = true,
    val digitOpacity: Float = 0.50f,
    val layoutMode: WidgetLayoutMode = WidgetLayoutMode.GRID_3X2,
    val autoAdaptLayoutOnResize: Boolean = true,
    val glassOpacity: Float = 0.24f,
    val cornerRadiusDp: Float = 28f,
    val digitScale: Float = 1.0f,
    val dateOpacity: Float = 0.85f,
    val tintPreset: TintPreset = TintPreset.COOL_CLEAR,
    val highlightEnabled: Boolean = true,
    val borderBrightness: Float = 0.78f,
    val blurRadius: Float = 20f,
    val lensDistortion: Float = 0.62f,
    val chromaticAberration: Float = 0.52f,
    val noiseStrength: Float = 0.18f,
    val wallpaperPath: String? = null,
    val cropCenterX: Float = 0.50f,
    val cropCenterY: Float = 0.28f,
    val gridColumns: Int = 4,
    val gridRows: Int = 6,
    val screenAspectRatio: Float = 9f / 20f
)

class WidgetPrefs(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun load(): WidgetSettings {
        val detectedAspect = detectScreenAspectRatio(context)
        val savedPath = prefs.getString(KEY_WALLPAPER_PATH, null)
            ?.takeIf { File(it).exists() && File(it).length() > 0L }

        return WidgetSettings(
            glassMode = GlassMode.entries.getOrNull(prefs.getInt(KEY_GLASS_MODE, 0))
                ?: GlassMode.CLASSIC,
            plateStyle = PlateStyle.entries.getOrNull(
                prefs.getInt(KEY_PLATE_STYLE, PlateStyle.FIT_COMPACT.ordinal)
            ) ?: PlateStyle.FIT_COMPACT,
            glassDigitsEnabled = prefs.getBoolean(KEY_GLASS_DIGITS_ENABLED, true),
            digitOpacity = prefs.getFloat(KEY_DIGIT_OPACITY, 0.50f).coerceIn(0.18f, 0.96f),
            layoutMode = WidgetLayoutMode.entries.getOrNull(
                prefs.getInt(KEY_LAYOUT_MODE, WidgetLayoutMode.GRID_3X2.ordinal)
            ) ?: WidgetLayoutMode.GRID_3X2,
            autoAdaptLayoutOnResize = prefs.getBoolean(KEY_AUTO_ADAPT_LAYOUT, true),
            glassOpacity = prefs.getFloat(KEY_GLASS_OPACITY, 0.24f).coerceIn(0.04f, 0.88f),
            cornerRadiusDp = prefs.getFloat(KEY_CORNER_RADIUS_DP, 28f).coerceIn(8f, 48f),
            digitScale = prefs.getFloat(KEY_DIGIT_SCALE, 1.0f).coerceIn(0.65f, 1.35f),
            dateOpacity = prefs.getFloat(KEY_DATE_OPACITY, 0.85f).coerceIn(0.0f, 1.0f),
            tintPreset = TintPreset.entries.getOrNull(
                prefs.getInt(KEY_TINT_PRESET, TintPreset.COOL_CLEAR.ordinal)
            ) ?: TintPreset.COOL_CLEAR,
            highlightEnabled = prefs.getBoolean(KEY_HIGHLIGHT_ENABLED, true),
            borderBrightness = prefs.getFloat(KEY_BORDER_BRIGHTNESS, 0.78f).coerceIn(0.05f, 1.0f),
            blurRadius = prefs.getFloat(KEY_BLUR_RADIUS, 20f).coerceIn(4f, 40f),
            lensDistortion = prefs.getFloat(KEY_LENS_DISTORTION, 0.62f).coerceIn(0.0f, 1.0f),
            chromaticAberration = prefs.getFloat(KEY_CHROMATIC_ABERRATION, 0.52f).coerceIn(0.0f, 1.0f),
            noiseStrength = prefs.getFloat(KEY_NOISE_STRENGTH, 0.18f).coerceIn(0.0f, 0.80f),
            wallpaperPath = savedPath,
            cropCenterX = prefs.getFloat(KEY_CROP_CENTER_X, 0.50f).coerceIn(0.0f, 1.0f),
            cropCenterY = prefs.getFloat(KEY_CROP_CENTER_Y, 0.28f).coerceIn(0.0f, 1.0f),
            gridColumns = prefs.getInt(KEY_GRID_COLUMNS, 4).coerceIn(4, 5),
            gridRows = prefs.getInt(KEY_GRID_ROWS, 6).coerceIn(5, 7),
            screenAspectRatio = detectedAspect
        )
    }

    fun save(settings: WidgetSettings) {
        prefs.edit()
            .putInt(KEY_GLASS_MODE, settings.glassMode.ordinal)
            .putInt(KEY_PLATE_STYLE, settings.plateStyle.ordinal)
            .putBoolean(KEY_GLASS_DIGITS_ENABLED, settings.glassDigitsEnabled)
            .putFloat(KEY_DIGIT_OPACITY, settings.digitOpacity.coerceIn(0.18f, 0.96f))
            .putInt(KEY_LAYOUT_MODE, settings.layoutMode.ordinal)
            .putBoolean(KEY_AUTO_ADAPT_LAYOUT, settings.autoAdaptLayoutOnResize)
            .putFloat(KEY_GLASS_OPACITY, settings.glassOpacity.coerceIn(0.04f, 0.88f))
            .putFloat(KEY_CORNER_RADIUS_DP, settings.cornerRadiusDp.coerceIn(8f, 48f))
            .putFloat(KEY_DIGIT_SCALE, settings.digitScale.coerceIn(0.65f, 1.35f))
            .putFloat(KEY_DATE_OPACITY, settings.dateOpacity.coerceIn(0.0f, 1.0f))
            .putInt(KEY_TINT_PRESET, settings.tintPreset.ordinal)
            .putBoolean(KEY_HIGHLIGHT_ENABLED, settings.highlightEnabled)
            .putFloat(KEY_BORDER_BRIGHTNESS, settings.borderBrightness.coerceIn(0.05f, 1.0f))
            .putFloat(KEY_BLUR_RADIUS, settings.blurRadius.coerceIn(4f, 40f))
            .putFloat(KEY_LENS_DISTORTION, settings.lensDistortion.coerceIn(0.0f, 1.0f))
            .putFloat(KEY_CHROMATIC_ABERRATION, settings.chromaticAberration.coerceIn(0.0f, 1.0f))
            .putFloat(KEY_NOISE_STRENGTH, settings.noiseStrength.coerceIn(0.0f, 0.80f))
            .putString(KEY_WALLPAPER_PATH, settings.wallpaperPath)
            .putFloat(KEY_CROP_CENTER_X, settings.cropCenterX.coerceIn(0.0f, 1.0f))
            .putFloat(KEY_CROP_CENTER_Y, settings.cropCenterY.coerceIn(0.0f, 1.0f))
            .putInt(KEY_GRID_COLUMNS, settings.gridColumns.coerceIn(4, 5))
            .putInt(KEY_GRID_ROWS, settings.gridRows.coerceIn(5, 7))
            .apply()
    }

    fun saveWallpaperFromUri(uri: Uri): String? {
        return try {
            val resolver = context.contentResolver
            val orientation = resolver.openInputStream(uri)?.use { stream ->
                try {
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } catch (_: Exception) {
                    ExifInterface.ORIENTATION_NORMAL
                }
            } ?: ExifInterface.ORIENTATION_NORMAL

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val maxDimension = 1600
            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDimension) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val rotated = rotateBitmapIfNeeded(decoded, orientation)
            val finalBitmap = scaleDownIfNeeded(rotated, maxDimension)

            val outDir = File(context.filesDir, "wallpaper").apply { mkdirs() }
            val outFile = File(outDir, WALLPAPER_FILENAME)
            FileOutputStream(outFile).use { fos ->
                finalBitmap.compress(Bitmap.CompressFormat.JPEG, 92, fos)
            }

            if (finalBitmap !== rotated) finalBitmap.recycle()
            if (rotated !== decoded) rotated.recycle()
            decoded.recycle()

            val path = outFile.absolutePath
            prefs.edit().putString(KEY_WALLPAPER_PATH, path).apply()
            path
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    fun clearWallpaper() {
        try {
            val dir = File(context.filesDir, "wallpaper")
            File(dir, WALLPAPER_FILENAME).delete()
        } catch (_: Exception) {
        }
        prefs.edit().remove(KEY_WALLPAPER_PATH).apply()
    }

    fun loadWallpaperBitmap(maxDimension: Int = 1080): Bitmap? {
        val path = prefs.getString(KEY_WALLPAPER_PATH, null) ?: return null
        val file = File(path)
        if (!file.exists() || file.length() == 0L) return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDimension) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeFile(path, opts)
        } catch (_: Exception) {
            null
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    fun hasValidWallpaper(): Boolean {
        val path = prefs.getString(KEY_WALLPAPER_PATH, null) ?: return false
        val file = File(path)
        return file.exists() && file.length() > 0L
    }

    private fun rotateBitmapIfNeeded(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return src
        }
        return try {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        } catch (_: OutOfMemoryError) {
            src
        }
    }

    private fun scaleDownIfNeeded(src: Bitmap, maxDim: Int): Bitmap {
        val longest = max(src.width, src.height)
        if (longest <= maxDim) return src
        val ratio = maxDim.toFloat() / longest.toFloat()
        val newW = (src.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (src.height * ratio).roundToInt().coerceAtLeast(1)
        return try {
            Bitmap.createScaledBitmap(src, newW, newH, true)
        } catch (_: OutOfMemoryError) {
            src
        }
    }

    companion object {
        private const val PREFS_NAME = "liquid_clock_prefs"
        private const val WALLPAPER_FILENAME = "wallpaper_source.jpg"

        private const val KEY_GLASS_MODE = "glass_mode"
        private const val KEY_PLATE_STYLE = "plate_style"
        private const val KEY_GLASS_DIGITS_ENABLED = "glass_digits_enabled"
        private const val KEY_DIGIT_OPACITY = "digit_opacity"
        private const val KEY_LAYOUT_MODE = "layout_mode"
        private const val KEY_AUTO_ADAPT_LAYOUT = "auto_adapt_layout"
        private const val KEY_GLASS_OPACITY = "glass_opacity"
        private const val KEY_CORNER_RADIUS_DP = "corner_radius_dp"
        private const val KEY_DIGIT_SCALE = "digit_scale"
        private const val KEY_DATE_OPACITY = "date_opacity"
        private const val KEY_TINT_PRESET = "tint_preset"
        private const val KEY_HIGHLIGHT_ENABLED = "highlight_enabled"
        private const val KEY_BORDER_BRIGHTNESS = "border_brightness"
        private const val KEY_BLUR_RADIUS = "blur_radius"
        private const val KEY_LENS_DISTORTION = "lens_distortion"
        private const val KEY_CHROMATIC_ABERRATION = "chromatic_aberration"
        private const val KEY_NOISE_STRENGTH = "noise_strength"
        private const val KEY_WALLPAPER_PATH = "wallpaper_path"
        private const val KEY_CROP_CENTER_X = "crop_center_x"
        private const val KEY_CROP_CENTER_Y = "crop_center_y"
        private const val KEY_GRID_COLUMNS = "grid_columns"
        private const val KEY_GRID_ROWS = "grid_rows"

        fun isSystemDark(context: Context): Boolean {
            val mask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            return mask == Configuration.UI_MODE_NIGHT_YES
        }

        fun detectScreenAspectRatio(context: Context): Float {
            return try {
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
                if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val b = wm.maximumWindowMetrics.bounds
                    val w = minOf(b.width(), b.height()).coerceAtLeast(1)
                    val h = maxOf(b.width(), b.height()).coerceAtLeast(1)
                    (w.toFloat() / h.toFloat()).coerceIn(0.38f, 0.72f)
                } else {
                    val dm = context.resources.displayMetrics
                    val w = minOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
                    val h = maxOf(dm.widthPixels, dm.heightPixels).coerceAtLeast(1)
                    (w.toFloat() / h.toFloat()).coerceIn(0.38f, 0.72f)
                }
            } catch (_: Exception) {
                9f / 20f
            }
        }
    }
}
