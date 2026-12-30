package wallhalla

import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent
import meteordevelopment.meteorclient.events.render.Render3DEvent
import meteordevelopment.meteorclient.settings.BoolSetting
import meteordevelopment.meteorclient.systems.modules.Modules
import meteordevelopment.meteorclient.systems.modules.render.WaypointsModule
import meteordevelopment.meteorclient.systems.waypoints.Waypoint
import meteordevelopment.meteorclient.systems.waypoints.Waypoints
import meteordevelopment.meteorclient.utils.player.PlayerUtils
import meteordevelopment.orbit.EventHandler
import net.minecraft.client.Minecraft
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.world.phys.Vec3

private const val RESPAWN = "Respawn"

// extra toggles inside Meteor's own Waypoints module
object WaypointExtras {
    private val module = Modules.get().get(WaypointsModule::class.java)!!
    private val group = module.settings.createGroup("Wallhalla")
    private val beams = group.add(
        BoolSetting.Builder().name("beams").description("Shows every waypoint as a beam.").defaultValue(false).build()
    )
    private val respawnPoint = group.add(
        BoolSetting.Builder().name("respawn-point").description("Keeps a waypoint at your bed or respawn anchor.").defaultValue(false).build()
    )

    @EventHandler
    private fun onRender3D(event: Render3DEvent) {
        if (!module.isActive || !beams.get()) return
        for (waypoint in Waypoints.get()) {
            if (!waypoint.visible.get() || !Waypoints.checkDimension(waypoint)) continue
            val pos = Vec3.atBottomCenterOf(waypoint.getPos())
            if (horizontalDistance(pos) <= waypoint.maxVisible.get()) event.beam(pos, waypoint.color.get())
        }
    }

    // server never sends the bed pos, only this msg. so take where we stand
    @EventHandler
    private fun onMessage(event: ReceiveMessageEvent) {
        val key = (event.message.contents as? TranslatableContents)?.key
        if (key != "block.minecraft.set_spawn" || !respawnPoint.get()) return
        Waypoints.get().get(RESPAWN)?.let { Waypoints.get().remove(it) }
        Waypoints.get().add(
            Waypoint.Builder().name(RESPAWN).icon("star").dimension(PlayerUtils.getDimension())
                .pos(Minecraft.getInstance().player!!.blockPosition()).build()
        )
    }
}
