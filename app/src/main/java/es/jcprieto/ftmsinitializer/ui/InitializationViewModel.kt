package es.jcprieto.ftmsinitializer.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import es.jcprieto.ftmsinitializer.ble.Bike
import es.jcprieto.ftmsinitializer.ble.BleAvailability
import es.jcprieto.ftmsinitializer.ble.BleScanner
import es.jcprieto.ftmsinitializer.ble.ScanEntry
import es.jcprieto.ftmsinitializer.ble.ScanException
import es.jcprieto.ftmsinitializer.data.DiagnosticLog
import es.jcprieto.ftmsinitializer.data.PreferencesRepository
import es.jcprieto.ftmsinitializer.data.UserPreferences
import es.jcprieto.ftmsinitializer.domain.Failure
import es.jcprieto.ftmsinitializer.domain.InitializationState
import es.jcprieto.ftmsinitializer.domain.InitializeBikeUseCase
import es.jcprieto.ftmsinitializer.domain.Stage
import es.jcprieto.ftmsinitializer.domain.ValidationAction
import es.jcprieto.ftmsinitializer.domain.ValidationProfile
import es.jcprieto.ftmsinitializer.launcher.LaunchResult
import es.jcprieto.ftmsinitializer.launcher.TargetApp
import es.jcprieto.ftmsinitializer.launcher.TargetAppLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

private const val SCAN_MILLIS = 10_000L

enum class Screen { Main, Scan, Settings }
enum class Notice { PreferencesFailed, ExportSaved, ExportFailed }

data class UiState(
    val screen: Screen = Screen.Main,
    val availability: BleAvailability = BleAvailability.NoHardware,
    val preferences: UserPreferences = UserPreferences(),
    val preferencesLoaded: Boolean = false,
    val saving: Boolean = false,
    val targetAvailable: Boolean = false,
    val busy: Boolean = false,
    val scanning: Boolean = false,
    val scanCompleted: Boolean = false,
    val scanFailure: Int? = null,
    val devices: List<ScanEntry> = emptyList(),
    val session: InitializationState = InitializationState(),
    val launchPending: Boolean = false,
    val launchResult: LaunchResult? = null,
    val notice: Notice? = null,
)

class InitializationViewModel(application: Application) : AndroidViewModel(application) {
    private val scanner = BleScanner(application)
    private val preferences = PreferencesRepository(application)
    private val log = DiagnosticLog()
    private val initializeBike = InitializeBikeUseCase(SystemClock::elapsedRealtime, log)
    private val mutableState = MutableStateFlow(UiState(availability = scanner.availability()))
    val state = mutableState.asStateFlow()
    val permissions get() = scanner.permissions

    private var scanJob: Job? = null
    private var sessionJob: Job? = null
    private var validation: Channel<ValidationAction>? = null
    private var justSelected: String? = null

    init {
        viewModelScope.launch {
            preferences.preferences.retryWhen { cause, _ ->
                if (cause !is IOException) return@retryWhen false
                mutableState.update { it.copy(notice = Notice.PreferencesFailed) }
                delay(1_000)
                true
            }.collect { value ->
                mutableState.update {
                    it.copy(preferences = value, preferencesLoaded = true,
                        targetAvailable = TargetAppLauncher.isAvailable(getApplication(), value.target))
                }
            }
        }
    }

    fun refreshAvailability() {
        val availability = scanner.availability()
        mutableState.update { current ->
            current.copy(availability = availability,
                targetAvailable = TargetAppLauncher.isAvailable(getApplication(), current.preferences.target))
        }
    }

    fun navigate(screen: Screen) {
        if (state.value.busy) return
        if (screen != Screen.Scan) scanJob?.cancel()
        mutableState.update { it.copy(screen = screen) }
    }

    fun scan(broad: Boolean) {
        refreshAvailability()
        if (state.value.availability != BleAvailability.Ready || state.value.busy || state.value.saving) return
        val previous = scanJob
        scanJob = viewModelScope.launch {
            previous?.cancelAndJoin()
            mutableState.update {
                it.copy(scanning = true, scanCompleted = false, scanFailure = null, devices = emptyList())
            }
            val seen = linkedMapOf<String, ScanEntry>()
            try {
                log.add(if (broad) "Broad scan" else "Scan for FTMS")
                withTimeoutOrNull(SCAN_MILLIS) {
                    scanner.scan(broad).collect { result ->
                        val previousEntry = seen[result.bike.address]
                        val entry = result.copy(
                            bike = result.bike.copy(name = result.bike.name ?: previousEntry?.bike?.name),
                            advertisesFtms = result.advertisesFtms || previousEntry?.advertisesFtms == true,
                        )
                        seen[result.bike.address] = entry
                        mutableState.update {
                            it.copy(devices = seen.values.sortedByDescending(ScanEntry::advertisesFtms))
                        }
                    }
                }
                mutableState.update { it.copy(scanCompleted = true) }
                log.add("Scan completed; results=${seen.size}")
            } catch (error: CancellationException) {
                // CancellationException also extends IllegalStateException.
                throw error
            } catch (error: ScanException) {
                scanFailed(error.code)
            } catch (_: SecurityException) {
                scanFailed()
            } catch (_: IllegalStateException) {
                scanFailed()
            } finally {
                mutableState.update { it.copy(scanning = false) }
            }
        }
    }

    private fun scanFailed(code: Int = -1) {
        log.add("Scan failed status=$code")
        refreshAvailability()
        mutableState.update { it.copy(scanFailure = code) }
    }

    fun stopScan() {
        scanJob?.cancel()
    }

    fun selectBike(bike: Bike) {
        scanJob?.cancel()
        save {
            preferences.remember(bike)
            justSelected = bike.address
            mutableState.update { it.copy(screen = Screen.Main, session = InitializationState(), launchResult = null) }
        }
    }

    fun forgetBike() = save {
        preferences.remember(null)
        justSelected = null
        mutableState.update { it.copy(session = InitializationState(), launchResult = null) }
    }

    fun setTarget(target: TargetApp) = save {
        preferences.setTarget(target)
        mutableState.update { it.copy(session = InitializationState(), launchResult = null) }
    }
    fun setAutoOpen(enabled: Boolean) = save { preferences.setAutoOpen(enabled) }
    fun setDiagnostics(enabled: Boolean) = save { preferences.setDiagnostics(enabled) }

    private fun save(change: suspend () -> Unit) {
        if (state.value.saving || state.value.busy) return
        mutableState.update { it.copy(saving = true, notice = null) }
        viewModelScope.launch {
            try {
                change()
            } catch (_: IOException) {
                mutableState.update { it.copy(notice = Notice.PreferencesFailed) }
            } finally {
                mutableState.update { it.copy(saving = false) }
            }
        }
    }

    fun initialize(openAfterwards: Boolean) {
        refreshAvailability()
        val current = state.value
        val bike = current.preferences.bike ?: return
        if (current.busy || current.saving || current.availability != BleAvailability.Ready) return
        val target = current.preferences.target
        val profile = if (target == TargetApp.MyWhoosh) ValidationProfile.CyclingPower else ValidationProfile.Generic
        val actions = Channel<ValidationAction>(capacity = 1)
        validation = actions
        mutableState.update {
            it.copy(busy = true, session = InitializationState(Stage.FindingBike),
                launchPending = false, launchResult = null)
        }
        sessionJob = viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                scanJob?.cancelAndJoin()
                val isFreshSelection = justSelected == bike.address
                justSelected = null
                if (!isFreshSelection) {
                    log.add("Look for the remembered address")
                    val found = withTimeoutOrNull(SCAN_MILLIS) {
                        scanner.scan(broad = false, address = bike.address)
                            .firstOrNull { it.bike.address == bike.address }
                    }
                    if (found == null) {
                        fail(Failure.NotFound)
                        return@launch
                    }
                }
                val transport = scanner.transport(bike.address)
                if (transport == null) {
                    fail(Failure.BluetoothUnavailable)
                    return@launch
                }
                val result = initializeBike.run(transport, profile, actions) { next ->
                    mutableState.update { it.copy(session = next) }
                }
                mutableState.update {
                    it.copy(launchPending = openAfterwards && result.canAutoLaunch && target == TargetApp.MyWhoosh,
                        session = if (result.stage == Stage.ReadyToLaunch) result.copy(stage = Stage.Completed) else result)
                }
            } catch (_: CancellationException) {
                log.add("Cancelled")
                mutableState.update {
                    it.copy(session = it.session.copy(stage = Stage.Cancelled, telemetry = null, awaitingDecision = false),
                        launchPending = false)
                }
            } catch (_: SecurityException) {
                fail(Failure.Permission)
            } catch (error: ScanException) {
                fail(Failure.StartOperation, error.code)
            } catch (_: IllegalStateException) {
                fail(Failure.BluetoothUnavailable)
            } catch (_: IllegalArgumentException) {
                fail(Failure.NotFound)
            } finally {
                actions.cancel()
                validation = null
                mutableState.update { it.copy(busy = false) }
                refreshAvailability()
            }
        }.also(Job::start)
    }

    private fun fail(failure: Failure, status: Int? = null) {
        log.add("Error ${state.value.session.stage}: $failure status=$status")
        mutableState.update {
            it.copy(session = it.session.copy(stage = Stage.Error, failure = failure,
                failedStage = it.session.stage, status = status), launchPending = false)
        }
    }

    fun validate(action: ValidationAction) {
        val session = state.value.session
        if (session.awaitingDecision) validation?.trySend(action)
    }

    fun cancelSession() {
        sessionJob?.cancel()
        mutableState.update { it.copy(launchPending = false) }
    }

    fun leaveFlow() {
        stopScan()
        cancelSession()
        justSelected = null
    }

    fun takeAutoLaunch(): TargetApp? {
        val current = state.value
        if (!current.launchPending || current.busy) return null
        mutableState.update { it.copy(launchPending = false) }
        return current.preferences.target
    }

    fun launchResult(result: LaunchResult) {
        if (result != LaunchResult.Opened) log.add("Target launch: $result")
        mutableState.update { it.copy(launchResult = result) }
    }

    fun exportLog(uri: Uri) {
        val contents = log.snapshot()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    val stream = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                        ?: throw IOException()
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(contents) }
                    Notice.ExportSaved
                } catch (_: IOException) {
                    Notice.ExportFailed
                } catch (_: SecurityException) {
                    Notice.ExportFailed
                }
            }
            mutableState.update { it.copy(notice = result) }
        }
    }
}
