package com.example

import android.app.Application
import com.example.data.ai.ViralClipAiService
import com.example.data.local.LocalStudioRepository
import com.example.data.local.VidoraDatabase
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.remote.BackendApiClient
import com.example.data.remote.VideoLinkInspector
import com.example.data.repository.VidoraRepository
import com.example.data.social.SocialAccountsRepository
import com.example.data.social.SocialDirectUploader
import com.example.data.social.SocialOAuthManager
import com.example.data.social.SocialPublisher
import com.example.data.storage.MediaStoreVideoSaver
import com.example.data.storage.VideoClipTrimmer
import com.example.data.worker.VideoDownloadWorker
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AppContainer(application: Application) {
    val database: VidoraDatabase = VidoraDatabase.getInstance(application)
    val preferencesRepository: UserPreferencesRepository = UserPreferencesRepository(application)

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    val backendApiClient: BackendApiClient = BackendApiClient(
        baseOkHttpClient = okHttpClient,
        moshi = moshi,
    )

    val linkInspector: VideoLinkInspector = VideoLinkInspector(
        context = application,
        okHttpClient = okHttpClient,
        backendApiClient = backendApiClient,
    )

    val mediaSaver: MediaStoreVideoSaver = MediaStoreVideoSaver(application)

    val repository: VidoraRepository = VidoraRepository(
        context = application,
        dao = database.videoDownloadDao(),
        preferencesRepository = preferencesRepository,
        linkInspector = linkInspector,
        mediaSaver = mediaSaver,
    )

    // Lazily initialized after MainActivity.onCreate() configures Firebase App Check
    val studioRepository: LocalStudioRepository by lazy { LocalStudioRepository(application) }
    val viralClipAiService: ViralClipAiService by lazy { ViralClipAiService(application) }
    val clipTrimmer: VideoClipTrimmer by lazy { VideoClipTrimmer(application, mediaSaver) }

    val socialAccountsRepository: SocialAccountsRepository by lazy {
        SocialAccountsRepository(application)
    }
    val socialOAuthManager: SocialOAuthManager by lazy {
        SocialOAuthManager(
            context = application,
            okHttpClient = okHttpClient,
            accountsRepository = socialAccountsRepository,
        )
    }
    val socialDirectUploader: SocialDirectUploader by lazy {
        SocialDirectUploader(
            context = application,
            baseOkHttpClient = okHttpClient,
        )
    }
    val socialPublisher: SocialPublisher by lazy {
        SocialPublisher(
            context = application,
            accountsRepository = socialAccountsRepository,
            oAuthManager = socialOAuthManager,
            directUploader = socialDirectUploader,
        )
    }
}

class VidoraApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        VideoDownloadWorker.ensureNotificationChannel(this)
    }
}
