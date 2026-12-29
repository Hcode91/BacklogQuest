package com.backlogquest.app.data

import org.junit.Assert.*
import org.junit.Test

class GogSignInTest {
    private val code = "aB3-" + "x_9Z".repeat(15)

    @Test fun `finds the code however it's copied`() {
        val url = "https://embed.gog.com/on_login_success?origin=client&code=$code"
        listOf(url, " $url\n", "$url&state=1", "$url#top", "gog.com\n$url", url.removePrefix("https://"), code).forEach {
            assertEquals(it, code, StoreSignIn.gogCode(it))
        }
        assertEquals("a+b", StoreSignIn.gogCode("https://embed.gog.com/on_login_success?code=a%2Bb"))
    }

    @Test fun `turns down anything else`() {
        listOf(
            "", "hello", "https://www.gog.com/en/", "https://embed.gog.com/on_login_success?origin=client",
            // The sign-in page itself, copied before signing in.
            "https://auth.gog.com/auth?client_id=1&redirect_uri=https%3A%2F%2Fembed.gog.com%2Fon_login_success%3Forigin%3Dclient&response_type=code&layout=client2",
        ).forEach { assertNull(it, StoreSignIn.gogCode(it)) }
    }
}
