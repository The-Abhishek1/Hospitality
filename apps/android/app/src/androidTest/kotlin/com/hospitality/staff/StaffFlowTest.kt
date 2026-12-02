package com.hospitality.staff

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.test.platform.app.InstrumentationRegistry
import com.hospitality.staff.data.*
import com.hospitality.staff.ui.HomeScreen
import com.hospitality.staff.ui.HospitalityTheme
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Native screen tests use synthetic in-memory RPC responses; no hotel or guest is contacted. */
class StaffFlowTest {
    @get:Rule val ui = createComposeRule()
    @Test fun ownerHasSimpleDailyViewAndPermissionScopedHotelSwitcher() {
        val vm = HomeViewModel(FixtureRepository(owner = true))
        ui.setContent { HospitalityTheme { HomeScreen({}, "owner", vm) } }
        ui.waitUntil(10_000) { vm.state.value.data.isNotEmpty() }
        ui.onNodeWithText("Your hotel, at a glance").assertIsDisplayed()
        screenshot("qa-owner.png")
        ui.onAllNodesWithText("Billing").onFirst().assertIsDisplayed()
        ui.onNodeWithContentDescription("Change hotel").performClick()
        ui.onNodeWithText("Your hotels").assertIsDisplayed()
        ui.onNodeWithText("Second Test Hotel").performClick()
        ui.waitUntil(10_000) { vm.state.value.workspace?.hotel?.id == "p2" }
        assertEquals("p2", vm.state.value.workspace?.hotel?.id)
        assertNull(vm.state.value.detail)
    }
    @Test fun housekeepingCompletesChecklistBeforeFinishingTask() {
        val repo = FixtureRepository(owner = false); val vm = HomeViewModel(repo)
        ui.setContent { HospitalityTheme { HomeScreen({}, "housekeeper", vm) } }
        ui.waitUntil(10_000) { vm.state.value.data.rows().isNotEmpty() }
        ui.onNodeWithText("Clean room 101").performClick()
        ui.waitUntil(10_000) { vm.state.value.detail != null }
        screenshot("qa-housekeeping.png")
        ui.onNodeWithText("Complete task").assertIsNotEnabled()
        ui.onNodeWithText("Refresh towels").performScrollTo().performClick()
        ui.waitUntil(10_000) { repo.towels && !vm.state.value.busy }
        ui.onNodeWithText("Inspect bathroom").performScrollTo().performClick()
        ui.waitUntil(10_000) { repo.bathroom && !vm.state.value.busy }
        ui.onNodeWithText("Complete task").performScrollTo().assertIsEnabled().performClick()
        ui.onNodeWithText("Confirm", useUnmergedTree = true).performClick()
        ui.waitUntil(10_000) { repo.done && !vm.state.value.busy }
        assertTrue(repo.done)
        assertEquals("done", vm.state.value.detail?.obj("task")?.text("status"))
        assertFalse(vm.state.value.workspace!!.modules.contains(Module.BILLING))
    }
    @Test fun managerChangesTaskAssignmentWithCurrentVersion() {
        val repo = FixtureRepository(owner = true); val vm = HomeViewModel(repo)
        ui.setContent { HospitalityTheme { HomeScreen({}, "manager", vm) } }
        ui.waitUntil(10_000) { !vm.state.value.loading }
        ui.runOnIdle { vm.selectModule(Module.TASKS) }
        ui.waitUntil(10_000) { !vm.state.value.loading }
        ui.onNodeWithText("Clean room 101").performClick()
        ui.waitUntil(10_000) { vm.state.value.detail != null && !vm.state.value.loading }
        ui.onNodeWithText("Assign to").performScrollTo()
        ui.onAllNodesWithText("QA Team Member").onLast().performClick()
        ui.onNodeWithText("Unassigned").performClick()
        ui.onNodeWithText("Save assignment").performScrollTo().performClick()
        ui.onNodeWithText("Confirm assignment").performClick()
        ui.waitUntil(10_000) { repo.assignment != null && !vm.state.value.busy }
        assertEquals(1, repo.assignment!!.number("p_version"))
        assertEquals("", repo.assignment!!.obj("p_details").text("assignee"))
    }
    private fun screenshot(name: String) {
        val file = java.io.File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, name)
        file.outputStream().use { ui.onRoot().captureToImage().asAndroidBitmap().compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    private class FixtureRepository(val owner: Boolean) : StaffRepository() {
        var towels = false; var bathroom = false; var done = false; var version = 1
        var assignment: JsonObject? = null
        private fun workspace(pid: String) = json("user_id" to if(owner) "owner" else "housekeeper", "name" to "QA Team Member", "membership" to if(owner) "owner" else "member", "roles" to JsonArray(listOf(JsonPrimitive(if(owner) "manager" else "housekeeping"))),
            "properties" to JsonArray(listOf(json("id" to "p1", "name" to "Test Hotel", "timezone" to "Asia/Kolkata", "currency" to "INR"), json("id" to "p2", "name" to "Second Test Hotel", "timezone" to "Asia/Kolkata", "currency" to "INR"))),
            "property" to json("id" to pid, "name" to if(pid == "p1") "Test Hotel" else "Second Test Hotel", "timezone" to "Asia/Kolkata", "currency" to "INR"),
            "permissions" to json("tasks.read" to true, "tasks.write" to true, "housekeeping.manage" to true, "reservations.read" to owner, "finance.read" to owner, "billing.manage" to owner), "day" to "2026-12-01")
        private fun task() = json("id" to "task1", "version" to version, "title" to "Clean room 101", "kind" to "housekeeping", "status" to if(done) "done" else "in_progress", "priority" to "normal", "room" to "101", "assignee_id" to "housekeeper", "assignee_name" to "QA Team Member", "check_total" to 2, "check_done" to listOf(towels, bathroom).count { it })
        override suspend fun call(name: String, args: JsonObject): JsonElement = when(name) {
            "accept_staff_invitations" -> JsonNull
            "mobile_workspace" -> workspace(args.text("p_property", "p1"))
            "mobile_summary" -> json("stays" to json("scheduled_checkins" to 2, "scheduled_checkouts" to 1, "checked_in" to 1, "checked_out" to 0, "in_house_now" to 4, "missed_arrivals" to 0), "money" to json("collected" to "12500.50", "refunded" to 0))
            "task_workspace" -> json("rows" to JsonArray(listOf(task())), "total" to 1)
            "task_detail" -> json("task" to task(), "can_work" to true, "can_manage" to owner, "assignees" to JsonArray(listOf(json("id" to "housekeeper", "name" to "QA Team Member"))), "can_claim" to false, "checklist" to JsonArray(listOf(json("id" to "towels", "label" to "Bedroom › Refresh towels", "done" to towels), json("id" to "bathroom", "label" to "Bathroom › Inspect bathroom", "done" to bathroom))))
            "task_action" -> { val details = args.obj("p_details"); if(args.text("p_action") == "assign") assignment = args else if(args.text("p_action") == "check") { if(details.text("item") == "towels") towels = details.text("done") == "true" else bathroom = details.text("done") == "true" } else if(details.text("status") == "done") { check(towels && bathroom); done = true }; version++; JsonPrimitive("task1") }
            else -> EmptyJson
        }
    }
}
