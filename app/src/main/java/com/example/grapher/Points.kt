package com.example.grapher

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.round

const val K_XAXIS = 1
const val K_YAXIS = 2
const val K_CROSS = 4
const val K_BOUND = 8

/** 特殊点：kinds 为位掩码，合并重合的点；hollow 表示空心（该处函数值不取到） */
class SpecialPoint(val x: Double, val y: Double, var kinds: Int, val color: Color, val hollow: Boolean)

fun kindLabel(kinds: Int): String {
    val l = ArrayList<String>()
    if ((kinds and K_CROSS) != 0) l.add("函数交点")
    if ((kinds and K_XAXIS) != 0) l.add("x 轴交点")
    if ((kinds and K_YAXIS) != 0) l.add("y 轴交点")
    if ((kinds and K_BOUND) != 0) l.add("分段分界点")
    return l.joinToString(" · ")
}

private fun fin(v: Double) = !(v.isNaN() || v.isInfinite())

private fun ev(n: Node, x: Double): Double = try { n.eval(x) } catch (_: Exception) { Double.NaN }

/** 在 [a,b] 上找 f 的零点：变号穿越 + 相切（|f| 的局部极小且几乎为 0） */
private fun roots(f: (Double) -> Double, a: Double, b: Double, n: Int): List<Double> {
    val out = ArrayList<Double>()
    val h = (b - a) / n
    var px = a
    var py = f(a)
    var ppy = Double.NaN
    for (i in 1..n) {
        val x = a + h * i
        val y = f(x)
        if (fin(py) && fin(y)) {
            if (py == 0.0) {
                if (out.isEmpty() || abs(out[out.size - 1] - px) > h * 0.5) out.add(px)
            } else if (py * y < 0.0) {
                var lo = px
                var hi = x
                var flo = py
                for (k in 0 until 60) {
                    val mid = (lo + hi) / 2
                    val fm = f(mid)
                    if (!fin(fm)) break
                    if (fm == 0.0) { lo = mid; hi = mid; break }
                    if (flo * fm < 0.0) hi = mid else { lo = mid; flo = fm }
                }
                val r = (lo + hi) / 2
                val fr = f(r)
                if (fin(fr) && abs(fr) <= 1e-6) out.add(r)
            }
            if (fin(ppy) && py != 0.0 && abs(py) < abs(ppy) && abs(py) < abs(y) && py * ppy > 0.0 && py * y > 0.0) {
                var lo = px - h
                var hi = x
                for (k in 0 until 60) {
                    val m1 = lo + (hi - lo) / 3
                    val m2 = hi - (hi - lo) / 3
                    if (abs(f(m1)) < abs(f(m2))) hi = m2 else lo = m1
                }
                val r = (lo + hi) / 2
                val fr = f(r)
                if (fin(fr) && abs(fr) <= 1e-9) out.add(r)
            }
        }
        ppy = py
        px = x
        py = y
    }
    return out
}

/** 计算 [x0,x1] 内的特殊点：坐标轴交点、函数两两交点、分段函数分界点 */
fun computeSpecialPoints(plots: List<Pair<Node, Color>>, x0: Double, x1: Double, n: Int): List<SpecialPoint> {
    if (plots.isEmpty() || !(x1 > x0)) return emptyList()
    val out = ArrayList<SpecialPoint>()

    fun add(x: Double, y: Double, kinds: Int, color: Color, hollow: Boolean) {
        if (!fin(x) || !fin(y)) return
        for (p in out) {
            if (p.hollow == hollow && abs(p.x - x) <= 1e-7 * (1 + abs(x)) && abs(p.y - y) <= 1e-7 * (1 + abs(y))) {
                p.kinds = p.kinds or kinds
                return
            }
        }
        if (out.size < 400) out.add(SpecialPoint(x, y, kinds, color, hollow))
    }

    // 1) 分段函数分界点
    for ((node, color) in plots) {
        if (!(node is Piecewise || node is IfNode)) continue
        val h = (x1 - x0) / n
        var px = x0
        var pid = node.pieceId(px)
        for (i in 1..n) {
            val x = x0 + h * i
            val id = node.pieceId(x)
            if (id != pid) {
                var lo = px
                var hi = x
                for (k in 0 until 60) {
                    val mid = (lo + hi) / 2
                    if (node.pieceId(mid) == pid) lo = mid else hi = mid
                }
                val bb = (lo + hi) / 2
                val sn = round(bb * 1e6) / 1e6
                val bx = if (abs(bb - sn) < 1e-8 * (1 + abs(bb))) sn else bb
                val v = ev(node, bx)
                val fl = ev(node, lo)
                val fr = ev(node, hi)
                val cands = ArrayList<Double>()
                if (fin(fl)) cands.add(fl)
                if (fin(fr) && !(fin(fl) && abs(fl - fr) < 1e-6)) cands.add(fr)
                for (cv in cands) {
                    add(bx, cv, K_BOUND, color, !(fin(v) && abs(v - cv) < 1e-6))
                }
            }
            px = x
            pid = id
        }
    }

    // 2) 函数两两交点
    for (i in plots.indices) {
        for (j in i + 1 until plots.size) {
            val n1 = plots[i].first
            val n2 = plots[j].first
            val rs = roots({ x: Double -> ev(n1, x) - ev(n2, x) }, x0, x1, n)
            if (rs.size <= 40) {
                for (r in rs) add(r, ev(n1, r), K_CROSS, plots[i].second, false)
            }
        }
    }

    // 3) 与坐标轴的交点
    for ((node, color) in plots) {
        val rs = roots({ x: Double -> ev(node, x) }, x0, x1, n)
        if (rs.size <= 60) {
            for (r in rs) add(r, 0.0, K_XAXIS, color, false)
        }
        if (x0 <= 0.0 && 0.0 <= x1) {
            val v = ev(node, 0.0)
            if (fin(v)) add(0.0, v, K_YAXIS, color, false)
        }
    }
    return out
}
