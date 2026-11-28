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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

// ───────── 主题 ─────────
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
private val EMPTY_REST = Regex("^,*\\)")

class FnState(init: String, val color: Color) {
    var text by mutableStateOf(init)
    var cursor by mutableIntStateOf(init.length)
    var visible by mutableStateOf(true)
    var canUndo by mutableStateOf(false)
    var canRedo by mutableStateOf(false)
    val parsed by derivedStateOf { parseExpr(text) }

    private val undoStack = ArrayList<Pair<String, Int>>()
    private val redoStack = ArrayList<Pair<String, Int>>()

    private fun pos(): Int = cursor.coerceIn(0, text.length)

    private fun record() {
        undoStack.add(Pair(text, cursor))
        if (undoStack.size > 200) undoStack.removeAt(0)
        redoStack.clear()
        canUndo = true
        canRedo = false
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(Pair(text, cursor))
        val p = undoStack.removeAt(undoStack.size - 1)
        text = p.first
        cursor = p.second
        canUndo = undoStack.isNotEmpty()
        canRedo = true
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(Pair(text, cursor))
        val p = redoStack.removeAt(redoStack.size - 1)
        text = p.first
        cursor = p.second
        canUndo = true
        canRedo = redoStack.isNotEmpty()
    }

    fun insert(s: String, back: Int = 0) {
        record()
        val c = pos()
        text = text.substring(0, c) + s + text.substring(c)
        cursor = c + s.length - back
    }

    fun clear() {
        if (text.isEmpty()) return
        record()
        text = ""
        cursor = 0
    }

    fun typeOpen() = insert("()", 1)

    /** 在已自动补全的 ) 前输入 )：只越过它，不重复插入 */
    fun typeClose() {
        val c = pos()
        var depth = 0
        for (i in 0 until c) {
            if (text[i] == '(') depth++ else if (text[i] == ')' && depth > 0) depth--
        }
        if (c < text.length && text[c] == ')' && depth > 0) cursor = c + 1 else insert(")")
    }

    private fun hasMatchingOpen(closeIdx: Int): Boolean {
        var depth = 0
        for (i in closeIdx downTo 0) {
            if (text[i] == ')') depth++
            else if (text[i] == '(') {
                depth--
                if (depth == 0) return true
            }
        }
        return false
    }

    fun backspace() {
        val c = pos()
        if (c == 0) return
        // 光标在一个括号组（指数、分母、函数参数）之后：先“进入”它，再删除内容
        if (text[c - 1] == ')' && hasMatchingOpen(c - 1)) {
            cursor = c - 1
            return
        }
        record()
        val before = text.substring(0, c)
        val rest = EMPTY_REST.find(text.substring(c))
        val m = FN_TAIL.find(before)
        if (rest != null && m != null) {
            text = text.removeRange(c - m.value.length, c + rest.value.length)
            cursor = c - m.value.length
        } else if (rest != null && (before.endsWith("^(") || before.endsWith("/("))) {
            text = text.removeRange(c - 2, c + rest.value.length)
            cursor = c - 2
        } else if (rest != null && before.last() == '(') {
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

    /** 按公式显示结构移动光标：每按一次，光标在画面上移动一个位置 */
    fun move(dir: Int) {
        val root = parseDisplay(text)
        val s0 = findSlot(root, pos())
        var c = pos()
        while (true) {
            val n = c + dir
            if (n < 0 || n > text.length) return
            c = n
            val s = findSlot(root, c)
            if (s.seq !== s0.seq || s.pos != s0.pos) {
                cursor = slotIndex(s)
                return
            }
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
            FnState("x^(2)/(4)-2", Palette[1]),
            FnState("if(x>0,x,-x)", Palette[2]),
        )
    }
    var sel by remember { mutableIntStateOf(0) }
    var mode by remember { mutableIntStateOf(0) }          // 0 数学键盘 1 ABC 2 函数面板
    var panelOpen by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    val view = remember { ViewState() }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    val curIndex = sel.coerceIn(0, fns.lastIndex)
    val cur = fns[curIndex]
    val plots = fns.mapNotNull { f -> f.parsed.node?.takeIf { f.visible }?.let { it to f.color } }

    val addFn: () -> Unit = {
        if (fns.size < Palette.size) {
            val used = fns.map { it.color }
            fns.add(FnState("", Palette.firstOrNull { it !in used } ?: Palette[0]))
            sel = fns.lastIndex
        }
    }
    val onEnter: () -> Unit = {
        if (curIndex < fns.lastIndex) sel = curIndex + 1
        else if (cur.text.isNotBlank()) addFn()
    }

    BackHandler(enabled = showSettings) { showSettings = false }

    if (showSettings) {
        SettingsScreen(st) { showSettings = false }
    } else {
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val hp by animateDpAsState(if (panelOpen) 12.dp else 0.dp, label = "hp")
        val topPad by animateDpAsState(if (panelOpen) statusTop + 8.dp else 0.dp, label = "tp")
        val bp by animateDpAsState(if (panelOpen) 8.dp else 0.dp, label = "bp")
        val corner by animateDpAsState(if (panelOpen) st.r(44f) else 0.dp, label = "cr")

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
                        onAdd = { addFn(); scope.launch { drawerState.close() } },
                        onDelete = { i ->
                            if (fns.size > 1) {
                                fns.removeAt(i)
                                if (i < sel) sel -= 1
                                sel = sel.coerceIn(0, fns.lastIndex)
                            }
                        },
                        onToggleVisible = { i -> fns[i].visible = !fns[i].visible },
                        onSettings = { showSettings = true; scope.launch { drawerState.close() } },
                    )
                }
            },
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(cs.surface)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            ) {
                Surface(
                    Modifier.weight(1f).fillMaxWidth().padding(start = hp, end = hp, top = topPad, bottom = bp),
                    shape = RoundedCornerShape(corner),
                    color = cs.surfaceContainerLowest,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        GraphView(plots, view, st, Modifier.fillMaxSize())

                        SmallFloatingActionButton(
                            onClick = { scope.launch { drawerState.open() } },
                            modifier = Modifier.align(Alignment.TopStart)
                                .padding(start = 12.dp, top = if (panelOpen) 12.dp else statusTop + 8.dp),
                            shape = RoundedCornerShape(st.r(18f)),
                        ) { Icon(Icons.Rounded.Menu, contentDescription = "函数列表") }

                        if (!panelOpen) {
                            SmallFloatingActionButton(
                                onClick = { showSettings = true },
                                modifier = Modifier.align(Alignment.TopEnd)
                                    .padding(end = 12.dp, top = statusTop + 8.dp),
                                shape = RoundedCornerShape(st.r(18f)),
                            ) { Icon(Icons.Rounded.Settings, contentDescription = "设置") }
                        }

                        Column(
                            Modifier.align(Alignment.BottomEnd)
                                .padding(end = 14.dp, bottom = if (panelOpen) 14.dp else navBottom + 14.dp),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SmallFloatingActionButton(
                                onClick = { view.reset() },
                                shape = RoundedCornerShape(st.r(18f)),
                            ) { Icon(Icons.Rounded.Refresh, contentDescription = "重置视图") }
                            if (!panelOpen) {
                                FloatingActionButton(
                                    onClick = { panelOpen = true },
                                    shape = RoundedCornerShape(st.r(22f)),
                                ) {
                                    Row(
                                        Modifier.padding(horizontal = 18.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.Edit, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("编辑")
                                    }
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = panelOpen,
                    enter = expandVertically() + fadeIn(),
                    exit = shrinkVertically() + fadeOut(),
                ) {
                    EditorPanel(
                        cur = cur,
                        curIndex = curIndex,
                        canAdd = fns.size < Palette.size,
                        st = st,
                        mode = mode,
                        onMode = { mode = it },
                        onAdd = addFn,
                        onList = { scope.launch { drawerState.open() } },
                        onSettings = { showSettings = true },
                        onCollapse = { panelOpen = false },
                        onEnter = onEnter,
                    )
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
    onSettings: () -> Unit,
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
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = onSettings,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(st.r(20f)),
        ) {
            Icon(Icons.Rounded.Settings, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("设置")
        }
    }
}

// ───────── 编辑面板（工具栏 + 公式栏 + 键盘）─────────
@Composable
fun EditorPanel(
    cur: FnState,
    curIndex: Int,
    canAdd: Boolean,
    st: AppSettings,
    mode: Int,
    onMode: (Int) -> Unit,
    onAdd: () -> Unit,
    onList: () -> Unit,
    onSettings: () -> Unit,
    onCollapse: () -> Unit,
    onEnter: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = st.r(40f), topEnd = st.r(40f)),
        color = cs.surfaceContainer,
    ) {
        Column(
            Modifier.navigationBarsPadding().padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ToolChip(st, onAdd, canAdd) { Icon(Icons.Rounded.Add, contentDescription = "添加函数", modifier = Modifier.size(20.dp)) }
                ToolChip(st, { cur.undo() }, cur.canUndo) { Text("撤销", fontSize = 13.sp) }
                ToolChip(st, { cur.redo() }, cur.canRedo) { Text("重做", fontSize = 13.sp) }
                Spacer(Modifier.weight(1f))
                ToolChip(st, onList, true) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(cur.color))
                    Spacer(Modifier.width(6.dp))
                    Text("f${curIndex + 1}", fontSize = 13.sp)
                }
                ToolChip(st, onSettings, true) { Icon(Icons.Rounded.Settings, contentDescription = "设置", modifier = Modifier.size(20.dp)) }
                ToolChip(st, onCollapse, true) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "收起键盘", modifier = Modifier.size(22.dp)) }
            }
            ExpressionBar(cur, curIndex, st)
            KeyboardArea(mode, onMode, cur, st, onEnter)
        }
    }
}

@Composable
private fun ToolChip(st: AppSettings, onClick: () -> Unit, enabled: Boolean, content: @Composable RowScope.() -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(st.r(18f)),
        color = cs.surfaceContainerHigh,
        contentColor = if (enabled) cs.onSurface else cs.onSurface.copy(alpha = 0.38f),
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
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

    Surface(shape = RoundedCornerShape(st.r(28f)), color = cs.surfaceContainerHighest) {
        Column {
            Row(
                Modifier.padding(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 0.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "f${index + 1}(x) =",
                    color = cur.color,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
                Box(
                    Modifier.weight(1f).heightIn(min = 56.dp, max = 190.dp),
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
                if (cur.text.isNotEmpty()) {
                    KeyButton(
                        "✕", Modifier.size(36.dp), cs.surfaceContainerHigh, cs.onSurfaceVariant,
                        onClick = { cur.clear() },
                    )
                }
            }
            val err = cur.parsed.error
            Text(
                err ?: " ",
                color = if (err != null) cs.error else Color.Transparent,
                fontSize = 12.sp,
                maxLines = 1,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            )
        }
    }
}

// ───────── 键盘 ─────────
@Composable
fun KeyboardArea(mode: Int, onMode: (Int) -> Unit, fn: FnState, st: AppSettings, onEnter: () -> Unit) {
    when (mode) {
        1 -> AbcKeys(fn, st, onMode, onEnter)
        2 -> FuncPanel(fn, st) { onMode(0) }
        else -> MathKeys(fn, st, onMode, onEnter)
    }
}

@Composable
private fun RowScope.KeyW(
    label: String, kind: Int, h: Dp,
    weight: Float = 1f, repeat: Boolean = false, long: (() -> Unit)? = null,
    action: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (kind) {
        0 -> cs.surfaceContainerHighest to cs.onSurface
        1 -> cs.secondaryContainer to cs.onSecondaryContainer
        2 -> cs.primaryContainer to cs.onPrimaryContainer
        3 -> cs.tertiaryContainer to cs.onTertiaryContainer
        4 -> cs.errorContainer to cs.onErrorContainer
        5 -> cs.primary to cs.onPrimary
        else -> cs.surfaceContainerHigh to cs.onSurfaceVariant
    }
    KeyButton(
        label, Modifier.weight(weight).height(h), bg, fg,
        onLongClick = long, repeat = repeat, onClick = action,
    )
}

/** 参考图布局：左符号区 4 列 + 中数字区 4 列 + 右功能区 2 列 */
@Composable
private fun MathKeys(fn: FnState, st: AppSettings, onMode: (Int) -> Unit, onEnter: () -> Unit) {
    val h = st.keyHeight.dp
    val g = 5.dp
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(4f), verticalArrangement = Arrangement.spacedBy(g)) {
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("x", 3, h) { fn.insert("x") }
                KeyW("e", 3, h) { fn.insert("e") }
                KeyW("a²", 2, h) { fn.insert("^(2)") }
                KeyW("aⁿ", 2, h) { fn.insert("^()", 1) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("(", 1, h) { fn.typeOpen() }
                KeyW(")", 1, h) { fn.typeClose() }
                KeyW("<", 1, h) { fn.insert("<") }
                KeyW(">", 1, h) { fn.insert(">") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("|a|", 2, h) { fn.insert("abs()", 1) }
                KeyW(",", 1, h) { fn.insert(",") }
                KeyW("≤", 1, h) { fn.insert("<=") }
                KeyW("≥", 1, h) { fn.insert(">=") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("ABC", 6, h) { onMode(1) }
                KeyW("≠", 1, h) { fn.insert("!=") }
                KeyW("√", 2, h) { fn.insert("sqrt()", 1) }
                KeyW("π", 3, h) { fn.insert("π") }
            }
        }
        Column(Modifier.weight(4f), verticalArrangement = Arrangement.spacedBy(g)) {
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("7", 0, h) { fn.insert("7") }
                KeyW("8", 0, h) { fn.insert("8") }
                KeyW("9", 0, h) { fn.insert("9") }
                KeyW("÷", 1, h) { fn.insert("/()", 1) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("4", 0, h) { fn.insert("4") }
                KeyW("5", 0, h) { fn.insert("5") }
                KeyW("6", 0, h) { fn.insert("6") }
                KeyW("×", 1, h) { fn.insert("*") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("1", 0, h) { fn.insert("1") }
                KeyW("2", 0, h) { fn.insert("2") }
                KeyW("3", 0, h) { fn.insert("3") }
                KeyW("−", 1, h) { fn.insert("-") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("0", 0, h) { fn.insert("0") }
                KeyW(".", 0, h) { fn.insert(".") }
                KeyW("=", 1, h) { fn.insert("==") }
                KeyW("+", 1, h) { fn.insert("+") }
            }
        }
        Column(Modifier.weight(2f), verticalArrangement = Arrangement.spacedBy(g)) {
            Row { KeyW("功能", 2, h) { onMode(2) } }
            Row(horizontalArrangement = Arrangement.spacedBy(g)) {
                KeyW("◀", 6, h, repeat = true) { fn.move(-1) }
                KeyW("▶", 6, h, repeat = true) { fn.move(1) }
            }
            Row { KeyW("⌫", 4, h, repeat = true) { fn.backspace() } }
            Row { KeyW("↵", 5, h) { onEnter() } }
        }
    }
}

@Composable
private fun AbcKeys(fn: FnState, st: AppSettings, onMode: (Int) -> Unit, onEnter: () -> Unit) {
    val h = st.keyHeight.dp
    val g = 5.dp
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(g)) {
        Row(horizontalArrangement = Arrangement.spacedBy(g)) {
            "qwertyuiop".forEach { ch -> KeyW(ch.toString(), 0, h) { fn.insert(ch.toString()) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(g)) {
            Spacer(Modifier.weight(0.5f))
            "asdfghjkl".forEach { ch -> KeyW(ch.toString(), 0, h) { fn.insert(ch.toString()) } }
            Spacer(Modifier.weight(0.5f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(g)) {
            KeyW("123", 6, h, weight = 1.5f) { onMode(0) }
            "zxcvbnm".forEach { ch -> KeyW(ch.toString(), 0, h) { fn.insert(ch.toString()) } }
            KeyW("⌫", 4, h, weight = 1.5f, repeat = true) { fn.backspace() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(g)) {
            KeyW(",", 1, h, weight = 1.5f) { fn.insert(",") }
            KeyW("(", 1, h, weight = 1.5f) { fn.typeOpen() }
            KeyW(")", 1, h, weight = 1.5f) { fn.typeClose() }
            KeyW("◀", 6, h, weight = 1.5f, repeat = true) { fn.move(-1) }
            KeyW("▶", 6, h, weight = 1.5f, repeat = true) { fn.move(1) }
            KeyW("↵", 5, h, weight = 2.5f) { onEnter() }
        }
    }
}

private class FI(val label: String, val text: String, val back: Int)

@Composable
private fun FuncPanel(fn: FnState, st: AppSettings, onClose: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val hh = st.keyHeight.dp * 4 + 15.dp
    val groups = listOf(
        "三角函数" to listOf(
            FI("sin", "sin()", 1), FI("cos", "cos()", 1), FI("tan", "tan()", 1),
            FI("csc", "csc()", 1), FI("sec", "sec()", 1), FI("cot", "cot()", 1),
        ),
        "反三角函数" to listOf(
            FI("sin⁻¹", "asin()", 1), FI("cos⁻¹", "acos()", 1), FI("tan⁻¹", "atan()", 1),
        ),
        "双曲函数" to listOf(
            FI("sinh", "sinh()", 1), FI("cosh", "cosh()", 1), FI("tanh", "tanh()", 1),
        ),
        "指数、对数与根式" to listOf(
            FI("ln", "ln()", 1), FI("log", "log()", 1), FI("exp", "exp()", 1),
            FI("√", "sqrt()", 1), FI("cbrt", "cbrt()", 1),
        ),
        "绝对值与取整" to listOf(
            FI("abs", "abs()", 1), FI("floor", "floor()", 1), FI("ceil", "ceil()", 1), FI("sign", "sign()", 1),
        ),
        "分段与逻辑" to listOf(
            FI("if", "if(,,)", 3), FI("分段", "piecewise(,,)", 3), FI("，", ",", 0),
            FI("且", "&&", 0), FI("或", "||", 0), FI("≠", "!=", 0),
        ),
    )
    Surface(
        Modifier.fillMaxWidth().height(hh),
        shape = RoundedCornerShape(st.r(26f)),
        color = cs.surfaceContainerHigh,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "函数", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                )
                KeyButton(
                    "✕", Modifier.size(36.dp), cs.surfaceContainerHighest, cs.onSurface,
                    onClick = onClose,
                )
            }
            groups.forEach { (title, items) ->
                Text(title, color = cs.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                items.chunked(3).forEach { chunk ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        chunk.forEach { item ->
                            KeyW(item.label, 2, 42.dp) {
                                fn.insert(item.text, item.back)
                                onClose()
                            }
                        }
                        for (i in chunk.size until 3) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 按下时圆角收缩的弹性按键；repeat=true 时长按连续触发（退格、方向键） */
@Composable
fun KeyButton(
    label: String, modifier: Modifier, container: Color, content: Color,
    onLongClick: (() -> Unit)? = null, repeat: Boolean = false, onClick: () -> Unit,
) {
    val st = LocalAppSettings.current
    val hf = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val latest = rememberUpdatedState(onClick)
    val src = remember { MutableInteractionSource() }
    val pressedI by src.collectIsPressedAsState()
    var down by remember { mutableStateOf(false) }
    val pressed = if (repeat) down else pressedI
    val k = st.corner
    val r by animateDpAsState(
        if (pressed) (7 * k).dp else (20 * k).dp,
        spring(dampingRatio = 0.45f, stiffness = 500f), label = "corner",
    )
    val tapMod = if (repeat) {
        Modifier.pointerInput(Unit) {
            detectTapGestures(onPress = {
                down = true
                if (st.haptics) hf.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                latest.value()
                val job = scope.launch {
                    delay(380)
                    while (true) {
                        latest.value()
                        delay(65)
                    }
                }
                tryAwaitRelease()
                job.cancel()
                down = false
            })
        }
    } else {
        Modifier.combinedClickable(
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
        )
    }
    Box(
        modifier
            .clip(RoundedCornerShape(r.coerceAtLeast(0.dp)))
            .background(container)
            .then(tapMod),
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

private fun fmtC(v: Double): String {
    if (abs(v) < 1e-9) return "0"
    val a = abs(v)
    if (a >= 1e6 || a < 1e-4) return String.format("%.3e", v)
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
    val tipStyle1 = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, color = cs.inverseOnSurface)
    val tipStyle2 = TextStyle(fontSize = 11.sp, color = cs.inverseOnSurface.copy(alpha = 0.8f))

    val pts = remember { mutableStateOf<List<SpecialPoint>>(emptyList()) }
    val selPt = remember { mutableStateOf<SpecialPoint?>(null) }
    val sizeState = remember { mutableStateOf(IntSize.Zero) }

    // 视图停稳后在后台线程重新计算特殊点
    val nodesKey = plots.map { it.first }
    LaunchedEffect(nodesKey, st.showPoints) {
        selPt.value = null
        if (!st.showPoints) {
            pts.value = emptyList()
            return@LaunchedEffect
        }
        snapshotFlow { Triple(view.cx, view.cy, view.scale) to sizeState.value }
            .collectLatest { (v, sz) ->
                if (sz.width > 0) {
                    delay(150)
                    val s = v.third.toDouble() * dens
                    val half = sz.width / (2 * s)
                    val a = v.first - half * 1.1
                    val b = v.first + half * 1.1
                    val n = sz.width.coerceIn(300, 1400)
                    pts.value = withContext(Dispatchers.Default) { computeSpecialPoints(plots, a, b, n) }
                }
            }
    }

    Canvas(
        modifier
            .clipToBounds()
            .onSizeChanged { sizeState.value = it }
            .pointerInput(Unit) {
                detectTransformGestures { c, pan, zoom, _ ->
                    val w = size.width; val h = size.height
                    val s0 = view.scale * dens
                    val wx = view.cx + (c.x - w / 2) / s0
                    val wy = view.cy - (c.y - h / 2) / s0
                    val ns = (view.scale * zoom).coerceIn(0.01f, 1e7f)
                    val s1 = ns * dens
                    view.scale = ns
                    view.cx = wx - (c.x - w / 2) / s1 - pan.x / s1
                    view.cy = wy + (c.y - h / 2) / s1 + pan.y / s1
                }
            }
            .pointerInput(Unit) {
                detectTapGestures { off ->
                    if (!st.showPoints) {
                        selPt.value = null
                    } else {
                        val w = size.width; val h = size.height
                        val s = view.scale.toDouble() * dens
                        var best: SpecialPoint? = null
                        var bd = 28f * dens
                        for (p in pts.value) {
                            val px = (w / 2 + (p.x - view.cx) * s).toFloat()
                            val py = (h / 2 - (p.y - view.cy) * s).toFloat()
                            val d = hypot(px - off.x, py - off.y)
                            if (d < bd) { bd = d; best = p }
                        }
                        selPt.value = best
                    }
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
                        max(2f, min(px - t.size.width / 2f, w - t.size.width - 2f)),
                        max(2f, min(axisX + 4f, h - t.size.height - 2f)),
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
                        max(2f, min(axisY + 6f, w - t.size.width - 2f)),
                        max(2f, min(py - t.size.height / 2f, h - t.size.height - 2f)),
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
                val y = try { node.eval(x) } catch (_: Exception) { Double.NaN }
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

        // 特殊点
        if (st.showPoints) {
            val halo = cs.surfaceContainerLowest
            val rOut = 7.5.dp.toPx()
            val rIn = 5.dp.toPx()
            for (p in pts.value) {
                val px = sx(p.x); val py = sy(p.y)
                if (px < -20f || px > w + 20f || py < -20f || py > h + 20f) continue
                val crossOnly = (p.kinds and K_CROSS) != 0 &&
                    (p.kinds and (K_XAXIS or K_YAXIS or K_BOUND)) == 0
                val base = if (crossOnly) cs.onSurface else p.color
                drawCircle(halo, rOut, Offset(px, py))
                drawCircle(base, rIn, Offset(px, py))
                if (p.hollow) drawCircle(halo, rIn * 0.55f, Offset(px, py))
            }
            val sp = selPt.value
            if (sp != null) {
                val px = sx(sp.x); val py = sy(sp.y)
                drawCircle(cs.primary, 12.dp.toPx(), Offset(px, py), style = Stroke(2.dp.toPx()))
                val t1 = tm.measure("(" + fmtC(sp.x) + ", " + fmtC(sp.y) + ")", tipStyle1)
                val t2 = tm.measure(kindLabel(sp.kinds), tipStyle2)
                val padH = 12.dp.toPx(); val padV = 8.dp.toPx()
                val bw = max(t1.size.width, t2.size.width) + 2 * padH
                val bh = t1.size.height + t2.size.height + 2 * padV
                val bx = max(8f, min(px - bw / 2, w - bw - 8f))
                var by = py - 18.dp.toPx() - bh
                if (by < 8f) by = py + 18.dp.toPx()
                drawRoundRect(cs.inverseSurface, Offset(bx, by), Size(bw, bh), CornerRadius(14.dp.toPx()))
                drawText(t1, topLeft = Offset(bx + padH, by + padV))
                drawText(t2, topLeft = Offset(bx + padH, by + padV + t1.size.height))
            }
        }
    }
}
