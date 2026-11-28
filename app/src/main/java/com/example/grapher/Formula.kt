package com.example.grapher

/** 公式显示树：每个节点记录它在源字符串中的范围 [lo, hi)，用于光标定位 */
sealed class D(val lo: Int, val hi: Int) {
    open val subs: List<DSeq> get() = emptyList()
}

/** kind: 0 普通，1 运算符/关系符，2 变量或常数（斜体） */
class DChar(val text: String, lo: Int, hi: Int, val kind: Int) : D(lo, hi)

class DSeq(val items: List<D>, lo: Int, hi: Int) : D(lo, hi) {
    override val subs: List<DSeq> get() = listOf(this)
}

class DParen(val body: DSeq, val closed: Boolean, lo: Int, hi: Int) : D(lo, hi) {
    override val subs: List<DSeq> get() = listOf(body)
}

class DFrac(val num: DSeq, val den: DSeq, lo: Int, hi: Int) : D(lo, hi) {
    override val subs: List<DSeq> get() = listOf(num, den)
}

class DPow(val base: DSeq, val exp: DSeq, lo: Int, hi: Int) : D(lo, hi) {
    override val subs: List<DSeq> get() = listOf(base, exp)
}

class DCall(val name: String, val args: List<DSeq>, val closed: Boolean, lo: Int, hi: Int) : D(lo, hi) {
    override val subs: List<DSeq> get() = args
}

/** 光标位置：画在 seq 的第 pos 个元素之前（pos == items.size 表示末尾） */
class Slot(val seq: DSeq, val pos: Int)

fun findSlot(seq: DSeq, c: Int): Slot {
    val items = seq.items
    for (i in items.indices) {
        val d = items[i]
        if (c < d.lo) return Slot(seq, i)
        if (c <= d.hi) {
            val subs = d.subs
            for (sub in subs) {
                if (c >= sub.lo && c <= sub.hi) return findSlot(sub, c)
            }
            if (subs.isNotEmpty()) {
                if (c <= subs[0].lo) return Slot(seq, i)
                for (k in 0 until subs.size - 1) {
                    if (c > subs[k].hi && c < subs[k + 1].lo) return findSlot(subs[k + 1], subs[k + 1].lo)
                }
            }
            if (subs.isEmpty() && c == d.lo) return Slot(seq, i)
        }
    }
    return Slot(seq, items.size)
}

/** 槽位对应的规范字符串下标（光标应落在的位置） */
fun slotIndex(s: Slot): Int {
    val items = s.seq.items
    if (items.isEmpty()) return s.seq.lo
    return if (s.pos < items.size) items[s.pos].lo else s.seq.hi
}

private const val OPS = "+-−*×<>≤≥=&|!,;"

private fun opText(c: Char): String = when (c) {
    '*', '×' -> "×"
    '-', '−' -> "−"
    '&' -> "且"
    '|' -> "或"
    else -> c.toString()
}

private class DP(val s: String) {
    var p = 0
    var hi = s.length

    fun seq(a: Int, b: Int): DSeq {
        p = a
        hi = b
        return seqLoop(false, false)
    }

    private fun isOp(d: D): Boolean = d is DChar && d.kind == 1

    private fun wrap(d: D): DSeq = if (d is DSeq) d else DSeq(listOf(d), d.lo, d.hi)

    private fun asSeq(run: List<D>, at: Int): DSeq {
        if (run.isEmpty()) return DSeq(emptyList(), at, at)
        if (run.size == 1) {
            val only = run[0]
            if (only is DParen) return only.body
            if (only is DSeq) return only
        }
        return DSeq(run, run[0].lo, run[run.size - 1].hi)
    }

    fun seqLoop(inParen: Boolean, stopComma: Boolean): DSeq {
        val start = p
        val items = ArrayList<D>()
        while (p < hi) {
            val c = s[p]
            if (inParen && c == ')') break
            if (stopComma && c == ',') break
            if (c == '/' || c == '÷') {
                val slash = p
                p++
                var k = items.size
                while (k > 0 && !isOp(items[k - 1])) k--
                val run = ArrayList<D>(items.subList(k, items.size))
                while (items.size > k) items.removeAt(items.size - 1)
                val num = asSeq(run, slash)
                val den = signedFactorSeq(slash + 1)
                val lo = if (run.isEmpty()) slash else run[0].lo
                items.add(DFrac(num, den, lo, p))
            } else if (c == ' ') {
                p++
            } else if (OPS.indexOf(c) >= 0) {
                val two = if (p + 1 < hi) s.substring(p, p + 2) else ""
                val mapped = when (two) {
                    "<=" -> "≤"
                    ">=" -> "≥"
                    "!=" -> "≠"
                    "==" -> "="
                    "&&" -> "且"
                    "||" -> "或"
                    else -> ""
                }
                if (mapped.isNotEmpty()) {
                    items.add(DChar(mapped, p, p + 2, 1))
                    p += 2
                } else {
                    items.add(DChar(opText(c), p, p + 1, 1))
                    p++
                }
            } else {
                val f = factor()
                if (f != null) items.add(f) else {
                    items.add(DChar(c.toString(), p, p + 1, 0))
                    p++
                }
            }
        }
        return DSeq(items, start, p)
    }

    fun factor(): D? {
        val prim = primary()
        if (p < hi && s[p] == '^') {
            val caret = p
            p++
            val base = if (prim == null) DSeq(emptyList(), caret, caret) else wrap(prim)
            val ex = signedFactorSeq(caret + 1)
            return DPow(base, ex, base.lo, p)
        }
        return prim
    }

    fun signedFactorSeq(startIdx: Int): DSeq {
        val items = ArrayList<D>()
        while (p < hi && (s[p] == '-' || s[p] == '+' || s[p] == '−')) {
            items.add(DChar(opText(s[p]), p, p + 1, 1))
            p++
        }
        val f = factor()
        if (f != null) items.add(f)
        if (items.isEmpty()) return DSeq(emptyList(), startIdx, startIdx)
        if (items.size == 1) {
            val only = items[0]
            if (only is DParen) return only.body
            if (only is DSeq) return only
        }
        return DSeq(items, startIdx, p)
    }

    fun primary(): D? {
        if (p >= hi) return null
        val c = s[p]
        if (c.isDigit() || c == '.') {
            val st = p
            val ds = ArrayList<D>()
            while (p < hi && (s[p].isDigit() || s[p] == '.')) {
                ds.add(DChar(s[p].toString(), p, p + 1, 0))
                p++
            }
            return DSeq(ds, st, p)
        }
        if (c == '(') {
            val open = p
            p++
            val body = seqLoop(true, false)
            val closed = p < hi && s[p] == ')'
            if (closed) p++
            return DParen(body, closed, open, p)
        }
        if (c == 'π') {
            p++
            return DChar("π", p - 1, p, 2)
        }
        if (c.isLetter()) {
            val st = p
            while (p < hi && s[p].isLetter() && s[p] != 'π') p++
            val word = s.substring(st, p).lowercase()
            var len = word.length
            while (len > 0 && word.substring(0, len) !in KNOWN_NAMES) len--
            if (len == 0) {
                p = st + 1
                return DChar(s[st].toString(), st, st + 1, 2)
            }
            p = st + len
            val name = word.substring(0, len)
            if (name in FUN_NAMES && p < hi && s[p] == '(') {
                p++
                val args = ArrayList<DSeq>()
                while (true) {
                    args.add(seqLoop(true, true))
                    if (p < hi && s[p] == ',') p++ else break
                }
                val closed = p < hi && s[p] == ')'
                if (closed) p++
                return DCall(name, args, closed, st, p)
            }
            val text = if (name == "pi") "π" else name
            return DChar(text, st, p, if (name in FUN_NAMES) 0 else 2)
        }
        return null
    }
}

fun parseDisplay(s: String): DSeq = DP(s).seq(0, s.length)
