package com.hospitality.staff.ui

import android.app.Activity
import android.graphics.BitmapFactory
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.hospitality.staff.WorkMode
import com.hospitality.staff.HomeState
import com.hospitality.staff.HomeViewModel
import com.hospitality.staff.data.*
import kotlinx.serialization.json.JsonObject
import java.math.BigDecimal

@Composable fun DetailScreen(s: HomeState, vm: HomeViewModel) {
    val detail = s.detail ?: return
    when(s.detailModule) {
        Module.GUESTS -> GuestDetail(s, detail, vm)
        Module.TASKS -> TaskDetail(s, detail, vm)
        Module.REQUESTS -> RequestDetail(s, detail, vm)
        Module.ORDERS -> OrderDetail(s, detail, vm)
        Module.BILLING -> BillDetail(s, detail, vm)
        Module.INBOX -> ChatDetail(s, detail, vm)
        else -> Unit
    }
    s.photo?.let { bytes ->
        val context = LocalContext.current
        DisposableEffect(Unit) {
            val window = (context as? Activity)?.window
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
        val bitmap = remember(bytes) { runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            check(bounds.outWidth in 1..100000 && bounds.outHeight in 1..100000)
            val options = BitmapFactory.Options().apply { inSampleSize = 1 }; while(maxOf(bounds.outWidth, bounds.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
        }.getOrNull() }
        AlertDialog(onDismissRequest = vm::closePhoto, properties = androidx.compose.ui.window.DialogProperties(securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn), title = { Text("Private identity photo") }, text = {
            if(bitmap == null) Text("This file cannot be displayed as a photo. Review it securely in the web workspace.")
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Image(bitmap, "Guest identity document", Modifier.fillMaxWidth().heightIn(max = 480.dp)); Caption("For hotel identity review only. This photo is not saved to your gallery.") }
        }, confirmButton = { TextButton(onClick = vm::closePhoto) { Text("Close photo") } })
    }
}
@Composable private fun GuestDetail(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    val r = d.obj("stay"); val guest = d.obj("guest"); val room = d.obj("room"); val journey = d.obj("journey"); val hotel = s.workspace!!.hotel!!
    val day = s.workspace.day; val blocked = journey.text("document_error"); val active = !s.busy && !s.loading
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Heading(guest.text("full_name", "Guest"), "Booking ${r.text("id").take(8).uppercase()}"); Spacer(Modifier.height(8.dp)); StatusTag(r.text("status")) }
        item { Panel("Stay details") { Field("Check-in", displayDay(r.text("check_in"))); Field("Check-out", displayDay(r.text("check_out"))); Field("Room", room.text("name", "Unassigned")); Field("Room readiness", label(room.text("housekeeping_status", "unassigned"))); Field("Members", (r.number("adults") + r.number("children")).toString()); Field("Phone", guest.text("phone")); Field("Email", guest.text("email")); if(s.workspace.can("finance.read") || s.workspace.can("billing.manage")) Field("Booked room total", money(r.amount("total_amount"), hotel.currency)) } }
        if(r.text("status") in setOf("confirmed", "checked_in") && (s.workspace.can("guest_requests.manage") || (r.text("status") == "checked_in" && s.workspace.can("orders.place")))) item { Panel("Help this guest") {
            if(s.workspace.can("guest_requests.manage")) OutlinedButton(onClick = { vm.newWork(WorkMode.REQUEST, stay = r.text("id")) }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("New guest request") }
            if(r.text("status") == "checked_in" && s.workspace.can("orders.place")) OutlinedButton(onClick = { vm.newWork(WorkMode.ORDER, stay = r.text("id")) }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Order food for guest") }
        } }
        if(d.flag("can_write")) item { Panel("Manage this stay") {
            OutlinedButton(onClick = vm::editGuest, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Edit guest details") }
            if(r.text("status") == "confirmed" && r.text("source") != "ota") OutlinedButton(onClick = vm::editStay, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Change dates, room & price") }
            var advanced by remember(r.text("id")) { mutableStateOf(false) }
            var notes by remember(r.text("id")) { mutableStateOf(r.text("notes")) }
            var baseline by remember(r.text("id")) { mutableStateOf(r.text("notes")) }
            var version by remember(r.text("id")) { mutableStateOf(r.number("version")) }
            LaunchedEffect(r.number("version")) {
                if(notes == baseline || notes == r.text("notes")) { notes = r.text("notes"); baseline = notes; version = r.number("version") }
                else if(baseline == r.text("notes")) version = r.number("version")
            }
            TextButton(onClick = { advanced = !advanced }) { Text(if(advanced) "Hide notes & cancellation" else "Reception notes & cancellation") }
            if(advanced) {
                val conflict = version != r.number("version")
                OutlinedTextField(notes, { notes = it.take(2000) }, label = { Text("Reception notes") }, minLines = 2, enabled = active, modifier = Modifier.fillMaxWidth())
                if(conflict) { Notice("Another teammate changed these notes. Reload their update before saving your corrections."); TextButton(onClick = { notes = r.text("notes"); baseline = notes; version = r.number("version") }) { Text("Reload latest notes") } }
                OutlinedButton(onClick = { vm.stay(JsonObject(r + ("version" to kotlinx.serialization.json.JsonPrimitive(version))), "notes", notes) }, enabled = active && !conflict && notes != baseline, modifier = Modifier.fillMaxWidth()) { Text("Save notes") }
                if(r.text("status") == "confirmed" && r.text("source") != "ota") ConfirmButton("Cancel reservation & release room", "Confirm this booking should be cancelled. Booking history is retained; billing and cancellation checks still apply.", active, true) { vm.stay(r, "cancel", it) }
            }
        } }
        if(blocked.isNotBlank() && r.text("status") == "confirmed") item { Notice(blocked) }
        if(journey.rows("documents").isNotEmpty()) item { Text("Identity documents", style = MaterialTheme.typography.titleLarge) }
        items(journey.rows("documents"), key = { it.text("id") }) { document ->
            var reviewed by remember(document.text("id"), document.text("status")) { mutableStateOf(false) }
            Panel(label(document.text("doc_type"))) {
                StatusTag(document.text("status"))
                if(document.text("status") in setOf("image_ready", "clean", "approved", "rejected")) OutlinedButton(onClick = { vm.loadPhoto(document.text("id")) }, enabled = active) { Text("View secure photo") }
                if(document.text("status") in setOf("image_ready", "clean")) {
                    CheckAgreement("I checked this document and the guest's identity details.", reviewed, active) { reviewed = it }
                    ConfirmButton("Approve document", "Approving this identity document updates the booking and its enabled WhatsApp messages.", active && reviewed) { vm.reviewDocument(document.text("id"), true, "Identity verified by hotel staff in Android") }
                    ConfirmButton("Request replacement", "The guest will be asked to provide a replacement through the enabled document workflow.", active, true) { vm.reviewDocument(document.text("id"), false, it) }
                } else if(document.text("status") == "uploaded") Caption("Secure file preparation is still pending. Open the web workspace if the photo needs preparation.")
            }
        }
        item { Panel("Front desk") {
            if(d.flag("can_frontdesk") && r.text("status") == "confirmed") {
                val dateReady = r.text("check_in") <= day && r.text("check_out") > day
                val roomReady = room.text("id").isNotBlank() && room.flag("active") && room.text("housekeeping_status") == "clean"
                ConfirmButton("Check in guest", "Confirm that the guest has arrived. Document approval, room readiness and booking version are checked again by the server.", active && dateReady && roomReady && blocked.isBlank()) { vm.stay(r, "check_in") }
                if(!dateReady) Caption("Check-in is available during the booked stay dates.")
                if(!roomReady) Caption("Assign a clean, active room before check-in.")
            }
            if(d.flag("can_frontdesk") && r.text("status") == "checked_in") {
                val balance = d.obj("finance").amount("checkout_balance")
                if(balance.signum() != 0) Notice("Settle the final bill before checkout: ${money(balance, hotel.currency)}")
                ConfirmButton("Check out guest", "Confirm that the guest is leaving. The final balance, orders and booking are checked again; the room will move to housekeeping.", active && balance.signum() == 0) { vm.stay(r, "check_out") }
            }
            if(d.flag("can_bill")) OutlinedButton(onClick = { vm.open(Module.BILLING, r.text("id")) }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Open guest bill") }
            if(d.flag("can_write") && r.text("status") == "confirmed" && r.text("check_in") < day) ConfirmButton("Mark no-show & release room", "Contact the guest and verify their arrival plans first. This preserves the booking history while releasing room inventory.", active, true) { vm.stay(r, "no_show", it) }
            if(!d.flag("can_frontdesk")) Caption("Your role can view this stay. Reception completes check-in and checkout.")
            WebButton(hotel.id, "reservations/${r.text("id")}", "Full reservation & guest details")
        } }
    }
}
@Composable private fun TaskDetail(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    val task = d.obj("task"); val checks = d.rows("checklist"); val active = !s.busy && !s.loading; val editable = active && d.flag("can_work") && task.text("status") in setOf("open", "in_progress")
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading(task.text("title"), "${task.text("room", "General work")} · ${label(task.text("priority"))}"); Spacer(Modifier.height(8.dp)); StatusTag(task.text("status")) }
        if(task.text("description").isNotBlank()) item { Panel { Text(task.text("description")) } }
        item { Panel("Work progress") {
            Field("Assigned to", task.text("assignee_name", "Unassigned")); if(task.text("due_at").isNotBlank()) Field("Target", displayTime(task.text("due_at"), s.workspace!!.hotel!!.timezone))
            if(d.flag("can_claim")) Button(onClick = { vm.task(task, "claim") }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Assign to me") }
            if(d.flag("can_work") && task.text("status") == "open") Button(onClick = { vm.task(task, "status", json("status" to "in_progress")) }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Start work") }
            if(d.flag("can_work") && task.text("status") == "in_progress") ConfirmButton("Complete task", "Confirm all work is finished. Required checklist items are verified before the room or service can be completed.", active && checks.all { it.flag("done") }) { vm.task(task, "status", json("status" to "done")) }
            if(checks.any { !it.flag("done") }) Caption("Complete every required check before finishing this task.")
        } }
        if(checks.isNotEmpty()) item { Text("Checklist · ${checks.count { it.flag("done") }} / ${checks.size}", style = MaterialTheme.typography.titleLarge) }
        var lastCategory = ""
        checks.forEach { item ->
            val parts = item.text("label").split(" › ", limit = 2); val category = if(parts.size == 2) parts[0] else "General"
            if(category != lastCategory) item(key = "category-${item.text("id")}") { Text(category, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) }
            lastCategory = category
            item(key = item.text("id")) { Card(Modifier.fillMaxWidth()) { CheckAgreement(parts.last(), item.flag("done"), editable) { checked -> vm.task(task, "check", json("item" to item.text("id"), "done" to checked.toString())) } } }
        }
        if(d.flag("can_manage") && task.text("status") in setOf("open", "in_progress")) item { AssignmentPanel(task.text("assignee_id"), d.rows("assignees"), active) { id -> vm.task(task, "assign", json("assignee" to id)) } }
        item { WorkComments(d, active && d.flag("can_work")) { body -> vm.task(task, "comment", json("body" to body)) } }
        item { WebButton(s.workspace!!.hotel!!.id, "tasks/${task.text("id")}", "Full task history") }
    }
}
@Composable private fun RequestDetail(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    val row = d.obj("request"); val active = !s.busy && !s.loading
    val canProgress = if(row.text("task_id").isBlank()) d.flag("can_manage") else d.flag("can_work")
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Heading(row.text("title"), "${row.text("guest_name")} · ${row.text("room", "Room unassigned")}"); Spacer(Modifier.height(8.dp)); StatusTag(row.text("status")) }
        item { Panel("Guest request") { if(row.text("notes").isNotBlank()) Text(row.text("notes")); Field("Service", row.text("service_name", row.text("title"))); Field("Priority", label(row.text("priority"))); Field("Assigned to", row.text("assignee_name", "Unassigned")); if(row.text("due_at").isNotBlank()) Field("Target", displayTime(row.text("due_at"), s.workspace!!.hotel!!.timezone)) } }
        if(d.flag("can_assign") && row.text("task_id").isNotBlank() && row.text("status") in setOf("new", "in_progress")) item { AssignmentPanel(row.text("assignee_id"), d.rows("assignees"), active) { id -> vm.request(row, "assign", json("assignee" to id)) } }
        item { WorkComments(d, active && d.flag("can_comment")) { body -> vm.request(row, "comment", json("body" to body)) } }
        item { Panel("Next action") {
            if(d.flag("can_claim")) Button(onClick = { vm.request(row, "claim") }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Assign to me") }
            if(canProgress && row.text("status") == "new") Button(onClick = { vm.request(row, "start") }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Start service") }
            if(row.text("task_id").isNotBlank() && s.workspace!!.can("tasks.read")) { Text("A linked task tracks this service. Finish its required checks before completing it."); OutlinedButton(onClick = { vm.open(Module.TASKS, row.text("task_id")) }, enabled = active, modifier = Modifier.fillMaxWidth()) { Text("Open linked task & checklist") } }
            if(canProgress && row.text("status") == "in_progress") ConfirmButton("Complete service", "Confirm the guest's service is finished. Enabled WhatsApp progress and feedback messages follow automatically.", active) { vm.request(row, "complete") }
            if(d.obj("feedback").isNotEmpty()) Field("Guest feedback", "${d.obj("feedback").text("rating")} / 5")
            WebButton(s.workspace!!.hotel!!.id, "requests/${row.text("id")}", "Full request history")
        } }
    }
}
@Composable private fun OrderDetail(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    val order = d.obj("order"); val active = !s.busy && !s.loading; val next = when(order.text("status")) { "placed" -> "preparing"; "preparing" -> "ready"; "ready" -> "serving"; "serving" -> "served"; else -> null }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Heading("Order ${order.text("id").take(8).uppercase()}", "${order.text("room", order.text("table_label", "Restaurant"))} · ${order.text("guest_name")}"); Spacer(Modifier.height(8.dp)); StatusTag(order.text("status")) }
        if(order.text("notes").isNotBlank()) item { Notice(order.text("notes")) }
        items(order.rows("items"), key = { it.text("id") }) { item -> Panel { Text("${item.number("quantity")} × ${item.text("name")}", style = MaterialTheme.typography.titleMedium); if(d.flag("can_money")) Field("Line total", money(item.amount("total"), d.text("currency", "INR"))) } }
        item { Panel("Kitchen progress") {
            Field("Priority", label(order.text("priority"))); if(order.text("due_at").isNotBlank()) Field("Target", displayTime(order.text("due_at"), s.workspace!!.hotel!!.timezone))
            if(d.flag("can_work") && next != null) ConfirmButton(when(next) { "preparing" -> "Start preparing"; "ready" -> "Mark ready"; "serving" -> "Out for delivery / serving"; else -> "Mark delivered" }, "Update this order to ${label(next).lowercase()}. The guest's enabled WhatsApp updates use the same workflow as the web kitchen.", active) { vm.order(order, next) }
            if(d.flag("can_money")) Field("Order total", money(order.amount("total"), d.text("currency", "INR")))
            WebButton(s.workspace!!.hotel!!.id, "orders/${order.text("id")}", "Full order details")
        } }
    }
}
@Composable private fun BillDetail(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    val summary = d.obj("summary"); val stay = d.obj("stay"); val hotel = s.workspace!!.hotel!!; val balance = summary.amount("projected_balance"); val closed = summary.text("invoice_id").isNotBlank(); val intent = d.obj("settlement").text("requested_at").isNotBlank(); val pendingPayment = d.obj("settlement").flag("payment_pending"); val active = !s.busy && !s.loading
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Heading(d.obj("guest").text("name", "Guest bill"), "${summary.text("room", "Room unassigned")} · ${displayDay(stay.text("check_in"))} → ${displayDay(stay.text("check_out"))}") }
        item { Panel("1. Review final bill") {
            Field("Room price", money(stay.amount("total_amount"), hotel.currency)); Field("Posted charges", money(summary.amount("charges"), hotel.currency)); Field("Unposted room nights", money(summary.amount("unposted_room"), hotel.currency)); Field("Paid", money(summary.amount("paid"), hotel.currency)); Field("Refunded", money(summary.amount("refunded"), hotel.currency)); Field("Credit notes", money(summary.amount("credited"), hotel.currency)); HorizontalDivider(); Field(if(balance.signum() < 0) "Refund due" else "Final balance", money(balance.abs(), hotel.currency))
            if(d.number("pending_orders") > 0) Notice("${d.number("pending_orders")} food orders must be finished or cancelled first.")
            if(d.flag("can_manage") && !closed && !intent && stay.text("status") in setOf("checked_in", "checked_out")) ConfirmButton("Confirm bill & continue", "Review all charges. This posts the full booked room stay. The invoice is issued automatically when the final balance is settled.", active && d.number("pending_orders") == 0) { vm.beginSettlement(d) }
            if(intent) Caption("✓ Final bill prepared")
        } }
        if(!closed && intent) item { Panel("2. Settle balance") {
            if(pendingPayment) Notice("An online payment is still being verified. Resolve it before recording another collection.")
            else if(balance.signum() > 0 && d.flag("can_manage")) CollectionForm(s, d, vm)
            else if(balance.signum() < 0 && d.flag("can_finance_write")) RefundForm(s, d, vm)
            else Caption("No balance remains. The invoice is generated after all checks pass.")
        } }
        item { Panel("3. Invoice & WhatsApp") {
            if(closed) {
                Field("Invoice", summary.text("invoice_number")); val delivery = d.obj("invoice_delivery"); Field("WhatsApp", label(delivery.text("message_status", delivery.text("state", "Not queued")))); if(delivery.text("reason").isNotBlank()) Caption(delivery.text("reason"))
                if(d.flag("can_manage") && (delivery.flag("can_retry") || delivery.text("state") in setOf("blocked", "pending", "not_queued"))) OutlinedButton(onClick = { vm.retryInvoice(summary.text("invoice_id")) }, enabled = active) { Text("Retry invoice delivery") }
                WebButton(hotel.id, "billing/invoices/${summary.text("invoice_id")}", "View / download invoice")
            } else Caption(d.obj("settlement").text("error", "Issued automatically after final settlement. Advance deposits do not close ongoing stays."))
        } }
        item { Panel("4. Complete checkout") {
            if(stay.text("status") == "checked_out") Text("✓ Guest checked out. Housekeeping has been queued.")
            else if(closed && d.flag("can_checkout")) ConfirmButton("Confirm checkout", "The guest is leaving and the final bill is settled. Confirming closes the stay and queues housekeeping.", active) { vm.stay(stay, "check_out") }
            else Caption("Finish settlement and invoicing, then reception or the guest confirms checkout.")
        } }
        if(closed && d.flag("can_finance_write") && d.rows("payments").any { it.text("online_request_id").isBlank() && it.amount("refundable") > BigDecimal.ZERO }) item { Panel("Refund & credit note") { RefundForm(s, d, vm) } }
        item { WebButton(hotel.id, "billing/${stay.text("id")}", "Razorpay, corrections & full ledger") }
    }
}
@Composable private fun CollectionForm(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    var amount by remember(d.obj("summary").text("balance")) { mutableStateOf(d.obj("summary").text("balance")) }; var method by remember { mutableStateOf("cash") }; var reference by remember { mutableStateOf("") }; var agreed by remember { mutableStateOf(false) }; val active = !s.busy && !s.loading
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Record money already received", fontWeight = FontWeight.SemiBold)
        Caption("This records a receipt; it does not charge the guest or transfer money.")
        OutlinedTextField(amount, { amount = it.take(13) }, label = { Text("Amount (${s.workspace!!.hotel!!.currency})") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, enabled = active, modifier = Modifier.fillMaxWidth())
        FilterBar(listOf("cash" to "Cash", "upi" to "UPI", "bank_transfer" to "Bank"), method, active) { method = it }
        if(method != "cash") OutlinedTextField(reference, { reference = it.take(120) }, label = { Text("Transaction reference") }, enabled = active, modifier = Modifier.fillMaxWidth())
        CheckAgreement("I confirm the money was received and the receipt details are correct.", agreed, active) { agreed = it }
        Button(onClick = { vm.payment(d, amount, method, reference) }, enabled = active && agreed && validMoney(amount) && amount.toBigDecimal() <= d.obj("summary").amount("balance") && (method == "cash" || reference.trim().length >= 3), modifier = Modifier.fillMaxWidth()) { Text("Record payment") }
    }
}
@Composable private fun RefundForm(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    val payments = d.rows("payments").filter { it.text("online_request_id").isBlank() && it.amount("refundable") > BigDecimal.ZERO }; var selected by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; var reason by remember { mutableStateOf("") }; var agreed by remember { mutableStateOf(false) }; val active = !s.busy && !s.loading; val payment = payments.find { it.text("id") == selected }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Caption("Record money already refunded outside the app. Razorpay refunds must be processed through Razorpay and verified automatically. Invoiced refunds create matching credit notes.")
        payments.forEach { p -> FilterChip(selected == p.text("id"), onClick = { selected = p.text("id"); amount = p.text("refundable") }, enabled = active, label = { Text("${label(p.text("method"))} · ${money(p.amount("refundable"), s.workspace!!.hotel!!.currency)} refundable") }) }
        if(payments.isNotEmpty()) {
            OutlinedTextField(amount, { amount = it.take(13) }, label = { Text("Refund amount") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, enabled = active, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(reason, { reason = it.take(500) }, label = { Text("Refund reason") }, enabled = active, modifier = Modifier.fillMaxWidth())
            CheckAgreement("The refund was actually paid and the amount is correct.", agreed, active) { agreed = it }
            Button(onClick = { vm.refund(d, selected, amount, reason.trim()) }, enabled = active && agreed && payment != null && validMoney(amount) && amount.toBigDecimal() <= payment.amount("refundable") && reason.trim().length >= 3, modifier = Modifier.fillMaxWidth()) { Text("Record refund") }
        }
    }
}
@Composable private fun ChatDetail(s: HomeState, d: JsonObject, vm: HomeViewModel) {
    val chat = d.obj("current"); val active = !s.busy && !s.loading
    var body by remember(chat.text("id")) { mutableStateOf("") }; var template by remember(chat.text("id")) { mutableStateOf("") }; var choosing by remember { mutableStateOf(false) }
    val messages = d.rows("messages"); val listState = androidx.compose.foundation.lazy.rememberLazyListState(); val context = LocalContext.current
    val templates = d.rows("templates").filter { it.flag("supported") }; val chosen = templates.find { it.text("id") == template }
    LaunchedEffect(s.message) { if(s.message?.startsWith("Message queued.") == true) { body = ""; template = "" } }
    LaunchedEffect(messages.lastOrNull()?.text("id")) { if(messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex) }
    Column(Modifier.fillMaxSize().imePadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            Text(chat.text("contact_name", "Guest"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Caption("+${chat.text("wa_contact_id")}")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { vm.chatAction(chat, if(chat.flag("human_handoff")) "human_off" else "human_on") }, enabled = active) { Text(if(chat.flag("human_handoff")) "Allow automation" else "Take over") }
            }
            if(chat.flag("human_handoff")) Caption("Reception handling · automatic guest replies are paused")
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(messages, key = { it.text("id") }) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if(m.text("direction") == "out") Arrangement.End else Arrangement.Start) {
                    Surface(color = if(m.text("direction") == "out") MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth(.92f)) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(m.text("body", "[${m.text("type")} message]"))
                            val payload = m.obj("outbound_payload"); val link = payload.obj("document").text("link").ifBlank { payload.obj("image").text("link") }
                            if(link.startsWith("https://")) TextButton(onClick = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(link))) } }) { Text(if(payload.text("type") == "document") "Open invoice / document ↗" else "View photo ↗") }
                            Caption("${displayTime(m.text("created_at"), s.workspace!!.hotel!!.timezone)} · ${label(m.text("status"))}")
                            if(m.text("error").isNotBlank()) Caption(m.text("error"))
                        }
                    }
                }
            }
        }
        Surface(tonalElevation = 2.dp) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if(chat.flag("opted_out")) Caption("This contact opted out. Sending is blocked.")
                if(chat.flag("window_open")) OutlinedTextField(body, { body = it.take(4000) }, label = { Text("Reply to guest") }, modifier = Modifier.fillMaxWidth(), minLines = 1, maxLines = 4, enabled = active && !chat.flag("opted_out"))
                else {
                    OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth(), enabled = active && !chat.flag("opted_out")) { Text(chosen?.text("name") ?: "Choose an approved template") }
                    chosen?.let { Text(it.text("body"), maxLines = 3, style = MaterialTheme.typography.bodySmall) }
                    Caption("An approved template is required outside the guest's reply window.")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { openHotelWeb(context, s.workspace!!.hotel!!.id, "inbox?c=${chat.text("id")}") }) { Text("History & photos ↗") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = { vm.reply(chat, if(chat.flag("window_open")) body.trim() else "", if(chat.flag("window_open")) null else template) }, enabled = active && !chat.flag("opted_out") && (if(chat.flag("window_open")) body.isNotBlank() else template.isNotBlank())) { Text("Send") }
                }
            }
        }
    }
    if(choosing) AlertDialog(onDismissRequest = { choosing = false }, title = { Text("Approved templates") }, text = {
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            if(templates.isEmpty()) item { Text("No supported approved template is ready. Manage templates in the web workspace.") }
            items(templates, key = { it.text("id") }) { t -> TextButton(onClick = { template = t.text("id"); choosing = false }, modifier = Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth()) { Text(t.text("name"), fontWeight = FontWeight.SemiBold); Text(t.text("body"), maxLines = 2, style = MaterialTheme.typography.bodySmall) } } }
        }
    }, confirmButton = { TextButton(onClick = { choosing = false }) { Text("Close") } })
}

@Composable private fun AssignmentPanel(current: String, assignees: List<JsonObject>, enabled: Boolean, save: (String) -> Unit) {
    var choice by remember(current) { mutableStateOf(current) }; var confirm by remember { mutableStateOf(false) }
    Panel("Team assignment") {
        DeskPicker("Assign to", choice, listOf("" to "Unassigned") + assignees.map { it.text("id") to it.text("name") }, enabled) { choice = it }
        OutlinedButton(onClick = { confirm = true }, enabled = enabled && choice != current, modifier = Modifier.fillMaxWidth()) { Text("Save assignment") }
    }
    if(confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text("Change assignment?") }, text = { Text(if(choice.isBlank()) "The task will become available for an eligible teammate to claim." else "Assign this work to ${assignees.find { it.text("id") == choice }?.text("name") ?: "the selected teammate"}?") }, confirmButton = { TextButton(onClick = { confirm = false; save(choice) }) { Text("Confirm assignment") } }, dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } })
}
@Composable private fun WorkComments(d: JsonObject, enabled: Boolean, save: (String) -> Unit) {
    var text by remember { mutableStateOf("") }; var submitted by remember { mutableStateOf<String?>(null) }
    val comments = d.rows("comments")
    LaunchedEffect(comments) { if(submitted != null && comments.any { it.text("body") == submitted }) { if(text == submitted) text = ""; submitted = null } }
    Panel("Team notes") {
        comments.takeLast(8).forEach { comment -> Text(comment.text("body")); Caption(comment.text("author_name", "Hotel team")) }
        if(enabled || text.isNotBlank()) {
            OutlinedTextField(text, { text = it.take(2000) }, label = { Text("Internal update") }, minLines = 2, maxLines = 5, enabled = enabled, modifier = Modifier.fillMaxWidth())
            Button(onClick = { submitted = text.trim(); save(text.trim()) }, enabled = enabled && text.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Add team note") }
        }
        if(comments.isEmpty() && !enabled) Caption("No team notes yet.")
    }
}
