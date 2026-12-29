package top.yogiczy.mytv.tv.sync.repositories

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import top.yogiczy.mytv.core.data.utils.Globals
import top.yogiczy.mytv.tv.sync.CloudSyncData
import java.io.File

class LocalFileSyncRepositoryTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Before
    fun setUp() {
        Globals.fileDir = temp.newFolder("files")
    }

    @Test
    fun blankPathUsesPublicDownloadDefault() {
        val repo = LocalFileSyncRepository("")
        assertEquals(LocalFileSyncRepository.DEFAULT_PATH, repo.file.absolutePath)
        assertEquals("/sdcard/Download/mytv-cloud-configs.json", LocalFileSyncRepository.DEFAULT_PATH)
    }

    @Test
    fun directoryPathAppendsDefaultFileNameAndCreatesDirs() = runBlocking {
        val dir = File(temp.root, "backup/cloud").absolutePath
        val repo = LocalFileSyncRepository(dir)
        assertEquals(File(dir, "all_configs.json").absolutePath, repo.file.absolutePath)

        val data = CloudSyncData(version = "1.0.1", syncAt = 456L, syncFrom = "tv")
        assertTrue(repo.push(data))
        assertTrue(repo.file.isFile)
        assertEquals(data, repo.pull())
    }

    @Test
    fun missingFilePullReturnsEmptyInsteadOfThrowing() = runBlocking {
        val repo = LocalFileSyncRepository(File(temp.root, "missing/not-there.json").absolutePath)
        assertEquals(CloudSyncData.EMPTY, repo.pull())
    }
}
