package com.tx24.spicyplayer.lyrics.braccato.css

/** Token kinds of CSS Syntax Level 3. */
internal enum class T {
    IDENT, FUNCTION, AT, HASH, STRING, BAD_STRING, URL, BAD_URL, DELIM, NUMBER, PERCENT, DIMENSION,
    WS, CDO, CDC, COLON, SEMI, COMMA, LBRACKET, RBRACKET, LPAREN, RPAREN, LBRACE, RBRACE, EOF,
}

/**
 * One token. [value] holds the unescaped name (ident, function, at-keyword, hash), the string or
 * url contents, the unit of a dimension, or the delimiter character.
 */
internal class Token(
    val type: T,
    val start: Int,
    val end: Int,
    val src: String,
    val value: String = "",
    val num: Double = 0.0,
    val isInt: Boolean = false,
    val isId: Boolean = false,
) {
    val text: String get() = src.substring(start, end)
    val unit: String get() = value
    fun isIdent(name: String) = type == T.IDENT && value.equals(name, ignoreCase = true)
    fun isDelim(c: Char) = type == T.DELIM && value.length == 1 && value[0] == c
    override fun toString() = "$type($text)"
}

internal class Tokenizer(input: String) {
    val src: String = preprocess(input)
    private var i = 0

    fun all(): List<Token> {
        val out = ArrayList<Token>()
        while (true) {
            val t = next()
            out.add(t)
            if (t.type == T.EOF) return out
        }
    }

    private fun at(k: Int): Char = if (k < src.length) src[k] else '\u0000'
    private fun eof(k: Int) = k >= src.length

    private fun skipComments() {
        while (at(i) == '/' && at(i + 1) == '*') {
            val close = src.indexOf("*/", i + 2)
            i = if (close < 0) src.length else close + 2
        }
    }

    fun next(): Token {
        skipComments()
        val start = i
        if (eof(i)) return Token(T.EOF, start, start, src)
        val c = src[i]
        return when {
            isWs(c) -> {
                while (!eof(i) && isWs(src[i])) i++
                Token(T.WS, start, i, src)
            }
            c == '"' || c == '\'' -> string(c)
            c == '#' -> {
                if (isName(at(i + 1)) || validEscape(i + 1)) {
                    val id = startsIdent(i + 1)
                    i++
                    val name = consumeName()
                    Token(T.HASH, start, i, src, name, isId = id)
                } else delim(start)
            }
            c == '(' -> single(T.LPAREN)
            c == ')' -> single(T.RPAREN)
            c == '[' -> single(T.LBRACKET)
            c == ']' -> single(T.RBRACKET)
            c == '{' -> single(T.LBRACE)
            c == '}' -> single(T.RBRACE)
            c == ',' -> single(T.COMMA)
            c == ':' -> single(T.COLON)
            c == ';' -> single(T.SEMI)
            c == '+' -> if (startsNumber(i)) numeric() else delim(start)
            c == '-' -> when {
                startsNumber(i) -> numeric()
                at(i + 1) == '-' && at(i + 2) == '>' -> { i += 3; Token(T.CDC, start, i, src) }
                startsIdent(i) -> identLike()
                else -> delim(start)
            }
            c == '.' -> if (startsNumber(i)) numeric() else delim(start)
            c == '<' -> if (src.startsWith("!--", i + 1)) { i += 4; Token(T.CDO, start, i, src) } else delim(start)
            c == '@' -> if (startsIdent(i + 1)) {
                i++
                val name = consumeName()
                Token(T.AT, start, i, src, name)
            } else delim(start)
            c == '\\' -> if (validEscape(i)) identLike() else delim(start)
            c in '0'..'9' -> numeric()
            isNameStart(c) -> identLike()
            else -> delim(start)
        }
    }

    private fun single(type: T): Token {
        i++
        return Token(type, i - 1, i, src)
    }

    private fun delim(start: Int): Token {
        i = start + 1
        return Token(T.DELIM, start, i, src, src[start].toString())
    }

    private fun validEscape(k: Int) = at(k) == '\\' && !eof(k + 1) && at(k + 1) != '\n'

    private fun startsIdent(k: Int): Boolean = when {
        at(k) == '-' -> isNameStart(at(k + 1)) || at(k + 1) == '-' || validEscape(k + 1)
        isNameStart(at(k)) -> true
        at(k) == '\\' -> validEscape(k)
        else -> false
    }

    private fun startsNumber(k: Int): Boolean {
        val c = at(k)
        return when (c) {
            '+', '-' -> at(k + 1) in '0'..'9' || (at(k + 1) == '.' && at(k + 2) in '0'..'9')
            '.' -> at(k + 1) in '0'..'9'
            else -> c in '0'..'9'
        }
    }

    /** Consumes an escape whose backslash is already consumed. */
    private fun consumeEscape(): String {
        if (eof(i)) return "�"
        val c = src[i]
        if (isHex(c)) {
            var n = 0
            var len = 0
            while (len < 6 && isHex(at(i))) {
                n = n * 16 + Character.digit(at(i), 16)
                i++
                len++
            }
            if (isWs(at(i)) && !eof(i)) i++
            if (n == 0 || n in 0xD800..0xDFFF || n > 0x10FFFF) return "�"
            return String(Character.toChars(n))
        }
        i++
        return c.toString()
    }

    private fun consumeName(): String {
        val sb = StringBuilder()
        while (true) {
            val c = at(i)
            if (!eof(i) && isName(c)) {
                sb.append(c)
                i++
            } else if (validEscape(i)) {
                i++
                sb.append(consumeEscape())
            } else {
                return sb.toString()
            }
        }
    }

    private fun numeric(): Token {
        val start = i
        var isInt = true
        if (at(i) == '+' || at(i) == '-') i++
        while (at(i) in '0'..'9') i++
        if (at(i) == '.' && at(i + 1) in '0'..'9') {
            isInt = false
            i++
            while (at(i) in '0'..'9') i++
        }
        if (at(i) == 'e' || at(i) == 'E') {
            val sign = at(i + 1) == '+' || at(i + 1) == '-'
            val digitAt = if (sign) i + 2 else i + 1
            if (at(digitAt) in '0'..'9') {
                isInt = false
                i = digitAt
                while (at(i) in '0'..'9') i++
            }
        }
        val num = src.substring(start, i).toDoubleOrNull() ?: 0.0
        return when {
            startsIdent(i) -> {
                val unit = consumeName()
                Token(T.DIMENSION, start, i, src, unit, num, isInt)
            }
            at(i) == '%' -> {
                i++
                Token(T.PERCENT, start, i, src, "", num, isInt)
            }
            else -> Token(T.NUMBER, start, i, src, "", num, isInt)
        }
    }

    private fun identLike(): Token {
        val start = i
        val name = consumeName()
        if (name.equals("url", ignoreCase = true) && at(i) == '(') {
            i++
            var j = i
            while (isWs(at(j)) && !eof(j)) j++
            if (at(j) == '"' || at(j) == '\'') return Token(T.FUNCTION, start, i, src, name)
            return url(start)
        }
        if (at(i) == '(') {
            i++
            return Token(T.FUNCTION, start, i, src, name)
        }
        return Token(T.IDENT, start, i, src, name)
    }

    private fun url(start: Int): Token {
        val sb = StringBuilder()
        while (isWs(at(i)) && !eof(i)) i++
        while (true) {
            if (eof(i)) return Token(T.URL, start, i, src, sb.toString())
            val c = src[i]
            when {
                c == ')' -> { i++; return Token(T.URL, start, i, src, sb.toString()) }
                isWs(c) -> {
                    while (isWs(at(i)) && !eof(i)) i++
                    if (eof(i)) return Token(T.URL, start, i, src, sb.toString())
                    if (at(i) == ')') { i++; return Token(T.URL, start, i, src, sb.toString()) }
                    return badUrl(start)
                }
                c == '"' || c == '\'' || c == '(' || isNonPrintable(c) -> return badUrl(start)
                c == '\\' -> {
                    if (validEscape(i)) {
                        i++
                        sb.append(consumeEscape())
                    } else return badUrl(start)
                }
                else -> { sb.append(c); i++ }
            }
        }
    }

    private fun badUrl(start: Int): Token {
        while (!eof(i)) {
            if (src[i] == ')') { i++; break }
            if (validEscape(i)) { i++; consumeEscape() } else i++
        }
        return Token(T.BAD_URL, start, i, src)
    }

    private fun string(quote: Char): Token {
        val start = i
        i++
        val sb = StringBuilder()
        while (true) {
            if (eof(i)) return Token(T.STRING, start, i, src, sb.toString())
            val c = src[i]
            when {
                c == quote -> { i++; return Token(T.STRING, start, i, src, sb.toString()) }
                c == '\n' -> return Token(T.BAD_STRING, start, i, src)
                c == '\\' -> {
                    if (eof(i + 1)) i++
                    else if (at(i + 1) == '\n') i += 2
                    else { i++; sb.append(consumeEscape()) }
                }
                else -> { sb.append(c); i++ }
            }
        }
    }

    companion object {
        fun preprocess(s: String): String {
            if (s.none { it == '\r' || it == '\u000c' || it == '\u0000' }) return s
            return s.replace("\r\n", "\n").replace('\r', '\n').replace('\u000c', '\n').replace('\u0000', '�')
        }

        fun isWs(c: Char) = c == ' ' || c == '\t' || c == '\n'
        fun isHex(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'
        fun isNameStart(c: Char) = c in 'a'..'z' || c in 'A'..'Z' || c == '_' || c.code >= 0x80
        fun isName(c: Char) = isNameStart(c) || c in '0'..'9' || c == '-'
        private fun isNonPrintable(c: Char) = c.code in 0..8 || c.code == 0x0B || c.code in 0x0E..0x1F || c.code == 0x7F
    }
}

/** A component value: a preserved token, a function with its arguments, or a bracketed block. */
internal sealed class CV

internal class TokCV(val t: Token) : CV() {
    override fun toString() = t.toString()
}

/** A function; [name] is lowercased, [rawName] as written. */
internal class FnCV(val rawName: String, val args: List<CV>) : CV() {
    val name: String = rawName.lowercase()
    override fun toString() = "$rawName(${cvText(args)})"
}

internal class BlockCV(val open: T, val content: List<CV>) : CV() {
    override fun toString() = cvText(listOf(this))
}

internal class CvBuilder(private val toks: List<Token>) {
    private var p = 0

    fun list(): List<CV> {
        val out = ArrayList<CV>()
        while (toks[p].type != T.EOF) out.add(one())
        return out
    }

    private fun one(): CV {
        val t = toks[p++]
        return when (t.type) {
            T.LBRACE -> BlockCV(T.LBRACE, until(T.RBRACE))
            T.LBRACKET -> BlockCV(T.LBRACKET, until(T.RBRACKET))
            T.LPAREN -> BlockCV(T.LPAREN, until(T.RPAREN))
            T.FUNCTION -> FnCV(t.src.substring(t.start, t.end - 1).let { raw -> if (raw.contains('\\')) t.value else raw }, until(T.RPAREN))
            else -> TokCV(t)
        }
    }

    private fun until(close: T): List<CV> {
        val out = ArrayList<CV>()
        while (true) {
            val t = toks[p]
            if (t.type == T.EOF) return out
            if (t.type == close) {
                p++
                return out
            }
            out.add(one())
        }
    }
}

internal fun parseComponents(text: String): List<CV> = CvBuilder(Tokenizer(text).all()).list()

internal val CV.isWs: Boolean get() = this is TokCV && t.type == T.WS
internal val CV.tok: Token? get() = (this as? TokCV)?.t
internal fun CV.isType(type: T) = this is TokCV && t.type == type
internal fun CV.isIdent(name: String) = this is TokCV && t.isIdent(name)
internal fun CV.isDelim(c: Char) = this is TokCV && t.isDelim(c)
internal val CV.identName: String? get() = (this as? TokCV)?.t?.takeIf { it.type == T.IDENT }?.value

internal fun List<CV>.trimWs(): List<CV> {
    var a = 0
    var b = size
    while (a < b && this[a].isWs) a++
    while (b > a && this[b - 1].isWs) b--
    return if (a == 0 && b == size) this else subList(a, b)
}

internal fun List<CV>.nonWs(): List<CV> = filter { !it.isWs }

internal fun List<CV>.splitTop(type: T = T.COMMA): List<List<CV>> {
    val out = ArrayList<List<CV>>()
    var start = 0
    for (k in indices) {
        if (this[k].isType(type)) {
            out.add(subList(start, k))
            start = k + 1
        }
    }
    out.add(subList(start, size))
    return out
}

/** Serializes component values back to text, whitespace runs as one space and comments dropped. */
internal fun cvText(list: List<CV>, sb: StringBuilder = StringBuilder()): String {
    for (cv in list) appendCv(cv, sb)
    return sb.toString()
}

internal fun appendCv(cv: CV, sb: StringBuilder) {
    when (cv) {
        is TokCV -> if (cv.t.type == T.WS) sb.append(' ') else sb.append(cv.t.text)
        is FnCV -> {
            sb.append(cv.rawName).append('(')
            cvText(cv.args, sb)
            sb.append(')')
        }
        is BlockCV -> {
            val (o, c) = when (cv.open) {
                T.LBRACE -> '{' to '}'
                T.LBRACKET -> '[' to ']'
                else -> '(' to ')'
            }
            sb.append(o)
            cvText(cv.content, sb)
            sb.append(c)
        }
    }
}

internal fun CV.text(): String = cvText(listOf(this))

/** Text of a value with outer whitespace trimmed. */
internal fun valueText(list: List<CV>): String = cvText(list.trimWs()).trim()

/** Whether any var() or env() appears anywhere in the value. */
internal fun hasSubstitution(list: List<CV>): Boolean = list.any { cv ->
    when (cv) {
        is FnCV -> cv.name == "var" || cv.name == "env" || hasSubstitution(cv.args)
        is BlockCV -> hasSubstitution(cv.content)
        else -> false
    }
}
