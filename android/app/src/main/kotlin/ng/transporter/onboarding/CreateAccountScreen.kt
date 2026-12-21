package ng.transporter.onboarding

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.ui.AppTextField
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.RoadScreen
import ng.transporter.ui.TColor
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch
import ng.transporter.ui.TType

/** The one form of sign up. What is wrong shows under each field, once they try to go on. */
@Composable
fun CreateAccountScreen(
    onBack: () -> Unit,
    onPrivacy: () -> Unit,
    onSent: () -> Unit,
    vm: CreateAccountViewModel = hiltViewModel(),
) {
    val s by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.sent.collect { onSent() } }

    RoadScreen(
        onBack = onBack,
        footer = { RaisedButton("Email me a code", { vm.continueWithEmail() }, loading = s.loading) },
    ) {
        Text("Create your account", style = TText.heading, modifier = Modifier.semantics { heading() })
        AppTextField("Full name", s.fullName, vm::onFullName, placeholder = "Tunde Bakare", hint = "As it is on your ID", problem = s.nameProblem)
        AppTextField(
            "Email address", s.email, vm::onEmail, placeholder = "tunde@example.com", keyboardType = KeyboardType.Email,
            hint = "We'll send your code here", problem = s.emailProblem,
        )
        AppTextField(
            "Phone number", s.phone, vm::onPhone, placeholder = "0803 123 4567", keyboardType = KeyboardType.Phone,
            hint = "A Nigerian number", problem = s.phoneProblem,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("By continuing, you agree to our ", style = TText.caption)
            Text(
                "Privacy Policy",
                style = TText.caption.copy(color = TColor.primaryDeep, fontWeight = TType.bodyStrong.weight),
                modifier = Modifier.clickable(role = Role.Button, onClick = onPrivacy).heightIn(min = TTouch.min).wrapContentHeight(),
            )
        }
        ErrorText(s.error)
    }
}
