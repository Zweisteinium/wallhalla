package wallhalla.seed

import meteordevelopment.meteorclient.events.world.ChunkDataEvent
import meteordevelopment.meteorclient.gui.GuiTheme
import meteordevelopment.meteorclient.gui.widgets.WLabel
import meteordevelopment.meteorclient.gui.widgets.WWidget
import meteordevelopment.meteorclient.systems.modules.Module
import meteordevelopment.meteorclient.utils.Utils
import meteordevelopment.orbit.EventHandler
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.chunk.ChunkAccess
import wallhalla.CATEGORY
import wallhalla.LOG
import java.util.concurrent.ForkJoinPool

private const val NETHER_CHUNKS = 200
private const val OVERWORLD_CHUNKS = 16

// half of the processor, so the game stays smooth
private val POOL = ForkJoinPool(Runtime.getRuntime().availableProcessors() / 2)

class SeedCracker : Module(CATEGORY, "seed-cracker", "Collects bedrock while you play and calculates the world seed from it. Visit the Nether and the Overworld, then press Calculate.") {
    private val nether = HashMap<ChunkPos, List<Block>>()
    private val overworld = HashMap<ChunkPos, List<Block>>()
    private var connection: ClientPacketListener? = null
    private var running = false
    private var seed: Long? = null
    private var label: WLabel? = null

    private val ready get() = nether.size == NETHER_CHUNKS && overworld.size == OVERWORLD_CHUNKS

    private val status get() = when {
        running -> "Calculating..."
        seed != null -> "Seed: $seed"
        ready -> "Ready"
        else -> "Nether ${nether.size}/$NETHER_CHUNKS, Overworld ${overworld.size}/$OVERWORLD_CHUNKS chunks"
    }

    override fun getInfoString() = status

    override fun getWidget(theme: GuiTheme): WWidget = theme.horizontalList().apply {
        label = add(theme.label(status)).expandX().widget()
        add(theme.button("Calculate")).widget().action = Runnable { if (ready && !running) calculate() }
        add(theme.button("Copy")).widget().action = Runnable { seed?.let { mc.keyboardHandler.clipboard = "$it" } }
    }

    override fun onActivate() {
        if (connection != mc.connection) {
            connection = mc.connection
            seed = null
            clear()
        }
        Utils.chunks().forEach(::collect)
    }

    private fun clear() {
        nether.clear()
        overworld.clear()
    }

    @EventHandler
    private fun onChunk(event: ChunkDataEvent) = collect(event.chunk)

    private fun collect(chunk: ChunkAccess) {
        when (mc.level!!.dimension()) {
            Level.NETHER -> if (nether.size < NETHER_CHUNKS) collect(chunk, 1..4, nether)
            Level.OVERWORLD -> if (overworld.size < OVERWORLD_CHUNKS) collect(chunk, OVERWORLD_Y..OVERWORLD_Y, overworld)
        }
    }

    private fun collect(chunk: ChunkAccess, heights: IntRange, into: HashMap<ChunkPos, List<Block>>) {
        val start = chunk.pos.worldPosition
        val blocks = BlockPos.betweenClosed(start.atY(heights.first), start.offset(15, 0, 15).atY(heights.last))
            .map { Block(it.x, it.y, it.z, chunk.getBlockState(it).`is`(Blocks.BEDROCK)) }
        // void and flat worlds have none there
        if (blocks.any { it.bedrock }) into[chunk.pos] = blocks
        label?.set(status)
    }

    private fun calculate() {
        running = true
        label?.set(status)
        val from = connection
        val netherBlocks = nether.values.flatten()
        val overworldBlocks = overworld.values.flatten()
        POOL.execute {
            val start = System.nanoTime()
            val found = crackSeed(netherBlocks, overworldBlocks)
            LOG.info("Seed of ${mc.currentServer?.ip}: $found, took ${(System.nanoTime() - start) / 1_000_000} ms")
            mc.execute {
                running = false
                if (connection == from) onResult(found)
                label?.set(status)
            }
        }
    }

    private fun onResult(found: Long?) {
        seed = found
        if (found != null) {
            info("Seed: $found")
        } else {
            clear()
            error("No seed fits. Collecting again, go somewhere else and press Calculate once more.")
        }
    }
}
