package ng.transporter.ui

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

private val NOTICE = """
# Privacy notice

**Draft for legal review.**

This notice explains what we collect,
and why.

## What we collect

- **Account details:** your name and
  email address.
- **Location:** never stored.

| Purpose | Legal basis |
|---|---|
| Running your account | Contract |
| Keeping records | Legal obligation |
""".trimIndent()

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkdownTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun theNotice_splitsIntoHeadingsParagraphsBulletsAndATable() {
        assertEquals(
            listOf(
                MdBlock.Paragraph("**Draft for legal review.**"),
                MdBlock.Paragraph("This notice explains what we collect, and why."),
                MdBlock.Heading("What we collect"),
                MdBlock.Bullets(listOf("**Account details:** your name and email address.", "**Location:** never stored.")),
                MdBlock.Table(listOf("Purpose", "Legal basis"), listOf(listOf("Running your account", "Contract"), listOf("Keeping records", "Legal obligation"))),
            ),
            parseMarkdown(NOTICE),
        )
    }

    @Test
    fun onlyAFirstTitleIsDropped() {
        assertEquals(listOf(MdBlock.Paragraph("Hi"), MdBlock.Heading("Later")), parseMarkdown("# Title\n\nHi\n\n# Later"))
        assertEquals(listOf(MdBlock.Paragraph("Hi"), MdBlock.Heading("Title")), parseMarkdown("Hi\n\n# Title"))
    }

    @Test
    fun boldLosesItsStars_andALoneStarPairStays() {
        val bold = SpanStyle(fontWeight = FontWeight.Bold)
        val text = inlineMarkdown("a **b** c", bold)
        assertEquals("a b c", text.text)
        assertEquals(1, text.spanStyles.size)
        assertEquals("b", text.text.substring(text.spanStyles[0].start, text.spanStyles[0].end))
        assertEquals("a **b", inlineMarkdown("a **b", bold).text)
    }

    @Test
    fun theScreenShowsNoMarkdownSigns() {
        compose.setContent { TransporterTheme { MarkdownText(NOTICE) } }
        compose.onNodeWithText("What we collect").assertExists()
        compose.onNodeWithText("Privacy notice").assertDoesNotExist()
        compose.onNodeWithText("Draft for legal review.").assertExists()
        compose.onNodeWithText("Account details: your name and email address.").assertExists()
        compose.onNodeWithText("Running your account").assertExists()
        compose.onNodeWithText("Legal basis: Contract").assertExists()
        compose.onNodeWithText("|", substring = true).assertDoesNotExist()
        compose.onNodeWithText("**", substring = true).assertDoesNotExist()
        compose.onNodeWithText("## ", substring = true).assertDoesNotExist()
        assertTrue(parseMarkdown("").isEmpty())
    }
}
