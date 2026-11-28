package com.example.grapher

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 个性化设置，自动保存到 SharedPreferences */
class AppSettings(ctx: Context) {
    private val sp = ctx.getSharedPreferences("grapher_settings", Context.MODE_PRIVATE)

    var themeMode by mutableIntStateOf(sp.getInt("themeMode", 0))        // 0 跟随系统 1 浅色 2 深色
    var dynamicColor by mutableStateOf(sp.getBoolean("dynamic", true))
    var seed by mutableIntStateOf(sp.getInt("seed", 0))
    var corner by mutableFloatStateOf(sp.getFloat("corner", 1f))          // 圆角倍率
    var keyHeight by mutableFloatStateOf(sp.getFloat("keyH", 48f))
    var haptics by mutableStateOf(sp.getBoolean("haptics", true))
    var formulaSize by mutableFloatStateOf(sp.getFloat("fsize", 24f))
    var cursorBlink by mutableStateOf(sp.getBoolean("blink", true))
    var lineWidth by mutableFloatStateOf(sp.getFloat("lw", 3f))
    var showGrid by mutableStateOf(sp.getBoolean("grid", true))
    var showLabels by mutableStateOf(sp.getBoolean("labels", true))
    var showPoints by mutableStateOf(sp.getBoolean("points", true))
    var quality by mutableIntStateOf(sp.getInt("quality", 1))            // 0 精细 1 标准 2 流畅

    /** 按圆角倍率缩放 */
    fun r(d: Float): Dp = (d * corner).dp

    fun save() {
        sp.edit()
            .putInt("themeMode", themeMode)
            .putBoolean("dynamic", dynamicColor)
            .putInt("seed", seed)
            .putFloat("corner", corner)
            .putFloat("keyH", keyHeight)
            .putBoolean("haptics", haptics)
            .putFloat("fsize", formulaSize)
            .putBoolean("blink", cursorBlink)
            .putFloat("lw", lineWidth)
            .putBoolean("grid", showGrid)
            .putBoolean("labels", showLabels)
            .putBoolean("points", showPoints)
            .putInt("quality", quality)
            .apply()
    }

    fun reset() {
        themeMode = 0; dynamicColor = true; seed = 0; corner = 1f; keyHeight = 48f
        haptics = true; formulaSize = 24f; cursorBlink = true; lineWidth = 3f
        showGrid = true; showLabels = true; showPoints = true; quality = 1
        save()
    }
}

val LocalAppSettings = staticCompositionLocalOf<AppSettings> { error("AppSettings not provided") }

val SeedColors: List<Color> = listOf(
    Color(0xFF5B8C2A), Color(0xFF1E88E5), Color(0xFF7E57C2), Color(0xFFD81B60),
    Color(0xFFE53935), Color(0xFFFB8C00), Color(0xFF00897B), Color(0xFF607D8B),
)

private fun hsv(h: Float, s: Float, v: Float): Color =
    Color(
        android.graphics.Color.HSVToColor(
            floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))
        )
    )

/** 由种子色生成一套简易配色（Android 12 以下或关闭动态取色时使用） */
fun seedScheme(seed: Color, dark: Boolean): ColorScheme {
    val a = FloatArray(3)
    android.graphics.Color.colorToHSV(seed.toArgb(), a)
    val h = a[0]
    val h3 = h + 60f
    return if (!dark) {
        lightColorScheme(
            primary = hsv(h, 0.78f, 0.52f), onPrimary = Color.White,
            primaryContainer = hsv(h, 0.20f, 1.0f), onPrimaryContainer = hsv(h, 0.85f, 0.22f),
            secondary = hsv(h, 0.35f, 0.48f), onSecondary = Color.White,
            secondaryContainer = hsv(h, 0.13f, 0.94f), onSecondaryContainer = hsv(h, 0.55f, 0.24f),
            tertiary = hsv(h3, 0.45f, 0.48f), onTertiary = Color.White,
            tertiaryContainer = hsv(h3, 0.18f, 0.96f), onTertiaryContainer = hsv(h3, 0.75f, 0.26f),
            background = hsv(h, 0.03f, 0.99f), onBackground = hsv(h, 0.12f, 0.11f),
            surface = hsv(h, 0.03f, 0.99f), onSurface = hsv(h, 0.12f, 0.11f),
            surfaceVariant = hsv(h, 0.08f, 0.90f), onSurfaceVariant = hsv(h, 0.12f, 0.33f),
            outline = hsv(h, 0.10f, 0.48f), outlineVariant = hsv(h, 0.08f, 0.80f),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = hsv(h, 0.04f, 0.97f),
            surfaceContainer = hsv(h, 0.05f, 0.95f),
            surfaceContainerHigh = hsv(h, 0.06f, 0.93f),
            surfaceContainerHighest = hsv(h, 0.07f, 0.91f),
        )
    } else {
        darkColorScheme(
            primary = hsv(h, 0.40f, 0.95f), onPrimary = hsv(h, 0.90f, 0.20f),
            primaryContainer = hsv(h, 0.75f, 0.35f), onPrimaryContainer = hsv(h, 0.20f, 1.0f),
            secondary = hsv(h, 0.25f, 0.85f), onSecondary = hsv(h, 0.60f, 0.20f),
            secondaryContainer = hsv(h, 0.35f, 0.30f), onSecondaryContainer = hsv(h, 0.15f, 0.95f),
            tertiary = hsv(h3, 0.35f, 0.90f), onTertiary = hsv(h3, 0.70f, 0.20f),
            tertiaryContainer = hsv(h3, 0.45f, 0.30f), onTertiaryContainer = hsv(h3, 0.15f, 0.96f),
            background = hsv(h, 0.10f, 0.09f), onBackground = hsv(h, 0.05f, 0.92f),
            surface = hsv(h, 0.10f, 0.09f), onSurface = hsv(h, 0.05f, 0.92f),
            surfaceVariant = hsv(h, 0.12f, 0.25f), onSurfaceVariant = hsv(h, 0.08f, 0.80f),
            outline = hsv(h, 0.08f, 0.60f), outlineVariant = hsv(h, 0.10f, 0.30f),
            surfaceContainerLowest = hsv(h, 0.10f, 0.06f),
            surfaceContainerLow = hsv(h, 0.10f, 0.11f),
            surfaceContainer = hsv(h, 0.10f, 0.13f),
            surfaceContainerHigh = hsv(h, 0.10f, 0.16f),
            surfaceContainerHighest = hsv(h, 0.10f, 0.19f),
        )
    }
}
