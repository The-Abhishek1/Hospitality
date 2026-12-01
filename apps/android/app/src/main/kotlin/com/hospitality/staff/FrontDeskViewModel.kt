package com.hospitality.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hospitality.staff.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID

enum class DeskMode { BOOKING, STAY, GUEST }
data class DeskSession(val hotel: Hotel, val today: String, val mode: DeskMode, val canWalkIn: Boolean, val existing: JsonObject = EmptyJson, val walkIn: Boolean = false, val id: String = UUID.randomUUID().toString())
data class DeskForm(
    val checkIn: String = "", val checkOut: String = "", val adults: String = "1", val children: String = "0",
    val type: String = "", val rate: String = "", val unit: String = "", val guest: String = "", val returning: Boolean = false,
    val name: String = "", val phone: String = "", val email: String = "", val notes: String = "", val source: String = "direct",
    val walkIn: Boolean = false, val contactPermission: Boolean = false, val evidence: String = "",
    val reason: String = "", val confirmPhone: Boolean = false,
)
data class DeskResult(val reservation: String, val message: String)
data class DeskState(val session: DeskSession? = null, val form: DeskForm = DeskForm(), val setup: JsonObject = EmptyJson, val quote: JsonObject? = null,
    val step: Int = 1, val loading: Boolean = true, val saving: Boolean = false, val error: String? = null, val uncertain: Boolean = false, val result: DeskResult? = null)

fun stayValidation(f: DeskForm, today: String, capacity: Int): String? {
    val nights = runCatching { ChronoUnit.DAYS.between(LocalDate.parse(f.checkIn), LocalDate.parse(f.checkOut)) }.getOrDefault(0)
    if(f.checkIn < today || nights !in 1..365) return "Choose a stay of 1–365 nights, starting today or later."
    val adults = f.adults.toIntOrNull(); val children = f.children.toIntOrNull()
    if(adults == null || adults !in 1..100 || children == null || children !in 0..100 || adults + children > capacity) return "This room type allows up to $capacity members. Check adults and children."
    if(f.type.isBlank()) return "Choose a room type."
    if(f.walkIn && f.checkIn != today) return "Walk-in check-in must start today in hotel time."
    return null
}
fun guestValidation(f: DeskForm, editing: Boolean, originalPhone: String = ""): String? {
    if(!f.returning || editing) {
        if(f.name.trim().length !in 2..120 || f.phone.length > 40 || f.email.length > 254 || (f.email.isNotBlank() && !Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$").matches(f.email.trim()))) return "Check the guest name, phone and email."
    } else if(f.guest.isBlank()) return "Select a returning guest."
    if(editing && f.reason.trim().length !in 3..500) return "Enter a change reason of 3–500 characters."
    if(editing && f.phone.trim() != originalPhone.trim() && !f.confirmPhone) return "Confirm the phone correction and WhatsApp permission reset."
    if(f.contactPermission && (f.phone.isBlank() || f.evidence.trim().length !in 10..1000)) return "Enter the verified WhatsApp number and describe how the guest agreed (10–1,000 characters)."
    return null
}

class FrontDeskViewModel(private val repo: StaffRepository = StaffRepository()) : ViewModel() {
    val state = MutableStateFlow(DeskState())
    private var job: Job? = null
    private var pending: Pair<String, JsonObject>? = null
    private var request = UUID.randomUUID().toString()
    fun clear() { job?.cancel(); pending = null; state.value = DeskState(loading = false) }
    fun start(session: DeskSession) {
        if(state.value.session?.id == session.id) return
        clear(); request = UUID.randomUUID().toString()
        val r = session.existing.obj("stay"); val g = session.existing.obj("guest")
        val initial = DeskForm(checkIn = r.text("check_in", session.today), checkOut = r.text("check_out", LocalDate.parse(session.today).plusDays(1).toString()),
            adults = r.text("adults", "1"), children = r.text("children", "0"), type = session.existing.obj("room").text("type_id"), rate = r.text("rate_plan_id"), unit = session.existing.obj("room").text("id"),
            name = g.text("full_name"), phone = g.text("phone"), email = g.text("email"), walkIn = session.walkIn)
        state.value = DeskState(session = session, form = initial, loading = session.mode != DeskMode.GUEST)
        if(session.mode == DeskMode.GUEST) return
        job = viewModelScope.launch {
            try {
                val setup = repo.bookingSetup(session.hotel.id); val defaults = setup.obj("defaults")
                val type = setup.rows("types").firstOrNull { it.text("id") == initial.type } ?: setup.rows("types").firstOrNull()
                state.update { it.copy(setup = setup, form = initial.copy(type = type?.text("id").orEmpty(),
                    checkOut = if(session.mode == DeskMode.BOOKING) LocalDate.parse(session.today).plusDays(defaults.number("nights").takeIf { n -> n in 1..365 }?.toLong() ?: 1).toString() else initial.checkOut,
                    adults = if(session.mode == DeskMode.BOOKING) defaults.number("adults").coerceIn(1, (type?.number("max_occupancy") ?: 1).coerceAtLeast(1)).toString() else initial.adults,
                    rate = if(session.mode == DeskMode.BOOKING) defaults.text("rate_plan_id").takeIf { id -> setup.rows("rates").any { rate -> rate.text("id") == id } }.orEmpty() else initial.rate)) }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { state.update { it.copy(error = safeError(e)) } }
            finally { if(state.value.session?.id == session.id) state.update { it.copy(loading = false) } }
        }
    }
    fun retrySetup() { val session = state.value.session ?: return; state.update { it.copy(session = null) }; start(session) }
    fun change(reprice: Boolean = false, transform: (DeskForm) -> DeskForm) {
        if(state.value.loading || state.value.saving || state.value.uncertain || state.value.result != null) return
        if(reprice) job?.cancel()
        state.update { it.copy(form = transform(it.form), quote = if(reprice) null else it.quote, step = if(reprice) 1 else it.step, error = null) }
    }
    fun chooseGuest(id: String) {
        val g = state.value.setup.rows("guests").find { it.text("id") == id } ?: EmptyJson
        change { it.copy(guest = id, name = g.text("full_name"), phone = g.text("phone"), email = g.text("email"), contactPermission = false, evidence = "") }
    }
    fun phone(value: String) = change { it.copy(phone = value.take(40), contactPermission = false, evidence = "", confirmPhone = false) }
    fun previous() { if(!state.value.saving && !state.value.uncertain) state.update { it.copy(step = 1, error = null) } }
    fun quote() {
        val s = state.value; val session = s.session ?: return
        if(s.loading || s.saving || s.uncertain) return
        val capacity = s.setup.rows("types").find { it.text("id") == s.form.type }?.number("max_occupancy") ?: 0
        stayValidation(s.form, session.today, capacity)?.let { error -> state.update { it.copy(error = error) }; return }
        val f = s.form; state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val q = repo.objectCall("frontdesk_quote", json("p_property" to session.hotel.id, "p_type" to f.type, "p_in" to f.checkIn, "p_out" to f.checkOut, "p_adults" to f.adults.toInt(), "p_children" to f.children.toInt(), "p_rate" to f.rate.ifBlank { null }, "p_exclude" to session.existing.obj("stay").text("id").ifBlank { null }))
                state.update { it.copy(quote = q, step = if(q.rows("rooms").isNotEmpty()) 2 else 1, form = it.form.copy(unit = f.unit.takeIf { id -> q.rows("rooms").any { room -> room.text("id") == id } }.orEmpty()), error = if(q.rows("rooms").isEmpty()) "No rooms are available for these dates. Try another type or date range." else null) }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { state.update { it.copy(error = safeError(e), quote = null) } }
            finally { if(state.value.session?.id == session.id) state.update { it.copy(loading = false) } }
        }
    }
    fun save() {
        val s = state.value; val session = s.session ?: return; val f = s.form
        if(s.loading || s.saving || s.result != null) return
        if(pending == null) {
            val error = if(session.mode == DeskMode.GUEST) guestValidation(f, true, session.existing.obj("guest").text("phone"))
                else if(s.quote == null) "Check availability before confirming."
                else if(session.mode == DeskMode.BOOKING) guestValidation(f, false) else null
            if(error != null) { state.update { it.copy(error = error) }; return }
            pending = command(s, request)
        }
        state.update { it.copy(saving = true, error = null) }
        job = viewModelScope.launch {
            try {
                val (rpc, args) = pending!!; val data = repo.call(rpc, args)
                val rid = when { session.mode != DeskMode.BOOKING -> session.existing.obj("stay").text("id"); f.walkIn -> data.jsonObject.text("id"); else -> data.jsonPrimitive.content }
                val message = when {
                    session.mode == DeskMode.GUEST -> "Guest details saved."
                    session.mode == DeskMode.STAY -> "Stay dates, room and price updated."
                    f.walkIn && data.jsonObject.text("status") != "checked_in" -> "Walk-in saved. ${data.jsonObject.text("admission_error", "Complete the room and document checks before check-in.")}"
                    f.walkIn -> "Walk-in booked and checked in."
                    else -> "Reservation confirmed. Enabled booking messages follow the hotel's WhatsApp rules."
                }
                pending = null; state.update { it.copy(result = DeskResult(rid, message), uncertain = false) }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                // A domain rejection rolls back. An interrupted response may have committed:
                // keep the exact command/request and prevent edits until the same request is retried.
                val rejected = Regex("\\b(22023|42501|40001|23P01|23505|P0002|53400)\\b").containsMatchIn(e.message.orEmpty())
                if(rejected) pending = null
                state.update { it.copy(error = if(rejected) safeError(e) else "Could not confirm the result. Retry the same request to check whether it saved; it will not create a duplicate booking.", uncertain = !rejected) }
            } finally { if(state.value.session?.id == session.id) state.update { it.copy(saving = false) } }
        }
    }
    private fun command(s: DeskState, request: String): Pair<String, JsonObject> {
        val session = s.session!!; val f = s.form; val existing = session.existing
        if(session.mode == DeskMode.GUEST) return "frontdesk_edit_guest" to json("p_property" to session.hotel.id, "p_guest" to existing.obj("guest").text("id"), "p_version" to existing.obj("guest").number("profile_version"), "p_name" to f.name.trim(), "p_phone" to f.phone.trim(), "p_email" to f.email.trim(), "p_reason" to f.reason.trim(), "p_confirm_phone" to f.confirmPhone)
        val stay = json("p_type" to f.type, "p_in" to f.checkIn, "p_out" to f.checkOut, "p_adults" to f.adults.toInt(), "p_children" to f.children.toInt(), "p_rate" to f.rate.ifBlank { null }, "p_unit" to f.unit.ifBlank { null }, "p_quote" to s.quote!!.text("total"))
        if(session.mode == DeskMode.STAY) return "frontdesk_update" to JsonObject(stay + json("p_id" to existing.obj("stay").text("id"), "p_version" to existing.obj("stay").number("version")))
        val common = JsonObject(stay + json("p_property" to session.hotel.id, "p_currency" to session.hotel.currency, "p_request" to request, "p_notes" to f.notes.trim(), "p_contact_permission" to f.contactPermission, "p_contact_evidence" to f.evidence.trim()))
        val guest = json("p_guest_name" to f.name.trim(), "p_phone" to f.phone.trim(), "p_email" to f.email.trim())
        if(f.walkIn) return "frontdesk_walk_in" to JsonObject(common + guest + json("p_guest" to f.guest.ifBlank { null }))
        return if(f.returning) "frontdesk_create_existing_guest" to JsonObject(common + json("p_guest" to f.guest, "p_source" to f.source))
            else "frontdesk_create_whatsapp" to JsonObject(common + guest + json("p_source" to f.source))
    }
}
