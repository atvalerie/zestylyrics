package com.tx24.spicyplayer.lyrics.braccato.rics

import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.MAX_INPUT_SIZE
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.MAX_ITERATIONS
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.MAX_OUTPUT_RULES
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.SYNTAX_ERROR
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.TIMEOUT
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.TYPE_ERROR
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.UNCLOSED_BLOCK
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.UNDEFINED_MIXIN
import com.tx24.spicyplayer.lyrics.braccato.rics.RicsErrorCode.UNDEFINED_VARIABLE
import kotlin.math.abs
import kotlin.math.min

private const val EOF = '\u0000'

private val NAMED_ARG = Regex("(\\$[\\w-]+)$WS*:$WS*(.+)", RegexOption.DOT_MATCHES_ALL)
private val FOR_HEADER = Regex(
    "from$WS+(.+?)$WS+(through|to)$WS+(.+?)(?:$WS+by$WS+(.+))?$",
    RegexOption.IGNORE_CASE,
)
private val EACH_HEADER = Regex("^in$WS+(.+)$", RegexOption.IGNORE_CASE)
private val PARENT_SPLIT = Regex("$WS*,$WS*")
private val FUNCTION_CALL = Regex("([a-zA-Z_][\\w-]*)$WS*\\(([^()]*(?:\\([^()]*\\)[^()]*)*)\\)")
private val CSS_ONLY_FUNCTIONS = Regex(
    "url|var|calc|min|max|clamp|attr|env|linear-gradient|radial-gradient|conic-gradient|" +
        "repeating-linear-gradient|repeating-radial-gradient|color|hwb|lab|lch|oklab|oklch|rgb|rgba|hsl|hsla",
    RegexOption.IGNORE_CASE,
)
private val VALUE_BUILTINS = Regex(
    "darken|lighten|saturate|desaturate|adjust-hue|rgba|mix|complement|invert|grayscale|red|green|blue|" +
        "alpha|opacity|hue|saturation|lightness|round|ceil|floor|abs|min|max|percentage|length|nth|index|" +
        "map-get|map-has-key|type-of|unit|unitless|quote|unquote|str-length|str-slice|str-index|" +
        "to-upper-case|to-lower-case|if",
    RegexOption.IGNORE_CASE,
)
private val VARIABLE_REF = Regex("\\$[\\w-]+")
private val INNER_PARENS = Regex("\\(([^()]+)\\)")
private val CSS_FUNCTION_BEFORE_PAREN = Regex(
    "(?:calc|var|min|max|clamp|url|rgb|rgba|hsl|hsla|hwb|lab|lch|oklab|oklch|color|linear-gradient|" +
        "radial-gradient|conic-gradient|attr|translateX|translateY|translateZ|translate|translate3d|rotateX|" +
        "rotateY|rotateZ|rotate|rotate3d|scaleX|scaleY|scaleZ|scale|scale3d|skewX|skewY|skew|perspective|" +
        "matrix|matrix3d|cubic-bezier|steps|drop-shadow|blur|brightness|contrast|grayscale|hue-rotate|invert|" +
        "opacity|saturate|sepia|path|polygon|circle|ellipse|inset|rect|image-set|element|paint|cross-fade|" +
        "image|symbols|counter|counters|format|local|annotation|stylistic|ornaments|styleset|" +
        "character-variant|swash|leader|target-counter|target-counters|target-text)$WS*\\z",
    RegexOption.IGNORE_CASE,
)
private val CSS_FUNCTION_START = Regex("^(calc|var|min|max|clamp)$WS*\\(", RegexOption.IGNORE_CASE)
private val SPACED_DIVISION = Regex("$WS/$WS")
private val SPACED_MATH_NO_DIVISION = Regex("$WS[+\\-*%]$WS")
private val SPACED_OPERATOR = Regex("$WS[+\\-*/%]$WS")
private val ANY_OPERATOR = Regex("[+\\-*/%]")
private val DIGIT = Regex("\\d")

private val SELECTOR_PSEUDOS = listOf(
    "hover", "focus", "active", "visited", "first-child", "last-child", "nth-child",
    "before", "after", "not", "where", "is", "has",
)
private val DECLARATION_BLOCK_AT_RULES = setOf("@font-face", "@page", "@counter-style", "@font-feature-values", "@property")

/** One compile: reads the source with a cursor, executes the language and collects CSS chunks. */
internal class RicsCompiler(private val config: RicsConfig) {
    private class CompilerError(
        val code: String,
        message: String,
        val location: RicsLocation?,
        val recorded: Boolean,
    ) : RuntimeException(message)

    private class Param(val name: String, val defaultValue: String?, val variadic: Boolean)
    private class Definition(val params: List<Param>, val body: String)
    private class Branch(val condition: String?, val block: String)
    private class ForLoop(val varName: String, val start: Double, val end: Double, val step: Double, val inclusive: Boolean, val body: String)
    private class EachLoop(val vars: List<String>, val collection: Value, val body: String)

    private var input = ""
    private var pos = 0
    private var valueStartPos = 0
    private var scope = Scope(null)
    private val mixins = HashMap<String, Definition>()
    private val functions = HashMap<String, Definition>()
    private var iterations = 0
    private var rules = 0
    private var startTime = 0L
    private val errors = ArrayList<RicsMessage>()
    private val warnings = ArrayList<RicsMessage>()
    private var output = ArrayList<String>()
    private val selectorStack = ArrayList<String>()
    private var inMixinContext = false
    private var inRulesetContext = false

    private val evaluator = Evaluator { code, message -> addError(code, message) }
    private val functionHost = object : FunctionHost {
        override fun hasFunction(name: String) = name in functions
        override fun callFunction(name: String, args: List<Value>) = executeFunction(functions.getValue(name), args)
    }

    fun compile(source: String): RicsResult {
        if (config.maxInputSize > 0 && source.length > config.maxInputSize) {
            val error = RicsMessage(MAX_INPUT_SIZE, "Input exceeds maximum size of ${config.maxInputSize} bytes")
            return RicsResult("", listOf(error), emptyList(), false)
        }
        input = source
        pos = 0
        startTime = System.currentTimeMillis()

        try {
            parseStylesheet()
        } catch (e: CompilerError) {
            if (!e.recorded) errors.add(RicsMessage(e.code, e.message ?: "", e.location))
        } catch (e: StackOverflowError) {
            errors.add(RicsMessage(SYNTAX_ERROR, "RangeError: Maximum call stack size exceeded"))
        } catch (e: Exception) {
            errors.add(RicsMessage(SYNTAX_ERROR, e.toString()))
        }

        val css = output.joinToString(if (config.minify) "" else "\n\n")
        return RicsResult(css, errors.toList(), warnings.toList(), errors.any { it.code == TIMEOUT })
    }

    private fun checkLimits() {
        if (config.maxIterations > 0 && iterations >= config.maxIterations) {
            throw CompilerError(MAX_ITERATIONS, "Maximum iterations exceeded", location(), false)
        }
        if (config.timeoutMs > 0 && System.currentTimeMillis() - startTime >= config.timeoutMs) {
            throw CompilerError(TIMEOUT, "Compilation timeout", location(), false)
        }
        if (config.maxOutputRules > 0 && rules >= config.maxOutputRules) {
            throw CompilerError(MAX_OUTPUT_RULES, "Maximum output rules exceeded", location(), false)
        }
    }

    private fun addError(code: String, message: String, start: RicsLocation? = null, end: RicsLocation? = null) {
        errors.add(RicsMessage(code, message, start, end))
        if (config.strictMode) throw CompilerError(code, message, start, true)
    }

    private fun location() = locationAt(pos)

    private fun locationAt(at: Int): RicsLocation {
        var line = 1
        var column = 0
        for (i in 0 until min(at, input.length)) {
            if (input[i] == '\n') {
                line++
                column = 0
            } else {
                column++
            }
        }
        return RicsLocation(line, column, at)
    }

    // -- Cursor --------------------------------------------

    private fun peek(offset: Int = 0): Char = input.getOrElse(pos + offset) { EOF }

    private fun charAt(i: Int): Char = input.getOrElse(i) { EOF }

    private fun slice(from: Int, to: Int): String {
        val start = min(from, input.length)
        return input.substring(start, min(to, input.length).coerceAtLeast(start))
    }

    private fun startsWithAt(text: String) = input.startsWith(text, pos)

    private fun isIdentStart(ch: Char) = ch in 'a'..'z' || ch in 'A'..'Z' || ch == '_' || ch == '-'

    private fun isIdentChar(ch: Char) = isIdentStart(ch) || ch in '0'..'9'

    private fun isLineSpace(ch: Char?) = ch == null || ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r'

    private fun skipWhitespace() {
        while (pos < input.length) {
            val ch = input[pos]
            if (ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r') {
                pos++
            } else if (ch == '/' && peek(1) == '/') {
                skipSingleLineComment()
            } else {
                break
            }
        }
    }

    private fun skipSingleLineComment() {
        while (pos < input.length && input[pos] != '\n') pos++
        if (peek() == '\n') pos++
    }

    private fun readMultiLineComment(): String {
        val start = pos
        val bang = peek(2) == '!'
        pos += 2
        while (pos < input.length) {
            if (input[pos] == '*' && peek(1) == '/') {
                pos += 2
                break
            }
            pos++
        }
        val comment = slice(start, pos)
        return if (bang || !config.minify) comment else ""
    }

    private fun readRawComment(): String {
        val start = pos
        if (peek() == '/' && peek(1) == '*') {
            pos += 2
            while (pos < input.length && !(input[pos] == '*' && peek(1) == '/')) pos++
            if (pos < input.length) pos += 2
        } else {
            pos += 2
            while (pos < input.length && input[pos] != '\n') pos++
        }
        return slice(start, pos)
    }

    private fun readIdent(): String {
        val start = pos
        while (pos < input.length && isIdentChar(input[pos])) pos++
        return slice(start, pos)
    }

    /** Reads one character (the `$` or `@`) and the identifier after it. */
    private fun readSigilIdent(): String {
        val start = pos
        pos++
        while (pos < input.length && isIdentChar(input[pos])) pos++
        return slice(start, pos)
    }

    private fun peekAtKeyword(): String {
        var i = pos
        while (i < input.length && (input[i] == '@' || isIdentChar(input[i]))) i++
        return slice(pos, i)
    }

    private fun readUntil(chars: String, allowNested: Boolean): String {
        val result = StringBuilder()
        var depth = 0
        var inString: Char? = null
        while (pos < input.length) {
            val ch = input[pos]
            if (inString != null) {
                result.append(ch)
                pos++
                if (ch == inString && charAt(pos - 2) != '\\') inString = null
                continue
            }
            if (ch == '"' || ch == '\'') {
                inString = ch
                result.append(ch)
                pos++
                continue
            }
            if (ch == '#' && peek(1) == '{') {
                result.append("#{")
                pos += 2
                var interpDepth = 1
                while (pos < input.length && interpDepth > 0) {
                    val ic = input[pos]
                    if (ic == '{') interpDepth++
                    if (ic == '}') interpDepth--
                    result.append(ic)
                    pos++
                }
                continue
            }
            if (ch == '/' && peek(1) == '*') {
                result.append(readRawComment())
                continue
            }
            if (ch == '/' && peek(1) == '/' && isLineSpace(result.lastOrNull())) {
                while (pos < input.length && input[pos] != '\n') pos++
                continue
            }
            if (allowNested) {
                if (ch == '(' || ch == '[' || ch == '{') depth++
                if (ch == ')' || ch == ']' || ch == '}') depth--
            }
            if (depth == 0 && ch in chars) break
            result.append(ch)
            pos++
        }
        return result.toString()
    }

    /** The text inside the `{ }` at the cursor, braces in strings and comments ignored. */
    private fun readBlock(): String {
        if (peek() != '{') return ""
        val openPos = pos
        pos++
        var depth = 1
        val content = StringBuilder()
        var inString: Char? = null
        while (pos < input.length && depth > 0) {
            val ch = input[pos]
            if (inString != null) {
                content.append(ch)
                pos++
                if (ch == inString && charAt(pos - 2) != '\\') inString = null
                continue
            }
            if (ch == '/' && peek(1) == '*') {
                content.append(readRawComment())
                continue
            }
            if (ch == '/' && peek(1) == '/' && isLineSpace(content.lastOrNull())) {
                content.append(readRawComment())
                continue
            }
            if (ch == '"' || ch == '\'') {
                inString = ch
                content.append(ch)
                pos++
                continue
            }
            if (ch == '{') depth++
            if (ch == '}') {
                depth--
                if (depth == 0) {
                    pos++
                    break
                }
            }
            content.append(ch)
            pos++
        }
        if (depth > 0) {
            addError(UNCLOSED_BLOCK, "Unclosed block: missing closing brace", locationAt(openPos), location())
        }
        return content.toString()
    }

    private fun readArgument(): String {
        val arg = StringBuilder()
        var depth = 0
        var inString: Char? = null
        while (pos < input.length) {
            val ch = input[pos]
            if (inString != null) {
                arg.append(ch)
                pos++
                if (ch == inString && charAt(pos - 2) != '\\') inString = null
                continue
            }
            if (ch == '"' || ch == '\'') {
                inString = ch
                arg.append(ch)
                pos++
                continue
            }
            if (ch == '(') depth++
            if (ch == ')') {
                if (depth == 0) break
                depth--
            }
            if (ch == ',' && depth == 0) break
            arg.append(ch)
            pos++
        }
        return Js.trim(arg.toString())
    }

    // -- Statements --------------------------------------------

    private fun parseStylesheet() {
        while (pos < input.length) {
            checkLimits()
            skipWhitespace()
            if (pos >= input.length) break
            val ch = peek()
            when {
                ch == '@' -> parseAtRule()
                ch == '$' -> parseVariableDeclaration()
                ch == '/' && peek(1) == '*' -> readMultiLineComment().let { if (it.isNotEmpty()) output.add(it) }
                ch == '}' -> break
                ch == ';' -> pos++
                else -> parseRuleset()
            }
        }
    }

    private fun parseVariableDeclaration() {
        val name = readSigilIdent()
        skipWhitespace()
        if (peek() != ':') {
            addError(SYNTAX_ERROR, "Expected ':' after variable name $name", location())
            return
        }
        pos++
        skipWhitespace()
        val valueText = Js.trim(readUntil(";", true))
        if (peek() == ';') pos++
        scope.set(name, evaluateExpression(valueText))
    }

    private fun parseAtRule() {
        when (val keyword = readSigilIdent()) {
            "@mixin" -> parseDefinition(mixins, "mixin")
            "@function" -> parseDefinition(functions, "function")
            "@include" -> parseInclude()
            "@if" -> parseIf()
            "@for" -> parseFor()
            "@each" -> parseEach()
            "@return" -> Unit
            else -> parseNativeAtRule(keyword)
        }
    }

    private fun parseDefinition(into: MutableMap<String, Definition>, kind: String) {
        skipWhitespace()
        val name = readIdent()
        skipWhitespace()
        val params = parseParamDefinitions()
        skipWhitespace()
        if (peek() != '{') {
            addError(SYNTAX_ERROR, "Expected '{' after $kind definition", location())
            return
        }
        into[name] = Definition(params, readBlock())
    }

    private fun parseParamDefinitions(): List<Param> {
        val params = ArrayList<Param>()
        if (peek() != '(') return params
        pos++
        while (pos < input.length && peek() != ')') {
            skipWhitespace()
            if (peek() == ')') break
            if (peek() != '$') {
                pos++
                continue
            }
            val name = readSigilIdent()
            skipWhitespace()
            var variadic = false
            if (startsWithAt("...")) {
                variadic = true
                pos += 3
                skipWhitespace()
            }
            var defaultValue: String? = null
            if (peek() == ':') {
                pos++
                skipWhitespace()
                defaultValue = readParamDefault()
            }
            params.add(Param(name, defaultValue, variadic))
            skipWhitespace()
            if (peek() == ',') pos++
        }
        if (peek() == ')') pos++
        return params
    }

    private fun readParamDefault(): String {
        val start = pos
        var depth = 0
        while (pos < input.length) {
            val ch = input[pos]
            if (depth == 0 && (ch == ',' || ch == ')')) break
            if (ch == '(' || ch == '[' || ch == '{') depth++
            if (ch == ')' || ch == ']' || ch == '}') depth--
            pos++
        }
        return Js.trim(slice(start, pos))
    }

    private fun parseInclude() {
        skipWhitespace()
        val name = readIdent()
        skipWhitespace()

        val positional = ArrayList<String>()
        val named = HashMap<String, String>()
        if (peek() == '(') {
            pos++
            while (pos < input.length && peek() != ')') {
                skipWhitespace()
                if (peek() == ')') break
                val arg = readArgument()
                val match = NAMED_ARG.matchEntire(Js.trim(arg))
                if (match != null) named[match.groupValues[1]] = match.groupValues[2] else positional.add(arg)
                skipWhitespace()
                if (peek() == ',') pos++
            }
            if (peek() == ')') pos++
        }

        skipWhitespace()
        if (peek() == ';') pos++

        val mixin = mixins[name]
        if (mixin == null) {
            addError(UNDEFINED_MIXIN, "Undefined mixin: $name", location())
            return
        }
        executeMixin(mixin, positional, named)
    }

    private fun executeMixin(mixin: Definition, positional: List<String>, named: Map<String, String>) {
        val local = Scope(scope)
        var next = 0
        for (param in mixin.params) {
            if (param.variadic) {
                local.set(param.name, ListValue(positional.drop(next).map { evaluateExpression(it) }, ','))
                break
            }
            val namedValue = named[param.name]
            if (namedValue != null) {
                local.set(param.name, evaluateExpression(namedValue))
                continue
            }
            val arg = positional.getOrNull(next++)?.takeIf { it.isNotEmpty() }
                ?: param.defaultValue?.takeIf { it.isNotEmpty() }
                ?: ""
            local.set(param.name, evaluateExpression(arg))
        }

        val savedScope = scope
        val savedPos = pos
        val savedInput = input
        val savedInMixin = inMixinContext
        scope = local
        input = mixin.body
        pos = 0
        inMixinContext = true
        parseMixinBody()
        scope = savedScope
        pos = savedPos
        input = savedInput
        inMixinContext = savedInMixin
    }

    /** Statements of a mixin, or of a control block inside a ruleset: declarations, not rulesets, by default. */
    private fun parseMixinBody() {
        while (pos < input.length) {
            checkLimits()
            skipWhitespace()
            if (pos >= input.length) break
            val ch = peek()
            when {
                ch == '@' -> when (peekAtKeyword()) {
                    "@include" -> { pos += 8; parseInclude() }
                    "@if" -> { pos += 3; parseIf() }
                    "@for" -> { pos += 4; parseFor() }
                    "@each" -> { pos += 5; parseEach() }
                    else -> parseAtRule()
                }
                ch == '$' -> parseVariableDeclaration()
                ch == '/' && peek(1) == '*' -> readMultiLineComment().let { if (it.isNotEmpty()) output.add(it) }
                ch == '}' -> break
                ch == '&' || ch == '.' || ch == '[' || ch == '*' || ch == '#' || (ch == ':' && looksLikeSelector()) ->
                    parseRuleset()
                else -> {
                    val decl = parseDeclaration()
                    if (decl != null) output.add(decl) else if (peek() != '}') pos++
                }
            }
        }
    }

    private fun readIfBranches(): List<Branch> {
        skipWhitespace()
        val branches = ArrayList<Branch>()
        val first = Js.trim(readUntil("{", false))
        branches.add(Branch(first, readBlock()))
        while (true) {
            skipWhitespace()
            if (!startsWithAt("@else")) break
            pos += 5
            skipWhitespace()
            if (startsWithAt("if")) {
                pos += 2
                skipWhitespace()
                val condition = Js.trim(readUntil("{", false))
                branches.add(Branch(condition, readBlock()))
            } else if (peek() == '{') {
                branches.add(Branch(null, readBlock()))
                break
            } else {
                break
            }
        }
        return branches
    }

    private fun parseIf() {
        for (branch in readIfBranches()) {
            if (branch.condition == null || evaluateCondition(branch.condition)) {
                executeBlock(branch.block)
                break
            }
        }
    }

    /** Reads an `@for` header and body; null, after reporting it when [report], if it can't run. */
    private fun readForLoop(report: Boolean): ForLoop? {
        skipWhitespace()
        iterations++
        checkLimits()

        if (peek() != '$') {
            if (report) addError(SYNTAX_ERROR, "Expected variable in @for", location())
            return null
        }
        val varName = readSigilIdent()
        skipWhitespace()
        val rest = Js.trim(readUntil("{", false))
        val body = readBlock()

        val match = FOR_HEADER.find(rest)
        if (match == null) {
            if (report) addError(SYNTAX_ERROR, "Invalid @for syntax", location())
            return null
        }
        val g = match.groupValues
        val start = evaluateExpression(g[1])
        val end = evaluateExpression(g[3])
        val step = if (g[4].isNotEmpty()) evaluateExpression(g[4]) else NumberValue(1.0)
        if (start !is NumberValue || end !is NumberValue || step !is NumberValue) {
            if (report) addError(TYPE_ERROR, "@for requires numeric values", location())
            return null
        }
        val stepSize = abs(step.value).let { if (it == 0.0 || it.isNaN()) 1.0 else it }
        return ForLoop(varName, start.value, end.value, stepSize, g[2].lowercase() == "through", body)
    }

    private fun ForLoop.runs(i: Double): Boolean =
        if (end >= start) (if (inclusive) i <= end else i < end) else (if (inclusive) i >= end else i > end)

    private fun ForLoop.direction() = if (end >= start) 1 else -1

    private fun parseFor() {
        val loop = readForLoop(report = true) ?: return
        val local = Scope(scope)
        val saved = scope
        var i = loop.start
        while (loop.runs(i)) {
            iterations++
            checkLimits()
            local.set(loop.varName, NumberValue(i))
            scope = local
            executeBlock(loop.body)
            i += loop.step * loop.direction()
        }
        scope = saved
    }

    private fun readEachLoop(report: Boolean): EachLoop? {
        skipWhitespace()
        iterations++
        checkLimits()

        val vars = ArrayList<String>()
        while (peek() == '$') {
            vars.add(readSigilIdent())
            skipWhitespace()
            if (peek() == ',') {
                pos++
                skipWhitespace()
            }
        }
        val rest = Js.trim(readUntil("{", false))
        val body = readBlock()

        val match = EACH_HEADER.find(rest)
        if (match == null) {
            if (report) addError(SYNTAX_ERROR, "Invalid @each syntax, expected 'in'", location())
            return null
        }
        val listExpr = Js.trim(match.groupValues[1])
        val collection = when {
            listExpr.startsWith("(") && Syntax.findCharOutsideStrings(listExpr.substring(1), ':') > 0 ->
                Syntax.parseMap(listExpr)
            listExpr.startsWith("$") -> evaluateExpression(listExpr)
            else -> Syntax.parseList(listExpr)
        }
        return EachLoop(vars, collection, body)
    }

    private fun parseEach() {
        val loop = readEachLoop(report = true) ?: return
        val vars = loop.vars
        val local = Scope(scope)
        val saved = scope
        when (val collection = loop.collection) {
            is MapValue -> for ((key, value) in collection.entries) {
                iterations++
                checkLimits()
                if (vars.isNotEmpty()) local.set(vars[0], StringValue(key, false))
                if (vars.size >= 2) local.set(vars[1], value)
                scope = local
                executeBlock(loop.body)
            }
            is ListValue -> for (item in collection.values) {
                iterations++
                checkLimits()
                if (vars.size == 1) {
                    local.set(vars[0], item)
                } else if (item is ListValue && vars.size > 1) {
                    for (j in 0 until min(vars.size, item.values.size)) local.set(vars[j], item.values[j])
                }
                scope = local
                executeBlock(loop.body)
            }
            else -> {
                iterations++
                checkLimits()
                local.set(vars.firstOrNull() ?: throw UndefinedValueError(), collection)
                scope = local
                executeBlock(loop.body)
            }
        }
        scope = saved
    }

    private fun parseNativeAtRule(keyword: String) {
        skipWhitespace()
        val prelude = readUntil("{;", false)
        skipWhitespace()

        if (peek() == '{') {
            val name = interpolate(keyword)
            val head = substituteVariables(interpolate(Js.trim(prelude)))
            val openPos = pos
            pos++

            val saved = output
            output = ArrayList()
            if (keyword in DECLARATION_BLOCK_AT_RULES) parseDeclarationBlock() else parseStylesheet()

            if (peek() == '}') {
                pos++
            } else {
                addError(UNCLOSED_BLOCK, "Unclosed block: missing closing brace for \"$name $head\"", locationAt(openPos), location())
            }

            val newline = if (config.minify) "" else "\n"
            val inner = output.joinToString(newline)
            output = saved
            if (Js.trim(inner).isNotEmpty()) output.add("$name $head {$newline$inner$newline}")
        } else {
            if (peek() == ';') pos++
            output.add("${interpolate(keyword)} ${substituteVariables(interpolate(Js.trim(prelude)))};")
        }
    }

    private fun parseDeclarationBlock() {
        while (pos < input.length) {
            skipWhitespace()
            if (peek() == '}') break
            if (peek() == '/' && peek(1) == '*') {
                readMultiLineComment().let { if (it.isNotEmpty()) output.add(it) }
                continue
            }
            val decl = parseDeclaration()
            if (decl != null) output.add("  $decl;") else if (peek() != '}') pos++
        }
    }

    /** Runs [parse] with a fresh output list and returns what it wrote. */
    private inline fun captureOutput(parse: () -> Unit): List<String> {
        val saved = output
        output = ArrayList()
        parse()
        val captured = output
        output = saved
        return captured
    }

    private fun parseRuleset() {
        val selectorStart = pos
        val selectorText = readUntil("{", false)
        skipWhitespace()

        if (peek() != '{') {
            pos = selectorStart
            readUntil(";}", true)
            if (peek() == ';') pos++
            return
        }

        val openPos = pos
        pos++
        rules++
        checkLimits()

        val resolved = resolveSelectors(parseSelectors(selectorText))
        selectorStack.add(resolved.joinToString(", "))

        val declarations = ArrayList<String>()
        val nestedRules = ArrayList<String>()
        fun sort(items: List<String>) {
            for (item in items) if ('{' in item) nestedRules.add(item) else declarations.add(item)
        }

        val savedInRuleset = inRulesetContext
        inRulesetContext = true
        var closed = false

        while (pos < input.length) {
            skipWhitespace()
            if (peek() == '}') {
                pos++
                closed = true
                break
            }
            val ch = peek()

            if (ch == '/' && peek(1) == '*') {
                readMultiLineComment()
                continue
            }

            if (ch == '@') {
                when (peekAtKeyword()) {
                    "@include" -> { pos += 8; sort(captureOutput { parseInclude() }) }
                    "@if" -> { pos += 3; sort(captureOutput { parseIf() }) }
                    "@for" -> { pos += 4; sort(captureOutput { parseFor() }) }
                    "@each" -> { pos += 5; sort(captureOutput { parseEach() }) }
                    "@media", "@supports", "@container" -> nestedRules.addAll(captureOutput { parseAtRule() })
                    else -> parseAtRule()
                }
                continue
            }

            if (ch == '$') {
                parseVariableDeclaration()
                continue
            }

            if (ch == '&' || ch == '.' || ch == '[' || ch == ':' || ch == '*' ||
                (ch == '#' && peek(1) != '{') ||
                (isIdentStart(ch) && looksLikeSelector()) ||
                ((ch == '+' || ch == '>' || ch == '~') && looksLikeSelector())
            ) {
                nestedRules.addAll(captureOutput { parseRuleset() })
                continue
            }

            val decl = parseDeclaration()
            if (decl != null) declarations.add(decl) else if (peek() != '}') pos++
        }

        if (!closed) {
            addError(
                UNCLOSED_BLOCK,
                "Unclosed block: missing closing brace for \"${Js.trim(selectorText)}\"",
                locationAt(openPos),
                location(),
            )
        }

        inRulesetContext = savedInRuleset
        selectorStack.removeAt(selectorStack.size - 1)

        if (declarations.isNotEmpty()) {
            if (config.minify) {
                output.add("${resolved.joinToString(",")}{${declarations.joinToString(";")}}")
            } else {
                output.add("${resolved.joinToString(", ")} {\n  ${declarations.joinToString(";\n  ")};\n}")
            }
        }
        output.addAll(nestedRules)
    }

    /** Whether the text at the cursor reads as a nested selector rather than a declaration. */
    private fun looksLikeSelector(): Boolean {
        var i = pos
        var depth = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '#' && charAt(i + 1) == '{') {
                var interpDepth = 1
                i += 2
                while (i < input.length && interpDepth > 0) {
                    if (input[i] == '{') interpDepth++
                    if (input[i] == '}') interpDepth--
                    i++
                }
                continue
            }
            if (ch == '{') return true
            if (ch == '}' && depth == 0) return false
            if (ch == ';' && depth == 0) return false
            if (ch == ':') {
                val next = input.getOrNull(i + 1)
                if (next == null || next == ':' || next == ' ' || next in 'a'..'z' || next in 'A'..'Z') {
                    if (SELECTOR_PSEUDOS.any { input.regionMatches(i + 1, it, 0, it.length, ignoreCase = true) }) {
                        return true
                    }
                }
            }
            if (ch == '(') depth++
            if (ch == ')') depth--
            i++
        }
        return false
    }

    private fun parseSelectors(text: String): List<String> {
        val selectors = ArrayList<String>()
        val current = StringBuilder()
        var depth = 0
        for (ch in text) {
            if (ch == '(' || ch == '[') depth++
            if (ch == ')' || ch == ']') depth--
            if (ch == ',' && depth == 0) {
                Js.trim(current.toString()).let { if (it.isNotEmpty()) selectors.add(it) }
                current.setLength(0)
            } else {
                current.append(ch)
            }
        }
        Js.trim(current.toString()).let { if (it.isNotEmpty()) selectors.add(it) }
        return selectors.map { interpolate(it) }
    }

    private fun resolveSelectors(selectors: List<String>): List<String> {
        if (selectorStack.isEmpty()) return selectors
        val parents = selectorStack.last().split(PARENT_SPLIT)
        val resolved = ArrayList<String>()
        for (parent in parents) {
            for (selector in selectors) {
                resolved.add(if ('&' in selector) Js.replaceAll(selector, '&', parent) else "$parent $selector")
            }
        }
        return resolved
    }

    /** `property: value` at the cursor with the value evaluated, or null with the cursor unmoved. */
    private fun parseDeclaration(): String? {
        val propStart = pos
        val property = StringBuilder()
        var inInterp = false
        var interpDepth = 0

        while (pos < input.length) {
            val ch = input[pos]
            if (ch == '#' && peek(1) == '{') {
                inInterp = true
                interpDepth = 1
                property.append("#{")
                pos += 2
                continue
            }
            if (inInterp) {
                if (ch == '{') interpDepth++
                if (ch == '}') {
                    interpDepth--
                    if (interpDepth == 0) inInterp = false
                }
                property.append(ch)
                pos++
                continue
            }
            if (ch == ':') break
            if (ch == ';' || ch == '}' || ch == '{') {
                pos = propStart
                return null
            }
            property.append(ch)
            pos++
        }

        if (peek() != ':') return null
        pos++
        skipWhitespace()

        val name = interpolate(Js.trim(property.toString()))

        valueStartPos = pos
        val value = StringBuilder()
        var depth = 0
        inInterp = false
        interpDepth = 0

        while (pos < input.length) {
            val ch = input[pos]
            if (ch == '#' && peek(1) == '{') {
                inInterp = true
                interpDepth = 1
                value.append("#{")
                pos += 2
                continue
            }
            if (inInterp) {
                if (ch == '{') interpDepth++
                if (ch == '}') {
                    interpDepth--
                    if (interpDepth == 0) inInterp = false
                }
                value.append(ch)
                pos++
                continue
            }
            if (ch == '/' && peek(1) == '/' && isLineSpace(value.lastOrNull())) {
                while (pos < input.length && input[pos] != '\n') pos++
                continue
            }
            if (ch == '(' || ch == '[') depth++
            if (ch == ')' || ch == ']') depth--
            if ((ch == ';' || ch == '}') && depth == 0) {
                if (ch == ';') pos++
                break
            }
            value.append(ch)
            pos++
        }

        return "$name: ${processValue(Js.trim(value.toString()))}"
    }

    // -- Values --------------------------------------------

    private fun processValue(text: String): String {
        var value = interpolate(text)
        // Functions run before variables are substituted, so they receive lists and maps as values.
        value = evaluateFunctionCalls(value)
        value = substituteVariables(value)
        return evaluateMath(value)
    }

    private fun evaluateFunctionCalls(text: String): String {
        var result = text
        var changed = true
        var passes = 0
        while (changed && passes < 100) {
            changed = false
            passes++
            result = FUNCTION_CALL.replace(result) { m ->
                val match = m.value
                val name = m.groupValues[1]
                val args = m.groupValues[2]
                val builtin = VALUE_BUILTINS.matches(name)
                if (CSS_ONLY_FUNCTIONS.matches(name) && !builtin) return@replace match

                val custom = name in functions
                if (custom || builtin) {
                    try {
                        val evaluated = evaluateExpression(match)
                        if (evaluated !is NullValue) {
                            changed = true
                            return@replace Values.toCss(evaluated)
                        }
                    } catch (e: Exception) {
                        // Left as written.
                    } catch (e: StackOverflowError) {
                        // Left as written.
                    }
                }

                // A CSS function such as blur(): evaluate the functions inside its arguments.
                if (!builtin && !custom) {
                    val processed = evaluateFunctionCalls(args)
                    if (processed != args) {
                        changed = true
                        return@replace "$name($processed)"
                    }
                }
                match
            }
        }
        return result
    }

    private fun interpolate(text: String): String {
        if (!text.contains("#{")) return text
        val result = StringBuilder()
        var i = 0
        while (i < text.length) {
            if (text[i] == '#' && text.getOrNull(i + 1) == '{') {
                var depth = 1
                var j = i + 2
                while (j < text.length && depth > 0) {
                    if (text[j] == '{') depth++
                    if (text[j] == '}') depth--
                    j++
                }
                val expr = text.substring(i + 2, (j - 1).coerceAtLeast(i + 2))
                val value = evaluateExpression(expr)
                // Interpolation drops a string's quotes.
                result.append(if (value is StringValue) value.value else Values.toCss(value))
                i = j
            } else {
                result.append(text[i])
                i++
            }
        }
        return result.toString()
    }

    private fun substituteVariables(text: String): String {
        if ('$' !in text) return text
        return VARIABLE_REF.replace(text) { m ->
            val value = scope.lookup(m.value)
            if (value != null) {
                Values.toCss(value)
            } else {
                val at = valueStartPos + m.range.first
                warnings.add(
                    RicsMessage(UNDEFINED_VARIABLE, "Undefined variable: ${m.value}", locationAt(at), locationAt(at + m.value.length)),
                )
                m.value
            }
        }
    }

    private fun evaluateMath(text: String): String {
        if (looksLikeMath(text) && '(' !in text) return Values.toCss(evaluateExpression(text))

        // Parentheses that belong to CSS functions are left alone.
        return INNER_PARENS.replace(text) { m ->
            val before = text.substring(0, m.range.first)
            when {
                CSS_FUNCTION_BEFORE_PAREN.containsMatchIn(before) -> m.value
                looksLikeMath(m.groupValues[1]) -> Values.toCss(evaluateExpression(m.groupValues[1]))
                else -> m.value
            }
        }
    }

    private fun looksLikeMath(text: String): Boolean {
        if (CSS_FUNCTION_START.containsMatchIn(Js.trim(text))) return false
        val hasVariable = '$' in text

        // `/` without spaces around it is a separator, as in `font: 16px/1.5`.
        if ('/' in text && !hasVariable && !SPACED_DIVISION.containsMatchIn(text) &&
            !SPACED_MATH_NO_DIVISION.containsMatchIn(text)
        ) {
            return false
        }

        val spacedOperator = SPACED_OPERATOR.containsMatchIn(text)
        val operatorWithVariable = hasVariable && ANY_OPERATOR.containsMatchIn(text)
        return (spacedOperator || operatorWithVariable) && (DIGIT.containsMatchIn(text) || hasVariable)
    }

    private fun evaluateExpression(expr: String): Value = evaluator.evaluate(interpolate(expr), scope, functionHost)

    private fun evaluateCondition(expr: String) = Syntax.isTruthy(evaluateExpression(expr))

    private fun executeBlock(block: String) {
        val savedPos = pos
        val savedInput = input
        input = block
        pos = 0
        if (inMixinContext || inRulesetContext) parseMixinBody() else parseStylesheet()
        pos = savedPos
        input = savedInput
    }

    // -- Functions --------------------------------------------

    private fun executeFunction(fn: Definition, args: List<Value>): Value {
        val local = Scope(scope)
        for ((i, param) in fn.params.withIndex()) {
            val value = args.getOrNull(i)
                ?: param.defaultValue?.takeIf { it.isNotEmpty() }?.let { evaluateExpression(it) }
                ?: NullValue
            local.set(param.name, value)
        }
        val saved = scope
        scope = local
        val result = executeFunctionBody(fn.body)
        scope = saved
        return result
    }

    /** Runs a function body until `@return`; [NullValue] when nothing returned. */
    private fun executeFunctionBody(body: String): Value {
        val savedPos = pos
        val savedInput = input
        input = body
        pos = 0

        var result: Value = NullValue
        while (pos < input.length) {
            skipWhitespace()
            if (pos >= input.length) break

            if (peek() == '@') {
                val returned: Value? = when (peekAtKeyword()) {
                    "@return" -> {
                        pos += 7
                        skipWhitespace()
                        val expr = Js.trim(readUntil(";}", true))
                        if (peek() == ';') pos++
                        result = evaluateExpression(expr)
                        break
                    }
                    "@if" -> { pos += 3; executeIfForReturn() }
                    "@for" -> { pos += 4; executeForForReturn() }
                    "@each" -> { pos += 5; executeEachForReturn() }
                    else -> {
                        readUntil(";}", true)
                        if (peek() == ';') pos++
                        null
                    }
                }
                if (returned != null) {
                    result = returned
                    break
                }
            } else if (peek() == '$') {
                parseVariableDeclaration()
            } else {
                readUntil(";}", true)
                if (peek() == ';') pos++
            }
        }

        pos = savedPos
        input = savedInput
        return result
    }

    private fun executeIfForReturn(): Value? {
        for (branch in readIfBranches()) {
            if (branch.condition == null || evaluateCondition(branch.condition)) {
                val result = executeFunctionBody(branch.block)
                return if (result !is NullValue) result else null
            }
        }
        return null
    }

    private fun executeForForReturn(): Value? {
        val loop = readForLoop(report = false) ?: return null
        val local = Scope(scope)
        val saved = scope
        var i = loop.start
        while (loop.runs(i)) {
            iterations++
            checkLimits()
            local.set(loop.varName, NumberValue(i))
            scope = local
            val result = executeFunctionBody(loop.body)
            if (result !is NullValue) {
                scope = saved
                return result
            }
            i += loop.step * loop.direction()
        }
        scope = saved
        return null
    }

    private fun executeEachForReturn(): Value? {
        val loop = readEachLoop(report = false) ?: return null
        val vars = loop.vars
        val local = Scope(scope)
        val saved = scope
        val collection = loop.collection
        val items: List<Pair<String?, Value>> = when (collection) {
            is MapValue -> collection.entries.map { it.key to it.value }
            is ListValue -> collection.values.map { null to it }
            else -> emptyList()
        }
        for ((key, value) in items) {
            iterations++
            checkLimits()
            if (key != null) {
                if (vars.isNotEmpty()) local.set(vars[0], StringValue(key, false))
                if (vars.size >= 2) local.set(vars[1], value)
            } else if (vars.size == 1) {
                local.set(vars[0], value)
            }
            scope = local
            val result = executeFunctionBody(loop.body)
            if (result !is NullValue) {
                scope = saved
                return result
            }
        }
        scope = saved
        return null
    }
}
