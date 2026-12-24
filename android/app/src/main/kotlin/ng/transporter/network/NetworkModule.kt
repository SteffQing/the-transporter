package ng.transporter.network

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.util.concurrent.TimeUnit
import javax.inject.Singleton

/** Provided by AppModule in TransporterApp.kt, from BuildConfig. */
interface ApiConfig {
    val baseUrl: String // must end with "/"
    val debug: Boolean
}

@Module
@InstallIn(SingletonComponent::class)
object NetworkModule {
    @Provides @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true // new server fields never break old app versions
        explicitNulls = false
        coerceInputValues = true // a null for a list/field with a default falls back to the default
    }

    @Provides @Singleton
    fun sessionStore(@ApplicationContext context: Context): SessionStore =
        DataStoreSessionStore(context.sessionDataStore)

    @Provides @Singleton
    fun responseCache(@ApplicationContext context: Context, json: Json, sessions: SessionStore): ResponseCache =
        DiskResponseCache(context, json, sessions)

    @Provides @Singleton
    fun networkSignal(@ApplicationContext context: Context): NetworkSignal = AndroidNetworkSignal(context)

    @Provides
    fun wallClock(): WallClock = WallClock.Device

    @Provides @Singleton
    fun okHttp(config: ApiConfig, auth: AuthHeaderInterceptor, mapHeader: MapHeaderInterceptor, refresher: TokenRefresher): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(auth)
            .addInterceptor(mapHeader)
            .authenticator(refresher)
            .pingInterval(25, TimeUnit.SECONDS)
            .apply {
                if (config.debug) addInterceptor(HttpLoggingInterceptor().setLevel(HttpLoggingInterceptor.Level.BASIC))
            }
            .build()

    @Provides @Singleton
    fun api(config: ApiConfig, client: OkHttpClient, json: Json): TransporterApi =
        Retrofit.Builder()
            .baseUrl(config.baseUrl)
            .client(client)
            .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
            .build()
            .create(TransporterApi::class.java)
}

/** What the server refused and why. [code] is for the app ("name_mismatch"), [message] is for the person. */
data class ApiProblem(val code: String, val message: String)

/**
 * The server's own error, or null when the failure never reached it. The body
 * can be read only once, so call this or [userMessage] on a failure, not both.
 */
fun Throwable.apiProblem(): ApiProblem? {
    val body = (this as? HttpException)?.response()?.errorBody()?.string() ?: return null
    fun field(name: String) = Regex("\"$name\":\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
    return ApiProblem(field("code").orEmpty(), field("message") ?: "Something went wrong (${(this as HttpException).code()})")
}

/** Turns API failures into a message fit to show the user. */
fun Throwable.userMessage(): String = when (this) {
    is HttpException -> response()?.errorBody()?.string()
        ?.let { Regex("\"message\":\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        ?: "Something went wrong (${code()})"
    is java.io.IOException -> "No connection. Check your internet and try again."
    else -> "Something went wrong"
}

/** For calls that answer with no body: Retrofit doesn't throw for those by itself. */
internal fun retrofit2.Response<Unit>.orThrow() { if (!isSuccessful) throw HttpException(this) }
