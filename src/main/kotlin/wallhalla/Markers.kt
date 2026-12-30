package wallhalla

import meteordevelopment.meteorclient.MeteorClient.mc
import meteordevelopment.meteorclient.events.render.Render3DEvent
import meteordevelopment.meteorclient.renderer.ShapeMode
import meteordevelopment.meteorclient.utils.render.color.Color
import net.minecraft.resources.ResourceKey
import net.minecraft.world.level.Level
import net.minecraft.world.phys.Vec3

// too far = not rendered, so pull the beam closer, same direction
private const val BEAM_DISTANCE = 60.0

// null = no way to get there from this dimension (End)
fun positionHere(pos: Vec3, dimension: ResourceKey<Level>): Vec3? {
    val here = mc.level!!.dimension()
    return when {
        here == dimension -> pos
        here == Level.NETHER && dimension == Level.OVERWORLD -> pos.multiply(0.125, 1.0, 0.125)
        here == Level.OVERWORLD && dimension == Level.NETHER -> pos.multiply(8.0, 1.0, 8.0)
        else -> null
    }
}

fun horizontalDistance(pos: Vec3) = pos.subtract(mc.player!!.position()).horizontalDistance()

fun beamPosition(pos: Vec3): Vec3 {
    val camera = mc.gameRenderer.mainCamera().position()
    val offset = pos.subtract(camera).multiply(1.0, 0.0, 1.0)
    return camera.add(offset.scale(minOf(1.0, BEAM_DISTANCE / offset.length())))
}

fun Render3DEvent.beam(pos: Vec3, color: Color, width: Double = 0.4) {
    // standing inside tints the whole screen
    if (horizontalDistance(pos) < 3) return
    val beam = beamPosition(pos)
    renderer.box(
        beam.x - width, beam.y - 500, beam.z - width, beam.x + width, beam.y + 500, beam.z + width,
        Color(color).a(90), color, ShapeMode.Both, 0
    )
}
