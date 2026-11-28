package com.example.grapher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class RCtx(
    val cursor: Slot?,
    val fg: Color,
    val accent: Color,
    val dim: Color,
    val blink: State<Float>,
    val interactive: Boolean,
    val onTap: (Int) -> Unit,
)

/** 公式编辑器式显示：分数、上标、根号、分段花括号，并带闪烁光标。点击字符可移动光标。 */
@Composable
fun FormulaView(
    root: DSeq,
    cursor: Slot?,
    fs: Float,
    fg: Color,
    accent: Color,
    interactive: Boolean,
    blink: State<Float>,
    onTap: (Int) -> Unit,
) {
    val c = RCtx(cursor, fg, accent, fg.copy(alpha = 0.38f), blink, interactive, onTap)
    RenderSeq(root, fs, c, true)
}

private fun Modifier.tap(c: RCtx, lo: Int, hi: Int): Modifier =
    if (!c.interactive) this else this.pointerInput(c, lo, hi) {
        detectTapGestures { off -> c.onTap(if (off.x < size.width / 2f) lo else hi) }
    }

@Composable
private fun Caret(fs: Float, c: RCtx) {
    Box(
        Modifier
            .width(2.dp)
            .height((fs * 1.15f).dp)
            .graphicsLayer { alpha = c.blink.value }
            .background(c.accent, RoundedCornerShape(1.dp))
    )
}

@Composable
fun RenderSeq(seq: DSeq, fs: Float, c: RCtx, root: Boolean) {
    val cur = c.cursor
    val at = if (cur != null && cur.seq === seq) cur.pos else -1
    if (seq.items.isEmpty()) {
        val mod = if (root) {
            Modifier.height((fs * 1.2f).dp).widthIn(min = 4.dp)
        } else {
            Modifier
                .size((fs * 0.55f).dp, (fs * 1.05f).dp)
                .background(c.accent.copy(alpha = 0.10f), RoundedCornerShape(3.dp))
                .border(1.dp, c.dim, RoundedCornerShape(3.dp))
        }
        Box(mod.tap(c, seq.lo, seq.lo), contentAlignment = Alignment.CenterStart) {
            if (at == 0) Caret(fs, c)
        }
    } else {
        Row(verticalAlignment = Alignment.CenterVertically) {
            seq.items.forEachIndexed { i, d ->
                if (at == i) Caret(fs, c)
                RenderD(d, fs, c)
            }
            if (at == seq.items.size) Caret(fs, c)
        }
    }
}

private fun smaller(fs: Float): Float = maxOf(fs * 0.68f, 11f)
private fun medium(fs: Float): Float = maxOf(fs * 0.88f, 12f)

@Composable
private fun RenderD(d: D, fs: Float, c: RCtx) {
    when (d) {
        is DChar -> Atom(d, fs, c)
        is DSeq -> RenderSeq(d, fs, c, false)
        is DParen -> Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            ParenBar(true, fs, c, false, d.lo, d.lo + 1)
            RenderSeq(d.body, fs, c, false)
            ParenBar(false, fs, c, !d.closed, d.hi - 1, d.hi)
        }
        is DFrac -> Fraction(d, fs, c)
        is DPow -> SupLayout(
            base = { RenderSeq(d.base, fs, c, false) },
            sup = { RenderSeq(d.exp, smaller(fs), c, false) },
        )
        is DCall -> CallView(d, fs, c)
    }
}

@Composable
private fun Atom(d: DChar, fs: Float, c: RCtx) {
    val pad = if (d.kind == 1) (fs * 0.14f).dp else 0.dp
    Text(
        text = d.text,
        color = if (d.kind == 1) c.accent else c.fg,
        fontSize = fs.sp,
        fontFamily = FontFamily.Serif,
        fontStyle = if (d.kind == 2) FontStyle.Italic else FontStyle.Normal,
        modifier = Modifier.tap(c, d.lo, d.hi).padding(horizontal = pad),
    )
}

@Composable
private fun Fraction(d: DFrac, fs: Float, c: RCtx) {
    val f2 = medium(fs)
    Column(
        Modifier.width(IntrinsicSize.Max).padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.padding(horizontal = 3.dp, vertical = 1.dp)) { RenderSeq(d.num, f2, c, false) }
        Box(Modifier.fillMaxWidth().height(maxOf(1f, fs / 16f).dp).background(c.fg))
        Box(Modifier.padding(horizontal = 3.dp, vertical = 1.dp)) { RenderSeq(d.den, f2, c, false) }
    }
}

@Composable
private fun SupLayout(base: @Composable () -> Unit, sup: @Composable () -> Unit) {
    Layout(content = { Box { base() }; Box { sup() } }) { ms, cons ->
        val loose = cons.copy(minWidth = 0, minHeight = 0)
        val b = ms[0].measure(loose)
        val s = ms[1].measure(loose)
        val target = (b.height * 0.5f).toInt()
        val raise = (s.height - target).coerceAtLeast(0)
        val supY = if (raise > 0) 0 else target - s.height
        layout(b.width + s.width, b.height + raise) {
            b.placeRelative(0, raise)
            s.placeRelative(b.width, supY)
        }
    }
}

@Composable
private fun ParenBar(left: Boolean, fs: Float, c: RCtx, dim: Boolean, lo: Int, hi: Int) {
    val col = if (dim) c.dim else c.fg
    Box(
        Modifier
            .tap(c, lo, hi)
            .width((fs * 0.38f).dp)
            .fillMaxHeight()
            .drawBehind {
                val w = this.size.width
                val h = this.size.height
                val sw = 1.6.dp.toPx()
                val p = Path()
                if (left) {
                    p.moveTo(w * 0.85f, sw / 2f)
                    p.cubicTo(0f, h * 0.28f, 0f, h * 0.72f, w * 0.85f, h - sw / 2f)
                } else {
                    p.moveTo(w * 0.15f, sw / 2f)
                    p.cubicTo(w, h * 0.28f, w, h * 0.72f, w * 0.15f, h - sw / 2f)
                }
                drawPath(p, col, style = Stroke(sw, cap = StrokeCap.Round))
            }
    )
}

@Composable
private fun CallView(d: DCall, fs: Float, c: RCtx) {
    val a = d.args
    if ((d.name == "sqrt" || d.name == "cbrt") && a.size == 1) {
        val col = c.fg
        Box(
            Modifier
                .tap(c, d.lo, d.hi)
                .drawBehind {
                    val w = this.size.width
                    val h = this.size.height
                    val rw = (fs * 0.7f).dp.toPx()
                    val sw = 1.6.dp.toPx()
                    val p = Path()
                    p.moveTo(rw * 0.04f, h * 0.62f)
                    p.lineTo(rw * 0.28f, h * 0.55f)
                    p.lineTo(rw * 0.56f, h - sw)
                    p.lineTo(rw * 0.94f, sw / 2f)
                    p.lineTo(w, sw / 2f)
                    drawPath(p, col, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                .padding(start = (fs * (if (d.name == "cbrt") 0.95f else 0.72f)).dp, top = 4.dp, end = 3.dp, bottom = 1.dp)
        ) {
            RenderSeq(a[0], fs, c, false)
            if (d.name == "cbrt") {
                Text(
                    "3", color = c.fg, fontSize = (fs * 0.5f).sp,
                    modifier = Modifier.align(Alignment.TopStart).offset(x = (-(fs * 0.72f)).dp, y = (-1).dp),
                )
            }
        }
        return
    }
    if (d.name == "abs" && a.size == 1) {
        Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(1.6.dp).fillMaxHeight().background(c.fg))
            Spacer(Modifier.width(3.dp))
            RenderSeq(a[0], fs, c, false)
            Spacer(Modifier.width(3.dp))
            Box(Modifier.width(1.6.dp).fillMaxHeight().background(if (d.closed) c.fg else c.dim))
        }
        return
    }
    val rows = ArrayList<Pair<DSeq, DSeq?>>()
    if (d.name == "if" && a.size == 3) {
        rows.add(Pair(a[1], a[0]))
        rows.add(Pair(a[2], null))
    } else if (d.name == "piecewise" && a.isNotEmpty()) {
        var i = 0
        while (i + 1 < a.size) { rows.add(Pair(a[i + 1], a[i])); i += 2 }
        if (i < a.size) rows.add(Pair(a[i], null))
    }
    if (rows.isNotEmpty()) {
        PieceView(rows, fs, c)
        return
    }
    Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Text(d.name, color = c.fg, fontSize = fs.sp, fontFamily = FontFamily.Serif, modifier = Modifier.tap(c, d.lo, d.lo))
        ParenBar(true, fs, c, false, d.lo, d.lo)
        a.forEachIndexed { i, s ->
            if (i > 0) Text(",", color = c.fg, fontSize = fs.sp, modifier = Modifier.padding(end = 4.dp))
            RenderSeq(s, fs, c, false)
        }
        ParenBar(false, fs, c, !d.closed, d.hi - 1, d.hi)
    }
}

@Composable
private fun PieceView(rows: List<Pair<DSeq, DSeq?>>, fs: Float, c: RCtx) {
    val col = c.fg
    Row(Modifier.height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width((fs * 0.6f).dp)
                .fillMaxHeight()
                .drawBehind {
                    val w = this.size.width
                    val h = this.size.height
                    val sw = 1.8.dp.toPx()
                    val x = w * 0.55f
                    val r = minOf(w * 0.45f, h * 0.2f)
                    val mid = h / 2f
                    val p = Path()
                    p.moveTo(w, sw / 2f)
                    p.cubicTo(x, sw / 2f, x, sw / 2f, x, r)
                    p.lineTo(x, mid - r)
                    p.cubicTo(x, mid, x, mid, 0f, mid)
                    p.cubicTo(x, mid, x, mid, x, mid + r)
                    p.lineTo(x, h - r)
                    p.cubicTo(x, h - sw / 2f, x, h - sw / 2f, w, h - sw / 2f)
                    drawPath(p, col, style = Stroke(sw, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
        )
        Spacer(Modifier.width(4.dp))
        Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { (v, cnd) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RenderSeq(v, fs, c, false)
                    if (cnd != null) {
                        Text("，", color = c.fg, fontSize = fs.sp)
                        RenderSeq(cnd, fs * 0.92f, c, false)
                    } else {
                        Text("，其他", color = c.dim, fontSize = (fs * 0.8f).sp)
                    }
                }
            }
        }
    }
}
