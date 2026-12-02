package com.hospitality.staff

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.hospitality.staff.data.*
import com.hospitality.staff.ui.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import java.io.IOException

class OperationsFlowTest {
    @get:Rule val ui = createComposeRule()
    private val hotel = Hotel("hotel", "Operations QA Hotel", "Asia/Kolkata", "INR")
    private fun ready(vm: OperationsViewModel) = ui.waitUntil(10_000) { !vm.state.value.loading }
    @Test fun managerCreatesAssignedCleaningTaskWithHotelChecklist() {
        val repo = OpsRepository(); val vm = OperationsViewModel(repo); var result: WorkResult? = null
        ui.setContent { HospitalityTheme { OperationsScreen(WorkSession(hotel, WorkMode.TASK, room = "room", id = "session"), "qa", { result = it }, {}, vm) } }
        ready(vm)
        ui.onNodeWithText("Assign to").performScrollTo()
        ui.onNodeWithText("Unassigned", substring = false).performClick()
        ui.onNodeWithText("Housekeeper").performClick()
        ui.onNodeWithText("Review & continue").performClick()
        ui.onNodeWithText("Create task").performClick(); ui.onNodeWithText("Confirm", useUnmergedTree = true).performClick()
        ui.waitUntil(10_000) { result != null }
        assertEquals("task_create_advanced", repo.lastRpc); assertEquals("worker", repo.lastArgs.obj("p_details").text("assignee"))
        assertEquals(2, repo.lastArgs.obj("p_details")["checklist"]!!.jsonArray.size)
        assertEquals("Clean room 101", repo.lastArgs.obj("p_details").text("title"))
    }
    @Test fun catalogueRequestKeepsRoutingAndSelectedGuestWhenSearching() {
        val repo = OpsRepository(); val vm = OperationsViewModel(repo)
        vm.start(WorkSession(hotel, WorkMode.REQUEST, stay = "stay")); ready(vm)
        vm.service("towels"); vm.change { it.copy(notes = "Two bath towels") }; vm.searchGuests("Another guest")
        ui.waitUntil(10_000) { !vm.state.value.searching }; assertEquals("stay", vm.state.value.form.stay.text("id"))
        vm.review(); vm.save(); ui.waitUntil(10_000) { vm.state.value.result != null }
        val details = repo.lastArgs.obj("p_details")
        assertEquals("service_desk_create", repo.lastRpc); assertEquals("towels", details.text("catalog_id")); assertEquals("high", details.text("priority")); assertEquals("15", details.text("target_minutes"))
    }
    @Test fun sizedFoodCartSendsVersionedExactQuoteAndRetriesWithoutDuplicates() {
        val repo = OpsRepository(); val vm = OperationsViewModel(repo)
        vm.start(WorkSession(hotel, WorkMode.ORDER, stay = "stay")); ready(vm)
        val choice = foodChoices(vm.state.value.setup.rows("menu"), "room_service").single()
        vm.quantity(choice, 3); vm.review(); repo.interrupt = true; vm.save()
        ui.waitUntil(10_000) { vm.state.value.uncertain && !vm.state.value.saving }
        val command = repo.lastArgs; vm.quantity(choice, 1); vm.change { it.copy(notes = "Changed") }
        assertEquals(3, vm.state.value.form.cart.single().quantity); assertEquals("", vm.state.value.form.notes)
        vm.save(); ui.waitUntil(10_000) { vm.state.value.result != null }
        assertEquals(command, repo.lastArgs); assertEquals(1, repo.saved.size)
        assertEquals("552.83", command.obj("p_details").text("quote"))
        assertEquals(7, command.obj("p_details").rows("items").single().number("variant_version"))
    }
    @Test fun domainPriceChangeLetsStaffEditAndRecheck() {
        val repo = OpsRepository(); val vm = OperationsViewModel(repo)
        vm.start(WorkSession(hotel, WorkMode.ORDER, stay = "stay")); ready(vm)
        vm.quantity(foodChoices(vm.state.value.setup.rows("menu"), "room_service").single(), 1); vm.review(); repo.reject = true; vm.save()
        ui.waitUntil(10_000) { !vm.state.value.saving }
        assertFalse(vm.state.value.uncertain); assertNull(vm.state.value.result); assertNotNull(vm.state.value.error)
        vm.edit(); vm.change { it.copy(notes = "Rechecked") }; assertEquals("Rechecked", vm.state.value.form.notes)
    }
    @Test fun foodMenuAddsASizeAndPlacesAnOrderThroughNativeReview() {
        val repo = OpsRepository(); val vm = OperationsViewModel(repo); var result: WorkResult? = null
        ui.setContent { HospitalityTheme { OperationsScreen(WorkSession(hotel, WorkMode.ORDER, stay = "stay", id = "food-session"), "food-qa", { result = it }, {}, vm) } }
        ready(vm)
        ui.onNodeWithTag("work-form").performScrollToNode(hasText("Soup · Large"))
        ui.onNodeWithText("Soup · Large").assertIsDisplayed()
        ui.onNodeWithText("Add", substring = false).performScrollTo().performClick()
        val file = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "qa-food-cart.png")
        file.outputStream().use { ui.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        ui.onNodeWithText("Review & continue").performClick()
        ui.onNodeWithText("Place food order").performClick(); ui.onNodeWithText("Confirm", useUnmergedTree = true).performClick()
        ui.waitUntil(10_000) { result != null }
        assertEquals(Module.ORDERS, result!!.module)
        assertEquals("184.28", repo.lastArgs.obj("p_details").text("quote"))
        assertEquals("stay", repo.lastArgs.obj("p_details").text("reservation_id"))
    }
}

private class OpsRepository : StaffRepository() {
    var lastRpc = ""; var lastArgs = EmptyJson; var interrupt = false; var reject = false; val saved = mutableSetOf<String>()
    private val stay = json("id" to "stay", "guest_name" to "Guest One", "room" to "101")
    override suspend fun call(name: String, args: JsonObject): JsonElement {
        if(name == "task_setup") return json("rooms" to JsonArray(listOf(json("id" to "room", "name" to "101", "housekeeping_status" to "dirty"))), "assignees" to JsonArray(listOf(json("id" to "worker", "name" to "Housekeeper"))), "cleaning_defaults" to json("priority" to "normal", "checklist" to JsonArray(listOf(JsonPrimitive("Bedroom › Refresh linen"), JsonPrimitive("Bathroom › Restock towels")))))
        if(name in setOf("service_request_setup", "order_setup")) return json("selected" to stay, "stays" to JsonArray(listOf(stay)), "stay_total" to 1, "currency" to "INR",
            "services" to JsonArray(listOf(json("id" to "towels", "name" to "Fresh towels", "default_priority" to "high", "target_minutes" to 15))),
            "menu" to JsonArray(listOf(json("id" to "food", "version" to 4, "name" to "Soup", "service_scope" to "both", "pricing_mode" to "sizes", "tax_rate_percent" to "5", "variants" to JsonArray(listOf(json("id" to "large", "version" to 7, "label" to "Large", "price" to "175.50")))))))
        lastRpc = name; lastArgs = args
        if(reject) { reject = false; throw IllegalArgumentException("40001 The menu changed. Refresh and review prices.") }
        saved += args.text("p_request")
        if(interrupt) { interrupt = false; throw IOException("Interrupted after commit") }
        return JsonPrimitive("created")
    }
}
