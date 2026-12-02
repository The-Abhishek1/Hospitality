package com.hospitality.staff

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.hospitality.staff.data.*
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

/** Explicit synthetic LOCAL fixture only. No phone numbers, outbound messages or payment charges. */
class NativeOperationsBackendTest {
    @get:Rule val ui = createComposeRule()
    @Test fun nativeTaskRequestAndFoodCreationReachRealHotelWorkQueues() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.filesDir, "qa-native.json")
        assumeTrue("Explicit local fixture required", BuildConfig.SUPABASE_URL == "http://10.0.2.2:54321" && file.exists())
        val fixture = Json.parseToJsonElement(file.readText()).jsonObject
        Backend.initialize(context); val auth = Backend.client.auth
        withTimeout(20_000) { auth.sessionStatus.first { it !is SessionStatus.Initializing } }
        val repo = StaffRepository(); val pid = fixture.text("property"); var phase = "sign in"
        try {
            suspend fun signIn(role: String) { auth.clearSession(); val user = fixture.obj(role); auth.signInWith(Email) { email = user.text("email"); password = user.text("password") } }
            signIn("owner"); val hotel = repo.workspace(pid).hotel!!
            suspend fun create(mode: WorkMode, edit: (WorkForm, JsonObject) -> WorkForm): String {
                val vm = withContext(Dispatchers.Main) { OperationsViewModel(repo).also { it.start(WorkSession(hotel, mode, stay = fixture.text("reservation"))) } }
                ui.waitUntil(20_000) { !vm.state.value.loading }; assertNull(vm.state.value.error)
                withContext(Dispatchers.Main) { vm.change { edit(it, vm.state.value.setup) }; vm.review(); vm.save() }
                ui.waitUntil(20_000) { !vm.state.value.saving }; assertNull(vm.state.value.error)
                val id = vm.state.value.result!!.id; withContext(Dispatchers.Main) { vm.clear() }; return id
            }
            phase = "native task creation and assignment"
            val taskId = create(WorkMode.TASK) { form, setup -> form.copy(title = "Native maintenance QA", kind = "maintenance", room = setup.rows("rooms").first().text("id"), assignee = fixture.obj("housekeeping").text("id"), checklist = "Bathroom › Check tap\nBedroom › Check lights") }
            var task = repo.objectCall("task_detail", json("p_property" to pid, "p_id" to taskId))
            assertEquals(2, task.rows("checklist").size); assertEquals(fixture.obj("housekeeping").text("id"), task.obj("task").text("assignee_id"))
            signIn("housekeeping")
            suspend fun taskAction(id: String, operation: String, details: JsonObject) {
                val row = repo.objectCall("task_detail", json("p_property" to pid, "p_id" to id)).obj("task")
                repo.call("task_action", json("p_property" to pid, "p_id" to id, "p_version" to row.number("version"), "p_request" to UUID.randomUUID(), "p_action" to operation, "p_details" to details))
            }
            taskAction(taskId, "status", json("status" to "in_progress"))
            val blocked = runCatching { taskAction(taskId, "status", json("status" to "done")) }
            assertTrue("Required checks must block completion", blocked.isFailure)
            task = repo.objectCall("task_detail", json("p_property" to pid, "p_id" to taskId))
            for(check in task.rows("checklist")) taskAction(taskId, "check", json("item" to check.text("id"), "done" to "true"))
            taskAction(taskId, "status", json("status" to "done"))
            phase = "native guest request"
            signIn("owner")
            val service = create(WorkMode.REQUEST) { form, _ -> form.copy(title = "Native fresh towels", notes = "Synthetic request; do not fulfil", priority = "high", target = "15") }
            var request = repo.objectCall("service_request_detail", json("p_property" to pid, "p_id" to service)).obj("request")
            assertEquals(fixture.text("reservation"), request.text("reservation_id"))
            for(operation in listOf("start", "complete")) {
                repo.call("service_desk_action", json("p_property" to pid, "p_id" to service, "p_version" to request.number("version"), "p_request" to UUID.randomUUID(), "p_action" to operation, "p_details" to EmptyJson))
                request = repo.objectCall("service_request_detail", json("p_property" to pid, "p_id" to service)).obj("request")
            }
            assertEquals("completed", request.text("status"))
            phase = "guest readiness"
            val cleaning = repo.objectCall("task_detail", json("p_property" to pid, "p_id" to fixture.text("task")))
            taskAction(fixture.text("task"), "status", json("status" to "in_progress"))
            for(check in cleaning.rows("checklist")) taskAction(fixture.text("task"), "check", json("item" to check.text("id"), "done" to "true"))
            taskAction(fixture.text("task"), "status", json("status" to "done"))
            repo.call("review_document", json("p_doc" to fixture.text("document"), "p_decision" to "approved", "p_note" to "Synthetic native operations QA"))
            val stay = repo.objectCall("reservation_detail", json("p_property" to pid, "p_id" to fixture.text("reservation"))).obj("stay")
            repo.call("frontdesk_action", json("p_id" to stay.text("id"), "p_version" to stay.number("version"), "p_action" to "check_in", "p_reason" to ""))
            phase = "native food order and kitchen"
            val orderId = create(WorkMode.ORDER) { form, setup -> form.copy(cart = listOf(CartLine(foodChoices(setup.rows("menu"), "room_service").single(), 2)), notes = "Synthetic order; do not prepare") }
            var order = repo.objectCall("order_detail", json("p_property" to pid, "p_id" to orderId))
            assertEquals(0, order.obj("order").amount("total").compareTo("200.00".toBigDecimal()))
            signIn("kitchen")
            assertFalse(repo.objectCall("order_detail", json("p_property" to pid, "p_id" to orderId)).flag("can_money"))
            for(status in listOf("preparing", "ready", "serving", "served")) {
                order = repo.objectCall("order_detail", json("p_property" to pid, "p_id" to orderId))
                repo.call("order_action", json("p_property" to pid, "p_id" to orderId, "p_version" to order.obj("order").number("version"), "p_request" to UUID.randomUUID(), "p_action" to "status", "p_details" to json("status" to status)))
            }
            signIn("owner")
            val bill = repo.objectCall("billing_detail", json("p_property" to pid, "p_reservation" to fixture.text("reservation"), "p_page" to 1))
            assertEquals(0, bill.obj("summary").amount("projected_balance").compareTo("700.00".toBigDecimal()))
        } catch(e: Exception) { throw AssertionError("$phase: ${safeError(e)}") }
        finally { file.delete(); auth.clearSession() }
    }
}
