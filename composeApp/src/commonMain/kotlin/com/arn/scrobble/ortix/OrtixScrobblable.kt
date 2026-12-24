package com.arn.scrobble.ortix

import com.arn.scrobble.api.AccountType
import com.arn.scrobble.api.DrawerData
import com.arn.scrobble.api.Scrobblable
import com.arn.scrobble.api.ScrobbleResult
import com.arn.scrobble.api.UserAccountSerializable
import com.arn.scrobble.api.UserCached
import com.arn.scrobble.api.cache.CacheStrategy
import com.arn.scrobble.api.lastfm.Album
import com.arn.scrobble.api.lastfm.Artist
import com.arn.scrobble.api.lastfm.LastfmPeriod
import com.arn.scrobble.api.lastfm.MusicEntry
import com.arn.scrobble.api.lastfm.MusicEntryAttr
import com.arn.scrobble.api.lastfm.PageAttr
import com.arn.scrobble.api.lastfm.PageResult
import com.arn.scrobble.api.lastfm.ScrobbleData
import com.arn.scrobble.api.lastfm.Track
import com.arn.scrobble.api.lastfm.User
import com.arn.scrobble.charts.ListeningActivity
import com.arn.scrobble.charts.TimePeriod
import com.arn.scrobble.charts.TimePeriodsGenerator
import com.arn.scrobble.charts.TimePeriodsGenerator.Companion.toDuration
import com.arn.scrobble.utils.Stuff
import com.arn.scrobble.utils.Stuff.setMidnight
import kotlinx.coroutines.CancellationException
import java.util.Calendar

/** The local history, with the listens of all the devices that share the folder. */
class OrtixScrobblable(
    userAccount: UserAccountSerializable,
    private val storeProvider: () -> OrtixStore = { Ortix.store },
) : Scrobblable(userAccount) {

    // opened on first use, not when the accounts are read
    private val store get() = storeProvider()

    override suspend fun updateNowPlaying(scrobbleData: ScrobbleData) =
        Result.success(ScrobbleResult(false))

    override suspend fun scrobble(scrobbleData: ScrobbleData) = scrobble(listOf(scrobbleData))

    override suspend fun scrobble(scrobbleDatas: List<ScrobbleData>) = catching {
        store.addListens(scrobbleDatas.map { it.toNewListen() })
        ScrobbleResult(false)
    }

    override suspend fun loveOrUnlove(scrobbleData: ScrobbleData, love: Boolean) = catching {
        store.setLoved(scrobbleData.artist, scrobbleData.track, love)
        ScrobbleResult(false)
    }

    override suspend fun delete(track: Track): Result<Unit> = catching {
        store.delete(track.msid, track.date ?: 0, track.artist.name, track.name)
        Unit
    }

    /** @return false if [orig] is not in the history */
    suspend fun edit(orig: Track, to: ScrobbleData): Result<Boolean> = catching {
        store.edit(orig.msid, orig.date ?: 0, orig.artist.name, orig.name, to.toNewListen())
    }

    override suspend fun getRecents(
        page: Int,
        username: String,
        cached: Boolean,
        from: Long,
        to: Long,
        includeNowPlaying: Boolean,
        limit: Int,
    ) = catching {
        if (!cached) store.sync()
        recents(page, limit, from.coerceAtLeast(0), to.orForever(), null)
    }

    suspend fun getTrackHistory(track: Track, page: Int, limit: Int) = catching {
        store.sync()
        recents(
            page,
            limit,
            0,
            Long.MAX_VALUE,
            OrtixEvent.key(track.artist.name, track.name)
        )
    }

    private suspend fun recents(
        page: Int,
        limit: Int,
        from: Long,
        to: Long,
        trackKey: String?,
    ): PageResult<Track> {
        val rows = store.recents(from, to, limit, offset(page, limit), trackKey)
        return PageResult(
            pageAttr(page, limit, store.countPlays(from, to, trackKey)),
            rows.map { [play, loved] ->
                val artist = Artist(play.artist)
                Track(
                    name = play.track,
                    album = play.album?.let {
                        Album(it, play.albumArtist?.let(::Artist) ?: artist)
                    },
                    artist = artist,
                    duration = play.durationMs,
                    date = play.ts,
                    msid = play.id,
                    appId = play.app,
                    userloved = loved == true,
                )
            }
        )
    }

    override suspend fun getLoves(
        page: Int,
        username: String,
        cacheStrategy: CacheStrategy,
        limit: Int,
    ) = catching {
        store.sync()
        PageResult(
            pageAttr(page, limit, store.countLoves()),
            store.loves(limit, offset(page, limit)).map {
                Track(it.track, null, Artist(it.artist), date = it.hlc, userloved = true)
            }
        )
    }

    override suspend fun getFriends(
        page: Int,
        username: String,
        cached: Boolean,
        limit: Int,
    ): Result<PageResult<User>> = Result.success(createEmptyPageResult())

    override suspend fun loadDrawerData(username: String): Result<DrawerData> = catching {
        store.sync()
        val midnight = Calendar.getInstance().apply { setMidnight() }.timeInMillis
        val totals = store.totals(0, Long.MAX_VALUE)
        DrawerData(
            scrobblesTotal = totals.plays,
            scrobblesToday = store.countPlays(midnight, Long.MAX_VALUE),
            artistCount = totals.artists,
            albumCount = totals.albums,
            trackCount = totals.tracks,
            registeredTime = store.firstPlay(),
        )
    }

    override suspend fun getCharts(
        type: Int,
        timePeriod: TimePeriod,
        page: Int,
        username: String,
        cacheStrategy: CacheStrategy,
        limit: Int,
    ): Result<PageResult<out MusicEntry>> = catching {
        store.sync()
        val [from, to] = timePeriod.bounds()
        val offset = offset(page, limit)
        val totals = store.totals(from, to)

        fun attr(index: Int) = MusicEntryAttr(nowplaying = null, rank = offset + index + 1)

        when (type) {
            Stuff.TYPE_ARTISTS -> PageResult(
                pageAttr(page, limit, totals.artists),
                store.topArtists(from, to, limit, offset).mapIndexed { i, row ->
                    Artist(
                        name = row.name,
                        playcount = row.plays.toLong(),
                        userplaycount = row.plays,
                        _attr = attr(i),
                    )
                }
            )

            Stuff.TYPE_ALBUMS -> PageResult(
                pageAttr(page, limit, totals.albums),
                store.topAlbums(from, to, limit, offset).mapIndexed { i, row ->
                    Album(
                        name = row.name,
                        artist = Artist(row.artist),
                        playcount = row.plays.toLong(),
                        userplaycount = row.plays,
                        _attr = attr(i),
                    )
                }
            )

            Stuff.TYPE_TRACKS -> PageResult(
                pageAttr(page, limit, totals.tracks),
                store.topTracks(from, to, limit, offset).mapIndexed { i, row ->
                    val artist = Artist(row.artist)
                    Track(
                        name = row.name,
                        album = row.album?.let { Album(it, artist) },
                        artist = artist,
                        playcount = row.plays.toLong(),
                        userplaycount = row.plays,
                        _attr = attr(i),
                    )
                }
            )

            else -> throw IllegalArgumentException("Unknown type $type")
        }
    }

    override suspend fun getListeningActivity(
        timePeriod: TimePeriod,
        user: UserCached?,
        cacheStrategy: CacheStrategy,
    ): ListeningActivity {
        store.sync()
        val firstPlay = store.firstPlay() ?: return ListeningActivity()
        val empty = TimePeriodsGenerator.forListeningActivity(timePeriod, firstPlay)
        return empty.copy(
            timePeriodsToCounts = empty.timePeriodsToCounts.mapValues { [period, _] ->
                store.countPlays(period.start, period.end)
            }
        )
    }

    /** Adds how many times the entries were played, and if the track is loved. */
    suspend fun withCounts(entry: MusicEntry): MusicEntry = when (entry) {
        is Artist -> entry.copy(userplaycount = store.artistPlays(entry.name))

        is Album -> entry.copy(
            userplaycount = entry.artist?.let { store.albumPlays(it.name, entry.name) }
        )

        is Track -> entry.copy(
            userplaycount = store.countPlays(
                0,
                Long.MAX_VALUE,
                OrtixEvent.key(entry.artist.name, entry.name)
            ),
            userloved = store.isLoved(entry.artist.name, entry.name),
        )
    }

    companion object {
        /** Always there: the local history needs no login. */
        val localAccount = UserAccountSerializable(
            type = AccountType.ORTIX,
            user = UserCached(
                name = "Ortix",
                url = "",
                realname = "",
                country = "None",
                registeredTime = Stuff.TIME_2002,
            ),
            authKey = "",
        )

        private fun offset(page: Int, limit: Int) =
            if (limit > 0) (page - 1).coerceAtLeast(0) * limit else 0

        private fun pageAttr(page: Int, limit: Int, total: Int) = PageAttr(
            page = page,
            totalPages = if (limit > 0) (total + limit - 1) / limit else 1,
            total = total
        )

        private fun Long.orForever() = if (this < 0) Long.MAX_VALUE else this

        /** start, and end (exclusive) */
        internal fun TimePeriod.bounds(now: Long = System.currentTimeMillis()) =
            when (lastfmPeriod) {
                null -> start.coerceAtLeast(0) to end.orForever()
                LastfmPeriod.OVERALL -> 0L to Long.MAX_VALUE
                else -> (now - lastfmPeriod.toDuration()) to Long.MAX_VALUE
            }

        private fun ScrobbleData.toNewListen() = NewListen(
            ts = timestamp,
            artist = artist,
            track = track,
            album = album,
            albumArtist = albumArtist,
            durationMs = duration,
            app = appId,
        )

        private suspend fun <T> catching(block: suspend () -> T): Result<T> = try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
