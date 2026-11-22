package app.scribekey.markdown

// Every spec example where the parser's counts differ from the expected HTML's (#2087), grouped by
// cause. The parser is lenient on purpose (ADR 0056): it reads what the toolbar writes and leaves the
// rest as body text. A cause headed "Possible parser bugs" is a difference that looks like a mistake
// rather than leniency; it is listed, not fixed here. An example leaves its row when the parser comes
// to agree with it, and a new difference needs a row with its reason.
internal val MARKDOWN_KNOWN_DIFFERENCES: List<Cause> = listOf(
    Cause(
        heading = "Possible parser bugs",
        reason =
            "BUG? A thematic break written with spaces (`- - -`, `* * *`) is read as a bullet: the bullet " +
            "pattern takes any `-`, `*` or `+` and a space, and nothing reads a rule",
        ids = listOf(
            "commonmark-0.31.2 #11", "commonmark-0.31.2 #51", "commonmark-0.31.2 #53",
            "commonmark-0.31.2 #54", "commonmark-0.31.2 #60", "commonmark-0.31.2 #105",
        ),
    ),
    Cause(
        heading = "Possible parser bugs",
        reason =
            "BUG? Bold or italic around inline code (`**`x`**`) loses the outer run: code is accepted first " +
            "and the overlap rule drops any run that crosses it",
        ids = listOf(
            "commonmark-0.31.2 #479", "gfm-extensions #9",
        ),
    ),
    Cause(
        heading = "Possible parser bugs",
        reason =
            "BUG? A fence on a list item's own line (`- ```) is not an opening, so its indented closing line" +
            " opens a fence that runs to the end of the text",
        ids = listOf(
            "commonmark-0.31.2 #318",
        ),
    ),
    Cause(
        heading = "Block constructs the parser leaves as body text",
        reason =
            "Setext headings are not recognised: the text and its `===` or `---` underline are body text",
        ids = listOf(
            "commonmark-0.31.2 #59", "commonmark-0.31.2 #80", "commonmark-0.31.2 #81",
            "commonmark-0.31.2 #82", "commonmark-0.31.2 #83", "commonmark-0.31.2 #84",
            "commonmark-0.31.2 #86", "commonmark-0.31.2 #89", "commonmark-0.31.2 #90",
            "commonmark-0.31.2 #91", "commonmark-0.31.2 #95", "commonmark-0.31.2 #96",
            "commonmark-0.31.2 #102", "commonmark-0.31.2 #103", "commonmark-0.31.2 #215",
        ),
    ),
    Cause(
        heading = "Block constructs the parser leaves as body text",
        reason =
            "Indented code blocks are not recognised: four spaces or a tab leave the line body text, or read" +
            " as the bullet, number or heading its own marker makes",
        ids = listOf(
            "commonmark-0.31.2 #1", "commonmark-0.31.2 #2", "commonmark-0.31.2 #3", "commonmark-0.31.2 #5",
            "commonmark-0.31.2 #7", "commonmark-0.31.2 #8", "commonmark-0.31.2 #18", "commonmark-0.31.2 #36",
            "commonmark-0.31.2 #48", "commonmark-0.31.2 #69", "commonmark-0.31.2 #85",
            "commonmark-0.31.2 #100", "commonmark-0.31.2 #107", "commonmark-0.31.2 #110",
            "commonmark-0.31.2 #111", "commonmark-0.31.2 #112", "commonmark-0.31.2 #114",
            "commonmark-0.31.2 #115", "commonmark-0.31.2 #116", "commonmark-0.31.2 #117",
            "commonmark-0.31.2 #118", "commonmark-0.31.2 #183", "commonmark-0.31.2 #184",
            "commonmark-0.31.2 #191", "commonmark-0.31.2 #211", "commonmark-0.31.2 #225",
            "commonmark-0.31.2 #231", "commonmark-0.31.2 #253", "commonmark-0.31.2 #254",
            "commonmark-0.31.2 #257", "commonmark-0.31.2 #264", "commonmark-0.31.2 #270",
            "commonmark-0.31.2 #271", "commonmark-0.31.2 #272", "commonmark-0.31.2 #273",
            "commonmark-0.31.2 #274", "commonmark-0.31.2 #286", "commonmark-0.31.2 #287",
            "commonmark-0.31.2 #288", "commonmark-0.31.2 #289", "commonmark-0.31.2 #290",
            "commonmark-0.31.2 #309", "commonmark-0.31.2 #313",
        ),
    ),
    Cause(
        heading = "Block constructs the parser leaves as body text",
        reason =
            "Tilde fences (`~~~`) are not recognised: their lines are body text, and a `~~` pair among them " +
            "reads as strikethrough",
        ids = listOf(
            "commonmark-0.31.2 #19", "commonmark-0.31.2 #120", "commonmark-0.31.2 #125",
            "commonmark-0.31.2 #139", "commonmark-0.31.2 #141", "commonmark-0.31.2 #143",
            "commonmark-0.31.2 #146",
        ),
    ),
    Cause(
        heading = "Block constructs the parser leaves as body text",
        reason =
            "Block quotes are not recognised: `>` is body text, so a heading, list or code block inside a " +
            "quote, or a list after one, is not read as the spec reads it",
        ids = listOf(
            "commonmark-0.31.2 #6", "commonmark-0.31.2 #128", "commonmark-0.31.2 #228",
            "commonmark-0.31.2 #229", "commonmark-0.31.2 #230", "commonmark-0.31.2 #232",
            "commonmark-0.31.2 #235", "commonmark-0.31.2 #236", "commonmark-0.31.2 #252",
            "commonmark-0.31.2 #259", "commonmark-0.31.2 #260", "commonmark-0.31.2 #292",
            "commonmark-0.31.2 #293",
        ),
    ),
    Cause(
        heading = "List and heading markers",
        reason =
            "A list marker with nothing after it is body text: the bullet and number patterns need a space " +
            "after the marker",
        ids = listOf(
            "commonmark-0.31.2 #278", "commonmark-0.31.2 #280", "commonmark-0.31.2 #281",
            "commonmark-0.31.2 #283", "commonmark-0.31.2 #284", "commonmark-0.31.2 #315",
        ),
    ),
    Cause(
        heading = "List and heading markers",
        reason =
            "`1)` is not a numbered marker: only a number and a full stop is read",
        ids = listOf(
            "commonmark-0.31.2 #296", "commonmark-0.31.2 #297", "commonmark-0.31.2 #302",
        ),
    ),
    Cause(
        heading = "List and heading markers",
        reason =
            "A second marker on the same line is not read: `- - foo` is one bullet, as only the first marker" +
            " is a marker",
        ids = listOf(
            "commonmark-0.31.2 #298", "commonmark-0.31.2 #299", "commonmark-0.31.2 #300",
        ),
    ),
    Cause(
        heading = "List and heading markers",
        reason =
            "A number and a full stop opens a numbered item even inside a paragraph: the line is read alone," +
            " and CommonMark lets only `1.` interrupt one",
        ids = listOf(
            "commonmark-0.31.2 #304",
        ),
    ),
    Cause(
        heading = "List and heading markers",
        reason =
            "Indentation never changes a block: a bullet indented four or more spaces is still a bullet, " +
            "where CommonMark continues the item above",
        ids = listOf(
            "commonmark-0.31.2 #238", "commonmark-0.31.2 #312",
        ),
    ),
    Cause(
        heading = "List and heading markers",
        reason =
            "A heading marker after four or more spaces is still a heading: indentation never makes a marker" +
            " into code or text",
        ids = listOf(
            "commonmark-0.31.2 #70",
        ),
    ),
    Cause(
        heading = "List and heading markers",
        reason =
            "A heading marker with nothing after it (`#` alone) is body text: the pattern needs a space " +
            "after the hashes",
        ids = listOf(
            "commonmark-0.31.2 #79",
        ),
    ),
    Cause(
        heading = "Block constructs the parser leaves as body text",
        reason =
            "Footnote definitions are not recognised: their indented lines and `*` emphasis read as in the " +
            "causes above",
        ids = listOf(
            "gfm-extensions #23",
        ),
    ),
    Cause(
        heading = "Inline formats",
        reason =
            "`*` is not an italic delimiter: italic is `_` only",
        ids = listOf(
            "commonmark-0.31.2 #15", "commonmark-0.31.2 #37", "commonmark-0.31.2 #56",
            "commonmark-0.31.2 #66", "commonmark-0.31.2 #152", "commonmark-0.31.2 #155",
            "commonmark-0.31.2 #176", "commonmark-0.31.2 #177", "commonmark-0.31.2 #188",
            "commonmark-0.31.2 #350", "commonmark-0.31.2 #355", "commonmark-0.31.2 #356",
            "commonmark-0.31.2 #369", "commonmark-0.31.2 #370", "commonmark-0.31.2 #393",
            "commonmark-0.31.2 #404", "commonmark-0.31.2 #405", "commonmark-0.31.2 #409",
            "commonmark-0.31.2 #410", "commonmark-0.31.2 #411", "commonmark-0.31.2 #412",
            "commonmark-0.31.2 #413", "commonmark-0.31.2 #414", "commonmark-0.31.2 #415",
            "commonmark-0.31.2 #416", "commonmark-0.31.2 #419", "commonmark-0.31.2 #437",
            "commonmark-0.31.2 #438", "commonmark-0.31.2 #442", "commonmark-0.31.2 #443",
            "commonmark-0.31.2 #445", "commonmark-0.31.2 #447", "commonmark-0.31.2 #461",
            "commonmark-0.31.2 #463", "commonmark-0.31.2 #467", "commonmark-0.31.2 #472",
            "commonmark-0.31.2 #478", "commonmark-0.31.2 #516", "commonmark-0.31.2 #519",
            "commonmark-0.31.2 #523", "commonmark-0.31.2 #530", "commonmark-0.31.2 #533",
            "commonmark-0.31.2 #554", "commonmark-0.31.2 #558", "commonmark-0.31.2 #559",
            "commonmark-0.31.2 #638", "commonmark-0.31.2 #639", "gfm-extensions #15",
        ),
    ),
    Cause(
        heading = "Inline formats",
        reason =
            "`__` is not a bold delimiter: bold is `**` only",
        ids = listOf(
            "commonmark-0.31.2 #382", "commonmark-0.31.2 #389", "commonmark-0.31.2 #390",
            "commonmark-0.31.2 #399", "commonmark-0.31.2 #402", "commonmark-0.31.2 #403",
            "commonmark-0.31.2 #406", "commonmark-0.31.2 #424", "commonmark-0.31.2 #425",
            "commonmark-0.31.2 #426", "commonmark-0.31.2 #452", "commonmark-0.31.2 #453",
            "commonmark-0.31.2 #456", "commonmark-0.31.2 #458", "commonmark-0.31.2 #462",
            "commonmark-0.31.2 #465", "commonmark-0.31.2 #468", "commonmark-0.31.2 #470",
        ),
    ),
    Cause(
        heading = "Inline formats",
        reason =
            "Bold holding another `*` run, in a longer run of asterisks or over a line break is not matched:" +
            " the pattern is `**`, then characters that are not `*` or a line break, then `**`",
        ids = listOf(
            "commonmark-0.31.2 #394", "commonmark-0.31.2 #395", "commonmark-0.31.2 #417",
            "commonmark-0.31.2 #418", "commonmark-0.31.2 #423", "commonmark-0.31.2 #427",
            "commonmark-0.31.2 #428", "commonmark-0.31.2 #429", "commonmark-0.31.2 #430",
            "commonmark-0.31.2 #431", "commonmark-0.31.2 #432", "commonmark-0.31.2 #433",
            "commonmark-0.31.2 #464", "commonmark-0.31.2 #466",
        ),
    ),
    Cause(
        heading = "Inline formats",
        reason =
            "Italic `_` that nests in another run, or sits beside underscores, is not matched: the pattern " +
            "is one pair of `_` around characters that are not `_`, and a word beside it rules it out",
        ids = listOf(
            "commonmark-0.31.2 #373", "commonmark-0.31.2 #376", "commonmark-0.31.2 #407",
            "commonmark-0.31.2 #408", "commonmark-0.31.2 #449", "commonmark-0.31.2 #454",
            "commonmark-0.31.2 #455", "commonmark-0.31.2 #457", "commonmark-0.31.2 #459",
            "gfm-extensions #2", "gfm-extensions #5",
        ),
    ),
    Cause(
        heading = "Inline formats",
        reason =
            "Delimiters pair without CommonMark's flanking rules: a space inside the pair, or a pair in raw " +
            "HTML, a link or an autolink, is still a run here",
        ids = listOf(
            "commonmark-0.31.2 #55", "commonmark-0.31.2 #171", "commonmark-0.31.2 #358",
            "commonmark-0.31.2 #371", "commonmark-0.31.2 #379", "commonmark-0.31.2 #380",
            "commonmark-0.31.2 #391", "commonmark-0.31.2 #392", "commonmark-0.31.2 #474",
            "commonmark-0.31.2 #476", "commonmark-0.31.2 #480",
        ),
    ),
    Cause(
        heading = "Inline formats",
        reason =
            "A code span is one pair of single backticks on one line: a double-backtick span, a span over " +
            "two lines and a backtick run that must match in length are read differently, a backslash does " +
            "not escape a backtick, and a backtick in raw HTML or an autolink still opens a span",
        ids = listOf(
            "commonmark-0.31.2 #14", "commonmark-0.31.2 #121", "commonmark-0.31.2 #330",
            "commonmark-0.31.2 #331", "commonmark-0.31.2 #335", "commonmark-0.31.2 #336",
            "commonmark-0.31.2 #337", "commonmark-0.31.2 #340", "commonmark-0.31.2 #344",
            "commonmark-0.31.2 #346", "commonmark-0.31.2 #347", "commonmark-0.31.2 #349",
            "commonmark-0.31.2 #640", "commonmark-0.31.2 #641",
        ),
    ),
    Cause(
        heading = "Inline formats",
        reason =
            "Strikethrough with one tilde (`~x~`) is not recognised: only a `~~` pair is",
        ids = listOf(
            "gfm-extensions #17",
        ),
    ),
    Cause(
        heading = "Judge limits",
        reason =
            "The expected HTML holds a raw `<pre>` block that contains rendered Markdown, and the judge " +
            "drops everything inside `<pre>`",
        ids = listOf(
            "commonmark-0.31.2 #148",
        ),
    ),
    Cause(
        heading = "Judge limits",
        reason =
            "The example's own text holds a tag the judge counts: it counts `<em>`, `<strong>` and `<del>` " +
            "in the expected HTML as text, raw HTML included",
        ids = listOf(
            "commonmark-0.31.2 #166", "commonmark-0.31.2 #167", "commonmark-0.31.2 #168",
            "commonmark-0.31.2 #616", "gfm-0.29 #652", "gfm-extensions #12",
        ),
    ),
    Cause(
        heading = "Judge limits",
        reason =
            "The expected HTML is the placeholder `<IGNORE>`, so the judge counts nothing, and the parser " +
            "reads `_A_`",
        ids = listOf(
            "gfm-extensions #20",
        ),
    ),
)
