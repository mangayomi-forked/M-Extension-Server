package eu.kanade.tachiyomi.network

import eu.kanade.tachiyomi.App
import eu.kanade.tachiyomi.network.interceptor.UserAgentInterceptor
import fi.iki.elonen.NanoHTTPD
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.brotli.BrotliInterceptor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkHelperTest {
    private class EchoUserAgentServer : NanoHTTPD(0) {
        override fun serve(session: IHTTPSession): Response =
            newFixedLengthResponse(
                Response.Status.OK,
                "text/plain",
                session.headers["user-agent"].orEmpty(),
            )
    }

    private fun clientFor(
        solved: Map<String, String> = emptyMap(),
        defaultUa: String = "client-ua",
    ): OkHttpClient =
        OkHttpClient
            .Builder()
            .addInterceptor(
                UserAgentInterceptor(
                    solvedUserAgentProvider = { url -> solved[url.host] },
                    defaultUserAgentProvider = { defaultUa },
                ),
            ).build()

    @Test
    fun `default client matches current Mihon extension contract`() {
        val client = NetworkHelper(App()).client
        val interceptors = client.interceptors.map { it.javaClass.simpleName }
        val networkInterceptors = client.networkInterceptors

        assertTrue("UncaughtExceptionInterceptor" in interceptors)
        assertTrue("UserAgentInterceptor" in interceptors)
        assertTrue("CloudflareInterceptor" in interceptors)
        assertFalse("MangaFireProtectionInterceptor" in interceptors)
        assertFalse(
            networkInterceptors.any {
                it.javaClass.simpleName == "IgnoreGzipInterceptor"
            },
        )
        assertFalse(networkInterceptors.any { it is BrotliInterceptor })
    }

    @Test
    fun `an extensions own user agent is kept`() {
        val server = EchoUserAgentServer().apply { start() }
        try {
            val url = "http://localhost:${server.listeningPort}/"
            val response =
                clientFor()
                    .newCall(
                        Request
                            .Builder()
                            .url(url)
                            .header(
                                "User-Agent",
                                "Tachiyomi Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/91.0.4472.124",
                            ).build(),
                    ).execute()
            response.use {
                assertEquals(
                    "Tachiyomi Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/91.0.4472.124",
                    it.body?.string(),
                )
            }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a request without a user agent gets the clients`() {
        val server = EchoUserAgentServer().apply { start() }
        try {
            val url = "http://localhost:${server.listeningPort}/"
            val response =
                clientFor()
                    .newCall(Request.Builder().url(url).build())
                    .execute()
            response.use { assertEquals("client-ua", it.body?.string()) }
        } finally {
            server.stop()
        }
    }

    @Test
    fun `a solved host keeps the solvers user agent over the extensions`() {
        val server = EchoUserAgentServer().apply { start() }
        try {
            val host = "localhost"
            val url = "http://$host:${server.listeningPort}/"
            val response =
                clientFor(solved = mapOf(host to "solver-ua"))
                    .newCall(
                        Request
                            .Builder()
                            .url(url)
                            .header("User-Agent", "extension-ua")
                            .build(),
                    ).execute()
            response.use { assertEquals("solver-ua", it.body?.string()) }
        } finally {
            server.stop()
        }
    }
}
