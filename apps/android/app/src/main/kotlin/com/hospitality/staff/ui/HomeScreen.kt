package com.hospitality.staff.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hospitality.staff.WorkMode
import com.hospitality.staff.HomeState
import com.hospitality.staff.HomeViewModel
import com.hospitality.staff.data.*
import kotlinx.coroutines.delay
import java.time.LocalDate

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onSignOut: () -> Unit, userId: String, vm: HomeViewModel = viewModel(key = "hotel-$userId")) {
    val s by vm.state.collectAsStateWithLifecycle(); val w = s.workspace; val hotel = w?.hotel
    val snackbar = remember { SnackbarHostState() }; var switcher by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current
    val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
    LaunchedEffect(userId, vm) { vm.ensureLoaded() }
    DisposableEffect(vm) { onDispose { if(activity?.isChangingConfigurations != true) vm.clear() } }
    LaunchedEffect(s.message) { s.message?.let { snackbar.showSnackbar(it); vm.dismissMessage() } }
    LaunchedEffect(vm, lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { while(true) { delay(30_000); vm.refresh(silent = true) } } }
    s.editor?.let { editor -> FrontDeskScreen(editor, userId, vm::finishEditor, vm::closeEditor); return }
    s.workEditor?.let { editor -> OperationsScreen(editor, userId, vm::finishWork, vm::closeWork); return }
    BackHandler(enabled = s.detailId != null && !s.busy) { vm.back() }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, topBar = {
        TopAppBar(title = {
            Column(Modifier.clickable(enabled = !s.busy && hotel != null) { switcher = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(hotel?.name ?: "Hospitality", maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f, false))
                    if(hotel != null) Icon(StaffIcons.ExpandMore, "Change hotel", Modifier.padding(start = 4.dp).size(18.dp))
                }
                Text(w?.roleLabel ?: "Your hotel workspace", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
            }
        }, navigationIcon = { if(s.detailId != null) IconButton(onClick = vm::back, enabled = !s.busy) { Icon(StaffIcons.ArrowBack, "Back") } },
            actions = { IconButton(onClick = { vm.refresh() }, enabled = !s.loading && !s.busy) { Icon(StaffIcons.Refresh, "Refresh") } })
    }, bottomBar = {
        if(hotel != null && s.detailModule != Module.INBOX) NavigationBar {
            w.navigation.forEach { m -> NavigationBarItem(selected = s.module == m, enabled = !s.busy, onClick = { vm.selectModule(m) }, icon = { Icon(moduleIcon(m), null) }, label = { Text(m.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium) }) }
        }
    }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if(s.loading || s.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(s.error != null) Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Notice(s.error!!, true); OutlinedButton(onClick = { vm.refresh() }, enabled = !s.loading && !s.busy) { Text("Try again") } }
            when {
                w == null && s.loading -> Box(Modifier.fillMaxSize(), Alignment.Center) { Text("Opening your workspace…") }
                w == null && s.error != null -> Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) { Text("Your workspace could not be loaded. Try again above."); TextButton(onClick = onSignOut) { Text("Sign out") } }
                hotel == null -> LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item { Heading("Welcome to Hospitality", "Use the same hotel account as the web app.") }
                    item { Panel("No active hotel yet") { Text("Create your hotel in the web app, or ask the owner to invite this account and assign a role. Then refresh here."); WebButton(null, "onboarding", "Set up a hotel"); OutlinedButton(onClick = { vm.refresh() }) { Text("Reload hotels") } } }
                    item { OutlinedButton(onClick = onSignOut) { Text("Sign out") } }
                }
                s.detailId != null -> key(s.detailId, s.detailModule) { DetailScreen(s, vm) }
                s.module == Module.MORE -> MoreScreen(s, vm) { vm.clear(); onSignOut() }
                s.module == Module.TODAY -> TodayScreen(s, vm)
                else -> key(s.module) { QueueScreen(s, vm) }
            }
        }
    }
    if(switcher && w != null) ModalBottomSheet(onDismissRequest = { switcher = false }) {
        var query by remember { mutableStateOf("") }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Your hotels", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            OutlinedTextField(query, { query = it }, label = { Text("Find a hotel") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(w.hotels.filter { it.name.contains(query, true) }, key = { it.id }) { p ->
                    ListItem(headlineContent = { Text(p.name) }, supportingContent = { Text(if(p.id == hotel?.id) "Current hotel" else p.timezone) }, trailingContent = { if(p.id == hotel?.id) Icon(StaffIcons.Check, "Selected") }, modifier = Modifier.clickable { switcher = false; if(p.id != hotel?.id) vm.selectProperty(p.id) })
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    s.batchResults?.let { results -> AlertDialog(onDismissRequest = vm::dismissBatch, title = { Text("${results.count { it.flag("success") }} of ${results.size} completed") }, text = {
        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(results, key = { it.text("id") }) { row -> Column { Text(row.text("name", "Guest"), fontWeight = FontWeight.Bold); if(row.flag("success")) Caption("Completed") else Notice(row.text("error", "Open this stay and review its readiness."), true) } }
        }
    }, confirmButton = { TextButton(onClick = vm::dismissBatch) { Text("Done") } }) }
}
@Composable private fun TodayScreen(s: HomeState, vm: HomeViewModel) {
    val w = s.workspace ?: return; val d = s.data; val stays = d.obj("stays"); val receipts = d.obj("money"); val rooms = d.obj("rooms"); val day = runCatching { LocalDate.parse(w.day) }.getOrDefault(LocalDate.now())
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Heading("Your hotel, at a glance", "${w.hotel?.name} · ${w.hotel?.timezone}") }
        if(w.can("reservations.write")) item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button(onClick = { vm.book() }, enabled = !s.busy && !s.loading, modifier = Modifier.weight(1f)) { Text("New reservation") }; if(w.can("frontdesk.manage")) OutlinedButton(onClick = { vm.book(true) }, enabled = !s.busy && !s.loading, modifier = Modifier.weight(1f)) { Text("Walk-in") } } }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                DateRangeButton(s.from, s.to, !s.busy && !s.loading, vm::dates)
                FilterBar(listOf("today" to "Today", "yesterday" to "Yesterday", "week" to "Last 7 days", "month" to "This month"), when { s.from == w.day && s.to == w.day -> "today"; s.from == day.minusDays(1).toString() && s.to == s.from -> "yesterday"; s.from == day.minusDays(6).toString() && s.to == w.day -> "week"; s.from == day.withDayOfMonth(1).toString() && s.to == w.day -> "month"; else -> "" }, !s.busy && !s.loading) { id -> val first = when(id) { "yesterday" -> day.minusDays(1); "week" -> day.minusDays(6); "month" -> day.withDayOfMonth(1); else -> day }; vm.dates(first.toString(), if(id == "yesterday") first.toString() else w.day) }
            }
        }
        if(stays.isNotEmpty()) {
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Metric("Scheduled check-ins", stays.text("scheduled_checkins", "0"), Modifier.weight(1f)); Metric("Scheduled checkouts", stays.text("scheduled_checkouts", "0"), Modifier.weight(1f)) } }
            item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { Metric("Checked in", stays.text("checked_in", "0"), Modifier.weight(1f)); Metric("Checked out", stays.text("checked_out", "0"), Modifier.weight(1f)) } }
            item { Panel("Right now") { Field("In house", stays.text("in_house_now", "0")); Field("Missed arrivals", stays.text("missed_arrivals", "0")); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TextButton(onClick = { vm.selectModule(Module.GUESTS) }) { Text("Open guest list") }; if(stays.number("missed_arrivals") > 0) TextButton(onClick = { vm.selectModule(Module.GUESTS); vm.setFilter("missed") }) { Text("Review missed") } } } }
        }
        if(receipts.isNotEmpty()) item { Panel("Collections in selected dates") { Text(money(receipts.amount("collected"), w.hotel!!.currency), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold); Field("Refunded", money(receipts.amount("refunded"), w.hotel!!.currency)); Field("Net collected", money(receipts.amount("collected") - receipts.amount("refunded"), w.hotel!!.currency)); Caption("Receipts and refunds, including advances. These are not earned room revenue."); TextButton(onClick = { vm.selectModule(Module.BILLING) }) { Text("Open guest bills →") } } }
        if(rooms.isNotEmpty()) item { Panel("Room readiness now") { Field("Clean", rooms.text("clean", "0")); Field("Needs cleaning", rooms.text("dirty", "0")); Field("Cleaning", rooms.text("cleaning", "0")); TextButton(onClick = { vm.selectModule(Module.ROOMS) }) { Text("Open rooms →") } } }
        if(d.text("updated_at").isNotBlank()) item { Caption("Updated ${displayTime(d.text("updated_at"), w.hotel!!.timezone)} · refreshes while open") }
    }
}
@Composable private fun Metric(title: String, value: String, modifier: Modifier) { Panel(modifier = modifier) { Text(value, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold); Caption(title) } }
private fun filters(module: Module) = when(module) {
    Module.GUESTS -> listOf("" to "Check-ins today", "in_house" to "In house", "departures" to "Checkouts", "missed" to "Missed", "all" to "All stays")
    Module.TASKS -> listOf("" to "Mine", "unassigned" to "Available", "active" to "All active", "done" to "Completed")
    Module.ROOMS -> listOf("" to "All rooms", "attention" to "Need cleaning", "arrival" to "Arriving today", "clean" to "Clean")
    Module.REQUESTS -> listOf("" to "Active", "mine" to "Mine", "unassigned" to "Unassigned", "completed" to "Completed")
    Module.ORDERS -> listOf("" to "Active", "placed" to "New", "preparing" to "Preparing", "ready" to "Ready", "serving" to "On the way", "served" to "Delivered")
    Module.BILLING -> listOf("" to "Open bills", "departures" to "Departures", "invoiced" to "Invoiced", "all" to "All bills")
    Module.INBOX -> listOf("" to "Open chats", "guests" to "Guests", "enquiries" to "Enquiries")
    else -> emptyList()
}
@Composable private fun QueueScreen(s: HomeState, vm: HomeViewModel) {
    val roomTasks = s.module == Module.ROOMS && s.workspace?.can("tasks.read") == true
    val rows = s.data.rows(if(roomTasks) "rooms" else if(s.module == Module.INBOX) "conversations" else "rows")
    val total = s.data.number(if(roomTasks) "room_total" else "total")
    var search by remember { mutableStateOf(s.query) }; var roomNotice by remember { mutableStateOf(false) }
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading(s.module.label, when(s.module) { Module.TASKS -> "Claim work, follow the checklist and finish it."; Module.ORDERS -> "Orders and delivery updates in one place."; Module.INBOX -> "Guests and new booking enquiries."; else -> "${total} ${if(s.module == Module.BILLING) "guest bills" else "results"} · hotel time" }) }
        item { FilterBar(if(s.module == Module.ROOMS && !roomTasks) listOf("" to "Active rooms", "dirty" to "Needs cleaning", "occupied" to "Occupied", "blocked" to "Blocked") else filters(s.module), s.filter, !s.busy, vm::setFilter) }
        item { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(search, { search = it.take(100) }, label = { Text("Search ${s.module.label.lowercase()}") }, singleLine = true, modifier = Modifier.weight(1f)); IconButton(onClick = { vm.search(search) }, enabled = !s.loading && !s.busy) { Icon(StaffIcons.Search, "Search") } } }
        if(s.module == Module.GUESTS && s.workspace?.can("reservations.write") == true) item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Button(onClick = { vm.book() }, enabled = !s.busy && !s.loading, modifier = Modifier.weight(1f)) { Text("New reservation") }; if(s.workspace.can("frontdesk.manage")) OutlinedButton(onClick = { vm.book(true) }, enabled = !s.busy && !s.loading, modifier = Modifier.weight(1f)) { Text("Walk-in") } }
        }
        val createMode = when(s.module) { Module.TASKS, Module.ROOMS -> WorkMode.TASK; Module.REQUESTS -> WorkMode.REQUEST; Module.ORDERS -> WorkMode.ORDER; else -> null }
        if(createMode != null && s.workspace?.can(createMode.permission) == true) item {
            Button(onClick = { vm.newWork(createMode) }, enabled = !s.busy && !s.loading, modifier = Modifier.fillMaxWidth()) { Text(createMode.title) }
        }
        if(s.module == Module.GUESTS && s.workspace?.can("frontdesk.manage") == true && rows.isNotEmpty()) item { Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { OutlinedButton(onClick = vm::toggleSelection, enabled = !s.busy && !s.loading) { Text(if(s.selecting) "Cancel selection" else "Select guests") }; if(s.selecting) TextButton(onClick = vm::selectPage, enabled = !s.busy && !s.loading) { Text("Select this page") } } }
        if(s.module == Module.GUESTS && s.selected.isNotEmpty()) item { Panel("${s.selected.size} guests selected") {
            Caption("Each stay is checked independently. Documents, room readiness, pending orders and billing checks still apply.")
            ConfirmButton(if(s.selected.first().text("status") == "confirmed") "Check in selected guests" else "Check out selected guests", "Continue for ${s.selected.size} guests? Ready stays will complete; other stays will show the reason they need attention.", !s.busy && !s.loading) { vm.bulkStay() }
            TextButton(onClick = vm::clearSelected, enabled = !s.busy) { Text("Clear selection") }
        } }
        if(rows.isEmpty() && !s.loading && s.error == null) item { Panel { Text("You're up to date", style = MaterialTheme.typography.titleMedium); Caption("No matching items in this view. Try another filter or refresh.") } }
        items(rows, key = { it.text("id", it.text("reservation_id")) }) { row ->
            if(s.module == Module.GUESTS && s.selecting && s.workspace?.can("frontdesk.manage") == true && row.text("status") in listOf("confirmed", "checked_in")) CheckAgreement("Select ${row.text("full_name", "guest")}", s.selected.any { it.text("id") == row.text("id") }, !s.busy && !s.loading) { vm.toggleStay(row) }
            RecordCard(s.module, row, s.workspace!!.hotel!!.currency, !s.busy) {
                when {
                    s.module == Module.ROOMS -> if(row.text("task_id").isNotBlank()) vm.open(Module.TASKS, row.text("task_id")) else if(s.workspace?.can("tasks.assign") == true) vm.newWork(WorkMode.TASK, room = row.text("id")) else roomNotice = true
                    s.module == Module.BILLING -> vm.open(Module.BILLING, row.text("reservation_id"))
                    else -> vm.open(s.module, row.text("id"))
                }
            }
        }
        if(total > 0) item { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = { vm.page(-1) }, enabled = s.page > 1 && !s.loading) { Text("Previous") }; Text("Page ${s.page}", style = MaterialTheme.typography.bodyMedium); TextButton(onClick = { vm.page(1) }, enabled = s.page * (if(roomTasks) 12 else if(s.module == Module.INBOX) 25 else 20) < total && !s.loading) { Text("Next") } } }
    }
    if(roomNotice) AlertDialog(onDismissRequest = { roomNotice = false }, title = { Text("Room readiness") }, text = { Text("There is no cleaning task available to you for this room. A task manager can schedule or assign cleaning from the hotel workspace. Existing checklists must be completed before marking rooms clean.") }, confirmButton = { TextButton(onClick = { roomNotice = false }) { Text("Got it") } })
}
@Composable private fun RecordCard(module: Module, row: kotlinx.serialization.json.JsonObject, currency: String, enabled: Boolean, open: () -> Unit) {
    val title = when(module) { Module.GUESTS -> row.text("full_name", "Guest"); Module.BILLING -> row.text("guest_name", "Guest bill"); Module.ROOMS -> row.text("name"); Module.INBOX -> row.text("contact_name", row.text("wa_contact_id", "Guest")); Module.ORDERS -> row.text("room", row.text("table_label", "Order ${row.text("id").take(8).uppercase()}")); else -> row.text("title") }
    val status = when(module) { Module.ROOMS -> row.text("housekeeping_status"); Module.BILLING -> row.text("stay_status"); else -> row.text("status") }
    Panel(modifier = Modifier.clickable(enabled = enabled, onClick = open)) {
        Row(verticalAlignment = Alignment.CenterVertically) { Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold); Icon(StaffIcons.ChevronRight, "Open") }
        if(status.isNotBlank()) StatusTag(status)
        when(module) {
            Module.GUESTS -> { Caption("${row.text("room", "Room unassigned")} · ${displayDay(row.text("check_in"))} → ${displayDay(row.text("check_out"))}"); Caption("${row.number("adults") + row.number("children")} members") }
            Module.TASKS -> { Caption("${row.text("room", "General work")} · ${label(row.text("priority"))}"); Caption("${row.number("check_done")} / ${row.number("check_total")} checks · ${row.text("assignee_name", "Unassigned")}") }
            Module.REQUESTS -> { Caption("${row.text("guest_name")} · ${row.text("room", "Room unassigned")}"); if(row.flag("overdue")) Notice("Response target overdue") }
            Module.ROOMS -> { Caption(row.text("type_name")); if(row.flag("occupied")) Caption("Guest currently in house"); if(row.flag("arrival_today")) Caption("Check-in expected today") }
            Module.ORDERS -> { row.rows("items").take(3).forEach { Text("${it.number("quantity")} × ${it.text("name")}", style = MaterialTheme.typography.bodyMedium) }; Caption("${row.number("item_count")} items · ${row.text("guest_name", "Restaurant")}") }
            Module.BILLING -> { Text(money(row.amount("projected_balance"), currency), style = MaterialTheme.typography.titleLarge); Caption(if(row.amount("projected_balance").signum() < 0) "Guest credit / refund to settle" else "Estimated final balance"); Caption(row.text("room", "Room unassigned")) }
            Module.INBOX -> { Text(row.text("preview"), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium); if(row.number("unread") > 0) Caption("${row.number("unread")} unread"); if(row.flag("human_handoff")) Caption("Reception handling · automation paused") }
            else -> Unit
        }
    }
}
@Composable private fun MoreScreen(s: HomeState, vm: HomeViewModel, signOut: () -> Unit) {
    val w = s.workspace ?: return
    LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Heading("Your workspace", "${w.name} · ${w.roleLabel}") }
        items(w.modules, key = { it.name }) { m -> Card(onClick = { vm.selectModule(m) }, modifier = Modifier.fillMaxWidth()) { ListItem(headlineContent = { Text(m.label) }, leadingContent = { Icon(moduleIcon(m), null) }, trailingContent = { Icon(StaffIcons.ChevronRight, null) }) } }
        if(w.isOwner || w.can("staff.manage")) item { Panel("Hotel administration") { Caption("Room setup, rates, team invitations and messaging configuration are available in the web workspace."); WebButton(w.hotel?.id, "settings", "Open hotel settings"); WebButton(w.hotel?.id, "whatsapp", "WhatsApp setup"); WebButton(w.hotel?.id, "staff", "Staff attendance & pay") } }
        item { Panel("Your account") { Field("Signed in", w.name); Field("Role", w.roleLabel); Caption("Access is managed by your hotel's owner. The app refreshes permissions while it is open."); WebButton(null, "privacy", "Privacy policy"); OutlinedButton(onClick = signOut, modifier = Modifier.fillMaxWidth(), enabled = !s.busy) { Icon(StaffIcons.Logout, null); Spacer(Modifier.width(8.dp)); Text("Sign out") } } }
    }
}
