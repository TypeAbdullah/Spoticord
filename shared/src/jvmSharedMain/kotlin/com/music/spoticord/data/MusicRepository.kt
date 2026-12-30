package com.music.spoticord.data

import com.music.spoticord.data.model.Account
import com.music.spoticord.data.model.AccountChannel
import com.music.spoticord.data.model.ArtistPage
import com.music.spoticord.data.model.HomeFeed
import com.music.spoticord.data.model.HomeShelf
import com.music.spoticord.data.model.KeyedMix
import com.music.spoticord.data.model.LibraryPage
import com.music.spoticord.data.model.LibraryState
import com.music.spoticord.data.model.LikeStatus
import com.music.spoticord.data.model.MoodGenreSection
import com.music.spoticord.data.model.PlaylistPrivacy
import com.music.spoticord.data.model.SearchFilter
import com.music.spoticord.data.model.SearchResult
import com.music.spoticord.data.model.ShelfItem
import com.music.spoticord.data.model.Song
import com.music.spoticord.data.model.SongMenu
import com.music.spoticord.data.model.UserPlaylist
import com.music.spoticord.data.model.VersionTimeMap
import com.music.spoticord.data.model.WatchTarget
import kotlinx.coroutines.CancellationException
import java.util.concurrent.ConcurrentHashMap

/**
 * Backend interface implemented by `:app` (`SpotifyCatalogBackend`) so `:shared` and `:sharedUi`
 * can drive Home, Search, Library, Detail, Artist, and Playlist flows purely on Spotify Premium
 * without any YouTube / Innertube dependency.
 */
interface CatalogBackend {
    suspend fun home(chipParams: String? = null): HomeFeed
    suspend fun homeRecentlyPlayed(): HomeShelf?
    suspend fun homeSupplement(browseId: String): List<HomeShelf>
    suspend fun moreHome(token: String): HomeFeed
    suspend fun history(): List<Song>
    suspend fun recents(): List<Song>
    suspend fun recentHistory(): List<Song>
    suspend fun removeFromHistory(token: String)
    suspend fun quickPicks(seed: String? = null): List<Song>
    suspend fun moodAndGenres(): List<MoodGenreSection>
    suspend fun moodGenreShelves(browseId: String, params: String?): List<HomeShelf>
    suspend fun moodGenreArtwork(browseId: String, params: String?): String?
    suspend fun searchPage(query: String, filter: SearchFilter, anonymous: Boolean = true): MusicRepository.SearchPage
    suspend fun searchContinuation(token: String, filter: SearchFilter): MusicRepository.SearchPage
    suspend fun search(query: String, filter: SearchFilter): List<SearchResult>
    suspend fun searchSuggestions(input: String): List<String>
    suspend fun searchTypeahead(input: String): MusicRepository.SearchPage
    suspend fun account(): Account
    suspend fun accountChannels(): List<AccountChannel>
    suspend fun library(): LibraryPage
    suspend fun browseSongs(browseId: String): MusicRepository.SongPage
    suspend fun moreSongs(token: String): MusicRepository.SongPage
    suspend fun playlistOwned(browseId: String): Boolean?
    suspend fun allSongs(browseId: String): List<Song>
    suspend fun songMenu(videoId: String): SongMenu
    suspend fun rate(videoId: String, status: LikeStatus)
    suspend fun setLibraryStatus(token: String)
    suspend fun releaseLibraryState(browseId: String): LibraryState?
    suspend fun setSaved(playlistId: String, saved: Boolean)
    suspend fun setSubscribed(channelId: String, subscribed: Boolean)
    suspend fun userPlaylists(): List<UserPlaylist>
    suspend fun libraryPlaylists(): List<ShelfItem>
    suspend fun createPlaylist(title: String, privacy: PlaylistPrivacy, videoIds: List<String>): String
    suspend fun addToPlaylist(playlistId: String, videoIds: List<String>): Map<String, String>
    suspend fun removeFromPlaylist(playlistId: String, entries: List<Pair<String, String>>)
    suspend fun playlistEntries(browseId: String): List<Song>
    suspend fun reorderPlaylist(playlistId: String, current: List<String>, target: List<String>)
    suspend fun renamePlaylist(playlistId: String, title: String)
    suspend fun deletePlaylist(playlistId: String)
    suspend fun artistPage(browseId: String): ArtistPage
    suspend fun artistLanding(browseId: String): ArtistPage
    suspend fun watchQueue(target: WatchTarget): List<Song>
    suspend fun playlistAsAudio(playlistId: String): List<Song>
    suspend fun radio(videoId: String): List<Song>
    suspend fun mixedForYou(): List<ShelfItem>
    suspend fun mixedForYouKeyed(): List<KeyedMix>
    suspend fun syncLikedMusic(): List<Song>
    suspend fun trackLinks(videoId: String): SongMenu?
}

/**
 * Catalog facade used by `:sharedUi` and `:app`. Delegates all calls to [backend]
 * (installed by `SpoticordApplication` as `SpotifyCatalogBackend`).
 */
object MusicRepository {

    const val RECENT_TITLE = "Recents"
    const val MAX_PAGES = 10
    const val LIKED_MUSIC = "VLLM"
    const val PLAYLISTS_SHELF = "Playlists"
    val HOME_SUPPLEMENT_BROWSE_IDS = listOf("FEmusic_new_releases", "FEmusic_charts")

    @Volatile
    var backend: CatalogBackend? = null

    private val audioVersionCache = ConcurrentHashMap<String, Song>()
    private val videoVersionCache = ConcurrentHashMap<String, Song?>()
    private val versionTimeMaps = ConcurrentHashMap<Pair<String, String>, VersionTimeMap>()

    data class BrowseHeader(
        val title: String,
        val subtitle: String = "",
        val thumbnailUrl: String? = null,
    )

    data class SearchPage(
        val rows: List<SearchResult>,
        val continuation: String?,
    )

    data class SongPage(
        val songs: List<Song>,
        val continuation: String?,
        val suggested: List<Song> = emptyList(),
        val library: LibraryState? = null,
        val owned: Boolean? = null,
        val header: BrowseHeader? = null,
        val description: String? = null,
    )

    fun cachedAudioVersion(videoId: String): Song? = audioVersionCache[videoId]
    fun cachedVideoVersion(videoId: String): Song? = videoVersionCache[videoId]
    fun rememberAudioVersion(videoId: String, audio: Song) { audioVersionCache[videoId] = audio }
    fun rememberVideoVersion(audioId: String, video: Song) { videoVersionCache[audioId] = video }
    fun versionTimeMap(fromId: String, toId: String): VersionTimeMap? = versionTimeMaps[fromId to toId]

    fun invalidateHistoryCache() {}

    suspend fun resolveAudio(song: Song): Song = song
    suspend fun resolveVideo(song: Song): Song? = null

    private inline fun <T> call(name: String, block: (CatalogBackend) -> T): Result<T> {
        val b = backend ?: return Result.failure(IllegalStateException("SpotifyCatalogBackend not initialized ($name)"))
        return try {
            Result.success(block(b))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    suspend fun home(chipParams: String? = null): Result<HomeFeed> = call("home") { it.home(chipParams) }
    suspend fun homeRecentlyPlayed(): Result<HomeShelf?> = call("home:recent") { it.homeRecentlyPlayed() }
    suspend fun homeSupplement(browseId: String): Result<List<HomeShelf>> = call("home:$browseId") { it.homeSupplement(browseId) }
    suspend fun moreHome(token: String): Result<HomeFeed> = call("home:more") { it.moreHome(token) }
    suspend fun history(): Result<List<Song>> = call("history") { it.history() }
    suspend fun recents(): Result<List<Song>> = call("recents") { it.recents() }
    suspend fun recentHistory(): Result<List<Song>> = call("history:recent") { it.recentHistory() }
    suspend fun removeFromHistory(token: String): Result<Unit> = call("removeFromHistory") { it.removeFromHistory(token) }
    suspend fun quickPicks(seed: String? = null): Result<List<Song>> = call("quickPicks") { it.quickPicks(seed) }
    suspend fun moodAndGenres(): Result<List<MoodGenreSection>> = call("moods-and-genres") { it.moodAndGenres() }
    suspend fun moodGenreShelves(browseId: String, params: String?): Result<List<HomeShelf>> = call("mood:$browseId") { it.moodGenreShelves(browseId, params) }
    suspend fun moodGenreArtwork(browseId: String, params: String?): Result<String?> = call("moodArt:$browseId") { it.moodGenreArtwork(browseId, params) }
    suspend fun searchPage(query: String, filter: SearchFilter, anonymous: Boolean = true): Result<SearchPage> = call("search") { it.searchPage(query, filter, anonymous) }
    suspend fun searchContinuation(token: String, filter: SearchFilter): Result<SearchPage> = call("search:more") { it.searchContinuation(token, filter) }
    suspend fun search(query: String, filter: SearchFilter): Result<List<SearchResult>> = call("searchList") { it.search(query, filter) }
    suspend fun searchSuggestions(input: String): Result<List<String>> = call("suggest") { it.searchSuggestions(input) }
    suspend fun searchTypeahead(input: String): Result<SearchPage> = call("typeahead") { it.searchTypeahead(input) }
    suspend fun account(): Result<Account> = call("account") { it.account() }
    suspend fun accountChannels(): Result<List<AccountChannel>> = call("channels") { it.accountChannels() }
    suspend fun library(): Result<LibraryPage> = call("library") { it.library() }
    suspend fun browseSongs(browseId: String): Result<SongPage> = call("browse:$browseId") { it.browseSongs(browseId) }
    suspend fun moreSongs(token: String): Result<SongPage> = call("browse:more") { it.moreSongs(token) }
    suspend fun playlistOwned(browseId: String): Result<Boolean?> = call("owner:$browseId") { it.playlistOwned(browseId) }
    suspend fun allSongs(browseId: String): Result<List<Song>> = call("all:$browseId") { it.allSongs(browseId) }
    suspend fun songMenu(videoId: String): Result<SongMenu> = call("menu:$videoId") { it.songMenu(videoId) }
    suspend fun rate(videoId: String, status: LikeStatus): Result<Unit> = call("rate") { it.rate(videoId, status) }
    suspend fun setLibraryStatus(token: String): Result<Unit> = call("setLibraryStatus") { it.setLibraryStatus(token) }
    suspend fun releaseLibraryState(browseId: String): Result<LibraryState?> = call("releaseState:$browseId") { it.releaseLibraryState(browseId) }
    suspend fun setSaved(playlistId: String, saved: Boolean): Result<Unit> = call("setSaved") { it.setSaved(playlistId, saved) }
    suspend fun setSubscribed(channelId: String, subscribed: Boolean): Result<Unit> = call("setSubscribed") { it.setSubscribed(channelId, subscribed) }
    suspend fun userPlaylists(): Result<List<UserPlaylist>> = call("playlists") { it.userPlaylists() }
    suspend fun libraryPlaylists(): Result<List<ShelfItem>> = call("libraryPlaylists") { it.libraryPlaylists() }
    suspend fun createPlaylist(title: String, privacy: PlaylistPrivacy, videoIds: List<String> = emptyList()): Result<String> = call("playlist:create") { it.createPlaylist(title, privacy, videoIds) }
    suspend fun addToPlaylist(playlistId: String, videoIds: List<String>): Result<Map<String, String>> = call("playlist:add") { it.addToPlaylist(playlistId, videoIds) }
    suspend fun removeFromPlaylist(playlistId: String, entries: List<Pair<String, String>>): Result<Unit> = call("playlist:remove") { it.removeFromPlaylist(playlistId, entries) }
    suspend fun playlistEntries(browseId: String): Result<List<Song>> = call("entries:$browseId") { it.playlistEntries(browseId) }
    suspend fun reorderPlaylist(playlistId: String, current: List<String>, target: List<String>): Result<Unit> = call("playlist:reorder") { it.reorderPlaylist(playlistId, current, target) }
    suspend fun renamePlaylist(playlistId: String, title: String): Result<Unit> = call("playlist:rename") { it.renamePlaylist(playlistId, title) }
    suspend fun deletePlaylist(playlistId: String): Result<Unit> = call("playlist:delete") { it.deletePlaylist(playlistId) }
    suspend fun artistPage(browseId: String): Result<ArtistPage> = call("artist:$browseId") { it.artistPage(browseId) }
    suspend fun artistLanding(browseId: String): Result<ArtistPage> = call("artistLanding:$browseId") { it.artistLanding(browseId) }
    suspend fun watchQueue(target: WatchTarget): Result<List<Song>> = call("watch:${target.playlistId}") { it.watchQueue(target) }
    suspend fun playlistAsAudio(playlistId: String): Result<List<Song>> = call("watchAudio:$playlistId") { it.playlistAsAudio(playlistId) }
    suspend fun radio(videoId: String): Result<List<Song>> = call("radio:$videoId") { it.radio(videoId) }
    suspend fun mixedForYou(): Result<List<ShelfItem>> = call("mixedForYou") { it.mixedForYou() }
    suspend fun mixedForYouKeyed(): Result<List<KeyedMix>> = call("mixedForYouKeyed") { it.mixedForYouKeyed() }
    suspend fun syncLikedMusic(): Result<List<Song>> = call("syncLikedMusic") { it.syncLikedMusic() }
    suspend fun trackLinks(videoId: String): Result<SongMenu?> = call("trackLinks:$videoId") { it.trackLinks(videoId) }
}
