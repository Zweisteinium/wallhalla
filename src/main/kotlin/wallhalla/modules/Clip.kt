package wallhalla.modules

import meteordevelopment.meteorclient.events.world.TickEvent
import meteordevelopment.meteorclient.settings.KeybindSetting
import meteordevelopment.meteorclient.systems.modules.Module
import meteordevelopment.orbit.EventHandler
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import wallhalla.CATEGORY
import wallhalla.debug
import kotlin.math.abs
import kotlin.math.floor

// 5 move packets per server tick are good for 22 blocks
private const val MAX = 22.0

// up/down: server only checks walls sideways, y is free
// forward: touching a solid entity (= boat) turns the sideways check off too. no boat = up, over the wall, down
class Clip : Module(CATEGORY, "clip", "Takes you through walls, floors and ceilings to the next safe spot. Turn it on and set the keys.") {
    private val steps = ArrayDeque<Vec3>()
    private var expected: Vec3? = null
    private var wait = 0

    init {
        key("up-key", "Through the ceiling.") { vertical(1) }
        key("down-key", "Through the floor.") { vertical(-1) }
        key("forward-key", "Past the wall you look at. On a boat straight through, else over or under it.", ::forward)
    }

    private fun key(name: String, description: String, action: () -> Unit) {
        settings.defaultGroup.add(KeybindSetting.Builder().name(name).description(description).action {
            if (mc.gui.screen() == null && steps.isEmpty()) {
                if (mc.player!!.isPassenger) error("Get off first.") else action()
            }
        }.build())
    }

    override fun onActivate() {
        steps.clear()
        expected = null
    }

    private fun vertical(direction: Int) {
        val spot = heights(direction).dropWhile { isFree(it) }.firstOrNull { isSafe(it) }
        if (spot == null) error("No safe spot within ${MAX.toInt()} blocks.") else steps += spot
    }

    private fun forward() {
        val player = mc.player!!
        val look = Vec3.directionFromRotation(0f, player.yRot)
        val spots = generateSequence(0.25) { it + 0.25 }
            .takeWhile { it <= MAX }
            .map { player.position().add(look.scale(it)) }
            // blocks only, else the boat counts as the wall
            .dropWhile { mc.level!!.noBlockCollision(player, boxAt(it)) }
            .flatMap { spot -> listOf(0.0, 0.5, 1.0, -0.5, -1.0).map { Vec3(spot.x, floor(player.y) + it, spot.z) } }
            .filter { isSafe(it) && it.distanceTo(player.position()) <= MAX }
        val onBoat = !mc.level!!.noEntityCollision(player, player.boundingBox)
        val path = if (onBoat) spots.firstOrNull()?.let { listOf(it) } else around(spots)
        if (path == null) error("No way past the wall within ${MAX.toInt()} blocks." + if (onBoat) "" else " Try it standing on a boat.")
        else steps += path
    }

    private fun around(spots: Sequence<Vec3>): List<Vec3>? {
        val ways = (heights(1) + heights(-1)).filter { isFree(it) }.sortedBy { abs(it.y - mc.player!!.y) }.toList()
        return spots.firstNotNullOfOrNull { spot ->
            ways.firstOrNull { abs(it.y - spot.y) <= MAX && isClear(boxAt(it).expandTowards(spot.x - it.x, 0.0, spot.z - it.z)) }
                ?.let { listOf(it, Vec3(spot.x, it.y, spot.z), spot) }
        }
    }

    private fun heights(direction: Int): Sequence<Vec3> {
        val start = mc.player!!.position()
        return generateSequence(floor(start.y) + direction * 0.5) { it + direction * 0.5 }
            .takeWhile { abs(it - start.y) <= MAX }
            .map { Vec3(start.x, it, start.z) }
    }

    // one step every 3 ticks, so the packets of two steps never land in the same server tick
    @EventHandler
    private fun onTick(event: TickEvent.Pre) {
        val player = mc.player!!
        if (expected?.let { it.distanceTo(player.position()) > 1 } == true) {
            error("The server put you back.")
            debug { "clip expected $expected but at ${player.position()}" }
            onActivate()
        }
        if (steps.isNotEmpty()) player.setDeltaMovement(0.0, 0.0, 0.0)
        if (--wait > 0) return
        wait = 3
        expected = steps.removeFirstOrNull()?.also(::move)
    }

    // 26.3 kicks on 2 positions per client tick, so end the tick after each one
    private fun move(target: Vec3) {
        val player = mc.player!!
        debug { "clip ${player.position()} -> $target" }
        repeat((player.position().distanceToSqr(target) / 99).toInt()) {
            player.connection.send(ServerboundMovePlayerPacket.StatusOnly(false, false))
        }
        send(target)
        // going up a tiny bit resets the fall distance, else a long way down kills you
        if (target.y < player.y) send(target.add(0.0, 0.01, 0.0))
        player.setDeltaMovement(0.0, 0.0, 0.0)
        player.setPos(target)
    }

    private fun send(pos: Vec3) {
        mc.player!!.connection.send(ServerboundMovePlayerPacket.Pos(pos, false, false))
        mc.player!!.connection.send(ServerboundClientTickEndPacket.INSTANCE)
    }

    private fun boxAt(pos: Vec3): AABB = mc.player!!.let { it.boundingBox.move(pos.subtract(it.position())) }

    private fun isFree(pos: Vec3) = mc.level!!.noCollision(mc.player!!, boxAt(pos))

    private fun isClear(box: AABB) = mc.level!!.noCollision(mc.player!!, box) && !mc.level!!.containsAnyLiquid(box)

    private fun isSafe(pos: Vec3): Boolean {
        val below = boxAt(pos.add(0.0, -0.1, 0.0))
        return isFree(pos) && !mc.level!!.noBlockCollision(mc.player!!, below) && !mc.level!!.containsAnyLiquid(below)
    }
}
