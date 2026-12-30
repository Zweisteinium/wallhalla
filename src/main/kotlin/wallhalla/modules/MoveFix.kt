package wallhalla.modules

import meteordevelopment.meteorclient.events.packets.PacketEvent
import meteordevelopment.meteorclient.systems.modules.Module
import meteordevelopment.orbit.EventHandler
import meteordevelopment.orbit.EventPriority
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket
import wallhalla.CATEGORY

// 26.3 kicks on 2 positions per client tick. Meteor's .vclip and Criticals send more, so fake a tick end in between
class MoveFix : Module(CATEGORY, "move-fix", "Stops the \"Invalid move player packet received\" kick from .vclip, Criticals and co.") {
    private var sentPosition = false

    override fun onActivate() {
        sentPosition = false
    }

    // lowest = after other modules changed or cancelled the packet
    @EventHandler(priority = EventPriority.LOWEST)
    private fun onSend(event: PacketEvent.Send) {
        val packet = event.packet
        if (packet is ServerboundClientTickEndPacket) sentPosition = false
        if (packet !is ServerboundMovePlayerPacket || !packet.hasPosition()) return
        if (sentPosition) event.sendSilently(ServerboundClientTickEndPacket.INSTANCE)
        sentPosition = true
    }
}
