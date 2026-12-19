package com.example

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class MainUiState(
    val settings: WidgetSettings = WidgetSettings(),
    val backdrop: PreviewBackdrop = PreviewBackdrop.GRADIENT,
    val wallpaperPreviewBitmap: Bitmap? = null,
    val experimentalPreviewBitmap: Bitmap? = null,
    val isRenderingPreview: Boolean = false,
    val isSavingWallpaper: Boolean = false,
    val statusMessage: String? = null
) {
    val hasCustomWallpaper: Boolean get() = settings.wallpaperPath != null && wallpaperPreviewBitmap != null
    val isModeBFallingBack: Boolean
        get() = settings.glassMode == GlassMode.EXPERIMENTAL && settings.wallpaperPath == null
}

class WidgetViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = WidgetPrefs(application)
    private val _uiState = MutableStateFlow(MainUiState(settings = prefs.load()))
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private var previewRenderJob: Job? = null
    private var widgetPushJob: Job? = null

    init {
        val initial = prefs.load()
        val hasWall = initial.wallpaperPath != null
        _uiState.update {
            it.copy(
                settings = initial,
                backdrop = if (hasWall) PreviewBackdrop.CUSTOM_PHOTO else PreviewBackdrop.GRADIENT
            )
        }
        if (hasWall) {
            loadWallpaperPreviewAsync(initial)
        }
    }

    fun updateSettings(
        debounceWidgetPush: Boolean = true,
        transform: (WidgetSettings) -> WidgetSettings
    ) {
        val next = transform(_uiState.value.settings)
        prefs.save(next)
        _uiState.update { it.copy(settings = next) }
        schedulePreviewRender(next)
        scheduleWidgetUpdate(debounceMs = if (debounceWidgetPush) 180L else 20L)
    }

    fun setBackdrop(backdrop: PreviewBackdrop) {
        val current = _uiState.value
        val resolved = if (backdrop == PreviewBackdrop.CUSTOM_PHOTO && current.wallpaperPreviewBitmap == null) {
            PreviewBackdrop.GRADIENT
        } else {
            backdrop
        }
        _uiState.update { it.copy(backdrop = resolved) }
        schedulePreviewRender(current.settings, forcedBackdrop = resolved)
    }

    fun onWallpaperPicked(uri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingWallpaper = true, statusMessage = null) }
            val savedPath = withContext(Dispatchers.IO) {
                prefs.saveWallpaperFromUri(uri)
            }
            if (savedPath != null) {
                val bmp = withContext(Dispatchers.IO) {
                    prefs.loadWallpaperBitmap(maxDimension = 960)
                }
                val nextSettings = _uiState.value.settings.copy(
                    wallpaperPath = savedPath,
                    glassMode = GlassMode.EXPERIMENTAL
                )
                prefs.save(nextSettings)
                _uiState.update {
                    it.copy(
                        settings = nextSettings,
                        wallpaperPreviewBitmap = bmp,
                        backdrop = PreviewBackdrop.CUSTOM_PHOTO,
                        isSavingWallpaper = false,
                        statusMessage = "Обои загружены — перетащите рамку на нужное место"
                    )
                }
                schedulePreviewRender(nextSettings, forcedBackdrop = PreviewBackdrop.CUSTOM_PHOTO)
                scheduleWidgetUpdate(debounceMs = 60L)
            } else {
                _uiState.update {
                    it.copy(
                        isSavingWallpaper = false,
                        statusMessage = "Не удалось открыть изображение. Попробуйте другое фото"
                    )
                }
            }
        }
    }

    fun clearWallpaper() {
        prefs.clearWallpaper()
        val nextSettings = _uiState.value.settings.copy(wallpaperPath = null)
        prefs.save(nextSettings)
        _uiState.update {
            it.copy(
                settings = nextSettings,
                wallpaperPreviewBitmap = null,
                experimentalPreviewBitmap = null,
                backdrop = if (it.backdrop == PreviewBackdrop.CUSTOM_PHOTO) {
                    PreviewBackdrop.GRADIENT
                } else {
                    it.backdrop
                },
                statusMessage = "Фон удалён. Для Режима B активен безопасный откат на Режим A"
            )
        }
        scheduleWidgetUpdate(debounceMs = 40L)
    }

    fun applyAndRefreshNow() {
        val current = _uiState.value.settings
        prefs.save(current)
        GlassClockWidget.scheduleNextMinuteAlarm(getApplication())
        GlassClockWidget.triggerImmediateUpdate(getApplication())
        val msg = if (current.glassMode == GlassMode.EXPERIMENTAL && current.wallpaperPath == null) {
            "Виджет обновлён (откат на Режим A, т.к. фото не выбрано)"
        } else {
            "Настройки применены и виджет обновлён"
        }
        _uiState.update { it.copy(statusMessage = msg) }
    }

    fun consumeStatusMessage() {
        _uiState.update { it.copy(statusMessage = null) }
    }

    fun notifyStatus(message: String) {
        _uiState.update { it.copy(statusMessage = message) }
    }

    fun onSystemThemeChanged() {
        schedulePreviewRender(_uiState.value.settings)
        scheduleWidgetUpdate(debounceMs = 50L)
    }

    private fun loadWallpaperPreviewAsync(settings: WidgetSettings) {
        viewModelScope.launch {
            val bmp = withContext(Dispatchers.IO) {
                prefs.loadWallpaperBitmap(maxDimension = 960)
            }
            _uiState.update { it.copy(wallpaperPreviewBitmap = bmp) }
            schedulePreviewRender(settings, forcedBackdrop = PreviewBackdrop.CUSTOM_PHOTO)
        }
    }

    private fun scheduleWidgetUpdate(debounceMs: Long) {
        widgetPushJob?.cancel()
        widgetPushJob = viewModelScope.launch {
            delay(debounceMs)
            GlassClockWidget.triggerImmediateUpdate(getApplication())
        }
    }

    private fun schedulePreviewRender(
        settings: WidgetSettings,
        forcedBackdrop: PreviewBackdrop? = null
    ) {
        previewRenderJob?.cancel()
        if (settings.glassMode != GlassMode.EXPERIMENTAL) {
            _uiState.update { it.copy(isRenderingPreview = false) }
            return
        }

        val activeBackdrop = forcedBackdrop ?: _uiState.value.backdrop
        previewRenderJob = viewModelScope.launch {
            _uiState.update { it.copy(isRenderingPreview = true) }
            delay(36L) // Лёгкий дебаунс для плавности слайдеров на 60+ fps

            val app = getApplication<Application>()
            val isDark = WidgetPrefs.isSystemDark(app)
            val customSource = _uiState.value.wallpaperPreviewBitmap

            val rendered = withContext(Dispatchers.Default) {
                val sourceBitmap = when {
                    customSource != null -> customSource
                    activeBackdrop == PreviewBackdrop.CUSTOM_PHOTO -> null
                    else -> null
                } ?: return@withContext null

                val layout = settings.layoutMode
                val aspect = layout.aspectRatio
                val longSide = 360
                val w: Int
                val h: Int
                if (aspect >= 1f) {
                    w = longSide
                    h = (longSide / aspect).roundToInt().coerceAtLeast(96)
                } else {
                    h = longSide
                    w = (longSide * aspect).roundToInt().coerceAtLeast(96)
                }
                val approxDpW = layout.cellsW * 78f
                val cornerPx = (settings.cornerRadiusDp / approxDpW.coerceAtLeast(60f)) * w

                try {
                    GlassRenderer.renderExperimentalGlass(
                        source = sourceBitmap,
                        targetWidth = w,
                        targetHeight = h,
                        cornerRadiusPx = cornerPx,
                        settings = settings,
                        isDarkSystem = isDark,
                        widgetCols = layout.cellsW,
                        widgetRows = layout.cellsH
                    )
                } catch (_: Throwable) {
                    null
                }
            }

            _uiState.update {
                it.copy(
                    experimentalPreviewBitmap = rendered,
                    isRenderingPreview = false
                )
            }
        }
    }

    /**
     * Загружает встроенную текстуру превью только по запросу для удобства сравнения.
     */
    @Suppress("unused")
    private fun decodeDrawableRes(resId: Int): Bitmap? {
        return try {
            BitmapFactory.decodeResource(getApplication<Application>().resources, resId)
        } catch (_: Throwable) {
            null
        }
    }
}
