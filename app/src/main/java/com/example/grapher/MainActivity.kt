@file:OptIn(ExperimentalFoundationApi::class)

package com.example.grapher

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import kotlin.math.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { GrapherTheme { GrapherApp() } }
    }
}

// ───────── 主题：Material 3 Expressive + 大圆角 ─────────
private val BigShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(18.dp),
    medium = RoundedCornerShape(26.dp),
    large = RoundedCornerShape(34.dp),
    extraLarge = RoundedCornerShape(44.dp),
)

@Composable
fun GrapherTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme, shapes = BigShapes, content = content)
}

// ───────── 状态 ─────────
private val Palette = listOf(
    Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFF43A047),
    Color(0xFFFB8C00), Color(0xFF8E24AA), Color(0xFF00ACC1),
    Color(0xFFEC407A), Color(0xFF5C6BC0),
)

class FnState(init: String, val color: Color) {
    var field by mutableStateOf(TextFieldValue(init, TextRange(init.length)))
    var visible by mutableStateOf(true)
    val parsed by derivedStateOf { parseExpr(field.text) }
}

class ViewState {
    var cx by mutableDoubleStateOf(0.0)
    var cy by mutableDoubleStateOf(0.0)
    var scale by mutableFloatStateOf(48f) // dp / 单位
    fun reset() { cx = 0.0; cy = 0.0; scale = 48f }
}

class AppSettings {
    var lineWidth by mutableFloatStateOf(3f)          // dp
    var showGrid by mutableStateOf(true)
    var showAxesLabels by mutableStateOf(true)
    var forceDark by mutableStateOf(false)
    var forceLight by mutableStateOf(false)
    var cursorBlink by mutableStateOf(true)
    var fontScale by mutableFloatStateOf(1f)
}

private fun TextFieldValue.insert(s: String): TextFieldValue {
    val a = selection.min; val b = selection.max
    return TextFieldValue(text.replaceRange(a, b, s), TextRange(a + s.length))
}
private val FN_TAIL = Regex("[a-z]+\\($")
private fun TextFieldValue.backspace(): TextFieldValue {
    if (!selection.collapsed) return insert("")
    val a = selection.start
    if (a == 0) return this
    val n = FN_TAIL.find(text.substring(0, a))?.value?.length ?: 1
    return TextFieldValue(text.removeRange(a - n, a), TextRange(a - n))
}
private fun TextFieldValue.move(d: Int) =
    TextFieldValue(text, TextRange((selection.start + d).coerceIn(0, text.length)))

// ───────── 主界面 ─────────
@Composable
fun GrapherApp() {
    val cs = MaterialTheme.colorScheme
    val settings = remember { AppSettings() }
    val fns = remember {
        mutableStateListOf(
            FnState("sin(x)", Palette[0]),
            FnState("x^2/4-2", Palette[1]),
            FnState("if(x>0,x,-x)", Palette[2])  // 示例分段
        )
    }
    var sel by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) } // 0=数字 1=函数
    var showSettings by remember { mutableStateOf(false) }
    val view = remember { ViewState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val cur = fns.getOrNull(sel.coerceIn(0, fns.lastIndex)) ?: return
    val plots = fns.mapNotNull { f -> f.parsed.node?.takeIf { f.visible }?.let { it to f.color } }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier.width(300.dp),
                drawerShape = RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
            ) {
                FunctionSidebar(
                    fns = fns,
                    selected = sel,
                    onSelect = { sel = it; scope.launch { drawerState.close() } },
                    onAdd = {
                        if (fns.size < Palette.size) {
                            val used = fns.map { it.color }
                            fns.add(FnState("", Palette.firstOrNull { it !in used } ?: Palette[0]))
                            sel = fns.lastIndex
                        }
                    },
                    onDelete = { i ->
                        if (fns.size > 1) {
                            fns.removeAt(i)
                            sel = sel.coerceIn(0, fns.lastIndex)
                        }
                    },
                    onToggleVisible = { i -> fns[i].visible = !fns[i].visible }
                )
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("函数绘图器", fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Rounded.Menu, contentDescription = "函数列表")
                        }
                    },
                    actions = {
                        IconButton(onClick = { showSettings = true }) {
                            Icon(Icons.Rounded.Settings, contentDescription = "设置")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = cs.surface,
                        titleContentColor = cs.onSurface
                    )
                )
            },
            containerColor = cs.surface
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            ) {
                // 图表面板
                Surface(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = cs.surfaceContainerLowest,
                ) {
                    Box {
                        GraphView(
                            plots = plots,
                            view = view,
                            settings = settings,
                            modifier = Modifier.fillMaxSize()
                        )
                        SmallFloatingActionButton(
                            onClick = { view.reset() },
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(14.dp),
                            shape = RoundedCornerShape(20.dp),
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "重置视图")
                        }
                    }
                }

                // 输入 + 键盘
                Surface(
                    Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp),
                    color = cs.surfaceContainer,
                ) {
                    Column(
                        Modifier
                            .navigationBarsPadding()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ExpressionBar(
                            cur = cur,
                            page = page,
                            sel = sel,
                            settings = settings,
                            onToggle = { page = 1 - page }
                        )
                        Keyboard(page = page, cur = cur)
                    }
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(
            settings = settings,
            onDismiss = { showSettings = false }
        )
    }
}

@Composable
fun FunctionSidebar(
    fns: List<FnState>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: (Int) -> Unit,
    onToggleVisible: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            "函数列表",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 12.dp)
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f)
        ) {
            itemsIndexed(fns) { i, f ->
                val selectedBg = if (i == selected) cs.primaryContainer else cs.surfaceContainerHigh
                val selectedFg = if (i == selected) cs.onPrimaryContainer else cs.onSurface
                Surface(
                    onClick = { onSelect(i) },
                    shape = RoundedCornerShape(18.dp),
                    color = selectedBg,
                    contentColor = selectedFg,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // 可见开关
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .clickable { onToggleVisible(i) },
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                Modifier
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .then(
                                        if (f.visible) Modifier.background(f.color)
                                        else Modifier.border(2.dp, f.color, CircleShape)
                                    )
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text("f${i + 1}", fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(
                                f.field.text.ifEmpty { "空" },
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = selectedFg.copy(alpha = 0.7f)
                            )
                        }
                        if (fns.size > 1) {
                            IconButton(
                                onClick = { onDelete(i) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = "删除",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        FilledTonalButton(
            onClick = onAdd,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            enabled = fns.size < Palette.size
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("添加函数")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "支持 if / piecewise 分段函数",
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
fun ExpressionBar(
    cur: FnState,
    page: Int,
    sel: Int,
    settings: AppSettings,
    onToggle: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val fr = remember { FocusRequester() }
    LaunchedEffect(sel) { runCatching { fr.requestFocus() } }

    // 自定义光标闪烁
    var cursorVisible by remember { mutableStateOf(true) }
    LaunchedEffect(settings.cursorBlink, cur.field.selection) {
        if (!settings.cursorBlink) {
            cursorVisible = true
            return@LaunchedEffect
        }
        while (true) {
            cursorVisible = true
            delay(530)
            cursorVisible = false
            delay(470)
        }
    }

    Surface(shape = RoundedCornerShape(28.dp), color = cs.surfaceContainerHighest) {
        Row(
            Modifier.padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            KeyButton(
                if (page == 0) "fx" else "123",
                Modifier.width(56.dp).height(48.dp),
                cs.primary,
                cs.onPrimary,
                onClick = onToggle
            )
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "y =",
                        color = cur.color,
                        fontWeight = FontWeight.Bold,
                        fontSize = (20 * settings.fontScale).sp
                    )
                    Spacer(Modifier.width(6.dp))
                    // 使用 BasicTextField 但配合自定义光标提示
                    Box(Modifier.weight(1f)) {
                        BasicTextField(
                            value = cur.field,
                            onValueChange = { cur.field = it },
                            readOnly = true,
                            singleLine = true,
                            textStyle = TextStyle(
                                color = cs.onSurface,
                                fontSize = (21 * settings.fontScale).sp,
                                fontFamily = FontFamily.Monospace, // 等宽更像公式编辑器
                                fontWeight = FontWeight.Medium
                            ),
                            cursorBrush = SolidColor(
                                if (cursorVisible) cs.primary else Color.Transparent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(fr),
                        )
                    }
                }
                // 错误提示
                val err = cur.parsed.error
                Text(
                    err ?: " ",
                    color = if (err != null) cs.error else Color.Transparent,
                    fontSize = 12.sp,
                    maxLines = 1
                )
            }
            KeyButton(
                "◀",
                Modifier.size(46.dp),
                cs.surfaceContainerHigh,
                cs.onSurface
            ) { cur.field = cur.field.move(-1) }
            Spacer(Modifier.width(4.dp))
            KeyButton(
                "▶",
                Modifier.size(46.dp),
                cs.surfaceContainerHigh,
                cs.onSurface
            ) { cur.field = cur.field.move(1) }
        }
    }
}

// ───────── 内置函数键盘 ─────────
private class K(val label: String, val kind: Int, val long: (() -> Unit)? = null, val action: () -> Unit)

@Composable
fun Keyboard(page: Int, cur: FnState) {
    val cs = MaterialTheme.colorScheme
    fun ins(s: String) { cur.field = cur.field.insert(s) }
    val d = { s: String -> K(s, 0) { ins(s) } }
    val o = { label: String, s: String -> K(label, 1) { ins(s) } }
    val f = { s: String -> K(s, 2) { ins("$s(") } }
    val c = { label: String, s: String -> K(label, 3) { ins(s) } }
    val del = K("⌫", 4, { cur.field = TextFieldValue("", TextRange(0)) }) {
        cur.field = cur.field.backspace()
    }

    val rows = if (page == 0) listOf(
        listOf(d("7"), d("8"), d("9"), o("÷", "/"), del),
        listOf(d("4"), d("5"), d("6"), o("×", "*"), o("(", "(")),
        listOf(d("1"), d("2"), d("3"), o("−", "-"), o(")", ")")),
        listOf(d("0"), d("."), c("x", "x"), o("+", "+"), o("^", "^")),
    ) else listOf(
        listOf(f("sin"), f("cos"), f("tan"), f("asin"), f("acos")),
        listOf(f("atan"), f("sinh"), f("cosh"), f("tanh"), f("ln")),
        listOf(f("log"), f("sqrt"), f("abs"), f("exp"), f("floor")),
        listOf(f("ceil"), f("if"), f("piecewise"), c("π", "π"), del),
        // 比较与逻辑辅助
        listOf(o(">", ">"), o("<", "<"), o("≥", ">="), o("≤", "<="), o("≠", "!=")),
    )
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                r.forEach { k ->
                    val (bg, fg) = when (k.kind) {
                        0 -> cs.surfaceContainerHighest to cs.onSurface
                        1 -> cs.secondaryContainer to cs.onSecondaryContainer
                        2 -> cs.primaryContainer to cs.onPrimaryContainer
                        3 -> cs.tertiaryContainer to cs.onTertiaryContainer
                        else -> cs.errorContainer to cs.onErrorContainer
                    }
                    KeyButton(
                        k.label,
                        Modifier.weight(1f).height(if (page == 1 && rows.size > 4) 48.dp else 52.dp),
                        bg, fg, k.long, k.action
                    )
                }
            }
        }
    }
}

/** 按下时圆角收缩的弹性按键（Expressive 形变手感） */
@Composable
fun KeyButton(
    label: String, modifier: Modifier, container: Color, content: Color,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val r by animateDpAsState(
        if (pressed) 10.dp else 24.dp,
        spring(dampingRatio = 0.45f, stiffness = 500f), label = "corner",
    )
    Box(
        modifier
            .clip(RoundedCornerShape(r.coerceAtLeast(0.dp)))
            .background(container)
            .combinedClickable(
                interactionSource = src,
                indication = ripple(),
                onLongClick = onLongClick,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = content,
            fontWeight = FontWeight.Medium,
            fontSize = if (label.length > 3) 13.sp else if (label.length > 2) 15.sp else 20.sp
        )
    }
}

// ───────── 设置页面 ─────────
@Composable
fun SettingsDialog(settings: AppSettings, onDismiss: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("个性化设置", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                // 线宽
                Text("曲线粗细: ${settings.lineWidth.toInt()} dp", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.lineWidth,
                    onValueChange = { settings.lineWidth = it },
                    valueRange = 1.5f..8f,
                    steps = 12
                )

                // 字体缩放
                Text("表达式字体: ${(settings.fontScale * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.fontScale,
                    onValueChange = { settings.fontScale = it },
                    valueRange = 0.8f..1.4f,
                    steps = 5
                )

                // 开关项
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("显示网格")
                    Switch(checked = settings.showGrid, onCheckedChange = { settings.showGrid = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("显示坐标标签")
                    Switch(checked = settings.showAxesLabels, onCheckedChange = { settings.showAxesLabels = it })
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("光标闪烁")
                    Switch(checked = settings.cursorBlink, onCheckedChange = { settings.cursorBlink = it })
                }

                HorizontalDivider()
                Text("分段函数示例", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "if(x>0, x, -x)\n" +
                    "piecewise(x>1, 2, x>-1, x, -2)\n" +
                    "支持 > < ≥ ≤ == != 以及 and / or",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        }
    )
}

// ───────── 绘图 ─────────
private fun fmt(v: Double): String {
    if (v == 0.0) return "0"
    val a = abs(v)
    if (a >= 1e6 || a < 1e-4) return String.format("%.1e", v)
    return String.format("%.4f", v).trimEnd('0').trimEnd('.')
}

@Composable
fun GraphView(
    plots: List<Pair<Node, Color>>,
    view: ViewState,
    settings: AppSettings,
    modifier: Modifier
) {
    val cs = MaterialTheme.colorScheme
    val tm = rememberTextMeasurer()
    val dens = LocalDensity.current.density
    val grid = cs.outlineVariant.copy(alpha = 0.55f)
    val axis = cs.onSurfaceVariant
    val labelStyle = TextStyle(fontSize = 11.sp, color = cs.onSurfaceVariant)

    Canvas(
        modifier
            .clipToBounds()
            .pointerInput(Unit) {
                detectTransformGestures { c, pan, zoom, _ ->
                    val w = size.width; val h = size.height
                    val s0 = view.scale * dens
                    val wx = view.cx + (c.x - w / 2) / s0
                    val wy = view.cy - (c.y - h / 2) / s0
                    val ns = (view.scale * zoom).coerceIn(3f, 4000f)
                    val s1 = ns * dens
                    view.scale = ns
                    view.cx = wx - (c.x - w / 2) / s1 - pan.x / s1
                    view.cy = wy + (c.y - h / 2) / s1 + pan.y / s1
                }
            }
    ) {
        val w = size.width; val h = size.height
        val s = (view.scale * dens).toDouble()
        val cx = view.cx; val cy = view.cy
        fun sx(x: Double) = (w / 2 + (x - cx) * s).toFloat()
        fun sy(y: Double) = (h / 2 - (y - cy) * s).toFloat()

        val raw = 72.0 * dens / s
        val mag = 10.0.pow(floor(log10(raw)))
        val n = raw / mag
        val step = mag * (if (n <= 1) 1 else if (n <= 2) 2 else if (n <= 5) 5 else 10)

        val x0 = cx - w / (2 * s); val x1 = cx + w / (2 * s)
        val y0 = cy - h / (2 * s); val y1 = cy + h / (2 * s)
        val axisX = sy(0.0).coerceIn(0f, h)
        val axisY = sx(0.0).coerceIn(0f, w)

        if (settings.showGrid) {
            for (k in ceil(x0 / step).toLong()..floor(x1 / step).toLong()) {
                val px = sx(k * step)
                drawLine(grid, Offset(px, 0f), Offset(px, h), 1f)
                if (settings.showAxesLabels && k != 0L) {
                    val t = tm.measure(fmt(k * step), labelStyle)
                    drawText(
                        t,
                        topLeft = Offset(
                            (px - t.size.width / 2f).coerceIn(2f, w - t.size.width - 2f),
                            (axisX + 4f).coerceIn(2f, h - t.size.height - 2f)
                        )
                    )
                }
            }
            for (k in ceil(y0 / step).toLong()..floor(y1 / step).toLong()) {
                val py = sy(k * step)
                drawLine(grid, Offset(0f, py), Offset(w, py), 1f)
                if (settings.showAxesLabels && k != 0L) {
                    val t = tm.measure(fmt(k * step), labelStyle)
                    drawText(
                        t,
                        topLeft = Offset(
                            (axisY + 6f).coerceIn(2f, w - t.size.width - 2f),
                            (py - t.size.height / 2f).coerceIn(2f, h - t.size.height - 2f)
                        )
                    )
                }
            }
        }

        // 坐标轴
        drawLine(axis, Offset(0f, axisX), Offset(w, axisX), 2.dp.toPx())
        drawLine(axis, Offset(axisY, 0f), Offset(axisY, h), 2.dp.toPx())

        val stroke = Stroke(
            width = settings.lineWidth.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round
        )
        plots.forEach { (node, color) ->
            val path = Path()
            var pen = false
            var prev = 0f
            var px = 0f
            while (px <= w + 1.5f) {
                val y = try {
                    node.eval(cx + (px - w / 2) / s)
                } catch (_: Exception) {
                    Double.NaN
                }
                if (y.isNaN() || y.isInfinite()) {
                    pen = false
                } else {
                    val py = sy(y).coerceIn(-50000f, 50000f)
                    if (pen && abs(py - prev) <= h * 1.5f) path.lineTo(px, py)
                    else path.moveTo(px, py)
                    pen = true
                    prev = py
                }
                px += 1.5f
            }
            drawPath(path, color, style = stroke)
        }
    }
}
