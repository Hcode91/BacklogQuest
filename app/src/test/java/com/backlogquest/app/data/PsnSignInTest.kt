package com.backlogquest.app.data

import org.junit.Assert.*
import org.junit.Test

class PsnSignInTest {
    private val code = "aB3x".repeat(16)

    @Test fun `finds the code however it's copied`() {
        listOf("{\"npsso\":\"$code\"}", "{ \"npsso\": \"$code\" }", "npsso\":\"$code", "Pretty-print\n{\"npsso\":\"$code\"}\n", "\u201cnpsso\u201d: \u201c$code\u201d", code, " \"$code\" ")
            .forEach { assertEquals(it, code, StoreSignIn.psnCode(it)) }
    }

    @Test fun `turns down anything else`() {
        listOf("", "npsso", "https://ca.account.sony.com/api/v1/ssocookie", "{\"error\":\"invalid_grant\",\"error_code\":20}", "hello", code.dropLast(5))
            .forEach { assertNull(it, StoreSignIn.psnCode(it)) }
    }
}
