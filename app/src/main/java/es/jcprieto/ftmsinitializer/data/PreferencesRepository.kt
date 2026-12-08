package es.jcprieto.ftmsinitializer.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import es.jcprieto.ftmsinitializer.ble.Bike
import es.jcprieto.ftmsinitializer.launcher.TargetApp
import kotlinx.coroutines.flow.map

private val Context.settingsStore by preferencesDataStore(name = "settings")

data class UserPreferences(
    val bike: Bike? = null,
    val target: TargetApp = TargetApp.MyWhoosh,
    val autoOpen: Boolean = false,
    val diagnostics: Boolean = false,
)

class PreferencesRepository(context: Context) {
    private val store = context.settingsStore
    private val address = stringPreferencesKey("bike_address")
    private val name = stringPreferencesKey("bike_name")
    private val target = stringPreferencesKey("target")
    private val autoOpen = booleanPreferencesKey("auto_open")
    private val diagnostics = booleanPreferencesKey("diagnostics")

    val preferences = store.data.map { values ->
        UserPreferences(
            bike = values[address]?.let { Bike(it, values[name]) },
            target = TargetApp.entries.firstOrNull { it.name == values[target] } ?: TargetApp.MyWhoosh,
            autoOpen = values[autoOpen] ?: false,
            diagnostics = values[diagnostics] ?: false,
        )
    }

    suspend fun remember(bike: Bike?) {
        store.edit { values ->
            if (bike == null) values.remove(address) else values[address] = bike.address
            if (bike?.name == null) values.remove(name) else values[name] = bike.name
        }
    }

    suspend fun setTarget(value: TargetApp) {
        store.edit { it[target] = value.name }
    }

    suspend fun setAutoOpen(value: Boolean) {
        store.edit { it[autoOpen] = value }
    }

    suspend fun setDiagnostics(value: Boolean) {
        store.edit { it[diagnostics] = value }
    }
}
