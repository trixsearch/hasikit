package com.trixsearch.hasikit.util

import com.trixsearch.hasikit.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

/**
 * v1.1.19 — the user's REAL channel filenames, verbatim. Every variant of one
 * movie must parse to the SAME identity so Samuh builds ONE super-folder.
 */
class RealWorldNamesTest {

    private fun video(fileName: String) = Video(
        id = fileName, title = fileName.substringBeforeLast('.'),
        thumbnail = null, videoUrl = "", telegramFileId = "1",
        duration = 0, size = 1_000, fileName = fileName
    )

    private fun norm(fileName: String): String? = MediaParse.parse(fileName)?.normTitle

    // ── Aakasamlo Oka Tara (2026) — the AOT abbreviation case ──────────────────

    @Test
    fun `aakasamlo variants all parse to one identity`() {
        val aot = norm("[4K] AOT Aakasamlo Oka Tara (2026) Malayalam 540p NF WEB.mkv")
        val plain = norm("[4K] Aakasamlo Oka Tara (2026) Malayalam HQ HDRip 720p -.mkv")
        val dotted = norm("[4K] Aakasam.Lo.Oka.Tara.2026.Malayalam.1080p.NF.WEB-DL..mkv")
        val rowdy = norm("[@RowdyStudios] Aakasamlo Oka Tara (2026) 1080p NF Web-DL x264 DDP 5.1 (Hindi + Telugu) (ESubs) ~ EFX.mkv")
        assertNotNull(aot); assertNotNull(plain); assertNotNull(dotted); assertNotNull(rowdy)
        // The abbreviation "AOT" is dropped → identical to the full spelling.
        assertEquals(plain, aot)
        // The dotted spelling keeps its own word split ("aakasam lo oka tara") —
        // the grouping-level CONCAT rule unifies it with "aakasamlo oka tara".
        // RowdyStudios: brackets/@handle/codec/channel/esubs stripped; the leftover
        // "efx" is absorbed by the SUBSET rule. All proven by the folder below.
        val grouped = MediaGrouping.group(
            listOf(
                video("[4K] AOT Aakasamlo Oka Tara (2026) Malayalam 540p NF WEB.mkv"),
                video("[4K] Aakasamlo Oka Tara (2026) Malayalam HQ HDRip 720p -.mkv"),
                video("[4K] Aakasam.Lo.Oka.Tara.2026.Malayalam.1080p.NF.WEB-DL..mkv"),
                video("[@RowdyStudios] Aakasamlo Oka Tara (2026) 1080p NF Web-DL x264 DDP 5.1 (Hindi + Telugu) (ESubs) ~ EFX.mkv"),
                video("[@RowdyStudios] Aakasamlo Oka Tara (2026) 720p NF Web-DL 10Bit HEVC x265 AAC 5.1 (Hindi + Telugu) (ESubs) ~ EFX.mkv"),
                video("[4K] Aakasamlo Oka Tara (2026) Malayalam HQ HDRip x264 -.mkv")
            ),
            object : MediaGrouping.Inputs<Video> {
                override fun nameOf(item: Video) = item.fileName
                override fun captionOf(item: Video): String? = null
                override fun infoTextOf(item: Video): String? = null
                override fun infoUrlOf(item: Video): String? = null
                override fun uploadDateOf(item: Video) = 0
                override fun sizeOf(item: Video) = 1_000L
                override fun hasThumbnail(item: Video) = false
            }
        )
        val folders = grouped.filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
            .filter { it.kind == MediaGrouping.FolderKind.MOVIE }
        // ONE movie folder with all six files — not five files + a lonely 540p.
        assertEquals("expected ONE super-folder, got: ${folders.map { it.displayTitle }}", 1, folders.size)
        assertEquals(6, folders.first().items.size)
    }

    // ── Parivarik ManuRanjan (2026) — underscores + [MS] brackets ──────────────

    @Test
    fun `underscore and bracket spellings of parivarik group together`() {
        val underscore = norm("Parivarik_ManuRanjan_2026_720p_HEVC_Hindi_DS4K_WEB_DL_2_0_ESub_x265.mkv")
        val bracket = norm("[MS] Parivarik ManuRanjan (2026) Hindi HDRip 720p (DD.mkv")
        assertNotNull(underscore); assertNotNull(bracket)
        // [MS] stripped, (DD unclosed group stripped, _separators_ normalized.
        assertEquals("parivarik manuranjan", underscore)
        assertEquals("parivarik manuranjan", bracket)
    }

    // ── A Cure for Wellness (2016) — the 20-variant super-folder case ──────────

    @Test
    fun `cure for wellness variants share one identity or subset-merge`() {
        val names = listOf(
            "A Cure for Wellness (2016) 720p 10bit BluRay x265 HEVC [Org NF Hindi AAC 5.1 - 192Kbps + English AAC 5.1] ESubs - [ARRoW]PSA.mkv",
            "A Cure for Wellness (2016) 480p 10bit BluRay x265 HEVC [Org NF Hindi AAC 5.1 - 192Kbps + English AAC 5.1] ESubs - [ARRoW]PSA.mkv",
            "A.Cure.For.Wellness.2016.Hindi.English.720p.BluRay.mkv",
            "A.Cure.For.Wellness.2016.Hindi.English.1080p.BluRay.mkv",
            "A Cure for Wellness (2016) 1080p 10bit BluRay x265 HEVC [Org NF Hindi DDP5.1 - 640Kbps + English AAC 7.1] ESubs - [ARRoW]PSA.mkv",
            "A.Cure.for.Wellness.2016.1080p.NF.WEB-DL.DDP5.1.AV1-Saon.mkv",
            "A.Cure.For.Wellness.2016.720p.BluRay.x264-@lubokvideo.mkv",
            "A.Cure.For.Wellness.2016.720p.BluRay.x264-[YTS.AG].mkv.mkv",
            "A_Cure_For_Wellness_2016_Dual_Audio_Hindi_BD_RIP_480p_450MB_ESub.mkv",
            "A Cure For Wellness (2016) 720p BluRay @MMXE.mkv",
            "@RickyChannel A.Cure.For.Wellness.2016.720p.BluRay.x264.mp4",
            "A.Cure.For.Wellness.2016.720p.BluRay.[@MoviesHDChannel].mp4",
            "A.Cure.For.Wellness.2016.[@Intermedia™]720p.BluRay[YTS.AG].mp4",
            "@I_M_D_B_A_Cure_for_Wellness_2016.mkv",
            "A Cure for Wellness (2016) 720p BluRay [@PopcornTime9].mkv"
        )
        val canonical = norm(names[0])
        assertEquals("cure for wellness", canonical)
        // Every parse must either equal the identity or subset-merge with it —
        // proven by grouping them all into ONE movie folder.
        val grouped = MediaGrouping.group(
            names.map { video(it) },
            object : MediaGrouping.Inputs<Video> {
                override fun nameOf(item: Video) = item.fileName
                override fun captionOf(item: Video): String? = null
                override fun infoTextOf(item: Video): String? = null
                override fun infoUrlOf(item: Video): String? = null
                override fun uploadDateOf(item: Video) = 0
                override fun sizeOf(item: Video) = 1_000L
                override fun hasThumbnail(item: Video) = false
            }
        )
        val folders = grouped.filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
            .filter { it.kind == MediaGrouping.FolderKind.MOVIE }
        assertEquals("expected ONE super-folder, got ${folders.map { it.displayTitle }}", 1, folders.size)
        assertEquals(names.size, folders.first().items.size)
    }

    // ── Guards: real sequels must NOT merge ────────────────────────────────────

    @Test
    fun `pushpa and pushpa 2 stay separate when years differ`() {
        val p1 = norm("Pushpa 2021 1080p Hindi.mkv")
        val p2 = norm("Pushpa 2 2024 1080p Hindi.mkv")
        assertNotNull(p1); assertNotNull(p2)
        // Different titles AND years — the subset guard (≥2 words) keeps "pushpa"
        // from absorbing "pushpa 2".
        org.junit.Assert.assertNotEquals(p1, p2)
    }

    @Test
    fun `vid S1E1 with uncle caption parses series identity from caption`() {
        // The user's case: the title lives in the CAPTION, the filename is "vid S1E1".
        val meta = MediaParse.parse("vid S1E1.mkv", caption = "Uncle From Another World Episode 1")
        assertNotNull(meta)
        org.junit.Assert.assertTrue(meta!!.normTitle.contains("uncle"))
        assertEquals(1, meta.season)
        assertEquals(1, meta.episode)
    }
}
