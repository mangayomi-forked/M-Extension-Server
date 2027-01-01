package eu.kanade.tachiyomi.network.interceptor

import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response

/**
 * Supplies the User-Agent for requests that carry none, and forces the solver's
 * user-agent on hosts it cleared.
 *
 * A User-Agent set by the extension is kept: sources like MangaDex set the one
 * their API accepts, and replacing it with the client's browser-like one gets
 * their endpoints challenged. A solved host still overrides it, because its
 * clearance cookie is only accepted with the user-agent that solved it.
 */
class UserAgentInterceptor(
    private val solvedUserAgentProvider: (HttpUrl) -> String?,
    private val defaultUserAgentProvider: () -> String,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val current = request.header("User-Agent")
        val userAgent =
            solvedUserAgentProvider(request.url)?.trim()
                ?: current?.takeIf { it.isNotBlank() }
                ?: defaultUserAgentProvider().trim()

        if (userAgent.isEmpty() || userAgent == current) {
            return chain.proceed(request)
        }
        val newRequest =
            request
                .newBuilder()
                .header("User-Agent", userAgent)
                .build()
        return chain.proceed(newRequest)
    }
}
