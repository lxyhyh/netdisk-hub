package com.netdiskhub.app.data

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("会话文件名净化")
class SessionFileNameTest {

    @Test
    fun plainProviderIdIsKeptAsIs() {
        assertEquals("nutstore", sanitized("nutstore"))
    }

    @Test
    fun dashesAndUnderscoresAreAllowed() {
        assertEquals("mock-alpha_2", sanitized("mock-alpha_2"))
    }

    @Test
    fun pathSeparatorsAndDotsBecomeUnderscores() {
        assertEquals("___etc", sanitized("../etc"))
        assertFalse(sanitized("../etc").contains('/'))
        assertFalse(sanitized("../etc").contains(".."))
    }

    @Test
    fun nonAsciiInputsAreReplacedByteByByte() {
        assertEquals("", sanitized(""))
        assertEquals("___", sanitized("网盘盘"))
        assertEquals("a_b", sanitized("a网b"))
    }
}
