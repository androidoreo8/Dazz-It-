package app.dazzit.player

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import app.dazzit.player.data.SettingsRepository
import app.dazzit.player.data.dazzitDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class StartupConsentTest {
    @Test fun restoredSettingsCannotArmOrReplaceLocalVolume() = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val repo = SettingsRepository(app)
        app.dazzitDataStore.edit {
            it[booleanPreferencesKey("startup_volume_enabled")] = true
            it[intPreferencesKey("startup_volume_percent")] = 98
        }
        val initial = repo.settingsFlow.first()
        check(!initial.startupVolumeEnabled && initial.startupVolumePercent == 10)
        repo.setStartupVolume(true, 15)
        val reopened = SettingsRepository(app)
        check(reopened.settingsFlow.first().let { it.startupVolumeEnabled && it.startupVolumePercent == 15 })
        check(reopened.backupPreferences(false).keys.none { it.startsWith("startup_volume") })
        reopened.setStartupVolume(false, null)
        check(!repo.settingsFlow.first().startupVolumeEnabled)
    }
}
