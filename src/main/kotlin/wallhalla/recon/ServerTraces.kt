package wallhalla.recon

import meteordevelopment.meteorclient.events.packets.PacketEvent
import meteordevelopment.orbit.EventHandler
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.protocol.common.ClientboundPingPacket
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket
import net.minecraft.network.protocol.configuration.ClientboundRegistryDataPacket
import net.minecraft.network.protocol.configuration.ClientboundSelectKnownPacks
import net.minecraft.network.protocol.game.ClientboundLoginPacket
import net.minecraft.network.protocol.game.ClientboundStartConfigurationPacket
import net.minecraft.network.protocol.game.ClientboundUpdateAdvancementsPacket
import net.minecraft.network.protocol.login.ServerboundHelloPacket
import wallhalla.debug
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

// most of it only comes while joining, so this always listens
object ServerTraces {
    val channels: MutableSet<String> = ConcurrentHashMap.newKeySet()
    // name -> version
    val packs = ConcurrentHashMap<String, String>()
    // registry -> everything in it that isn't vanilla
    val content = ConcurrentHashMap<String, List<String>>()
    val advancements: MutableSet<String> = ConcurrentHashMap.newKeySet()
    val resourcePacks: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val seen: MutableSet<String> = ConcurrentHashMap.newKeySet()
    private val pings = CopyOnWriteArrayList<Int>()
    var version: String? = null
        private set
    var viaVersion: String? = null
        private set
    var login: ClientboundLoginPacket? = null
        private set

    @EventHandler
    private fun onSend(event: PacketEvent.Send) {
        if (event.packet is ServerboundHelloPacket) clear()
    }

    @EventHandler
    private fun onReceive(event: PacketEvent.Receive) {
        when (val packet = event.packet) {
            // a proxy sends you to another server
            is ClientboundStartConfigurationPacket -> clear()
            is ClientboundSelectKnownPacks -> {
                debug { "known packs ${packet.knownPacks}" }
                version = packet.knownPacks.find { it.isVanilla }?.version
                packet.knownPacks.filterNot { it.isVanilla }.forEach { packs[it.id] = it.version }
            }
            is ClientboundRegistryDataPacket -> {
                val custom = packet.entries.map { it.id }.filter { it.namespace != "minecraft" }
                if (custom.isNotEmpty()) content[packet.registry.identifier().path] = custom.map { it.toString() }
            }
            is ClientboundUpdateAdvancementsPacket -> advancements += packet.added.map { it.advancement.id.namespace }
            is ClientboundResourcePackPushPacket -> resourcePacks += packet.url
            is ClientboundLoginPacket -> {
                login = packet
                debug { "login $packet" }
                // the ones before are from the proxy or mods
                pings.clear()
            }
            is ClientboundPingPacket -> if (pings.size < 30) {
                pings += packet.id
                debug { "ping ${packet.id}" }
            }
        }
    }

    fun onPayload(data: FriendlyByteBuf) {
        val id = data.readIdentifier().toString()
        if (seen.add(id)) debug { "payload $id: ${data.toString(Charsets.UTF_8).take(500).replace(Regex("\\p{Cntrl}"), " ")}" }
        when (id) {
            "minecraft:register" -> channels += data.toString(Charsets.UTF_8).split('\u0000').filter { it.isNotEmpty() && !it.startsWith("minecraft:") }
            "vv:server_details" -> viaVersion = Regex(""""versionName":"([^"]+)"""").find(data.toString(Charsets.UTF_8))?.groupValues[1]
        }
    }

    private fun clear() {
        debug { "new server" }
        seen.clear()
        channels.clear()
        packs.clear()
        content.clear()
        advancements.clear()
        resourcePacks.clear()
        pings.clear()
        version = null
        viaVersion = null
    }

    // anti-cheats number their pings, everyone in their own way. sampled by LiquidBounce on real servers
    fun antiCheat(): String? {
        if (pings.size < 5) return null
        val steps = pings.take(5).zipWithNext { a, b -> b - a }
        fun counts(step: Int) = steps.drop(1).all { it == step }
        return when {
            pings[0] == 0 && steps[0] == -1 && counts(-1) -> "Grim"
            pings[1] in -32768..-32700 && steps[0] != 1 && counts(1) -> "Vulcan"
            pings[0] == -32767 && pings[1] in -3000..-2995 && counts(-1) -> "Karhu"
            pings.take(5).all { it < -32768 } && steps.distinct().size > 1 -> "Intave"
            else -> "Unknown, but something sends pings"
        }
    }
}
