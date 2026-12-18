// ANK -->
package eu.kanade.tachiyomi.data.connections.discord

/**
 * What the app's player shows, kept so Rich Presence can show it again after a start or restart: the player's own
 * update is dropped while the service isn't running.
 *
 * The player's updates are numbered here, under the same lock as [forRestart], so a start or restart either sees
 * an update or comes before it, and then the update's higher number replaces what the restart shows.
 */
internal class RememberedPlayer(private val order: PresenceUpdateOrder) {
    private var playerData: PlayerData? = null

    /** Numbers an update of the player and remembers [playerData], which is null when the player is left. */
    @Synchronized
    fun next(playerData: PlayerData?): Long {
        this.playerData = playerData
        return order.next()
    }

    /**
     * The remembered episode, or null for the last screen, with a new number. The new connection shows nothing yet,
     * so the restart must not lose to an update shown before it, such as a tab next to the player in split screen.
     * Leaving the player or a newer player update is numbered after it and still wins.
     */
    @Synchronized
    fun forRestart(): Pair<PlayerData?, Long> = playerData to order.next()
}
// ANK <--
