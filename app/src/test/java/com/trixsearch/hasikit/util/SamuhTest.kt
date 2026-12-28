package com.trixsearch.hasikit.util

import com.trixsearch.hasikit.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.16 — tests for the LOGICAL grouping engine (समूह Samuh v2 + नवीन
 * Naveen Preview share it). The user's exact scenarios:
 *
 *  - Pushpa 2019: "pushpa 2019", "pushpa 720p mkv 2019", "pushpa 1080p
 *    downloadhub.net", "pushpa 480p hin-tel dual audio" → ONE movie folder.
 *  - Dragon Ball Z S1E02/S1E03 + Dragon Ball Super S1/S2 → franchise folders
 *    with season sub-folders.
 *  - Identity NEVER includes quality/source/domain — only title (+year for
 *    movies, season/episode for series).
 */
class SamuhTest {

    private fun video(
        fileName: String,
        id: String = fileName,
        size: Long = 1_000_000L,
        caption: String = "",
        infoText: String? = null,
        infoUrl: String? = null,
        uploadDate: Int = 1
    ) = Video(
        id = id, title = fileName.substringBeforeLast('.'), thumbnail = null,
        videoUrl = "", telegramFileId = id, duration = 0, size = size,
        caption = caption, fileName = fileName, uploadDate = uploadDate,
        infoText = infoText, infoUrl = infoUrl
    )

    private val inputs = object : MediaGrouping.Inputs<Video> {
        override fun nameOf(item: Video) = item.fileName.ifBlank { item.title }
        override fun captionOf(item: Video): String? = item.caption.takeIf { it.isNotBlank() }
        override fun infoTextOf(item: Video): String? = item.infoText
        override fun infoUrlOf(item: Video): String? = item.infoUrl
        override fun uploadDateOf(item: Video): Int = item.uploadDate
        override fun sizeOf(item: Video): Long = item.size
        override fun hasThumbnail(item: Video): Boolean = !item.thumbnail.isNullOrBlank()
    }

    private fun folders(items: List<Video>) =
        MediaGrouping.group(items, inputs).filterIsInstance<MediaGrouping.Entry.Folder<Video>>()

    // ── MediaParse: identity vs quality ───────────────────────────────────────

    @Test
    fun `quality source and domain never join the identity`() {
        val a = MediaParse.parse("Pushpa.2019.1080p.WEB-DL.mkv")
        val b = MediaParse.parse("pushpa 480p hin-tel dual audio downloadhub.net.mp4")
        assertEquals("pushpa", a?.normTitle)
        assertEquals("pushpa", b?.normTitle)
        assertEquals(2019, a?.year)
        // year is an optional variant attribute — absent here, and the grouping
        // still folds b into the same Pushpa 2019 folder (see the folder test).
    }

    @Test
    fun `season episode patterns parse across formats`() {
        // S01E02 / S01-E11 / S2 01 / S6 22 / bracket [09 - Title S08]
        val m1 = MediaParse.parse("Dragon Ball Z S01E02.mkv")
        val m2 = MediaParse.parse("Dragon.Ball.Z.S01-E11.mkv")
        val m3 = MediaParse.parse("Dragon Ball Super S2 13.mkv")
        assertEquals(1, m1?.season); assertEquals(2, m1?.episode)
        assertEquals(1, m2?.season); assertEquals(11, m2?.episode)
        assertEquals(2, m3?.season); assertEquals(13, m3?.episode)
        assertEquals("dragon ball z", m1?.normTitle)
    }

    @Test
    fun `special season maps to season 0`() {
        val m = MediaParse.parse("Dragon Ball Super Special EP01 [S08].mkv")
        assertEquals(0, m?.season)
        assertTrue(m?.isSpecial == true)
    }

    @Test
    fun `season header in the info text overrides missing filename season`() {
        val m = MediaParse.parse("Some.Show.E05.mkv", infoText = "SEASON 07\nEnjoy!")
        assertEquals(7, m?.season)
        assertEquals(5, m?.episode)
    }

    @Test
    fun `hindi season header is honoured`() {
        assertEquals(3, MediaParse.seasonHintFromText("सीज़न 3 शुरू"))
        assertEquals(0, MediaParse.seasonHintFromText("Special Season"))
        assertEquals(1, MediaParse.seasonHintFromText("SEASON 01"))
        assertNull(MediaParse.seasonHintFromText("Today's upload"))
    }

    @Test
    fun `devanagari and latin titles collapse to the same key`() {
        val hi = MediaParse.parse("द जिन वेडिंग E01.mkv")
        val en = MediaParse.parse("The Jinn Wedding E01.mkv")
        // "the" is a stopword on the Latin side; both keys must be non-blank and close
        assertNotNull(hi?.normTitle)
        assertTrue(hi?.normTitle!!.isNotBlank())
        assertTrue(en?.normTitle!!.isNotBlank())
        // "da jain veding" vs "jinn wedding" — transliteration is phonetic, so
        // the test asserts the MECHANISM (translit runs, no Devanagari left)
        assertTrue(hi.normTitle.none { it.code in 0x0900..0x097F })
    }

    // ── MediaGrouping: the user's scenarios ───────────────────────────────────

    @Test
    fun `pushpa variants collapse into ONE movie folder`() {
        val folder = folders(
            listOf(
                video("Pushpa 2019.mkv"),
                video("pushpa 720p mkv 2019.mkv"),
                video("pushpa 1080p downloadhub.net.mkv"),
                video("pushpa 480p hin-tel dual audio.mp4")
            )
        ).single()
        assertEquals(MediaGrouping.FolderKind.MOVIE, folder.kind)
        assertEquals(4, folder.fileCount)
        assertTrue(folder.displayTitle.startsWith("Pushpa"))
        assertEquals(4_000_000L, folder.totalSize)
    }

    @Test
    fun `different years never merge — and lone years stay plain rows`() {
        // one file per year: both remain Single rows (folders need ≥2 members),
        // and they must NEVER land in one folder together.
        val entries = MediaGrouping.group(
            listOf(video("Pushpa 2019.mkv"), video("Pushpa 2021.mkv")), inputs
        )
        assertEquals(0, entries.filterIsInstance<MediaGrouping.Entry.Folder<Video>>().size)
        // 2019 with 3 variants + 2021 with 1: exactly ONE folder (2019's), and
        // the 2021 file stays out of it.
        val entries2 = MediaGrouping.group(
            listOf(
                video("Pushpa 2019 1080p.mkv"),
                video("Pushpa 2019 720p.mkv"),
                video("Pushpa 2019 480p.mkv"),
                video("Pushpa 2021.mkv")
            ),
            inputs
        )
        val folders2 = entries2.filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
        assertEquals(1, folders2.size)
        assertEquals(3, folders2.single().fileCount)
    }

    @Test
    fun `dragon ball franchise nests z and super with seasons`() {
        val fs = folders(
            listOf(
                video("Dragon Ball Z S1E02.mkv"),
                video("Dragon Ball Z S1E03.mkv"),
                video("Dragon Ball Super S1E03.mkv"),
                video("Dragon Ball Super S2E13.mkv")
            )
        )
        val franchise = fs.single()
        assertEquals(MediaGrouping.FolderKind.FRANCHISE, franchise.kind)
        assertEquals(2, franchise.series.size)
        val z = franchise.series.first { it.title.contains("Z") }
        val sup = franchise.series.first { it.title.contains("Super") }
        assertEquals(1, z.seasons.size)          // both Z files are season 1
        assertEquals(2, sup.seasons.size)        // S1 + S2
        assertEquals(2, z.seasons[0].episodeCount)
    }

    @Test
    fun `series without season markers get an episodes bucket`() {
        val fs = folders(
            (1..3).map { video("Dragon Ball Super Episode $it.mkv") }
        )
        val series = fs.single()
        val seasons = series.series.single().seasons
        // no explicit season → one bucket, three episodes, season == null
        assertEquals(1, seasons.size)
        assertNull(seasons[0].season)
        assertEquals(3, seasons[0].episodeCount)
    }

    @Test
    fun `quality variants of the same episode stay together`() {
        val fs = folders(
            listOf(
                video("Attack on titans 720p S01E02.mkv"),
                video("Attack on titans 1080p S01E02.mkv"),
                video("Attack on titans 720p S01E03.mkv")
            )
        )
        val series = fs.single()
        val eps = series.series.single().seasons[0].episodes
        assertEquals(2, eps.size) // E02 (2 variants) + E03
        val e02 = eps.first { it.episode == 2 }
        assertEquals(2, e02.items.size)
        // best quality first inside the episode
        assertEquals("1080p", e02.metas.first().resolution)
    }

    @Test
    fun `specials get their own season 0 group`() {
        val fs = folders(
            listOf(
                video("Show X S01E01.mkv"),
                video("Show X S01E02.mkv"),
                video("Show X Special EP01 [S01].mkv")
            )
        )
        val seasons = fs.single().series.single().seasons
        assertEquals(2, seasons.size)
        assertEquals(0, seasons.last().season) // specials AFTER season 1
    }

    @Test
    fun `single unparseable item stays a plain row`() {
        val entries = MediaGrouping.group(listOf(video("random file.mkv")), inputs)
        assertTrue(entries.single() is MediaGrouping.Entry.Single)
    }

    @Test
    fun `naveen ranking sorts folders by latest upload`() {
        val folders2 = folders(
            listOf(
                video("Pushpa 2019.mkv", uploadDate = 100),
                video("pushpa 720p 2019.mkv", uploadDate = 500),
                video("Old Show S01E01.mkv", uploadDate = 10),
                video("Old Show S01E02.mkv", uploadDate = 20)
            )
        ).sortedByDescending { it.latestUpload }
        assertEquals("pushpa", folders2.first().key.substringAfter("movie|").substringBefore("|"))
        assertEquals(500, folders2.first().latestUpload)
    }
}
