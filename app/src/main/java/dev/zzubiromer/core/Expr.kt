package dev.zzubiromer.core

import kotlin.math.*

class ExprException(message: String) : Exception(message)

/**
 * Arithmetic expression evaluator for RomRaider logger conversions.
 *
 * RomRaider uses the JEP library; this covers the subset that logger definitions use:
 * numbers (incl. 0x hex), variables (`x`, parameter ids such as `P8`, `E12`),
 * + - * / % ^, comparisons, && ||, unary minus/!, parentheses, and common functions.
 */
class Expr private constructor(private val root: Node, val source: String) {

    fun eval(vars: (String) -> Double): Double = root.eval(vars)

    /** Variable names referenced by the expression. */
    val variables: Set<String> by lazy { mutableSetOf<String>().also { root.collect(it) } }

    override fun toString() = source

    companion object {
        fun parse(text: String): Expr = Expr(Parser(text).parseAll(), text)
    }

    private sealed interface Node {
        fun eval(v: (String) -> Double): Double
        fun collect(out: MutableSet<String>) {}
    }

    private class Num(val value: Double) : Node {
        override fun eval(v: (String) -> Double) = value
    }

    private class Var(val name: String) : Node {
        override fun eval(v: (String) -> Double) = v(name)
        override fun collect(out: MutableSet<String>) { out += name }
    }

    private class Unary(val op: String, val a: Node) : Node {
        override fun eval(v: (String) -> Double): Double {
            val x = a.eval(v)
            return when (op) {
                "-" -> -x
                "!" -> if (x == 0.0) 1.0 else 0.0
                else -> x
            }
        }
        override fun collect(out: MutableSet<String>) = a.collect(out)
    }

    private class Bin(val op: String, val a: Node, val b: Node) : Node {
        override fun eval(v: (String) -> Double): Double {
            val x = a.eval(v)
            // short-circuit logic operators
            if (op == "&&") return if (x != 0.0 && b.eval(v) != 0.0) 1.0 else 0.0
            if (op == "||") return if (x != 0.0 || b.eval(v) != 0.0) 1.0 else 0.0
            val y = b.eval(v)
            return when (op) {
                "+" -> x + y
                "-" -> x - y
                "*" -> x * y
                "/" -> x / y
                "%" -> x % y
                "^" -> x.pow(y)
                "==" -> bool(x == y)
                "!=" -> bool(x != y)
                "<" -> bool(x < y)
                "<=" -> bool(x <= y)
                ">" -> bool(x > y)
                ">=" -> bool(x >= y)
                else -> throw ExprException("Unknown operator $op")
            }
        }
        override fun collect(out: MutableSet<String>) { a.collect(out); b.collect(out) }
    }

    private class Call(val name: String, val args: List<Node>) : Node {
        override fun eval(v: (String) -> Double): Double {
            if (name == "if") {
                if (args.size != 3) throw ExprException("if() needs 3 arguments")
                return if (args[0].eval(v) != 0.0) args[1].eval(v) else args[2].eval(v)
            }
            val a = args.map { it.eval(v) }
            fun one(): Double {
                if (a.size != 1) throw ExprException("$name() needs 1 argument")
                return a[0]
            }
            return when (name) {
                "abs" -> abs(one())
                "sqrt" -> sqrt(one())
                "exp" -> exp(one())
                "ln" -> ln(one())
                "log" -> log10(one()) // JEP: log is base 10
                "sin" -> sin(one())
                "cos" -> cos(one())
                "tan" -> tan(one())
                "asin" -> asin(one())
                "acos" -> acos(one())
                "atan" -> atan(one())
                "round" -> Math.round(one()).toDouble()
                "floor" -> floor(one())
                "ceil" -> ceil(one())
                "min" -> a.minOrNull() ?: throw ExprException("min() needs arguments")
                "max" -> a.maxOrNull() ?: throw ExprException("max() needs arguments")
                "pow" -> if (a.size == 2) a[0].pow(a[1]) else throw ExprException("pow() needs 2 arguments")
                else -> throw ExprException("Unknown function $name()")
            }
        }
        override fun collect(out: MutableSet<String>) = args.forEach { it.collect(out) }
    }

    private class Parser(private val s: String) {
        private var i = 0

        fun parseAll(): Node {
            val n = parseOr()
            skipWs()
            if (i < s.length) throw ExprException("Unexpected '${s[i]}' at $i in \"$s\"")
            return n
        }

        private fun skipWs() { while (i < s.length && s[i].isWhitespace()) i++ }

        private fun peek(op: String): Boolean {
            skipWs()
            return s.startsWith(op, i)
        }

        private fun eat(op: String): Boolean {
            if (peek(op)) { i += op.length; return true }
            return false
        }

        private fun parseOr(): Node {
            var n = parseAnd()
            while (eat("||")) n = Bin("||", n, parseAnd())
            return n
        }

        private fun parseAnd(): Node {
            var n = parseCmp()
            while (eat("&&")) n = Bin("&&", n, parseCmp())
            return n
        }

        private fun parseCmp(): Node {
            var n = parseAdd()
            while (true) {
                val op = listOf("==", "!=", "<=", ">=", "<", ">").firstOrNull { peek(it) } ?: return n
                i += op.length
                n = Bin(op, n, parseAdd())
            }
        }

        private fun parseAdd(): Node {
            var n = parseMul()
            while (true) {
                n = when {
                    eat("+") -> Bin("+", n, parseMul())
                    eat("-") -> Bin("-", n, parseMul())
                    else -> return n
                }
            }
        }

        private fun parseMul(): Node {
            var n = parseUnary()
            while (true) {
                n = when {
                    eat("*") -> Bin("*", n, parseUnary())
                    eat("/") -> Bin("/", n, parseUnary())
                    eat("%") -> Bin("%", n, parseUnary())
                    else -> return n
                }
            }
        }

        private fun parseUnary(): Node = when {
            eat("-") -> Unary("-", parseUnary())
            eat("+") -> parseUnary()
            peek("!") && !peek("!=") -> { i++; Unary("!", parseUnary()) }
            else -> parsePow()
        }

        // right associative: 2^3^2 = 2^(3^2)
        private fun parsePow(): Node {
            val base = parsePrimary()
            return if (eat("^")) Bin("^", base, parseUnary()) else base
        }

        private fun parsePrimary(): Node {
            skipWs()
            if (i >= s.length) throw ExprException("Unexpected end of \"$s\"")
            val c = s[i]
            if (c == '(') {
                i++
                val n = parseOr()
                if (!eat(")")) throw ExprException("Missing ')' in \"$s\"")
                return n
            }
            if (c == '[') {
                // RomRaider: [P11:C] = parameter P11 converted to C; the variable is "P11:C".
                val end = s.indexOf(']', i)
                if (end < 0) throw ExprException("Missing ']' in \"$s\"")
                val name = s.substring(i + 1, end).trim()
                i = end + 1
                if (name.isEmpty()) throw ExprException("Empty [] in \"$s\"")
                return Var(name)
            }
            if (c.isDigit() || c == '.') return parseNumber()
            if (c.isLetter() || c == '_') {
                val start = i
                while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                val name = s.substring(start, i)
                if (eat("(")) {
                    val args = mutableListOf<Node>()
                    if (!eat(")")) {
                        do { args += parseOr() } while (eat(","))
                        if (!eat(")")) throw ExprException("Missing ')' after $name( in \"$s\"")
                    }
                    return Call(name.lowercase(), args)
                }
                return when (name) {
                    "pi", "PI" -> Num(PI)
                    "e" -> Num(E)
                    else -> Var(name)
                }
            }
            throw ExprException("Unexpected '$c' at $i in \"$s\"")
        }

        private fun parseNumber(): Node {
            val start = i
            if (s.startsWith("0x", i) || s.startsWith("0X", i)) {
                i += 2
                while (i < s.length && s[i].isLetterOrDigit()) i++
                return Num(s.substring(start + 2, i).toLong(16).toDouble())
            }
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
                val save = i
                i++
                if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
                if (i < s.length && s[i].isDigit()) {
                    while (i < s.length && s[i].isDigit()) i++
                } else {
                    i = save
                }
            }
            return Num(s.substring(start, i).toDoubleOrNull()
                ?: throw ExprException("Bad number '${s.substring(start, i)}' in \"$s\""))
        }
    }
}

private fun bool(b: Boolean) = if (b) 1.0 else 0.0
