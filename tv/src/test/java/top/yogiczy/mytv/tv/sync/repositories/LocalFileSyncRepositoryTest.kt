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
    fun blankPathFallsBackToAppPrivateDir() = runBlocking {
        val repo = LocalFileSyncRepository("")
        assertEquals(
            File(Globals.fileDir, "cloud-sync/all_configs.json").absolutePath,
            repo.file.absolutePath,
        )

        val data = CloudSyncData(version = "1.0.0", syncAt = 123L, syncFrom = "tv")
        assertTrue(repo.push(data))
        assertTrue(repo.file.isFile)
        assertEquals(data, repo.pull())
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
        val repo = LocalFileSyncRepository("")
        assertEquals(CloudSyncData.EMPTY, repo.pull())
    }
}
