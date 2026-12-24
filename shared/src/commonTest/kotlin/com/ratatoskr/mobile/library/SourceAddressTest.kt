package com.ratatoskr.mobile.library

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SourceAddressTest {
    @Test
    fun a_web_address_can_be_opened_as_it_is_shown() {
        listOf(
            "https://example.test/a",
            "http://example.test:8080/a?b=c@d#e",
            "HTTPS://EXAMPLE.test",
        ).forEach { assertEquals(it, openableSourceAddress(it)) }
    }

    @Test
    fun every_other_scheme_stays_text() {
        listOf(
            "javascript:alert(1)",
            "file:///etc/hosts",
            "intent://example.test/#Intent;scheme=https;end",
            "ratatoskr://analyses/1",
            "content://example.test/a",
            "httpsx://example.test",
            "//example.test/a",
            "example.test",
            "",
        ).forEach { assertNull(openableSourceAddress(it), it) }
    }

    @Test
    fun an_address_without_a_plain_host_stays_text() {
        listOf(
            "https://",
            "https:///a",
            "https://?a",
            "https://:443/a",
            "https://known.test@other.test/a",
            "https://known.test\\@other.test/a",
            " https://example.test",
            "https://example.test/a b",
            "https://example.test/\u0000",
            "https://example.test/\nb",
        ).forEach { assertNull(openableSourceAddress(it), it) }
    }
}
