package com.example.grapher

import kotlin.math.*

sealed interface Node
class Num(val v: Double) : Node
object Var : Node
class Neg(val a: Node) : Node
class Bin(val op: Char, val a: Node, val b: Node) : Node
class Call(val f: (Double) -> Double, val a: Node) : Node

fun Node.eval(x: Double): Double = when (this) {
    is Num -> v
    Var -> x
    is Neg -> -a.eval(x)
    is Bin -> {
        val l = a.eval(x); val r = b.eval(x)
        when (op) { '+' -> l + r; '-' -> l - r; '*' -> l * r; '/' -> l / r; else -> l.pow(r) }
    }
    is Call -> f(a.eval(x))
}

class Parsed(val node: Node?, val error: String?)

private val FUNS: Map<String, (Double) -> Double> = mapOf(
    "sin" to { v -> sin(v) }, "cos" to { v -> cos(v) }, "tan" to { v -> tan(v) },
    "asin" to { v -> asin(v) }, "acos" to { v -> acos(v) }, "atan" to { v -> atan(v) },
    "sinh" to { v -> sinh(v) }, "cosh" to { v -> cosh(v) }, "tanh" to { v -> tanh(v) },
    "sqrt" to { v -> sqrt(v) }, "cbrt" to { v -> cbrt(v) }, "abs" to { v -> abs(v) },
    "ln" to { v -> ln(v) }, "log" to { v -> log10(v) }, "exp" to { v -> exp(v) },
    "floor" to { v -> floor(v) }, "ceil" to { v -> ceil(v) }
)
private val KNOWN = FUNS.keys + setOf("x", "pi", "e")

private class Err(msg: String) : Exception(msg)

private class P(val s: String) {
    var i = 0
    fun peek(): Char = if (i < s.length) s[i] else '\u0000'

    fun expr(): Node {
        var l = term()
        while (peek() == '+' || peek() == '-') { val op = s[i++]; l = Bin(op, l, term()) }
        return l
    }

    fun term(): Node {
        var l = unary()
        while (true) {
            val c = peek()
            l = when {
                c == '*' || c == '/' -> { i++; Bin(c, l, unary()) }
                c.isDigit() || c == '.' || c.isLetter() || c == '(' -> Bin('*', l, power())
                else -> return l
            }
        }
    }

    fun unary(): Node = when (peek()) {
        '-' -> { i++; Neg(unary()) }
        '+' -> { i++; unary() }
        else -> power()
    }

    fun power(): Node {
        val b = primary()
        if (peek() == '^') { i++; return Bin('^', b, unary()) }
        return b
    }

    fun close() {
        if (peek() == ')') i++ else if (i < s.length) throw Err("缺少 )")
    }

    fun primary(): Node {
        val c = peek()
        when {
            c.isDigit() || c == '.' -> {
                val st = i
                while (peek().isDigit() || peek() == '.') i++
                return Num(s.substring(st, i).toDoubleOrNull() ?: throw Err("数字格式错误"))
            }
            c == '(' -> { i++; val e = expr(); close(); return e }
            c.isLetter() -> {
                val st = i
                while (peek().isLetter()) i++
                val word = s.substring(st, i)
                var len = word.length
                while (len > 0 && word.substring(0, len) !in KNOWN) len--
                if (len == 0) throw Err("未知符号 $word")
                i = st + len
                return when (val name = word.substring(0, len)) {
                    "x" -> Var
                    "pi" -> Num(PI)
                    "e" -> Num(E)
                    else -> {
                        if (peek() != '(') throw Err("$name 后需要 (")
                        i++
                        val a = expr(); close()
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
    val s = src.replace(" ", "").replace('×', '*').replace('÷', '/')
        .replace('−', '-').replace("π", "pi").lowercase()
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
