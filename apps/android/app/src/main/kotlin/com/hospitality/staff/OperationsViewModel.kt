package com.hospitality.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hospitality.staff.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.*
import java.util.UUID

enum class WorkMode(val title: String, val module: Module, val permission: String) {
    TASK("New task", Module.TASKS, "tasks.assign"), REQUEST("New guest request", Module.REQUESTS, "guest_requests.manage"), ORDER("New food order", Module.ORDERS, "orders.place")
}
data class WorkSession(val hotel: Hotel, val mode: WorkMode, val room: String = "", val stay: String = "", val id: String = UUID.randomUUID().toString())
data class WorkForm(val title: String = "", val notes: String = "", val kind: String = "housekeeping", val priority: String = "normal", val target: String = "",
    val room: String = "", val assignee: String = "", val department: String = "", val checklist: String = "", val stay: JsonObject = EmptyJson,
    val service: String = "", val destination: String = "room_service", val table: String = "", val cart: List<CartLine> = emptyList())
data class WorkResult(val module: Module, val id: String)
data class WorkState(val session: WorkSession? = null, val setup: JsonObject = EmptyJson, val form: WorkForm = WorkForm(), val loading: Boolean = true,
    val searching: Boolean = false, val searchError: String? = null, val saving: Boolean = false, val review: Boolean = false, val error: String? = null, val uncertain: Boolean = false, val result: WorkResult? = null)

class OperationsViewModel(private val repo: StaffRepository = StaffRepository()) : ViewModel() {
    val state = MutableStateFlow(WorkState())
    private var job: Job? = null
    private var searchJob: Job? = null
    private var pending: Pair<String, JsonObject>? = null
    private var request = UUID.randomUUID().toString()
    fun clear() { job?.cancel(); searchJob?.cancel(); pending = null; state.value = WorkState(loading = false) }
    fun start(session: WorkSession) {
        if(state.value.session?.id == session.id) return
        clear(); request = UUID.randomUUID().toString(); state.value = WorkState(session = session, form = WorkForm(room = session.room))
        load()
    }
    fun load() {
        val session = state.value.session ?: return
        if(state.value.saving || state.value.uncertain) return
        job?.cancel(); state.update { it.copy(loading = true, error = null) }
        job = viewModelScope.launch {
            try {
                val setup = repo.objectCall(setupRpc(session.mode), setupArgs(session, ""))
                val defaults = setup.obj("cleaning_defaults")
                val selected = setup.obj("selected")
                state.update { it.copy(setup = setup, form = if(it.setup.isNotEmpty()) it.form.copy(cart = emptyList()) else if(session.mode == WorkMode.TASK) it.form.copy(
                    priority = defaults.text("priority", "normal"), target = defaults.text("target_minutes"),
                    checklist = (defaults["checklist"] as? JsonArray)?.mapNotNull { v -> (v as? JsonPrimitive)?.contentOrNull }?.joinToString("\n").orEmpty(),
                    title = if(session.room.isNotBlank()) "Clean room ${setup.rows("rooms").find { room -> room.text("id") == session.room }?.text("name").orEmpty()}" else it.form.title
                ) else it.form.copy(stay = selected), review = false) }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { state.update { it.copy(error = safeError(e)) } }
            finally { state.update { it.copy(loading = false) } }
        }
    }
    private fun setupRpc(mode: WorkMode) = when(mode) { WorkMode.TASK -> "task_setup"; WorkMode.REQUEST -> "service_request_setup"; WorkMode.ORDER -> "order_setup" }
    private fun setupArgs(session: WorkSession, query: String) = if(session.mode == WorkMode.TASK) json("p_property" to session.hotel.id) else json("p_property" to session.hotel.id, "p_query" to query, "p_reservation" to session.stay.ifBlank { null })
    fun searchGuests(query: String) {
        val s = state.value; val session = s.session ?: return
        if(s.saving || s.uncertain || session.mode == WorkMode.TASK) return
        searchJob?.cancel(); state.update { it.copy(searching = true, searchError = null) }
        searchJob = viewModelScope.launch {
            try {
                val result = repo.objectCall(setupRpc(session.mode), setupArgs(session, query.take(100)))
                // Searching must not discard a selected stay, cart or changed task details.
                state.update { it.copy(setup = JsonObject(it.setup + json("stays" to result["stays"], "stay_total" to result["stay_total"])), searching = false) }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) { state.update { it.copy(searching = false, searchError = safeError(e)) } }
        }
    }
    fun change(transform: (WorkForm) -> WorkForm) {
        val s = state.value
        if(s.loading || s.saving || s.uncertain || s.result != null) return
        state.update { it.copy(form = transform(it.form), error = null, review = false) }
    }
    fun service(id: String) {
        val service = state.value.setup.rows("services").find { it.text("id") == id } ?: EmptyJson
        change { it.copy(service = id, title = service.text("name"), priority = service.text("default_priority", "normal"), target = service.text("target_minutes")) }
    }
    fun kind(value: String) = change {
        val defaults = state.value.setup.obj("cleaning_defaults")
        it.copy(kind = value, checklist = if(value == "housekeeping") (defaults["checklist"] as? JsonArray)?.joinToString("\n") { line -> line.jsonPrimitive.content }.orEmpty() else "")
    }
    fun quantity(choice: FoodChoice, delta: Int) {
        val cart = state.value.form.cart; val old = cart.find { it.choice.key == choice.key }; val qty = (old?.quantity ?: 0) + delta
        if(qty > 50 || (old == null && cart.size >= 30)) { state.update { it.copy(error = "Use up to 30 item/size choices and 50 of each.") }; return }
        change { it.copy(cart = if(qty <= 0) cart.filterNot { line -> line.choice.key == choice.key } else if(old != null) cart.map { line -> if(line.choice.key == choice.key) line.copy(quantity = qty) else line } else cart + CartLine(choice, qty)) }
    }
    fun review() { validation(state.value)?.let { error -> state.update { it.copy(error = error) }; return }; state.update { it.copy(review = true, error = null) } }
    fun edit() { if(!state.value.saving && !state.value.uncertain) state.update { it.copy(review = false, error = null) } }
    fun save() {
        val s = state.value; val session = s.session ?: return
        if(s.loading || s.saving || s.result != null || !s.review) return
        if(pending == null) {
            validation(s)?.let { error -> state.update { it.copy(error = error) }; return }
            pending = command(s)
        }
        searchJob?.cancel(); state.update { it.copy(saving = true, searching = false, error = null) }
        job = viewModelScope.launch {
            try {
                val (rpc, args) = pending!!; val result = repo.call(rpc, args).jsonPrimitive.content
                pending = null; state.update { it.copy(result = WorkResult(session.mode.module, result), uncertain = false) }
            } catch(e: CancellationException) { throw e }
            catch(e: Exception) {
                val rejected = Regex("\\b(22023|42501|40001|23P01|23505|P0002|53400|55000)\\b").containsMatchIn(e.message.orEmpty())
                if(rejected) { pending = null; request = UUID.randomUUID().toString() }
                state.update { it.copy(uncertain = !rejected, error = if(rejected) safeError(e) else "The result could not be confirmed. Retry the same request to check it safely; do not create another copy.") }
            } finally { state.update { it.copy(saving = false) } }
        }
    }
    private fun command(s: WorkState): Pair<String, JsonObject> {
        val session = s.session!!; val f = s.form
        val details = when(session.mode) {
            WorkMode.TASK -> json("title" to f.title.trim(), "description" to f.notes.trim(), "kind" to f.kind, "priority" to f.priority, "unit" to f.room,
                "assignee" to f.assignee, "department" to f.department, "target_minutes" to f.target, "checklist" to JsonArray(checklistLines(f.checklist).map(::JsonPrimitive)))
            WorkMode.REQUEST -> json("reservation_id" to f.stay.text("id"), "catalog_id" to f.service, "title" to f.title.trim(), "notes" to f.notes.trim(), "priority" to f.priority, "target_minutes" to f.target)
            WorkMode.ORDER -> json("kind" to f.destination, "reservation_id" to f.stay.text("id").ifBlank { null }, "table" to f.table.trim(), "notes" to f.notes.trim(), "priority" to f.priority,
                "target_minutes" to f.target, "expected_currency" to s.setup.text("currency", session.hotel.currency), "quote" to cartTotal(f.cart).total.toPlainString(), "items" to JsonArray(f.cart.map { it.choice.payload(it.quantity) }))
        }
        return when(session.mode) { WorkMode.TASK -> "task_create_advanced"; WorkMode.REQUEST -> "service_desk_create"; WorkMode.ORDER -> "orders_create" } to json("p_property" to session.hotel.id, "p_request" to request, "p_details" to details)
    }
}

fun validation(s: WorkState): String? {
    val mode = s.session?.mode ?: return "Reopen this form."; val f = s.form
    if(f.notes.length > 2000) return "Keep details under 2000 characters."
    if(!validWorkTarget(f.target, if(mode == WorkMode.ORDER) 1440 else 10080)) return "Enter a response target of 1–${if(mode == WorkMode.ORDER) 1440 else 10080} minutes, or leave it blank."
    if(f.priority !in (if(mode == WorkMode.ORDER) setOf("normal", "high", "urgent") else setOf("low", "normal", "high", "urgent"))) return "Choose a priority."
    if(mode == WorkMode.TASK) {
        if(f.kind !in setOf("housekeeping", "maintenance", "general")) return "Choose a task type."
        if(!validChecklist(f.checklist)) return "Use up to 200 checks in 25 categories, each no longer than 160 characters."
    }
    if(mode != WorkMode.ORDER && f.title.trim().length !in 2..200) return "Use a title of 2–200 characters."
    if(mode == WorkMode.REQUEST && f.stay.text("id").isBlank()) return "Choose an active guest stay."
    if(mode == WorkMode.ORDER) {
        if(f.destination !in setOf("room_service", "restaurant")) return "Choose room service or restaurant."
        if(f.destination == "room_service" && f.stay.text("id").isBlank()) return "Choose an in-house guest for room service."
        if(f.destination == "restaurant" && f.stay.isEmpty() && f.table.trim().isBlank()) return "Enter a table or choose an in-house guest."
        if(f.table.length > 40) return "Keep the table label under 40 characters."
        if(f.cart.isEmpty()) return "Add at least one food item."
        if(runCatching { cartTotal(f.cart) }.isFailure) return "Review the cart quantities and total."
    }
    return null
}
