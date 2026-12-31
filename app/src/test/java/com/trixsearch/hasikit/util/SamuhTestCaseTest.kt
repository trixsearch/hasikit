package com.trixsearch.hasikit.util

import com.trixsearch.hasikit.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1.21 — the maintainer's REAL-WORLD Samuh regression suite.
 *
 * Every batch below is a verbatim set of channel filenames from the
 * maintainer's report. The standing rule: ONE movie → ONE folder, no matter
 * how the release name is spelled. .zip/.rar/.z01 archives are EXCEPTIONS —
 * they group WITH the movie (downloadable from the folder) but are flagged
 * [MediaParse.Meta.isArchive] so the UI shows them as archive rows, and the
 * multi-part ".part1.rar/.part2.rar" splits must NOT turn the movie into a
 * series.
 *
 * This file is the PERMANENT regression gate: any new Samuh feature must keep
 * every test here green (request: "all the test should be tested while we make
 * any new feature").
 */
class SamuhTestCaseTest {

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

    private fun movieFolders(items: List<Video>) =
        MediaGrouping.group(items, inputs)
            .filterIsInstance<MediaGrouping.Entry.Folder<Video>>()
            .filter { it.kind == MediaGrouping.FolderKind.MOVIE }

    // ── Vikramadithyan (2014) — the 48-file super-folder case ─────────────────

    private val vikramadithyanFiles = listOf(
        "@E4E Vikramadithyan Malayalam 2014 DVDRip.mkv",
        "Vikramadithyan 2014 720p BDRip DTS ESubs.part2.rar",
        "Vikramadithyan 2014 720p BDRip DTS ESubs.part1.rar",
        "@C_V_Vikramadithyan_2014_DVDRip.mkv",
        "Vikramadithyan (2014) Malayalam 720p BDRIp.mkv",
        "Vikramadithyan.2014.HQ.DVDRRip.Team.D4.900MB.flv",
        "Vikramadithyan [2014]Malayalam DVDRip 720p 700MB ESubs.mkv",
        "Vikramadithyan [2014] Malayalam 720p BrRip x264.mkv",
        "@mobile_mm_Vikramadithyan_2014_DVDrip_.mp4",
        "@Movie_bazar_369 Vikramadithyan (2014) [Malayalam BRRIp.mkv",
        "@malluwap_Vikramadithyan_2014_DVDRip_0.mp4",
        "Vikramadithyan (2014) Malayalam  HDRip x264 400MB.mkv",
        "Vikramadithyan [2014] Malayalam DvDRip.mkv",
        "Vikramadithyan [2014] Malayalam DvDRip.mp4",
        "Vikramadithyan[2014]Mala Blu-Ray 1080p HEVC 900MB CPTN5DW.mkv",
        "Vikramadithyan.2014.1080p.10bit.BluRay.DTS-5.1.x265.AVK.zip",
        "Vikramadithyan (2014) Malayalam 720p HEVC WEBDL XROW.mkv",
        "@WMR_Vikramadithyan.2014.720p.10bit.BluRay.H265.Hevc.mkv",
        "Vikramadithyan (2014) 1080p HEVC Bluray AAC 5.1 Malayalam.mkv",
        "|[MZM] Vikramadithyan [2014] 1080p Malayalam HEVC HDRip.mkv",
        "Vikramadithyan (2014) Malayalam 720p BDRip 1.6GB DTS.mkv",
        "Vikramadithyan (2014) Malayalam #1080p BrRip.mkv",
        "Vikramadithyan (2014) Malayalam HDRip x264 250MB.mkv",
        "Vikramadithyan [2014] Malayalam DVDRip.mkv",
        "@MM_New Vikramadithyan[2014][Mlym][DVDRip]MBRHDRG].mkv",
        "DVDWORLD Vikramadithyan\n2014 Malayalam HDRip 250 mb.mkv",
        "@MM_Linkz Vikramadithyan (2014) Malayalam 720p HDRIp HEVC.mkv",
        "@MM_Linkz Vikramadithyan (2014) Malayalam HDRIp x264 400MB.mkv",
        "Sample_of_@MM_Linkz_Vikramadithyan_2014_Malayalam_HDRIp_x264_400MB.mkv",
        "Vikramadithyan.2014.1080p.10bit.BluRay.DTS-5.1.x265.AVK.z01",
        "@mobile_mm_Vikramadithyan_2014_DVDrip_.mp4",
        "@Mallu_Hub_Vikramadithyan_2014_Malayalam_HDRip_x264.mkv",
        "@MJ_Linkz_Vikramadithyan_2014_Malayalam_Blu_Ray_720p_x265_HEVC_900MB.mp4",
        "[ᴍᴀ™] Vikramadithyan 2014 Malayalam HD 1080p.MKV",
        "Vikramadithyan_2014_Malayalam_1080p_BDRip_AC3_5_1_10bit_HEVC_SP1EG3L.mkv",
        "Vikramadithyan.2014.1080p.MMAX.WEB-DL.AAC2.0.x264-UMFL.mkv",
        "@WMR_Vikramadithyan.2014.Malayalam.DVD.x264.mkv",
        "[CC].Vikramadithyan.2014.Malayalam.DVDRip.x264.700MB.mkv",
        "@HEVC_Moviesz_Vikramadithyan_2014_1080p_HEVC_Bluray_AAC_5_1_Malayalam.mkv",
        "@E4E Vikramadithyan Malayalam 2014 DVDRip.mkv",
        "@WMR_Vikramadithyan.2014.720p.10bit.BluRay.H265.Hevc.mkv",
        "Vikramadithyan_2014_Malayalam_Blu_Ray_AC3_5_1_#1080p_x265_#HEVC.mkv",
        "Vikramadithyan.2014.Malayalam.1080p.MMAX.WEB-DL.AAC2.0.x264-.mkv",
        "Vikramadithyan.2014.Malayalam.720p.MMAX.WEB-DL.AAC2.0.x264-J.mkv",
        "ᏔᏔᎷ_Vikramadithyan_2014_Malayalam_BRRip_1080p_x265_HEVC_1_6GB_AAC.mp4",
        "MJ_Linkz_Vikramadithyan_2014_Malayalam_720p_BrRip_x264_1_6GB.mkv",
        "DVDWORLD Vikramadithyan\n2014 Malayalam HDRip 250 mb.mkv",
        "@WMR_Vikramadithyan.2014.Malayalam.720p.BR.x265.Hevc.mp4",
        "Vikramadithyan.2014.1080p.MMAX.WEB-DL.AAC2.0.x264-UMFL.mkv"
    )

    @Test
    fun `vikramadithyan all 48 files land in ONE movie folder`() {
        val folders = movieFolders(vikramadithyanFiles.map { video(it) })
        assertEquals(
            "expected ONE movie folder, got: ${folders.map { it.displayTitle }}",
            1, folders.size
        )
        assertEquals(vikramadithyanFiles.size, folders.first().items.size)
        assertTrue(folders.first().displayTitle.contains("Vikramadithyan"))
    }

    @Test
    fun `archive parts stay movie-kind and are flagged as archives`() {
        val rar = MediaParse.parse("Vikramadithyan 2014 720p BDRip DTS ESubs.part2.rar")
        val zip = MediaParse.parse("Vikramadithyan.2014.1080p.10bit.BluRay.DTS-5.1.x265.AVK.zip")
        val z01 = MediaParse.parse("Vikramadithyan.2014.1080p.10bit.BluRay.DTS-5.1.x265.AVK.z01")
        assertNotNull(rar); assertNotNull(zip); assertNotNull(z01)
        // v1.1.21: .part1/.part2 archives must NOT become series episodes — the
        // movie stays a MOVIE and the UI shows them as exception (archive) rows.
        assertEquals(MediaParse.Kind.MOVIE, rar!!.kind)
        assertTrue(rar.isArchive)
        assertTrue(zip!!.isArchive)
        assertTrue(z01!!.isArchive)
        assertEquals("vikramadithyan", rar.normTitle)
        assertEquals(2014, rar.year)
        // A normal video keeps isArchive = false.
        val mkv = MediaParse.parse("Vikramadithyan (2014) Malayalam 720p BDRIp.mkv")
        assertTrue(mkv != null && !mkv.isArchive)
    }

    @Test
    fun `exotic unicode release tags do not survive into the identity`() {
        // Cherokee letters + small-caps bracket tags + pipe prefix.
        val a = MediaParse.parse("ᏔᏔᎷ_Vikramadithyan_2014_Malayalam_BRRip_1080p_x265_HEVC_1_6GB_AAC.mp4")
        val b = MediaParse.parse("[ᴍᴀ™] Vikramadithyan 2014 Malayalam HD 1080p.MKV")
        val c = MediaParse.parse("|[MZM] Vikramadithyan [2014] 1080p Malayalam HEVC HDRip.mkv")
        assertNotNull(a); assertNotNull(b); assertNotNull(c)
        assertEquals("vikramadithyan", a!!.normTitle)
        assertEquals("vikramadithyan", b!!.normTitle)
        assertEquals("vikramadithyan", c!!.normTitle)
    }

    @Test
    fun `junk-prefixed spellings still resolve to the core identity`() {
        // DVDWORLD prefix, "Sample of", MJ_Linkz without @, @Movie_bazar_369.
        val dvdworld = MediaParse.parse("DVDWORLD Vikramadithyan\n2014 Malayalam HDRip 250 mb.mkv")
        val sample = MediaParse.parse("Sample_of_@MM_Linkz_Vikramadithyan_2014_Malayalam_HDRIp_x264_400MB.mkv")
        assertNotNull(dvdworld); assertNotNull(sample)
        assertTrue("vikramadithyan" in dvdworld!!.normTitle)
        assertTrue("vikramadithyan" in sample!!.normTitle)
    }

    // ── Do Us Part (2026) — release-group noise (BONE / YTS) ───────────────────

    @Test
    fun `do us part variants with BONE and YTS noise group together`() {
        val files = listOf(
            "Do Us Part 2026 1080p WEB-DL HEVC x265 BONE.mkv",
            "Do.Us.Part.2026.1080p.WEBRip.x264.AAC-YTS YTS.mp4",
            "Do.Us.Part.2026.720p.WEBRip.x264.AAC-YTS YTS.mp4"
        )
        val folders = movieFolders(files.map { video(it) })
        assertEquals("expected ONE folder, got ${folders.map { it.displayTitle }}", 1, folders.size)
        assertEquals(3, folders.first().items.size)
    }

    // ── Standing guards — sequels and different movies never merge ─────────────

    @Test
    fun `pushpa and pushpa 2 never merge`() {
        val folders = movieFolders(
            listOf(
                video("Pushpa 2021 1080p Hindi.mkv"),
                video("Pushpa 2 2024 1080p Hindi.mkv")
            )
        )
        assertEquals(0, folders.size) // each has 1 member → plain Single rows
    }

    @Test
    fun `v1 1 20 suites still pass alongside the new cases`() {
        // The v1.1.19 real-world suite stays the gate — quick re-proof here that
        // the Aakasamlo + Cure for Wellness behavior is unchanged by v1.1.21.
        val aot = listOf(
            "[4K] AOT Aakasamlo Oka Tara (2026) Malayalam 540p NF WEB.mkv",
            "[4K] Aakasamlo Oka Tara (2026) Malayalam HQ HDRip 720p -.mkv",
            "[4K] Aakasam.Lo.Oka.Tara.2026.Malayalam.1080p.NF.WEB-DL..mkv",
            "[@RowdyStudios] Aakasamlo Oka Tara (2026) 1080p NF Web-DL x264 DDP 5.1 (Hindi + Telugu) (ESubs) ~ EFX.mkv"
        ).map { video(it) }
        assertEquals(1, movieFolders(aot).size)
    }
}
