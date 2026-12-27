package ru.ardcode.boostytv.feature.update

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException
import javax.inject.Inject

@Immutable
sealed interface UpdateUiState {
    data object None : UpdateUiState

    data class Offer(
        val update: AppUpdate,
        val installedVersion: String,
        /** The system will first ask to allow installing apps from this one. */
        val needsPermission: Boolean,
        val problem: String? = null,
    ) : UpdateUiState

    data class Downloading(val update: AppUpdate, val progress: Float) : UpdateUiState

    /** The system's own window is in front. */
    data class Confirming(val update: AppUpdate) : UpdateUiState
}

@HiltViewModel
class UpdateViewModel internal constructor(
    private val releases: GitHubReleases,
    private val installer: ApkInstaller,
    private val app: InstalledApp,
    private val now: () -> Long,
) : ViewModel() {
    @Inject constructor(installer: ApkInstaller, app: InstalledApp) :
        this(GitHubReleases(), installer, app, System::currentTimeMillis)

    private val _state = MutableStateFlow<UpdateUiState>(UpdateUiState.None)
    val state: StateFlow<UpdateUiState> = _state.asStateFlow()

    private var checkedAt = 0L
    private var job: Job? = null

    /** Called whenever the app comes to the front; asks GitHub at launch and twice a day after that. */
    fun check() {
        if (!app.canBeUpdated || _state.value != UpdateUiState.None || job?.isActive == true) return
        if (checkedAt > 0 && now() - checkedAt < CHECK_EVERY_MS) return
        job = viewModelScope.launch {
            try {
                val update = releases.newerThan(app.version)
                checkedAt = now()
                if (update == null) app.updateFile.delete()
                else if (!app.isPostponed(update.version, now())) _state.value = offer(update)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // No network or no answer: the viewer came to watch, not to update.
            }
        }
    }

    fun install() {
        val update = (_state.value as? UpdateUiState.Offer)?.update ?: return
        val previous = job
        _state.value = UpdateUiState.Downloading(update, 0f)
        job = viewModelScope.launch {
            // A download cancelled a moment ago still has to clean up the same file.
            previous?.cancelAndJoin()
            val problem = try {
                releases.download(update, app.updateFile) { progress ->
                    // From another thread, possibly just after the viewer pressed "cancel".
                    _state.update { if (it is UpdateUiState.Downloading) it.copy(progress = progress) else it }
                }
                _state.value = UpdateUiState.Confirming(update)
                installer.install(app.updateFile).problem()
            } catch (e: CancellationException) {
                throw e
            } catch (_: DamagedUpdateException) {
                "Файл загрузился с ошибкой. Попробуйте ещё раз."
            } catch (_: IOException) {
                "Не удалось загрузить обновление. Проверьте интернет и свободное место."
            }
            ensureActive()
            _state.value = offer(update, problem)
        }
    }

    /** Stops the download, or stops waiting for the system's window. */
    fun cancel() {
        val update = when (val current = _state.value) {
            is UpdateUiState.Downloading -> current.update
            is UpdateUiState.Confirming -> current.update
            else -> return
        }
        job?.cancel()
        _state.value = offer(update)
    }

    /** The window comes back tomorrow, or as soon as there is a still newer version. */
    fun postpone() {
        val offer = _state.value as? UpdateUiState.Offer ?: return
        app.postpone(offer.update.version, now() + POSTPONE_MS)
        _state.value = UpdateUiState.None
    }

    private fun offer(update: AppUpdate, problem: String? = null) =
        UpdateUiState.Offer(update, app.version, needsPermission = !installer.isAllowed, problem = problem)

    private fun InstallResult.problem(): String? = when (this) {
        InstallResult.Installed, InstallResult.Cancelled -> null
        InstallResult.NotAllowed -> "Телевизор не разрешает установку. Разрешите Boosty TV устанавливать приложения в настройках."
        InstallResult.NoSpace -> "Не хватает свободного места."
        InstallResult.Incompatible -> "Эта версия не ставится поверх установленной. Удалите Boosty TV и установите её с GitHub заново."
        InstallResult.Failed -> "Телевизор не смог установить обновление. Попробуйте ещё раз."
    }

    private companion object {
        const val CHECK_EVERY_MS = 12 * 60 * 60_000L
        const val POSTPONE_MS = 24 * 60 * 60_000L
    }
}
