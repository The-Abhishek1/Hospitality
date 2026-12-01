package com.hospitality.staff

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.hospitality.staff.data.*
import com.hospitality.staff.ui.FrontDeskScreen
import com.hospitality.staff.ui.HomeScreen
import com.hospitality.staff.ui.HospitalityTheme
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class FrontDeskFlowTest {
    @get:Rule val ui = createComposeRule()
    private val hotel = Hotel("hotel", "Native QA Hotel", "Asia/Kolkata", "INR")
    private val day = "2026-12-01"
    private fun session(mode: DeskMode = DeskMode.BOOKING, walkIn: Boolean = false) = DeskSession(hotel, day, mode, true,
        if(mode == DeskMode.BOOKING) EmptyJson else json("stay" to json("id" to "stay", "version" to 12, "status" to "confirmed", "source" to "direct", "check_in" to day, "check_out" to "2026-12-03", "adults" to 2, "children" to 0),
            "guest" to json("id" to "profile", "profile_version" to 7, "full_name" to "Original Guest", "phone" to "+919111111111", "email" to ""), "room" to json("id" to "room", "type_id" to "type")), walkIn)
    private fun waitReady(vm: FrontDeskViewModel) = ui.waitUntil(10_000) { !vm.state.value.loading }

    @Test fun nativeFormQuotesCustomPricesAndCreatesAReservation() {
        val repo = BookingRepository(); val vm = FrontDeskViewModel(repo); var result: DeskResult? = null; val editor = session()
        ui.setContent { HospitalityTheme { FrontDeskScreen(editor, "test", { result = it }, {}, vm) } }
        waitReady(vm)
        ui.onNodeWithText("Check availability & continue").performScrollTo().performClick()
        ui.waitUntil(10_000) { vm.state.value.step == 2 && !vm.state.value.loading }
        ui.onNodeWithText("Guest name").performScrollTo().performTextInput("Native Guest")
        ui.onNodeWithText("Confirm reservation").assertIsDisplayed().performClick()
        ui.onNodeWithText("Confirm", useUnmergedTree = true).performClick()
        ui.waitUntil(10_000) { result != null }
        assertEquals("created-stay", result!!.reservation)
        assertEquals("frontdesk_create_whatsapp", repo.lastRpc)
        assertEquals("1200.00", repo.lastArgs.text("p_quote"))
        assertFalse(repo.lastArgs.flag("p_contact_permission"))
        assertEquals("Native Guest", repo.lastArgs.text("p_guest_name"))
    }
    @Test fun interruptedSaveRetriesIdenticalCommandAndPreventsFormChanges() {
        val repo = BookingRepository(); val vm = FrontDeskViewModel(repo)
        vm.start(session()); waitReady(vm); vm.change { it.copy(name = "Native Guest") }; vm.quote()
        ui.waitUntil(10_000) { vm.state.value.step == 2 && !vm.state.value.loading }
        repo.interruptNext = true; vm.save()
        ui.waitUntil(10_000) { vm.state.value.uncertain && !vm.state.value.saving }
        val first = repo.lastArgs
        vm.change { it.copy(name = "Different guest") }
        assertEquals("Native Guest", vm.state.value.form.name)
        vm.save(); ui.waitUntil(10_000) { vm.state.value.result != null }
        assertEquals(first, repo.lastArgs)
        assertEquals(1, repo.createdRequests.size)
    }
    @Test fun walkInRetainsBookingAndExplainsDocumentBlock() {
        val repo = BookingRepository(); val vm = FrontDeskViewModel(repo)
        vm.start(session(walkIn = true)); waitReady(vm); vm.change { it.copy(name = "Walk-in Guest") }; vm.quote()
        ui.waitUntil(10_000) { vm.state.value.step == 2 && !vm.state.value.loading }
        vm.save(); ui.waitUntil(10_000) { vm.state.value.result != null }
        assertEquals("frontdesk_walk_in", repo.lastRpc)
        assertEquals(day, repo.lastArgs.text("p_in"))
        assertTrue(vm.state.value.result!!.message.contains("Required identity documents"))
        assertFalse(vm.state.value.result!!.message.contains("booked and checked in"))
    }
    @Test fun returningProfileAndItsExplicitWelcomeAgreementArePreserved() {
        val repo = BookingRepository(); val vm = FrontDeskViewModel(repo)
        vm.start(session()); waitReady(vm)
        vm.change { it.copy(returning = true) }; vm.chooseGuest("profile")
        vm.change { it.copy(contactPermission = true, evidence = "Guest requested a WhatsApp welcome at reception") }
        vm.quote(); ui.waitUntil(10_000) { vm.state.value.step == 2 && !vm.state.value.loading }
        vm.save(); ui.waitUntil(10_000) { vm.state.value.result != null }
        assertEquals("frontdesk_create_existing_guest", repo.lastRpc)
        assertEquals("profile", repo.lastArgs.text("p_guest"))
        assertTrue(repo.lastArgs.flag("p_contact_permission"))
        assertFalse(repo.lastArgs.containsKey("p_guest_name"))
    }
    @Test fun stayChangesInvalidateQuoteAndUseOriginalVersion() {
        val repo = BookingRepository(); val vm = FrontDeskViewModel(repo)
        vm.start(session(DeskMode.STAY)); waitReady(vm); vm.quote()
        ui.waitUntil(10_000) { vm.state.value.step == 2 && !vm.state.value.loading }
        assertEquals("stay", repo.quoteArgs.text("p_exclude"))
        vm.change(true) { it.copy(checkOut = "2026-12-04") }
        assertNull(vm.state.value.quote); assertEquals(1, vm.state.value.step)
        vm.quote(); ui.waitUntil(10_000) { vm.state.value.step == 2 && !vm.state.value.loading }
        vm.save(); ui.waitUntil(10_000) { vm.state.value.result != null }
        assertEquals("frontdesk_update", repo.lastRpc); assertEquals(12, repo.lastArgs.number("p_version"))
    }
    @Test fun editingPhoneNeedsConfirmationAndRecordsReasonAndVersion() {
        val repo = BookingRepository(); val vm = FrontDeskViewModel(repo)
        vm.start(session(DeskMode.GUEST))
        vm.change { it.copy(phone = "+919222222222", reason = "Correct phone from booking form") }
        vm.save(); assertNotNull(vm.state.value.error); assertEquals("", repo.lastRpc)
        vm.change { it.copy(confirmPhone = true) }; vm.save()
        ui.waitUntil(10_000) { vm.state.value.result != null }
        assertEquals("frontdesk_edit_guest", repo.lastRpc); assertEquals(7, repo.lastArgs.number("p_version"))
        assertTrue(repo.lastArgs.flag("p_confirm_phone")); assertTrue(repo.lastArgs.text("p_reason").isNotBlank())
    }
    @Test fun changingNumberClearsPriorVerificationAndWelcomeAgreement() {
        val vm = FrontDeskViewModel(BookingRepository()); vm.start(session(DeskMode.GUEST))
        vm.change { it.copy(confirmPhone = true, contactPermission = true, evidence = "Agreement for the old number") }
        vm.phone("+919333333333")
        assertFalse(vm.state.value.form.confirmPhone); assertFalse(vm.state.value.form.contactPermission)
        assertTrue(vm.state.value.form.evidence.isEmpty())
    }
    @Test fun batchCheckInReportsEachGuestAndDoesNotHideBlockedStays() {
        val repo = BookingRepository(); val vm = HomeViewModel(repo)
        ui.setContent { HospitalityTheme { HomeScreen({}, "frontdesk-test", vm) } }
        ui.waitUntil(10_000) { vm.state.value.workspace != null && !vm.state.value.loading }
        vm.selectModule(Module.GUESTS); ui.waitUntil(10_000) { vm.state.value.data.rows().size == 2 && !vm.state.value.loading }
        ui.onNodeWithText("Select guests").performScrollTo().performClick()
        ui.onNodeWithText("Select this page").performScrollTo().performClick()
        ui.onNodeWithText("Check in selected guests").performScrollTo().performClick()
        ui.onNodeWithText("Confirm", useUnmergedTree = true).performClick()
        ui.waitUntil(10_000) { vm.state.value.batchResults != null && !vm.state.value.busy }
        ui.onNodeWithText("1 of 2 completed").assertIsDisplayed()
        ui.onNodeWithText("Required documents need approval").assertIsDisplayed()
        assertTrue(vm.state.value.selected.isEmpty())
        assertEquals("check_in", repo.lastArgs.text("p_action"))
    }
    private class BookingRepository : StaffRepository() {
        var lastRpc = ""; var lastArgs = EmptyJson; var quoteArgs = EmptyJson; var interruptNext = false
        val createdRequests = mutableSetOf<String>()
        override suspend fun bookingSetup(property: String) = json(
            "types" to JsonArray(listOf(json("id" to "type", "name" to "Deluxe", "max_occupancy" to 4))),
            "rates" to JsonArray(emptyList()), "defaults" to json("nights" to 2, "adults" to 2, "check_in_time" to "13:00", "check_out_time" to "12:00"),
            "guests" to JsonArray(listOf(json("id" to "profile", "full_name" to "Returning Guest", "phone" to "+919111111111", "email" to ""))))
        override suspend fun call(name: String, args: JsonObject): JsonElement = when(name) {
            "accept_staff_invitations" -> JsonNull
            "mobile_workspace" -> json("user_id" to "owner", "name" to "Front Desk", "membership" to "owner", "properties" to JsonArray(listOf(json("id" to "hotel", "name" to "Native QA Hotel", "timezone" to "Asia/Kolkata", "currency" to "INR"))), "property" to json("id" to "hotel", "name" to "Native QA Hotel", "timezone" to "Asia/Kolkata", "currency" to "INR"), "permissions" to json("reservations.read" to true, "reservations.write" to true, "frontdesk.manage" to true), "day" to "2026-12-01")
            "mobile_summary" -> json("stays" to json("in_house_now" to 0))
            "reservation_workspace" -> json("total" to 2, "rows" to JsonArray(listOf(json("id" to "ready", "version" to 1, "status" to "confirmed", "full_name" to "Ready Guest"), json("id" to "blocked", "version" to 2, "status" to "confirmed", "full_name" to "Needs Documents"))))
            "frontdesk_quote" -> { quoteArgs = args; json("total" to "1200.00", "nights" to 2, "rooms" to JsonArray(listOf(json("id" to "room", "name" to "101", "housekeeping_status" to "clean")))) }
            else -> {
                lastRpc = name; lastArgs = args
                if(name == "frontdesk_create_whatsapp") { createdRequests.add(args.text("p_request")); if(interruptNext) { interruptNext = false; throw IOException("Simulated connection interrupted after commit") } }
                when(name) {
                    "frontdesk_walk_in" -> json("id" to "created-stay", "status" to "confirmed", "admission_error" to "Required identity documents need approval")
                    "frontdesk_bulk_action" -> JsonArray(listOf(json("id" to "ready", "success" to true), json("id" to "blocked", "success" to false, "error" to "Required documents need approval")))
                    "frontdesk_edit_guest", "frontdesk_update" -> JsonNull
                    else -> JsonPrimitive("created-stay")
                }
            }
        }
    }
}
