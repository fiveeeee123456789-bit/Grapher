package com.example.grapher

import kotlin.math.*

sealed interface Node
class Num(val v: Double) : Node
object Var : Node
class Neg(val a: Node) : Node
class Bin(val op: Char, val a: Node, val b: Node) : Node
class Call(val f: (Double) -> Double, val a: Node) : Node
class Cmp(val op: String, val a: Node, val b: Node) : Node
class IfNode(val cond: Node, val thenN: Node, val elseN: Node) : Node
class Piecewise(val cases: List<Pair<Node, Node>>, val default: Node?) : Node

fun Node.eval(x: Double): Double {
    return when (this) {
        is Num -> v
        Var -> x
        is Neg -> -a.eval(x)
        is Bin -> {
            val l = a.eval(x)
            val r = b.eval(x)
            when (op) {
                '+' -> l + r
                '-' -> l - r
                '*' -> l * r
                '/' -> l / r
                '|' -> if (l != 0.0 || r != 0.0) 1.0 else 0.0
                '&' -> if (l != 0.0 && r != 0.0) 1.0 else 0.0
                else -> l.pow(r)
            }
        }
        is Call -> f(a.eval(x))
        is Cmp -> {
            val l = a.eval(x)
            val r = b.eval(x)
            val ok = when (op) {
                ">" -> l > r
                "<" -> l < r
                ">=" -> l >= r
                "<=" -> l <= r
                "==" -> l == r
                "!=" -> l != r
                else -> false
            }
            if (ok) 1.0 else 0.0
        }
        is IfNode -> if (cond.eval(x) != 0.0) thenN.eval(x) else elseN.eval(x)
        is Piecewise -> {
            for ((c, e) in cases) {
                if (c.eval(x) != 0.0) return e.eval(x)
            }
            default?.eval(x) ?: Double.NaN
        }
    }
}

class Parsed(val node: Node?, val error: String?)

private val FUNS: Map<String, (Double) -> Double> = mapOf(
    "sin" to { v: Double -> sin(v) }, "cos" to { v: Double -> cos(v) }, "tan" to { v: Double -> tan(v) },
    "csc" to { v: Double -> 1.0 / sin(v) }, "sec" to { v: Double -> 1.0 / cos(v) }, "cot" to { v: Double -> 1.0 / tan(v) },
    "asin" to { v: Double -> asin(v) }, "acos" to { v: Double -> acos(v) }, "atan" to { v: Double -> atan(v) },
    "sinh" to { v: Double -> sinh(v) }, "cosh" to { v: Double -> cosh(v) }, "tanh" to { v: Double -> tanh(v) },
    "sqrt" to { v: Double -> sqrt(v) }, "cbrt" to { v: Double -> cbrt(v) }, "abs" to { v: Double -> abs(v) },
    "ln" to { v: Double -> ln(v) }, "log" to { v: Double -> log10(v) }, "exp" to { v: Double -> exp(v) },
    "floor" to { v: Double -> floor(v) }, "ceil" to { v: Double -> ceil(v) }, "sign" to { v: Double -> sign(v) }
)
val FUN_NAMES: Set<String> = FUNS.keys + setOf("if", "piecewise")
val KNOWN_NAMES: Set<String> = FUN_NAMES + setOf("x", "pi", "e")

private class Err(msg: String) : Exception(msg)

private class P(val s: String) {
    var i = 0
    fun peek(): Char = if (i < s.length) s[i] else '\u0000'
    fun take(): Char = s[i++]

    fun expr(): Node = orExpr()

    fun orExpr(): Node {
        var l = andExpr()
        while (true) {
            if (matchWord("or") || match("||")) {
                val r = andExpr()
                l = Bin('|', l, r)
            } else break
        }
        return l
    }

    fun andExpr(): Node {
        var l = cmpExpr()
        while (true) {
            if (matchWord("and") || match("&&")) {
                val r = cmpExpr()
                l = Bin('&', l, r)
            } else break
        }
        return l
    }

    fun cmpExpr(): Node {
        var l = addExpr()
        while (true) {
            val op = when {
                match(">=") -> ">="
                match("<=") -> "<="
                match("==") -> "=="
                match("!=") -> "!="
                match(">") -> ">"
                match("<") -> "<"
                else -> null
            } ?: break
            val r = addExpr()
            l = Cmp(op, l, r)
        }
        return l
    }

    fun addExpr(): Node {
        var l = term()
        while (peek() == '+' || peek() == '-') {
            val op = take()
            l = Bin(op, l, term())
        }
        return l
    }

    fun term(): Node {
        var l = unary()
        while (true) {
            val c = peek()
            l = when {
                c == '*' || c == '/' -> { take(); Bin(c, l, unary()) }
                c.isDigit() || c == '.' || c.isLetter() || c == '(' -> Bin('*', l, power())
                else -> return l
            }
        }
    }

    fun unary(): Node = when (peek()) {
        '-' -> { take(); Neg(unary()) }
        '+' -> { take(); unary() }
        '!' -> {
            take()
            val a = unary()
            Bin('-', Num(1.0), Call({ abs(sign(it)) }, a))
        }
        else -> power()
    }

    fun power(): Node {
        val b = primary()
        if (peek() == '^') {
            take()
            return Bin('^', b, unary())
        }
        return b
    }

    fun close() {
        if (peek() == ')') take() else if (i < s.length) throw Err("缺少 )")
    }

    fun match(op: String): Boolean {
        if (s.startsWith(op, i)) {
            i += op.length
            return true
        }
        return false
    }

    fun matchWord(w: String): Boolean {
        if (s.startsWith(w, i) && (i + w.length >= s.length || !s[i + w.length].isLetter())) {
            i += w.length
            return true
        }
        return false
    }

    fun primary(): Node {
        val c = peek()
        when {
            c.isDigit() || c == '.' -> {
                val st = i
                while (peek().isDigit() || peek() == '.') i++
                return Num(s.substring(st, i).toDoubleOrNull() ?: throw Err("数字格式错误"))
            }
            c == '(' -> {
                take()
                val e = expr()
                close()
                return e
            }
            c.isLetter() -> {
                val st = i
                while (peek().isLetter()) i++
                val word = s.substring(st, i)
                var len = word.length
                while (len > 0 && word.substring(0, len) !in KNOWN_NAMES) len--
                if (len == 0) throw Err("未知符号 $word")
                i = st + len
                val name = word.substring(0, len)
                return when (name) {
                    "x" -> Var
                    "pi" -> Num(PI)
                    "e" -> Num(E)
                    "if" -> {
                        if (peek() != '(') throw Err("if 后需要 (")
                        take()
                        val cond = expr()
                        if (peek() != ',') throw Err("if 需要 3 个参数: if(cond, then, else)")
                        take()
                        val thenN = expr()
                        if (peek() != ',') throw Err("if 需要 3 个参数: if(cond, then, else)")
                        take()
                        val elseN = expr()
                        close()
                        IfNode(cond, thenN, elseN)
                    }
                    "piecewise" -> {
                        if (peek() != '(') throw Err("piecewise 后需要 (")
                        take()
                        val cases = mutableListOf<Pair<Node, Node>>()
                        var default: Node? = null
                        while (true) {
                            val n = expr()
                            if (peek() == ',') {
                                take()
                                if (peek() == ')') {
                                    default = n
                                    break
                                }
                                val e = expr()
                                cases.add(n to e)
                                if (peek() == ',') take()
                                else break
                            } else {
                                default = n
                                break
                            }
                        }
                        close()
                        if (cases.isEmpty() && default == null) throw Err("piecewise 至少需要一个表达式")
                        Piecewise(cases, default)
                    }
                    else -> {
                        if (peek() != '(') throw Err("$name 后需要 (")
                        take()
                        val a = expr()
                        close()
                        Call(FUNS.getValue(name), a)
                    }
                }
            }
            c == '\u0000' -> throw Err("表达式不完整")
            else -> throw Err("意外的符号 $c")
        }
    }
}

fun parseExpr(src: String): Parsed {
    val s = src.replace(" ", "")
        .replace('×', '*').replace('÷', '/')
        .replace('−', '-').replace("π", "pi")
        .replace("≥", ">=").replace("≤", "<=")
        .replace("≠", "!=").lowercase()
    if (s.isEmpty()) return Parsed(null, null)
    return try {
        val p = P(s)
        val n = p.expr()
        if (p.i < s.length) throw Err(if (s[p.i] == ')') "多余的 )" else "意外的符号 ${s[p.i]}")
        Parsed(n, null)
    } catch (e: Err) {
        Parsed(null, e.message)
    }
}

/** 当前 x 落在分段函数的第几段（段与段之间断开曲线，避免竖直连线） */
fun Node.pieceId(x: Double): Int = when (this) {
    is Piecewise -> {
        var r = cases.size
        for (i in cases.indices) {
            if (cases[i].first.eval(x) != 0.0) { r = i; break }
        }
        r
    }
    is IfNode -> if (cond.eval(x) != 0.0) 0 else 1
    else -> 0
}
