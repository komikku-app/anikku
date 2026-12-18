// AM (DISCORD) -->

// Taken from Animiru. Thank you Quickdev for permission!
// Much improved by Cuong-Tran

package eu.kanade.tachiyomi.data.connections.discord

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import androidx.compose.ui.util.fastAny
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import eu.kanade.domain.connections.service.ConnectionsPreferences
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.data.connections.ConnectionsManager
import eu.kanade.tachiyomi.data.notification.NotificationReceiver
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.toast
import exh.log.xLogE
import exh.log.xLogW
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import tachiyomi.core.common.i18n.stringResource
import tachiyomi.core.common.util.lang.launchIO
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.domain.category.interactor.GetCategories
import tachiyomi.domain.category.model.Category.Companion.UNCATEGORIZED_ID
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.i18n.ank.AMR
import timber.log.Timber
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import uy.kohesive.injekt.injectLazy
import kotlin.math.ceil
import kotlin.math.floor

class DiscordRPCService : Service() {

    private val connectionsManager: ConnectionsManager by injectLazy()

    // ANK -->
    private var lastStartId = 0
    // ANK <--

    override fun onCreate() {
        super.onCreate()
        Timber.tag(TAG).i("Starting Discord RPC service")

        // ANK -->
        // Show notification and enter foreground before anything else, stopping without it crashes the app
        notification(this)
        // ANK <--

        val token = connectionsPreferences.connectionsToken(connectionsManager.discord).get()

        // KMK -->
        // Create RPC client only if token is valid
        if (token.isBlank()) {
            Timber.tag(TAG).w("Discord RPC disabled due to missing token")
            connectionsPreferences.enableDiscordRPC().set(false)
            stopSelf()
            return
        }
        // KMK <--

        // ANK -->
        // Turned off while this service was starting, stop() leaves it to us then
        if (!connectionsPreferences.enableDiscordRPC().get()) {
            stopSelf()
            return
        }
        // ANK <--

        val status = when (connectionsPreferences.discordRPCStatus().get()) {
            -1 -> "dnd"
            0 -> "idle"
            else -> "online"
        }

        try {
            // ANK -->
            rpc = DiscordRPC(token, status, ::onConnectionRejected)
            // ANK <--

            // KMK -->
            try {
                // ANK -->
                requestLastPresence(this@DiscordRPCService)
                // ANK <--
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Error setting initial screen: ${e.message}")
                stopSelf()
            }
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Failed to initialize Discord RPC: ${e.message}")
            connectionsPreferences.enableDiscordRPC().set(false)
            stopSelf()
        }
        // KMK <--
    }

    override fun onDestroy() {
        NotificationReceiver.dismissNotification(this, Notifications.ID_DISCORD_RPC)
        rpc?.run {
            closeRPC()
            rpc = null
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // ANK -->
        lastStartId = startId
        // ANK <--
        when (intent?.action) {
            ACTION_RESTART -> restartRPC()
        }
        // ANK -->
        // If the app crashes or is killed, don't let Android bring Rich Presence back while the app is closed.
        // start() does it when the app is opened again.
        return START_NOT_STICKY
        // ANK <--
    }

    private fun restartRPC() {
        try {
            Timber.tag(TAG).i("Restarting Discord RPC service")
            // Close existing RPC connection
            rpc?.closeRPC()
            rpc = null
            // ANK -->
            // Give the token another chance, it's set again if Discord still refuses it
            rejectedToken = null

            // Turned off after this restart was requested
            if (!connectionsPreferences.enableDiscordRPC().get()) {
                stopSelf()
                return
            }
            // ANK <--

            // Get fresh token and status
            val token = connectionsPreferences.connectionsToken(connectionsManager.discord).get()
            if (token.isBlank()) {
                Timber.tag(TAG).w("Discord RPC restart failed due to missing token")
                stopSelf()
                return
            }

            val status = when (connectionsPreferences.discordRPCStatus().get()) {
                -1 -> "dnd"
                0 -> "idle"
                else -> "online"
            }

            // Reinitialize RPC
            // ANK -->
            rpc = DiscordRPC(token, status, ::onConnectionRejected)
            requestLastPresence(this@DiscordRPCService)
            // ANK <--
            Timber.tag(TAG).i("Discord RPC restarted successfully")
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "Failed to restart Discord RPC: ${e.message}")
            stopSelf()
        }
    }

    // ANK -->
    /** Stops until another token is used or the user turns Rich Presence off and on, see [rejectedToken]. */
    private fun onConnectionRejected(rejectedRpc: DiscordRPC, code: Int) {
        ContextCompat.getMainExecutor(this).execute {
            // Already stopped, or restarted with another account
            if (rpc !== rejectedRpc) return@execute

            xLogE("Discord refused the Rich Presence connection: $code")
            rejectedToken = rejectedRpc.token
            val message = if (code == DiscordWebSocketImpl.CLOSE_AUTHENTICATION_FAILED) {
                stringResource(AMR.strings.discord_rpc_login_rejected)
            } else {
                stringResource(AMR.strings.discord_rpc_connection_refused, code)
            }
            toast(message, Toast.LENGTH_LONG)
            // Keeps running if a restart, like after switching accounts, is already on its way
            stopSelf(lastStartId)
        }
    }
    // ANK <--

    private fun notification(context: Context) {
        // KMK -->
        val stopIntent = NotificationReceiver.stopDiscordRPCService(context)
        // KMK <--

        val builder = context.notificationBuilder(Notifications.CHANNEL_DISCORD_RPC) {
            setSmallIcon(R.drawable.ic_discord_24dp)
            setColor(ContextCompat.getColor(context, R.color.ic_launcher))
            setLargeIcon(BitmapFactory.decodeResource(context.resources, R.mipmap.ic_launcher_foreground))
            setContentText(context.getString(R.string.pref_discord_rpc))
            // KMK -->
            setContentTitle(context.getString(R.string.app_name))
            addAction(R.drawable.ic_close_24dp, context.getString(R.string.action_stop), stopIntent)
            // KMK <--
            setAutoCancel(false)
            setOngoing(true)
            setUsesChronometer(true)
        }

        startForeground(Notifications.ID_DISCORD_RPC, builder.build())
    }

    companion object {

        private val connectionsPreferences: ConnectionsPreferences by injectLazy()

        private var rpc: DiscordRPC? = null
        private val handler = Handler(Looper.getMainLooper())
        private val job = SupervisorJob()
        internal val discordScope = CoroutineScope(Dispatchers.IO + job)

        private const val ACTION_RESTART = "eu.kanade.tachiyomi.DISCORD_RPC_RESTART"

        // ANK -->
        /**
         * The last token Discord refused. [start] skips it, or it would be refused again every time the app
         * is opened. The setting stays on, so Rich Presence is back after logging in or switching accounts.
         */
        private var rejectedToken: String? = null
        // ANK <--

        fun start(context: Context, connectionsManager: ConnectionsManager = Injekt.get()) {
            handler.removeCallbacksAndMessages(null)
            val token = connectionsPreferences.connectionsToken(connectionsManager.discord).get()
            if (connectionsPreferences.enableDiscordRPC().get()) {
                if (token.isBlank()) {
                    Timber.tag(TAG).w("Discord RPC not started due to missing token")
                    connectionsPreferences.enableDiscordRPC().set(false)
                    // ANK -->
                } else if (token == rejectedToken) {
                    xLogW("Discord RPC not started because Discord refused this token")
                    // ANK <--
                } else if (rpc == null) {
                    since = System.currentTimeMillis()
                    // ANK -->
                    try {
                        context.startForegroundService(Intent(context, DiscordRPCService::class.java))
                    } catch (e: Exception) {
                        // Android refuses it when the app was left in the meantime
                        Timber.tag(TAG).e(e, "Failed to start Discord RPC service: ${e.message}")
                    }
                    // ANK <--
                }
            }
        }

        // ANK -->
        private fun stopNow(context: Context) {
            // Stopping a service that is still starting crashes the app. It stops itself then, see onCreate.
            val currentRpc = rpc ?: return
            // Don't stop it with an intent: if the service is already gone, that creates it again,
            // and Android may not let it enter the foreground anymore
            context.stopService(Intent(context, DiscordRPCService::class.java))
            // The service is destroyed a moment later. Until then start() would think it's still running
            // and not start it again.
            currentRpc.closeRPC()
            rpc = null
        }
        // ANK <--

        fun stop(context: Context, delay: Long = 30000L) {
            handler.removeCallbacksAndMessages(null)
            // ANK -->
            if (delay > 0) {
                handler.postDelayed({ stopNow(context) }, delay)
            } else {
                // Turned off or restarted by the user, so try any token again next time
                rejectedToken = null
                stopNow(context)
            }
            // ANK <--
        }

        // ANK -->
        /** Call it on the main thread, so the app can't be opened or left halfway through. */
        // ANK <--
        fun restart(context: Context, connectionsManager: ConnectionsManager = Injekt.get()) {
            val token = connectionsPreferences.connectionsToken(connectionsManager.discord).get()
            if (connectionsPreferences.enableDiscordRPC().get() && token.isNotBlank()) {
                // ANK -->
                // A login can finish after the app was left. Restarting then would cancel the stop scheduled by App,
                // so stop right away instead, and the next start uses the new token.
                if (!ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                    handler.removeCallbacksAndMessages(null)
                    context.stopService(Intent(context, DiscordRPCService::class.java))
                    // The service is destroyed a moment later. Until then start() would think it's still running
                    // and not start it again.
                    rpc?.closeRPC()
                    rpc = null
                    return
                }
                // ANK <--
                val restartIntent = Intent(context, DiscordRPCService::class.java).apply {
                    action = ACTION_RESTART
                }
                try {
                    context.startForegroundService(restartIntent)
                } catch (e: Exception) {
                    Timber.tag(TAG).e(e, "Failed to send restart intent: ${e.message}")
                    // Fallback to stop/start if service isn't running
                    stop(context, 0L)
                    handler.postDelayed({ start(context, connectionsManager) }, 1000L)
                }
            } else if (token.isBlank()) {
                Timber.tag(TAG).w("Discord RPC not started due to missing token")
                connectionsPreferences.enableDiscordRPC().set(false)
            }
        }

        private var since = 0L

        private var lastUsedScreen = DiscordScreen.APP
            set(value) {
                // Only update if the new screen is not a media/webview screen
                if (value !in listOf(DiscordScreen.VIDEO, DiscordScreen.WEBVIEW)) {
                    field = value
                }
            }

        private const val MP_PREFIX = "mp:"
        private const val EXTERNAL_PREFIX = "external/"
        private val json = Json {
            encodeDefaults = true
            allowStructuredMapKeys = true
            ignoreUnknownKeys = true
        }

        private const val TAG = "DiscordRPCService"

        // ANK -->
        /** Covers whose Discord address is kept, enough for every anime of a few days' watching. */
        private const val THUMBNAIL_CACHE_SIZE = 50

        private val updateOrder = PresenceUpdateOrder()

        /** Call it when the update is requested, not when it's ready. */
        internal fun newUpdate(): Long = updateOrder.next()

        /** While it's set, the other screens don't replace the episode. */
        @Volatile
        internal var playerInPip = false

        @Volatile
        private var shownScreen: DiscordScreen? = null

        /** Deciding whether to show a screen and sending it must not be split by another update. */
        private val presenceLock = Mutex()

        /** The update that last set [lastUsedScreen]. */
        private var lastUsedScreenUpdate = 0L

        /**
         * Sets [discordScreen], or the last screen if it's null, numbered now rather than once the coroutine runs:
         * a screen that waits to run must not replace an update asked for after it.
         */
        internal fun requestScreen(context: Context, discordScreen: DiscordScreen? = null) {
            val update = newUpdate()
            discordScope.launchIO { setScreen(context, discordScreen ?: lastUsedScreen, update = update) }
        }

        private val rememberedPlayer = RememberedPlayer(updateOrder)

        /**
         * Numbers an update of the app's player, like [newUpdate], and remembers [playerData]: what it shows, or null
         * when it's left. See [RememberedPlayer].
         */
        internal fun newPlayerUpdate(playerData: PlayerData?): Long = rememberedPlayer.next(playerData)

        /** After a start or restart: the episode, if the player still shows one, or else the last screen. */
        private fun requestLastPresence(context: Context) {
            val (player, update) = rememberedPlayer.forRestart()
            discordScope.launchIO {
                if (player != null) {
                    // Without a cover, it shows the last screen instead
                    setPlayerActivity(context, player, update = update)
                } else {
                    setScreen(context, update = update)
                }
            }
        }
        // ANK <--

        internal suspend fun setScreen(
            context: Context,
            discordScreen: DiscordScreen = lastUsedScreen,
            playerData: PlayerData = PlayerData(),
            sinceTime: Long = since,
            // ANK -->
            update: Long = newUpdate(),
            /** Set by the player when its episode can't be shown, so the screen replaces an earlier episode. */
            insteadOfEpisode: Boolean = false,
        ) {
            presenceLock.withLock { showScreen(context, discordScreen, playerData, sinceTime, update, insteadOfEpisode) }
        }

        private suspend fun showScreen(
            context: Context,
            discordScreen: DiscordScreen,
            playerData: PlayerData,
            sinceTime: Long,
            update: Long,
            insteadOfEpisode: Boolean,
            // ANK <--
        ) {
            rpc ?: return
            // ANK -->
            // Don't cancel a delayed stop here: screens also call this when they are closed after leaving the app,
            // and Rich Presence would never stop then. start() cancels it when the app is opened again.
            // ANK <--

            // FIXME: Should not change screen if in PIP mode
            // if (PipState.mode == PipState.ON && discordScreen != DiscordScreen.VIDEO) return

            // ANK -->
            // An older request that runs late mustn't change the screen to go back to. VIDEO and WEBVIEW aren't kept.
            if (update > lastUsedScreenUpdate) {
                lastUsedScreen = discordScreen
                if (lastUsedScreen == discordScreen) lastUsedScreenUpdate = update
            }

            if (playerInPip && discordScreen != DiscordScreen.VIDEO && !insteadOfEpisode) {
                // The app behind the picture-in-picture window sets its screen too, even if it was only recreated.
                // It's only shown while the episode isn't, and must not hold back the episode if that is still loading.
                // The service only sets one right after starting, when the profile doesn't show anything yet.
                if (shownScreen == DiscordScreen.VIDEO && context !is DiscordRPCService) return
            } else if (!updateOrder.tryApply(update)) {
                // The player was left or updated again while this was waiting for the thumbnail
                return
            }
            shownScreen = discordScreen
            // ANK <--

            // KMK -->
            val showProgress = connectionsPreferences.discordShowProgress().get()
            val showTimestamp = connectionsPreferences.discordShowTimestamp().get()

            val (title, state, imageUrl) = when (discordScreen) {
                DiscordScreen.VIDEO -> Triple(
                    playerData.animeTitle,
                    playerData.episodeNumber.takeIf { showProgress },
                    playerData.thumbnailUrl ?: discordScreen.imageUrl,
                )
                else -> Triple(
                    null,
                    context.getString(discordScreen.text),
                    discordScreen.imageUrl,
                )
            }

            val timestamps = if (showTimestamp) {
                when (discordScreen) {
                    DiscordScreen.VIDEO -> Activity.Timestamps(
                        start = playerData.startTimestamp ?: since,
                        end = playerData.endTimestamp,
                    )
                    else -> Activity.Timestamps(start = sinceTime)
                }
            } else {
                null
            }
            // KMK <--

            updateDiscordRPC(
                context = context,
                discordScreen = discordScreen,
                // KMK -->
                title = title,
                state = state,
                imageUrl = imageUrl,
                timestamps = timestamps,
                // KMK <--
            )
        }

        private suspend fun updateDiscordRPC(
            context: Context,
            discordScreen: DiscordScreen,
            // KMK -->
            title: String? = null,
            state: String?,
            imageUrl: String,
            timestamps: Activity.Timestamps?,
            sinceTime: Long = since,
            appName: String = context.getString(R.string.app_name),
            // KMK <--
        ) {
            val customMessage = connectionsPreferences.discordCustomMessage().get()
            val showButtons = connectionsPreferences.discordShowButtons().get()
            val showDownloadButton = connectionsPreferences.discordShowDownloadButton().get()
            val showDiscordButton = connectionsPreferences.discordShowDiscordButton().get()

            val name = title ?: appName
            val details = customMessage.takeIf { it.isNotBlank() }
                ?: title
                ?: context.getString(discordScreen.details)

            // Build buttons only if needed
            val buttonLabels = mutableListOf<String>().apply {
                if (showButtons) {
                    if (showDownloadButton) add(context.getString(DOWNLOAD_BUTTON_LABEL_RES, appName))
                    if (showDiscordButton) add(DISCORD_BUTTON_LABEL)
                }
            }

            val buttonUrls = mutableListOf<String>().apply {
                if (showButtons) {
                    if (showDownloadButton) add(DOWNLOAD_BUTTON_URL)
                    if (showDiscordButton) add(DISCORD_BUTTON_URL)
                }
            }

            val metadata = if (buttonLabels.isNotEmpty()) {
                Activity.Metadata(buttonUrls = buttonUrls)
            } else {
                null
            }

            rpc?.updateRPC(
                activity = Activity(
                    name = name,
                    details = details,
                    state = state,
                    type = ActivityType.WATCHING.value,
                    timestamps = timestamps,
                    assets = Activity.Assets(
                        largeImage = "$MP_PREFIX$imageUrl",
                        smallImage = "$MP_PREFIX${DiscordScreen.APP.imageUrl}",
                        largeText = context.getString(
                            R.string.discord_status_description,
                            context.getString(discordScreen.details),
                            title ?: context.getString(discordScreen.text),
                        ),
                        smallText = context.getString(R.string.discord_app_description_anime),
                    ),
                    buttons = buttonLabels.takeIf { it.isNotEmpty() },
                    metadata = metadata,
                ),
                since = sinceTime,
            )
        }

        internal suspend fun setPlayerActivity(
            context: Context,
            playerData: PlayerData = PlayerData(),
            // ANK -->
            update: Long = newUpdate(),
            // ANK <--
        ) {
            // Early return if any required data is missing
            if (rpc == null) {
                Timber.tag(TAG).w("RPC client is null, skipping player activity update")
                return
            }

            if (playerData.thumbnailUrl == null || playerData.animeId == null) {
                Timber.tag(TAG).w("Missing required data for player activity: thumbnailUrl=${playerData.thumbnailUrl}, animeId=${playerData.animeId}")
                // ANK -->
                // The profile mustn't keep an earlier episode, or hold back the screens behind picture-in-picture
                setScreen(context, update = update, insteadOfEpisode = true)
                // ANK <--
                return
            }

            try {
                val categories = getCategories(playerData.animeId)
                val discordIncognito = isIncognito(categories, playerData.incognitoMode)

                val animeTitle = playerData.animeTitle.takeUnless { discordIncognito }
                val episodeNumber = getFormattedEpisodeNumber(context, playerData, discordIncognito)
                val (startTime, end) = getTimestamps(playerData)

                withIOContext {
                    val rpcExternalAsset = getRPCExternalAsset()
                    val animeThumbnail =
                        getDiscordThumbnail(rpcExternalAsset, playerData.thumbnailUrl, discordIncognito)

                    discordScope.launchIO {
                        setScreen(
                            context = context,
                            discordScreen = DiscordScreen.VIDEO,
                            playerData = playerData.copy(
                                animeTitle = animeTitle,
                                episodeNumber = episodeNumber,
                                thumbnailUrl = animeThumbnail,
                                startTimestamp = startTime,
                                endTimestamp = end,
                            ),
                            // ANK -->
                            update = update,
                            // ANK <--
                        )
                    }
                }
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Error setting player activity: ${e.message}")
            }
        }

        // Helper functions
        private suspend fun getCategories(id: Long): List<String> =
            Injekt.get<GetCategories>()
                .await(id)
                .map { it.id.toString() }
                .ifEmpty { listOf(UNCATEGORIZED_ID.toString()) }

        private fun isIncognito(categories: List<String>, incognitoMode: Boolean): Boolean {
            val discordIncognitoMode = connectionsPreferences.discordRPCIncognito().get()
            val incognitoCategories = connectionsPreferences.discordRPCIncognitoCategories().get()
            val incognitoCategory = categories.fastAny { it in incognitoCategories }
            return discordIncognitoMode || incognitoMode || incognitoCategory
        }

        private fun getFormattedEpisodeNumber(context: Context, playerData: PlayerData, discordIncognito: Boolean): String? {
            if (discordIncognito) return null

            val episodeNumber = playerData.episodeNumber ?: return null
            val episodeNumberDouble = episodeNumber.toDoubleOrNull()
            val useChapterTitles = connectionsPreferences.useChapterTitles().get()

            return when {
                useChapterTitles || episodeNumberDouble == null -> episodeNumber
                ceil(episodeNumberDouble) == floor(episodeNumberDouble) -> {
                    context.stringResource(AYMR.strings.notification_episodes_single, episodeNumberDouble.toInt())
                }
                else -> context.stringResource(AYMR.strings.notification_episodes_single, episodeNumber)
            }
        }

        private fun getTimestamps(playerData: PlayerData): Pair<Long?, Long?> =
            Pair(
                playerData.startTimestamp ?: System.currentTimeMillis(),
                playerData.endTimestamp,
            )

        private fun getRPCExternalAsset(): RPCExternalAsset {
            val connectionsManager: ConnectionsManager by injectLazy()
            val networkService: NetworkHelper by injectLazy()

            return RPCExternalAsset(
                applicationId = RICH_PRESENCE_APPLICATION_ID,
                token = connectionsPreferences.connectionsToken(connectionsManager.discord).get(),
                client = networkService.client,
                json = json,
            )
        }

        // ANK -->
        private val thumbnails = DiscordThumbnailCache(discordScope, THUMBNAIL_CACHE_SIZE)
        // ANK <--

        private suspend fun getDiscordThumbnail(
            rpcExternalAsset: RPCExternalAsset,
            thumbnailUrl: String?,
            incognito: Boolean,
        ): String? {
            if (incognito || thumbnailUrl == null) return null

            // ANK -->
            return thumbnails.get(thumbnailUrl) { requestDiscordThumbnail(rpcExternalAsset, thumbnailUrl) }
        }

        private suspend fun requestDiscordThumbnail(
            rpcExternalAsset: RPCExternalAsset,
            thumbnailUrl: String,
        ): String? {
            // ANK <--
            return try {
                rpcExternalAsset.getDiscordUri(thumbnailUrl)
                    ?.takeIf { !it.contains("external/Not Found") }
                    ?.let {
                        it.substringAfter("\"id\": \"")
                            .substringBefore("\"}")
                            .split(EXTERNAL_PREFIX)
                            .getOrNull(1)
                            ?.let { id -> "$EXTERNAL_PREFIX$id" }
                    }
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Error getting Discord URI: ${e.message}")
                null
            }
        }
    }
}
// <-- AM (DISCORD)
