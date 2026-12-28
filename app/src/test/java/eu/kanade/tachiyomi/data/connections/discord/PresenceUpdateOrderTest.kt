// ANK -->
package eu.kanade.tachiyomi.data.connections.discord

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class PresenceUpdateOrderTest {

    private val order = PresenceUpdateOrder()

    @Test
    fun `updates that finish in order are all applied`() {
        val first = order.next()
        val second = order.next()

        order.tryApply(first) shouldBe true
        order.tryApply(second) shouldBe true
        order.tryApply(order.next()) shouldBe true
    }

    @Test
    fun `a player update that finishes after the player was left is skipped`() {
        val player = order.next()
        val leaving = order.next()

        order.tryApply(leaving) shouldBe true
        order.tryApply(player) shouldBe false

        // Returning to the player works again
        order.tryApply(order.next()) shouldBe true
    }

    @Test
    fun `an update that is never applied doesn't hold back an older one`() {
        val player = order.next()
        order.next()

        order.tryApply(player) shouldBe true
    }
}
// ANK <--
