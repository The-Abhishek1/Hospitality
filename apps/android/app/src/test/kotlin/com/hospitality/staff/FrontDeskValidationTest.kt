package com.hospitality.staff

import org.junit.Assert.*
import org.junit.Test

class FrontDeskValidationTest {
    private val today = "2026-12-01"
    private fun stay() = DeskForm(checkIn = today, checkOut = "2026-12-03", type = "room-type", adults = "2", children = "0", name = "Asha Rao")
    @Test fun validBookingDoesNotRequireWhatsAppOrEmail() {
        assertNull(stayValidation(stay(), today, 3)); assertNull(guestValidation(stay(), false))
    }
    @Test fun blocksPastDatesZeroNightsAndOverCapacity() {
        assertNotNull(stayValidation(stay().copy(checkIn = "2026-11-30"), today, 3))
        assertNotNull(stayValidation(stay().copy(checkOut = today), today, 3))
        assertNotNull(stayValidation(stay().copy(children = "2"), today, 3))
        assertNotNull(stayValidation(stay().copy(adults = ""), today, 3))
        assertNotNull(stayValidation(stay().copy(checkOut = "2028-12-01"), today, 3))
    }
    @Test fun walkInStartsTodayAndOccupancyIncludesChildren() {
        assertNotNull(stayValidation(stay().copy(walkIn = true, checkIn = "2026-12-02"), today, 3))
        assertNull(stayValidation(stay().copy(walkIn = true, children = "1"), today, 3))
    }
    @Test fun returningGuestRequiresExplicitProfileSelection() {
        assertNotNull(guestValidation(stay().copy(returning = true), false))
        assertNull(guestValidation(stay().copy(returning = true, guest = "existing"), false))
    }
    @Test fun welcomePermissionRequiresPhoneAndEvidence() {
        assertNotNull(guestValidation(stay().copy(contactPermission = true), false))
        assertNotNull(guestValidation(stay().copy(contactPermission = true, phone = "+919876543210"), false))
        assertNull(guestValidation(stay().copy(contactPermission = true, phone = "+919876543210", evidence = "Asked for WhatsApp confirmation at reception"), false))
    }
    @Test fun correctedPhoneRequiresExplicitPermissionResetConfirmation() {
        val edit = stay().copy(phone = "+919876543210", reason = "Correct mistyped number")
        assertNotNull(guestValidation(edit, true, "+919111111111"))
        assertNull(guestValidation(edit.copy(confirmPhone = true), true, "+919111111111"))
        assertNotNull(guestValidation(edit.copy(confirmPhone = true, reason = ""), true, "+919111111111"))
    }
    @Test fun rejectsMalformedEmailWithoutChangingAProfile() {
        assertNotNull(guestValidation(stay().copy(email = "invalid@"), false))
        assertNull(guestValidation(stay().copy(email = "asha@example.test"), false))
    }
}
