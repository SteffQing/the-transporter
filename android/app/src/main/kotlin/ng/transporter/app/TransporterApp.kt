package ng.transporter.app

import android.app.Application
import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.sentry.android.core.SentryAndroid
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import ng.transporter.driver.LocationService
import ng.transporter.network.ApiConfig
import ng.transporter.network.MapChoice
import ng.transporter.network.SessionStore
import ng.transporter.network.TransporterApi
import ng.transporter.onboarding.IntroStore
import ng.transporter.onboarding.PrefsIntroStore
import ng.transporter.push.FirebasePushTokens
import ng.transporter.account.PrefsTrustedContacts
import ng.transporter.account.TrustedContacts
import ng.transporter.push.PushRegistrar
import ng.transporter.push.ServerPushRegistrar
import ng.transporter.push.createPushChannels
import ng.transporter.rider.CurrentPlaceCache
import ng.transporter.rider.PrefsCurrentPlaceCache
import ng.transporter.ui.buildPrefersGoogle
import javax.inject.Provider
import javax.inject.Singleton

@HiltAndroidApp
class TransporterApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (BuildConfig.SENTRY_DSN.isNotEmpty()) {
            SentryAndroid.init(this) { o ->
                o.dsn = BuildConfig.SENTRY_DSN
                o.environment = if (BuildConfig.DEBUG) "dev" else "prod"
                o.tracesSampleRate = 0.05
            }
        }
        LocationService.createChannel(this)
        createPushChannels(this)
    }
}

@Module
@InstallIn(SingletonComponent::class)
object AppModule {
    @Provides @Singleton
    fun apiConfig(): ApiConfig = object : ApiConfig {
        override val baseUrl = BuildConfig.API_BASE_URL
        override val debug = BuildConfig.DEBUG
    }

    /**
     * The build's map setting is only a preference now: Google first, OpenFreeMap when
     * the server says so or Google fails to load. The API comes through a Provider
     * because its HTTP client carries the interceptor that reads this choice.
     */
    @Provides @Singleton
    fun mapChoice(api: Provider<TransporterApi>): MapChoice =
        MapChoice(api, buildPrefersGoogle(), CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate))

    @Provides @Singleton
    fun introStore(@ApplicationContext context: Context): IntroStore = PrefsIntroStore(context)

    @Provides @Singleton
    fun currentPlaceCache(@ApplicationContext context: Context): CurrentPlaceCache = PrefsCurrentPlaceCache(context)

    @Provides
    fun trustedContacts(@ApplicationContext context: Context): TrustedContacts = PrefsTrustedContacts(context)

    @Provides @Singleton
    fun pushRegistrar(@ApplicationContext context: Context, api: TransporterApi, sessions: SessionStore): PushRegistrar =
        ServerPushRegistrar(api, sessions, FirebasePushTokens(context))
}
