package ng.transporter.papers

/**
 * One file the server wants, with the multipart name it is sent under. [label] is
 * what the person sees and what TalkBack reads ("Front, not added").
 */
enum class PaperSlot(val label: String, val part: String, val allowsPdf: Boolean) {
    NinSlip("NIN slip", "nin_slip", true),
    Selfie("Selfie", "selfie", false),
    Licence("Front of your licence", "licence_photo", false),
    Front("Front", "photo_front", false),
    Back("Back", "photo_back", false),
    Side("Side", "photo_side", false),
    Inside("Inside", "photo_interior", false),
    Insurance("Insurance certificate", "insurance_certificate", true),
    Ownership("Proof of ownership", "ownership_proof", true),
    ;

    /** Used in file names inside the cache. */
    val key: String get() = name.lowercase()
}
