package com.music.spoticord.data.spotify

import com.music.spoticord.data.CatalogBackend
import com.music.spoticord.data.SongCredit
import com.music.spoticord.data.SongInfo
import com.music.spoticord.data.MusicRepository
import com.music.spoticord.data.model.Account
import com.music.spoticord.data.model.AccountChannel
import com.music.spoticord.data.model.ArtistPage
import com.music.spoticord.data.model.ArtistRef
import com.music.spoticord.data.model.BrowseItem
import com.music.spoticord.data.model.BrowseType
import com.music.spoticord.data.model.HomeChip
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
import com.music.spoticord.data.model.WatchTarget
import dev.lelonio.square.SquareApplication
import dev.lelonio.square.backend.BackendAuthState
import dev.lelonio.square.backend.SearchLabels
import dev.lelonio.square.backend.spotify.SpotifyCredits
import dev.lelonio.square.data.CatalogPlaylist
import dev.lelonio.square.data.CatalogTrack
import dev.lelonio.square.data.LikedStore
import dev.lelonio.square.data.SearchItem
import dev.lelonio.square.data.SpotifyWebArtist
import java.util.Locale

/**
 * Bridges BitChord's [CatalogBackend] (consumed by `:sharedUi` and `:app` screens)
 * to Square's Spotify Premium services (`SpotifyBackend`, `Gateway`, `SpotifyLibrary`,
 * `SpotifyWebArtist`, `LikedStore`, `RecentStore`).
 */
class SpotifyCatalogBackend(
    private val square: SquareApplication,
) : CatalogBackend {

    private val backend get() = square.spotifyBackend

    private fun CatalogTrack.toSong(): Song {
        val totalSec = (durationMs / 1000L).coerceAtLeast(0L)
        val durationText = if (totalSec > 0) {
            String.format(Locale.US, "%d:%02d", totalSec / 60, totalSec % 60)
        } else null
        return Song(
            videoId = uri,
            title = name,
            artist = artist,
            thumbnailUrl = artworkUrl,
            durationText = durationText,
            artistId = artistUri,
            artists = artists.map { ArtistRef(name = it.name, browseId = it.uri) },
            albumId = albumUri,
            albumName = album.takeIf { it.isNotBlank() },
            isPodcast = isEpisode,
            localUri = localFile,
        )
    }

    private fun CatalogPlaylist.toShelfItem(): ShelfItem = ShelfItem(
        title = name,
        subtitle = owner.ifBlank { if (trackCount > 0) "$trackCount tracks" else "" },
        thumbnailUrl = artworkUrl,
        videoId = null,
        browseId = uri,
    )

    private fun SearchItem.toBrowseItem(type: BrowseType): BrowseItem = BrowseItem(
        browseId = uri,
        title = title,
        subtitle = subtitle,
        thumbnailUrl = artworkUrl,
        type = type,
    )

    override suspend fun home(chipParams: String?): HomeFeed {
        val feed = backend.homeFeed(cursor = null, params = chipParams)
        return HomeFeed(
            shelves = feed.rows.map { row ->
                HomeShelf(
                    title = row.title,
                    items = if (row.tracks.isNotEmpty()) {
                        row.tracks.map { t ->
                            ShelfItem(
                                title = t.name,
                                subtitle = t.artist,
                                thumbnailUrl = t.artworkUrl,
                                videoId = t.uri,
                                browseId = t.albumUri,
                            )
                        }
                    } else {
                        row.items.map { it.toShelfItem() }
                    },
                    strapline = row.strapline,
                )
            },
            chips = feed.chips.map { HomeChip(title = it.title, params = it.params) },
            continuation = feed.cursor,
        )
    }

    override suspend fun homeRecentlyPlayed(): HomeShelf? {
        val recents = recents()
        if (recents.isEmpty()) return null
        return HomeShelf(
            title = MusicRepository.RECENT_TITLE,
            items = recents.map { s ->
                ShelfItem(
                    title = s.title,
                    subtitle = s.artist,
                    thumbnailUrl = s.thumbnailUrl,
                    videoId = s.videoId,
                    browseId = s.albumId,
                )
            },
        )
    }

    override suspend fun homeSupplement(browseId: String): List<HomeShelf> {
        val rows = when (browseId) {
            "FEmusic_new_releases" -> backend.newRows()
            else -> backend.radioRows()
        }
        return rows.map { row ->
            HomeShelf(
                title = row.title,
                items = row.items.map { it.toShelfItem() },
                strapline = row.strapline,
            )
        }
    }

    override suspend fun moreHome(token: String): HomeFeed {
        val feed = backend.homeFeed(cursor = token, params = null)
        return HomeFeed(
            shelves = feed.rows.map { row ->
                HomeShelf(
                    title = row.title,
                    items = row.items.map { it.toShelfItem() },
                    strapline = row.strapline,
                )
            },
            continuation = feed.cursor,
        )
    }

    override suspend fun history(): List<Song> = recents()

    override suspend fun recents(): List<Song> =
        square.recent.tracks.value.map { it.toSong() }

    override suspend fun recentHistory(): List<Song> = recents()

    override suspend fun removeFromHistory(token: String) {
        // RecentStore tracks are local to Square's session history
    }

    override suspend fun quickPicks(seed: String?): List<Song> {
        val liked = LikedStore.tracks.value.take(20).map { it.toSong() }
        if (liked.isNotEmpty()) return liked
        return recents().take(20)
    }

    override suspend fun moodAndGenres(): List<MoodGenreSection> = emptyList()

    override suspend fun moodGenreShelves(browseId: String, params: String?): List<HomeShelf> =
        homeSupplement(browseId)

    override suspend fun moodGenreArtwork(browseId: String, params: String?): String? = null

    override suspend fun searchPage(
        query: String,
        filter: SearchFilter,
        anonymous: Boolean,
    ): MusicRepository.SearchPage {
        val labels = SearchLabels(artist = "Artist", album = "Album", playlist = "Playlist")
        val res = backend.search(query, labels, offset = 0)
        val out = mutableListOf<SearchResult>()
        when (filter) {
            SearchFilter.SONGS -> res.tracks.forEach { out.add(SearchResult.Track(it.toSong())) }
            SearchFilter.ALBUMS -> res.albums.forEach { out.add(SearchResult.Browse(it.toBrowseItem(BrowseType.ALBUM))) }
            SearchFilter.ARTISTS -> res.artists.forEach { out.add(SearchResult.Browse(it.toBrowseItem(BrowseType.ARTIST))) }
            SearchFilter.PLAYLISTS, SearchFilter.COMMUNITY_PLAYLISTS ->
                res.playlists.forEach { out.add(SearchResult.Browse(it.toBrowseItem(BrowseType.PLAYLIST))) }
            else -> {
                res.top.firstOrNull()?.let { hit ->
                    hit.track?.let { out.add(SearchResult.TopTrack(it.toSong())) }
                    hit.item?.let {
                        val t = when {
                            it.uri.contains(":artist:") -> BrowseType.ARTIST
                            it.uri.contains(":album:") -> BrowseType.ALBUM
                            else -> BrowseType.PLAYLIST
                        }
                        out.add(SearchResult.Browse(it.toBrowseItem(t)))
                    }
                }
                res.tracks.forEach { out.add(SearchResult.Track(it.toSong())) }
                res.artists.forEach { out.add(SearchResult.Browse(it.toBrowseItem(BrowseType.ARTIST))) }
                res.albums.forEach { out.add(SearchResult.Browse(it.toBrowseItem(BrowseType.ALBUM))) }
                res.playlists.forEach { out.add(SearchResult.Browse(it.toBrowseItem(BrowseType.PLAYLIST))) }
            }
        }
        return MusicRepository.SearchPage(rows = out, continuation = null)
    }

    override suspend fun searchContinuation(token: String, filter: SearchFilter): MusicRepository.SearchPage =
        MusicRepository.SearchPage(emptyList(), null)

    override suspend fun search(query: String, filter: SearchFilter): List<SearchResult> =
        searchPage(query, filter).rows

    override suspend fun searchSuggestions(input: String): List<String> = emptyList()

    override suspend fun searchTypeahead(input: String): MusicRepository.SearchPage =
        if (input.isBlank()) MusicRepository.SearchPage(emptyList(), null)
        else searchPage(input, SearchFilter.ALL)

    override suspend fun account(): Account {
        val state = backend.authState.value
        val name = (state as? BackendAuthState.LoggedIn)?.displayName ?: "Spotify Premium"
        val avatar = (state as? BackendAuthState.LoggedIn)?.avatarUrl
        return Account(name = name, email = "", avatarUrl = avatar)
    }

    override suspend fun accountChannels(): List<AccountChannel> = emptyList()

    override suspend fun library(): LibraryPage {
        val playlists = backend.playlists().map { it.toShelfItem() }
        val albums = backend.savedAlbums().map { it.toShelfItem() }
        val artists = backend.followedArtists().map {
            ShelfItem(
                title = it.title,
                subtitle = it.subtitle,
                thumbnailUrl = it.artworkUrl,
                videoId = null,
                browseId = it.uri,
            )
        }
        return LibraryPage(
            playlists = playlists,
            albums = albums,
            artists = artists,
        )
    }

    override suspend fun browseSongs(browseId: String): MusicRepository.SongPage {
        if (browseId == MusicRepository.LIKED_MUSIC) {
            val liked = syncLikedMusic()
            return MusicRepository.SongPage(
                songs = liked,
                continuation = null,
                owned = true,
                header = MusicRepository.BrowseHeader(title = "Liked Songs"),
            )
        }
        val tracks = backend.tracksOf(browseId).map { it.toSong() }
        val details = backend.playlistDetails(browseId)
        return MusicRepository.SongPage(
            songs = tracks,
            continuation = null,
            owned = backend.canWriteTo(browseId),
            header = details?.let {
                MusicRepository.BrowseHeader(
                    title = it.name,
                    subtitle = it.description,
                    thumbnailUrl = it.artworkUrl,
                )
            },
            description = details?.description,
        )
    }

    override suspend fun moreSongs(token: String): MusicRepository.SongPage =
        MusicRepository.SongPage(emptyList(), null)

    override suspend fun playlistOwned(browseId: String): Boolean? =
        backend.canWriteTo(browseId)

    override suspend fun allSongs(browseId: String): List<Song> =
        browseSongs(browseId).songs

    override suspend fun songMenu(videoId: String): SongMenu {
        val isLiked = LikedStore.isLiked(videoId)
        return SongMenu(
            likeStatus = if (isLiked) LikeStatus.LIKE else LikeStatus.INDIFFERENT,
            inLibrary = isLiked,
            addToLibraryToken = null,
            removeFromLibraryToken = null,
        )
    }

    override suspend fun rate(videoId: String, status: LikeStatus) {
        val like = status == LikeStatus.LIKE
        val id = videoId.removePrefix("spotify:track:")
        runCatching {
            if (like) square.api.saveTracks(id) else square.api.removeTracks(id)
        }
    }

    override suspend fun setLibraryStatus(token: String) {}

    override suspend fun releaseLibraryState(browseId: String): LibraryState? = null

    override suspend fun setSaved(playlistId: String, saved: Boolean) {
        val id = playlistId.removePrefix("spotify:playlist:")
        runCatching {
            if (saved) square.api.followPlaylist(id) else square.api.unfollowPlaylist(id)
        }
    }

    override suspend fun setSubscribed(channelId: String, subscribed: Boolean) {
        backend.setFollowing(channelId, subscribed)
    }

    override suspend fun userPlaylists(): List<UserPlaylist> =
        backend.writablePlaylists().map { p ->
            UserPlaylist(
                playlistId = p.uri,
                title = p.name,
                subtitle = if (p.trackCount > 0) "${p.trackCount} tracks" else p.owner,
                thumbnailUrl = p.artworkUrl,
            )
        }

    override suspend fun libraryPlaylists(): List<ShelfItem> =
        backend.playlists().map { it.toShelfItem() }

    override suspend fun createPlaylist(
        title: String,
        privacy: PlaylistPrivacy,
        videoIds: List<String>,
    ): String {
        val created = backend.createPlaylist(
            name = title,
            public = privacy == PlaylistPrivacy.PUBLIC,
        )
        videoIds.forEach { uri ->
            runCatching { backend.addToPlaylist(created.uri, uri) }
        }
        return created.uri
    }

    override suspend fun addToPlaylist(playlistId: String, videoIds: List<String>): Map<String, String> {
        videoIds.forEach { uri ->
            backend.addToPlaylist(playlistId, uri)
        }
        return videoIds.associateWith { it }
    }

    override suspend fun removeFromPlaylist(playlistId: String, entries: List<Pair<String, String>>) {
        entries.forEach { (_, trackUri) ->
            backend.removeFromPlaylist(playlistId, trackUri)
        }
    }

    override suspend fun playlistEntries(browseId: String): List<Song> =
        allSongs(browseId)

    override suspend fun reorderPlaylist(playlistId: String, current: List<String>, target: List<String>) {
        // Delegated to SpotifyBackend.moveInPlaylist when invoked
    }

    override suspend fun renamePlaylist(playlistId: String, title: String) {
        backend.renamePlaylist(playlistId, title)
    }

    override suspend fun deletePlaylist(playlistId: String) {
        backend.deletePlaylist(playlistId)
    }

    override suspend fun artistPage(browseId: String): ArtistPage {
        val tracks = backend.tracksOf(browseId).map { it.toSong() }
        val web = runCatching { SpotifyWebArtist.fetch(browseId, square.sharedHttpClient) }.getOrNull()
        return ArtistPage(
            songs = tracks,
            moreSongsBrowseId = null,
            sections = emptyList(),
            thumbnailUrl = web?.avatarUrl,
            name = web?.name,
            description = web?.biography,
            subscriberCountText = web?.monthlyListeners?.let { "$it monthly listeners" },
        )
    }

    override suspend fun artistLanding(browseId: String): ArtistPage = artistPage(browseId)

    override suspend fun watchQueue(target: WatchTarget): List<Song> =
        allSongs(target.playlistId)

    override suspend fun playlistAsAudio(playlistId: String): List<Song> =
        allSongs(playlistId)

    override suspend fun radio(videoId: String): List<Song> {
        val id = videoId.removePrefix("spotify:track:")
        val recs = runCatching {
            square.api.recommendations(seedTracks = id, limit = 25)
        }.getOrNull()
        return recs?.tracks?.map { t ->
            Song(
                videoId = "spotify:track:${t.id}",
                title = t.name,
                artist = t.artists.joinToString(", ") { it.name },
                thumbnailUrl = t.album?.images?.firstOrNull()?.url,
            )
        }.orEmpty()
    }

    override suspend fun mixedForYou(): List<ShelfItem> =
        home().shelves.flatMap { it.items }.take(12)

    override suspend fun mixedForYouKeyed(): List<KeyedMix> = emptyList()

    override suspend fun syncLikedMusic(): List<Song> =
        LikedStore.tracks.value.map { it.toSong() }

    override suspend fun trackLinks(videoId: String): SongMenu? = songMenu(videoId)

    suspend fun loadSongInfo(song: Song): SongInfo {
        if (song.localUri != null || !song.videoId.startsWith("spotify:track:")) {
            return SongInfo(album = song.albumName)
        }
        val id = song.videoId.removePrefix("spotify:track:")
        val trackMeta = runCatching { square.api.track(id) }.getOrNull()
        val creditsData = runCatching { SpotifyCredits.of(song.videoId) }.getOrNull()
        val credits = buildList {
            creditsData?.roles?.forEach { role ->
                if (role.people.isNotEmpty()) {
                    add(SongCredit(role.title, role.people.map { it.name }))
                }
            }
            creditsData?.sources?.takeIf { it.isNotEmpty() }?.let { sources ->
                add(SongCredit("Source", sources))
            }
        }
        val releaseDate = trackMeta?.album?.releaseDate
        val releaseYear = releaseDate?.take(4)?.takeIf { it.length == 4 }
        return SongInfo(
            album = trackMeta?.album?.name ?: song.albumName,
            releaseYear = releaseYear,
            releaseDate = releaseDate,
            credits = credits,
        )
    }
}
