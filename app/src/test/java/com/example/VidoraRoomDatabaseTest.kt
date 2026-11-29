package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.DownloadStatus
import com.example.data.local.VideoDownloadDao
import com.example.data.local.VideoDownloadEntity
import com.example.data.local.VidoraDatabase
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VidoraRoomDatabaseTest {

    private lateinit var database: VidoraDatabase
    private lateinit var dao: VideoDownloadDao

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, VidoraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = database.videoDownloadDao()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `insert and complete video persists title file path download date and resolution`() = runTest {
        val downloadTimestamp = 1_760_000_000_000L
        val insertedId = dao.insert(
            VideoDownloadEntity(
                title = "Documental Naturaleza",
                sourceUrl = "https://example.org/watch/1",
                downloadUrl = "https://example.org/media/nature_1080p.mp4",
                resolution = "1080p",
                totalBytes = 42_000_000L,
                status = DownloadStatus.DOWNLOADING,
                sourceDomain = "example.org",
            ),
        )

        dao.markCompleted(
            id = insertedId,
            finalSizeBytes = 42_500_000L,
            durationMs = 125_000L,
            localUri = "content://media/external/video/media/99",
            localFilePath = null,
            storagePath = "Movies/Vidora/Documental_Naturaleza_1080p.mp4",
            thumbnailPath = "/cache/thumb_1.jpg",
            completedAt = downloadTimestamp,
        )

        val stored = dao.getById(insertedId)
        assertNotNull(stored)
        assertEquals("Documental Naturaleza", stored!!.title)
        assertEquals("1080p", stored.resolution)
        assertEquals("Movies/Vidora/Documental_Naturaleza_1080p.mp4", stored.resolvedFilePath)
        assertEquals(downloadTimestamp, stored.downloadDateMillis)
        assertEquals(DownloadStatus.COMPLETED, stored.status)
    }

    @Test
    fun `filter by resolution search rename and delete work reactively`() = runTest {
        val id1080 = dao.insert(
            VideoDownloadEntity(
                title = "Entrevista Tech",
                sourceUrl = "https://example.org/1",
                downloadUrl = "https://example.org/1.mp4",
                resolution = "1080p",
                totalBytes = 10_000_000L,
                status = DownloadStatus.COMPLETED,
                storagePath = "Movies/Vidora/Entrevista_Tech_1080p.mp4",
                completedAt = 1_760_000_100_000L,
            ),
        )
        dao.insert(
            VideoDownloadEntity(
                title = "Tutorial Kotlin",
                sourceUrl = "https://example.org/2",
                downloadUrl = "https://example.org/2.mp4",
                resolution = "720p",
                totalBytes = 5_000_000L,
                status = DownloadStatus.COMPLETED,
                storagePath = "Movies/Vidora/Tutorial_Kotlin_720p.mp4",
                completedAt = 1_760_000_200_000L,
            ),
        )

        val resolutions = dao.observeDistinctCompletedResolutions().first()
        assertEquals(listOf("720p", "1080p"), resolutions)

        val only720 = dao.observeCompletedVideosByResolution("720p").first()
        assertEquals(1, only720.size)
        assertEquals("Tutorial Kotlin", only720.first().title)

        val searchMatches = dao.searchCompletedVideos("Entrevista").first()
        assertEquals(1, searchMatches.size)
        assertEquals(id1080, searchMatches.first().id)

        dao.updateTitleAndLocation(
            id = id1080,
            newTitle = "Entrevista Editada",
            newUri = null,
            newFilePath = null,
            newStoragePath = "Movies/Vidora/Entrevista_Editada_1080p.mp4",
        )
        val renamed = dao.getById(id1080)!!
        assertEquals("Entrevista Editada", renamed.title)
        assertEquals("Movies/Vidora/Entrevista_Editada_1080p.mp4", renamed.resolvedFilePath)

        dao.deleteById(id1080)
        assertNull(dao.getById(id1080))
        assertEquals(1, dao.observeCompletedCount().first())
        assertEquals(5_000_000L, dao.observeCompletedStorageBytes().first())
    }
}
