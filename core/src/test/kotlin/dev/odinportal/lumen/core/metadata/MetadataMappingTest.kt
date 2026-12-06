package dev.odinportal.lumen.core.metadata

import android.net.Uri
import dev.odinportal.lumen.core.db.MetadataEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MetadataMappingTest {
    @Test
    fun steamAndYouTubeTrailersSurviveTheDatabaseRoundTrip() {
        val metadata = GameMetadata(
            gameId = "android:a",
            trailers = listOf(
                Trailer("Launch", "file:///p.webp", "https://cdn/x.mpd", "https://cdn/x.m3u8", "https://cdn/x.mp4"),
                Trailer("Genshin Impact - Official Launch Trailer", null, null, null, null, youtubeId = "HLUY1nICQRY"),
            ),
            source = MetadataProviders.IGDB,
            fetchedAtMillis = 9,
        )

        val row = MetadataMapping.toEntity(metadata, artBytes = 1, trailerCheckedAt = 7)
        val back = MetadataMapping.toMetadata(row)

        assertEquals(metadata.trailers, back.trailers)
        assertEquals(7L, row.trailerCheckedAt)
        assertEquals(null, back.trailers.first().youtubeId)
        assertEquals(listOf(Trailer("Old", null, "https://cdn/o.mpd", null, null)), MetadataMapping.decodeTrailers("""[{"title":"Old","dash":"https://cdn/o.mpd"}]"""))
    }

    @Test
    fun artWithEveryFilePresentIsNotMissing() {
        val dir = Files.createTempDirectory("art").toFile()
        try {
            val row = artRow(dir)
            assertEquals(6, MetadataMapping.artFiles(row).size)
            assertFalse(MetadataMapping.hasMissingArt(row))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun aMissingFileOrFolderIsMissingArt() {
        val dir = Files.createTempDirectory("art").toFile()
        try {
            val row = artRow(dir)
            File(dir, "shot_0.webp").delete()
            assertTrue("one lost screenshot", MetadataMapping.hasMissingArt(row))
            dir.deleteRecursively()
            assertTrue("the whole folder gone", MetadataMapping.hasMissingArt(row))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun onlyLocalFilesAreChecked() {
        val row = MetadataMapping.toEntity(
            GameMetadata(gameId = "android:a", coverUri = "content://provider/cover", logoUri = "android.resource://p/1", fetchedAtMillis = 9),
            artBytes = 0,
        )
        assertTrue(MetadataMapping.artFiles(row).isEmpty())
        assertFalse(MetadataMapping.hasMissingArt(row))
    }

    @Test
    fun forgottenArtKeepsTheDetailsAndIsDueAgain() {
        val dir = Files.createTempDirectory("art").toFile()
        try {
            val row = artRow(dir).copy(developer = "ATLUS", dominantColor = 1, heroBrightness = 0.5f)
            val cleared = MetadataMapping.withoutArt(row)

            assertTrue(MetadataMapping.artFiles(cleared).isEmpty())
            assertEquals("ATLUS", cleared.developer)
            assertEquals(listOf("Launch"), MetadataMapping.decodeTrailers(cleared.trailersJson).map { it.title })
            assertEquals(null, cleared.dominantColor)
            assertEquals(0L, cleared.artBytes)
            assertEquals(IngestPolicy.ART_PENDING_FETCHED_AT, cleared.fetchedAtMillis)
            assertTrue(IngestPolicy.isDue(cleared, now = 10, artWanted = true))
        } finally {
            dir.deleteRecursively()
        }
    }

    /** A row whose cover, hero, logo, screenshot thumb and full and trailer poster exist in [dir]. */
    private fun artRow(dir: File): MetadataEntity {
        fun file(name: String): File = File(dir, name).apply { writeBytes(byteArrayOf(1)) }
        fun uri(name: String): String = Uri.fromFile(file(name)).toString()
        val metadata = GameMetadata(
            gameId = "gamenative:STEAM:1",
            coverUri = uri("cover.webp"),
            heroUri = uri("hero.webp"),
            logoUri = uri("logo.webp"),
            screenshotUris = listOf(uri("shot_0.webp")),
            screenshotFullUris = listOf(uri("shot_0_full.webp")),
            trailers = listOf(Trailer("Launch", uri("trailer_0.webp"), "https://cdn/x.mpd", null, null)),
            source = MetadataProviders.STEAM,
            fetchedAtMillis = 9,
        )
        return MetadataMapping.toEntity(metadata, artBytes = 6)
    }
}
