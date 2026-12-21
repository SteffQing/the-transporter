package ng.transporter.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable data class Bank(val code: String, val name: String)
@Serializable data class BanksResponse(val banks: List<Bank> = emptyList())

/** Where refunds and payouts go. The server only ever returns the last four digits. */
@Serializable
data class BankAccount(
    @SerialName("bank_code") val bankCode: String,
    @SerialName("bank_name") val bankName: String,
    val last4: String,
    @SerialName("account_name") val accountName: String,
)

/** Null until the person adds one. */
@Serializable data class BankAccountResponse(@SerialName("bank_account") val bankAccount: BankAccount? = null)

/** Money owed to this person: a refund for a booking, or a payout for a trip. */
@Serializable
data class Transfer(
    val id: Long,
    val kind: String, // refund | payout
    @SerialName("booking_id") val bookingId: String? = null,
    @SerialName("trip_id") val tripId: String? = null,
    @SerialName("amount_kobo") val amountKobo: Long,
    val status: String, // ready | requested (an admin is checking) | queued | sent
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("sent_at") val sentAt: String? = null,
    /** Why a withdrawal came back, while it can be asked for again. */
    val note: String? = null,
)

@Serializable data class TransfersResponse(val transfers: List<Transfer> = emptyList())

@Serializable
data class WithdrawResponse(
    @SerialName("withdrawn_kobo") val withdrawnKobo: Long = 0,
    val transfers: List<Transfer> = emptyList(),
)

/** What the person can withdraw now. It stays here until they ask for it. */
val List<Transfer>.readyKobo: Long get() = filter { it.status == "ready" }.sumOf { it.amountKobo }
