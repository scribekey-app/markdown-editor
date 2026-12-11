package app.scribekey.markdown

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Frontmatter as the parser reports it and the properties reader reads it (#2094, ADR 0056 decision 8). */
class FrontmatterTest {

    @Test
    fun `a block opened at the very start and closed by the next delimiter line`() {
        val source = "---\ntitle: Plan\n---\n# Heading"
        assertEquals(Frontmatter(bodyStart = 4, bodyEnd = 16, end = 19), frontmatterOf(source))
        assertEquals(Frontmatter(bodyStart = 4, bodyEnd = 4, end = 7), frontmatterOf("---\n---"))
        assertEquals(Frontmatter(bodyStart = 5, bodyEnd = 11, end = 15), frontmatterOf("--- \na: b\n\n---\t\nx"))
    }

    @Test
    fun `no block unless the text opens with one and closes it`() {
        listOf(
            "intro\n---\na: b\n---",
            " ---\na: b\n---",
            "----\na: b\n----",
            "---x\na: b\n---",
            "---\na: b",
            "---",
            "",
        ).forEach { assertNull(frontmatterOf(it), it) }
    }

    @Test
    fun `nothing inside frontmatter is read as Markdown`() {
        val source = "---\n# not: a heading\ntags:\n  - one\n- [ ] two\n**b**: x\n```\n---\n# Heading\n**bold**"
        val document = parseMarkdown(source)
        val inside = document.lines.filter { it.start < document.frontmatter!!.end }
        assertEquals(8, inside.size)
        assertTrue(inside.all { it.kind == BlockKind.Body }, "$inside")
        // The fence line inside does not open a fence below it.
        assertEquals(BlockKind.Heading, document.lineAt(source.indexOf("# Heading")).kind)
        assertEquals(listOf(Emphasis.Bold), document.inline.map { it.emphasis })
        assertTrue(document.inline.single().start > document.frontmatter!!.end)
    }

    @Test
    fun `a piece cut from further into a note has no frontmatter`() {
        val piece = "---\n- [ ] milk\n---\nrest"
        val document = parseMarkdown(piece, startsNote = false)
        assertNull(document.frontmatter)
        assertEquals(BlockKind.Task, document.lineAt(piece.indexOf("- [ ]")).kind)
        assertNotNull(parseMarkdown(piece).frontmatter)
        assertEquals(1, inlineHashtags("---\n#tag\n---", startsNote = false).size)
    }

    @Test
    fun `a delimiter line below the first stays what it is today`() {
        val source = "Notes\n---\n# Heading\n---\n- item"
        val document = parseMarkdown(source)
        assertNull(document.frontmatter)
        assertEquals(
            listOf(BlockKind.Body, BlockKind.Body, BlockKind.Heading, BlockKind.Body, BlockKind.Bullet),
            document.lines.map { it.kind },
        )
    }

    @Test
    fun `a window inside or after frontmatter reads as the whole does`() {
        val source = "---\nx: \"```\"\n- a\n---\n- item **b**\n```\ncode\n```"
        val whole = parseMarkdown(source)
        for (offset in source.indices) {
            val window = parseMarkdownLines(source, offset, offset)
            val line = whole.lineAt(offset)
            assertEquals(listOf(line), window.lines, "at $offset")
            assertEquals(whole.inline.filter { it.start >= line.start && it.end <= line.end }, window.inline)
            assertEquals(whole.frontmatter, window.frontmatter)
        }
    }

    @Test
    fun `tags in frontmatter are not inline tags`() {
        assertEquals(listOf("real"), inlineHashtags("---\ntopic: \"#yaml\"\n---\nA #real tag").map { it.tag })
    }

    @Test
    fun `the code block toggle leaves frontmatter alone`() {
        val source = "---\na: b\n---\nbody"
        val edit = toggleCodeBlock(source, SourceRange(5))
        assertEquals(source, edit.applyTo(source))
    }

    @Test
    fun `reads each type with offsets into the source`() {
        val source = """
            ---
            title: Standup notes
            quoted: "Standup: action items"
            single: 'it''s done'
            count: 42
            ratio: -1.5e3
            done: true
            Draft: False
            due: 2024-11-01
            created: 2024-11-01T08:50:00
            noon: 2024-11-01T12:00
            empty:
            nothing: null
            flow: [one, "two, three", 'four']
            tags:
              - scribekey
              - "quoted tag"
            aliases:
            - Plan
            ---
            Body
        """.trimIndent()
        val properties = frontmatterProperties(source)!!
        fun value(key: String) = properties.single { it.key == key }.value
        fun written(value: PropertyValue) = source.substring(value.range.start, value.range.end)

        assertEquals(
            listOf(
                "title", "quoted", "single", "count", "ratio", "done", "Draft", "due", "created", "noon", "empty",
                "nothing", "flow", "tags", "aliases",
            ),
            properties.map { it.key },
        )
        assertEquals("Standup notes", (value("title") as PropertyValue.Text).text)
        assertEquals("Standup: action items", (value("quoted") as PropertyValue.Text).text)
        assertEquals("\"Standup: action items\"", written(value("quoted")))
        assertEquals("it's done", (value("single") as PropertyValue.Text).text)
        assertEquals("42", (value("count") as PropertyValue.Number).written)
        assertEquals("-1.5e3", written(value("ratio")))
        assertEquals(true, (value("done") as PropertyValue.Checkbox).checked)
        assertEquals("true", written(value("done")))
        assertEquals(false, (value("Draft") as PropertyValue.Checkbox).checked)
        val due = PropertyValue.Date(2024, 11, 1, value("due").range)
        assertEquals(due, value("due"))
        val created = value("created") as PropertyValue.DateTime
        assertEquals(
            listOf(2024, 11, 1, 8, 50, 0),
            with(created) { listOf(date.year, date.month, date.day, hour, minute, second) },
        )
        assertEquals("2024-11-01T08:50:00", written(created))
        assertNull((value("noon") as PropertyValue.DateTime).second)
        assertTrue(value("empty") is PropertyValue.Empty)
        assertTrue(value("nothing") is PropertyValue.Empty)
        val flow = value("flow") as PropertyValue.TextList
        assertEquals(listOf("one", "two, three", "four"), flow.items.map { it.text })
        val tags = value("tags") as PropertyValue.TextList
        assertEquals(listOf("scribekey", "quoted tag"), tags.items.map { it.text })
        assertEquals("\"quoted tag\"", written(tags.items[1]))
        assertEquals(listOf("Plan"), (value("aliases") as PropertyValue.TextList).items.map { it.text })
    }

    @Test
    fun `values YAML reads as text stay text`() {
        val properties = readProperties(
            """
            version: 1.2.3
            when: 2024-02-30
            zoned: 2024-11-01T08:50:00Z
            quoted_number: "42"
            yes: yes
            url: https://example.com/a#b
            """.trimIndent(),
        )!!
        assertTrue(properties.all { it.value is PropertyValue.Text }, "$properties")
        assertEquals("https://example.com/a#b", (properties.last().value as PropertyValue.Text).text)
    }

    @Test
    fun `comments and blank lines are skipped`() {
        val properties = readProperties("# heading comment\n\ntitle: Plan # trailing\nlist: [a] # c\n")!!
        assertEquals("title" to "Plan", properties[0].let { it.key to (it.value as PropertyValue.Text).text })
        assertEquals(1, (properties[1].value as PropertyValue.TextList).items.size)
    }

    @Test
    fun `double-quoted escapes decode as the export writes them`() {
        val written = "a: \"q\\\"b\\\\s\\n\\t\\x01\\u2028\\U0001F600\""
        assertEquals(
            "q\"b\\s\n\t\u0001\u2028\uD83D\uDE00",
            (readProperties(written)!!.single().value as PropertyValue.Text).text,
        )
    }

    @Test
    fun `anything else leaves the whole block unread`() {
        listOf(
            "parent:\n  child: 1",
            "a: 1\n  b: 2",
            "a: 1\na: 2",
            "anchor: &x value",
            "alias: *x",
            "folded: >\n  text",
            "literal: |\n  text",
            "map: {a: 1}",
            "nested: [a, [b]]",
            "unclosed: \"text",
            "multi: one\n  two",
            "bad escape: \"\\q\"",
            "lone surrogate: \"\\uD800\"",
            "a: b: c",
            "- item",
            "  indented: key",
            "\"quoted key\": v",
            "list:\n  - a\n   - b",
            "list:\n  - - a",
            "list:\n  - k: v",
            "list:\n  -",
            "trailing: \"a\" b",
            "just a line",
            // A ` #` in a flow list starts a comment that eats its closing bracket.
            "tags: [a #b, c]",
            // YAML indents with spaces only.
            "\tkey: v",
            "list:\n\t- a",
            "list:\n  - a\n \t- b",
        ).forEach { assertNull(readProperties(it), it) }
    }

    @Test
    fun `an empty body reads as no properties`() {
        assertEquals(emptyList(), frontmatterProperties("---\n---\nBody"))
        assertNull(frontmatterProperties("No frontmatter"))
    }

    @Test
    fun `ticking a checkbox changes that one value`() {
        val source = "---\ndone: false\nother: true\n---\nBody"
        val done = frontmatterProperties(source)!!.first().value as PropertyValue.Checkbox
        val edit = toggleCheckbox(done, SourceRange(source.length))
        assertEquals("---\ndone: true\nother: true\n---\nBody", edit.applyTo(source))
        assertEquals(SourceRange(source.length - 1), edit.selection)
        val upper = "A: TRUE"
        val value = readProperties(upper)!!.single().value as PropertyValue.Checkbox
        assertEquals("A: FALSE", toggleCheckbox(value, SourceRange(0)).applyTo(upper))
        val capital = "A: False"
        val capitalValue = readProperties(capital)!!.single().value as PropertyValue.Checkbox
        assertEquals("A: True", toggleCheckbox(capitalValue, SourceRange(0)).applyTo(capital))
    }
}
