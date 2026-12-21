package ng.transporter.papers

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class PapersModule {
    @Binds abstract fun paperFiles(impl: DevicePaperFiles): PaperFiles
}
