package ng.transporter.core.network

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Authenticator
import okhttp3.Interceptor
import okhttp3.Request
import okhttp3.Response
import okhttp3.Route
import javax.inject.Inject
import javax.inject.Provider
import javax.inject.Singleton

/** Adds the access token to every request. */
class AuthHeaderInterceptor @Inject constructor(
    private val sessions: SessionStore,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val token = runBlocking { sessions.current()?.accessToken }
        val req = chain.request().newBuilder().apply {
            if (token != null) header("Authorization", "Bearer $token")
        }.build()
        return chain.proceed(req)
    }
}

/**
 * On a 401, swaps the refresh token for a new session once and retries.
 * If refreshing fails, the session is cleared and the app returns to sign-in.
 */
@Singleton
class TokenRefresher @Inject constructor(
    private val sessions: SessionStore,
    // Provider breaks the cycle: the API itself is built with this authenticator.
    private val api: Provider<TransporterApi>,
) : Authenticator {
    private val lock = Mutex()

    override fun authenticate(route: Route?, response: Response): Request? {
        if (response.request.url.encodedPath.contains("/v1/auth/")) return null
        if (response.priorResponse != null) return null // already retried once

        val sentToken = response.request.header("Authorization")?.removePrefix("Bearer ")
        val newToken = runBlocking {
            lock.withLock {
                val current = sessions.current() ?: return@withLock null
                // Another request may have refreshed while we waited.
                if (current.accessToken != sentToken) return@withLock current.accessToken
                runCatching { api.get().refresh(RefreshBody(current.refreshToken)) }
                    .onSuccess { sessions.save(it) }
                    .onFailure { sessions.clear() }
                    .getOrNull()?.accessToken
            }
        } ?: return null

        return response.request.newBuilder().header("Authorization", "Bearer $newToken").build()
    }
}
