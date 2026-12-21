package ng.transporter.account

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ng.transporter.ui.BackButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction

/** A state's own emergency numbers, besides 112. */
internal class StateLine(val state: String, vararg val numbers: String)

/**
 * From the list NEMSAS (the federal emergency medical service) published on 19
 * August 2026, as printed by two outlets that agree on every digit. Numbers that
 * other copies print differently are left out: Ogun's, and Niger's second. Kept
 * in the app so it works with no connection. Check it again before each release.
 */
internal val STATE_LINES = listOf(
    StateLine("Abia", "08000000800"),
    StateLine("Adamawa", "1755", "07011111443"),
    StateLine("Akwa Ibom", "08000022322", "08000022422"),
    StateLine("Anambra", "5111", "08002200008"),
    StateLine("Bauchi", "07038636433"),
    StateLine("Bayelsa", "08002200223"),
    StateLine("Benue"),
    StateLine("Borno", "08000000033"),
    StateLine("Cross River"),
    StateLine("Delta", "07041008130", "07041008131"),
    StateLine("Ebonyi", "08086446891", "08086445736"),
    StateLine("Edo", "739", "09037999871"),
    StateLine("Ekiti", "08000606606"),
    StateLine("Enugu", "09074996090", "07066466429"),
    StateLine("FCT (Abuja)", "09157892931", "09157892932"),
    StateLine("Gombe", "07033825646"),
    StateLine("Imo"),
    StateLine("Jigawa"),
    StateLine("Kaduna", "08064111599"),
    StateLine("Kano", "09019999920", "09049999914"),
    StateLine("Katsina"),
    StateLine("Kebbi"),
    StateLine("Kogi"),
    StateLine("Kwara", "09062010001", "09062010002"),
    StateLine("Lagos", "767"),
    StateLine("Nasarawa", "08144911269"),
    StateLine("Niger", "08022422953"),
    StateLine("Ogun"),
    StateLine("Ondo", "08055300300"),
    StateLine("Osun", "08111110532", "08111110561"),
    StateLine("Oyo", "615"),
    StateLine("Plateau", "09136982496"),
    StateLine("Rivers", "09040222281", "09040222283", "09040222285"),
    StateLine("Sokoto", "07045963318", "07071765080"),
    StateLine("Taraba", "07041122777", "07041100777"),
    StateLine("Yobe", "09169981792", "08000090009"),
    StateLine("Zamfara"),
)

/** NEMSAS listed these centres as not operational, so 112 may go unanswered there. */
internal val NOT_WORKING = setOf("Benue", "Imo")

@Composable
fun EmergencyNumbersScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    ScreenColumn {
        BackButton(onBack)
        Title("Emergency numbers")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TSpace.sm)) {
            item(key = "source") {
                Text("Try 112 first. These are the states' own lines, from the federal list of August 2026.", style = TText.body.copy(color = TColor.textMuted))
            }
            items(STATE_LINES, key = { it.state }) { line ->
                Column(Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.tile)).padding(TSpace.sm)) {
                    Text(line.state, style = TText.bodyStrong, modifier = Modifier.padding(horizontal = TSpace.sm))
                    when {
                        line.state in NOT_WORKING -> Text(
                            "The call centre here was listed as not working. If 112 fails, go to the nearest police station or hospital.",
                            style = TText.caption, modifier = Modifier.padding(horizontal = TSpace.sm),
                        )
                        line.numbers.isEmpty() -> Dial("112") { context.open(it) }
                        else -> line.numbers.forEach { n -> Dial(n) { context.open(it) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun Dial(number: String, open: (Intent) -> Unit) = TextAction(
    number, { open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$number"))) },
    Modifier.semantics { contentDescription = "Call $number" },
)
