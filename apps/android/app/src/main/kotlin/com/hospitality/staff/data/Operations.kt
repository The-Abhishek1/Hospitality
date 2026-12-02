package com.hospitality.staff.data

import kotlinx.serialization.json.*
import java.math.BigDecimal
import java.math.RoundingMode

data class FoodChoice(val item: JsonObject, val size: JsonObject = EmptyJson) {
    val key get() = item.text("id") + ":" + size.text("id")
    val name get() = item.text("name") + if(size.isNotEmpty()) " · ${size.text("label")}" else ""
    val price get() = if(size.isNotEmpty()) size.amount("price") else item.amount("price")
    val tax get() = item.amount("tax_rate_percent")
    fun payload(quantity: Int) = json("menu_item_id" to item.text("id"), "version" to item.number("version"), "quantity" to quantity,
        "variant_id" to size.text("id").ifBlank { null }, "variant_version" to if(size.isEmpty()) null else size.number("version"))
}
data class CartLine(val choice: FoodChoice, val quantity: Int)
data class CartTotal(val subtotal: BigDecimal, val tax: BigDecimal) { val total get() = subtotal + tax }
fun foodChoices(menu: List<JsonObject>, kind: String): List<FoodChoice> = menu.filter {
    it.text("service_scope", "both") in setOf("both", kind) && it.text("active", "true") != "false" && it.text("deleted_at").isBlank()
}.flatMap { item -> if(item.text("pricing_mode") == "sizes") item.rows("variants").filter { it.text("active", "true") != "false" }.map { FoodChoice(item, it) } else listOf(FoodChoice(item)) }
fun cartTotal(lines: List<CartLine>): CartTotal {
    require(lines.size <= 30 && lines.map { it.choice.key }.distinct().size == lines.size)
    var sub = BigDecimal.ZERO; var tax = BigDecimal.ZERO
    lines.forEach {
        require(it.quantity in 1..50 && it.choice.price.signum() >= 0 && it.choice.tax.signum() >= 0)
        val amount = it.choice.price * it.quantity.toBigDecimal()
        sub += amount; tax += (amount * it.choice.tax).movePointLeft(2).setScale(2, RoundingMode.HALF_UP)
    }
    require(sub + tax <= BigDecimal("9999999999.99"))
    return CartTotal(sub.setScale(2), tax.setScale(2))
}
fun checklistLines(value: String) = value.lines().map(String::trim).filter(String::isNotBlank)
fun validWorkTarget(value: String, max: Int = 10080) = value.isBlank() || (value.matches(Regex("\\d{1,5}")) && value.toInt() in 1..max)
fun validChecklist(value: String): Boolean {
    val lines = checklistLines(value)
    return lines.size <= 200 && lines.all { it.length <= 160 } && lines.map { it.substringBefore(" › ", "General") }.distinct().size <= 25
}
