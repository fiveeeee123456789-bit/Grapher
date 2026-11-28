@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalFoundationApi::class)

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    MaterialExpressiveTheme(
        colorScheme = scheme,
        motionScheme = MotionScheme.expressive(),
        shapes = BigShapes,
        content = content,
    )
}

// ───────── 状态 ─────────
private val Palette = listOf(
    Color(0xFFE53935), Color(0xFF1E88E5), Color(0xFF43A047),
    Color(0xFFFB8C00), Color(0xFF8E24AA), Color(0xFF00ACC1),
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
    val fns = remember { mutableStateListOf(FnState("sin(x)", Palette[0]), FnState("x^2/4-2", Palette[1])) }
    var sel by remember { mutableIntStateOf(0) }
    var page by remember { mutableIntStateOf(0) }
    val view = remember { ViewState() }
    val cur = fns[sel.coerceIn(0, fns.lastIndex)]
    val plots = fns.mapNotNull { f -> f.parsed.node?.takeIf { f.visible }?.let { it to f.color } }

    Column(
        Modifier.fillMaxSize().background(cs.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
    ) {
        Surface(
            Modifier.weight(1f).fillMaxWidth().padding(12.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = cs.surfaceContainerLowest,
        ) {
            Box {
                GraphView(plots, view, Modifier.fillMaxSize())
                SmallFloatingActionButton(
                    onClick = { view.reset() },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(14.dp),
                    shape = RoundedCornerShape(20.dp),
                ) { Icon(Icons.Rounded.Refresh, contentDescription = "重置视图") }
            }
        }

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            fns.forEachIndexed { i, f ->
                FnChip(i, f, i == sel, fns.size > 1, { sel = i }) {
                    fns.removeAt(i); sel = sel.coerceIn(0, fns.lastIndex)
                }
            }
            if (fns.size < Palette.size) {
                Surface(
                    onClick = {
                        val used = fns.map { it.color }
                        fns.add(FnState("", Palette.firstOrNull { it !in used } ?: Palette[0]))
                        sel = fns.lastIndex
                    },
                    shape = RoundedCornerShape(20.dp), color = cs.secondaryContainer,
                ) { Text("＋", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = cs.onSecondaryContainer) }
            }
        }
        Spacer(Modifier.height(10.dp))

        Surface(
            Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 44.dp, topEnd = 44.dp),
            color = cs.surfaceContainer,
        ) {
            Column(
                Modifier.navigationBarsPadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ExpressionBar(cur, page, sel) { page = 1 - page }
                Keyboard(page, cur)
            }
        }
    }
}

@Composable
fun FnChip(index: Int, fn: FnState, selected: Boolean, canDelete: Boolean, onSelect: () -> Unit, onDelete: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onSelect,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
        contentColor = if (selected) cs.onPrimaryContainer else cs.onSurface,
    ) {
        Row(
            Modifier.padding(start = 8.dp, end = if (selected && canDelete) 4.dp else 16.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(28.dp).clip(CircleShape).clickable { fn.visible = !fn.visible }, Alignment.Center) {
                Box(
                    Modifier.size(16.dp).clip(CircleShape).then(
                        if (fn.visible) Modifier.background(fn.color) else Modifier.border(2.dp, fn.color, CircleShape)
                    )
                )
            }
            Spacer(Modifier.width(6.dp))
            Text("f${index + 1}", style = MaterialTheme.typography.labelLarge)
            if (selected && canDelete) {
                Box(Modifier.size(28.dp).clip(CircleShape).clickable(onClick = onDelete), Alignment.Center) {
                    Text("✕", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
fun ExpressionBar(cur: FnState, page: Int, sel: Int, onToggle: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val fr = remember { FocusRequester() }
    LaunchedEffect(sel) { runCatching { fr.requestFocus() } }
    Surface(shape = RoundedCornerShape(30.dp), color = cs.surfaceContainerHighest) {
        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            KeyButton(if (page == 0) "fx" else "123", Modifier.width(56.dp).height(48.dp), cs.primary, cs.onPrimary, onClick = onToggle)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("y =", color = cur.color, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Spacer(Modifier.width(8.dp))
                    BasicTextField(
                        value = cur.field,
                        onValueChange = { cur.field = it },
                        readOnly = true, singleLine = true,
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 22.sp),
                        cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.weight(1f).focusRequester(fr),
                    )
                }
                Text(cur.parsed.error ?: " ", color = cs.error, fontSize = 12.sp, maxLines = 1)
            }
            KeyButton("◀", Modifier.size(48.dp), cs.surfaceContainerHigh, cs.onSurface) { cur.field = cur.field.move(-1) }
            Spacer(Modifier.width(4.dp))
            KeyButton("▶", Modifier.size(48.dp), cs.surfaceContainerHigh, cs.onSurface) { cur.field = cur.field.move(1) }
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
    val del = K("⌫", 4, { cur.field = TextFieldValue("", TextRange(0)) }) { cur.field = cur.field.backspace() }

    val rows = if (page == 0) listOf(
        listOf(d("7"), d("8"), d("9"), o("÷", "/"), del),
        listOf(d("4"), d("5"), d("6"), o("×", "*"), o("(", "(")),
        listOf(d("1"), d("2"), d("3"), o("−", "-"), o(")", ")")),
        listOf(d("0"), d("."), c("x", "x"), o("+", "+"), o("^", "^")),
    ) else listOf(
        listOf(f("sin"), f("cos"), f("tan"), f("asin"), f("acos")),
        listOf(f("atan"), f("sinh"), f("cosh"), f("tanh"), f("ln")),
        listOf(f("log"), f("sqrt"), f("abs"), f("exp"), f("floor")),
        listOf(f("ceil"), c("π", "π"), c("e", "e"), o("x²", "^2"), del),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                r.forEach { k ->
                    val (bg, fg) = when (k.kind) {
                        0 -> cs.surfaceContainerHighest to cs.onSurface
                        1 -> cs.secondaryContainer to cs.onSecondaryContainer
                        2 -> cs.primaryContainer to cs.onPrimaryContainer
                        3 -> cs.tertiaryContainer to cs.onTertiaryContainer
                        else -> cs.errorContainer to cs.onErrorContainer
                    }
                    KeyButton(k.label, Modifier.weight(1f).height(54.dp), bg, fg, k.long, k.action)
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
        if (pressed) 10.dp else 27.dp,
        spring(dampingRatio = 0.45f, stiffness = 500f), label = "corner",
    )
    Box(
        modifier.clip(RoundedCornerShape(r.coerceAtLeast(0.dp))).background(container)
            .combinedClickable(interactionSource = src, indication = ripple(), onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = content, fontWeight = FontWeight.Medium, fontSize = if (label.length > 2) 16.sp else 22.sp)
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
fun GraphView(plots: List<Pair<Node, Color>>, view: ViewState, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val tm = rememberTextMeasurer()
    val dens = LocalDensity.current.density
    val grid = cs.outlineVariant.copy(alpha = 0.55f)
    val axis = cs.onSurfaceVariant
    val labelStyle = TextStyle(fontSize = 11.sp, color = cs.onSurfaceVariant)

    Canvas(
        modifier.clipToBounds().pointerInput(Unit) {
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
        val axisX = sy(0.0).coerceIn(0f, h)   // x 轴所在屏幕 y
        val axisY = sx(0.0).coerceIn(0f, w)   // y 轴所在屏幕 x

        for (k in ceil(x0 / step).toLong()..floor(x1 / step).toLong()) {
            val px = sx(k * step)
            drawLine(grid, Offset(px, 0f), Offset(px, h), 1f)
            if (k != 0L) {
                val t = tm.measure(fmt(k * step), labelStyle)
                drawText(t, topLeft = Offset((px - t.size.width / 2f).coerceIn(2f, w - t.size.width - 2f),
                    (axisX + 4f).coerceIn(2f, h - t.size.height - 2f)))
            }
        }
        for (k in ceil(y0 / step).toLong()..floor(y1 / step).toLong()) {
            val py = sy(k * step)
            drawLine(grid, Offset(0f, py), Offset(w, py), 1f)
            if (k != 0L) {
                val t = tm.measure(fmt(k * step), labelStyle)
                drawText(t, topLeft = Offset((axisY + 6f).coerceIn(2f, w - t.size.width - 2f),
                    (py - t.size.height / 2f).coerceIn(2f, h - t.size.height - 2f)))
            }
        }
        drawLine(axis, Offset(0f, axisX), Offset(w, axisX), 2.dp.toPx())
        drawLine(axis, Offset(axisY, 0f), Offset(axisY, h), 2.dp.toPx())

        val stroke = Stroke(3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        plots.forEach { (node, color) ->
            val path = Path()
            var pen = false; var prev = 0f
            var px = 0f
            while (px <= w + 1.5f) {
                val y = node.eval(cx + (px - w / 2) / s)
                if (y.isNaN() || y.isInfinite()) pen = false
                else {
                    val py = sy(y).coerceIn(-50000f, 50000f)
                    if (pen && abs(py - prev) <= h) path.lineTo(px, py) else path.moveTo(px, py)
                    pen = true; prev = py
                }
                px += 1.5f
            }
            drawPath(path, color, style = stroke)
        }
    }
}
