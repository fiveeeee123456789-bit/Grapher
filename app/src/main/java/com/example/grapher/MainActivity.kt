@file:OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)

package com.example.grapher

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.launch
import kotlin.math.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val st = AppSettings(applicationContext)
        setContent {
            CompositionLocalProvider(LocalAppSettings provides st) {
                GrapherTheme(st) { GrapherApp(st) }
            }
        }
    }
}

// ───────── 主题：可切换明暗 / 动态取色 / 自定义主题色 / 圆角倍率 ─────────
private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
fun GrapherTheme(st: AppSettings, content: @Composable () -> Unit) {
    val dark = when (st.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val ctx = LocalContext.current
    val scheme = if (st.dynamicColor && Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
    } else {
        seedScheme(SeedColors[st.seed.coerceIn(0, SeedColors.lastIndex)], dark)
    }
    val k = st.corner
    val shapes = Shapes(
        extraSmall = RoundedCornerShape((12 * k).dp),
        small = RoundedCornerShape((18 * k).dp),
        medium = RoundedCornerShape((26 * k).dp),
        large = RoundedCornerShape((34 * k).dp),
        extraLarge = RoundedCornerShape((44 * k).dp),
    )
    val view = LocalView.current
    SideEffect {
        val w = view.context.findActivity()?.window
        if (w != null) {
            val ic = WindowCompat.getInsetsController(w, view)
            ic.isAppearanceLightStatusBars = !dark
            ic.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = scheme, shapes = shapes, content = content)
}

// ───────── 状态 ─────────
private val Palette = listOf(
    Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFF43A047),
    Color(0xFFFB8C00), Color(0xFF8E24AA), Color(0xFF00ACC1),
    Color(0xFFEC407A), Color(0xFF5C6BC0),
)

private val FN_ALT = FUN_NAMES.joinToString("|")
private val FN_TAIL = Regex("(?:" + FN_ALT + ")\\($")
private val FN_AFTER = Regex("^(?:" + FN_ALT + ")\\(")
private val EMPTY_REST = Regex("^,*\\)")

class FnState(init: String, val color: Color) {
    var text by mutableStateOf(init)
    var cursor by mutableIntStateOf(init.length)
    var visible by mutableStateOf(true)
    val parsed by derivedStateOf { parseExpr(text) }

    private fun pos(): Int = cursor.coerceIn(0, text.length)

    fun insert(s: String, back: Int = 0) {
        val c = pos()
        text = text.substring(0, c) + s + text.substring(c)
        cursor = c + s.length - back
    }

    fun clear() {
        text = ""
        cursor = 0
    }

    fun typeOpen() = insert("()", 1)

    /** 在已自动补全的 ) 前输入 )，只移动光标 */
    fun typeClose() {
        val c = pos()
        var depth = 0
        for (i in 0 until c) {
            if (text[i] == '(') depth++ else if (text[i] == ')' && depth > 0) depth--
        }
        if (c < text.length && text[c] == ')' && depth > 0) cursor = c + 1 else insert(")")
    }

    fun backspace() {
        val c = pos()
        if (c == 0) return
        val before = text.substring(0, c)
        val m = FN_TAIL.find(before)
        val rest = EMPTY_REST.find(text.substring(c))
        if (m != null && rest != null) {
            text = text.removeRange(c - m.value.length, c + rest.value.length)
            cursor = c - m.value.length
        } else if (before.last() == '(' && rest != null) {
            text = text.removeRange(c - 1, c + rest.value.length)
            cursor = c - 1
        } else if (m != null) {
            text = text.removeRange(c - m.value.length, c)
            cursor = c - m.value.length
        } else {
            text = text.removeRange(c - 1, c)
            cursor = c - 1
        }
    }

    fun move(dir: Int) {
        val c = pos()
        if (dir < 0) {
            if (c == 0) return
            val m = FN_TAIL.find(text.substring(0, c))
            cursor = if (m != null) c - m.value.length else c - 1
        } else {
            if (c >= text.length) return
            val m = FN_AFTER.find(text.substring(c))
            cursor = if (m != null) c + m.value.length else c + 1
        }
    }
}

class ViewState {
    var cx by mutableDoubleStateOf(0.0)
    var cy by mutableDoubleStateOf(0.0)
    var scale by mutableFloatStateOf(48f)
    fun reset() { cx = 0.0; cy = 0.0; scale = 48f }
}

// ───────── 主界面 ─────────
@Composable
fun GrapherApp(st: AppSettings) {
    val cs = MaterialTheme.colorScheme
    val fns = remember {
        mutableStateListOf(
            FnState("sin(x)", Palette[0]),
            FnState("x^2/4-2", Palette[1]),
            FnState("if(x>0,x,-x)", Palette[2]),
        )
    }
    var sel by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    var showSettings by remember { mutableStateOf(false) }
    val view = remember { ViewState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val curIndex = sel.coerceIn(0, fns.lastIndex)
    val cur = fns[curIndex]
    val plots = fns.mapNotNull { f -> f.parsed.node?.takeIf { f.visible }?.let { it to f.color } }

    BackHandler(enabled = showSettings) { showSettings = false }

    if (showSettings) {
        SettingsScreen(st) { showSettings = false }
    } else {
        ModalNavigationDrawer(
            drawerState = drawerState,
            gesturesEnabled = drawerState.isOpen,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.width(320.dp),
                    drawerShape = RoundedCornerShape(topEnd = st.r(36f), bottomEnd = st.r(36f)),
                ) {
                    FunctionSidebar(
                        fns = fns,
                        selected = curIndex,
                        st = st,
                        onSelect = { sel = it; scope.launch { drawerState.close() } },
                        onAdd = {
                            if (fns.size < Palette.size) {
                                val used = fns.map { it.color }
                                fns.add(FnState("", Palette.firstOrNull { it !in used } ?: Palette[0]))
                                sel = fns.lastIndex
                                scope.launch { drawerState.close() }
                            }
                        },
                        onDelete = { i ->
                            if (fns.size > 1) {
                                fns.removeAt(i)
                                if (i < sel) sel -= 1
                                sel = sel.coerceIn(0, fns.lastIndex)
                            }
                        },
                        onToggleVisible = { i -> fns[i].visible = !fns[i].visible },
                    )
                }
            },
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
                            titleContentColor = cs.onSurface,
                        ),
                    )
                },
                containerColor = cs.surface,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
            ) { padding ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                ) {
                    Surface(
                        Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        shape = RoundedCornerShape(st.r(44f)),
                        color = cs.surfaceContainerLowest,
                    ) {
                        Box {
                            GraphView(plots, view, st, Modifier.fillMaxSize())
                            SmallFloatingActionButton(
                                onClick = { view.reset() },
                                modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
                                shape = RoundedCornerShape(st.r(20f)),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = "重置视图")
                            }
                        }
                    }

                    Surface(
                        Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(topStart = st.r(40f), topEnd = st.r(40f)),
                        color = cs.surfaceContainer,
                    ) {
                        Column(
                            Modifier.navigationBarsPadding().padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ExpressionBar(cur, curIndex, st)
                            PageTabs(page, st) { page = it }
                            Keyboard(page, cur, st)
                        }
                    }
                }
            }
        }
    }
}

// ───────── 侧边栏：函数列表 ─────────
@Composable
fun FunctionSidebar(
    fns: List<FnState>,
    selected: Int,
    st: AppSettings,
    onSelect: (Int) -> Unit,
    onAdd: () -> Unit,
    onDelete: (Int) -> Unit,
    onToggleVisible: (Int) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val still = remember { mutableStateOf(1f) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text(
            "函数列表",
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
        )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.weight(1f),
        ) {
            itemsIndexed(fns) { i, f ->
                val bg = if (i == selected) cs.primaryContainer else cs.surfaceContainerHigh
                val fg = if (i == selected) cs.onPrimaryContainer else cs.onSurface
                val root = remember(f.text) { parseDisplay(f.text) }
                Surface(
                    onClick = { onSelect(i) },
                    shape = RoundedCornerShape(st.r(22f)),
                    color = bg,
                    contentColor = fg,
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).clickable { onToggleVisible(i) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier.size(18.dp).clip(CircleShape).then(
                                    if (f.visible) Modifier.background(f.color)
                                    else Modifier.border(2.dp, f.color, CircleShape)
                                )
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f)) {
                            Text("f${i + 1}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp, color = f.color)
                            Box(Modifier.horizontalScroll(rememberScrollState())) {
                                if (f.text.isEmpty()) {
                                    Text("（空）", fontSize = 13.sp, color = fg.copy(alpha = 0.6f))
                                } else {
                                    FormulaView(root, null, 18f, fg, cs.primary, false, still) {}
                                }
                            }
                        }
                        if (fns.size > 1) {
                            IconButton(onClick = { onDelete(i) }, modifier = Modifier.size(36.dp)) {
                                Icon(Icons.Rounded.Close, contentDescription = "删除", modifier = Modifier.size(18.dp))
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
            shape = RoundedCornerShape(st.r(20f)),
            enabled = fns.size < Palette.size,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("添加函数")
        }
    }
}

// ───────── 公式输入栏（带光标的公式编辑器式显示）─────────
@Composable
fun ExpressionBar(cur: FnState, index: Int, st: AppSettings) {
    val cs = MaterialTheme.colorScheme
    val root = remember(cur.text) { parseDisplay(cur.text) }
    val pos = cur.cursor.coerceIn(0, cur.text.length)
    val slot = remember(root, pos) { findSlot(root, pos) }

    val anim = rememberInfiniteTransition(label = "blink").animateFloat(
        1f, 0.05f, infiniteRepeatable(tween(550), RepeatMode.Reverse), label = "alpha"
    )
    val still = remember { mutableStateOf(1f) }
    val blink: State<Float> = if (st.cursorBlink) anim else still

    val hs = rememberScrollState()
    val vs = rememberScrollState()
    LaunchedEffect(cur, cur.text, cur.cursor) {
        withFrameNanos { }
        if (cur.cursor >= cur.text.length) hs.scrollTo(hs.maxValue)
    }

    Surface(shape = RoundedCornerShape(st.r(30f)), color = cs.surfaceContainerHighest) {
        Column {
            Row(
                Modifier.padding(start = 14.dp, end = 8.dp, top = 8.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "f${index + 1}(x) =",
                    color = cur.color,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Box(
                    Modifier.weight(1f).heightIn(min = 64.dp, max = 190.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Box(
                        Modifier
                            .verticalScroll(vs)
                            .horizontalScroll(hs)
                            .padding(horizontal = 10.dp)
                            .pointerInput(cur) {
                                detectTapGestures { cur.cursor = cur.text.length }
                            }
                    ) {
                        if (cur.text.isEmpty()) {
                            Text(
                                "输入函数…",
                                color = cs.onSurfaceVariant.copy(alpha = 0.5f),
                                fontSize = st.formulaSize.sp,
                            )
                        }
                        FormulaView(
                            root, slot, st.formulaSize, cs.onSurface, cs.primary, true, blink,
                        ) { cur.cursor = it }
                    }
                }
                KeyButton("◀", Modifier.size(44.dp), cs.surfaceContainerHigh, cs.onSurface) { cur.move(-1) }
                Spacer(Modifier.width(4.dp))
                KeyButton("▶", Modifier.size(44.dp), cs.surfaceContainerHigh, cs.onSurface) { cur.move(1) }
            }
            val err = cur.parsed.error
            Text(
                err ?: " ",
                color = if (err != null) cs.error else Color.Transparent,
                fontSize = 12.sp,
                maxLines = 1,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            )
        }
    }
}

@Composable
fun PageTabs(page: Int, st: AppSettings, onPage: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("123", "f(x)", "分段").forEachIndexed { i, t ->
            Surface(
                onClick = { onPage(i) },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(st.r(20f)),
                color = if (page == i) cs.primary else cs.surfaceContainerHigh,
                contentColor = if (page == i) cs.onPrimary else cs.onSurfaceVariant,
            ) {
                Box(Modifier.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    Text(t, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

// ───────── 内置函数键盘 ─────────
private class K(val label: String, val kind: Int, val long: (() -> Unit)? = null, val action: () -> Unit)

@Composable
fun Keyboard(page: Int, cur: FnState, st: AppSettings) {
    val cs = MaterialTheme.colorScheme
    val d = { s: String -> K(s, 0, null) { cur.insert(s) } }
    val o = { label: String, s: String -> K(label, 1, null) { cur.insert(s) } }
    val f = { s: String -> K(s, 2, null) { cur.insert("$s()", 1) } }
    val c = { label: String, s: String -> K(label, 3, null) { cur.insert(s) } }
    val del = K("⌫", 4, { cur.clear() }) { cur.backspace() }
    val open = K("(", 1, null) { cur.typeOpen() }
    val close = K(")", 1, null) { cur.typeClose() }

    val rows: List<List<K>> = when (page) {
        0 -> listOf(
            listOf(d("7"), d("8"), d("9"), o("÷", "/"), del),
            listOf(d("4"), d("5"), d("6"), o("×", "*"), open),
            listOf(d("1"), d("2"), d("3"), o("−", "-"), close),
            listOf(d("0"), d("."), c("x", "x"), o("+", "+"), o("^", "^")),
        )
        1 -> listOf(
            listOf(f("sin"), f("cos"), f("tan"), f("asin"), f("acos")),
            listOf(f("atan"), f("sinh"), f("cosh"), f("tanh"), f("ln")),
            listOf(f("log"), f("sqrt"), f("abs"), f("exp"), f("floor")),
            listOf(f("ceil"), c("π", "π"), c("e", "e"), o("x²", "^2"), del),
        )
        else -> listOf(
            listOf(
                K("if", 2, null) { cur.insert("if(,,)", 3) },
                K("分段", 2, null) { cur.insert("piecewise(,,)", 3) },
                o(",", ","), open, close,
            ),
            listOf(o(">", ">"), o("<", "<"), o("≥", ">="), o("≤", "<="), o("≠", "!=")),
            listOf(o("且", "&&"), o("或", "||"), o("＝", "=="), o("a/b", "/"), o("^", "^")),
            listOf(c("x", "x"), c("π", "π"), f("abs"), f("sqrt"), del),
        )
    }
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
                        Modifier.weight(1f).height(st.keyHeight.dp),
                        bg, fg, k.long, k.action,
                    )
                }
            }
        }
    }
}

/** 按下时圆角收缩的弹性按键 */
@Composable
fun KeyButton(
    label: String, modifier: Modifier, container: Color, content: Color,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val st = LocalAppSettings.current
    val hf = LocalHapticFeedback.current
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val k = st.corner
    val r by animateDpAsState(
        if (pressed) (10 * k).dp else (27 * k).dp,
        spring(dampingRatio = 0.45f, stiffness = 500f), label = "corner",
    )
    Box(
        modifier
            .clip(RoundedCornerShape(r.coerceAtLeast(0.dp)))
            .background(container)
            .combinedClickable(
                interactionSource = src,
                indication = ripple(),
                onLongClick = if (onLongClick == null) null else {
                    {
                        if (st.haptics) hf.performHapticFeedback(HapticFeedbackType.LongPress)
                        onLongClick()
                    }
                },
                onClick = {
                    if (st.haptics) hf.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = content,
            fontWeight = FontWeight.Medium,
            fontSize = if (label.length > 3) 13.sp else if (label.length > 2) 15.sp else 20.sp,
        )
    }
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
    st: AppSettings,
    modifier: Modifier,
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

        for (k in ceil(x0 / step).toLong()..floor(x1 / step).toLong()) {
            val px = sx(k * step)
            if (st.showGrid) drawLine(grid, Offset(px, 0f), Offset(px, h), 1f)
            if (st.showLabels && k != 0L) {
                val t = tm.measure(fmt(k * step), labelStyle)
                drawText(
                    t,
                    topLeft = Offset(
                        (px - t.size.width / 2f).coerceIn(2f, w - t.size.width - 2f),
                        (axisX + 4f).coerceIn(2f, h - t.size.height - 2f),
                    ),
                )
            }
        }
        for (k in ceil(y0 / step).toLong()..floor(y1 / step).toLong()) {
            val py = sy(k * step)
            if (st.showGrid) drawLine(grid, Offset(0f, py), Offset(w, py), 1f)
            if (st.showLabels && k != 0L) {
                val t = tm.measure(fmt(k * step), labelStyle)
                drawText(
                    t,
                    topLeft = Offset(
                        (axisY + 6f).coerceIn(2f, w - t.size.width - 2f),
                        (py - t.size.height / 2f).coerceIn(2f, h - t.size.height - 2f),
                    ),
                )
            }
        }

        drawLine(axis, Offset(0f, axisX), Offset(w, axisX), 2.dp.toPx())
        drawLine(axis, Offset(axisY, 0f), Offset(axisY, h), 2.dp.toPx())

        val stroke = Stroke(
            width = st.lineWidth.dp.toPx(),
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        )
        val stepPx = when (st.quality) {
            0 -> 1f
            2 -> 3f
            else -> 1.5f
        }
        plots.forEach { (node, color) ->
            val path = Path()
            var pen = false
            var prev = 0f
            var pid = 0
            var px = 0f
            while (px <= w + stepPx) {
                val x = cx + (px - w / 2) / s
                val y = try {
                    node.eval(x)
                } catch (_: Exception) {
                    Double.NaN
                }
                if (y.isNaN() || y.isInfinite()) {
                    pen = false
                } else {
                    val id = try { node.pieceId(x) } catch (_: Exception) { 0 }
                    val py = sy(y).coerceIn(-50000f, 50000f)
                    if (pen && id == pid && abs(py - prev) <= h * 1.5f) path.lineTo(px, py)
                    else path.moveTo(px, py)
                    pen = true
                    prev = py
                    pid = id
                }
                px += stepPx
            }
            drawPath(path, color, style = stroke)
        }
    }
}
