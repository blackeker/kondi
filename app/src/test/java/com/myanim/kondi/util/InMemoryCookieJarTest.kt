package com.myanim.kondi.util

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InMemoryCookieJarTest {
    @Test
    fun removeSessionCookiesClearsOnlyManagedCookiesForTheDomain() {
        val cookieJar = InMemoryCookieJar()
        cookieJar.addSessionCookies(
            "hentaizm.fun",
            mapOf(
                "PHPSESSID" to "old-session",
                "remember_me" to "old-remember",
                "site-preference" to "dark"
            )
        )

        cookieJar.removeSessionCookies("hentaizm.fun", setOf("PHPSESSID", "remember_me"))

        val cookies = cookieJar.loadForRequest("https://www.hentaizm.fun/".toHttpUrl())
        assertFalse(cookies.any { it.name == "PHPSESSID" })
        assertFalse(cookies.any { it.name == "remember_me" })
        val retainedPreferences = cookies.filter { it.name == "site-preference" }
        assertTrue(retainedPreferences.isNotEmpty())
        assertTrue(retainedPreferences.all { it.value == "dark" })
        assertTrue(cookieJar.loadForRequest("https://unrelated.example/".toHttpUrl()).isEmpty())
    }
}
