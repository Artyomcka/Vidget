package com.example

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

class GlassClockWidget : AppWidgetProvider() {

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_UPDATE_WIDGET,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_DATE_CHANGED,
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_USER_PRESENT,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED -> {
                scheduleNextMinuteAlarm(context)
                val manager = AppWidgetManager.getInstance(context)
                val component = ComponentName(context, GlassClockWidget::class.java)
                val ids = manager.getAppWidgetIds(component)
                if (ids.isNotEmpty()) {
                    val pending = goAsync()
                    scope.launch {
                        try {
                            updateAllWidgetsBlocking(context, manager, ids)
                        } finally {
                            pending.finish()
                        }
                    }
                }
            }
        }
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        scheduleNextMinuteAlarm(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        cancelMinuteAlarm(context)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        scheduleNextMinuteAlarm(context)
        val pending = goAsync()
        scope.launch {
            try {
                updateAllWidgetsBlocking(context, appWidgetManager, appWidgetIds)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pending = goAsync()
        scope.launch {
            try {
                updateSingleWidgetBlocking(context, appWidgetManager, appWidgetId, newOptions)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        val cacheDir = File(context.filesDir, "widget_cache")
        if (cacheDir.exists()) {
            appWidgetIds.forEach { id ->
                cacheDir.listFiles()?.forEach { file ->
                    if (file.name.startsWith("glass_bg_${id}_")) file.delete()
                }
            }
        }
    }

    companion object {
        const val ACTION_UPDATE_WIDGET = "com.example.liquidclock.ACTION_UPDATE_WIDGET"
        private const val REQUEST_ALARM_CODE = 10042
        private const val REQUEST_OPEN_APP_BASE = 20000

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        fun triggerImmediateUpdate(context: Context) {
            val intent = Intent(context, GlassClockWidget::class.java).apply {
                action = ACTION_UPDATE_WIDGET
            }
            context.sendBroadcast(intent)
        }

        fun canScheduleExactMinute(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                alarmManager?.canScheduleExactAlarms() ?: false
            } else {
                true
            }
        }

        fun scheduleNextMinuteAlarm(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, GlassClockWidget::class.java))
            if (ids.isEmpty()) {
                cancelMinuteAlarm(context)
                return
            }

            val cal = Calendar.getInstance().apply {
                timeInMillis = System.currentTimeMillis()
                add(Calendar.MINUTE, 1)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 80)
            }

            val pendingIntent = buildAlarmPendingIntent(context)
            try {
                if (canScheduleExactMinute(context)) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC,
                        cal.timeInMillis,
                        pendingIntent
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC,
                        cal.timeInMillis,
                        pendingIntent
                    )
                }
            } catch (_: SecurityException) {
                try {
                    alarmManager.setAndAllowWhileIdle(
                        AlarmManager.RTC,
                        cal.timeInMillis,
                        pendingIntent
                    )
                } catch (_: Exception) {
                }
            } catch (_: Exception) {
            }
        }

        private fun cancelMinuteAlarm(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
            alarmManager.cancel(buildAlarmPendingIntent(context))
        }

        private fun buildAlarmPendingIntent(context: Context): PendingIntent {
            val intent = Intent(context, GlassClockWidget::class.java).apply {
                action = ACTION_UPDATE_WIDGET
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, REQUEST_ALARM_CODE, intent, flags)
        }

        private fun buildOpenAppPendingIntent(context: Context, appWidgetId: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getActivity(context, REQUEST_OPEN_APP_BASE + appWidgetId, intent, flags)
        }

        private fun updateAllWidgetsBlocking(
            context: Context,
            manager: AppWidgetManager,
            appWidgetIds: IntArray
        ) {
            for (id in appWidgetIds) {
                val options = manager.getAppWidgetOptions(id)
                updateSingleWidgetBlocking(context, manager, id, options)
            }
        }

        private fun resolvePortraitDpSize(
            options: Bundle?,
            fallbackLayout: WidgetLayoutMode
        ): Pair<Float, Float> {
            if (options == null) {
                return (fallbackLayout.cellsW * 84f) to (fallbackLayout.cellsH * 88f)
            }
            // На Android 12+ (включая HyperOS) точные размеры лежат в OPTION_APPWIDGET_SIZES
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                val sizes = options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                if (!sizes.isNullOrEmpty()) {
                    // В портретной ориентации берём минимальную ширину / максимальную высоту или первый валидный размер
                    val best = sizes.firstOrNull { it.width >= 40f && it.height >= 40f }
                    if (best != null) {
                        return best.width to best.height
                    }
                }
            }
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).toFloat()
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).toFloat()
            val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0).toFloat()
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0).toFloat()

            val w = when {
                minW >= 40f -> minW
                maxW >= 40f -> maxW
                else -> fallbackLayout.cellsW * 84f
            }
            val h = when {
                maxH >= 40f && minH >= 40f -> (minH + maxH) * 0.5f
                maxH >= 40f -> maxH
                minH >= 40f -> minH
                else -> fallbackLayout.cellsH * 88f
            }
            return w to h
        }

        private fun updateSingleWidgetBlocking(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
            options: Bundle?
        ) {
            val prefs = WidgetPrefs(context)
            val settings = prefs.load()
            val isDark = WidgetPrefs.isSystemDark(context)

            val (widgetDpW, widgetDpH) = resolvePortraitDpSize(options, settings.layoutMode)
            val resolvedLayout = resolveEffectiveLayout(settings, widgetDpW, widgetDpH)
            val views = RemoteViews(context.packageName, layoutResourceFor(resolvedLayout))

            views.setOnClickPendingIntent(R.id.widget_root, buildOpenAppPendingIntent(context, appWidgetId))

            val hasWallpaper = prefs.hasValidWallpaper()
            val useModeB = settings.glassMode == GlassMode.EXPERIMENTAL && hasWallpaper

            // Основной путь: единый высокоточный рендер (многослойные Liquid Glass цифры + компактная подложка)
            val renderedFrameOk = if (settings.glassDigitsEnabled || useModeB) {
                tryApplyRenderedFrame(
                    context = context,
                    views = views,
                    prefs = prefs,
                    settings = settings,
                    isDark = isDark,
                    appWidgetId = appWidgetId,
                    layoutMode = resolvedLayout,
                    widgetDpW = widgetDpW,
                    widgetDpH = widgetDpH,
                    useModeB = useModeB,
                    renderDigits = settings.glassDigitsEnabled
                )
            } else {
                false
            }

            if (renderedFrameOk && settings.glassDigitsEnabled) {
                // Скрываем нативный TextClock, чтобы не дублировались плоские белые цифры
                views.setViewVisibility(R.id.clock_overlay_container, View.GONE)
            } else {
                // Фоллбэк (или если пользователь явно отключил Liquid Digits):
                // безопасные авто-масштабируемые TextClock без обрезаний
                views.setViewVisibility(R.id.clock_overlay_container, View.VISIBLE)
                applyFallbackTypography(views, settings, isDark)
                if (!renderedFrameOk) {
                    applyModeADrawables(views, settings, isDark)
                }
            }

            manager.updateAppWidget(appWidgetId, views)
        }

        private fun tryApplyRenderedFrame(
            context: Context,
            views: RemoteViews,
            prefs: WidgetPrefs,
            settings: WidgetSettings,
            isDark: Boolean,
            appWidgetId: Int,
            layoutMode: WidgetLayoutMode,
            widgetDpW: Float,
            widgetDpH: Float,
            useModeB: Boolean,
            renderDigits: Boolean
        ): Boolean {
            return try {
                val source = if (useModeB) prefs.loadWallpaperBitmap(maxDimension = 1280) else null
                val aspect = (widgetDpW / widgetDpH.coerceAtLeast(1f)).coerceIn(0.36f, 4.4f)

                val longEdge = 600
                val targetW: Int
                val targetH: Int
                if (aspect >= 1f) {
                    targetW = longEdge
                    targetH = (longEdge / aspect).roundToInt().coerceAtLeast(120)
                } else {
                    targetH = longEdge
                    targetW = (longEdge * aspect).roundToInt().coerceAtLeast(120)
                }

                val rendered = GlassRenderer.renderWidgetFrame(
                    context = context,
                    source = source,
                    targetWidth = targetW,
                    targetHeight = targetH,
                    settings = settings,
                    layoutMode = layoutMode,
                    isDarkSystem = isDark,
                    nowMillis = System.currentTimeMillis(),
                    renderDigits = renderDigits,
                    includeModeB = useModeB && source != null
                )
                source?.recycle()

                views.setViewVisibility(R.id.glass_layer_classic_base, View.GONE)
                views.setViewVisibility(R.id.glass_layer_classic_sheen, View.GONE)
                views.setViewVisibility(R.id.glass_layer_classic_border, View.GONE)
                views.setViewVisibility(R.id.glass_layer_experimental, View.VISIBLE)

                val uri = GlassRenderer.savePlateAndGetUri(context, appWidgetId, rendered)
                if (uri != null) {
                    views.setImageViewUri(R.id.glass_layer_experimental, uri)
                    rendered.recycle()
                    true
                } else {
                    val safeCopy = GlassRenderer.createBinderSafeCopy(rendered, maxPixels = 108_000)
                    views.setImageViewBitmap(R.id.glass_layer_experimental, safeCopy)
                    if (safeCopy !== rendered) rendered.recycle()
                    true
                }
            } catch (_: OutOfMemoryError) {
                false
            } catch (_: Exception) {
                false
            }
        }

        private fun applyModeADrawables(
            views: RemoteViews,
            settings: WidgetSettings,
            isDark: Boolean
        ) {
            if (settings.plateStyle == PlateStyle.NONE) {
                views.setViewVisibility(R.id.glass_layer_experimental, View.GONE)
                views.setViewVisibility(R.id.glass_layer_classic_base, View.GONE)
                views.setViewVisibility(R.id.glass_layer_classic_sheen, View.GONE)
                views.setViewVisibility(R.id.glass_layer_classic_border, View.GONE)
                return
            }

            views.setViewVisibility(R.id.glass_layer_experimental, View.GONE)
            views.setViewVisibility(R.id.glass_layer_classic_base, View.VISIBLE)
            views.setViewVisibility(
                R.id.glass_layer_classic_sheen,
                if (settings.highlightEnabled) View.VISIBLE else View.GONE
            )
            views.setViewVisibility(
                R.id.glass_layer_classic_border,
                if (settings.highlightEnabled) View.VISIBLE else View.GONE
            )

            val radiusTier = when {
                settings.cornerRadiusDp < 20f -> 0
                settings.cornerRadiusDp < 35f -> 1
                else -> 2
            }

            val baseDrawable = when (settings.tintPreset) {
                TintPreset.COOL_CLEAR -> when (radiusTier) {
                    0 -> R.drawable.glass_classic_cool_sm
                    1 -> R.drawable.glass_classic_cool_md
                    else -> R.drawable.glass_classic_cool_lg
                }
                TintPreset.WARM_MILKY -> when (radiusTier) {
                    0 -> R.drawable.glass_classic_warm_sm
                    1 -> R.drawable.glass_classic_warm_md
                    else -> R.drawable.glass_classic_warm_lg
                }
                TintPreset.DARK_SMOKED -> when (radiusTier) {
                    0 -> R.drawable.glass_classic_dark_sm
                    1 -> R.drawable.glass_classic_dark_md
                    else -> R.drawable.glass_classic_dark_lg
                }
                TintPreset.AUTO_SYSTEM -> if (isDark) {
                    when (radiusTier) {
                        0 -> R.drawable.glass_classic_dark_sm
                        1 -> R.drawable.glass_classic_dark_md
                        else -> R.drawable.glass_classic_dark_lg
                    }
                } else {
                    when (radiusTier) {
                        0 -> R.drawable.glass_classic_light_sm
                        1 -> R.drawable.glass_classic_light_md
                        else -> R.drawable.glass_classic_light_lg
                    }
                }
            }

            val sheenDrawable = when (radiusTier) {
                0 -> R.drawable.glass_sheen_sm
                1 -> R.drawable.glass_sheen_md
                else -> R.drawable.glass_sheen_lg
            }
            val borderDrawable = when (radiusTier) {
                0 -> R.drawable.glass_border_sm
                1 -> R.drawable.glass_border_md
                else -> R.drawable.glass_border_lg
            }

            views.setImageViewResource(R.id.glass_layer_classic_base, baseDrawable)
            views.setImageViewResource(R.id.glass_layer_classic_sheen, sheenDrawable)
            views.setImageViewResource(R.id.glass_layer_classic_border, borderDrawable)

            val baseAlpha = (settings.glassOpacity.coerceIn(0.06f, 0.90f) * 255f).roundToInt().coerceIn(18, 232)
            val sheenAlpha = (settings.borderBrightness * 145f).roundToInt().coerceIn(10, 175)
            val borderAlpha = (settings.borderBrightness * 230f).roundToInt().coerceIn(20, 245)

            views.setInt(R.id.glass_layer_classic_base, "setImageAlpha", baseAlpha)
            views.setInt(R.id.glass_layer_classic_sheen, "setImageAlpha", sheenAlpha)
            views.setInt(R.id.glass_layer_classic_border, "setImageAlpha", borderAlpha)
        }

        private fun applyFallbackTypography(
            views: RemoteViews,
            settings: WidgetSettings,
            isDark: Boolean
        ) {
            val baseText = settings.tintPreset.textColorArgb(isDark)
            val digitAlpha = (settings.digitOpacity.coerceIn(0.25f, 1f) * 255f).roundToInt()
            val textColor = Color.argb(
                digitAlpha,
                Color.red(baseText),
                Color.green(baseText),
                Color.blue(baseText)
            )
            val baseDate = settings.tintPreset.dateColorArgb(isDark)
            val dateAlpha = (settings.dateOpacity.coerceIn(0f, 1f) * 255f).roundToInt()
            val dateColor = Color.argb(
                dateAlpha,
                Color.red(baseDate),
                Color.green(baseDate),
                Color.blue(baseDate)
            )

            views.setTextColor(R.id.clock_date, dateColor)
            views.setViewVisibility(
                R.id.clock_date,
                if (settings.dateOpacity <= 0.03f) View.GONE else View.VISIBLE
            )
            try {
                views.setTextColor(R.id.clock_time, textColor)
            } catch (_: Exception) {
            }
            try {
                views.setTextColor(R.id.clock_hours, textColor)
                views.setTextColor(R.id.clock_minutes, textColor)
            } catch (_: Exception) {
            }
        }

        private fun resolveEffectiveLayout(
            settings: WidgetSettings,
            dpW: Float,
            dpH: Float
        ): WidgetLayoutMode {
            if (!settings.autoAdaptLayoutOnResize || dpW < 40f || dpH < 40f) {
                return settings.layoutMode
            }
            val ratio = dpW / dpH
            if (abs(ratio - settings.layoutMode.aspectRatio) < 0.45f) {
                return settings.layoutMode
            }
            return when {
                ratio >= 2.75f -> WidgetLayoutMode.HORIZONTAL
                ratio >= 1.75f -> WidgetLayoutMode.GRID_2X1
                ratio >= 1.25f -> WidgetLayoutMode.GRID_3X2
                ratio >= 0.85f -> WidgetLayoutMode.VERTICAL
                dpW < 115f -> WidgetLayoutMode.GRID_1X2
                else -> WidgetLayoutMode.GRID_2X3
            }
        }

        private fun layoutResourceFor(layout: WidgetLayoutMode): Int = when (layout) {
            WidgetLayoutMode.HORIZONTAL -> R.layout.widget_clock_horizontal
            WidgetLayoutMode.VERTICAL -> R.layout.widget_clock_vertical
            WidgetLayoutMode.GRID_1X2 -> R.layout.widget_clock_1x2
            WidgetLayoutMode.GRID_2X1 -> R.layout.widget_clock_2x1
            WidgetLayoutMode.GRID_3X2 -> R.layout.widget_clock_3x2
            WidgetLayoutMode.GRID_2X3 -> R.layout.widget_clock_2x3
        }
    }
}
