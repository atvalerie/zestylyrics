package com.tx24.spicyplayer.lyrics.braccato.rics

internal class Scope(val parent: Scope?) {
    val variables = HashMap<String, Value>()

    fun lookup(name: String): Value? {
        val key = if (name.startsWith("$")) name else "$$name"
        var current: Scope? = this
        while (current != null) {
            current.variables[key]?.let { return it }
            current = current.parent
        }
        return null
    }

    /** Updates the variable in the scope that already holds it, or creates it here. */
    fun set(name: String, value: Value) {
        val key = if (name.startsWith("$")) name else "$$name"
        var current: Scope? = this
        while (current != null) {
            if (key in current.variables) {
                current.variables[key] = value
                return
            }
            current = current.parent
        }
        variables[key] = value
    }
}

/** The user-defined `@function`s an expression can call. */
internal interface FunctionHost {
    fun hasFunction(name: String): Boolean
    fun callFunction(name: String, args: List<Value>): Value
}

private fun isQuote(c: Char) = c == '"' || c == '\''
private fun isOpen(c: Char) = c == '(' || c == '[' || c == '{'
private fun isClose(c: Char) = c == ')' || c == ']' || c == '}'

/** Whether the quote at [i] ends a string, which a backslash before it prevents. */
private fun closesString(s: String, i: Int, quote: Char) = s[i] == quote && (i == 0 || s[i - 1] != '\\')

internal object Syntax {
    fun findCharOutsideStrings(input: String, char: Char): Int {
        var inString: Char? = null
        for (i in input.indices) {
            val ch = input[i]
            if (inString != null) {
                if (closesString(input, i, inString)) inString = null
                continue
            }
            if (isQuote(ch)) {
                inString = ch
                continue
            }
            if (ch == char) return i
        }
        return -1
    }

    fun hasTopLevelComma(input: String): Boolean {
        var depth = 0
        var inString: Char? = null
        for (i in input.indices) {
            val ch = input[i]
            if (inString != null) {
                if (closesString(input, i, inString)) inString = null
                continue
            }
            when {
                isQuote(ch) -> inString = ch
                isOpen(ch) -> depth++
                isClose(ch) -> depth--
                depth == 0 && ch == ',' -> return true
            }
        }
        return false
    }

    fun splitList(input: String, separator: Char): List<String> {
        val result = ArrayList<String>()
        val current = StringBuilder()
        var depth = 0
        var inString: Char? = null
        for (i in input.indices) {
            val ch = input[i]
            if (inString != null) {
                current.append(ch)
                if (closesString(input, i, inString)) inString = null
                continue
            }
            when {
                isQuote(ch) -> {
                    inString = ch
                    current.append(ch)
                }
                isOpen(ch) -> {
                    depth++
                    current.append(ch)
                }
                isClose(ch) -> {
                    depth--
                    current.append(ch)
                }
                depth == 0 && ch == separator -> {
                    if (separator == ' ' && Js.trim(current.toString()).isNotEmpty()) {
                        result.add(current.toString())
                        current.setLength(0)
                    } else if (separator == ',') {
                        result.add(current.toString())
                        current.setLength(0)
                    } else {
                        current.append(ch)
                    }
                }
                else -> current.append(ch)
            }
        }
        if (Js.trim(current.toString()).isNotEmpty()) result.add(current.toString())
        return result
    }

    fun splitByOperator(expr: String, operator: String): List<String> {
        val result = ArrayList<String>()
        val current = StringBuilder()
        var depth = 0
        var inString: Char? = null
        var i = 0
        while (i < expr.length) {
            val ch = expr[i]
            if (inString != null) {
                current.append(ch)
                if (closesString(expr, i, inString)) inString = null
                i++
                continue
            }
            if (isQuote(ch)) {
                inString = ch
                current.append(ch)
                i++
                continue
            }
            if (isOpen(ch)) {
                depth++
                current.append(ch)
                i++
                continue
            }
            if (isClose(ch)) {
                depth--
                current.append(ch)
                i++
                continue
            }
            if (depth == 0 && expr.startsWith(operator, i)) {
                result.add(current.toString())
                current.setLength(0)
                i += operator.length
                continue
            }
            current.append(ch)
            i++
        }
        if (current.isNotEmpty()) result.add(current.toString())
        return result
    }

    fun findMatchingParen(str: String, start: Int): Int {
        var depth = 0
        var inString: Char? = null
        for (i in start until str.length) {
            val ch = str[i]
            if (inString != null) {
                if (closesString(str, i, inString)) inString = null
                continue
            }
            if (isQuote(ch)) {
                inString = ch
                continue
            }
            if (ch == '(') {
                depth++
            } else if (ch == ')') {
                depth--
                if (depth == 0) return i
            }
        }
        return -1
    }

    private val NUMBER = Regex("(-?\\d*\\.?\\d+(?:e[+-]?\\d+)?)([\\w%]*)", RegexOption.IGNORE_CASE)

    fun parseValue(input: String): Value {
        val trimmed = Js.trim(input)
        if (trimmed.isEmpty() || trimmed == "null") return NullValue
        if (trimmed == "true") return BooleanValue(true)
        if (trimmed == "false") return BooleanValue(false)

        Colors.parse(trimmed)?.let { return it }

        NUMBER.matchEntire(trimmed)?.let { m ->
            return NumberValue(Js.parseFloat(m.groupValues[1]), m.groupValues[2])
        }

        if (trimmed.length >= 2 &&
            ((trimmed.startsWith("\"") && trimmed.endsWith("\"")) || (trimmed.startsWith("'") && trimmed.endsWith("'")))
        ) {
            return StringValue(trimmed.substring(1, trimmed.length - 1), true)
        }
        if (trimmed == "\"" || trimmed == "'") return StringValue("", true)

        if (trimmed.startsWith("(") && trimmed.endsWith(")")) {
            val inner = Js.trim(trimmed.substring(1, trimmed.length - 1))
            return if (findCharOutsideStrings(inner, ':') > 0) parseMap(trimmed) else parseList(trimmed)
        }

        if (hasTopLevelComma(trimmed)) return parseList(trimmed)

        return StringValue(trimmed, false)
    }

    fun parseList(input: String): ListValue {
        val trimmed = Js.trim(input)
        if (trimmed.length >= 2 && trimmed.startsWith("(") && trimmed.endsWith(")")) {
            return parseListInner(Js.trim(trimmed.substring(1, trimmed.length - 1)))
        }
        return parseListInner(trimmed)
    }

    private fun parseListInner(input: String): ListValue {
        val separator = if (',' in input) ',' else ' '
        return ListValue(splitList(input, separator).map { parseValue(Js.trim(it)) }, separator)
    }

    fun parseMap(input: String): MapValue {
        val trimmed = Js.trim(input)
        if (!trimmed.startsWith("(") || !trimmed.endsWith(")") || trimmed.length < 2) return MapValue(LinkedHashMap())
        val inner = Js.trim(trimmed.substring(1, trimmed.length - 1))
        val entries = LinkedHashMap<String, Value>()
        for (pair in splitList(inner, ',')) {
            val colon = findCharOutsideStrings(pair, ':')
            if (colon == -1) continue
            entries[Js.trim(pair.substring(0, colon))] = parseValue(Js.trim(pair.substring(colon + 1)))
        }
        return MapValue(entries)
    }

    fun isTruthy(value: Value): Boolean = when (value) {
        NullValue -> false
        is BooleanValue -> value.value
        is StringValue -> value.value.isNotEmpty()
        is NumberValue -> value.value != 0.0
        is ListValue -> value.values.isNotEmpty()
        is MapValue -> value.entries.isNotEmpty()
        is ColorValue -> true
    }
}

private val UNIT_CONVERSIONS: Map<String, Map<String, Double>> = mapOf(
    "px" to mapOf("px" to 1.0, "em" to 1.0 / 16, "rem" to 1.0 / 16, "pt" to 0.75, "pc" to 9.0, "in" to 96.0, "cm" to 37.8, "mm" to 3.78),
    "em" to mapOf("px" to 16.0, "em" to 1.0, "rem" to 1.0),
    "rem" to mapOf("px" to 16.0, "rem" to 1.0, "em" to 1.0),
    "pt" to mapOf("px" to 4.0 / 3, "pt" to 1.0),
    "pc" to mapOf("px" to 1.0 / 9, "pc" to 1.0),
    "in" to mapOf("px" to 1.0 / 96, "in" to 1.0, "cm" to 2.54, "mm" to 25.4),
    "cm" to mapOf("px" to 1 / 37.8, "cm" to 1.0, "mm" to 10.0, "in" to 1 / 2.54),
    "mm" to mapOf("px" to 1 / 3.78, "mm" to 1.0, "cm" to 0.1),
    "%" to mapOf("%" to 1.0),
    "deg" to mapOf("deg" to 1.0, "rad" to Math.PI / 180, "turn" to 1.0 / 360, "grad" to 0.9),
    "rad" to mapOf("rad" to 1.0, "deg" to 180 / Math.PI, "turn" to 1 / (2 * Math.PI)),
    "turn" to mapOf("turn" to 1.0, "deg" to 360.0, "rad" to 2 * Math.PI),
    "s" to mapOf("s" to 1.0, "ms" to 1000.0),
    "ms" to mapOf("ms" to 1.0, "s" to 0.001),
)

private fun convertUnit(value: Double, from: String, to: String): Double? {
    if (from == to) return value
    if (from.isEmpty() || to.isEmpty()) return value
    return UNIT_CONVERSIONS[from]?.get(to)?.let { value * it }
}

/** Evaluates expressions: variables, function calls, logic, comparisons and arithmetic. */
internal class Evaluator(private val onError: (code: String, message: String) -> Unit) {
    private val functionStart = Regex("^([\\w-]+)$WS*\\(")
    private val cssOnlyFunctions = Regex(
        "url|var|calc|clamp|attr|env|linear-gradient|radial-gradient|conic-gradient|" +
            "repeating-linear-gradient|repeating-radial-gradient|color|hwb|lab|lch|oklab|oklch",
        RegexOption.IGNORE_CASE,
    )

    fun evaluate(expr: String, scope: Scope, functions: FunctionHost?): Value {
        val trimmed = Js.trim(expr)
        if (trimmed.isEmpty()) return NullValue

        if (trimmed.startsWith("$")) {
            val end = trimmed.indexOfFirst { !(it == '$' || it == '-' || it == '_' || it.isAsciiLetterOrDigit()) }
            val varName = if (end == -1) trimmed else trimmed.substring(0, end)
            val value = scope.lookup(varName) ?: return StringValue(trimmed, false)
            if (varName == trimmed) return value
        }

        functionStart.find(trimmed)?.let { m ->
            val name = m.groupValues[1]
            val argsStart = name.length
            val argsEnd = Syntax.findMatchingParen(trimmed, argsStart)
            if (argsEnd != -1) {
                val custom = functions?.hasFunction(name) == true
                if (cssOnlyFunctions.matches(name) && !custom && name !in Builtins.all) {
                    return StringValue(trimmed, false)
                }
                val args = Syntax.splitList(trimmed.substring(argsStart + 1, argsEnd), ',')
                    .map { evaluate(Js.trim(it), scope, functions) }
                if (custom) return functions!!.callFunction(name, args)
                Builtins.all[name]?.let { return it(args) }
                return StringValue(trimmed, false)
            }
        }

        val orParts = Syntax.splitByOperator(trimmed, " or ")
        if (orParts.size > 1) {
            return BooleanValue(orParts.any { Syntax.isTruthy(evaluate(it, scope, functions)) })
        }

        val andParts = Syntax.splitByOperator(trimmed, " and ")
        if (andParts.size > 1) {
            return BooleanValue(andParts.all { Syntax.isTruthy(evaluate(it, scope, functions)) })
        }

        for (op in listOf("==", "!=", ">=", "<=", ">", "<")) {
            val parts = Syntax.splitByOperator(trimmed, op)
            if (parts.size == 2) {
                val left = evaluate(parts[0], scope, functions)
                val right = evaluate(parts[1], scope, functions)
                return BooleanValue(compare(left, right, op))
            }
        }

        if (trimmed.startsWith("not ") || trimmed.startsWith("not(")) {
            return BooleanValue(!Syntax.isTruthy(evaluate(trimmed.substring(4), scope, functions)))
        }

        evaluateAddSub(trimmed, scope, functions)?.let { return it }

        if (' ' in trimmed && '$' in trimmed) {
            val parts = Syntax.splitList(trimmed, ' ')
            if (parts.size > 1) {
                return ListValue(parts.map { evaluate(Js.trim(it), scope, functions) }, ' ')
            }
        }

        return Syntax.parseValue(trimmed)
    }

    private fun Char.isAsciiLetterOrDigit() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    private fun evaluateAddSub(expr: String, scope: Scope, functions: FunctionHost?): Value? {
        var depth = 0
        var inString: Char? = null
        for (i in expr.length - 1 downTo 0) {
            val ch = expr[i]
            if (inString != null) {
                if (ch == inString && (i == 0 || expr[i - 1] != '\\')) inString = null
                continue
            }
            if (isQuote(ch)) {
                inString = ch
                continue
            }
            if (isClose(ch)) {
                depth++
                continue
            }
            if (isOpen(ch)) {
                depth--
                continue
            }
            if (depth == 0 && (ch == '+' || ch == '-')) {
                if (i == 0) continue
                val prev = expr[i - 1]
                if (prev == 'e' || prev == 'E') continue
                if (ch == '-') {
                    if (!Js.isWhitespace(prev) && !isClose(prev)) continue
                    val next = expr.getOrNull(i + 1)
                    if (next != null && (next in 'a'..'z' || next in 'A'..'Z')) continue
                }
                val left = Js.trim(expr.substring(0, i))
                val right = Js.trim(expr.substring(i + 1))
                if (left.isNotEmpty() && right.isNotEmpty()) {
                    return math(evaluate(left, scope, functions), evaluate(right, scope, functions), ch)
                }
            }
        }
        return evaluateMulDiv(expr, scope, functions)
    }

    private fun evaluateMulDiv(expr: String, scope: Scope, functions: FunctionHost?): Value? {
        var depth = 0
        var inString: Char? = null
        for (i in expr.length - 1 downTo 0) {
            val ch = expr[i]
            if (inString != null) {
                if (ch == inString && (i == 0 || expr[i - 1] != '\\')) inString = null
                continue
            }
            if (isQuote(ch)) {
                inString = ch
                continue
            }
            if (isClose(ch)) {
                depth++
                continue
            }
            if (isOpen(ch)) {
                depth--
                continue
            }
            if (depth == 0 && (ch == '*' || ch == '/' || ch == '%')) {
                val left = Js.trim(expr.substring(0, i))
                val right = Js.trim(expr.substring(i + 1))
                if (left.isNotEmpty() && right.isNotEmpty()) {
                    return math(evaluate(left, scope, functions), evaluate(right, scope, functions), ch)
                }
            }
        }

        if (expr.length >= 2 && expr.startsWith("(") && expr.endsWith(")")) {
            val inner = Js.trim(expr.substring(1, expr.length - 1))
            if (inner.isEmpty()) return ListValue(emptyList(), ' ')
            if (Syntax.findCharOutsideStrings(inner, ',') != -1 || Syntax.findCharOutsideStrings(inner, ':') > 0) {
                return Syntax.parseValue(expr)
            }
            return evaluate(inner, scope, functions)
        }
        return null
    }

    private fun math(left: Value, right: Value, op: Char): Value {
        val result = performMath(left, right, op)
        if (result is MathError) {
            onError(result.code, result.message)
            return NullValue
        }
        return result as Value
    }

    private class MathError(val code: String, val message: String)

    private fun rawString(v: Value) = if (v is StringValue) v.value else Values.toCss(v)

    private fun performMath(left: Value, right: Value, op: Char): Any {
        if (op == '+' && (left is StringValue || right is StringValue)) {
            return StringValue(rawString(left) + rawString(right), false)
        }

        if (left is NumberValue && right is NumberValue) {
            var rightVal = right.value
            var unit = left.unit.ifEmpty { right.unit }
            if (left.unit.isNotEmpty() && right.unit.isNotEmpty() && left.unit != right.unit) {
                val converted = convertUnit(right.value, right.unit, left.unit)
                if (converted != null) rightVal = converted
                unit = left.unit
            }
            val result = when (op) {
                '+' -> left.value + rightVal
                '-' -> left.value - rightVal
                '*' -> {
                    if (left.unit.isNotEmpty() && right.unit.isNotEmpty()) unit = left.unit
                    left.value * rightVal
                }
                '/' -> {
                    if (rightVal == 0.0) return MathError(RicsErrorCode.DIVISION_BY_ZERO, "Division by zero")
                    if (left.unit == right.unit) unit = ""
                    left.value / rightVal
                }
                '%' -> {
                    if (rightVal == 0.0) return MathError(RicsErrorCode.DIVISION_BY_ZERO, "Modulo by zero")
                    left.value % rightVal
                }
                else -> return MathError(RicsErrorCode.TYPE_ERROR, "Unknown operator: $op")
            }
            return NumberValue(result, unit)
        }

        if (left is ColorValue && right is NumberValue && op == '*') {
            return ColorValue(
                Js.round(left.r * right.value),
                Js.round(left.g * right.value),
                Js.round(left.b * right.value),
                left.a,
            )
        }

        return MathError(RicsErrorCode.TYPE_ERROR, "Cannot perform $op on ${left.typeName} and ${right.typeName}")
    }

    private fun compare(left: Value, right: Value, op: String): Boolean {
        if (op == "==" || op == "!=") {
            val equal = valuesEqual(left, right)
            return if (op == "==") equal else !equal
        }
        if (left is NumberValue && right is NumberValue) {
            val l = left.value
            val r = convertUnit(right.value, right.unit, left.unit) ?: right.value
            return when (op) {
                "<" -> l < r
                ">" -> l > r
                "<=" -> l <= r
                ">=" -> l >= r
                else -> false
            }
        }
        if (left is StringValue && right is StringValue) {
            val c = left.value.compareTo(right.value)
            return when (op) {
                "<" -> c < 0
                ">" -> c > 0
                "<=" -> c <= 0
                ">=" -> c >= 0
                else -> false
            }
        }
        return false
    }

    private fun valuesEqual(left: Value, right: Value): Boolean {
        if (left.typeName != right.typeName) return false
        return when (left) {
            is NumberValue -> right is NumberValue && left.value == right.value && left.unit == right.unit
            is StringValue -> right is StringValue && left.value == right.value
            is BooleanValue -> right is BooleanValue && left.value == right.value
            is ColorValue -> right is ColorValue &&
                left.r == right.r && left.g == right.g && left.b == right.b && left.a == right.a
            NullValue -> true
            is ListValue -> right is ListValue && left.values.size == right.values.size &&
                left.values.indices.all { valuesEqual(left.values[it], right.values[it]) }
            is MapValue -> right is MapValue && left.entries.size == right.entries.size &&
                left.entries.all { (k, v) -> right.entries[k]?.let { valuesEqual(v, it) } == true }
        }
    }
}
