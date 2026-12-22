package com.sicmatik.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import com.sicmatik.app.data.Api
import com.sicmatik.app.data.LocalDb
import com.sicmatik.app.data.Repository
import com.sicmatik.app.data.SyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class SicmatikApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val repository: Repository by lazy {
        val settings = getSharedPreferences("session", MODE_PRIVATE)
        val api = Api(
            server = BuildConfig.SERVER,
            groupKey = BuildConfig.GROUP_KEY,
            client = Api.client(resources.openRawResource(R.raw.sicmatik_cert)),
            loadToken = { settings.getString("token", null) },
            saveToken = { settings.edit().putString("token", it).apply() },
        )
        Repository(LocalDb(this), api, scope, scheduleSync = { SyncWorker.schedule(this) })
    }

    override fun onCreate() {
        super.onCreate()
        getSystemService(ConnectivityManager::class.java)?.registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = repository.networkAvailable()
            },
        )
    }
}
