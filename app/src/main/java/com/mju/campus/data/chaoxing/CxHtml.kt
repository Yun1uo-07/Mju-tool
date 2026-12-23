package com.mju.campus.data.chaoxing

/**
 * 极简 HTML 工具。
 *
 * 项目里没有引入 Jsoup（离线构建，不想为几十行解析多背一个依赖），
 * 但学习通的作业 / 错题页面是服务端渲染的 HTML，只能按结构切块。
 * 这里只做三件事：按标签切块、取属性、取纯文本。
 *
 * 所有解析都写成「切到下一块为止」而不是递归匹配嵌套标签 —— 正则处理嵌套
 * 迟早会炸，切成线性片段反而稳。
 */
internal object CxHtml {

    private val TAG = Regex("<[^>]+>")
    private val SPACES = Regex("[ \\t\\u00A0]+")
    private val BLANK_LINES = Regex("\\n{2,}")

    /** 彻底剥离页面里的 `<script>` 与 `<style>`（含未闭合截断的 `<script` 尾巴），避免脚本混入题目或解析。 */
    fun stripScriptsAndStyles(html: String): String {
        if (html.isBlank()) return ""
        return html
            .replace(Regex("(?is)<script\\b[^>]*>[\\s\\S]*?</script>"), " ")
            .replace(Regex("(?is)<style\\b[^>]*>[\\s\\S]*?</style>"), " ")
            .replace(Regex("(?is)<script\\b[^>]*>[\\s\\S]*$"), " ")
            .replace(Regex("(?is)<style\\b[^>]*>[\\s\\S]*$"), " ")
    }

    /** 去标签 + 反转义 + 压空白，用于题干/答案/解析。 */
    fun text(html: String): String {
        if (html.isBlank()) return ""
        val noScript = stripScriptsAndStyles(html)
        val withBreaks = noScript
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|li|tr|h[1-6])>"), "\n")
        return unescape(withBreaks.replace(TAG, " "))
            .replace(SPACES, " ")
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(BLANK_LINES, "\n")
            .trim()
    }

    /** 取标签里的属性值，`name` 不区分大小写。 */
    fun attr(tag: String, name: String): String {
        val re = Regex("""(?i)\b${Regex.escape(name)}\s*=\s*["']([^"']*)["']""")
        return re.find(tag)?.groupValues?.getOrNull(1)?.let(::unescape).orEmpty()
    }

    /**
     * 按起始标记切块：每块从匹配处开始，到下一个匹配处之前结束。
     * [marker] 是字面量（如 `class="topic_cell"`），比正则更省心。
     */
    fun splitBlocks(html: String, marker: String): List<String> {
        if (html.isBlank() || marker.isBlank()) return emptyList()
        val out = ArrayList<String>()
        var from = html.indexOf(marker)
        while (from >= 0) {
            val next = html.indexOf(marker, from + marker.length)
            out.add(if (next > from) html.substring(from, next) else html.substring(from))
            from = next
        }
        return out
    }

    /** 取某个 class 的第一段纯文本，找不到返回空串。 */
    fun byClass(html: String, className: String): String {
        val block = firstBlockWithClass(html, className) ?: return ""
        return text(block)
    }

    /**
     * 取某个 class 对应**元素本身**的 HTML（含开闭标签）。
     *
     * 之前的实现是「从 class 出现的位置截到片段末尾」，结果
     * `short_my_answer` 会把后面的正确答案、解析一起吞进来。
     * 这里按同名标签做深度配对，截到自己的闭合标签为止。
     */
    fun firstBlockWithClass(html: String, className: String): String? = elementWithClass(html, className)

    /**
     * 精准匹配真正位于 HTML 标签 `class="..."` 属性里的独立类名（词边界），
     * 彻底杜绝 `indexOf("analysis")` 误命中 `<script>` 代码、正文单词或 `aiAnalysis` 子串。
     */
    private fun classAttrRegex(className: String): Regex {
        val escaped = Regex.escape(className)
        return Regex(
            """(?i)<[a-zA-Z][a-zA-Z0-9:-]*\b[^>]*\bclass\s*=\s*["'][^"']*(?<![a-zA-Z0-9_-])$escaped(?![a-zA-Z0-9_-])[^"']*["'][^>]*>"""
        )
    }

    fun elementWithClass(html: String, className: String): String? {
        if (html.isBlank() || className.isBlank()) return null
        val m = classAttrRegex(className).find(html) ?: return null
        val range = elementRangeAt(html, m.range.first + 1) ?: return null
        return html.substring(range.first, range.last + 1)
    }

    /** 所有同名 class 元素的纯文本（选项列表用）。 */
    fun allByClass(html: String, className: String): List<String> {
        if (html.isBlank() || className.isBlank()) return emptyList()
        val re = classAttrRegex(className)
        val out = ArrayList<String>()
        var from = 0
        while (from < html.length) {
            val m = re.find(html, from) ?: break
            val range = elementRangeAt(html, m.range.first + 1) ?: break
            out.add(text(html.substring(range.first, range.last + 1)))
            from = range.last + 1
        }
        return out.filter { it.isNotBlank() }
    }

    /** 从任意「标签内部位置」反推该元素的起止下标（用来定位 onclick 所在的卡片）。 */
    fun elementRangeAtIndex(html: String, index: Int): IntRange? = elementRangeAt(html, index)

    /** 从 class 出现位置反推元素起止下标。 */
    private fun elementRangeAt(html: String, classIdx: Int): IntRange? {
        val openStart = html.lastIndexOf('<', classIdx)
        if (openStart < 0) return null
        val openEnd = html.indexOf('>', classIdx)
        if (openEnd < 0) return null
        val openTag = html.substring(openStart, openEnd + 1)
        if (openTag.endsWith("/>")) return openStart..openEnd
        val tagName = Regex("""<\s*([a-zA-Z0-9]+)""")
            .find(openTag)?.groupValues?.getOrNull(1)?.lowercase() ?: return null
        val openRe = Regex("""(?i)<\s*$tagName\b""")
        val closeRe = Regex("""(?i)</\s*$tagName\s*>""")
        var depth = 1
        var cursor = openEnd + 1
        while (cursor < html.length) {
            val nextOpen = openRe.find(html, cursor)?.range?.first ?: Int.MAX_VALUE
            val nextClose = closeRe.find(html, cursor)?.range?.first ?: Int.MAX_VALUE
            if (nextClose == Int.MAX_VALUE) return openStart until html.length
            if (nextOpen < nextClose) {
                depth++
                cursor = nextOpen + 1
            } else {
                depth--
                val closeEnd = html.indexOf('>', nextClose).let { if (it < 0) html.length - 1 else it }
                if (depth == 0) return openStart..closeEnd
                cursor = closeEnd + 1
            }
        }
        return openStart until html.length
    }

    /** 从一段 HTML 里抠出所有链接。 */
    fun links(html: String): List<String> =
        Regex("""(?i)href\s*=\s*["']([^"']+)["']""").findAll(html)
            .mapNotNull { it.groupValues.getOrNull(1) }
            .map { unescape(it) }
            .toList()

    fun unescape(s: String): String {
        if (s.indexOf('&') < 0) return s
        var out = s
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&amp;", "&")
        out = Regex("&#x([0-9a-fA-F]+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { String(Character.toChars(it)) } ?: ""
        }
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.let { String(Character.toChars(it)) } ?: ""
        }
        return out
    }

    /** `?a=1&b=2` 里取值。 */
    fun query(url: String, key: String): String {
        val q = url.substringAfter('?', "")
        if (q.isBlank()) return ""
        for (pair in q.split('&')) {
            val i = pair.indexOf('=')
            if (i <= 0) continue
            if (pair.substring(0, i).equals(key, ignoreCase = true)) {
                return unescape(pair.substring(i + 1))
            }
        }
        return ""
    }
}
