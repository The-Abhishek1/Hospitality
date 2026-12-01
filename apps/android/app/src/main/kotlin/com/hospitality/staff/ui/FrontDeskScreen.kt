package com.hospitality.staff.ui

import android.app.DatePickerDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hospitality.staff.*
import com.hospitality.staff.data.*
import kotlinx.serialization.json.*
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun FrontDeskScreen(session: DeskSession, userId: String, completed: (DeskResult) -> Unit, close: (Boolean) -> Unit, vm: FrontDeskViewModel = viewModel(key = "desk-$userId")) {
    val s by vm.state.collectAsStateWithLifecycle(); val f = s.form
    val list = rememberLazyListState()
    var exit by remember(session.id) { mutableStateOf(false) }
    val activity = LocalContext.current as? android.app.Activity
    LaunchedEffect(session.id) { vm.start(session) }
    LaunchedEffect(s.result) { s.result?.let(completed) }
    LaunchedEffect(s.error) { if(s.error != null && s.session?.id == session.id) list.scrollToItem(0) }
    LaunchedEffect(s.step) { if(s.session?.id == session.id) list.scrollToItem(0) }
    DisposableEffect(vm) { onDispose { if(activity?.isChangingConfigurations != true) vm.clear() } }
    BackHandler { if(!s.saving) exit = true }
    val title = when(session.mode) { DeskMode.GUEST -> "Edit guest details"; DeskMode.STAY -> "Change stay"; else -> if(f.walkIn) "Walk-in check-in" else "New reservation" }
    Scaffold(topBar = { TopAppBar(title = { Column { Text(title, style = MaterialTheme.typography.titleMedium); Caption(session.hotel.name) } }, navigationIcon = { IconButton(onClick = { exit = true }, enabled = !s.saving) { Icon(StaffIcons.ArrowBack, "Back") } }) }) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).imePadding()) {
            if(s.loading || s.saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(s.session?.id == session.id) LazyColumn(modifier = Modifier.weight(1f), state = list, contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if(s.error != null) item { Notice(s.error!!, true) }
                when {
                    session.mode == DeskMode.GUEST -> item { GuestEdit(s, vm) }
                    s.loading && s.setup.isEmpty() -> item { Text("Loading room types and booking settings…") }
                    s.setup.isEmpty() -> item { OutlinedButton(onClick = vm::retrySetup) { Text("Reload booking options") } }
                    s.setup.rows("types").isEmpty() -> item { Panel("Add rooms first") { Text("This hotel needs room types and active rooms before taking bookings."); WebButton(session.hotel.id, "inventory", "Set up rooms") } }
                    else -> {
                        if(session.mode == DeskMode.BOOKING && session.canWalkIn) item {
                            FilterBar(listOf("reservation" to "Reserve a stay", "walk_in" to "Walk-in & check in"), if(f.walkIn) "walk_in" else "reservation", !s.saving && !s.loading && !s.uncertain) { mode -> vm.change(true) { it.copy(walkIn = mode == "walk_in", checkIn = if(mode == "walk_in") session.today else it.checkIn) } }
                            if(f.walkIn) Caption("For guests arriving now. Their booking is saved even if documents or room readiness still need attention.")
                        }
                        item { Text(if(s.step == 1) "1. Dates & room" else "2. ${if(session.mode == DeskMode.STAY) "Review changes" else "Guest & confirmation"}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold) }
                        if(s.step == 1) item { StayForm(s, vm) }
                        else {
                            item { QuoteReview(s, vm) }
                            if(session.mode == DeskMode.BOOKING) item { BookingGuest(s, vm) }
                            item { TextButton(onClick = vm::previous, enabled = !s.saving && !s.uncertain) { Text("Change dates or room type") } }
                        }
                    }
                }
            }
            if(s.session?.id == session.id && session.mode != DeskMode.GUEST && s.step == 2) Surface(shadowElevation = 6.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if(s.uncertain) Notice("Retry the same request to check its result. Check the guest list before creating another booking.")
                    Field("Room total", money(s.quote?.amount("total") ?: java.math.BigDecimal.ZERO, session.hotel.currency))
                    ConfirmButton(if(s.uncertain) "Retry same request" else when { session.mode == DeskMode.STAY -> "Save stay changes"; f.walkIn -> "Book & check in"; else -> "Confirm reservation" },
                        "${displayDay(f.checkIn)} → ${displayDay(f.checkOut)} · ${money(s.quote?.amount("total") ?: java.math.BigDecimal.ZERO, session.hotel.currency)}. ${if(f.walkIn) "Document and room-readiness checks still apply." else "Availability and prices are checked again before saving."}", !s.saving && !s.loading) { vm.save() }
                }
            }
        }
    }
    if(exit) AlertDialog(onDismissRequest = { exit = false }, title = { Text(if(s.uncertain) "Check the saved result first" else "Leave this form?") }, text = { Text(if(s.uncertain) "The request may already have saved. Return to the guest list and check before creating another booking." else "Your unsaved changes will be discarded.") }, confirmButton = { TextButton(onClick = { close(s.uncertain) }) { Text(if(s.uncertain) "Return to guest list" else "Leave form") } }, dismissButton = { TextButton(onClick = { exit = false }) { Text("Keep editing") } })
}

@Composable fun DeskPicker(title: String, selected: String, options: List<Pair<String, String>>, enabled: Boolean, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }; var search by remember { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = { search = ""; open = true }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(options.find { it.first == selected }?.second ?: "Choose…", modifier = Modifier.weight(1f)); Icon(StaffIcons.ExpandMore, null) }
    }
    if(open) AlertDialog(onDismissRequest = { open = false }, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if(options.size > 6) OutlinedTextField(search, { search = it.take(100) }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                val matches = options.filter { it.second.contains(search, true) }
                if(matches.isEmpty()) item { Text("No matching options") }
                items(matches, key = { it.first }) { (id, name) -> TextButton(onClick = { onSelect(id); open = false }, modifier = Modifier.fillMaxWidth()) { Text(name, Modifier.fillMaxWidth()) } }
            }
        }
    }, confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } })
}
@Composable private fun DeskDate(title: String, value: String, min: String, enabled: Boolean, onChange: (String) -> Unit) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = {
            val d = runCatching { LocalDate.parse(value) }.getOrDefault(LocalDate.now())
            DatePickerDialog(context, { _, y, m, day -> onChange(LocalDate.of(y, m + 1, day).toString()) }, d.year, d.monthValue - 1, d.dayOfMonth).apply {
                datePicker.minDate = LocalDate.parse(min).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }.show()
        }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Icon(StaffIcons.DateRange, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(displayDay(value)) }
    }
}
@Composable private fun StayForm(s: DeskState, vm: FrontDeskViewModel) {
    val f = s.form; val session = s.session!!; val enabled = !s.loading && !s.saving && !s.uncertain
    Panel {
        DeskDate("Check-in", f.checkIn, session.today, enabled && !f.walkIn) { value -> vm.change(true) { it.copy(checkIn = value, checkOut = if(it.checkOut <= value) LocalDate.parse(value).plusDays(1).toString() else it.checkOut) } }
        DeskDate("Check-out", f.checkOut, LocalDate.parse(f.checkIn).plusDays(1).toString(), enabled) { value -> vm.change(true) { it.copy(checkOut = value) } }
        DeskPicker("Room type", f.type, s.setup.rows("types").map { it.text("id") to "${it.text("name")} · up to ${it.number("max_occupancy")} members" }, enabled) { id -> vm.change(true) { it.copy(type = id, unit = "") } }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(f.adults, { value -> vm.change(true) { it.copy(adults = value.filter(Char::isDigit).take(3)) } }, label = { Text("Adults") }, enabled = enabled, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
            OutlinedTextField(f.children, { value -> vm.change(true) { it.copy(children = value.filter(Char::isDigit).take(3)) } }, label = { Text("Children") }, enabled = enabled, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
        }
        DeskPicker("Rate plan", f.rate, listOf("" to "Room's standard price") + s.setup.rows("rates").map { it.text("id") to it.text("name") }, enabled) { value -> vm.change(true) { it.copy(rate = value) } }
        Caption("Dates and timings use ${session.hotel.timezone}. Custom date prices are included in the quote.")
        Button(onClick = vm::quote, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text("Check availability & continue") }
    }
}
@Composable private fun QuoteReview(s: DeskState, vm: FrontDeskViewModel) {
    val q = s.quote ?: return; val f = s.form; val session = s.session!!; val enabled = !s.loading && !s.saving && !s.uncertain
    Panel("Your stay") {
        Field("Check-in", "${displayDay(f.checkIn)} · ${s.setup.obj("defaults").text("check_in_time", "Hotel time")}")
        Field("Check-out", "${displayDay(f.checkOut)} · ${s.setup.obj("defaults").text("check_out_time", "Hotel time")}")
        Field("Nights / members", "${q.number("nights")} / ${(f.adults.toIntOrNull() ?: 0) + (f.children.toIntOrNull() ?: 0)}")
        Field("Room total", money(q.amount("total"), session.hotel.currency))
        Caption("Room price for the full stay. Meals and extras are billed separately.")
        DeskPicker("Available room", f.unit, listOf("" to "Assign an available room automatically") + q.rows("rooms").map { it.text("id") to "${it.text("name")} · ${label(it.text("housekeeping_status"))}" }, enabled) { value -> vm.change { it.copy(unit = value) } }
        var nightly by remember { mutableStateOf(false) }
        if(q.rows("nightly").isNotEmpty()) {
            TextButton(onClick = { nightly = !nightly }) { Text(if(nightly) "Hide nightly prices" else "Show nightly prices") }
            if(nightly) { q.rows("nightly").take(14).forEach { Field(displayDay(it.text("night")), money(it.amount("amount"), session.hotel.currency)) }; if(q.rows("nightly").size > 14) Caption("First 14 nights shown. The quoted total includes every night.") }
        }
    }
}
@Composable private fun BookingGuest(s: DeskState, vm: FrontDeskViewModel) {
    val f = s.form; val enabled = !s.loading && !s.saving && !s.uncertain
    Panel("Guest details") {
        FilterBar(listOf("new" to "New guest", "returning" to "Returning guest"), if(f.returning) "returning" else "new", enabled) { mode -> vm.change { it.copy(returning = mode == "returning", guest = "", name = "", email = "", phone = "", contactPermission = false, evidence = "") } }
        if(f.returning) {
            DeskPicker("Choose a returning guest", f.guest, s.setup.rows("guests").map { it.text("id") to "${it.text("full_name")} · ${it.text("phone", it.text("email"))}" }, enabled, vm::chooseGuest)
            if(f.guest.isNotBlank()) { Field("WhatsApp / phone", f.phone); Field("Email", f.email) }
            Caption("Recent guests from this hotel. Choose the existing profile to keep their stay history together.")
        } else GuestFields(f, enabled, vm)
        OutlinedTextField(f.notes, { value -> vm.change { it.copy(notes = value.take(2000)) } }, label = { Text("Notes for reception (optional)") }, enabled = enabled, minLines = 2, modifier = Modifier.fillMaxWidth())
        val welcome = s.setup.obj("welcome")
        if(welcome.isNotEmpty()) Caption("Booking welcome: ${welcome.text("reason", label(welcome.text("state")))}")
        CheckAgreement("Guest agreed to one booking welcome on this verified WhatsApp number", f.contactPermission, enabled && f.phone.isNotBlank()) { checked -> vm.change { it.copy(contactPermission = checked) } }
        if(f.contactPermission) OutlinedTextField(f.evidence, { value -> vm.change { it.copy(evidence = value.take(1000)) } }, label = { Text("How did the guest agree?") }, placeholder = { Text("For example, requested WhatsApp confirmation at reception") }, enabled = enabled, modifier = Modifier.fillMaxWidth())
        Caption("Ongoing stay updates and offers remain separate choices for the guest. No payment is collected by this booking form.")
    }
}
@Composable private fun GuestFields(f: DeskForm, enabled: Boolean, vm: FrontDeskViewModel) {
    OutlinedTextField(f.name, { value -> vm.change { it.copy(name = value.take(120)) } }, label = { Text("Guest name") }, enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth())
    OutlinedTextField(f.phone, vm::phone, label = { Text("Phone / WhatsApp number") }, placeholder = { Text("Include country code, e.g. +91") }, enabled = enabled, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), modifier = Modifier.fillMaxWidth())
    OutlinedTextField(f.email, { value -> vm.change { it.copy(email = value.take(254)) } }, label = { Text("Email (optional)") }, enabled = enabled, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email), modifier = Modifier.fillMaxWidth())
}
@Composable private fun GuestEdit(s: DeskState, vm: FrontDeskViewModel) {
    val f = s.form; val enabled = !s.saving && !s.uncertain; val original = s.session!!.existing.obj("guest")
    Panel("Update guest profile") {
        GuestFields(f, enabled, vm)
        Caption("Changes apply to this guest's existing stays. Shared profiles require access to every linked hotel.")
        if(f.phone.trim() != original.text("phone").trim()) {
            Notice("Changing the phone removes the old number's WhatsApp permission and booking links. Verify the corrected number with the guest first.")
            CheckAgreement("I verified this phone correction and understand WhatsApp permission will reset", f.confirmPhone, enabled) { checked -> vm.change { it.copy(confirmPhone = checked) } }
        }
        OutlinedTextField(f.reason, { value -> vm.change { it.copy(reason = value.take(500)) } }, label = { Text("Reason for change") }, enabled = enabled, minLines = 2, modifier = Modifier.fillMaxWidth())
        ConfirmButton(if(s.uncertain) "Retry same change" else "Save guest details", "Save these corrections to the existing guest profile?", !s.saving) { vm.save() }
    }
}
