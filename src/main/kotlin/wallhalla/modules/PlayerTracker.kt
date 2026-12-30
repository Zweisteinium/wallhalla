package wallhalla.modules

import io.netty.buffer.Unpooled
import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent
import meteordevelopment.meteorclient.events.packets.PacketEvent
import meteordevelopment.meteorclient.events.render.Render2DEvent
import meteordevelopment.meteorclient.events.render.Render3DEvent
import meteordevelopment.meteorclient.events.world.TickEvent
import meteordevelopment.meteorclient.renderer.ShapeMode
import meteordevelopment.meteorclient.renderer.text.TextRenderer
import meteordevelopment.meteorclient.settings.BoolSetting
import meteordevelopment.meteorclient.settings.IntSetting
import meteordevelopment.meteorclient.settings.KeybindSetting
import meteordevelopment.meteorclient.settings.StringListSetting
import meteordevelopment.meteorclient.systems.modules.Module
import meteordevelopment.meteorclient.utils.render.NametagUtils
import meteordevelopment.meteorclient.utils.render.color.Color
import meteordevelopment.orbit.EventHandler
import net.minecraft.core.BlockPos
import net.minecraft.network.FriendlyByteBuf
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.contents.TranslatableContents
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket
import net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket
import net.minecraft.resources.ResourceKey
import net.minecraft.world.entity.OwnableEntity
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.minecraft.world.waypoints.TrackedWaypoint
import org.joml.Vector3d
import wallhalla.CATEGORY
import wallhalla.beam
import wallhalla.beamPosition
import wallhalla.debug
import wallhalla.horizontalDistance
import wallhalla.positionHere
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val COORDS = Regex("""(-?\d{1,6})(?:\.\d+)?[ ,/:]+(-?\d{1,3})(?:\.\d+)?[ ,/:]+(-?\d{1,6})(?!\d)""")
private val CHAT = Regex("""^<(\w+)> (.*)|^(\w+) whispers to you: (.*)""")
private val DIMENSION_HINTS = mapOf(
    "advancements.story.enter_the_nether.title" to Level.NETHER,
    "advancements.nether.find_fortress.title" to Level.NETHER,
    "advancements.nether.find_bastion.title" to Level.NETHER,
    "advancements.nether.loot_bastion.title" to Level.NETHER,
    "advancements.story.enter_the_end.title" to Level.END,
    "advancements.end.kill_dragon.title" to Level.END,
    "advancements.adventure.sleep_in_bed.title" to Level.OVERWORLD
)

private val GREEN = Color(90, 255, 90)
private val YELLOW = Color(255, 220, 70)
private val GRAY = Color(190, 190, 190)

enum class Source(val label: String, val live: Boolean = false, val hint: Boolean = false) {
    SIGHT("in sight", live = true),
    LOCATOR("locator bar", live = true),
    LOCATOR_CHUNK("locator bar, ±8 blocks", live = true),
    TRIANGULATED("locator bar, triangulated", live = true),
    DIRECTION("locator bar, direction only, move sideways", live = true),
    LAST_SEEN("last seen"),
    PORTAL("took a portal"),
    DIED("died here"),
    FIGHT("was in a fight here"),
    CHAT("wrote it in chat"),
    ADVANCEMENT("advancement"),
    BOSS("boss sound"),
    PET("their pet", hint = true)
}

// direction = we only know the way there, pos is just a point on that line. pos null = only the dimension is known
class Trace(val source: Source, val dimension: ResourceKey<Level>, val pos: Vec3?, val direction: Boolean = false) {
    var time = System.currentTimeMillis()
    val age get() = (System.currentTimeMillis() - time) / 1000
}

private class Sighting(val from: Vec3, val direction: Vec3) {
    val time = System.currentTimeMillis()
}

class PlayerTracker : Module(CATEGORY, "player-tracker", "Marks players, even far away, from every trace the server sends.") {
    private val names = settings.defaultGroup.add(
        StringListSetting.Builder().name("players").description("Only track these. Empty = everyone.").build()
    )
    private val beams = settings.defaultGroup.add(
        BoolSetting.Builder().name("beams").description("Beams for players out of sight.").defaultValue(true).build()
    )
    private val maxAge = settings.defaultGroup.add(
        IntSetting.Builder().name("max-age").description("Hides markers older than this many minutes.")
            .defaultValue(30).min(1).sliderMax(120).build()
    )

    init {
        settings.defaultGroup.add(
            KeybindSetting.Builder().name("list-key").description("Lists in chat where everyone is.")
                .action { if (mc.gui.screen() == null) list() }.build()
        )
    }

    private val traces = HashMap<String, Trace>()
    private val sightings = HashMap<String, MutableList<Sighting>>()
    private val packets = ConcurrentLinkedQueue<Packet<*>>()
    private var visible = emptySet<String>()
    private var level: Level? = null

    override fun onActivate() {
        traces.clear()
        sightings.clear()
        packets.clear()
        visible = emptySet()
    }

    private fun put(name: String, trace: Trace) {
        if (name == mc.player!!.gameProfile.name) return
        if (names.get().isNotEmpty() && names.get().none { it.equals(name, true) } && trace.source != Source.BOSS) return
        val old = traces[name]
        if (old != null && (old.source.live && !trace.source.live || trace.source.hint && !old.source.hint)) return
        if (trace.source != Source.SIGHT && name in visible) return
        if (old?.source != trace.source) debug { "trace $name ${trace.source} ${trace.dimension.identifier()} ${trace.pos}" }
        traces[name] = trace
    }

    private fun name(id: UUID) = mc.connection?.getPlayerInfo(id)?.profile?.name

    // netty thread, so only collect here
    @EventHandler
    private fun onPacket(event: PacketEvent.Receive) {
        when (val packet = event.packet) {
            is ClientboundTrackedWaypointPacket -> packets += packet
            is ClientboundLevelEventPacket -> if (packet.isGlobalEvent) packets += packet
        }
    }

    @EventHandler
    private fun onTick(event: TickEvent.Post) {
        val level = mc.level ?: return
        updateSight(level)
        while (true) when (val packet = packets.poll() ?: break) {
            is ClientboundTrackedWaypointPacket -> onLocator(packet.waypoint, level.dimension())
            is ClientboundLevelEventPacket -> onBoss(packet, level.dimension())
        }
        if (mc.player!!.tickCount % 20 == 0) findPets(level)
    }

    private fun updateSight(level: Level) {
        val players = level.players().filter { it != mc.player && !it.isDeadOrDying }.associateBy { it.gameProfile.name }
        val gone = visible - players.keys
        visible = players.keys
        for ([name, player] in players) put(name, Trace(Source.SIGHT, level.dimension(), player.position()))
        for (name in gone) {
            val last = traces[name]?.takeIf { it.source == Source.SIGHT } ?: continue
            traces[name] = if (level == this.level) leftView(level, last.pos!!) else Trace(Source.LAST_SEEN, last.dimension, last.pos)
        }
        this.level = level
    }

    // gone while standing in a portal = we know where they come out
    private fun leftView(level: Level, pos: Vec3): Trace {
        val here = level.dimension()
        return when (level.getBlockState(BlockPos.containing(pos)).block) {
            Blocks.NETHER_PORTAL if here == Level.OVERWORLD -> Trace(Source.PORTAL, Level.NETHER, pos.multiply(0.125, 1.0, 0.125))
            Blocks.NETHER_PORTAL if here == Level.NETHER -> Trace(Source.PORTAL, Level.OVERWORLD, pos.multiply(8.0, 1.0, 8.0))
            Blocks.END_PORTAL if here == Level.OVERWORLD -> Trace(Source.PORTAL, Level.END, Vec3(100.5, 49.0, 0.5))
            else -> Trace(Source.LAST_SEEN, here, pos)
        }
    }

    // exact when close, only the chunk out of view, only an angle past 332 blocks. the types are private, hence the class names
    private fun onLocator(waypoint: TrackedWaypoint, dimension: ResourceKey<Level>) {
        val name = name(waypoint.id().left().orElse(null) ?: return) ?: return
        val data = FriendlyByteBuf(Unpooled.buffer()).also { waypoint.writeContents(it) }
        val type = waypoint.javaClass.simpleName
        if (type != "AzimuthWaypoint") sightings.remove(name)
        when (type) {
            "Vec3iWaypoint" -> put(name, Trace(Source.LOCATOR, dimension, Vec3(data.readVarInt() + 0.5, data.readVarInt().toDouble(), data.readVarInt() + 0.5)))
            "ChunkWaypoint" -> put(name, Trace(Source.LOCATOR_CHUNK, dimension, Vec3(data.readVarInt() * 16 + 8.0, mc.player!!.y, data.readVarInt() * 16 + 8.0)))
            "AzimuthWaypoint" -> put(name, triangulate(name, data.readFloat().toDouble(), dimension))
            else -> traces[name]?.takeIf { it.source.live && it.source != Source.SIGHT }?.let {
                traces[name] = Trace(Source.LAST_SEEN, it.dimension, it.pos, it.direction)
            }
        }
    }

    // two angles from two different spots cross where the player is
    private fun triangulate(name: String, angle: Double, dimension: ResourceKey<Level>): Trace {
        val now = Sighting(mc.player!!.position(), Vec3(-sin(angle), 0.0, cos(angle)))
        val old = sightings.getOrPut(name) { mutableListOf() }
        old.removeIf { now.time - it.time > 60_000 }
        fun cross(a: Vec3, b: Vec3) = a.x * b.z - a.z * b.x
        val best = old.maxByOrNull { abs(cross(now.direction, it.direction)) }
        old += now
        if (best != null) {
            val angleBetween = cross(now.direction, best.direction)
            val distance = cross(best.from.subtract(now.from), best.direction) / angleBetween
            // under ~2 degrees it's just noise
            if (abs(angleBetween) > 0.035 && distance > 0) {
                return Trace(Source.TRIANGULATED, dimension, now.from.add(now.direction.scale(distance)))
            }
        }
        return Trace(Source.DIRECTION, dimension, now.from.add(now.direction.scale(1000.0)), direction = true)
    }

    // wither spawn and dragon death go to everyone, faked to 32 blocks away but in the right direction
    private fun onBoss(packet: ClientboundLevelEventPacket, dimension: ResourceKey<Level>) {
        val name = when (packet.type) {
            1023 -> "Wither"
            1028 -> "Dragon"
            else -> return
        }
        val me = mc.player!!.position()
        val offset = Vec3.atCenterOf(packet.pos).subtract(me)
        // right on top of us = other dimension
        if (offset.length() < 3) return
        val far = offset.length() > 30
        put(name, Trace(Source.BOSS, dimension, me.add(if (far) offset.scale(30.0) else offset), direction = far))
    }

    private fun findPets(level: Level) {
        for (entity in mc.level!!.entitiesForRendering()) {
            val owner = (entity as? OwnableEntity)?.ownerReference?.uuid ?: continue
            put(name(owner) ?: continue, Trace(Source.PET, level.dimension(), entity.position()))
        }
    }

    @EventHandler
    private fun onMessage(event: ReceiveMessageEvent) {
        val contents = event.message.contents as? TranslatableContents
        val args = contents?.args?.map { (it as? Component)?.string ?: it.toString() }.orEmpty()
        when {
            contents == null -> onText(event.message.string)
            contents.key.startsWith("death.") -> onDeath(contents.key, args[0], args.getOrNull(1))
            contents.key.startsWith("chat.type.advancement.") -> {
                val dimension = keys(event.message).firstNotNullOfOrNull { DIMENSION_HINTS[it] } ?: return
                if (traces[args[0]]?.dimension != dimension) put(args[0], Trace(Source.ADVANCEMENT, dimension, null))
            }
            else -> onText(event.message.string)
        }
    }

    private fun keys(text: Component): List<String> = buildList {
        (text.contents as? TranslatableContents)?.let {
            add(it.key)
            it.args.filterIsInstance<Component>().forEach { arg -> addAll(keys(arg)) }
        }
        text.siblings.forEach { addAll(keys(it)) }
    }

    // melee = both are at the same spot, so one known position gives us the other
    private fun onDeath(key: String, victim: String, killer: String?) {
        fun fresh(name: String?) = traces[name]?.takeIf { it.pos != null && !it.direction && (it.source.live || it.age < 5) }
        val melee = killer != null && listOf("arrow", "trident", "thrown", "fireworks", "magic").none { it in key }
        val place = fresh(victim) ?: if (melee) fresh(killer) else null
        visible -= victim
        traces.remove(victim)
        if (place == null) return
        put(victim, Trace(Source.DIED, place.dimension, place.pos))
        if (melee && mc.connection!!.getPlayerInfo(killer) != null) put(killer, Trace(Source.FIGHT, place.dimension, place.pos))
    }

    private fun onText(text: String) {
        CHAT.find(text)?.let { match ->
            val name = match.groupValues[1] + match.groupValues[3]
            val message = match.groupValues[2] + match.groupValues[4]
            val [x, y, z] = COORDS.find(message)?.destructured ?: return
            // "12:30:45" is no position
            if (abs(x.toInt()) < 100 && abs(z.toInt()) < 100) return
            val dimension = when {
                message.contains("nether", true) -> Level.NETHER
                Regex("""\bend\b""", RegexOption.IGNORE_CASE) in message -> Level.END
                else -> Level.OVERWORLD
            }
            put(name, Trace(Source.CHAT, dimension, Vec3(x.toDouble(), y.toDouble(), z.toDouble())))
        }
    }

    private fun shown() = traces.entries.mapNotNull { [name, trace] ->
        val pos = trace.pos?.let { positionHere(it, trace.dimension) }
        if (pos == null || !trace.source.live && trace.age > maxAge.get() * 60) null else Triple(name, trace, pos)
    }.sortedBy { it.second.source }

    private fun color(source: Source) = if (source == Source.SIGHT) GREEN else if (source.live) YELLOW else GRAY

    @EventHandler
    private fun onRender3D(event: Render3DEvent) {
        for (player in mc.level!!.players()) {
            if (traces[player.gameProfile.name]?.source != Source.SIGHT || player == mc.player) continue
            val box = player.boundingBox.move(player.getPosition(event.tickDelta).subtract(player.position()))
            event.renderer.box(box, Color(GREEN).a(40), GREEN, ShapeMode.Both, 0)
        }
        if (!beams.get()) return
        for ([_, trace, pos] in shown()) if (trace.source != Source.SIGHT) event.beam(pos, color(trace.source), 0.2)
    }

    @EventHandler
    private fun onRender2D(event: Render2DEvent) {
        val text = TextRenderer.get()
        val used = mutableListOf<Vector3d>()
        for ([name, trace, pos] in shown()) {
            val spot = if (trace.source == Source.SIGHT) pos.add(0.0, 2.3, 0.0) else beamPosition(pos)
            val screen = Vector3d(spot.x, spot.y, spot.z)
            if (!NametagUtils.to2D(screen, 1.0, false)) continue
            while (used.any { abs(it.y - screen.y) < 20 && abs(it.x - screen.x) < 250 }) screen.y += 20
            used += Vector3d(screen)

            val label = buildString {
                append(name)
                if (trace.dimension != mc.level!!.dimension()) append(" (${trace.dimension.identifier().path})")
                if (!trace.direction) append(" ${horizontalDistance(pos).toInt()}m")
                if (trace.source != Source.SIGHT) append(", ${describe(name, trace)}")
            }
            NametagUtils.begin(screen, event.graphics)
            text.begin(event.graphics)
            text.render(label, -text.getWidth(label) / 2, 0.0, color(trace.source), true)
            text.end()
            NametagUtils.end(event.graphics)
        }
    }

    private fun list() {
        for ([name, trace] in traces.entries.sortedBy { it.value.age }) {
            val pos = trace.pos?.takeIf { !trace.direction }?.let { "${it.x.toInt()} ${it.y.toInt()} ${it.z.toInt()} " }.orEmpty()
            info("$name: $pos${trace.dimension.identifier().path}, ${describe(name, trace)}")
        }
        val unknown = mc.connection!!.onlinePlayers.map { it.profile.name }.filter { it !in traces && it != mc.player!!.gameProfile.name }
        if (unknown.isNotEmpty()) info("No trace yet: ${unknown.joinToString()}")
    }

    private fun describe(name: String, trace: Trace): String {
        val online = mc.connection?.getPlayerInfo(name) != null
        val label = if (trace.source == Source.LAST_SEEN && !online) "logged out here" else trace.source.label
        val age = if (trace.source.live) "" else if (trace.age < 60) " ${trace.age}s ago" else " ${trace.age / 60}min ago"
        return label + age
    }
}
