package io.github.utshabasak.bookstorebd.core.network

import io.github.utshabasak.bookstorebd.core.common.RequestLanguage
import okhttp3.Authenticator
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route

/**
 * Names the app on every request: `X-Client` is what the API's version check
 * reads (docs/API-VERSIONING.md on the server); the User-Agent shows in logs.
 * The phone's model and Android version are for the shop alone: GitHub and the
 * host of the pictures are told the app's name and version, and no more.
 */
class ClientHeadersInterceptor(
    private val api: HttpUrl,
    private val config: NetworkConfig,
    private val language: RequestLanguage,
) : Interceptor {
    private val userAgent =
        "BookStoreBD-Android/${config.versionName} (${config.versionCode}; Android ${config.androidRelease}; ${config.deviceName.ascii()})"

    override fun intercept(chain: Interceptor.Chain): Response =
        if (chain.request().url.sameOriginAs(api)) {
            chain.proceed(forTheShop(chain.request()))
        } else {
            chain.proceed(
                chain
                    .request()
                    .newBuilder()
                    .header("User-Agent", "BookStoreBD-Android/${config.versionName}")
                    .build(),
            )
        }

    private fun forTheShop(request: Request): Request =
        request
            .newBuilder()
            .header("X-Client", "android/${config.versionCode}")
            .header("User-Agent", userAgent)
            .header("Accept", "application/json")
            // The app's language, not the phone's: the shop answers in it.
            .apply { if (request.header("Accept-Language") == null) header("Accept-Language", language.tag()) }
            .build()

    // Header values must be ASCII; a phone's name may not be.
    private fun String.ascii(): String = filter { it.code in PRINTABLE_ASCII }.ifBlank { "Android phone" }

    private companion object {
        val PRINTABLE_ASCII = 0x20..0x7E
    }
}

/** The access token, held in memory by the session (core:data). */
fun interface AccessTokenProvider {
    fun currentAccessToken(): String?
}

/** Renews the session when the access token has expired (core:data). */
fun interface SessionRefresher {
    /**
     * Returns a fresh access token, or null when the session cannot be renewed
     * and the person has to sign in again. Called on OkHttp's thread; blocks.
     */
    fun refreshBlocking(failedToken: String?): String?
}

/**
 * Adds the access token to requests to the API at [api], when there is one. A
 * request to anywhere else, such as a picture on another host, goes without it.
 */
class AccessTokenInterceptor(
    private val api: HttpUrl,
    private val tokens: AccessTokenProvider,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        if (!chain.request().url.sameOriginAs(api)) return chain.proceed(chain.request())
        val token = tokens.currentAccessToken() ?: return chain.proceed(chain.request())
        return chain.proceed(chain.request().withToken(token))
    }
}

/**
 * On a 401, renews the session once and repeats the request. Concurrent
 * requests share one renewal (the refresher serialises them), and a request
 * that already failed after a renewal is not retried again. Only the API at
 * [api] may ask for this: a 401 from another host never gets the token.
 */
class TokenAuthenticator(
    private val api: HttpUrl,
    private val refresher: SessionRefresher,
) : Authenticator {
    override fun authenticate(
        route: Route?,
        response: Response,
    ): Request? {
        if (response.priorResponse != null || !response.request.url.sameOriginAs(api)) return null
        val failed = response.request.header(AUTHORIZATION)?.removePrefix(BEARER)
        val fresh = refresher.refreshBlocking(failed) ?: return null
        return response.request.withToken(fresh)
    }
}

internal fun HttpUrl.sameOriginAs(other: HttpUrl): Boolean = scheme == other.scheme && host == other.host && port == other.port

private const val AUTHORIZATION = "Authorization"
private const val BEARER = "Bearer "

/**
 * The token, and the word that the answer is not to be kept: what comes back belongs to the person signed in,
 * and the HTTP cache on disk knows nothing of who asked. The offline copy (core:data) is kept per account instead.
 */
private fun Request.withToken(token: String): Request =
    newBuilder()
        .header(AUTHORIZATION, "$BEARER$token")
        .cacheControl(NOT_KEPT)
        .build()

private val NOT_KEPT = CacheControl.Builder().noStore().build()
