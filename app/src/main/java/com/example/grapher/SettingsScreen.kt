package com.example.grapher

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SettingsScreen(st: AppSettings, onBack: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val dynOk = Build.VERSION.SDK_INT >= 31
    val still = remember { mutableStateOf(1f) }
    val sample = remember { parseDisplay("sqrt(x^2+1)/(2x)") }

    Column(
        Modifier.fillMaxSize().background(cs.surface).windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            KeyButton("←", Modifier.size(48.dp), cs.surfaceContainerHigh, cs.onSurface, onClick = onBack)
            Spacer(Modifier.width(14.dp))
            Text("设置", style = MaterialTheme.typography.headlineMedium)
        }
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp).padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SettingGroup(st, "外观") {
                SettingLabel("主题模式")
                ChoiceRow(st, listOf("跟随系统", "浅色", "深色"), st.themeMode) { st.themeMode = it; st.save() }
                if (dynOk) {
                    SwitchRow("动态取色", "使用系统壁纸配色", st.dynamicColor) { st.dynamicColor = it; st.save() }
                }
                if (!(dynOk && st.dynamicColor)) {
                    SettingLabel("主题色")
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SeedColors.forEachIndexed { i, col ->
                            Box(
                                Modifier.size(44.dp).clip(CircleShape).background(col)
                                    .clickable { st.seed = i; st.save() },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (st.seed == i) Text("✓", color = Color.White, fontSize = 18.sp)
                            }
                        }
                    }
                }
            }

            SettingGroup(st, "形状与按键") {
                SliderRow("圆角大小", "%.1f×".format(st.corner), st.corner, 0.5f..1.6f) { st.corner = it; st.save() }
                SliderRow("按键高度", "%.0f dp".format(st.keyHeight), st.keyHeight, 40f..64f) { st.keyHeight = it; st.save() }
                SwitchRow("触感反馈", "按键时轻微震动", st.haptics) { st.haptics = it; st.save() }
            }

            SettingGroup(st, "公式输入") {
                SliderRow("公式字号", "%.0f sp".format(st.formulaSize), st.formulaSize, 16f..36f) { st.formulaSize = it; st.save() }
                SwitchRow("光标闪烁", null, st.cursorBlink) { st.cursorBlink = it; st.save() }
                SettingLabel("预览")
                Surface(shape = RoundedCornerShape(st.r(22f)), color = cs.surfaceContainerHighest) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.CenterStart) {
                        FormulaView(sample, null, st.formulaSize, cs.onSurface, cs.primary, false, still) {}
                    }
                }
            }

            SettingGroup(st, "图像") {
                SliderRow("曲线粗细", "%.1f dp".format(st.lineWidth), st.lineWidth, 1.5f..8f) { st.lineWidth = it; st.save() }
                SwitchRow("显示网格", null, st.showGrid) { st.showGrid = it; st.save() }
                SwitchRow("显示坐标刻度", null, st.showLabels) { st.showLabels = it; st.save() }
                SwitchRow("显示特殊点", "坐标轴交点、函数交点、分段分界点，点击可查看坐标", st.showPoints) { st.showPoints = it; st.save() }
                SettingLabel("曲线精度")
                ChoiceRow(st, listOf("精细", "标准", "流畅"), st.quality) { st.quality = it; st.save() }
            }

            SettingGroup(st, "分段函数用法") {
                Text(
                    "if(条件, 值1, 值2)\n" +
                        "piecewise(条件1, 值1, 条件2, 值2, …, 其他)\n" +
                        "比较符：> < ≥ ≤ ≠ ==，逻辑：且(&&)、或(||)\n" +
                        "在“分段”键盘页点 if / 分段，会生成带占位框的模板，再用逗号键增加行。",
                    color = cs.onSurfaceVariant,
                    fontSize = 14.sp,
                )
            }

            Surface(
                onClick = { st.reset() },
                shape = RoundedCornerShape(st.r(26f)),
                color = cs.errorContainer,
                contentColor = cs.onErrorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
                    Text("恢复默认设置", fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun SettingGroup(st: AppSettings, title: String, content: @Composable ColumnScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(shape = RoundedCornerShape(st.r(32f)), color = cs.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = cs.primary, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun SwitchRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (sub != null) {
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun SliderRow(
    title: String, shown: String, value: Float,
    range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth()) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(shown, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
        }
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun ChoiceRow(st: AppSettings, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, t ->
            Surface(
                onClick = { onSelect(i) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(st.r(20f)),
                color = if (i == selected) cs.primaryContainer else cs.surfaceContainerHighest,
                contentColor = if (i == selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
            ) {
                Box(Modifier.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                    Text(t, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}
