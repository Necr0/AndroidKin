package dev.androidkin

import android.app.Application
import android.content.Intent
import androidx.room.Room
import dev.androidkin.catalog.AxeKinCatalog
import dev.androidkin.queue.QueueDatabase
import dev.androidkin.transfer.TransferClient
import dev.androidkin.transfer.TransferService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.OkHttpClient

open class KinApp : Application() {
    open val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .build()
    }
    open val catalog by lazy { AxeKinCatalog(http) }
    val db by lazy {
        Room.databaseBuilder(this, QueueDatabase::class.java, "androidkin.db").build()
    }
    val jobs
        get() = db.jobs()

    internal val activeTransfer = AtomicReference<Pair<Long, TransferClient>?>()

    fun kick() {
        startForegroundService(Intent(this, TransferService::class.java))
    }
}
