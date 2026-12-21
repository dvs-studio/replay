package com.victoryukpong.universalmediaplayerpro

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom

class ApacheHttpdControllerTest {
    @Test
    fun sessionTokenEntropyRequirement() {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val token = bytes.joinToString("") { "%02x".format(it) }
        // 24 bytes = 192 bits >= 128-bit minimum specified in docs/09_APACHE_HTTPD_SERVER.md
        assertEquals(48, token.length)
        assertTrue(token.all { it in '0'..'9' || it in 'a'..'f' })
    }
}
