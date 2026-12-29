/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package com.anshuman.aospa.orgupdate.domain.diff

/**
 * Lightweight O(n) syntax tokenizer for Android/AOSP source files (Kotlin, Java, C/C++, Rust,
 * Python, Shell, Makefiles, Android.bp, XML, JSON, SELinux .te/.rc).
 */
object SyntaxTokenizer {

    enum class TokenKind {
        PLAIN,
        KEYWORD,
        TYPE,
        STRING,
        COMMENT,
        NUMBER,
        ANNOTATION,
    }

    data class Token(
        val start: Int,
        val end: Int,
        val kind: TokenKind,
    )

    private enum class Language {
        C_LIKE,
        XML,
        SHELL_OR_MAKE,
        JSON,
        PLAIN,
    }

    private val C_LIKE_KEYWORDS = setOf(
        "fun", "val", "var", "class", "interface", "object", "enum", "sealed", "data",
        "override", "private", "protected", "public", "internal", "open", "abstract",
        "suspend", "inline", "companion", "import", "package", "return", "if", "else",
        "when", "for", "while", "do", "try", "catch", "finally", "throw", "null", "true",
        "false", "this", "super", "is", "in", "as", "by", "lateinit", "const", "typealias",
        "static", "final", "void", "new", "extends", "implements", "throws", "switch",
        "case", "default", "break", "continue", "struct", "union", "typedef", "namespace",
        "using", "constexpr", "template", "typename", "auto", "virtual", "explicit",
        "noexcept", "nullptr", "sizeof", "include", "define", "ifdef", "ifndef", "endif",
        "fn", "let", "mut", "pub", "impl", "trait", "match", "use", "mod", "crate", "async",
        "await", "def", "from", "with", "yield", "lambda", "elif", "pass", "None", "True",
        "False", "and", "or", "not",
    )

    private val SHELL_MAKE_KEYWORDS = setOf(
        "ifeq", "ifneq", "ifdef", "ifndef", "else", "endif", "include", "define", "endef",
        "export", "override", "if", "then", "elif", "fi", "for", "do", "done", "case",
        "esac", "while", "function", "local", "return", "exit", "allow", "neverallow",
        "type", "attribute", "on", "service", "class", "user", "group", "write", "chown",
        "chmod", "mkdir", "setprop", "start", "stop", "true", "false",
    )

    private val JSON_KEYWORDS = setOf("true", "false", "null")

    fun tokenize(line: String, filename: String): List<Token> {
        if (line.isEmpty() || line.length > 512) {
            return if (line.isEmpty()) emptyList() else listOf(Token(0, line.length, TokenKind.PLAIN))
        }
        return when (detectLanguage(filename)) {
            Language.C_LIKE -> tokenizeCLike(line)
            Language.XML -> tokenizeXml(line)
            Language.SHELL_OR_MAKE -> tokenizeShellOrMake(line)
            Language.JSON -> tokenizeJson(line)
            Language.PLAIN -> listOf(Token(0, line.length, TokenKind.PLAIN))
        }
    }

    private fun detectLanguage(filename: String): Language {
        val name = filename.substringAfterLast('/')
        val ext = name.substringAfterLast('.', "").lowercase()
        return when {
            ext in setOf("kt", "kts", "java", "c", "h", "cc", "cpp", "hpp", "cxx", "rs", "js", "ts", "go", "bp", "aidl", "hal", "py") ->
                Language.C_LIKE
            ext in setOf("xml", "html", "svg", "xsd") -> Language.XML
            ext in setOf("json", "jsonl") -> Language.JSON
            ext in setOf("mk", "sh", "bash", "rc", "te", "prop", "conf", "yaml", "yml", "toml") ||
                name == "Makefile" || name == "Android.mk" -> Language.SHELL_OR_MAKE
            else -> Language.PLAIN
        }
    }

    private fun tokenizeCLike(line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val n = line.length
        var i = 0

        while (i < n) {
            val ch = line[i]
            when {
                ch == '/' && i + 1 < n && line[i + 1] == '/' -> {
                    tokens += Token(i, n, TokenKind.COMMENT)
                    return tokens
                }
                ch == '/' && i + 1 < n && line[i + 1] == '*' -> {
                    val end = line.indexOf("*/", i + 2)
                    val next = if (end >= 0) end + 2 else n
                    tokens += Token(i, next, TokenKind.COMMENT)
                    i = next
                }
                ch == '#' -> {
                    val trimmedBefore = line.substring(0, i).isBlank()
                    if (trimmedBefore) {
                        var j = i + 1
                        while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                        val word = line.substring(i + 1, j)
                        if (word in C_LIKE_KEYWORDS) {
                            tokens += Token(i, j, TokenKind.ANNOTATION)
                            i = j
                        } else {
                            tokens += Token(i, n, TokenKind.COMMENT)
                            return tokens
                        }
                    } else {
                        tokens += Token(i, i + 1, TokenKind.PLAIN)
                        i++
                    }
                }
                ch == '"' || ch == '\'' -> {
                    val end = scanString(line, i, ch)
                    tokens += Token(i, end, TokenKind.STRING)
                    i = end
                }
                ch == '@' -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    tokens += Token(i, j, TokenKind.ANNOTATION)
                    i = j
                }
                ch.isDigit() -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '.' || line[j] == '_')) j++
                    tokens += Token(i, j, TokenKind.NUMBER)
                    i = j
                }
                ch.isLetter() || ch == '_' -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    val word = line.substring(i, j)
                    val kind = when {
                        word in C_LIKE_KEYWORDS -> TokenKind.KEYWORD
                        word[0].isUpperCase() && word.any { it.isLowerCase() } -> TokenKind.TYPE
                        else -> TokenKind.PLAIN
                    }
                    tokens += Token(i, j, kind)
                    i = j
                }
                else -> {
                    val start = i
                    i++
                    while (i < n && !isCLikeDelimiterStart(line[i])) i++
                    tokens += Token(start, i, TokenKind.PLAIN)
                }
            }
        }
        return tokens
    }

    private fun isCLikeDelimiterStart(ch: Char): Boolean =
        ch.isLetterOrDigit() || ch == '_' || ch == '"' || ch == '\'' || ch == '/' || ch == '#' || ch == '@'

    private fun tokenizeXml(line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val n = line.length
        var i = 0
        while (i < n) {
            val ch = line[i]
            when {
                line.startsWith("<!--", i) -> {
                    val end = line.indexOf("-->", i + 4)
                    val next = if (end >= 0) end + 3 else n
                    tokens += Token(i, next, TokenKind.COMMENT)
                    i = next
                }
                ch == '<' -> {
                    var j = i + 1
                    if (j < n && (line[j] == '/' || line[j] == '?')) j++
                    while (j < n && (line[j].isLetterOrDigit() || line[j] in ":_-")) j++
                    tokens += Token(i, j, TokenKind.KEYWORD)
                    i = j
                }
                ch == '"' || ch == '\'' -> {
                    val end = scanString(line, i, ch)
                    tokens += Token(i, end, TokenKind.STRING)
                    i = end
                }
                else -> {
                    val start = i
                    i++
                    while (i < n && line[i] != '<' && line[i] != '"' && line[i] != '\'') i++
                    tokens += Token(start, i, TokenKind.PLAIN)
                }
            }
        }
        return tokens
    }

    private fun tokenizeShellOrMake(line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val n = line.length
        var i = 0
        while (i < n) {
            val ch = line[i]
            when {
                ch == '#' -> {
                    tokens += Token(i, n, TokenKind.COMMENT)
                    return tokens
                }
                ch == '"' || ch == '\'' -> {
                    val end = scanString(line, i, ch)
                    tokens += Token(i, end, TokenKind.STRING)
                    i = end
                }
                ch == '$' -> {
                    var j = i + 1
                    if (j < n && (line[j] == '(' || line[j] == '{')) {
                        val close = if (line[j] == '(') ')' else '}'
                        val end = line.indexOf(close, j + 1)
                        j = if (end >= 0) end + 1 else n
                    } else {
                        while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    }
                    tokens += Token(i, j, TokenKind.ANNOTATION)
                    i = j
                }
                ch.isLetter() || ch == '_' -> {
                    var j = i + 1
                    while (j < n && (line[j].isLetterOrDigit() || line[j] == '_')) j++
                    val word = line.substring(i, j)
                    val kind = if (word in SHELL_MAKE_KEYWORDS) TokenKind.KEYWORD else TokenKind.PLAIN
                    tokens += Token(i, j, kind)
                    i = j
                }
                else -> {
                    val start = i
                    i++
                    while (i < n && !line[i].isLetter() && line[i] != '_' && line[i] != '#' &&
                        line[i] != '"' && line[i] != '\'' && line[i] != '$'
                    ) {
                        i++
                    }
                    tokens += Token(start, i, TokenKind.PLAIN)
                }
            }
        }
        return tokens
    }

    private fun tokenizeJson(line: String): List<Token> {
        val tokens = mutableListOf<Token>()
        val n = line.length
        var i = 0
        while (i < n) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    val end = scanString(line, i, '"')
                    var k = end
                    while (k < n && line[k].isWhitespace()) k++
                    val kind = if (k < n && line[k] == ':') TokenKind.TYPE else TokenKind.STRING
                    tokens += Token(i, end, kind)
                    i = end
                }
                ch.isDigit() || (ch == '-' && i + 1 < n && line[i + 1].isDigit()) -> {
                    var j = i + 1
                    while (j < n && (line[j].isDigit() || line[j] in ".eE+-")) j++
                    tokens += Token(i, j, TokenKind.NUMBER)
                    i = j
                }
                ch.isLetter() -> {
                    var j = i + 1
                    while (j < n && line[j].isLetter()) j++
                    val word = line.substring(i, j)
                    val kind = if (word in JSON_KEYWORDS) TokenKind.KEYWORD else TokenKind.PLAIN
                    tokens += Token(i, j, kind)
                    i = j
                }
                else -> {
                    val start = i
                    i++
                    while (i < n && line[i] != '"' && !line[i].isLetterOrDigit() && line[i] != '-') i++
                    tokens += Token(start, i, TokenKind.PLAIN)
                }
            }
        }
        return tokens
    }

    private fun scanString(line: String, start: Int, quote: Char): Int {
        var i = start + 1
        val n = line.length
        while (i < n) {
            val c = line[i]
            if (c == '\\' && i + 1 < n) {
                i += 2
                continue
            }
            if (c == quote) return i + 1
            i++
        }
        return n
    }
}
