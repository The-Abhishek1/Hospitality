package com.hospitality.staff.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hospitality.staff.*
import com.hospitality.staff.data.*
import kotlinx.serialization.json.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun OperationsScreen(session: WorkSession, userId: String, completed: (WorkResult) -> Unit, close: (Boolean) -> Unit, vm: OperationsViewModel = viewModel(key = "operations-$userId")) {
    val s by vm.state.collectAsStateWithLifecycle(); val f = s.form; val list = rememberLazyListState()
    val activity = LocalContext.current as? android.app.Activity
    var exit by remember(session.id) { mutableStateOf(false) }
    LaunchedEffect(session.id) { vm.start(session) }
    LaunchedEffect(s.result) { s.result?.let(completed) }
    LaunchedEffect(s.error, s.review) { if(s.error != null || s.review) list.scrollToItem(0) }
    DisposableEffect(vm) { onDispose { if(activity?.isChangingConfigurations != true) vm.clear() } }
    BackHandler { if(!s.saving) exit = true }
    val enabled = !s.loading && !s.saving && !s.uncertain
    Scaffold(topBar = { TopAppBar(title = { Column { Text(session.mode.title, style = MaterialTheme.typography.titleMedium); Caption(session.hotel.name) } }, navigationIcon = { IconButton(onClick = { exit = true }, enabled = !s.saving) { Icon(StaffIcons.ArrowBack, "Back") } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if(s.loading || s.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f).testTag("work-form"), state = list, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if(s.error != null) item { Notice(s.error!!, true) }
                when {
                    s.loading -> item { Text("Loading your hotel's options…") }
                    s.setup.isEmpty() -> item { OutlinedButton(onClick = vm::load) { Text("Reload options") } }
                    s.review -> item { WorkReview(s) }
                    else -> {
                        item { Heading("1. ${when(session.mode) { WorkMode.TASK -> "Work & assignment"; WorkMode.REQUEST -> "Guest & service"; WorkMode.ORDER -> "Guest & destination" }}") }
                        if(session.mode == WorkMode.ORDER) item {
                            FilterBar(listOf("room_service" to "Room service", "restaurant" to "Restaurant"), f.destination, enabled) { destination -> vm.change { it.copy(destination = destination, cart = emptyList()) } }
                            Caption("Changing the destination clears the cart because available items can differ.")
                        }
                        if(session.mode != WorkMode.TASK) item { StaySelector(s, enabled, vm) }
                        if(session.mode == WorkMode.REQUEST) item {
                            DeskPicker("Service", f.service, listOf("" to "Custom request") + s.setup.rows("services").map { it.text("id") to "${it.text("category")} · ${it.text("name")}" }, enabled, vm::service)
                            s.setup.rows("services").find { it.text("id") == f.service }?.let { service ->
                                if(service.text("description").isNotBlank()) Caption(service.text("description"))
                                if(service.text("task_kind").isNotBlank()) Caption("Routes to ${label(service.text("task_kind"))}. ${service.text("assignee_name", "The hotel team's assignment rules apply.")}")
                            }
                        }
                        if(session.mode == WorkMode.TASK) item {
                            DeskPicker("Work type", f.kind, listOf("housekeeping" to "Housekeeping", "maintenance" to "Maintenance", "general" to "General"), enabled, vm::kind)
                            DeskPicker("Room", f.room, listOf("" to "General work / no room") + s.setup.rows("rooms").map { it.text("id") to "${it.text("name")} · ${label(it.text("housekeeping_status"))}" }, enabled) { id -> vm.change { it.copy(room = id) } }
                            DeskPicker("Assign to", f.assignee, listOf("" to "Unassigned") + s.setup.rows("assignees").map { it.text("id") to it.text("name") }, enabled) { id -> vm.change { it.copy(assignee = id) } }
                            if(s.setup.rows("departments").isNotEmpty()) DeskPicker("Department", f.department, listOf("" to "No department") + s.setup.rows("departments").map { it.text("id") to it.text("name") }, enabled) { id -> vm.change { it.copy(department = id) } }
                        }
                        if(session.mode != WorkMode.ORDER) item { WorkText("Title", f.title, enabled, true) { text -> vm.change { it.copy(title = text.take(200)) } } }
                        if(session.mode == WorkMode.ORDER && f.destination == "restaurant") item { WorkText("Table / restaurant reference", f.table, enabled, true) { text -> vm.change { it.copy(table = text.take(40)) } } }
                        item { Panel("Response details") {
                            DeskPicker("Priority", f.priority, (if(session.mode == WorkMode.ORDER) listOf("normal", "high", "urgent") else listOf("low", "normal", "high", "urgent")).map { it to label(it) }, enabled) { value -> vm.change { it.copy(priority = value) } }
                            OutlinedTextField(f.target, { value -> vm.change { it.copy(target = value.take(5)) } }, label = { Text("Target in minutes (optional)") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, enabled = enabled, modifier = Modifier.fillMaxWidth())
                            WorkText(if(session.mode == WorkMode.ORDER) "Kitchen notes / allergies" else "Details (optional)", f.notes, enabled) { text -> vm.change { it.copy(notes = text.take(2000)) } }
                        } }
                        if(session.mode == WorkMode.TASK) item { Panel("Required checklist · ${checklistLines(f.checklist).size} checks") {
                            Caption("Housekeeping starts with this hotel's saved checklist. One check per line. Use Bedroom › Refresh linen to group checks. Up to 200 checks in 25 categories.")
                            OutlinedTextField(f.checklist, { value -> vm.change { it.copy(checklist = value.take(33000)) } }, label = { Text("Checklist") }, minLines = 4, maxLines = 10, enabled = enabled, modifier = Modifier.fillMaxWidth())
                            if(f.kind == "housekeeping" && f.room.isNotBlank()) Caption("Creating this task marks the room as needing cleaning. Staff must complete every check before finishing it.")
                        } }
                        if(session.mode == WorkMode.ORDER) item { FoodMenu(s, vm, enabled) }
                    }
                }
            }
            if(s.setup.isNotEmpty() && !s.loading) Surface(shadowElevation = 6.dp) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if(session.mode == WorkMode.ORDER) runCatching { cartTotal(f.cart) }.getOrNull()?.let { total ->
                    val count = f.cart.sumOf { it.quantity }
                    Field("$count ${if(count == 1) "item" else "items"} · total with tax", money(total.total, s.setup.text("currency", session.hotel.currency)))
                }
                if(s.review) {
                    ConfirmButton(if(s.uncertain) "Retry same request" else when(session.mode) { WorkMode.TASK -> "Create task"; WorkMode.REQUEST -> "Create guest request"; WorkMode.ORDER -> "Place food order" },
                        "Save this ${when(session.mode) { WorkMode.TASK -> "task and checklist"; WorkMode.REQUEST -> "guest request"; WorkMode.ORDER -> "food order" }}? The hotel will see it immediately. Enabled progress notifications follow the hotel's WhatsApp settings.", !s.saving) { vm.save() }
                    TextButton(onClick = vm::edit, enabled = enabled) { Text("Back to edit") }
                } else Button(onClick = vm::review, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Review & continue") }
            } }
        }
    }
    if(exit) AlertDialog(onDismissRequest = { exit = false }, title = { Text(if(s.uncertain) "Check the result first" else "Leave this form?") }, text = { Text(if(s.uncertain) "This request may already have saved. Return to the list and check before creating another copy." else "Unsaved details will be discarded.") }, confirmButton = { TextButton(onClick = { close(s.uncertain) }) { Text("Return to list") } }, dismissButton = { TextButton(onClick = { exit = false }) { Text("Keep editing") } })
}

@Composable private fun WorkText(title: String, value: String, enabled: Boolean, singleLine: Boolean = false, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(title) }, enabled = enabled, singleLine = singleLine, minLines = if(singleLine) 1 else 3, maxLines = if(singleLine) 1 else 6, modifier = Modifier.fillMaxWidth())
}
@Composable private fun StaySelector(s: WorkState, enabled: Boolean, vm: OperationsViewModel) {
    var query by remember(s.session?.id) { mutableStateOf("") }
    val selected = s.form.stay
    val options = (listOfNotNull(selected.takeIf { it.isNotEmpty() }) + s.setup.rows("stays")).distinctBy { it.text("id") }
    Panel(if(s.session?.mode == WorkMode.ORDER) "In-house guest" else "Guest stay") {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it.take(100) }, label = { Text("Find guest / booking") }, singleLine = true, enabled = enabled, modifier = Modifier.weight(1f))
            IconButton(onClick = { vm.searchGuests(query) }, enabled = enabled && !s.searching) { Icon(StaffIcons.Search, "Find guest") }
        }
        if(s.searching) LinearProgressIndicator(Modifier.fillMaxWidth())
        if(s.searchError != null) Notice(s.searchError, true)
        DeskPicker("Guest stay", selected.text("id"), listOf("" to if(s.form.destination == "restaurant" && s.session?.mode == WorkMode.ORDER) "Restaurant guest / no room bill" else "Choose a guest") + options.map { it.text("id") to "${it.text("guest_name")} · ${it.text("room", "Room unassigned")} · ${it.text("id").take(8).uppercase()}" }, enabled) { id -> vm.change { it.copy(stay = options.find { row -> row.text("id") == id } ?: EmptyJson) } }
        Caption("${s.setup.number("stay_total")} matching stays. Shows up to 20 results; search for another guest. Only eligible stays can be selected.")
    }
}
@Composable private fun FoodMenu(s: WorkState, vm: OperationsViewModel, enabled: Boolean) {
    var query by remember { mutableStateOf("") }; var category by remember { mutableStateOf("") }; var diet by remember { mutableStateOf("") }; var page by remember { mutableIntStateOf(0) }
    var refresh by remember { mutableStateOf(false) }
    val choices = foodChoices(s.setup.rows("menu"), s.form.destination)
    val currency = s.setup.text("currency", s.session!!.hotel.currency)
    val filtered = choices.filter { (query.isBlank() || "${it.name} ${it.item.text("description")}".contains(query, true)) && (category.isBlank() || it.item.text("category") == category) && (diet.isBlank() || it.item.text("dietary_type") == diet) }
    LaunchedEffect(query, category, diet, s.form.destination) { page = 0 }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading("2. Add food", "Choose sizes and quantities. Prices and availability are checked again when the order is placed.")
        TextButton(onClick = { refresh = true }, enabled = enabled) { Icon(StaffIcons.Refresh, null, Modifier.size(16.dp)); Spacer(Modifier.width(6.dp)); Text("Refresh prices & availability") }
        WorkText("Search food", query, enabled, true) { query = it }
        DeskPicker("Category", category, listOf("" to "All categories") + choices.map { it.item.text("category") }.distinct().map { it to it }, enabled) { category = it }
        FilterBar(listOf("" to "All food", "veg" to "Veg", "non_veg" to "Non-veg", "vegan" to "Vegan", "egg" to "Egg"), diet, enabled) { diet = it }
        if(choices.isEmpty()) Notice("No items are available for this destination. Add or enable items in the hotel's food menu.")
        else if(filtered.isEmpty()) Caption("No matching food. Try another filter.")
        filtered.drop(page * 8).take(8).forEach { choice ->
            val qty = s.form.cart.find { it.choice.key == choice.key }?.quantity ?: 0
            Panel(choice.name) {
                Caption("${choice.item.text("category")} · ${label(choice.item.text("dietary_type", "unspecified"))}")
                if(choice.item.text("description").isNotBlank()) Caption(choice.item.text("description"))
                if(choice.item.text("dietary_notes").isNotBlank()) Text(choice.item.text("dietary_notes"), fontWeight = FontWeight.Medium)
                Field("Price before tax", money(choice.price, currency)); Caption("${choice.tax.stripTrailingZeros().toPlainString()}% tax")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    OutlinedButton(onClick = { vm.quantity(choice, -1) }, enabled = enabled && qty > 0) { Text("−") }
                    Text(qty.toString(), fontWeight = FontWeight.Bold)
                    Button(onClick = { vm.quantity(choice, 1) }, enabled = enabled && qty < 50) { Text(if(qty == 0) "Add" else "+") }
                }
            }
        }
        if(filtered.size > 8) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { page-- }, enabled = enabled && page > 0) { Text("Previous food") }
            Text("${page + 1} / ${maxOf(1, (filtered.size + 7) / 8)}")
            TextButton(onClick = { page++ }, enabled = enabled && (page + 1) * 8 < filtered.size) { Text("Next food") }
        }
        if(s.form.cart.isNotEmpty()) Panel("Your cart") { s.form.cart.forEach { line -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${line.quantity} × ${line.choice.name}", Modifier.weight(1f)); TextButton(onClick = { vm.quantity(line.choice, -line.quantity) }, enabled = enabled) { Text("Remove") }
        } } }
    }
    if(refresh) AlertDialog(onDismissRequest = { refresh = false }, title = { Text("Refresh the food menu?") }, text = { Text("Reload current prices and availability. Your cart will be cleared; the guest and kitchen notes will stay.") }, confirmButton = { TextButton(onClick = { refresh = false; vm.load() }) { Text("Refresh & clear cart") } }, dismissButton = { TextButton(onClick = { refresh = false }) { Text("Cancel") } })
}
@Composable private fun WorkReview(s: WorkState) {
    val f = s.form; val setup = s.setup; val session = s.session!!
    Panel("Review before saving") {
        if(session.mode != WorkMode.ORDER) Text(f.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if(session.mode == WorkMode.TASK) {
            Field("Work type", label(f.kind)); Field("Room", setup.rows("rooms").find { it.text("id") == f.room }?.text("name") ?: "General work")
            Field("Assigned to", setup.rows("assignees").find { it.text("id") == f.assignee }?.text("name") ?: "Unassigned")
            Caption("${checklistLines(f.checklist).size} required checks")
        } else {
            Field("Guest", f.stay.text("guest_name", "Restaurant guest")); Field("Room", f.stay.text("room", "No room charge"))
            if(session.mode == WorkMode.ORDER) {
                Field("Destination", label(f.destination)); if(f.table.isNotBlank()) Field("Table", f.table)
                f.cart.forEach { line -> Field("${line.quantity} × ${line.choice.name}", money(line.choice.price * line.quantity.toBigDecimal(), setup.text("currency", session.hotel.currency))) }
                val total = cartTotal(f.cart); HorizontalDivider(); Field("Tax", money(total.tax, setup.text("currency", session.hotel.currency))); Field("Total", money(total.total, setup.text("currency", session.hotel.currency)))
                Caption(if(f.stay.isNotEmpty()) "Linked to this guest's room bill. No payment is collected here." else "Restaurant order. No payment is collected here.")
            }
        }
        Field("Priority", label(f.priority)); if(f.target.isNotBlank()) Field("Response target", "${f.target} minutes")
        if(f.notes.isNotBlank()) Text(f.notes)
    }
}
