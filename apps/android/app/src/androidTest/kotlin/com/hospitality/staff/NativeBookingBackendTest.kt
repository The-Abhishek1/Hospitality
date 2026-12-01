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
import java.time.LocalDate
import java.util.UUID

/** Requires the same explicit, private, LOCAL-only synthetic fixture as NativeBackendTest. */
class NativeBookingBackendTest {
    @get:Rule val ui = createComposeRule()
    @Test fun nativeBookingReturningGuestEditsWalkInAndPartialBatchUseRealHotelTransactions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.filesDir, "qa-native.json")
        assumeTrue("Explicit local fixture required", BuildConfig.SUPABASE_URL == "http://10.0.2.2:54321" && file.exists())
        val fixture = Json.parseToJsonElement(file.readText()).jsonObject
        Backend.initialize(context); val auth = Backend.client.auth
        withTimeout(20_000) { auth.sessionStatus.first { it !is SessionStatus.Initializing } }
        val owner = fixture.obj("owner"); val repo = StaffRepository(); val pid = fixture.text("property")
        var phase = "sign in"
        try {
            auth.clearSession(); auth.signInWith(Email) { email = owner.text("email"); password = owner.text("password") }
            val w = repo.workspace(pid); val hotel = w.hotel!!; val day = LocalDate.parse(w.day)
            suspend fun open(session: DeskSession): FrontDeskViewModel {
                val vm = withContext(Dispatchers.Main) { FrontDeskViewModel(repo).also { it.start(session) } }
                ui.waitUntil(20_000) { !vm.state.value.loading }; assertNull(vm.state.value.error); return vm
            }
            suspend fun quote(vm: FrontDeskViewModel) {
                withContext(Dispatchers.Main) { vm.quote() }; ui.waitUntil(20_000) { !vm.state.value.loading }
                assertNull(vm.state.value.error); assertEquals(2, vm.state.value.step)
            }
            suspend fun save(vm: FrontDeskViewModel): String {
                withContext(Dispatchers.Main) { vm.save() }; ui.waitUntil(20_000) { !vm.state.value.saving }
                assertNull("$phase: ${vm.state.value.error}", vm.state.value.error)
                return vm.state.value.result!!.reservation
            }
            suspend fun detail(id: String) = repo.objectCall("reservation_detail", json("p_property" to pid, "p_id" to id))
            phase = "new native reservation"
            val first = open(DeskSession(hotel, w.day, DeskMode.BOOKING, true))
            withContext(Dispatchers.Main) { first.change(true) { it.copy(name = "Native Future Guest", checkIn = day.plusDays(7).toString(), checkOut = day.plusDays(9).toString()) } }
            quote(first); assertEquals(0, first.state.value.quote!!.amount("total").compareTo("1000".toBigDecimal()))
            val rid = save(first)
            assertEquals("confirmed", detail(rid).obj("stay").text("status"))
            phase = "edit existing guest profile"
            val guest = open(DeskSession(hotel, w.day, DeskMode.GUEST, true, detail(rid)))
            withContext(Dispatchers.Main) { guest.change { it.copy(name = "Corrected Native Guest", reason = "Correct synthetic guest name") } }
            save(guest)
            assertEquals("Corrected Native Guest", detail(rid).obj("guest").text("full_name"))
            phase = "requote and change stay"
            val edit = open(DeskSession(hotel, w.day, DeskMode.STAY, true, detail(rid)))
            withContext(Dispatchers.Main) { edit.change(true) { it.copy(checkOut = day.plusDays(10).toString()) } }
            quote(edit); save(edit)
            assertEquals(day.plusDays(10).toString(), detail(rid).obj("stay").text("check_out"))
            phase = "explicit returning guest"
            val returning = open(DeskSession(hotel, w.day, DeskMode.BOOKING, true))
            withContext(Dispatchers.Main) {
                returning.change(true) { it.copy(returning = true, checkIn = day.plusDays(14).toString(), checkOut = day.plusDays(15).toString()) }
                returning.chooseGuest(detail(rid).obj("guest").text("id"))
            }
            quote(returning); val second = save(returning)
            assertEquals(detail(rid).obj("guest").text("id"), detail(second).obj("guest").text("id"))
            phase = "walk-in with pending documents"
            val walk = open(DeskSession(hotel, w.day, DeskMode.BOOKING, true, walkIn = true))
            withContext(Dispatchers.Main) { walk.change { it.copy(name = "Native Walk-in Guest") } }
            quote(walk); val walkId = save(walk)
            assertEquals("confirmed", detail(walkId).obj("stay").text("status"))
            assertTrue(walk.state.value.result!!.message.startsWith("Walk-in saved."))

            phase = "prepare one ready stay for a mixed-readiness batch"
            var task = repo.objectCall("task_detail", json("p_property" to pid, "p_id" to fixture.text("task")))
            suspend fun work(action: String, values: JsonObject) {
                repo.call("task_action", json("p_property" to pid, "p_id" to fixture.text("task"), "p_version" to task.obj("task").number("version"), "p_request" to UUID.randomUUID(), "p_action" to action, "p_details" to values))
                task = repo.objectCall("task_detail", json("p_property" to pid, "p_id" to fixture.text("task")))
            }
            work("status", json("status" to "in_progress"))
            for(c in task.rows("checklist")) work("check", json("item" to c.text("id"), "done" to "true"))
            work("status", json("status" to "done"))
            repo.call("review_document", json("p_doc" to fixture.text("document"), "p_decision" to "approved", "p_note" to "Synthetic local native front desk review"))
            val home = withContext(Dispatchers.Main) { HomeViewModel(repo) }
            ui.waitUntil(20_000) { !home.state.value.loading }; assertNull(home.state.value.error)
            withContext(Dispatchers.Main) { home.selectProperty(pid) }
            ui.waitUntil(20_000) { !home.state.value.loading }
            val ready = detail(fixture.text("reservation")).obj("stay")
            withContext(Dispatchers.Main) { home.toggleStay(JsonObject(ready + json("full_name" to "Ready guest"))); home.toggleStay(JsonObject(detail(walkId).obj("stay") + json("full_name" to "Pending documents"))); home.bulkStay() }
            ui.waitUntil(20_000) { !home.state.value.busy }
            assertNotNull(home.state.value.batchResults)
            assertEquals(1, home.state.value.batchResults!!.count { it.flag("success") })
            assertEquals("checked_in", detail(fixture.text("reservation")).obj("stay").text("status"))
            assertEquals("confirmed", detail(walkId).obj("stay").text("status"))
            withContext(Dispatchers.Main) { home.clear(); first.clear(); guest.clear(); edit.clear(); returning.clear(); walk.clear() }
        } catch(e: Exception) { throw AssertionError("$phase: ${safeError(e)}") }
        finally { auth.clearSession(); file.delete() }
    }
}
