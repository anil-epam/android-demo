package com.my.interview

import android.app.Application
import android.webkit.WebView
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.my.interview.data.db.AppDatabase
import com.my.interview.data.db.RecordRepository
import com.my.interview.data.image.GeminiImageReader
import com.my.interview.data.model.ApiModelRunner
import com.my.interview.data.model.ModeRouter
import com.my.interview.data.model.ProviderConfigs
import com.my.interview.data.photo.PhotoNames
import com.my.interview.data.photo.PhotoStore
import com.my.interview.data.results.ResultsRepository
import com.my.interview.data.sync.SyncApi
import com.my.interview.data.web.WebModelHost
import com.my.interview.data.web.WebModelRunner
import com.my.interview.domain.ExamCycle
import com.my.interview.data.prompt.PromptApi
import com.my.interview.data.prompt.PromptRepository
import com.my.interview.data.settings.SettingsStore
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Hand-wired dependencies shared by the whole app. */
class AppContainer(app: Application) {
    val database: AppDatabase by lazy { AppDatabase.create(app) }
    val settingsStore: SettingsStore by lazy { SettingsStore(app) }

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val webHost: WebModelHost by lazy { WebModelHost(app) }

    val resultsRepository: ResultsRepository by lazy {
        ResultsRepository(
            dao = database.recordDao(),
            sync = SyncApi(httpClient, AppConfig.SYNC_URL, AppConfig.SYNC_API_KEY),
            fileName = PhotoNames(app)::displayName,
        )
    }

    val examCycle: ExamCycle by lazy {
        ExamCycle(
            imageReader = GeminiImageReader(httpClient, AppConfig.IMAGE_API_BASE, AppConfig.IMAGE_MODEL, AppConfig.IMAGE_API_KEY),
            runner = ModeRouter(
                api = ApiModelRunner(httpClient, ProviderConfigs.fromAppConfig()),
                web = WebModelRunner(webHost),
            ),
            store = RecordRepository(database.recordDao()),
            photos = PhotoStore(app),
        )
    }

    val promptRepository: PromptRepository by lazy {
        PromptRepository(
            api = PromptApi(httpClient, AppConfig.PROMPT_API_URL, AppConfig.PROMPT_API_KEY),
            store = settingsStore,
        )
    }
}

class ExamApp : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        // Keep exactly one loaded page per selected UI-mode model, at start and after every saved configuration change.
        MainScope().launch {
            container.settingsStore.settings
                .map { settings -> settings.webModels.map { it.key } }
                .distinctUntilChanged()
                .collect { container.webHost.sync(it) }
        }
    }
}
