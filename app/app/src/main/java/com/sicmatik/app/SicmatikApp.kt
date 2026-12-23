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
import com.sicmatik.app.push.Notifications
import com.sicmatik.app.ui.components.PhotoStore
import com.sicmatik.app.widget.keepWidgetFresh
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

open class SicmatikApp : Application(), Configuration.Provider {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val repository: Repository by lazy {
        val settings = getSharedPreferences("session", MODE_PRIVATE)
        val api = createApi(
            loadToken = { settings.getString("token", null) },
            saveToken = { settings.edit().putString("token", it).apply() },
        )
        Repository(LocalDb(this), api, scope, scheduleSync = { SyncWorker.schedule(this) })
    }

    val photos by lazy { PhotoStore(this, repository) }

    // WorkManager starts when it is first needed instead of slowing down every launch.
    override val workManagerConfiguration = Configuration.Builder().build()

    /** Tests point this at a throwaway server. */
    protected open fun createApi(loadToken: () -> String?, saveToken: (String?) -> Unit) = Api(
        server = BuildConfig.SERVER,
        groupKey = BuildConfig.GROUP_KEY,
        client = Api.client(resources.openRawResource(R.raw.sicmatik_cert)),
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
