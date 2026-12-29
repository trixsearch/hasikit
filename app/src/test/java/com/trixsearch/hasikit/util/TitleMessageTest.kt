package com.trixsearch.hasikit.util

import com.trixsearch.hasikit.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.20 — the uploader's TITLE MESSAGE (टाइटल मैसेज), verbatim from the
 * user's own channel format. The leading title line (+ alternate spellings)
 * must become the identity of EVERY file in the upload block, and the details
 * (director / stars / …) must parse in both the Hindi-label and the
 * "Label: value" shapes.
 */
class TitleMessageTest {

    private fun video(fileName: String, infoText: String? = null) = Video(
        id = fileName, title = fileName.substringBeforeLast('.'),
        thumbnail = null, videoUrl = "", telegramFileId = "1",
        duration = 0, size = 1_000, fileName = fileName, infoText = infoText
    )

    private val inputs = object : MediaGrouping.Inputs<Video> {
        override fun nameOf(item: Video) = item.fileName
        override fun captionOf(item: Video): String? = item.caption.takeIf { it.isNotBlank() }
        override fun infoTextOf(item: Video): String? = item.infoText
        override fun infoUrlOf(item: Video): String? = item.infoUrl
        override fun uploadDateOf(item: Video) = 0
        override fun sizeOf(item: Video) = 1_000L
        override fun hasThumbnail(item: Video) = false
    }

    // ── the Panchayat format: title + alternate spellings ─────────────────────

    @Test
    fun `panchayat title message parses canonical plus aliases`() {
        val msg = """
            Panchayat(2026)
            punchayat
            punchaayat
            panchayut

            info..........
            other details
        """.trimIndent()
        val parsed = TitleMessage.parse(msg)
        assertNotNull(parsed)
        assertEquals("Panchayat", parsed!!.canonicalTitle)
        assertEquals("panchayat", parsed.canonicalNorm)
        assertEquals(2026, parsed.year)
        assertEquals(setOf("punchayat", "punchaayat", "panchayut"), parsed.aliases.toSet())
    }

    @Test
    fun `mis-spelled panchayat files all land in ONE folder via the title message`() {
        val msg = "Panchayat(2026)\npunchayat\npunchaayat\npanchayut\n\nप्रशांती की कहानी…"
        val files = listOf(
            "Panchayat S01E01 720p.mkv",
            "punchayat s01e02.mkv",
            "punchaayat S1E3 480p.mkv",
            "panchayut season 2 episode 1.mkv"
        )
        val grouped = MediaGrouping.group(files.map { video(it, msg) }, inputs)
        val folders = grouped.filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
        assertEquals("expected ONE folder, got ${folders.map { it.displayTitle }}", 1, folders.size)
        assertEquals(4, folders.first().items.size)
        assertTrue(folders.first().displayTitle.contains("Panchayat"))
    }

    // ── the IMDb form (Back Door) ──────────────────────────────────────────────

    @Test
    fun `back door imdb form parses title year and details`() {
        val msg = """
            Back Door (https://www.imdb.com/hi/title/tt15135162/)
            2021
            U
            1 घं 40 मि

            एक युवा प्रेमी के साथ उलझी एक विवाहित भारतीय गृहिणी की दुविधा को दर्शाया गया है.

            निर्देशक
            Balaji K
            लेखक
            Balaji K
            स्टार्स
            Shamna Kasim, Teja Tripurana
        """.trimIndent()
        val parsed = TitleMessage.parse(msg)
        assertNotNull(parsed)
        assertEquals("Back Door", parsed!!.canonicalTitle)
        assertEquals(2021, parsed.year)
        assertEquals("Balaji K", parsed.details.director)
        assertEquals("Balaji K", parsed.details.writers)
        assertEquals("Shamna Kasim, Teja Tripurana", parsed.details.stars)
        assertNotNull(parsed.details.synopsis)
        assertTrue(parsed.details.synopsis!!.contains("गृहिणी"))
    }

    // ── the English-labels form (Om Shanti) ────────────────────────────────────

    @Test
    fun `om shanti english-label form parses details`() {
        val msg = """
            Om Shanti Shanti Shantihi (https://www.imdb.com/hi/title/tt34446638/)
            CBFC: U/A 13+ (India) 2026 ‧ Drama/Comedy ‧ 2h 10m

            प्रशांती प्यार के लिए अपने सपनों को छोड़ देती है, लेकिन अपने लेक्चरर से दुर्व्यवहार का सामना करती है।

            Director: A.R. Sajeev
            Language: Telugu
            Release date: 30 January 2026 (India)
            Executive producer: Bhuvan Saluru
        """.trimIndent()
        val parsed = TitleMessage.parse(msg)
        assertNotNull(parsed)
        assertEquals("Om Shanti Shanti Shantihi", parsed!!.canonicalTitle)
        assertEquals("A.R. Sajeev", parsed.details.director)
        assertEquals("Telugu", parsed.details.language)
        assertEquals("30 January 2026 (India)", parsed.details.releaseDate)
        assertEquals("Bhuvan Saluru", parsed.details.producer)
    }

    // ── guards: unrelated texts never rename a file ────────────────────────────

    @Test
    fun `announcement and season-marker texts parse to null`() {
        assertNull(TitleMessage.parse("SEASON 3 अब उपलब्ध है"))
        assertNull(TitleMessage.parse("सीज़न 3"))
        assertNull(TitleMessage.parse("New upload coming soon"))
        assertNull(TitleMessage.parse("https://t.me/hasikit"))
        assertNull(TitleMessage.parse(null))
        assertNull(TitleMessage.parse("------------------------"))
        // A bare synopsis with no title block:
        assertNull(TitleMessage.parse("यह एक बहुत लंबी कहानी है जो किसी फ़िल्म का नाम नहीं बताती है बिल्कुल भी।"))
    }

    @Test
    fun `unrelated file keeps its own title inside a titled block`() {
        // The block names Panchayat, but a genuinely different title inside it
        // (a stray re-upload) is NOT force-renamed.
        val msg = "Panchayat(2026)\npunchayat\npanchayut\n\nकुछ और जानकारी यहाँ है।"
        val meta = MediaParse.parse("Kgf Chapter 2 2022 Kannada 1080p.mkv", infoText = msg)
        assertNotNull(meta)
        assertTrue("kgf chapter 2" in meta!!.normTitle)
    }

    // ── closeness: spelling variants merge, sequels never ──────────────────────

    @Test
    fun `titlesAreClose merges spellings but never sequels`() {
        assertTrue(TitleMessage.titlesAreClose("punchayat", "panchayat"))
        assertTrue(TitleMessage.titlesAreClose("punchaayat", "panchayat"))
        assertTrue(TitleMessage.titlesAreClose("panchayut", "panchayat"))
        assertFalse(TitleMessage.titlesAreClose("pushpa", "pushpa 2"))
        assertFalse(TitleMessage.titlesAreClose("dragon ball", "dragon ball super"))
        assertFalse(TitleMessage.titlesAreClose("kgf chapter 2", "panchayat"))
    }

    @Test
    fun `same-year spelling variants merge into one super-folder even without info text`() {
        val files = listOf(
            "Panchayat (2026) 720p.mkv",
            "punchayat 2026 480p.mkv",
            "panchayut (2026) 1080p.mkv"
        )
        val grouped = MediaGrouping.group(files.map { video(it) }, inputs)
        val folders = grouped.filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
        assertEquals(1, folders.size)
        assertEquals(3, folders.first().items.size)
    }

    // ── the vid.mkv + caption + block case ─────────────────────────────────────

    @Test
    fun `generic vid file takes the block title when no caption names it`() {
        val msg = "Uncle From Another World (https://www.imdb.com/title/tt13824528/)\n2022\nAnime"
        val meta = MediaParse.parse("vid S1E1.mkv", caption = "Episode 1", infoText = msg)
        assertNotNull(meta)
        assertTrue(meta!!.normTitle.contains("uncle"))
        assertEquals(1, meta.season)
        assertEquals(1, meta.episode)
    }
}
