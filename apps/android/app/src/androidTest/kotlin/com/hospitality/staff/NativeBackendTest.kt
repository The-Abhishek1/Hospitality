package com.hospitality.staff

import android.graphics.BitmapFactory
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.hospitality.staff.data.*
import com.hospitality.staff.ui.HomeScreen
import com.hospitality.staff.ui.HospitalityTheme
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

/** Optional integration fixture is injected privately into a LOCAL emulator, never into source/APKs.
 * No recipient phone number or live payment provider is present in this synthetic hotel.
 */
class NativeBackendTest {
    @get:Rule val ui = createComposeRule()
    @Test fun localHotelFromChecklistAndIdentityReviewThroughKitchenAndSettlement() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.filesDir, "qa-native.json")
        assumeTrue("Requires an explicitly provisioned local QA fixture", BuildConfig.SUPABASE_URL == "http://10.0.2.2:54321" && file.exists())
        val fixture = Json.parseToJsonElement(file.readText()).jsonObject
        Backend.initialize(context)
        val auth = Backend.client.auth
        withTimeout(20_000) { auth.sessionStatus.first { it !is SessionStatus.Initializing } }
        val repo = StaffRepository(); val pid = fixture.text("property"); val rid = fixture.text("reservation")
        suspend fun login(role: String) {
            auth.clearSession()
            val user = fixture.obj(role)
            auth.signInWith(Email) { email = user.text("email"); password = user.text("password") }
            assertEquals(user.text("id"), auth.currentUserOrNull()?.id)
        }
        suspend fun detail(name: String, id: String) = repo.objectCall(name, json("p_property" to pid, "p_id" to id))
        suspend fun bill() = repo.objectCall("billing_detail", json("p_property" to pid, "p_reservation" to rid, "p_page" to 1))
        try {
            login("housekeeping")
            val staff = repo.workspace(pid)
            assertFalse(staff.can("finance.read")); assertEquals(1, staff.hotels.size)
            var task = detail("task_detail", fixture.text("task"))
            suspend fun work(action: String, values: JsonObject) {
                repo.call("task_action", json("p_property" to pid, "p_id" to fixture.text("task"), "p_version" to task.obj("task").number("version"), "p_request" to UUID.randomUUID(), "p_action" to action, "p_details" to values))
                task = detail("task_detail", fixture.text("task"))
            }
            assertEquals(2, task.rows("checklist").size)
            if(task.obj("task").text("status") != "done") {
                work("status", json("status" to "in_progress"))
                for (check in task.rows("checklist")) work("check", json("item" to check.text("id"), "done" to "true"))
                work("status", json("status" to "done"))
            }
            assertEquals("done", task.obj("task").text("status"))

            login("owner")
            assertEquals(2, repo.workspace(pid).hotels.size)
            val image = repo.documentPhoto(fixture.text("document"))
            assertNotNull(BitmapFactory.decodeByteArray(image, 0, image.size))
            repo.call("review_document", json("p_doc" to fixture.text("document"), "p_decision" to "approved", "p_note" to "Synthetic local Android identity review"))
            var reservation = detail("reservation_detail", rid).obj("stay")
            repo.call("frontdesk_action", json("p_id" to rid, "p_version" to reservation.number("version"), "p_action" to "check_in", "p_reason" to ""))
            assertEquals("checked_in", detail("reservation_detail", rid).obj("stay").text("status"))
            val order = repo.call("orders_create", json("p_property" to pid, "p_request" to UUID.randomUUID(), "p_details" to json("kind" to "room_service", "reservation_id" to rid, "expected_currency" to "INR", "quote" to "100", "priority" to "normal", "items" to JsonArray(listOf(json("menu_item_id" to fixture.text("menu"), "version" to 1, "quantity" to 1)))))).jsonPrimitive.content

            login("kitchen")
            assertFalse(repo.workspace(pid).can("billing.manage"))
            for (status in listOf("preparing", "ready", "serving", "served")) {
                val d = detail("order_detail", order)
                assertTrue(d.flag("can_work")); assertFalse(d.flag("can_money"))
                repo.call("order_action", json("p_property" to pid, "p_id" to order, "p_version" to d.obj("order").number("version"), "p_request" to UUID.randomUUID(), "p_action" to "status", "p_details" to json("status" to status)))
            }
            assertEquals("served", detail("order_detail", order).obj("order").text("status"))

            login("owner")
            val request = repo.call("service_desk_create", json("p_property" to pid, "p_request" to UUID.randomUUID(), "p_details" to json("reservation_id" to rid, "title" to "Mobile QA extra towels", "notes" to "Synthetic request, do not fulfil", "priority" to "normal"))).jsonPrimitive.content
            for (action in listOf("start", "complete")) {
                val d = detail("service_request_detail", request)
                repo.call("service_desk_action", json("p_property" to pid, "p_id" to request, "p_version" to d.obj("request").number("version"), "p_request" to UUID.randomUUID(), "p_action" to action, "p_details" to EmptyJson))
            }
            assertEquals("completed", detail("service_request_detail", request).obj("request").text("status"))
            var billing = bill()
            repo.call("billing_begin_settlement", json("p_property" to pid, "p_reservation" to rid, "p_balance" to billing.obj("summary").text("balance")))
            billing = bill()
            assertEquals(0, billing.obj("summary").amount("balance").compareTo("600".toBigDecimal()))
            repo.call("billing_action", json("p_property" to pid, "p_reservation" to rid, "p_request" to UUID.randomUUID(), "p_action" to "payment", "p_details" to json("expected_balance" to billing.obj("summary").text("balance"), "amount" to "600", "method" to "cash", "reference" to "Synthetic Android QA cash receipt", "allow_credit" to false)))
            billing = bill()
            assertTrue(billing.obj("summary").text("invoice_id").isNotBlank())
            assertEquals(0, billing.obj("summary").amount("balance").signum())
            reservation = detail("reservation_detail", rid).obj("stay")
            repo.call("frontdesk_action", json("p_id" to rid, "p_version" to reservation.number("version"), "p_action" to "check_out", "p_reason" to ""))
            assertEquals("checked_out", detail("reservation_detail", rid).obj("stay").text("status"))
            // Verify the real owner screen can consume the deployed read models.
            val vm = withContext(Dispatchers.Main) { HomeViewModel(repo) }
            ui.setContent { HospitalityTheme { HomeScreen({}, fixture.obj("owner").text("id"), vm) } }
            ui.waitUntil(20_000) { vm.state.value.data.isNotEmpty() || vm.state.value.error != null }
            assertNull(vm.state.value.error)
            ui.onNodeWithText("Your hotel, at a glance").assertIsDisplayed()
            assertTrue(vm.state.value.data.obj("money").amount("collected") >= "600".toBigDecimal())
        } catch (e: Exception) {
            // SDK exceptions include request headers; never put credentials into test reports.
            throw AssertionError(safeError(e))
        } finally { auth.clearSession(); file.delete() }
    }
}
