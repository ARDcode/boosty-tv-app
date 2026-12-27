package ru.ardcode.boostytv.feature.update

import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class UpdateViewModelTest {
    private val update = AppUpdate("0.8", "https://x/a.apk", 10, null, emptyList())
    private val releases = mockk<GitHubReleases> {
        coEvery { newerThan("0.7") } returns update
        coEvery { download(any(), any(), any()) } returns Unit
    }
    private val installer = mockk<ApkInstaller> { every { isAllowed } returns true }
    private val app = mockk<InstalledApp>(relaxUnitFun = true) {
        every { version } returns "0.7"
        every { canBeUpdated } returns true
        every { updateFile } returns File("missing/update.apk")
        every { isPostponed(any(), any()) } returns false
    }
    private var clock = 1_000L
    private val model by lazy { UpdateViewModel(releases, installer, app) { clock } }
    private val state get() = model.state.value
    private val problem get() = (state as UpdateUiState.Offer).problem

    @Before fun setup() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    @Test fun `a newer version is offered, and putting it off lasts a day`() {
        model.check()
        assertEquals("0.8", (state as UpdateUiState.Offer).update.version)
        model.postpone()
        assertEquals(UpdateUiState.None, state)
        verify { app.postpone("0.8", 1_000L + 24 * 60 * 60_000L) }
    }

    @Test fun `nothing is shown for a postponed version, without network or in a debug build`() {
        every { app.isPostponed("0.8", any()) } returns true
        model.check()
        assertEquals(UpdateUiState.None, state)

        coEvery { releases.newerThan(any()) } throws IOException()
        clock += 24 * 60 * 60_000L
        model.check()
        assertEquals(UpdateUiState.None, state)

        every { app.canBeUpdated } returns false
        model.check()
        coVerify(exactly = 2) { releases.newerThan(any()) }
    }

    @Test fun `returning to the app does not ask GitHub every time, but retries after a failure`() {
        coEvery { releases.newerThan(any()) } throws IOException()
        model.check()
        coEvery { releases.newerThan(any()) } returns null
        repeat(3) { model.check() }
        coVerify(exactly = 2) { releases.newerThan(any()) }
        clock += 12 * 60 * 60_000L
        model.check()
        coVerify(exactly = 3) { releases.newerThan(any()) }
    }

    @Test fun `declining the system's window returns to the offer without an error`() {
        coEvery { installer.install(any()) } returns InstallResult.Cancelled
        model.check()
        model.install()
        assertNull(problem)
    }

    @Test fun `failures are explained and can be retried`() {
        model.check()
        coEvery { installer.install(any()) } returns InstallResult.Incompatible
        model.install()
        assertTrue("Удалите" in problem!!)
        coEvery { releases.download(any(), any(), any()) } throws DamagedUpdateException()
        model.install()
        assertNotNull(problem)
        coEvery { releases.download(any(), any(), any()) } throws IOException()
        model.install()
        assertTrue("интернет" in problem!!)
    }

    @Test fun `cancelling a download returns to the offer, and late progress does not undo that`() {
        var report: (Float) -> Unit = {}
        coEvery { releases.download(any(), any(), any()) } coAnswers { report = thirdArg(); awaitCancellation() }
        model.check()
        model.install()
        report(0.4f)
        assertEquals(0.4f, (state as UpdateUiState.Downloading).progress)
        model.cancel()
        report(0.5f)
        assertNull(problem)
        coVerify(exactly = 0) { installer.install(any()) }
    }

    @Test fun `waiting for the system's window can be given up`() {
        coEvery { installer.install(any()) } coAnswers { awaitCancellation() }
        model.check()
        model.install()
        assertTrue(state is UpdateUiState.Confirming)
        model.cancel()
        assertNull(problem)
    }
}
