package ng.transporter.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle

/** The parts of Markdown our legal texts use. Anything else reads as a paragraph. */
sealed interface MdBlock {
    data class Heading(val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class Bullets(val items: List<String>) : MdBlock
    /** A table, read as cards: each row with the header names beside its cells. */
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
}

/**
 * Splits Markdown into blocks. A first `# title` is dropped, because the screen
 * already shows the title. Lines that wrap inside a paragraph or a bullet are joined.
 */
fun parseMarkdown(text: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val lines = text.replace("\r\n", "\n").lines()
    var i = 0
    fun isBullet(line: String) = line.trimStart().let { it.startsWith("- ") || it.startsWith("* ") }
    fun startsBlock(line: String) = line.isBlank() || line.startsWith("#") || isBullet(line) || line.trimStart().startsWith("|")
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()
        when {
            trimmed.isEmpty() -> i++
            trimmed.startsWith("#") -> {
                val level = trimmed.takeWhile { it == '#' }.length
                val words = trimmed.drop(level).trim()
                if (!(level == 1 && blocks.isEmpty())) blocks += MdBlock.Heading(words)
                i++
            }
            trimmed.startsWith("|") -> {
                val rows = mutableListOf<List<String>>()
                while (i < lines.size && lines[i].trim().startsWith("|")) {
                    val cells = lines[i].trim().trim('|').split("|").map { it.trim() }
                    // The |---|---| line under the header.
                    if (!cells.all { c -> c.isNotEmpty() && c.all { it == '-' || it == ':' } }) rows += cells
                    i++
                }
                if (rows.isNotEmpty()) blocks += MdBlock.Table(rows.first(), rows.drop(1))
            }
            isBullet(line) -> {
                val items = mutableListOf<String>()
                while (i < lines.size && lines[i].isNotBlank()) {
                    val l = lines[i]
                    if (isBullet(l)) {
                        items += l.trimStart().drop(2).trim()
                    } else if (items.isNotEmpty() && !startsBlock(l)) {
                        items[items.lastIndex] = items.last() + " " + l.trim()
                    } else {
                        break
                    }
                    i++
                }
                blocks += MdBlock.Bullets(items)
            }
            else -> {
                val words = mutableListOf(trimmed)
                i++
                while (i < lines.size && !startsBlock(lines[i])) {
                    words += lines[i].trim()
                    i++
                }
                blocks += MdBlock.Paragraph(words.joinToString(" "))
            }
        }
    }
    return blocks
}

/** `**bold**` becomes bold; the stars go. */
fun inlineMarkdown(text: String, bold: SpanStyle): AnnotatedString = buildAnnotatedString {
    val parts = text.split("**")
    parts.forEachIndexed { index, part ->
        val opened = index % 2 == 1
        when {
            !opened -> append(part)
            index < parts.lastIndex -> withStyle(bold) { append(part) }
            else -> append("**$part") // a ** that never closes stays as typed
        }
    }
}

/** Markdown drawn with the app's type: headings, paragraphs, bullets and tables as cards. */
@Composable
fun MarkdownText(text: String, modifier: Modifier = Modifier) {
    val bold = SpanStyle(fontWeight = TType.bodyStrong.weight)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
        parseMarkdown(text).forEach { block ->
            when (block) {
                is MdBlock.Heading -> Text(
                    block.text, style = TText.lead.copy(fontWeight = TType.price.weight),
                    modifier = Modifier.padding(top = TSpace.xs).semantics { heading() },
                )
                is MdBlock.Paragraph -> Text(inlineMarkdown(block.text, bold), style = TText.body)
                is MdBlock.Bullets -> Column(verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                    block.items.forEach { item ->
                        Row(horizontalArrangement = Arrangement.spacedBy(TSpace.xs)) {
                            Text("•", style = TText.body)
                            Text(inlineMarkdown(item, bold), style = TText.body)
                        }
                    }
                }
                is MdBlock.Table -> ListGroup {
                    block.rows.forEach { row ->
                        Column(Modifier.padding(TSpace.sm), verticalArrangement = Arrangement.spacedBy(TSpace.hair)) {
                            Text(inlineMarkdown(row.firstOrNull().orEmpty(), bold), style = TText.bodyStrong)
                            row.drop(1).forEachIndexed { index, cell ->
                                val name = block.header.getOrNull(index + 1)
                                Text(inlineMarkdown(if (name != null) "$name: $cell" else cell, bold), style = TText.caption)
                            }
                        }
                    }
                }
            }
        }
    }
}
