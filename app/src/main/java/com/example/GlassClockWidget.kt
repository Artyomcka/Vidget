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
import android.util.TypedValue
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
                set(Calendar.MILLISECOND, 120)
            }

            val pendingIntent = buildAlarmPendingIntent(context)
            try {
                val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    alarmManager.canScheduleExactAlarms()
                } else {
                    true
                }
                if (canExact) {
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

        private fun updateSingleWidgetBlocking(
            context: Context,
            manager: AppWidgetManager,
            appWidgetId: Int,
            options: Bundle?
        ) {
            val prefs = WidgetPrefs(context)
            val settings = prefs.load()
            val isDark = WidgetPrefs.isSystemDark(context)

            val resolvedLayout = resolveEffectiveLayout(settings, options)
            val layoutRes = layoutResourceFor(resolvedLayout)
            val views = RemoteViews(context.packageName, layoutRes)

            // Открытие настройщика по нажатию на виджет
            views.setOnClickPendingIntent(R.id.widget_root, buildOpenAppPendingIntent(context, appWidgetId))

            // Настройка типографики (TextClock поддерживает 12/24ч автоматически из системы)
            applyTypography(views, resolvedLayout, settings, isDark)

            // Попытка рендеринга Режима B; при отсутствии фото или любой ошибке — тихий откат на Режим A
            val modeBApplied = if (settings.glassMode == GlassMode.EXPERIMENTAL && prefs.hasValidWallpaper()) {
                tryApplyModeB(context, views, prefs, settings, isDark, appWidgetId, resolvedLayout, options)
            } else {
                false
            }

            if (!modeBApplied) {
                applyModeA(views, settings, isDark)
            }

            manager.updateAppWidget(appWidgetId, views)
        }

        private fun tryApplyModeB(
            context: Context,
            views: RemoteViews,
            prefs: WidgetPrefs,
            settings: WidgetSettings,
            isDark: Boolean,
            appWidgetId: Int,
            layoutMode: WidgetLayoutMode,
            options: Bundle?
        ): Boolean {
            return try {
                val source = prefs.loadWallpaperBitmap(maxDimension = 1280) ?: return false
                val density = context.resources.displayMetrics.density

                val minW = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0) ?: 0
                val minH = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                val aspect = if (minW > 40 && minH > 40) {
                    (minW.toFloat() / minH.toFloat()).coerceIn(0.40f, 4.0f)
                } else {
                    layoutMode.aspectRatio
                }

                // Ограничиваем размер рендера для скорости и предсказуемой памяти
                val longEdge = 460
                val targetW: Int
                val targetH: Int
                if (aspect >= 1f) {
                    targetW = longEdge
                    targetH = (longEdge / aspect).roundToInt().coerceAtLeast(110)
                } else {
                    targetH = longEdge
                    targetW = (longEdge * aspect).roundToInt().coerceAtLeast(110)
                }

                val approxDpWidth = if (minW > 40) minW.toFloat() else (layoutMode.cellsW * 78f)
                val cornerRadiusPx = (settings.cornerRadiusDp / approxDpWidth.coerceAtLeast(56f)) * targetW

                val rendered = GlassRenderer.renderExperimentalGlass(
                    source = source,
                    targetWidth = targetW,
                    targetHeight = targetH,
                    cornerRadiusPx = cornerRadiusPx,
                    settings = settings,
                    isDarkSystem = isDark,
                    widgetCols = layoutMode.cellsW,
                    widgetRows = layoutMode.cellsH
                )
                source.recycle()

                // Скрываем слои Режима A — в Режиме B всё уже встроено в оптический слой
                views.setViewVisibility(R.id.glass_layer_classic_base, View.GONE)
                views.setViewVisibility(R.id.glass_layer_classic_sheen, View.GONE)
                views.setViewVisibility(R.id.glass_layer_classic_border, View.GONE)
                views.setViewVisibility(R.id.glass_layer_experimental, View.VISIBLE)

                // Приоритет: FileProvider URI (без Binder-лимита 1 МБ)
                val uri = GlassRenderer.savePlateAndGetUri(context, appWidgetId, rendered)
                if (uri != null) {
                    views.setImageViewUri(R.id.glass_layer_experimental, uri)
                    rendered.recycle()
                    true
                } else {
                    // Резервный путь: компактный Bitmap в пределах лимита Binder
                    val safeCopy = GlassRenderer.createBinderSafeCopy(rendered, maxPixels = 105_000)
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

        /**
         * Режим A — стабильное многослойное стекло через стандартные RemoteViews XML-drawables:
         * 1. Основная полупрозрачная градиентная подложка (tint).
         * 2. Верхний диагональный блик (specular highlight).
         * 3. Тонкая внутренняя градиентная обводка-грань (ярче сверху-слева).
         */
        private fun applyModeA(
            views: RemoteViews,
            settings: WidgetSettings,
            isDark: Boolean
        ) {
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

            // Выбираем 1 из 3 радиусных наборов для плавного соответствия ползунку скругления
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

            val baseAlpha = (settings.glassOpacity.coerceIn(0.08f, 0.92f) * 255f).roundToInt().coerceIn(22, 240)
            val sheenAlpha = (settings.borderBrightness * 145f).roundToInt().coerceIn(10, 175)
            val borderAlpha = (settings.borderBrightness * 230f).roundToInt().coerceIn(20, 245)

            views.setInt(R.id.glass_layer_classic_base, "setImageAlpha", baseAlpha)
            views.setInt(R.id.glass_layer_classic_sheen, "setImageAlpha", sheenAlpha)
            views.setInt(R.id.glass_layer_classic_border, "setImageAlpha", borderAlpha)
        }

        private fun applyTypography(
            views: RemoteViews,
            layout: WidgetLayoutMode,
            settings: WidgetSettings,
            isDark: Boolean
        ) {
            val scale = settings.digitScale.coerceIn(0.65f, 1.40f)
            val textColor = settings.tintPreset.textColorArgb(isDark)
            val baseDateColor = settings.tintPreset.dateColorArgb(isDark)
            val dateAlpha = (settings.dateOpacity.coerceIn(0f, 1f) * 255f).roundToInt()
            val dateColor = Color.argb(
                dateAlpha,
                Color.red(baseDateColor),
                Color.green(baseDateColor),
                Color.blue(baseDateColor)
            )

            val (timeSp, dateSp) = when (layout) {
                WidgetLayoutMode.HORIZONTAL -> 44f to 12f
                WidgetLayoutMode.VERTICAL -> 56f to 13f
                WidgetLayoutMode.GRID_1X2 -> 42f to 11f
                WidgetLayoutMode.GRID_2X1 -> 40f to 11.5f
                WidgetLayoutMode.GRID_3X2 -> 64f to 13.5f
                WidgetLayoutMode.GRID_2X3 -> 68f to 14f
            }

            if (layout.isStacked) {
                views.setTextViewTextSize(R.id.clock_hours, TypedValue.COMPLEX_UNIT_SP, timeSp * scale)
                views.setTextViewTextSize(R.id.clock_minutes, TypedValue.COMPLEX_UNIT_SP, timeSp * scale)
                views.setTextColor(R.id.clock_hours, textColor)
                views.setTextColor(R.id.clock_minutes, textColor)
            } else {
                views.setTextViewTextSize(R.id.clock_time, TypedValue.COMPLEX_UNIT_SP, timeSp * scale)
                views.setTextColor(R.id.clock_time, textColor)
            }

            views.setTextViewTextSize(R.id.clock_date, TypedValue.COMPLEX_UNIT_SP, dateSp)
            views.setTextColor(R.id.clock_date, dateColor)
            views.setViewVisibility(
                R.id.clock_date,
                if (settings.dateOpacity <= 0.03f) View.GONE else View.VISIBLE
            )
        }

        private fun resolveEffectiveLayout(
            settings: WidgetSettings,
            options: Bundle?
        ): WidgetLayoutMode {
            if (!settings.autoAdaptLayoutOnResize || options == null) {
                return settings.layoutMode
            }
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            if (minW < 40 || minH < 40) return settings.layoutMode

            val ratio = minW.toFloat() / minH.toFloat()
            val selectedRatio = settings.layoutMode.aspectRatio
            // Если пользователь явно не сильно менял размер — уважаем выбранный им пресет
            if (abs(ratio - selectedRatio) < 0.55f) return settings.layoutMode

            return when {
                ratio >= 2.8f -> WidgetLayoutMode.HORIZONTAL
                ratio >= 1.75f -> WidgetLayoutMode.GRID_2X1
                ratio >= 1.25f -> WidgetLayoutMode.GRID_3X2
                ratio >= 0.85f -> WidgetLayoutMode.VERTICAL
                minW < 105 -> WidgetLayoutMode.GRID_1X2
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
