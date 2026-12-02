package com.hospitality.staff

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.hospitality.staff.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.util.UUID

data class HomeState(
    val workspace: Workspace? = null,
    val module: Module = Module.TODAY,
    val data: JsonObject = EmptyJson,
    val detail: JsonObject? = null,
    val detailModule: Module? = null,
    val detailId: String? = null,
    val photo: ByteArray? = null,
    val filter: String = "",
    val query: String = "",
    val page: Int = 1,
    val from: String = "",
    val to: String = "",
    val loading: Boolean = true,
    val busy: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val editor: DeskSession? = null,
    val workEditor: WorkSession? = null,
    val selected: List<JsonObject> = emptyList(),
    val selecting: Boolean = false,
    val batchResults: List<JsonObject>? = null,
)
class HomeViewModel(private val repo: StaffRepository = StaffRepository()) : ViewModel() {
    val state = MutableStateFlow(HomeState())
    private var loadingJob: Job? = null
    private var generation = 0
    private var actionJob: Job? = null
    private val commandIds = mutableMapOf<String, String>()
    private val detailHistory = mutableListOf<Pair<Module, String>>()

    init { loadWorkspace() }
    fun ensureLoaded() { if(state.value.workspace == null && !state.value.loading) loadWorkspace() }
    fun clear() {
        generation++; loadingJob?.cancel(); actionJob?.cancel(); commandIds.clear(); detailHistory.clear()
        state.value = HomeState(loading = false)
    }
    private fun loadWorkspace(property: String? = null) {
        if (state.value.busy) return
        detailHistory.clear()
        loadingJob?.cancel()
        state.update { HomeState(module = it.module, loading = true) }
        val ticket = ++generation
        loadingJob = viewModelScope.launch {
            try {
                repo.call("accept_staff_invitations")
                val w = repo.workspace(property)
                val start = w.navigation.firstOrNull() ?: Module.MORE
                state.value = HomeState(workspace = w, module = start, from = w.day, to = w.day, loading = true)
                if (w.hotel != null) reload()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.update { it.copy(error = safeError(e)) } }
            finally { if(ticket == generation) state.update { it.copy(loading = false) } }
        }
    }
    fun selectProperty(id: String) = loadWorkspace(id)
    fun book(walkIn: Boolean = false) {
        val s = state.value; val w = s.workspace ?: return; val hotel = w.hotel ?: return
        if(s.busy || s.loading || !w.can("reservations.write") || (walkIn && !w.can("frontdesk.manage"))) return
        state.update { it.copy(editor = DeskSession(hotel, w.day, DeskMode.BOOKING, w.can("frontdesk.manage"), walkIn = walkIn)) }
    }
    fun editGuest() = edit(DeskMode.GUEST)
    fun editStay() = edit(DeskMode.STAY)
    private fun edit(mode: DeskMode) {
        val s = state.value; val w = s.workspace ?: return; val hotel = w.hotel ?: return; val detail = s.detail ?: return
        if(s.busy || s.loading || !detail.flag("can_write") || s.detailModule != Module.GUESTS) return
        if(mode == DeskMode.STAY && (detail.obj("stay").text("status") != "confirmed" || detail.obj("stay").text("source") == "ota")) return
        state.update { it.copy(editor = DeskSession(hotel, w.day, mode, w.can("frontdesk.manage"), detail)) }
    }
    fun closeEditor(checkLatest: Boolean = false) {
        state.update { if(checkLatest) it.copy(editor = null, module = Module.GUESTS, detail = null, detailModule = null, detailId = null, filter = "all", query = "", page = 1) else it.copy(editor = null) }
        refresh()
    }
    fun finishEditor(result: DeskResult) {
        state.update { it.copy(editor = null, module = Module.GUESTS, selected = emptyList(), detailModule = Module.GUESTS, detailId = result.reservation, detail = null, photo = null, filter = "all", page = 1, message = result.message) }
        refresh()
    }
    fun newWork(mode: WorkMode, room: String = "", stay: String = "") {
        val s = state.value; val w = s.workspace ?: return; val hotel = w.hotel ?: return
        if(s.busy || s.loading || !w.can(mode.permission)) return
        state.update { it.copy(workEditor = WorkSession(hotel, mode, room, stay)) }
    }
    fun closeWork(checkLatest: Boolean = false) {
        val mode = state.value.workEditor?.mode ?: return
        state.update { if(checkLatest) it.copy(workEditor = null, module = mode.module, detail = null, detailModule = null, detailId = null, filter = if(mode == WorkMode.TASK) "active" else "", query = "", page = 1) else it.copy(workEditor = null) }
        refresh()
    }
    fun finishWork(result: WorkResult) {
        state.update { it.copy(workEditor = null, module = result.module, detailModule = result.module, detailId = result.id, detail = null, photo = null, page = 1, filter = if(result.module == Module.TASKS) "active" else "", query = "", message = "${when(result.module) { Module.TASKS -> "Task created"; Module.REQUESTS -> "Guest request created"; else -> "Food order placed" }}.") }
        refresh()
    }
    fun toggleStay(row: JsonObject) {
        val s = state.value
        if(s.busy || s.workspace?.can("frontdesk.manage") != true || row.text("status") !in listOf("confirmed", "checked_in")) return
        val selected = s.selected.any { it.text("id") == row.text("id") }
        if(!selected && s.selected.size >= 100) { state.update { it.copy(message = "Select up to 100 stays per batch.") }; return }
        if(!selected && s.selected.isNotEmpty() && s.selected.first().text("status") != row.text("status")) { state.update { it.copy(message = "Select either check-ins or checkouts in the same batch.") }; return }
        state.update { it.copy(selected = if(selected) it.selected.filterNot { r -> r.text("id") == row.text("id") } else it.selected + row) }
    }
    fun clearSelected() { if(!state.value.busy) state.update { it.copy(selected = emptyList()) } }
    fun toggleSelection() { if(!state.value.busy) state.update { it.copy(selecting = !it.selecting, selected = emptyList()) } }
    fun selectPage() {
        val s = state.value
        if(s.busy || s.loading || s.workspace?.can("frontdesk.manage") != true) return
        val eligible = s.data.rows().filter { it.text("status") in listOf("confirmed", "checked_in") }
        val status = s.selected.firstOrNull()?.text("status") ?: eligible.firstOrNull()?.text("status") ?: return
        val rows = (s.selected + eligible.filter { it.text("status") == status }).distinctBy { it.text("id") }
        state.update { it.copy(selecting = true, selected = rows.take(100), message = if(rows.size > 100) "The first 100 stays are selected. Process these before starting another batch." else null) }
    }
    fun dismissBatch() = state.update { it.copy(batchResults = null) }
    fun bulkStay() {
        val s = state.value; if(s.selected.isEmpty() || s.busy) return
        val operation = if(s.selected.first().text("status") == "confirmed") "check_in" else "check_out"
        val snapshot = s.selected
        action("frontdesk_bulk_action", json("p_property" to s.workspace?.hotel?.id, "p_action" to operation, "p_items" to JsonArray(snapshot.map { json("id" to it.text("id"), "version" to it.number("version")) })), success = "Batch finished. Review the result for each guest.", onResult = { response ->
            val results = (response as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty().map { row -> JsonObject(row + json("name" to snapshot.find { it.text("id") == row.text("id") }?.text("full_name", "Guest"))) }
            state.update { it.copy(selected = emptyList(), selecting = false, batchResults = results) }
        })
    }
    fun selectModule(module: Module) {
        val s = state.value
        if (s.busy || (module != Module.MORE && module !in s.workspace?.modules.orEmpty())) return
        detailHistory.clear()
        loadingJob?.cancel()
        state.update { it.copy(module = module, data = EmptyJson, detail = null, detailId = null, detailModule = null, photo = null, selected = emptyList(), selecting = false, filter = "", query = "", page = 1, error = null) }
        refresh()
    }
    fun setFilter(filter: String) {
        if (state.value.busy) return
        state.update { it.copy(filter = filter, page = 1, selected = emptyList()) }; refresh()
    }
    fun search(query: String) { state.update { it.copy(query = query.take(100), page = 1) }; refresh() }
    fun page(delta: Int) { state.update { it.copy(page = (it.page + delta).coerceAtLeast(1)) }; refresh() }
    fun dates(from: String, to: String) {
        if (runCatching { LocalDate.parse(from); LocalDate.parse(to) }.isFailure || to < from || java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(from), LocalDate.parse(to)) > 366) {
            state.update { it.copy(message = "Choose a valid date range of up to 367 days.") }; return
        }
        state.update { it.copy(from = from, to = to, page = 1) }; refresh()
    }
    fun refresh(silent: Boolean = false) {
        if (state.value.editor != null || state.value.workEditor != null || state.value.busy || (silent && state.value.loading)) return
        loadingJob?.cancel()
        val ticket = ++generation
        loadingJob = viewModelScope.launch {
            if (!silent) state.update { it.copy(loading = true, error = null) }
            try {
                val id = state.value.workspace?.hotel?.id
                val w = repo.workspace(id)
                // Permission changes immediately remove inaccessible screens and their old data.
                state.update { s ->
                    if (s.module != Module.MORE && s.module !in w.modules) s.copy(workspace = w, from = s.from.ifBlank { w.day }, to = s.to.ifBlank { w.day }, module = w.navigation.first(), data = EmptyJson, detail = null, detailModule = null, detailId = null, photo = null)
                    else s.copy(workspace = w, from = s.from.ifBlank { w.day }, to = s.to.ifBlank { w.day })
                }
                reload()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                // Do not retain another property's data after an access or refresh failure.
                state.update { it.copy(error = safeError(e), data = EmptyJson, detail = null, detailModule = null, detailId = null, photo = null) }
            } finally { if(ticket == generation) state.update { it.copy(loading = false) } }
        }
    }
    private suspend fun reload() {
        val s = state.value; val w = s.workspace ?: return; val pid = w.hotel?.id ?: return
        val filters = json("q" to s.query, "page" to s.page)
        val payload = when (s.module) {
            Module.TODAY -> repo.objectCall("mobile_summary", json("p_property" to pid, "p_from" to s.from, "p_to" to s.to))
            Module.GUESTS -> repo.objectCall("reservation_workspace", json("p_property" to pid, "p_filters" to JsonObject(filters + json("mode" to "list", "view" to when(s.filter) { "missed" -> "all"; "" -> "arrivals"; else -> s.filter }, "status" to if(s.filter == "missed") "confirmed" else "", "to" to if(s.filter == "missed") LocalDate.parse(w.day).minusDays(1).toString() else ""))))
            Module.TASKS -> repo.objectCall("task_workspace", json("p_property" to pid, "p_filters" to JsonObject(filters + json("view" to s.filter.ifBlank { "mine" }))))
            Module.ROOMS -> if (w.can("tasks.read")) repo.objectCall("task_workspace", json("p_property" to pid, "p_filters" to json("room_page" to s.page, "room_q" to s.query, "room_state" to s.filter.ifBlank { "all" })))
                else repo.objectCall("inventory_workspace", json("p_property" to pid, "p_filters" to JsonObject(filters + json("mode" to "rooms", "state" to s.filter.ifBlank { "active" }))))
            Module.REQUESTS -> repo.objectCall("service_desk_workspace", json("p_property" to pid, "p_filters" to JsonObject(filters + json("view" to s.filter.ifBlank { "active" }))))
            Module.ORDERS -> repo.objectCall("orders_workspace", json("p_property" to pid, "p_filters" to JsonObject(filters + json("view" to s.filter.ifBlank { "active" }))))
            Module.BILLING -> repo.objectCall("billing_workspace", json("p_property" to pid, "p_filters" to JsonObject(filters + json("view" to s.filter.ifBlank { "open" }))))
            Module.INBOX -> repo.objectCall("inbox_workspace", json("p_property" to pid, "p_filters" to JsonObject(filters + json("status" to "open", "audience" to s.filter.ifBlank { "all" }))))
            Module.MORE -> EmptyJson
        }
        state.update { it.copy(data = payload, error = null) }
        if (s.detailId != null && s.detailModule != null) loadDetail(s.detailModule, s.detailId)
    }
    fun open(module: Module, id: String, rememberCurrent: Boolean = true) {
        if (state.value.busy) return
        val previous = state.value
        if(rememberCurrent && previous.detailId != null && previous.detailModule != null && (previous.detailId != id || previous.detailModule != module)) detailHistory.add(previous.detailModule to previous.detailId)
        loadingJob?.cancel()
        state.update { it.copy(detail = null, detailId = id, detailModule = module, photo = null, loading = true, error = null) }
        val ticket = ++generation
        loadingJob = viewModelScope.launch {
            try { loadDetail(module, id) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.update { it.copy(error = safeError(e)) } }
            finally { if(ticket == generation) state.update { it.copy(loading = false) } }
        }
    }
    private suspend fun loadDetail(module: Module, id: String) {
        val pid = state.value.workspace?.hotel?.id ?: return
        val args = json("p_property" to pid, "p_id" to id)
        val detail = when(module) {
            Module.GUESTS -> {
                val stay = repo.objectCall("reservation_detail", args)
                val journey = repo.objectCall("whatsapp_journey_workspace", json("p_property" to pid, "p_reservation" to id))
                JsonObject(stay + ("journey" to journey))
            }
            Module.TASKS -> repo.objectCall("task_detail", args)
            Module.REQUESTS -> repo.objectCall("service_request_detail", args)
            Module.ORDERS -> repo.objectCall("order_detail", args)
            Module.BILLING -> repo.objectCall("billing_detail", json("p_property" to pid, "p_reservation" to id, "p_page" to 1))
            Module.INBOX -> repo.objectCall("inbox_workspace", json("p_property" to pid, "p_filters" to json("c" to id, "status" to "all")))
            else -> EmptyJson
        }
        state.update { it.copy(detail = detail) }
    }
    fun back() {
        if (state.value.busy) return
        if(detailHistory.isNotEmpty()) { val previous = detailHistory.removeAt(detailHistory.lastIndex); open(previous.first, previous.second, false); return }
        generation++; loadingJob?.cancel(); state.update { it.copy(detail = null, detailId = null, detailModule = null, photo = null, error = null, loading = false) }
    }
    fun dismissMessage() = state.update { it.copy(message = null) }
    private fun action(name: String, args: JsonObject, idempotent: Boolean = true, success: String = "Saved. Your team and enabled guest messages update automatically.", onResult: (JsonElement) -> Unit = {}) {
        if (state.value.busy || state.value.loading) return
        loadingJob?.cancel()
        val key = name + args.toString()
        val request = commandIds.getOrPut(key) { UUID.randomUUID().toString() }
        val params = if(idempotent) JsonObject(args + ("p_request" to JsonPrimitive(request))) else args
        state.update { it.copy(busy = true, error = null) }
        actionJob = viewModelScope.launch {
            try {
                val result = repo.call(name, params); commandIds.remove(key); onResult(result)
                reload(); state.update { it.copy(message = success) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { state.update { it.copy(message = safeError(e)) } }
            finally { state.update { it.copy(busy = false) } }
        }
    }
    private fun scoped(row: JsonObject) = json("p_property" to state.value.workspace?.hotel?.id, "p_id" to row.text("id"), "p_version" to row.number("version"))
    fun task(row: JsonObject, operation: String, details: JsonObject = EmptyJson) = action("task_action", JsonObject(scoped(row) + json("p_action" to operation, "p_details" to details)))
    fun request(row: JsonObject, operation: String, details: JsonObject = EmptyJson) = action("service_desk_action", JsonObject(scoped(row) + json("p_action" to operation, "p_details" to details)))
    fun order(row: JsonObject, status: String) = action("order_action", JsonObject(scoped(row) + json("p_action" to "status", "p_details" to json("status" to status))))
    fun stay(row: JsonObject, operation: String, reason: String = "") = action("frontdesk_action", json("p_id" to row.text("id"), "p_version" to row.number("version"), "p_action" to operation, "p_reason" to reason), false)
    fun beginSettlement(d: JsonObject) = action("billing_begin_settlement", json("p_property" to state.value.workspace?.hotel?.id, "p_reservation" to d.obj("stay").text("id"), "p_balance" to d.obj("summary").text("balance")), false, "Final bill prepared. Settle the remaining balance.")
    fun payment(d: JsonObject, amount: String, method: String, reference: String) = action("billing_action", json("p_property" to state.value.workspace?.hotel?.id, "p_reservation" to d.obj("stay").text("id"), "p_action" to "payment", "p_details" to json("expected_balance" to d.obj("summary").text("balance"), "amount" to amount, "method" to method, "reference" to reference, "allow_credit" to false)), success = "Payment recorded. A settled final bill is invoiced automatically.")
    fun refund(d: JsonObject, payment: String, amount: String, reason: String) = action("billing_action", json("p_property" to state.value.workspace?.hotel?.id, "p_reservation" to d.obj("stay").text("id"), "p_action" to "refund", "p_details" to json("expected_balance" to d.obj("summary").text("balance"), "payment_id" to payment, "amount" to amount, "reason" to reason)))
    fun reviewDocument(id: String, approved: Boolean, note: String) = action("review_document", json("p_doc" to id, "p_decision" to if(approved) "approved" else "rejected", "p_note" to note), false)
    fun loadPhoto(id: String) {
        if(state.value.busy) return
        state.update { it.copy(busy = true, photo = null) }
        actionJob = viewModelScope.launch {
            try { val photo = repo.documentPhoto(id); state.update { it.copy(photo = photo) } }
            catch(e: CancellationException) { throw e }
            catch(e: Exception) { state.update { it.copy(message = safeError(e)) } }
            finally { state.update { it.copy(busy = false) } }
        }
    }
    fun closePhoto() = state.update { it.copy(photo = null) }
    fun chatAction(row: JsonObject, operation: String) = action("inbox_manage", json("p_conversation" to row.text("id"), "p_version" to row.number("version"), "p_action" to operation), false)
    fun reply(row: JsonObject, body: String, template: String? = null) = action("inbox_send", json("p_conversation" to row.text("id"), "p_body" to body.takeIf { it.isNotBlank() }, "p_template" to template), success = "Message queued. Delivery status will update after WhatsApp accepts it.")
    fun retryInvoice(invoice: String) = action("retry_invoice_delivery", json("p_property" to state.value.workspace?.hotel?.id, "p_invoice" to invoice), false)
}
