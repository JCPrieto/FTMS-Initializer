package es.jcprieto.ftmsinitializer.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import es.jcprieto.ftmsinitializer.R
import es.jcprieto.ftmsinitializer.ble.BleAvailability
import es.jcprieto.ftmsinitializer.domain.Failure
import es.jcprieto.ftmsinitializer.domain.InitializationState
import es.jcprieto.ftmsinitializer.domain.Stage
import es.jcprieto.ftmsinitializer.domain.ValidationAction
import es.jcprieto.ftmsinitializer.launcher.LaunchResult
import es.jcprieto.ftmsinitializer.launcher.TargetApp
import java.text.NumberFormat

@Composable
fun InitializerScreen(
    state: UiState,
    model: InitializationViewModel,
    askPermissions: () -> Unit,
    enableBluetooth: () -> Unit,
    openAppSettings: () -> Unit,
    enableLocation: () -> Unit,
    onExport: () -> Unit,
    openTarget: () -> Unit,
) {
    Scaffold { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                val title = when (state.screen) {
                    Screen.Main -> R.string.app_name
                    Screen.Scan -> R.string.scan_title
                    Screen.Settings -> R.string.settings
                }
                Text(stringResource(title), style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.semantics { heading() })
                if (state.screen != Screen.Main) {
                    TextButton(onClick = { model.navigate(Screen.Main) }) { Text(stringResource(R.string.back)) }
                }
            }
            if (state.screen != Screen.Settings && state.availability != BleAvailability.Ready) {
                item {
                    Availability(state.availability, askPermissions, enableBluetooth, openAppSettings, enableLocation)
                }
            }
            when (state.screen) {
                Screen.Main -> item { Home(state, model, openTarget) }
                Screen.Settings -> item { SettingsContent(state, model, onExport) }
                Screen.Scan -> {
                    item { ScanControls(state, model) }
                    itemsIndexed(state.devices, key = { _, entry -> entry.bike.address }) { index, entry ->
                        val label = entry.bike.name ?: stringResource(R.string.unnamed_result, index + 1)
                        OutlinedButton(
                            onClick = { model.selectBike(entry.bike) },
                            enabled = !state.saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Text(label)
                                Text(stringResource(if (entry.advertisesFtms) R.string.scan_ftms_rssi
                                    else R.string.scan_rssi, entry.rssi))
                            }
                        }
                    }
                }
            }
            state.notice?.let { notice ->
                item {
                    StatusText(when (notice) {
                        Notice.PreferencesFailed -> R.string.preferences_failed
                        Notice.ExportFailed -> R.string.export_failed
                        Notice.ExportSaved -> R.string.export_saved
                    })
                }
            }
        }
    }
}

@Composable
private fun Availability(
    availability: BleAvailability,
    askPermissions: () -> Unit,
    enableBluetooth: () -> Unit,
    openAppSettings: () -> Unit,
    enableLocation: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (availability) {
            BleAvailability.NoHardware -> StatusText(R.string.no_ble)
            BleAvailability.PermissionRequired -> {
                StatusText(R.string.permission_required)
                Button(onClick = askPermissions) { Text(stringResource(R.string.grant_permissions)) }
                TextButton(onClick = openAppSettings) { Text(stringResource(R.string.system_app_settings)) }
            }
            BleAvailability.BluetoothOff -> {
                StatusText(R.string.bluetooth_off)
                Button(onClick = enableBluetooth) { Text(stringResource(R.string.enable_bluetooth)) }
            }
            BleAvailability.LocationOff -> {
                StatusText(R.string.location_off)
                Button(onClick = enableLocation) { Text(stringResource(R.string.enable_location)) }
            }
            BleAvailability.Ready -> Unit
        }
    }
}

@Composable
private fun Home(state: UiState, model: InitializationViewModel, openTarget: () -> Unit) {
    val session = state.session
    val bike = state.preferences.bike
    val myWhoosh = state.preferences.target == TargetApp.MyWhoosh
    val actionsEnabled = state.preferencesLoaded && !state.saving && !state.busy
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (bike != null) {
            Text(stringResource(R.string.selected_bike, bike.name ?: stringResource(R.string.unnamed_bike)),
                style = MaterialTheme.typography.titleLarge)
        }
        Text(stringResource(R.string.target_label,
            stringResource(if (myWhoosh) R.string.mywhoosh else R.string.manual_target)))
        if (myWhoosh && !state.targetAvailable) Text(stringResource(R.string.target_unavailable))
        if (!state.busy) {
            Text(stringResource(R.string.wake_console))
            OutlinedButton(onClick = { model.navigate(Screen.Scan) }, enabled = actionsEnabled) {
                Text(stringResource(if (bike == null) R.string.select_bike else R.string.change_bike))
            }
            if (bike != null) {
                val ready = actionsEnabled && state.availability == BleAvailability.Ready
                val retry = session.stage == Stage.Error || session.stage == Stage.Cancelled
                val autoOpen = myWhoosh && state.targetAvailable && state.preferences.autoOpen
                val initializeLabel = when {
                    autoOpen -> R.string.initialize_open
                    retry -> R.string.retry
                    else -> R.string.initialize
                }
                Button(onClick = { model.initialize(autoOpen) }, enabled = ready) {
                    Text(stringResource(initializeLabel))
                }
                if (myWhoosh && state.targetAvailable && !autoOpen) {
                    OutlinedButton(onClick = { model.initialize(true) }, enabled = ready) {
                        Text(stringResource(R.string.initialize_open))
                    }
                }
                if (autoOpen) {
                    OutlinedButton(onClick = { model.initialize(false) }, enabled = ready) {
                        Text(stringResource(R.string.initialize))
                    }
                }
            }
        }
        if (session.stage != Stage.Idle) {
            HorizontalDivider()
            SessionStatus(session, myWhoosh)
        }
        if (state.busy) {
            if (!session.awaitingDecision) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            if (session.awaitingDecision && session.canExtend) {
                OutlinedButton(onClick = { model.validate(ValidationAction.Wait) }) {
                    Text(stringResource(R.string.wait_more))
                }
            }
            if (session.awaitingDecision && session.telemetry != null) {
                Text(stringResource(R.string.continue_warning))
                OutlinedButton(onClick = { model.validate(ValidationAction.Continue) }) {
                    Text(stringResource(R.string.continue_unverified))
                }
            }
            TextButton(onClick = model::cancelSession, enabled = session.stage != Stage.Disconnecting) {
                Text(stringResource(R.string.cancel))
            }
        }
        if (session.stage == Stage.Completed) {
            if (myWhoosh && state.targetAvailable) {
                Button(onClick = openTarget, enabled = !state.busy) { Text(stringResource(R.string.open_mywhoosh)) }
            } else {
                Text(stringResource(R.string.open_manually))
            }
        }
        when (state.launchResult) {
            LaunchResult.Unavailable -> StatusText(R.string.target_unavailable)
            LaunchResult.Failed -> StatusText(R.string.target_failed)
            LaunchResult.Opened, null -> Unit
        }
        TextButton(onClick = { model.navigate(Screen.Settings) }, enabled = !state.busy) {
            Text(stringResource(R.string.settings))
        }
    }
}

@Composable
private fun ScanControls(state: UiState, model: InitializationViewModel) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.wake_console))
        if (state.scanning) {
            StatusText(R.string.scanning)
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            TextButton(onClick = model::stopScan) { Text(stringResource(R.string.stop_scan)) }
        } else {
            val ready = state.availability == BleAvailability.Ready && !state.saving
            Button(onClick = { model.scan(false) }, enabled = ready) { Text(stringResource(R.string.scan_ftms)) }
            OutlinedButton(onClick = { model.scan(true) }, enabled = ready) { Text(stringResource(R.string.scan_all)) }
        }
        if (state.scanCompleted && state.devices.isEmpty()) StatusText(R.string.scan_empty)
        state.scanFailure?.let {
            Text(stringResource(R.string.scan_failed, it), modifier = Modifier.semantics {
                liveRegion = LiveRegionMode.Polite
            })
        }
    }
}

@Composable
private fun SettingsContent(state: UiState, model: InitializationViewModel, onExport: () -> Unit) {
    val preferences = state.preferences
    val enabled = state.preferencesLoaded && !state.saving
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.target_heading), style = MaterialTheme.typography.titleLarge)
        Column(Modifier.selectableGroup()) {
            TargetApp.entries.forEach { target ->
                val selected = preferences.target == target
                Row(
                    modifier = Modifier.fillMaxWidth().selectable(
                        selected = selected, enabled = enabled, role = Role.RadioButton,
                        onClick = { model.setTarget(target) },
                    ).padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    RadioButton(selected = selected, onClick = null, enabled = enabled)
                    Text(stringResource(if (target == TargetApp.MyWhoosh) R.string.mywhoosh else R.string.manual_target))
                }
            }
        }
        ToggleSetting(
            label = R.string.auto_open,
            checked = preferences.autoOpen && preferences.target == TargetApp.MyWhoosh,
            enabled = enabled && preferences.target == TargetApp.MyWhoosh,
            onChange = model::setAutoOpen,
        )
        if (preferences.bike != null) {
            OutlinedButton(onClick = model::forgetBike, enabled = enabled) { Text(stringResource(R.string.forget_bike)) }
        }
        HorizontalDivider()
        ToggleSetting(R.string.diagnostics, preferences.diagnostics, enabled, model::setDiagnostics)
        if (preferences.diagnostics) {
            Text(stringResource(R.string.diagnostics_privacy))
            OutlinedButton(onClick = onExport, enabled = enabled) { Text(stringResource(R.string.export)) }
        }
    }
}

@Composable
private fun ToggleSetting(@StringRes label: Int, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth()
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(label), modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
private fun SessionStatus(state: InitializationState, myWhoosh: Boolean) {
    if (state.stage == Stage.Completed) {
        StatusText(if (state.disconnectionConfirmed) R.string.initialized else R.string.disconnect_warning)
    } else {
        StatusText(stageLabel(state.stage))
    }

    if (state.stage == Stage.Error) {
        state.failedStage?.let { Text(stringResource(R.string.error_stage, stringResource(stageLabel(it)))) }
        state.failure?.let { StatusText(failureLabel(it, state.status)) }
        if (state.failure == Failure.GattStatus || state.failure == Failure.ConnectionLost ||
            state.failure == Failure.FtmsRejected || state.failure == Failure.Timeout) {
            Text(stringResource(R.string.close_other_apps))
        }
        state.status?.let { Text(stringResource(R.string.status_code, it)) }
    }
    if (state.startConfirmed) Text(stringResource(R.string.start_confirmed))
    state.telemetry?.let { telemetry ->
        Text(stringResource(R.string.telemetry_received))
        val formatter = NumberFormat.getNumberInstance(LocalConfiguration.current.locales[0])
        val absent = stringResource(R.string.metric_absent)
        Text(stringResource(R.string.power_metric, telemetry.power?.let(formatter::format) ?: absent))
        Text(stringResource(R.string.cadence_metric, telemetry.cadence?.let(formatter::format) ?: absent))
        Text(stringResource(R.string.speed_metric, telemetry.speed?.let(formatter::format) ?: absent))
    }
    if (state.pedalingVerified) StatusText(if (myWhoosh) R.string.pedaling_verified else R.string.generic_verified)
    if (state.stage == Stage.Validating && !state.pedalingVerified) {
        StatusText(if (state.awaitingDecision) R.string.unverified else R.string.pedal_now)
    }
    if (state.stage == Stage.Completed && !state.pedalingVerified) StatusText(R.string.unverified)
}

@Composable
private fun StatusText(@StringRes label: Int) {
    Text(stringResource(label), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

@StringRes
private fun stageLabel(stage: Stage): Int = when (stage) {
    Stage.Idle -> R.string.initialize
    Stage.FindingBike -> R.string.finding
    Stage.Connecting -> R.string.connecting
    Stage.Discovering -> R.string.discovering
    Stage.Subscribing -> R.string.subscribing
    Stage.RequestingControl -> R.string.requesting
    Stage.Starting -> R.string.starting
    Stage.Validating -> R.string.validating
    Stage.Disconnecting -> R.string.disconnecting
    Stage.ReadyToLaunch, Stage.Completed -> R.string.initialized
    Stage.Cancelled -> R.string.cancelled
    Stage.Error -> R.string.init_failed
}

@StringRes
private fun failureLabel(failure: Failure, status: Int?): Int = when (failure) {
    Failure.NotFound -> R.string.bike_not_found
    Failure.MissingFtms -> R.string.ftms_missing
    Failure.StartOperation -> R.string.operation_failed
    Failure.GattStatus -> R.string.gatt_status
    Failure.ConnectionLost -> R.string.connection_lost
    Failure.Timeout -> R.string.timeout
    Failure.EventOverflow -> R.string.event_overflow
    Failure.FtmsRejected -> when (status) {
        2 -> R.string.ftms_unsupported
        3 -> R.string.ftms_invalid_parameter
        4 -> R.string.ftms_operation_failed
        5 -> R.string.ftms_not_permitted
        else -> R.string.ftms_rejected
    }
    Failure.Permission -> R.string.permission_required
    Failure.NoTelemetry -> R.string.no_telemetry
    Failure.BluetoothUnavailable -> R.string.bluetooth_unavailable
}
