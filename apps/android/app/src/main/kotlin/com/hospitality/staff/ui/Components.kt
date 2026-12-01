package com.hospitality.staff.ui

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.hospitality.staff.BuildConfig
import com.hospitality.staff.data.*
import java.time.LocalDate

val Navy = Color(0xFF203C5E)
val Ink = Color(0xFF18324F)
@Composable fun HospitalityTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(primary = Navy, onPrimary = Color.White, primaryContainer = Color(0xFFE3EDF9), onPrimaryContainer = Ink,
        secondary = Color(0xFF496783), secondaryContainer = Color(0xFFE3EDF9), onSecondaryContainer = Ink,
        background = Color(0xFFF3F6FA), surface = Color.White, onSurface = Ink, onBackground = Ink,
        surfaceVariant = Color(0xFFE9EFF6), onSurfaceVariant = Color(0xFF496783), surfaceTint = Navy,
        surfaceContainer = Color(0xFFEEF3F9), surfaceContainerHighest = Color(0xFFE4EBF4), surfaceContainerLow = Color(0xFFF7F9FC), outline = Color(0xFFBAC8D8)),
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp)), content = content)
}
fun moduleIcon(module: Module): ImageVector = when(module) {
    Module.TODAY -> StaffIcons.Today; Module.GUESTS -> StaffIcons.PeopleAlt
    Module.TASKS -> StaffIcons.TaskAlt; Module.ROOMS -> StaffIcons.Bed
    Module.REQUESTS -> StaffIcons.RoomService; Module.ORDERS -> StaffIcons.Restaurant
    Module.BILLING -> StaffIcons.AccountBalanceWallet; Module.INBOX -> StaffIcons.ChatBubbleOutline
    Module.MORE -> StaffIcons.MoreHoriz
}
@Composable fun Panel(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            title?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
            content()
        }
    }
}
@Composable fun Heading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary) }
    }
}
@Composable fun StatusTag(status: String) {
    val color = when(status) {
        "dirty", "failed", "urgent", "no_show", "rejected" -> Color(0xFF9D3232)
        "placed", "new", "pending_payment", "in_progress", "preparing", "blocked" -> Color(0xFF895B0C)
        "clean", "done", "served", "completed", "approved", "delivered", "read" -> Color(0xFF2F6B50)
        else -> Navy
    }
    Surface(color = color.copy(alpha = .09f), shape = RoundedCornerShape(8.dp)) { Text(label(status), modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium, color = color) }
}
@Composable fun Caption(value: String) { Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.secondary) }
@Composable fun Field(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
        Text(value.ifBlank { "—" }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}
@Composable fun Notice(text: String, error: Boolean = false) {
    Surface(color = if(error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(12.dp)) {
        Text(text, Modifier.fillMaxWidth().padding(14.dp), color = if(error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium)
    }
}
@Composable fun FilterBar(options: List<Pair<String, String>>, selected: String, enabled: Boolean, change: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, title) -> FilterChip(selected == id, onClick = { change(id) }, enabled = enabled, label = { Text(title) }) }
    }
}
@Composable fun ConfirmButton(title: String, description: String, enabled: Boolean = true, reasonRequired: Boolean = false, onConfirm: (String) -> Unit) {
    var visible by remember { mutableStateOf(false) }; var reason by remember { mutableStateOf("") }
    Button(onClick = { visible = true; reason = "" }, enabled = enabled, modifier = Modifier.fillMaxWidth()) { Text(title) }
    if(visible) AlertDialog(onDismissRequest = { visible = false }, title = { Text(title) }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { Text(description); if(reasonRequired) OutlinedTextField(reason, { reason = it.take(500) }, label = { Text("Reason") }, minLines = 2) }
    }, confirmButton = { TextButton(enabled = !reasonRequired || reason.trim().length >= 3, onClick = { visible = false; onConfirm(reason.trim()) }) { Text("Confirm") } }, dismissButton = { TextButton(onClick = { visible = false }) { Text("Cancel") } })
}
@Composable fun CheckAgreement(label: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled) { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked, onChange, enabled = enabled); Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
    }
}
fun openHotelWeb(context: Context, hotel: String?, path: String = "") {
    val origin = BuildConfig.APP_URL.trimEnd('/')
    val target = if(hotel == null) "$origin/$path" else "$origin/p/$hotel/$path"
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(target)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
@Composable fun WebButton(hotel: String?, path: String, title: String = "Open full workspace") {
    val context = LocalContext.current
    OutlinedButton(onClick = { openHotelWeb(context, hotel, path) }, modifier = Modifier.fillMaxWidth()) { Text("$title ↗") }
}
@Composable fun DateRangeButton(from: String, to: String, enabled: Boolean, change: (String, String) -> Unit) {
    var show by remember { mutableStateOf(false) }; var start by remember { mutableStateOf(from) }; var end by remember { mutableStateOf(to) }
    val context = LocalContext.current
    fun pick(value: String, selected: (String) -> Unit) {
        val date = runCatching { LocalDate.parse(value) }.getOrDefault(LocalDate.now())
        DatePickerDialog(context, { _, year, month, day -> selected(LocalDate.of(year, month + 1, day).toString()) }, date.year, date.monthValue - 1, date.dayOfMonth).show()
    }
    OutlinedButton(onClick = { start = from; end = to; show = true }, enabled = enabled) { Icon(StaffIcons.DateRange, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text(if(from == to) displayDay(from) else "${displayDay(from)} – ${displayDay(to)}") }
    if(show) AlertDialog(onDismissRequest = { show = false }, title = { Text("Choose hotel dates") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { pick(start) { start = it } }, Modifier.fillMaxWidth()) { Text("From ${displayDay(start)}") }
            OutlinedButton(onClick = { pick(end) { end = it } }, Modifier.fillMaxWidth()) { Text("To ${displayDay(end)}") }
            Text("Dates use the hotel's timezone. Maximum 367 days.")
        }
    }, confirmButton = { TextButton(enabled = end >= start, onClick = { show = false; change(start, end) }) { Text("Apply dates") } }, dismissButton = { TextButton(onClick = { show = false }) { Text("Cancel") } })
}
