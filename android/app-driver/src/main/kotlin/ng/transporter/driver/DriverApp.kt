package ng.transporter.driver

import android.app.Application
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.HiltAndroidApp
import dagger.hilt.components.SingletonComponent
import io.sentry.android.core.SentryAndroid
import ng.transporter.core.network.ApiConfig
import ng.transporter.driver.location.LocationService
import javax.inject.Singleton

@HiltAndroidApp
class DriverApp : Application() {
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
}
