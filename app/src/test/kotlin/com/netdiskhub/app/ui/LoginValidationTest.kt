package com.netdiskhub.app.ui

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Test

@DisplayName("登录表单校验")
class LoginValidationTest {

    @Test
    fun emptyAccountAndPasswordAreBothReported() {
        val result = validateLogin("", "")
        assertEquals(ACCOUNT_REQUIRED, result.accountError)
        assertEquals(PASSWORD_REQUIRED, result.passwordError)
        assertEquals(false, result.ok)
    }

    @Test
    fun whitespaceOnlyIsTreatedAsEmpty() {
        val result = validateLogin("   ", "  ")
        assertEquals(ACCOUNT_REQUIRED, result.accountError)
        assertEquals(PASSWORD_REQUIRED, result.passwordError)
    }

    @Test
    fun onlyTheMissingFieldIsReported() {
        assertEquals(PASSWORD_REQUIRED, validateLogin("me@example.test", "").passwordError)
        assertNull(validateLogin("me@example.test", "").accountError)
        assertEquals(ACCOUNT_REQUIRED, validateLogin("", "secret").accountError)
        assertNull(validateLogin("", "secret").passwordError)
    }

    @Test
    fun filledFormIsValid() {
        val result = validateLogin("me@example.test", "secret")
        assertEquals(true, result.ok)
    }
}
