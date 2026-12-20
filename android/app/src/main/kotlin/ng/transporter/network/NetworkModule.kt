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
    fun okHttp(config: ApiConfig, auth: AuthHeaderInterceptor, refresher: TokenRefresher): OkHttpClient =
        OkHttpClient.Builder()
            .addInterceptor(auth)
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

/** Turns API failures into a message fit to show the user. */
fun Throwable.userMessage(): String = when (this) {
    is HttpException -> response()?.errorBody()?.string()
        ?.let { Regex("\"message\":\"([^\"]+)\"").find(it)?.groupValues?.get(1) }
        ?: "Something went wrong (${code()})"
    is java.io.IOException -> "No connection. Check your internet and try again."
    else -> "Something went wrong"
}
