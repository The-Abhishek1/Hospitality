package com.hospitality.staff.data

import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.text.NumberFormat
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

val EmptyJson = JsonObject(emptyMap())
fun JsonObject.text(key: String, fallback: String = ""): String = (get(key) as? JsonPrimitive)?.contentOrNull ?: fallback
fun JsonObject.flag(key: String): Boolean = (get(key) as? JsonPrimitive)?.booleanOrNull == true
fun JsonObject.number(key: String): Int = text(key).toIntOrNull() ?: 0
fun JsonObject.obj(key: String): JsonObject = get(key) as? JsonObject ?: EmptyJson
fun JsonObject.rows(key: String = "rows"): List<JsonObject> = (get(key) as? JsonArray)?.mapNotNull { it as? JsonObject } ?: emptyList()
fun JsonObject.amount(key: String): BigDecimal = text(key).toBigDecimalOrNull() ?: BigDecimal.ZERO
fun json(vararg fields: Pair<String, Any?>): JsonObject = buildJsonObject {
    fields.forEach { (key, value) -> put(key, when (value) {
        null -> JsonNull
        is JsonElement -> value
        is Boolean -> JsonPrimitive(value)
        is Number -> JsonPrimitive(value)
        else -> JsonPrimitive(value.toString())
    }) }
}

data class Hotel(val id: String, val name: String, val timezone: String, val currency: String)
enum class Module(val label: String, val symbol: String, val path: String) {
    TODAY("Today", "today", ""), GUESTS("Guests", "guests", "reservations"),
    TASKS("My work", "tasks", "tasks"), ROOMS("Rooms", "rooms", "inventory"),
    REQUESTS("Requests", "requests", "requests"), ORDERS("Kitchen", "orders", "orders"),
    BILLING("Billing", "billing", "billing"), INBOX("Inbox", "inbox", "inbox"), MORE("More", "more", "")
}
data class Workspace(val userId: String, val name: String, val hotels: List<Hotel>, val hotel: Hotel?, val membership: String, val roles: Set<String>, val permissions: Set<String>, val day: String) {
    fun can(permission: String) = permissions.contains(permission)
    val isOwner get() = membership in setOf("owner", "admin")
    val roleLabel get() = when {
        membership == "owner" -> "Hotel owner"
        membership == "admin" -> "Administrator"
        "manager" in roles -> "Hotel manager"
        "front_desk" in roles -> "Front desk"
        "kitchen" in roles -> "Kitchen team"
        "housekeeping" in roles -> "Housekeeping"
        "maintenance" in roles -> "Maintenance"
        "accountant" in roles -> "Accounts"
        else -> "Hotel team"
    }
    val modules: List<Module> get() = buildList {
        // Navigation follows effective capabilities, including custom roles; RLS still enforces every call.
        if (can("reservations.read") || can("finance.read") || can("billing.manage")) add(Module.TODAY)
        if (can("reservations.read")) add(Module.GUESTS)
        if (can("tasks.read")) { add(Module.TASKS); add(Module.ROOMS) }
        else if (can("inventory.manage")) add(Module.ROOMS)
        if (can("guest_requests.read") || can("guest_requests.manage") || can("tasks.read")) add(Module.REQUESTS)
        if (can("orders.read") || can("orders.write") || can("orders.place")) add(Module.ORDERS)
        if (can("finance.read") || can("billing.manage")) add(Module.BILLING)
        if (can("whatsapp.use")) add(Module.INBOX)
    }
    val navigation: List<Module> get() {
        val preferred = when {
            isOwner -> listOf(Module.TODAY, Module.GUESTS, Module.BILLING)
            "front_desk" in roles || can("frontdesk.manage") -> listOf(Module.TODAY, Module.GUESTS, Module.INBOX)
            "kitchen" in roles || (can("orders.write") && !can("tasks.write")) -> listOf(Module.ORDERS, Module.REQUESTS, Module.TASKS)
            "accountant" in roles -> listOf(Module.BILLING, Module.TODAY, Module.GUESTS)
            can("tasks.read") -> listOf(Module.TASKS, Module.ROOMS, Module.REQUESTS)
            else -> modules
        }
        return (preferred.filter { it in modules }.take(3) + Module.MORE).distinct()
    }
    companion object {
        fun parse(data: JsonObject): Workspace {
            fun hotel(p: JsonObject) = Hotel(p.text("id"), p.text("name"), p.text("timezone", "Asia/Kolkata"), p.text("currency", "INR"))
            return Workspace(data.text("user_id"), data.text("name", "Team member"), data.rows("properties").map(::hotel),
                data.obj("property").takeIf { it.text("id").isNotEmpty() }?.let(::hotel), data.text("membership", "member"),
                (data["roles"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }?.toSet() ?: emptySet(),
                data.obj("permissions").filterValues { (it as? JsonPrimitive)?.booleanOrNull == true }.keys, data.text("day"))
        }
    }
}
fun displayDay(value: String): String = runCatching { LocalDate.parse(value.take(10)).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) }.getOrDefault("—")
fun displayTime(value: String, timezone: String): String = runCatching { Instant.parse(value).atZone(ZoneId.of(timezone)).format(DateTimeFormatter.ofPattern("dd-MM-yyyy · h:mm a", Locale.ENGLISH)) }.getOrDefault("—")
fun money(value: BigDecimal, currency: String): String = runCatching { NumberFormat.getCurrencyInstance(Locale("en", "IN")).apply { this.currency = Currency.getInstance(currency) }.format(value) }.getOrElse { "$currency ${value.toPlainString()}" }
fun label(value: String): String = when (value) {
    "confirmed" -> "Confirmed"; "checked_in" -> "In house"; "checked_out" -> "Checked out"; "no_show" -> "No-show"
    "pending_payment", "awaiting_payment" -> "Awaiting deposit"; "open" -> "To do"; "in_progress" -> "In progress"; "done" -> "Completed"
    "placed" -> "New order"; "ready" -> "Ready to serve"; "serving" -> "On the way"; "served" -> "Delivered"
    "dirty" -> "Needs cleaning"; "clean" -> "Clean"; "new" -> "New request"
    else -> value.replace('_', ' ').replaceFirstChar { it.uppercase() }
}
fun validMoney(value: String): Boolean = value.matches(Regex("^[0-9]{1,10}(\\.[0-9]{1,2})?$")) && (value.toBigDecimalOrNull() ?: BigDecimal.ZERO) > BigDecimal.ZERO
fun safeError(error: Throwable): String {
    val raw = error.message.orEmpty()
    return when {
        error is java.io.IOException || raw.contains("Unable to resolve", true) || raw.contains("timeout", true) || raw.contains("connect", true) -> "Connection interrupted. Refresh to check whether your action was saved before trying again."
        raw.contains("42501") || raw.contains("not permitted", true) -> "Your access has changed or this action is not allowed. Refresh and check with your hotel administrator."
        raw.contains("40001") || raw.contains("changed", true) -> "This record changed. Refresh and review the latest details."
        // PostgREST error descriptions contain SQL codes and request metadata; show only the domain message.
        else -> runCatching { Json.parseToJsonElement(raw.substring(raw.indexOf('{'), raw.lastIndexOf('}') + 1)).jsonObject.text("message") }.getOrNull()?.takeIf { it.length in 1..400 }
            ?: raw.lineSequence().firstOrNull { it.startsWith("Message:") }?.removePrefix("Message:")?.trim()?.take(400)
            ?: "Couldn't complete this action. Refresh and review the current record."
    }
}
