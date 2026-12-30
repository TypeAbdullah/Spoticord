package dev.lelonio.square

import android.app.Application
import dev.lelonio.square.auth.TokenStore
import dev.lelonio.square.auth.WebApiAccount
import dev.lelonio.square.backend.BackendId
import dev.lelonio.square.backend.MusicBackend
import dev.lelonio.square.backend.SpotifyBackend
import dev.lelonio.square.data.ApiFactory
import dev.lelonio.square.data.ContextCacheStore
import dev.lelonio.square.data.CrossfadeStore
import dev.lelonio.square.data.DownloadSettingsStore
import dev.lelonio.square.data.DownloadStore
import dev.lelonio.square.data.EffectQualityStore
import dev.lelonio.square.data.EpisodeProgress
import dev.lelonio.square.data.Gateway
import dev.lelonio.square.data.LanguageStore
import dev.lelonio.square.data.PlaylistOrderStore
import dev.lelonio.square.data.PreferencesStore
import dev.lelonio.square.data.QualityStore
import dev.lelonio.square.data.RecentStore
import dev.lelonio.square.data.SpotifyApi
import dev.lelonio.square.data.SpotifyLibrary
import dev.lelonio.square.nativecore.NativeBridge
import dev.lelonio.square.playback.EffectPresetStore
import dev.lelonio.square.playback.websdk.WebSdkAccount
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Spotify Premium core container, inherited by [com.music.spoticord.SpoticordApplication]
 * so Square's librespot, Soloist, OAuth, and Spotify services run natively inside Spoticord.
 */
open class SquareApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        dev.lelonio.square.diagnostics.Report.install(this)
        preferences.backend.value = BackendId.SPOTIFY
    }

    val tokenStore: TokenStore by lazy { TokenStore(this) }
    val preferences: PreferencesStore by lazy { PreferencesStore(this) }
    val quality: QualityStore by lazy { QualityStore(this) }
    val downloadSettings: DownloadSettingsStore by lazy { DownloadSettingsStore(this) }
    val downloadStore: DownloadStore by lazy { DownloadStore(this) }
    val recent: RecentStore by lazy { RecentStore(this) }
    val playlistOrder: PlaylistOrderStore by lazy { PlaylistOrderStore(this) }
    val effectQuality: EffectQualityStore by lazy { EffectQualityStore(this) }
    val crossfade: CrossfadeStore by lazy { CrossfadeStore(this) }
    val language: LanguageStore by lazy { LanguageStore(this) }
    val contextCache: ContextCacheStore by lazy { ContextCacheStore(this) }
    val webApi: WebApiAccount by lazy { WebApiAccount(this) }
    internal val spotifySdkAccount: WebSdkAccount by lazy { WebSdkAccount(this) }

    val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    val sharedHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(5, 5, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val userCountry: String
        get() = preferences.userCountry?.takeIf { it.length == 2 }?.uppercase()
            ?: Locale.getDefault().country.takeIf { it.length == 2 }?.uppercase()
            ?: "US"

    val api: SpotifyApi by lazy {
        ApiFactory.create(
            tokens = webApi.tokens,
            fallbackTokens = tokenStore,
            nativeToken = { NativeBridge.accessToken() },
            baseClient = sharedHttpClient,
            countryProvider = { userCountry },
            debug = com.music.spoticord.BuildConfig.DEBUG,
        )
    }

    internal val connectWebApi: SpotifyApi by lazy {
        ApiFactory.create(tokens = webApi.tokens, baseClient = sharedHttpClient)
    }

    val gateway: Gateway by lazy {
        Gateway(
            tokenProvider = { NativeBridge.accessToken() ?: tokenStore.validAccessToken() },
            languageProvider = { language.language() },
            baseClient = sharedHttpClient,
        )
    }

    val spotifyLibrary: SpotifyLibrary by lazy {
        SpotifyLibrary(gateway) { api }
    }

    val effectPresets: EffectPresetStore by lazy { EffectPresetStore(this) }
    val episodeProgress: EpisodeProgress by lazy { EpisodeProgress(this) }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val spotifyBackend: SpotifyBackend by lazy {
        SpotifyBackend(this)
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val activeBackend: MusicBackend
        get() = spotifyBackend
}
