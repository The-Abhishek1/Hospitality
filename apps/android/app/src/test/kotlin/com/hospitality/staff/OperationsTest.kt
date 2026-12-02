package com.hospitality.staff

import com.hospitality.staff.data.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class OperationsTest {
    private fun item(id: String = "food", price: String = "99.95", tax: String = "5", scope: String = "both") = json("id" to id, "name" to "Soup", "version" to 4, "price" to price, "tax_rate_percent" to tax, "service_scope" to scope)
    @Test fun taxRoundsEachLineRatherThanTheCombinedCart() {
        val a = FoodChoice(item("a", "0.10", "5")); val b = FoodChoice(item("b", "0.10", "5"))
        val result = cartTotal(listOf(CartLine(a, 1), CartLine(b, 1)))
        assertEquals("0.02", result.tax.toPlainString()); assertEquals("0.22", result.total.toPlainString())
    }
    @Test fun sizesCarryTheirOwnPriceAndVersion() {
        val menu = JsonObject(item() + json("pricing_mode" to "sizes", "variants" to JsonArray(listOf(json("id" to "large", "label" to "Large", "price" to "175.50", "version" to 7), json("id" to "small", "active" to false)))))
        val choice = foodChoices(listOf(menu), "restaurant").single()
        assertEquals("Soup · Large", choice.name); assertEquals("large", choice.payload(3).text("variant_id")); assertEquals(7, choice.payload(3).number("variant_version"))
        assertEquals("552.83", cartTotal(listOf(CartLine(choice, 3))).total.toPlainString())
    }
    @Test fun unavailableAndWrongDestinationItemsCannotAppear() {
        assertTrue(foodChoices(listOf(item(scope = "restaurant"), JsonObject(item() + json("active" to false)), JsonObject(item() + json("deleted_at" to "2026-12-02"))), "room_service").isEmpty())
    }
    @Test fun duplicateLinesAndInvalidQuantitiesAreRejected() {
        val line = CartLine(FoodChoice(item()), 1)
        assertTrue(runCatching { cartTotal(listOf(line, line)) }.isFailure)
        assertTrue(runCatching { cartTotal(listOf(line.copy(quantity = 51))) }.isFailure)
        assertTrue(runCatching { cartTotal(listOf(line.copy(quantity = 0))) }.isFailure)
    }
    @Test fun roomServiceNeedsAnInHouseStayButRestaurantCanUseATable() {
        val session = WorkSession(Hotel("hotel", "Hotel", "Asia/Kolkata", "INR"), WorkMode.ORDER)
        val state = WorkState(session = session, form = WorkForm(cart = listOf(CartLine(FoodChoice(item()), 1))))
        assertEquals("Choose an in-house guest for room service.", validation(state))
        assertNull(validation(state.copy(form = state.form.copy(destination = "restaurant", table = "T4"))))
    }
    @Test fun checklistAllowsTwoHundredCategorizedChecksAndRejectsTooMany() {
        assertTrue(validChecklist((1..200).joinToString("\n") { "Bedroom › Check $it" }))
        assertFalse(validChecklist((1..201).joinToString("\n") { "Check $it" }))
        assertFalse(validChecklist((1..26).joinToString("\n") { "Category $it › Check" }))
    }
    @Test fun responseTargetUsesDifferentKitchenLimit() {
        assertTrue(validWorkTarget("10080")); assertFalse(validWorkTarget("10081")); assertFalse(validWorkTarget("0")); assertFalse(validWorkTarget("1.5"))
        assertTrue(validWorkTarget("1440", 1440)); assertFalse(validWorkTarget("1441", 1440)); assertTrue(validWorkTarget(""))
    }
}
