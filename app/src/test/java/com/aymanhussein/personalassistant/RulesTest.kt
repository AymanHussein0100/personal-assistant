package com.aymanhussein.personalassistant

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date
import java.util.TimeZone

class RulesTest {
    @Test fun fillsEveryPlaceholder() {
        val template = "Now {{NOW}} in {{TZ}}, version {{VERSION}}."
        val out = Rules.fill(template, Date(0), TimeZone.getTimeZone("Africa/Cairo"), "0.7")
        assertTrue(out.contains("Africa/Cairo"))
        assertTrue(out.contains("0.7"))
        assertFalse(out.contains("{{"))
    }

    @Test fun keepsTextWithNoPlaceholders() {
        assertTrue(Rules.fill("plain rules", Date(0), TimeZone.getTimeZone("UTC"), "0.7") == "plain rules")
    }
}
