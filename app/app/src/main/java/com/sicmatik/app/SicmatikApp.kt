package com.sicmatik.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import androidx.work.Configuration
import com.google.firebase.messaging.FirebaseMessaging
import com.sicmatik.app.data.Api
import com.sicmatik.app.data.LocalDb
import com.sicmatik.app.data.Repository
import com.sicmatik.app.data.SyncWorker
import com.sicmatik.app.data.Google
import com.sicmatik.app.data.GoogleSignIn
import com.sicmatik.app.push.Notifications
import com.sicmatik.app.ui.components.PhotoStore
import com.sicmatik.app.ui.map.OpenStreetMap
import com.sicmatik.app.ui.map.Tiles
import com.sicmatik.app.widget.keepWidgetFresh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

open class SicmatikApp : Application(), Configuration.Provider {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val repository: Repository by lazy {
        val settings = getSharedPreferences("session", MODE_PRIVATE)
        val api = createApi(
            loadToken = { settings.getString("token", null) },
            saveToken = { settings.edit().putString("token", it).apply() },
        )
        Repository(LocalDb(this), api, scope, scheduleSync = { SyncWorker.schedule(this) }, onWipe = { photos.clear(); tiles.clear() })
    }

    val photos by lazy { PhotoStore(this, repository) }

    /** Tests draw their own map. */
    open val tiles by lazy { Tiles(OpenStreetMap(this)) }

    /** From an invite link, until it is used or put aside. */
    val invite = MutableStateFlow<String?>(null)

    /** Tests sign in without Google. */
    open val google: Google by lazy { GoogleSignIn(BuildConfig.GOOGLE_CLIENT_ID) }

    // WorkManager starts when it is first needed instead of slowing down every launch.
    override val workManagerConfiguration = Configuration.Builder().build()

    /** Tests point this at a throwaway server. */
    protected open fun createApi(loadToken: () -> String?, saveToken: (String?) -> Unit) = Api(
        server = BuildConfig.SERVER,
        client = Api.client(),
        loadToken = loadToken,
        saveToken = saveToken,
    )

    /** Phones without Google services simply get no push messages. */
    protected open fun startPush() {
        FirebaseMessaging.getInstance().token.addOnSuccessListener { repository.setPushToken(it) }
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        startPush()
        scope.launch { keepWidgetFresh(this@SicmatikApp, repository) }
        getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = repository.networkAvailable()
            },
        )
    }
}
