package com.backlogquest.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SteamCookieTest {
    private val jwt = "eyJhbGciOiJFZERTQSJ9.eyJzdWIiOiI3NjU2MTE5ODAwMDAwMDAwMCJ9.c2ln"

    @Test fun readsTheTokenFromSteamLoginSecure() {
        val cookies = "browserid=123; steamLoginSecure=76561198000000000%7C%7C$jwt; sessionid=abc"
        assertEquals(jwt, StoreSignIn.steamJwtFromCookies(cookies))
    }

    @Test fun alreadyDecodedCookieWorks() {
        assertEquals(jwt, StoreSignIn.steamJwtFromCookies("steamLoginSecure=76561198000000000||$jwt"))
    }

    @Test fun nothingWhenSignedOut() {
        assertNull(StoreSignIn.steamJwtFromCookies("browserid=123; sessionid=abc"))
        assertNull(StoreSignIn.steamJwtFromCookies("steamLoginSecure=76561198000000000"))
    }
}
