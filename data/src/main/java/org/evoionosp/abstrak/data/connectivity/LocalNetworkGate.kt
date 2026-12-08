package org.evoionosp.abstrak.data.connectivity
import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkHosts
import timber.log.Timber

/** Android's answers about local network access: the device's own, so out of backups. */
private val Context.localNetworkDataStore by preferencesDataStore(
    name = "local_network",
    corruptionHandler =
        ReplaceFileCorruptionHandler { corruption ->
            Timber.w("The local network file can't be read (%s): it starts over", corruption.causeClasses())
            emptyPreferences()
        },
)

/**
 * Android 17's local network access: whether the user granted it, what Android last answered, and the HTTP clients'
 * gate ([refuses]), which turns away a request to a host on the local network while access isn't granted, as the
 * system would drop it after the connect limit.
 */
@Singleton
class LocalNetworkGate internal constructor(
    /** Whether Android has the permission: 17 and later. */
    private val permissionExists: Boolean,
    private val isGrantedNow: () -> Boolean,
    private val hosts: LocalNetworkHosts,
    private val store: DataStore<Preferences>,
    appScope: CoroutineScope,
) : LocalNetworkAccess {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        hosts: LocalNetworkHosts,
        @Named("application_scope") appScope: CoroutineScope,
    ) : this(
        permissionExists = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN,
        isGrantedNow = context::hasLocalNetworkAccess,
        hosts = hosts,
        store = context.localNetworkDataStore,
        appScope = appScope,
    )

    private val _granted = MutableStateFlow(isGrantedNow())
    override val granted: StateFlow<Boolean> = _granted.asStateFlow()
    private val _refusing = MutableStateFlow(false)
    override val refusing: StateFlow<Boolean> = _refusing.asStateFlow()

    private val stored: Flow<Preferences> =
        store.data.catch { exception ->
            if (exception is IOException) {
                Timber.w(exception, "Reading Android's local network answers failed")
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }

    override val androidWontAsk: Flow<Boolean> =
        combine(stored.map { it[KEY_ANDROID_WONT_ASK] == true }, granted) { wontAsk, granted -> wontAsk && !granted }

    init {
        // once access is granted, Android's earlier answers no longer hold: a later revoke starts over
        appScope.launch {
            granted.filter { it }.collect {
                try {
                    store.edit { preferences ->
                        preferences.remove(KEY_ANDROID_WONT_ASK)
                        preferences.remove(KEY_ASKED_AT_LAUNCH)
                    }
                } catch (e: IOException) {
                    Timber.w(e, "Forgetting Android's local network answers failed")
                }
            }
        }
    }

    override fun recheck() {
        val granted = isGrantedNow()
        if (_granted.value != granted) Timber.i("Local network access %s", if (granted) "granted" else "taken away")
        _granted.value = granted
        if (granted) _refusing.value = false
    }

    /**
     * Whether a request to [host] must be turned away: access isn't granted and [host] is on the local network. Blocks
     * while a host name resolves, so it's for the clients' own threads.
     */
    fun refuses(host: String): Boolean {
        val granted = isGrantedNow()
        _granted.value = granted
        val refused = !granted && runBlocking { hosts.isLocal(host) }
        if (_refusing.value != refused) {
            Timber.i(if (refused) REFUSING else NO_LONGER_REFUSING)
            _refusing.value = refused
        }
        return refused
    }

    override suspend fun setAndroidWontAsk(wontAsk: Boolean) {
        store.edit { preferences ->
            if (wontAsk) preferences[KEY_ANDROID_WONT_ASK] = true else preferences.remove(KEY_ANDROID_WONT_ASK)
        }
    }

    override suspend fun mayAskAtLaunch(): Boolean =
        permissionExists && !isGrantedNow() && stored.first()[KEY_ASKED_AT_LAUNCH] != true

    override suspend fun onAskedAtLaunch() {
        store.edit { preferences -> preferences[KEY_ASKED_AT_LAUNCH] = true }
    }

    private companion object {
        val KEY_ASKED_AT_LAUNCH = booleanPreferencesKey("asked_at_launch")
        val KEY_ANDROID_WONT_ASK = booleanPreferencesKey("android_wont_ask")
        const val REFUSING = "Requests to the server need local network access"
        const val NO_LONGER_REFUSING = "Requests to the server go out again"
    }
}

private fun Context.hasLocalNetworkAccess(): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
        checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED
