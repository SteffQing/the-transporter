package ng.transporter.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ValidationTest {
    @Test
    fun email_acceptsRealAddresses_andRejectsJunk() {
        assertTrue(OnboardingValidation.isValidEmail("ada@example.com"))
        assertTrue(OnboardingValidation.isValidEmail("  ada.obi+1@sub.example.ng "))
        assertFalse(OnboardingValidation.isValidEmail(""))
        assertFalse(OnboardingValidation.isValidEmail("ada"))
        assertFalse(OnboardingValidation.isValidEmail("ada@example"))
        assertFalse(OnboardingValidation.isValidEmail("ada@example."))
        assertFalse(OnboardingValidation.isValidEmail("@example.com"))
    }

    @Test
    fun name_isTwoToEightyCharactersAfterTrimming() {
        assertFalse(OnboardingValidation.isValidName(" A "))
        assertTrue(OnboardingValidation.isValidName("Ada"))
        assertTrue(OnboardingValidation.isValidName("Tunde Masoyinbo"))
        assertFalse(OnboardingValidation.isValidName("x".repeat(81)))
    }

    @Test
    fun phone_normalizesLocalAndInternationalNigerianNumbers() {
        assertEquals("+2348031234567", OnboardingValidation.normalizePhone("0803 123 4567"))
        assertEquals("+2348031234567", OnboardingValidation.normalizePhone("08031234567"))
        assertEquals("+2348031234567", OnboardingValidation.normalizePhone("803 123 4567"))
        assertEquals("+2348031234567", OnboardingValidation.normalizePhone("+234 803 123 4567"))
        assertEquals("+2348031234567", OnboardingValidation.normalizePhone("2348031234567"))
        assertNull(OnboardingValidation.normalizePhone(""))
        assertNull(OnboardingValidation.normalizePhone("12345"))
        assertNull(OnboardingValidation.normalizePhone("0703 123")) // too short
        assertNull(OnboardingValidation.normalizePhone("0803 123 45678")) // too long
        assertNull(OnboardingValidation.normalizePhone("+1 555 123 4567"))
    }

    @Test
    fun seats_oneThroughFourteen() {
        assertTrue(OnboardingValidation.isValidSeats(1))
        assertTrue(OnboardingValidation.isValidSeats(4))
        assertTrue(OnboardingValidation.isValidSeats(14))
        assertFalse(OnboardingValidation.isValidSeats(0))
        assertFalse(OnboardingValidation.isValidSeats(15))
        assertFalse(OnboardingValidation.isValidSeats(null))
    }

    @Test
    fun firstName_usesFirstWord_andFallsBackToThere() {
        assertEquals("Tunde", OnboardingValidation.firstName("Tunde Masoyinbo"))
        assertEquals("Ada", OnboardingValidation.firstName("  Ada  "))
        assertEquals("there", OnboardingValidation.firstName("   "))
    }

    @Test
    fun draftFirstName_andReset() {
        val draft = OnboardingDraft()
        draft.role = "driver"
        draft.fullName = "Tunde Masoyinbo"
        draft.phone = "+2348031234567"
        draft.email = "tunde@example.com"
        draft.privacyVersion = "v1"
        assertEquals("Tunde", draft.firstName())
        draft.reset()
        assertEquals("rider", draft.role)
        assertEquals("there", draft.firstName())
        assertNull(draft.privacyVersion)
        assertEquals("", draft.email)
    }

    @Test
    fun destination_mapsEveryPostAuthKey() {
        assertEquals(Routes.DONE_RIDER, Routes.destination(Routes.NEXT_DONE_RIDER))
        assertEquals(Routes.DRIVER_ID, Routes.destination(Routes.NEXT_DRIVER_ID))
        assertEquals(Routes.RIDER_HOME, Routes.destination(Routes.NEXT_RIDER_HOME))
        assertEquals(Routes.DRIVER_HOME, Routes.destination(Routes.NEXT_DRIVER_HOME))
        assertEquals(Routes.RIDER_HOME, Routes.destination("anything-else"))
    }

    @Test
    fun countdown_formatsMinutesAndSeconds() {
        assertEquals("1:00", formatCountdown(60))
        assertEquals("0:45", formatCountdown(45))
        assertEquals("0:09", formatCountdown(9))
        assertEquals("0:00", formatCountdown(0))
    }

    @Test
    fun prefsIntroStore_startsUnseen_thenRemembers() {
        val context: android.content.Context = androidx.test.core.app.ApplicationProvider.getApplicationContext()
        val store = PrefsIntroStore(context)
        assertFalse(store.seen())
        store.markSeen()
        assertTrue(store.seen())
    }
}
