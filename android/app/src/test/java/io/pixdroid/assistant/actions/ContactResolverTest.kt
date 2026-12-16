package io.pixdroid.assistant.actions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ContactResolverTest {
    private fun m(id: Long, name: String, number: String, mobile: Boolean = false, primary: Boolean = false) =
        PhoneMatch(id, name, number, mobile, primary)

    @Test
    fun `a partial hebrew name finds the contact`() {
        val r = ContactResolver.pick("יוסף", listOf(m(1, "יוסף - צוות הארלי", "050-1111111")))
        assertEquals(Resolution.Found("יוסף - צוות הארלי", "050-1111111"), r)
    }

    @Test
    fun `primary number beats mobile beats first`() {
        val rows = listOf(m(1, "Dad", "03-1", false), m(1, "Dad", "052-2", true), m(1, "Dad", "054-3", false, true))
        assertEquals("054-3", (ContactResolver.pick("dad", rows) as Resolution.Found).number)
        assertEquals("052-2", (ContactResolver.pick("dad", rows.dropLast(1)) as Resolution.Found).number)
        assertEquals("03-1", (ContactResolver.pick("dad", rows.take(1)) as Resolution.Found).number)
    }

    @Test
    fun `several contacts are ambiguous unless one is an exact match`() {
        val rows = listOf(m(1, "Yosef Cohen", "1"), m(2, "Yosef Levi", "2"))
        val r = ContactResolver.pick("Yosef", rows)
        assertTrue(r is Resolution.Ambiguous && r.names == listOf("Yosef Cohen", "Yosef Levi"))
        val withExact = rows + m(3, "Yosef", "3")
        assertEquals(Resolution.Found("Yosef", "3"), ContactResolver.pick(" yosef ", withExact))
    }

    @Test
    fun `no rows or blank numbers is not found`() {
        assertEquals(Resolution.NotFound, ContactResolver.pick("x", emptyList()))
        assertEquals(Resolution.NotFound, ContactResolver.pick("x", listOf(m(1, "X", " "))))
    }
}
