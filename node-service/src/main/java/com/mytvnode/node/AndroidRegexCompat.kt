package com.mytvnode.node

import android.util.Log
import java.io.File

/**
 * 把依赖 ICU 的 Unicode 属性正则改写成显式字符范围。
 *
 * 内置运行时是 nodejs-mobile 18.20.4 的预编译 libnode，编译时没带 ICU；
 * V8 在无 ICU 构建里编译 `\p{...}` 会直接抛 SyntaxError，整个模块连求值都过不去。
 *
 * 打包时由 `scripts/android-compat.py` 改写内置源码与依赖；用户导入的源码
 * 没经过这一步，所以导入时要在设备上跑同一套替换（表与脚本保持一致）。
 */
internal object AndroidRegexCompat {

    private const val TAG = "AndroidRegexCompat"

    private val RANGES = linkedMapOf(
        """\p{L}""" to """A-Za-z\u00AA-\u02AF\u0370-\u052F\u3040-\u30FF\u4E00-\u9FFF\uAC00-\uD7AF""",
        """\p{N}""" to """0-9\u0660-\u0669\uFF10-\uFF19""",
        """\p{M}""" to """\u0300-\u036F\u1AB0-\u1AFF\u1DC0-\u1DFF\u20D0-\u20FF\uFE20-\uFE2F""",
        """\p{P}""" to """!-\/:-@\[`{-~\u3000-\u303F\uFF00-\uFFEF""",
        """\p{ID_Start}""" to
            """A-Za-z\u00AA-\u02AF\u0370-\u052F\u2160-\u2182\u3007\u3040-\u30FF\u4E00-\u9FFF\uAC00-\uD7AF""",
        """\p{ID_Continue}""" to
            """A-Za-z0-9_\u00AA-\u02AF\u0370-\u052F\u2160-\u2182\u3007""" +
            """\u0300-\u036F\u1AB0-\u1AFF\u1DC0-\u1DFF\u20D0-\u20FF""" +
            """\u3040-\u30FF\u4E00-\u9FFF\uAC00-\uD7AF""",
        """\P{ASCII}""" to """\u0080-\uFFFF""",
        """\p{Emoji_Component}""" to
            """#*0-9\u00A9\u00AE\u203C\u2049\u2122\u2139\u2194-\u2199\u21A9\u21AA""" +
            """\u231A\u231B\u2328\u23CF\u23E9-\u23FA\u24C2""" +
            """\u25AA\u25AB\u25B6\u25C0\u25FB-\u25FE\u2600-\u27BF""" +
            """\u2934\u2935\u2B05-\u2B07\u2B1B\u2B1C\u2B50\u2B55""" +
            """\u3030\u303D\u3297\u3299""",
        """\p{Extended_Pictographic}""" to
            """\u00A9\u00AE\u203C\u2049\u2122\u2139\u2194-\u2199\u21A9\u21AA""" +
            """\u231A\u231B\u2328\u23CF\u23E9-\u23F3\u23F8-\u23FA\u24C2""" +
            """\u25AA\u25AB\u25B6\u25C0\u25FB-\u25FE\u2600-\u27BF""" +
            """\u2934\u2935\u2B05-\u2B07\u2B1B\u2B1C\u2B50\u2B55""" +
            """\u3030\u303D\u3297\u3299""",
        """\p{Script=Han}""" to """\u3400-\u4DBF\u4E00-\u9FFF\uF900-\uFAFF""",
    )

    private val PAT = Regex("""\\[pP]\{[^}]*\}""")

    private val SKIP_DIRS = setOf("node_modules", ".git", "logo-pack", "logo-remote", "resources")

    data class Result(
        val changedFiles: Int = 0,
        val changedLines: Int = 0,
        /** 没有映射、无法自动改写的属性（无 ICU 下会 SyntaxError） */
        val unresolved: Map<String, Int> = emptyMap(),
    )

    fun rewrite(root: File): Result {
        var files = 0
        var lines = 0
        val missing = linkedMapOf<String, Int>()

        walk(root) { file ->
            val text = runCatching { file.readText() }.getOrNull() ?: return@walk
            if (!PAT.containsMatchIn(text)) return@walk

            val oldLines = text.split("\n")
            val newLines = oldLines.map { rewriteLine(it, missing) }
            if (newLines == oldLines) return@walk

            runCatching { file.writeText(newLines.joinToString("\n")) }
                .onFailure { Log.w(TAG, "改写失败：${file.name}", it) }
            files++
            lines += oldLines.indices.count { oldLines[it] != newLines[it] }
        }

        if (missing.isNotEmpty()) {
            Log.w(TAG, "以下正则属性无法自动改写：$missing")
        }
        return Result(files, lines, missing)
    }

    private fun walk(dir: File, onFile: (File) -> Unit) {
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.isDirectory) {
                if (child.name in SKIP_DIRS) continue
                walk(child, onFile)
            } else if (child.name.endsWith(".js") || child.name.endsWith(".mjs")) {
                onFile(child)
            }
        }
    }

    private fun rewriteLine(line: String, missing: MutableMap<String, Int>): String {
        val matches = PAT.findAll(line).toList()
        if (matches.isEmpty()) return line

        val sb = StringBuilder(line.length + 64)
        var last = 0
        for (m in matches) {
            val token = m.value
            val body = RANGES[token]
            if (body == null) {
                missing[token] = (missing[token] ?: 0) + 1
                continue
            }
            sb.append(line, last, m.range.first)
            sb.append(if (inCharClass(line, m.range.first)) body else "[$body]")
            last = m.range.last + 1
        }
        sb.append(line, last, line.length)
        return sb.toString()
    }

    /** pos 是否落在同一行的正则字符类 [...] 里（启发式，和打包脚本一致） */
    private fun inCharClass(line: String, pos: Int): Boolean {
        var i = pos - 1
        var closed = false
        while (i >= 0) {
            val ch = line[i]
            val escaped = i > 0 && line[i - 1] == '\\'
            if (!escaped) {
                when {
                    ch == ']' -> closed = true
                    ch == '[' -> return !closed
                    ch == '/' && !closed -> return false
                }
            }
            i--
        }
        return false
    }
}
