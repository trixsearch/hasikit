package com.trixsearch.hasikit.util

import com.trixsearch.hasikit.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * v1.1.17 — the user's exact spec:
 *  Folder "Pushpa2020" contains
 *      Pushpa2020 hin 1080p.srt, Pushpa2020 hin 1080p.mkv, Pushpa2020 tam 1080p.mkv,
 *      Pushpa2020 tel 1080p.mkv, 2020 Pushpa tamil-tel 720p.mkv
 *  → the .srt matches the hin file by exact base name AND the tamil-tel file by
 *    runtime (same movie length), so its download carries the subtitle too.
 */
class SubtitleMatcherTest {

    private fun video(id: String, fileName: String, durationMs: Long = 0L) = Video(
        id = id, title = fileName, thumbnail = null, videoUrl = "",
        telegramFileId = "1", duration = durationMs, size = 1_000L, fileName = fileName
    )

    private val runtime = 2L * 60 * 60 * 1000 + 36L * 60 * 1000 // 2h36m

    @Test
    fun `exact base name match attaches the subtitle`() {
        val videos = listOf(video("a", "Pushpa2020 hin 1080p.mkv", runtime))
        val srt = SubtitleMatcher.Subtitle("Pushpa2020 hin 1080p.srt", "77")
        val out = SubtitleMatcher.attach(videos, listOf(srt))
        assertEquals("77", out[0].subtitleFileId)
        assertEquals("Pushpa2020 hin 1080p.srt", out[0].subtitleFileName)
    }

    @Test
    fun `duration twin gets the subtitle of the exactly matched variant`() {
        val videos = listOf(
            video("hin", "Pushpa2020 hin 1080p.mkv", runtime),
            video("tam", "Pushpa2020 tam 1080p.mkv", runtime),
            video("tel", "Pushpa2020 tel 1080p.mkv", runtime),
            video("tamil-tel", "2020 Pushpa tamil-tel 720p.mkv", runtime - 3_000L) // same movie, 3s shorter
        )
        val srt = SubtitleMatcher.Subtitle("Pushpa2020 hin 1080p.srt", "77")
        val out = SubtitleMatcher.attach(videos, listOf(srt))
        out.forEach {
            assertEquals("77", it.subtitleFileId)
        }
    }

    @Test
    fun `different runtime does not get the subtitle`() {
        val videos = listOf(
            video("movie", "Pushpa2020 hin 1080p.mkv", runtime),
            video("other", "Some Other Movie 2021.mkv", runtime / 2) // 1h18m — not a twin
        )
        val srt = SubtitleMatcher.Subtitle("Pushpa2020 hin 1080p.srt", "77")
        val out = SubtitleMatcher.attach(videos, listOf(srt))
        assertEquals("77", out[0].subtitleFileId)
        assertEquals("", out[1].subtitleFileId)
    }

    @Test
    fun `no subtitles passes videos through unchanged`() {
        val videos = listOf(video("a", "Pushpa2020 hin 1080p.mkv", runtime))
        val out = SubtitleMatcher.attach(videos, emptyList())
        assertEquals(videos, out)
    }

    @Test
    fun `base name normalization ignores case, underscores and separators`() {
        assertEquals(
            SubtitleMatcher.baseName("Pushpa_2020 HIN 1080p.mkv"),
            SubtitleMatcher.baseName("pushpa 2020 hin   1080p.srt")
        )
    }

    @Test
    fun `subtitle without a matching video is simply unused`() {
        val videos = listOf(video("a", "Something Else.mkv", runtime))
        val srt = SubtitleMatcher.Subtitle("Pushpa2020 hin 1080p.srt", "77")
        val out = SubtitleMatcher.attach(videos, listOf(srt))
        assertEquals("", out[0].subtitleFileId)
        assertNull(out[0].subtitlePath)
    }
}
