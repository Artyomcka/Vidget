package com.example

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.DashboardCustomize
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.components.GlassModeSelector
import com.example.ui.components.GlassSectionCard
import com.example.ui.components.GlassSliderRow
import com.example.ui.components.GlassSwitchRow
import com.example.ui.components.LayoutModeStrip
import com.example.ui.components.PlacementEditorCard
import com.example.ui.components.TintPresetGrid
import com.example.ui.components.WidgetPreviewCard
import com.example.ui.components.percentText
import com.example.ui.theme.LiquidClockTheme
import com.example.ui.theme.LocalGlassPalette
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {

    private val viewModel: WidgetViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            LiquidClockTheme {
                LiquidClockStudioScreen(viewModel = viewModel)
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        viewModel.onSystemThemeChanged()
    }
}

@Composable
private fun LiquidClockStudioScreen(viewModel: WidgetViewModel) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = uiState.settings
    val isDarkSystem = isSystemInDarkTheme()
    val palette = LocalGlassPalette.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Zero-permission Android Photo Picker
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.onWallpaperPicked(uri)
        }
    }

    LaunchedEffect(uiState.statusMessage) {
        val message = uiState.statusMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        viewModel.consumeStatusMessage()
    }

    // Проверка поддержки системного закрепления виджета на рабочий стол
    val canPinWidget = remember(context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = AppWidgetManager.getInstance(context)
            mgr.isRequestPinAppWidgetSupported
        } else {
            false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(palette.bgTop, palette.bgBottom)
                )
            )
    ) {
        // Мягкое фоновое световое пятно в эстетике жидкого стекла
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = if (palette.isDark) 0.16f else 0.13f),
                            Color.Transparent
                        ),
                        radius = 900f
                    )
                )
        )

        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(bottom = 84.dp)
                )
            },
            bottomBar = {
                BottomApplyBar(
                    canPinWidget = canPinWidget,
                    onApply = { viewModel.applyAndRefreshNow() },
                    onPinWidget = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            val mgr = AppWidgetManager.getInstance(context)
                            val provider = ComponentName(context, GlassClockWidget::class.java)
                            val requested = mgr.requestPinAppWidget(provider, null, null)
                            if (requested) {
                                viewModel.notifyStatus("Подтвердите добавление виджета на рабочий стол")
                            } else {
                                viewModel.notifyStatus("Добавьте Liquid Clock через меню виджетов лаунчера")
                            }
                        }
                    }
                )
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = innerPadding.calculateTopPadding()),
                contentAlignment = Alignment.TopCenter
            ) {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 620.dp),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 12.dp,
                        bottom = innerPadding.calculateBottomPadding() + 24.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Заголовок студии
                    item(key = "header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.app_name),
                                    style = MaterialTheme.typography.displaySmall,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = "Настройка стеклянных часов и оптики граней",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                border = BorderStroke(0.8.dp, palette.cardBorder)
                            ) {
                                Text(
                                    text = settings.glassMode.shortLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    // Живое превью с переключаемыми обоями
                    item(key = "preview") {
                        WidgetPreviewCard(
                            uiState = uiState,
                            isDarkSystem = isDarkSystem,
                            onSelectBackdrop = viewModel::setBackdrop
                        )
                    }

                    // Переключатель двух режимов стекла
                    item(key = "mode_selector") {
                        GlassSectionCard(
                            title = "Режим стекла",
                            subtitle = "Обе реализации работают параллельно",
                            icon = Icons.Rounded.AutoAwesome
                        ) {
                            GlassModeSelector(
                                selectedMode = settings.glassMode,
                                onSelect = { mode ->
                                    viewModel.updateSettings(debounceWidgetPush = false) {
                                        it.copy(glassMode = mode)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (uiState.isModeBFallingBack) {
                                    palette.warningBg
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.045f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = when {
                                        settings.glassMode == GlassMode.CLASSIC ->
                                            "Режим A: честный многослойный градиент, внутренняя световая грань и верхний блик средствами RemoteViews. Максимальная стабильность на любом лаунчере."
                                        uiState.isModeBFallingBack ->
                                            "Фото не выбрано — виджет автоматически использует Режим A без падений. Выберите обои ниже, чтобы включить размытие, линзу граней и аберрацию."
                                        else ->
                                            "Режим B: StackBlur, линзовое преломление (SDF), хроматическая аберрация R/B и шум матового стекла. Передаётся через FileProvider URI без лимита Binder."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (uiState.isModeBFallingBack) {
                                        palette.warningFg
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }

                    // Настройки Режима B + интерактивный редактор 1:1
                    item(key = "mode_b_controls") {
                        AnimatedVisibility(
                            visible = settings.glassMode == GlassMode.EXPERIMENTAL,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                GlassSectionCard(
                                    title = "Позиция на рабочем столе",
                                    subtitle = "Соотношение экрана 1:1 — тапните или перетащите рамку",
                                    icon = Icons.Rounded.BlurOn
                                ) {
                                    PlacementEditorCard(
                                        settings = settings,
                                        wallpaperBitmap = uiState.wallpaperPreviewBitmap,
                                        isSavingWallpaper = uiState.isSavingWallpaper,
                                        onPickWallpaper = {
                                            photoPickerLauncher.launch(
                                                PickVisualMediaRequest(
                                                    ActivityResultContracts.PickVisualMedia.ImageOnly
                                                )
                                            )
                                        },
                                        onClearWallpaper = { viewModel.clearWallpaper() },
                                        onPositionChanged = { cx, cy ->
                                            viewModel.updateSettings {
                                                it.copy(cropCenterX = cx, cropCenterY = cy)
                                            }
                                        },
                                        onGridChanged = { c, r ->
                                            viewModel.updateSettings {
                                                it.copy(gridColumns = c, gridRows = r)
                                            }
                                        }
                                    )
                                }

                                GlassSectionCard(
                                    title = "Оптика Режима B",
                                    subtitle = "Реальное размытие, линза граней и дисперсия",
                                    icon = Icons.Rounded.AutoAwesome
                                ) {
                                    GlassSliderRow(
                                        label = "Сила размытия (StackBlur)",
                                        valueText = "${settings.blurRadius.roundToInt()}",
                                        value = settings.blurRadius,
                                        valueRange = 4f..40f,
                                        onValueChange = { v ->
                                            viewModel.updateSettings { it.copy(blurRadius = v) }
                                        },
                                        testTag = "slider_blur_strength"
                                    )
                                    GlassSliderRow(
                                        label = "Искажение граней (Edge Lens)",
                                        valueText = percentText(settings.lensDistortion),
                                        value = settings.lensDistortion,
                                        valueRange = 0f..1f,
                                        onValueChange = { v ->
                                            viewModel.updateSettings { it.copy(lensDistortion = v) }
                                        },
                                        testTag = "slider_lens_distortion"
                                    )
                                    GlassSliderRow(
                                        label = "Хроматическая аберрация",
                                        valueText = percentText(settings.chromaticAberration),
                                        value = settings.chromaticAberration,
                                        valueRange = 0f..1f,
                                        onValueChange = { v ->
                                            viewModel.updateSettings { it.copy(chromaticAberration = v) }
                                        },
                                        testTag = "slider_chromatic_aberration"
                                    )
                                    GlassSliderRow(
                                        label = "Шум матового стекла",
                                        valueText = percentText(settings.noiseStrength),
                                        value = settings.noiseStrength,
                                        valueRange = 0f..0.80f,
                                        onValueChange = { v ->
                                            viewModel.updateSettings { it.copy(noiseStrength = v) }
                                        },
                                        testTag = "slider_noise_strength"
                                    )
                                }
                            }
                        }
                    }

                    // 6 компоновок часов
                    item(key = "layouts") {
                        GlassSectionCard(
                            title = "Компоновка часов",
                            subtitle = settings.layoutMode.description,
                            icon = Icons.Rounded.DashboardCustomize
                        ) {
                            LayoutModeStrip(
                                selectedLayout = settings.layoutMode,
                                onSelect = { layout ->
                                    viewModel.updateSettings(debounceWidgetPush = false) {
                                        it.copy(layoutMode = layout)
                                    }
                                }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            GlassSwitchRow(
                                label = "Автоподстройка при растягивании",
                                description = "Менять компоновку, если сильно изменить размер виджета на столе",
                                checked = settings.autoAdaptLayoutOnResize,
                                onCheckedChange = { enabled ->
                                    viewModel.updateSettings(debounceWidgetPush = false) {
                                        it.copy(autoAdaptLayoutOnResize = enabled)
                                    }
                                },
                                testTag = "switch_auto_adapt_layout"
                            )
                        }
                    }

                    // Оттенок стекла
                    item(key = "tint") {
                        GlassSectionCard(
                            title = "Оттенок стекла",
                            subtitle = "Пресеты адаптируются к светлым и тёмным обоям",
                            icon = Icons.Rounded.Palette
                        ) {
                            TintPresetGrid(
                                selectedPreset = settings.tintPreset,
                                isDarkSystem = isDarkSystem,
                                onSelect = { preset ->
                                    viewModel.updateSettings(debounceWidgetPush = false) {
                                        it.copy(tintPreset = preset)
                                    }
                                }
                            )
                        }
                    }

                    // Основные ползунки формы и типографики
                    item(key = "sliders") {
                        GlassSectionCard(
                            title = "Геометрия и типографика",
                            subtitle = "Настройки сохраняются мгновенно",
                            icon = Icons.Rounded.Tune
                        ) {
                            GlassSliderRow(
                                label = "Прозрачность стекла",
                                valueText = percentText(settings.glassOpacity),
                                value = settings.glassOpacity,
                                valueRange = 0.08f..0.88f,
                                onValueChange = { v ->
                                    viewModel.updateSettings { it.copy(glassOpacity = v) }
                                },
                                testTag = "slider_glass_opacity"
                            )
                            GlassSliderRow(
                                label = "Скругление углов",
                                valueText = "${settings.cornerRadiusDp.roundToInt()} dp",
                                value = settings.cornerRadiusDp,
                                valueRange = 8f..48f,
                                onValueChange = { v ->
                                    viewModel.updateSettings { it.copy(cornerRadiusDp = v) }
                                },
                                testTag = "slider_corner_radius"
                            )
                            GlassSliderRow(
                                label = "Размер цифр",
                                valueText = "${(settings.digitScale * 100f).roundToInt()}%",
                                value = settings.digitScale,
                                valueRange = 0.65f..1.40f,
                                onValueChange = { v ->
                                    viewModel.updateSettings { it.copy(digitScale = v) }
                                },
                                testTag = "slider_digit_scale"
                            )
                            GlassSliderRow(
                                label = "Прозрачность даты",
                                valueText = percentText(settings.dateOpacity),
                                value = settings.dateOpacity,
                                valueRange = 0f..1f,
                                onValueChange = { v ->
                                    viewModel.updateSettings { it.copy(dateOpacity = v) }
                                },
                                testTag = "slider_date_opacity"
                            )
                            GlassSwitchRow(
                                label = "Обводка и верхний блик",
                                description = "Объёмная грань стекла сверху-слева",
                                checked = settings.highlightEnabled,
                                onCheckedChange = { enabled ->
                                    viewModel.updateSettings(debounceWidgetPush = false) {
                                        it.copy(highlightEnabled = enabled)
                                    }
                                },
                                testTag = "switch_highlight"
                            )
                            AnimatedVisibility(visible = settings.highlightEnabled) {
                                GlassSliderRow(
                                    label = "Яркость обводки и блика",
                                    valueText = percentText(settings.borderBrightness),
                                    value = settings.borderBrightness,
                                    valueRange = 0.1f..1f,
                                    onValueChange = { v ->
                                        viewModel.updateSettings { it.copy(borderBrightness = v) }
                                    },
                                    testTag = "slider_border_brightness"
                                )
                            }
                        }
                    }

                    // Компактная подсказка про MiSans
                    item(key = "font_note") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = palette.cardFill.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, palette.subtleDivider),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Шрифт: подключён нео-гротеск с fallback из коробки. Чтобы заменить на оригинальный MiSans Heavy / Bold / Medium, положите файлы в res/font/ согласно инструкции в README.md.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BottomApplyBar(
    canPinWidget: Boolean,
    onApply: () -> Unit,
    onPinWidget: () -> Unit
) {
    val palette = LocalGlassPalette.current
    Surface(
        color = palette.cardFillStrong,
        border = BorderStroke(1.dp, palette.cardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onApply,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("apply_widget_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Применить / Обновить",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1
                    )
                }

                if (canPinWidget) {
                    OutlinedButton(
                        onClick = onPinWidget,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, palette.cardBorder),
                        modifier = Modifier
                            .heightIn(min = 52.dp)
                            .testTag("pin_widget_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddToHomeScreen,
                            contentDescription = stringResource(R.string.cd_pin_widget),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "На экран",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
