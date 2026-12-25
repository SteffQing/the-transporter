package ng.transporter.booking

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import ng.transporter.model.CancelRule
import ng.transporter.model.PassengerBooking
import ng.transporter.model.formatNaira
import ng.transporter.model.formatTripWhen
import ng.transporter.model.parseStopTime
import ng.transporter.rider.SoftPanel
import ng.transporter.rider.routeText
import ng.transporter.ui.Art
import ng.transporter.ui.ArtImage
import ng.transporter.ui.BackButton
import ng.transporter.ui.ErrorText
import ng.transporter.ui.LivingMap
import ng.transporter.ui.MapScene
import ng.transporter.ui.RaisedButton
import ng.transporter.ui.ScreenColumn
import ng.transporter.ui.SkeletonBlock
import ng.transporter.ui.SoftButton
import ng.transporter.ui.TColor
import ng.transporter.ui.TRadius
import ng.transporter.ui.TSize
import ng.transporter.ui.TSpace
import ng.transporter.ui.TText
import ng.transporter.ui.TextAction
import java.time.Instant

private const val LOOK_AGAIN_MS = 30_000L
private const val LOOK_FOR_MONEY_MS = 8_000L
private const val SECOND_MS = 1_000L

class BookingActions(
    val onBack: () -> Unit = {},
    val onHome: () -> Unit = {},
    val onOpenMoney: () -> Unit = {},
    val onAskAgain: (PassengerBooking) -> Unit = {},
    val onRetry: () -> Unit = {},
    val onSent: () -> Unit = {},
    val onShowAccount: () -> Unit = {},
    val onCancel: () -> Unit = {},
    val onRate: (Int) -> Unit = {},
    val onShare: () -> Unit = {},
    val onStopSharing: () -> Unit = {},
)

/** One booking from the request to the boarding code. */
@Composable
fun BookingScreen(
    onBack: () -> Unit,
    onHome: () -> Unit,
    onOpenMoney: () -> Unit,
    onAskAgain: (PassengerBooking) -> Unit,
    vm: BookingViewModel = hiltViewModel(),
    // A slot, so tests never load a real map.
    map: @Composable (MapScene, Modifier) -> Unit = { scene, modifier -> LivingMap(scene, modifier) },
) {
    val s by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // Looks again on every return to the app, and keeps looking while an answer is due or the
    // car is on the road (a position the socket missed still turns up).
    LaunchedEffect(lifecycle, s.step, s.riding) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.refresh()
            while (s.step.isLive || s.riding) {
                delay(if (s.step == BookingStep.CHECKING) LOOK_FOR_MONEY_MS else LOOK_AGAIN_MS)
                vm.refresh()
            }
        }
    }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val due = parseStopTime(s.payBy)?.toInstant()?.toEpochMilli()
    LaunchedEffect(due, s.step) {
        if (due == null || !s.step.isPaying) return@LaunchedEffect
        now = System.currentTimeMillis()
        while (now < due) {
            delay(SECOND_MS)
            now = System.currentTimeMillis()
        }
        vm.refresh()
    }
    // "Updated 20 s ago" moves on by itself while the car is on the road.
    LaunchedEffect(s.riding) {
        while (s.riding) {
            now = System.currentTimeMillis()
            delay(SECOND_MS)
        }
    }
    BookingContent(
        s, Instant.ofEpochMilli(now),
        BookingActions(
            onBack, onHome, onOpenMoney, onAskAgain, { vm.refresh() }, vm::sent, vm::showAccountAgain, vm::cancel, vm::rate,
            onShare = { vm.share { url -> s.booking?.let { context.startActivity(shareIntent(shareText(it, url))) } } },
            onStopSharing = vm::stopSharing,
        ),
        map,
    )
}

internal val BookingStep.isPaying: Boolean
    get() = this == BookingStep.PAY || this == BookingStep.CHECKING || this == BookingStep.PART_PAID
private val BookingStep.isLive: Boolean get() = this == BookingStep.WAITING || isPaying

/** The whole screen from its state alone, so every step can be drawn and tested. */
@Composable
fun BookingContent(
    s: BookingState,
    now: Instant,
    actions: BookingActions,
    map: @Composable (MapScene, Modifier) -> Unit = { scene, modifier -> LivingMap(scene, modifier) },
) {
    var asking by rememberSaveable { mutableStateOf(false) }
    val b = s.booking
    // After the deadline the account must not be shown: money sent now would only come back.
    val secondsLeft = parseStopTime(s.payBy)?.let { (it.toInstant().epochSecond - now.epochSecond).coerceAtLeast(0) }
    val outOfTime = s.step.isPaying && secondsLeft == 0L

    ScreenColumn {
        BackButton(actions.onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(TSpace.md),
        ) {
            when {
                b == null && s.loading -> repeat(3) {
                    SkeletonBlock(Modifier.fillMaxWidth().height(TSize.rowMinHeight), RoundedCornerShape(TRadius.tile))
                }
                b == null -> SoftPanel(Art.Quiet, "We couldn't open your booking", s.loadError.orEmpty(), "Try again", actions.onRetry)
                else -> Step(s, b, secondsLeft, outOfTime, actions, now.toEpochMilli(), map)
            }
        }
        if (b != null) {
            ErrorText(s.cancelError)
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Footer(s, b, outOfTime, actions)
                if (s.canCancel) TextAction("Cancel booking", { asking = true }, enabled = !s.cancelling)
            }
        }
    }
    if (asking && b != null && s.canCancel) {
        CancelSheet(b, onKeep = { asking = false }, onCancel = { asking = false; actions.onCancel() })
    }
}

@Composable
private fun Step(
    s: BookingState,
    b: PassengerBooking,
    secondsLeft: Long?,
    outOfTime: Boolean,
    actions: BookingActions,
    nowMs: Long,
    map: @Composable (MapScene, Modifier) -> Unit,
) {
    val driver = b.driver.name.substringBefore(' ').ifBlank { "Your driver" }
    val seats = if (b.seats == 1) "Your seat" else "Your seats"
    val open = if (b.seats == 1) "Your seat is open" else "Your seats are open"
    when (s.step) {
        BookingStep.WAITING -> {
            Title("$driver has your request", "We'll tell you as soon as there's an answer.")
            LittleRoad(at = 0)
            Text("You pay nothing until it's approved.", style = TText.bodyStrong.copy(color = TColor.leafInk), textAlign = TextAlign.Center)
            Text(answerWords(driver), style = TText.caption, textAlign = TextAlign.Center)
            Ticket(b)
        }
        BookingStep.PAY, BookingStep.PART_PAID, BookingStep.CHECKING -> {
            when {
                outOfTime -> Title("Time is up", "We're checking if your money came in time. Please don't send it now.")
                s.step == BookingStep.PAY ->
                    Title("$seats ${if (b.seats == 1) "is" else "are"} approved", "Pay by bank transfer to keep ${if (b.seats == 1) "it" else "them"}.")
                s.step == BookingStep.PART_PAID -> Title("Almost there", null)
                else -> Title("Checking with the bank", null)
            }
            Ticket(b) { PayStub(s, secondsLeft, outOfTime, actions.onRetry) }
            if (s.step == BookingStep.PAY && !outOfTime && s.payTo != null) {
                Text("Send it in one go, from any bank app.", style = TText.caption, textAlign = TextAlign.Center)
                lateCancelWords(b.lateCancel)?.let { Text(it, style = TText.caption, textAlign = TextAlign.Center) }
            }
        }
        BookingStep.PAID -> {
            Title("You're going to ${b.alight.place}", "$seats ${if (b.seats == 1) "is" else "are"} confirmed.")
            if (s.riding) LiveDriver(s, b, nowMs, map)
            Ticket(b, stamped = true) { CodeStub(b) }
            MeetAt(b)
            if (s.canCancel) cancelNowWords(b)?.let { Text(it, style = TText.caption, textAlign = TextAlign.Center) }
            ShareTrip(s, b, actions)
        }
        BookingStep.DECLINED -> Ended("$driver can't take you this time", "You haven't paid anything. There may be another car going your way.")
        BookingStep.EXPIRED -> Ended("$driver didn't answer in time", "You haven't paid anything. There may be another car going your way.")
        BookingStep.TIME_UP -> Ended("Your time ran out", "$open to others again. If you sent any money, you get all of it back.")
        BookingStep.CANCELLED -> Ended("This booking is cancelled", listOf(routeText(b.board.place, b.alight.place), formatTripWhen(b.board.at)).filter { it.isNotBlank() }.joinToString(", "))
        BookingStep.OVER -> {
            if (b.status == "no_show") {
                Title("You missed this ride", "The driver waited at ${b.board.name} and reported it.")
            } else {
                Title("You've arrived", null)
                Rate(s, b, driver, actions.onRate)
            }
            Ticket(b)
        }
    }
    RefundNote(b, actions.onOpenMoney)
}

@Composable
private fun Title(title: String, detail: String?) {
    Column(
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(TSpace.xxs),
    ) {
        Text(title, style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        if (!detail.isNullOrBlank()) Text(detail, style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center)
    }
}

@Composable
private fun Rate(s: BookingState, b: PassengerBooking, driver: String, onRate: (Int) -> Unit) {
    var picked by rememberSaveable { mutableIntStateOf(0) }
    val given = b.myRating
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(TSpace.xs)) {
        Text(
            if (given == null) "How was your trip with $driver?" else "Thanks for rating $driver.",
            style = TText.bodyStrong, textAlign = TextAlign.Center,
        )
        Stars(given ?: picked, if (given == null && !s.rating) { n -> picked = n } else null)
        if (given == null && picked > 0) SoftButton("Send rating", { onRate(picked) }, loading = s.rating)
        if (given == null) ErrorText(s.rateError)
    }
}

@Composable
private fun Ended(title: String, detail: String) {
    ArtImage(Art.Quiet, Modifier.fillMaxWidth().padding(top = TSpace.lg).height(TSize.sheetArtHeight))
    Title(title, detail)
}

@Composable
private fun Footer(s: BookingState, b: PassengerBooking, outOfTime: Boolean, actions: BookingActions) {
    val payTo = s.payTo
    when (s.step) {
        BookingStep.WAITING, BookingStep.PAID, BookingStep.OVER -> RaisedButton("Go to Home", actions.onHome)
        BookingStep.PAY -> if (payTo != null && !outOfTime) RaisedButton("I've sent the money", actions.onSent)
        BookingStep.PART_PAID ->
            if (payTo != null && !outOfTime) RaisedButton("I've sent the ${nairaExact(payTo.missingKobo)}", actions.onSent)
        BookingStep.CHECKING -> if (!outOfTime) TextAction("See the bank details again", actions.onShowAccount)
        BookingStep.DECLINED, BookingStep.EXPIRED, BookingStep.CANCELLED -> RaisedButton("Find another ride", actions.onHome)
        BookingStep.TIME_UP -> {
            RaisedButton("Find another ride", actions.onHome)
            if (b.tripStatus == "published") {
                TextAction(if (b.seats == 1) "Ask for this seat again" else "Ask for these seats again", { actions.onAskAgain(b) })
            }
        }
    }
}

/** What happens to the money is said before they choose, not after. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CancelSheet(b: PassengerBooking, onKeep: () -> Unit, onCancel: () -> Unit) {
    val driver = b.driver.name.substringBefore(' ').ifBlank { "Your driver" }
    val one = b.seats == 1
    ModalBottomSheet(
        onDismissRequest = onKeep,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = TColor.background,
        shape = RoundedCornerShape(topStart = TRadius.sheet, topEnd = TRadius.sheet),
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = TSpace.screen).padding(bottom = TSpace.lg),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(TSpace.sm),
        ) {
            Text(
                when {
                    b.status == "pending" -> "Take back your request?"
                    one -> "Give up your seat?"
                    else -> "Give up your seats?"
                },
                style = TText.heading, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
            )
            Text(cancelWords(b, driver), style = TText.body.copy(color = TColor.textMuted), textAlign = TextAlign.Center)
            RaisedButton(if (b.status == "pending") "Keep my request" else if (one) "Keep my seat" else "Keep my seats", onKeep)
            TextAction("Yes, cancel", onCancel)
        }
    }
}

/** The late-cancellation rules in one plain line, or null when everything always comes back. */
internal fun lateCancelWords(rules: List<CancelRule>): String? {
    if (rules.isEmpty()) return null
    val parts = rules.sortedByDescending { it.withinMinutes }.map { r ->
        val time = if (r.withinMinutes % 60 == 0) (r.withinMinutes / 60).let { if (it == 1) "1 hour" else "$it hours" } else "${r.withinMinutes} minutes"
        "less than $time before pickup and you get ${if (r.refundPct == 0) "nothing" else "${r.refundPct}%"} back"
    }
    return "Cancel " + parts.joinToString(", or ") + "."
}

internal fun cancelWords(b: PassengerBooking, driver: String): String = when (b.status) {
    "pending" -> "$driver will be told. You haven't paid anything."
    "confirmed" -> {
        val back = b.cancelRefundKobo ?: b.amountKobo
        when {
            back >= b.amountKobo -> "$driver will be told. You get the full ${formatNaira(b.amountKobo)} back, and can withdraw it from Refunds and payouts."
            back == 0L -> "$driver will be told. It is too close to pickup, so you get nothing back."
            else -> "$driver will be told. Pickup is close, so you get ${nairaExact(back)} of your ${formatNaira(b.amountKobo)} back. You can withdraw it from Refunds and payouts."
        }
    }
    else -> "$driver will be told. If you've sent any money, you get all of it back and can withdraw it from Refunds and payouts."
}

/** What happens if the driver never answers: said up front, so silence isn't a mystery. */
internal fun answerWords(driver: String): String =
    "If $driver doesn't answer before the trip starts, your request ends by itself."

/** What cancelling a paid seat would cost right now, and when that changes. Null when the server didn't say. */
internal fun cancelNowWords(b: PassengerBooking): String? {
    val back = b.cancelRefundKobo ?: return null
    val now = when {
        back >= b.amountKobo -> "Plans change? Cancel now and you get the full ${formatNaira(b.amountKobo)} back."
        back == 0L -> "It's now too close to pickup to get money back if you cancel."
        else -> "Cancel now and you get ${nairaExact(back)} of your ${formatNaira(b.amountKobo)} back."
    }
    val later = if (back >= b.amountKobo) lateCancelWords(b.lateCancel) else null
    return listOfNotNull(now, later).joinToString(" ")
}

/** Someone they trust can follow the car on a web page, without the app. */
@Composable
private fun ShareTrip(s: BookingState, b: PassengerBooking, actions: BookingActions) {
    if (!s.canShare) return
    val shared = b.shareUrl != null
    Column(
        Modifier.fillMaxWidth().background(TColor.surface, RoundedCornerShape(TRadius.panel)).padding(TSpace.md),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TSpace.xs),
    ) {
        Text(if (shared) "Your trip is shared" else "Let someone follow your trip", style = TText.bodyStrong, textAlign = TextAlign.Center)
        Text(
            if (shared) "Anyone with the link sees where the car is until the trip ends."
            else "Send a link by WhatsApp or SMS. They see where the car is, without the app. It stops when the trip ends.",
            style = TText.caption, textAlign = TextAlign.Center,
        )
        SoftButton(if (shared) "Send the link again" else "Share my trip", actions.onShare, loading = s.sharing)
        if (shared) TextAction("Stop sharing", actions.onStopSharing, enabled = !s.sharing)
        ErrorText(s.shareError)
    }
}

/** What goes in the message: who they're with and how to spot the car, then the link. */
internal fun shareText(b: PassengerBooking, url: String): String {
    val driver = b.driver.name.substringBefore(' ').ifBlank { "my driver" }
    val car = listOf(b.driver.vehicle, b.driver.plateNumber).filter { it.isNotBlank() }.joinToString(", ")
    val with = if (car.isBlank()) "I'm riding with $driver." else "I'm riding with $driver in a $car."
    return "$with Follow the car live until I get to ${b.alight.place}: $url"
}

private fun shareIntent(text: String): Intent = Intent.createChooser(
    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
    "Share your trip",
)
