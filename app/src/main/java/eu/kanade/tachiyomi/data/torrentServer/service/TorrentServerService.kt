package eu.kanade.tachiyomi.data.torrentServer.service

import android.app.Application
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.torrentServer.TorrentServerApi
import eu.kanade.tachiyomi.torrentServer.TorrentServerUtils
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.notificationBuilder
import exh.log.xLogE
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.i18n.MR
import tachiyomi.i18n.ank.AMR
import tachiyomi.i18n.sy.SYMR
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import kotlin.coroutines.EmptyCoroutineContext

class TorrentServerService : Service() {
    private val serviceScope = CoroutineScope(EmptyCoroutineContext)
    private val applicationContext = Injekt.get<Application>()

    override fun onBind(intent: Intent?): IBinder? = null

    @Suppress("ReturnCount")
    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        intent?.let {
            if (it.action != null) {
                when (it.action) {
                    ACTION_START -> {
                        startServer()
                        notification(applicationContext)
                        return START_STICKY
                    }
                    ACTION_STOP -> {
                        // ANK -->
                        stopServer(startId)
                        // ANK <--
                        return START_NOT_STICKY
                    }
                }
            }
        }
        return START_NOT_STICKY
    }

    @Suppress("MagicNumber")
    private fun startServer() {
        serviceScope.launch {
            // ANK -->
            // The native library exits the app if it is started while already listening, so a start that comes
            // while another one is still booting the server must wait for it, then see the server answer.
            // A server this process started is never started again, even when it does not answer
            serverMutex.withLock {
                if (!isServerStarted && TorrentServerApi.echo() == "") {
                    torrServer.TorrServer.startTorrentServer(filesDir.absolutePath)
                    isServerStarted = true
                    setTrackersAndWait(10)
                }
            }
            // ANK <--
        }
    }

    // ANK -->
    private fun stopServer(startId: Int) {
        // ANK <--
        serviceScope.launch {
            // ANK -->
            serverMutex.withLock {
                torrServer.TorrServer.stopTorrentServer()
                isServerStarted = false
                TorrentServerApi.shutdown()
            }
            // A start request that came in while the server was stopping keeps the service, and its notification,
            // running: it starts the server again, which must not be left without its foreground service
            if (stopSelfResult(startId)) {
                applicationContext.cancelNotification(Notifications.ID_TORRENT_SERVER)
            }
            // ANK <--
        }
    }

    private fun notification(context: Context) {
        val startAgainIntent = PendingIntent.getService(
            applicationContext,
            0,
            Intent(applicationContext, TorrentServerService::class.java).apply {
                action = ACTION_START
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val exitPendingIntent =
            PendingIntent.getService(
                applicationContext,
                0,
                Intent(applicationContext, TorrentServerService::class.java).apply {
                    action = ACTION_STOP
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val builder = context.notificationBuilder(Notifications.CHANNEL_TORRENT_SERVER) {
            // ANK -->
            setSmallIcon(R.drawable.ic_magnet_24dp)
            // ANK <--
            setColor(ContextCompat.getColor(context, R.color.ic_launcher))
            setLargeIcon(BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher_foreground))
            setContentText(stringResource(AMR.strings.torrentserver_is_running))
            setContentTitle(stringResource(MR.strings.app_name))
            setAutoCancel(false)
            setOngoing(true)
            setDeleteIntent(startAgainIntent)
            setUsesChronometer(true)
            addAction(
                R.drawable.ic_close_24dp,
                stringResource(SYMR.strings.action_stop),
                exitPendingIntent,
            )
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                Notifications.ID_TORRENT_SERVER,
                builder.build(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(Notifications.ID_TORRENT_SERVER, builder.build())
        }
    }

    companion object {
        const val ACTION_START = "start_torrent_server"
        const val ACTION_STOP = "stop_torrent_server"
        val applicationContext = Injekt.get<Application>()

        // ANK -->
        // Process-wide, like the native server, which outlives this service
        private val serverMutex = Mutex()

        // Whether this process started the native server and has not stopped it since. Guarded by [serverMutex]
        private var isServerStarted = false
        // ANK <--

        @Suppress("TooGenericExceptionCaught")
        fun start() {
            try {
                val intent =
                    Intent(applicationContext, TorrentServerService::class.java).apply {
                        action = ACTION_START
                    }
                applicationContext.startService(intent)
            } catch (e: Exception) {
                println(e.stackTrace)
            }
        }

        @Suppress("TooGenericExceptionCaught")
        fun stop() {
            try {
                val intent =
                    Intent(applicationContext, TorrentServerService::class.java).apply {
                        action = ACTION_STOP
                    }
                applicationContext.startService(intent)
            } catch (e: Exception) {
                println(e.stackTrace)
            }
        }

        @Suppress("MagicNumber")
        fun wait(timeout: Int = -1): Boolean {
            var count = 0
            if (timeout < 0) {
                count = -20
            }
            while (TorrentServerApi.echo() == "") {
                Thread.sleep(1000)
                count++
                if (count > timeout) {
                    return false
                }
            }
            return true
        }

        // ANK -->
        /**
         * Sends the trackers list, then waits about [timeout] seconds at most for the server to answer.
         * The native library keeps the trackers even while the server is not answering, so they are always sent.
         *
         * @return false if the server never answered.
         */
        fun setTrackersAndWait(timeout: Int): Boolean {
            TorrentServerUtils.setTrackersList()
            return wait(timeout).also { isReady ->
                if (!isReady) xLogE("Torrent server did not respond")
            }
        }
        // ANK <--
    }
}
