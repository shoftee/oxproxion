package io.github.stardomains3.oxproxion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI

class AppProxyTest {

    private fun config(host: String = "proxy.example", port: Int = 8080) =
        AppProxyConfig(enabled = true, host = host, port = port)

    @Test
    fun `plain host and port are valid`() {
        assertNull(config().validationError())
        assertNull(config(host = "10.0.0.5", port = 1).validationError())
        assertNull(config(host = "[::1]", port = 65535).validationError())
    }

    @Test
    fun `blank host is rejected`() {
        assertNotNull(config(host = "   ").validationError())
    }

    @Test
    fun `scheme, credentials, path and spaces are rejected`() {
        for (host in listOf("http://proxy", "user@proxy", "proxy/path", "pro xy", "proxy?x", "proxy#x")) {
            assertNotNull("expected '$host' to be rejected", config(host = host).validationError())
        }
    }

    @Test
    fun `port inside the host field is rejected`() {
        assertNotNull(config(host = "proxy:8080").validationError())
        assertNotNull(config(host = "::1").validationError())
        assertNotNull(config(host = "[::1").validationError())
        assertNotNull(config(host = "[]").validationError())
    }

    @Test
    fun `port must be in range`() {
        assertNotNull(config(port = 0).validationError())
        assertNotNull(config(port = 65536).validationError())
    }

    private fun selector(vararg bypass: String, mode: AppProxyMode = AppProxyMode.HTTP) =
        AppProxySelector(config().copy(mode = mode, bypassRules = bypass.toList()))

    private fun List<Proxy>.isDirect() = this == listOf(Proxy.NO_PROXY)

    @Test
    fun `ordinary hosts go through the proxy only`() {
        val proxies = selector().select(URI("https://openrouter.ai/api"))
        assertEquals(1, proxies.size)
        assertEquals(Proxy.Type.HTTP, proxies[0].type())
        val address = proxies[0].address() as InetSocketAddress
        assertEquals("proxy.example", address.hostString)
        assertEquals(8080, address.port)
        // Unresolved, so a SOCKS proxy can resolve names remotely.
        assertEquals(true, address.isUnresolved)
    }

    @Test
    fun `socks mode yields a socks proxy`() {
        val proxies = selector(mode = AppProxyMode.SOCKS5).select(URI("https://example.com"))
        assertEquals(Proxy.Type.SOCKS, proxies[0].type())
    }

    @Test
    fun `local names always go direct`() {
        val s = selector()
        for (url in listOf(
            "http://localhost:11434", "http://api.localhost", "http://printer.local",
            "http://127.0.0.1", "http://127.8.9.1", "http://[::1]:8080"
        )) {
            assertEquals("expected $url to be direct", true, s.select(URI(url)).isDirect())
        }
    }

    @Test
    fun `bypass rules match the host and its subdomains`() {
        val s = selector("example.com", "*.internal.test", " .Trailing.Dot. ")
        assertEquals(true, s.select(URI("https://example.com")).isDirect())
        assertEquals(true, s.select(URI("https://api.example.com")).isDirect())
        assertEquals(true, s.select(URI("https://a.internal.test")).isDirect())
        assertEquals(true, s.select(URI("https://x.trailing.dot")).isDirect())
        // A suffix that is not a label boundary must not match.
        assertEquals(false, s.select(URI("https://notexample.com")).isDirect())
        assertEquals(false, s.select(URI("https://example.com.evil.org")).isDirect())
    }

    @Test
    fun `useless bypass rules are ignored`() {
        val s = selector("*", "", "http://example.com")
        assertEquals(false, s.select(URI("https://example.com")).isDirect())
    }

    @Test
    fun `a destination without a host is proxied, not bypassed`() {
        assertEquals(false, selector("example.com").select(URI("mailto:someone")).isDirect())
    }
}
