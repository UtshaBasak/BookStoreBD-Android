package io.github.utshabasak.bookstorebd.core.data.session

import io.github.utshabasak.bookstorebd.core.common.BookStoreDispatchers
import io.github.utshabasak.bookstorebd.core.common.Dispatcher
import io.github.utshabasak.bookstorebd.core.data.cache.ResponseCache
import io.github.utshabasak.bookstorebd.core.datastore.DeviceKeys
import io.github.utshabasak.bookstorebd.core.datastore.SessionStore
import io.github.utshabasak.bookstorebd.core.model.SessionUser
import io.github.utshabasak.bookstorebd.core.network.AccessTokenProvider
import io.github.utshabasak.bookstorebd.core.network.Mappers
import io.github.utshabasak.bookstorebd.core.network.NetworkConfig
import io.github.utshabasak.bookstorebd.core.network.SessionApi
import io.github.utshabasak.bookstorebd.core.network.SessionRefresher
import io.github.utshabasak.bookstorebd.core.network.dto.AppSignInResponse
import io.github.utshabasak.bookstorebd.core.network.dto.RefreshRequest
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.URI
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.MessageDigest
import java.security.ProviderException
import java.security.UnrecoverableKeyException
import java.util.concurrent.locks.ReentrantLock
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.concurrent.withLock

/**
 * The signed-in session.
 *
 * The access token lives only in memory; the refresh token is kept encrypted
 * by [SessionStore]. Renewing the session signs the request with the phone's
 * keystore key ([DeviceKeys]), which the server checks against the public key
 * it was given at sign-in, so a refresh token copied off the phone is useless.
 *
 * Renewals are serialised: when several requests fail at once, the first
 * renews the session and the others use its new token. Each sign-in and
 * sign-out counts as a change of session ([generation]), so an answer to a
 * renewal that began before one is dropped: signing out stays signed out.
 */
@Singleton
class SessionManager
    @Inject
    constructor(
        private val store: SessionStore,
        private val sessionApi: SessionApi,
        private val deviceKeys: DeviceKeys,
        private val mappers: Mappers,
        private val cache: ResponseCache,
        private val cleanUps: Set<@JvmSuppressWildcards SignOutCleanUp>,
        config: NetworkConfig,
        @Dispatcher(BookStoreDispatchers.IO) private val io: CoroutineDispatcher,
    ) : AccessTokenProvider,
        SessionRefresher,
        UserSession {
        @Volatile private var accessToken: String? = null
        private val lock = ReentrantLock()

        /** Held while the stored session changes, so a sign-out and a renewal never write over each other. */
        private val changing = Mutex()

        @Volatile private var generation = 0

        /** The path the server checks the signature against: the API prefix and the refresh endpoint. */
        private val refreshPath = URI(config.apiBaseUrl).path.trimEnd('/') + "/" + SessionApi.REFRESH_PATH

        override val user: Flow<SessionUser?> = store.user.distinctUntilChanged()

        override suspend fun currentUser(): SessionUser? = store.user.first()

        override fun currentAccessToken(): String? = accessToken

        /** Keeps a session the server has just started (sign-in, sign-up, verify, Google). */
        suspend fun start(response: AppSignInResponse): SessionUser? {
            val token = response.token
            val refresh = response.refreshToken
            val user = response.user?.let(mappers::user)
            if (token == null || refresh == null || user == null) return null
            changing.withLock {
                store.save(user, refresh)
                accessToken = token
                generation++
            }
            return user
        }

        /** Keeps the renewed session, unless the one it renews has ended or been replaced since [began]. */
        private suspend fun carryOn(
            response: AppSignInResponse,
            began: Int,
        ): Renewal {
            val token = response.token
            val refresh = response.refreshToken
            val user = response.user?.let(mappers::user)
            if (token == null || refresh == null || user == null) return Renewal.Ended
            return changing.withLock {
                if (generation == began) {
                    store.save(user, refresh)
                    accessToken = token
                    Renewal.Renewed(token)
                } else {
                    Renewal.Unreachable
                }
            }
        }

        /**
         * Renews the session now, if there is one: at launch, so the first screen
         * that needs the account does not wait. Returns whether there is a usable
         * session afterwards.
         */
        suspend fun renew(): Boolean = withContext(io) { refreshBlocking(failedToken = null) != null }

        override fun refreshBlocking(failedToken: String?): String? =
            lock.withLock {
                // Another request renewed the session while this one waited.
                accessToken?.let { current -> if (current != failedToken) return current }
                val began = generation
                // Nobody signed in: nothing to renew, and nothing to end.
                if (runBlocking { store.user.first() } == null) return null
                when (val result = refreshNow(began)) {
                    is Renewal.Renewed -> {
                        result.token
                    }

                    Renewal.Ended -> {
                        end(began)
                        null
                    }

                    Renewal.Unreachable -> {
                        null
                    }
                }
            }

        private fun refreshNow(began: Int): Renewal =
            try {
                exchange(began)
            } catch (_: IOException) {
                // No connection: keep the session, and try again next time.
                Renewal.Unreachable
            } catch (_: InvalidKeyException) {
                // The phone can never use the key again, so the session cannot be renewed: sign in afresh.
                Renewal.Ended
            } catch (_: UnrecoverableKeyException) {
                Renewal.Ended
            } catch (_: GeneralSecurityException) {
                // The keystore is busy or restarting. The key may still be good, so the session is kept.
                Renewal.Unreachable
            } catch (_: ProviderException) {
                Renewal.Unreachable
            }

        private fun exchange(began: Int): Renewal {
            val refreshToken = runBlocking { store.refreshToken() } ?: return Renewal.Ended
            val timestamp = System.currentTimeMillis().toString()
            val signature = deviceKeys.sign(payload(timestamp, refreshToken)) ?: return Renewal.Ended
            val response = sessionApi.refresh(RefreshRequest(refreshToken), timestamp, signature).execute()
            val body = response.body()
            return when {
                response.isSuccessful && body != null -> {
                    runBlocking { carryOn(body, began) }
                }

                response.code() == HTTP_UNAUTHORIZED -> {
                    Renewal.Ended
                }

                else -> {
                    Renewal.Unreachable
                }
            }
        }

        /** What the phone signs: method, path, time and a hash of the token, one per line (server/utils/deviceKey.ts). */
        private fun payload(
            timestamp: String,
            refreshToken: String,
        ): ByteArray {
            val tokenHash = MessageDigest.getInstance("SHA-256").digest(refreshToken.toByteArray()).joinToString("") { "%02x".format(it) }
            return listOf("POST", refreshPath, timestamp, tokenHash).joinToString("\n").toByteArray()
        }

        /**
         * Signs out: forgets the session here at once, then ends it on the server when it can be reached. This
         * phone first, so a slow server, or closing the app while it answers, never leaves anyone signed in.
         */
        suspend fun signOut() {
            val refreshToken = refreshToken()
            withContext(io) { endLocally() }
            if (refreshToken != null) {
                val _ = runCatching { withContext(io) { sessionApi.signOut(RefreshRequest(refreshToken)) } }
            }
        }

        /** The account now uses [email]: signed in as before, under the new address. */
        suspend fun changeEmail(email: String) = store.changeEmail(email)

        /** The refresh token, for "sign out everywhere else", which keeps this session. */
        suspend fun refreshToken(): String? =
            try {
                store.refreshToken()
            } catch (_: ProviderException) {
                // The keystore failed this time: whoever asked carries on without it, and signing out still works.
                null
            }

        /** Ends the session on this phone only: after the account was deleted, or the server ended it. */
        fun endLocally() = end(began = null)

        /** Ends the session, but not one that started after [began]. */
        private fun end(began: Int?) =
            runBlocking {
                changing.withLock {
                    if (began != null && began != generation) return@withLock
                    generation++
                    accessToken = null
                    val signedOut = store.user.first()
                    store.clear()
                    signedOut?.let { cache.forgetUser(it.id) }
                    // One that fails, say on a full disk, does not keep the others or the sign-out from happening.
                    cleanUps.forEach { val _ = runCatching { it.clean() } }
                    // Without its session the key is of no use, so failing to delete it changes nothing.
                    val _ = runCatching { deviceKeys.deleteKey() }
                }
            }

        private sealed interface Renewal {
            data class Renewed(
                val token: String,
            ) : Renewal

            /** The session is over: signed out elsewhere, expired, or the key is gone. */
            data object Ended : Renewal

            /** The server could not be reached; the session may still be good. */
            data object Unreachable : Renewal
        }

        private companion object {
            const val HTTP_UNAUTHORIZED = 401
        }
    }
