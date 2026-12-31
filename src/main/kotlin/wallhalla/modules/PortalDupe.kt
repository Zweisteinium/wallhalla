package wallhalla.modules

import meteordevelopment.meteorclient.events.render.Render3DEvent
import meteordevelopment.meteorclient.events.world.TickEvent
import meteordevelopment.meteorclient.renderer.ShapeMode
import meteordevelopment.meteorclient.systems.modules.Module
import meteordevelopment.meteorclient.utils.player.InvUtils
import meteordevelopment.meteorclient.utils.render.color.Color
import meteordevelopment.meteorclient.utils.world.BlockUtils
import meteordevelopment.orbit.EventHandler
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.item.BlockItem
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.FallingBlock
import wallhalla.CATEGORY
import wallhalla.debug
import kotlin.math.abs

private const val PORTAL_TOP = 0.75
private const val SEARCH = 5
private val GREEN = Color(90, 255, 90)

// a falling block that touches an End portal and lands in the same tick goes through and still drops here.
// so it has to be fast enough to cross the portal at once, only some heights work out. same as in FallingBlockEntity
private val HEIGHTS = (1..120).filter { height ->
    var y = height.toDouble()
    var speed = 0.0
    while (y >= PORTAL_TOP) {
        speed += 0.04
        y -= speed
        speed *= 0.98
    }
    y <= 0
}

class PortalDupe : Module(CATEGORY, "portal-dupe", "Doubles falling blocks with an End portal: sand, concrete powder, anvils, the dragon egg.") {
    private var spots = emptyList<BlockPos>()
    private var ticks = 0

    override fun onActivate() {
        ticks = 0
        spots = emptyList()
        info("Go ${HEIGHTS[0]} blocks above the portal to a green box and hold what you want to double. The portal needs a solid block right below it, the exit portal in the End already has that.")
    }

    @EventHandler
    private fun onTick(event: TickEvent.Pre) {
        // once per second: servers reject some of it when it goes faster, and the client then shows an empty hand
        if (ticks++ % 20 != 0) return
        spots = findSpots()
        if (!isFalling(mc.player!!.mainHandItem)) return
        val spot = spots.find { mc.player!!.isWithinBlockInteractionRange(it, 0.0) && BlockUtils.canPlace(it) } ?: return
        debug { "dupe ${mc.player!!.mainHandItem} at $spot" }
        BlockUtils.place(spot, InvUtils.findInHotbar { it == mc.player!!.mainHandItem }, true, 0)
    }

    private fun isFalling(stack: ItemStack) = (stack.item as? BlockItem)?.block is FallingBlock

    private fun findSpots(): List<BlockPos> {
        val level = mc.level!!
        val around = mc.player!!.blockPosition()
        return BlockPos.betweenClosed(around.offset(-SEARCH, -HEIGHTS.last(), -SEARCH), around.offset(SEARCH, 0, SEARCH)).asSequence()
            .filter { level.getBlockState(it).`is`(Blocks.END_PORTAL) && level.getBlockState(it.below()).isFaceSturdy(level, it.below(), Direction.UP) }
            .map { it.immutable() }
            .flatMap { portal -> HEIGHTS.map(portal::above) }
            .filter { abs(it.y - around.y) <= SEARCH }
            .toList()
    }

    @EventHandler
    private fun onRender(event: Render3DEvent) {
        for (spot in spots) event.renderer.box(spot, Color(GREEN).a(40), GREEN, ShapeMode.Both, 0)
    }
}
