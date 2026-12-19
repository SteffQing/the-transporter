package ng.transporter.onboarding

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import ng.transporter.ui.CheckCircleArt
import ng.transporter.ui.PrimaryButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.StepProgress
import ng.transporter.ui.TColor
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText

/** Step 3/3 for passengers (design export 17, with the comma fixed, no back arrow). */
@Composable
fun DoneRiderScreen(firstName: String, onFindTrip: () -> Unit) {
    ScreenColumn {
        StepProgress(current = 3, total = 3)
        Spacer(Modifier.height(TSpace.xl))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CheckCircleArt() }
        Spacer(Modifier.height(TSpace.lg))
        Text("Done, Rider!", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(
            "You are all set, $firstName. Find a seat on a trip someone is already taking.",
            style = TText.body.copy(color = TColor.textMuted),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.weight(1f))
        PrimaryButton("Find a trip", onFindTrip)
    }
}

/** Step 4/4 for drivers after their vehicle details are saved. */
@Composable
fun DoneDriverScreen(onContinue: () -> Unit) {
    ScreenColumn {
        StepProgress(current = 4, total = 4)
        Spacer(Modifier.height(TSpace.xl))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CheckCircleArt() }
        Spacer(Modifier.height(TSpace.lg))
        Text("Done, Driver!", style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Text(
            "You're ready to post your first trip.",
            style = TText.body.copy(color = TColor.textMuted),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.weight(1f))
        PrimaryButton("Continue", onContinue)
    }
}
