package com.hospitality.staff

import com.hospitality.staff.data.*
import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal

class WorkspaceTest {
    private fun workspace(member: String = "member", roles: Set<String> = emptySet(), permissions: Set<String>) = Workspace("user", "Team", listOf(Hotel("hotel", "Resort", "Asia/Kolkata", "INR")), Hotel("hotel", "Resort", "Asia/Kolkata", "INR"), member, roles, permissions, "2026-12-01")
    @Test fun ownerStartsWithOnlyTheDailyEssentials() {
        val w = workspace("owner", permissions = setOf("reservations.read", "finance.read", "billing.manage", "tasks.read", "tasks.write", "orders.read", "whatsapp.use"))
        assertEquals(listOf(Module.TODAY, Module.GUESTS, Module.BILLING, Module.MORE), w.navigation)
        assertTrue(Module.TASKS in w.modules); assertFalse(Module.TASKS in w.navigation)
    }
    @Test fun housekeepingGetsWorkAndRoomsButNoMoneyOrGuestDirectory() {
        val w = workspace(roles = setOf("housekeeping"), permissions = setOf("tasks.read", "tasks.write", "housekeeping.manage"))
        assertEquals(listOf(Module.TASKS, Module.ROOMS, Module.REQUESTS, Module.MORE), w.navigation)
        assertFalse(Module.BILLING in w.modules); assertFalse(Module.GUESTS in w.modules); assertFalse(Module.INBOX in w.modules)
    }
    @Test fun kitchenStartsWithOrdersAndCustomRolesUseEffectivePermissions() {
        val kitchen = workspace(roles = setOf("kitchen"), permissions = setOf("orders.read", "orders.write", "tasks.read"))
        assertEquals(Module.ORDERS, kitchen.navigation.first()); assertFalse(Module.BILLING in kitchen.modules)
        val custom = workspace(roles = setOf("custom_supervisor"), permissions = setOf("tasks.read", "orders.read"))
        assertTrue(Module.ORDERS in custom.modules); assertFalse(Module.GUESTS in custom.modules)
    }
    @Test fun roleNamesNeverGrantMissingPermissions() {
        val emptyOwner = workspace("owner", roles = setOf("manager"), permissions = emptySet())
        assertEquals(listOf(Module.MORE), emptyOwner.navigation); assertTrue(emptyOwner.modules.isEmpty())
        val frontDesk = workspace(roles = setOf("front_desk"), permissions = setOf("reservations.read", "frontdesk.manage", "whatsapp.use"))
        assertEquals(listOf(Module.TODAY, Module.GUESTS, Module.INBOX, Module.MORE), frontDesk.navigation)
    }
    @Test fun capabilitiesParseWithoutTreatingNullOrTextAsTrue() {
        val parsed = Workspace.parse(json("user_id" to "u", "permissions" to json("finance.read" to null, "tasks.read" to true, "orders.write" to "yes")))
        assertEquals(setOf("tasks.read"), parsed.permissions); assertNull(parsed.hotel)
    }
    @Test fun datesAreIndianDisplayDatesAndMalformedInputDoesNotCrash() {
        assertEquals("01-12-2026", displayDay("2026-12-01")); assertEquals("—", displayDay("not-a-date"))
        assertTrue(displayTime("2026-11-30T20:00:00Z", "Asia/Kolkata").startsWith("01-12-2026"))
    }
    @Test fun moneyKeepsExactDecimalsAndRejectsAmbiguousInput() {
        assertTrue(validMoney("1234.50")); assertFalse(validMoney("-5")); assertFalse(validMoney("0")); assertFalse(validMoney("1.005")); assertFalse(validMoney("1e3"))
        assertTrue(money(BigDecimal("1234.50"), "INR").contains("1,234.50"))
    }
}
