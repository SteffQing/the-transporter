package ng.transporter.money

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ng.transporter.model.Bank
import ng.transporter.ui.AppIcon
import ng.transporter.ui.AppTextField
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SecondaryButton
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TTouch

/** Where refunds and payouts go. One account, in the person's own name. */
@Composable
fun BankAccountScreen(onBack: () -> Unit, vm: BankAccountViewModel = hiltViewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var choosing by rememberSaveable { mutableStateOf(false) }

    ScreenColumn {
        BackButton(onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Text("Bank account", style = TText.heading, modifier = Modifier.semantics { heading() })
            Text("Refunds and payouts go here. It must be in your own name.", style = TText.body.copy(color = TColor.textMuted))
            when {
                s.loading -> {
                    SkeletonBlock(Modifier.fillMaxWidth().heightIn(min = TSize.rowMinHeight), RoundedCornerShape(TRadius.tile))
                    SkeletonBlock(Modifier.fillMaxWidth().heightIn(min = TTouch.primaryButton), RoundedCornerShape(TRadius.pill))
                }
                s.loadError != null -> {
                    ErrorText(s.loadError)
                    SecondaryButton("Try again", vm::load)
                }
                s.showForm -> {
                    Text("Bank", style = TText.bodyStrong)
                    BankField(s.bank?.name, enabled = !s.saving) { choosing = true }
                    AppTextField(
                        "Account number", s.number, vm::setNumber, Modifier.fillMaxWidth(),
                        placeholder = "10 digits", error = s.numberError != null, enabled = !s.saving,
                        keyboardType = KeyboardType.Number,
                    )
                    ErrorText(s.numberError)
                    ErrorText(s.error)
                }
                else -> s.saved?.let { account ->
                    Column(
                        Modifier.fillMaxWidth().background(TColor.leafSurface, RoundedCornerShape(TRadius.tile)).padding(TSpace.md),
                        verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
                    ) {
                        Text(account.bankName, style = TText.bodyStrong)
                        Text("•••• ${account.last4}", style = TText.price)
                        Text(account.accountName, style = TText.body)
                    }
                    s.confirmation?.let {
                        Text(it, style = TText.bodyStrong.copy(color = TColor.success), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    SecondaryButton("Change account", vm::change)
                }
            }
        }
        if (s.showForm) {
            if (s.saving) Text("Checking the name on this account", style = TText.caption, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            RaisedButton("Save account", vm::save, enabled = s.canSave || s.saving, loading = s.saving)
        }
    }
    if (choosing) {
        BankSheet(s.banks, onPick = { vm.pickBank(it); choosing = false }, onDismiss = { choosing = false })
    }
}

/** Looks like the other fields, but opens the list of banks. */
@Composable
private fun BankField(name: String?, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = TTouch.primaryButton)
            .clip(RoundedCornerShape(TRadius.card)).background(TColor.background).border(TSize.outline, TColor.border, RoundedCornerShape(TRadius.card))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = TSpace.lg, vertical = TSpace.xs)
            .testTag("field:Bank"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name ?: "Choose your bank", style = TText.body.copy(color = if (name == null) TColor.textMuted else TColor.text), modifier = Modifier.weight(1f))
        Spacer(Modifier.size(TSpace.xs))
        AppIcon(AppIcon.ChevronRight, tint = TColor.textMuted, modifier = Modifier.size(TSize.iconMedium))
    }
}

/** Every bank, with a search box on top. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BankSheet(banks: List<Bank>, onPick: (Bank) -> Unit, onDismiss: () -> Unit) {
    var query by remember { mutableStateOf("") }
    val shown = remember(banks, query) {
        val q = query.trim()
        if (q.isEmpty()) banks else banks.filter { it.name.contains(q, ignoreCase = true) }
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = TSpace.screen).padding(bottom = TSpace.lg),
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Text("Choose a bank", style = TText.price)
            AppTextField("Search banks", query, { query = it }, Modifier.fillMaxWidth(), placeholder = "Type a bank's name")
            if (shown.isEmpty()) {
                Text("No bank matches that. Check the spelling.", style = TText.body.copy(color = TColor.textMuted))
            } else {
                LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    items(shown, key = { "${it.code}:${it.name}" }) { bank ->
                        Box(
                            Modifier.fillMaxWidth().heightIn(min = TSize.avatarLarge)
                                .clickable(role = Role.Button) { onPick(bank) }.padding(vertical = TSpace.xs),
                            contentAlignment = Alignment.CenterStart,
                        ) { Text(bank.name, style = TText.body) }
                    }
                }
            }
        }
    }
}
