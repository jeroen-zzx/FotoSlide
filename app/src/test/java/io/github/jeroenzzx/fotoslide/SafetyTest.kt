package io.github.jeroenzzx.fotoslide

import io.github.jeroenzzx.fotoslide.net.Detour
import io.github.jeroenzzx.fotoslide.net.NextcloudAccount
import io.github.jeroenzzx.fotoslide.net.NextcloudClient
import io.github.jeroenzzx.fotoslide.net.NextcloudHttpException
import io.github.jeroenzzx.fotoslide.net.ServerApi
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyTest {
    private val typed = "https://cloud.example.com"

    @Test fun onlyWebPagesAreSignInPages() {
        for (url in listOf("intent://x#Intent;end", "tel:112", "javascript:alert(1)", "file:///sdcard/x", "")) assertNull(url, ServerApi.loginPage(typed, url))
        assertEquals("$typed/login/v2/flow/x", ServerApi.loginPage(typed, "$typed/login/v2/flow/x").toString())
        // A proxy that hides https from Nextcloud is no reason to go without it.
        assertEquals("$typed/login", ServerApi.loginPage(typed, "http://cloud.example.com/login").toString())
    }

    @Test fun otherAddressesAreDoubted() {
        fun detour(from: String, to: String) = ServerApi.detour(from, to.toHttpUrl())
        assertNull(detour(typed, "$typed/nextcloud"))
        assertNull(detour("http://192.168.1.5", "http://192.168.1.5/login"))
        assertNull(detour("http://192.168.1.5", "https://192.168.1.5/login"))
        assertEquals(Detour("cloud.example.com", "evil.example", false), detour(typed, "https://evil.example/login"))
        assertEquals(Detour("cloud.example.com", "cloud.example.com.evil.example", true), detour(typed, "http://cloud.example.com.evil.example"))
    }

    @Test fun asksAboutAWipeOnlyWhenRefused() = MockWebServer().use { server ->
        server.start()
        val client = NextcloudClient()
        val account = NextcloudAccount(server.url("/").toString(), "me", "me", "secret")
        var refused = 0
        client.onRefused = { refused++ }
        server.enqueue(MockResponse(body = """{"ocs":{"data":{"id":"me"}}}"""))
        client.userId(account)
        assertEquals(0, refused)
        server.enqueue(MockResponse(code = 401))
        assertThrows(NextcloudHttpException::class.java) { client.userId(account) }
        assertEquals(1, refused)

        server.enqueue(MockResponse(body = """{"wipe":true}"""))
        assertTrue(client.mustWipe(account))
        server.enqueue(MockResponse(code = 404, body = "[]"))
        assertFalse(client.mustWipe(account))
        repeat(2) { server.takeRequest() }
        val asked = server.takeRequest()
        assertEquals("/index.php/core/wipe/check", asked.url.encodedPath)
        assertEquals("token=secret", asked.body?.utf8())
        assertNull(asked.headers["Authorization"])
        // A refused question must not lead to another one.
        server.enqueue(MockResponse(code = 401))
        assertFalse(client.mustWipe(account))
        assertEquals(1, refused)
    }
}
