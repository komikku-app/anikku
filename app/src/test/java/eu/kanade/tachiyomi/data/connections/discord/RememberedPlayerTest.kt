// ANK -->
package eu.kanade.tachiyomi.data.connections.discord

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class RememberedPlayerTest {

    private val order = PresenceUpdateOrder()
    private val remembered = RememberedPlayer(order)

    private val episode1 = PlayerData(animeId = 1, episodeNumber = "1", thumbnailUrl = "https://example.com/1.jpg")
    private val episode2 = PlayerData(animeId = 1, episodeNumber = "2", thumbnailUrl = "https://example.com/1.jpg")

    @Test
    fun `a restart shows the last screen when the player was never opened`() {
        val (player, update) = remembered.forRestart()

        player shouldBe null
        order.tryApply(update) shouldBe true
    }

    @Test
    fun `a restart shows the latest episode`() {
        remembered.next(episode1)
        remembered.next(episode2)

        remembered.forRestart().first shouldBe episode2
    }

    @Test
    fun `a restart shows the episode even after a newer screen was shown`() {
        val playing = remembered.next(episode1)
        order.tryApply(playing) shouldBe true
        // A tab next to the player in split screen
        order.tryApply(order.next()) shouldBe true

        val (player, restart) = remembered.forRestart()

        player shouldBe episode1
        order.tryApply(restart) shouldBe true
    }

    @Test
    fun `a restart after leaving the player shows the last screen with a new number`() {
        remembered.next(episode1)
        val leaving = remembered.next(null)
        order.tryApply(leaving) shouldBe true

        val (player, update) = remembered.forRestart()

        player shouldBe null
        order.tryApply(update) shouldBe true
    }

    @Test
    fun `the player's numbers follow the other updates`() {
        val screen = order.next()
        val playing = remembered.next(episode1)

        order.tryApply(playing) shouldBe true
        order.tryApply(screen) shouldBe false
    }

    @Test
    fun `an episode shown again after a restart doesn't replace leaving the player`() {
        remembered.next(episode1)
        // The service restarts and reads the episode, then the player is left before it's shown again
        val (_, restart) = remembered.forRestart()
        val leaving = remembered.next(null)

        order.tryApply(leaving) shouldBe true
        order.tryApply(restart) shouldBe false
    }

    @Test
    fun `an episode shown again after a restart works when it was already shown before`() {
        val playing = remembered.next(episode1)
        order.tryApply(playing) shouldBe true

        order.tryApply(remembered.forRestart().second) shouldBe true
    }

    @Test
    fun `the player's update wins over a restart that saw nothing yet`() {
        // The service starts before the player's update is numbered: the screen it shows is older
        val (player, restart) = remembered.forRestart()
        val playing = remembered.next(episode1)

        player shouldBe null
        order.tryApply(restart) shouldBe true
        order.tryApply(playing) shouldBe true
        // And if the restart's screen is ready only after the episode was shown, it's skipped
        order.tryApply(restart) shouldBe false
    }
}
// ANK <--
