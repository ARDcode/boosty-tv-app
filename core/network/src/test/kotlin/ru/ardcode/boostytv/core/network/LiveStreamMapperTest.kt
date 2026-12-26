package ru.ardcode.boostytv.core.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.ardcode.boostytv.core.model.VideoSource
import ru.ardcode.boostytv.core.network.di.NetworkModule
import ru.ardcode.boostytv.core.network.dto.LiveStreamDto
import ru.ardcode.boostytv.core.network.mapper.toDomain

class LiveStreamMapperTest {
    private fun stream(json: String) = NetworkModule.provideJson().decodeFromString<LiveStreamDto>(json).toDomain("author")

    /** Shape of a real answer from 2026-12-26 for a broadcast the viewer has not paid for. */
    @Test fun `an announced broadcast without access is described but not playable`() {
        val stream = stream("""{"title":" Смотрим фильм ","isOnline":false,"hasAccess":false,"data":[],"publishTime":1798311000,
            "count":{"viewers":121,"likes":17},"price":0,"wsStreamChannel":"${'$'}stream:1","isDeleted":false,
            "teaser":[{"type":"image","url":"https://images.boosty.to/image/a","width":2048,"height":1152}]}""")
        assertEquals("Смотрим фильм", stream.title)
        assertEquals(121, stream.viewers)
        assertEquals("https://images.boosty.to/image/a", stream.thumbnailUrl)
        assertFalse(stream.isOnline)
        assertFalse(stream.hasAccess)
        assertNull(stream.startedAt)
        assertTrue(stream.sources.isEmpty())
    }

    @Test fun `links are ordered from the live edge and unknown kinds are left out`() {
        val stream = stream("""{"title":"","isOnline":true,"hasAccess":true,"startTime":"1798311000","count":{"viewers":"7"},
            "data":[{"type":"ok_video","preview":"https://x/p.jpg","playerUrls":[
                {"type":"live_playback_hls","url":"https://x/back.m3u8"},{"type":"live_rtmp","url":"rtmp://x/1"},
                {"type":"dash_live","url":"https://x/d.mpd"},{"type":"LIVE_HLS","url":"https://x/live.m3u8"},
                {"type":"hls","url":""}]}]}""")
        assertEquals(listOf("https://x/live.m3u8", "https://x/d.mpd", "https://x/back.m3u8"), stream.sources.map { it.url })
        assertEquals(listOf(VideoSource.Kind.Hls, VideoSource.Kind.Dash, VideoSource.Kind.Hls), stream.sources.map { it.kind })
        assertEquals(1798311000L, stream.startedAt)
        assertEquals(7, stream.viewers)
        assertEquals("https://x/p.jpg", stream.thumbnailUrl)
    }
}
