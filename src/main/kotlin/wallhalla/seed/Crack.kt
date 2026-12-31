package wallhalla.seed

import net.minecraft.world.level.levelgen.PositionalRandomFactory
import net.minecraft.world.level.levelgen.XoroshiroRandomSource
import java.util.stream.IntStream
import java.util.stream.LongStream
import kotlin.jvm.optionals.getOrNull

const val OVERWORLD_Y = -60
private const val FLOOR = "minecraft:bedrock_floor"

private const val HALF = 1 shl 24
private const val HALF_MASK = HALF - 1
private const val MASK = (1L shl 48) - 1
private const val MULTIPLIER = 0x5DEECE66DL
private const val INVERSE = 0xDFE05BCB1365L

// players break bedrock or build with it, so nothing has to fit completely
private const val WRONG = 0.1
private const val SAMPLE = 100

// close to 0 0 there are thousands, cause mirrored positions have similar hashes. more only make it slower
private const val PAIRS = 300

class Block(val x: Int, val y: Int, val z: Int, val bedrock: Boolean)

// the random number of this block was in min until min + width
private class Clue(val hash: Long, val min: Int, val width: Int) {
    fun fits(state: Long) = (next(state xor hash) ushr 24).toInt() - min in 0..<width
}

// two blocks whose upper hash halves are the same: the upper half of the seed cancels out when you subtract their random numbers
private class CluePair(a: Clue, b: Clue) {
    private val lowA = a.hash.toInt() and HALF_MASK
    private val lowB = b.hash.toInt() and HALF_MASK
    // the topmost bit may differ, that always adds the same
    private val offset = b.min + b.width - a.min + (((a.hash xor b.hash) ushr 24).toInt() and HALF / 2)
    val width = a.width + b.width

    fun fits(low: Int) = (carry(low xor lowA) - carry(low xor lowB) + offset and HALF_MASK) < width

    private fun carry(low: Int) = ((low * MULTIPLIER + 11) ushr 24).toInt()
}

// java.util.Random, which only the Nether still uses
private fun next(state: Long) = state * MULTIPLIER + 11 and MASK

private fun previous(state: Long) = (state - 11) * INVERSE and MASK

// The bedrock floor of the Nether gives the lower 48 bits, in two halves of 2^24 tries each instead of all 2^48 at once.
// The upper 16 bits don't matter there, so those come from the Overworld.
fun crackSeed(nether: List<Block>, overworld: List<Block>): Long? {
    val clues = nether.mapNotNull(::clue).sortedBy { it.width }
    val pairs = clues.groupBy { (it.hash ushr 24).toInt() and HALF_MASK / 2 }.values
        .flatMap { same -> same.flatMapIndexed { i, a -> same.drop(i + 1).map { CluePair(a, it) } } }
        .shuffled().sortedBy { it.width }.take(PAIRS).toTypedArray()
    val lows = IntStream.range(0, HALF).parallel().filter { low -> mostFit(pairs) { it.fits(low) } }.toArray()

    val sample = clues.take(SAMPLE).toTypedArray()
    // neighbours fit almost as well, so one of them is enough to find the upper half
    val bestFirst = lows.groupBy { low -> pairs.count { !it.fits(low) } }.toSortedMap().values.flatten().distinctBy { it ushr 6 }
    val high = bestFirst.firstNotNullOfOrNull { low ->
        IntStream.range(0, HALF).parallel().filter { high -> mostFit(sample) { it.fits(state(high, low)) } }.boxed().findAny().getOrNull()
    } ?: return null
    // a different lower half can make up for a wrong topmost bit, that still fits 94 %
    val state = lows.flatMap { listOf(state(high, it), state(high xor HALF / 2, it)) }
        .filter { state -> mostFit(sample) { it.fits(state) } }.maxBy { state -> clues.count { it.fits(state) } }

    return addUpperBits(seedsOf(state xor MULTIPLIER).flatMap { seedsOf(it xor FLOOR.hashCode().toLong()) }, overworld)
}

private fun state(high: Int, low: Int) = high.toLong() shl 24 or low.toLong()

private inline fun <T> mostFit(all: Array<T>, fits: (T) -> Boolean): Boolean {
    var wrong = (all.size * WRONG).toInt()
    for (one in all) if (!fits(one) && --wrong < 0) return false
    return true
}

// bedrock gets rarer from y 1 to 4: 80, 60, 40, 20 %. only the rarer half says enough
private fun clue(block: Block): Clue? {
    val edge = HALF / 5 * (5 - block.y)
    return when {
        block.bedrock && block.y > 2 -> Clue(hash(block), 0, edge)
        !block.bedrock && block.y < 3 -> Clue(hash(block), edge, HALF - edge)
        else -> null
    }
}

// Mth.getSeed
private fun hash(block: Block): Long {
    val i = (block.x * 3129871).toLong() xor block.z * 116129781L xor block.y.toLong()
    return i * i * 42317861 + i * 11 shr 16 and MASK
}

// all seeds whose nextLong ends with these 48 bits
private fun seedsOf(nextLong: Long) = LongStream.range(0, 1 shl 16).map { previous((nextLong and 0xFFFFFFFF shl 16) or it) }
    .filter { ((it ushr 16 shl 32) + (next(it) ushr 16).toInt() xor nextLong) and MASK == 0L }
    .map { previous(it) xor MULTIPLIER }.toArray().toList()

private fun addUpperBits(lowers: List<Long>, overworld: List<Block>): Long? {
    val [bedrock, holes] = overworld.partition { it.bedrock }
    return lowers.flatMap { lower -> List(1 shl 16) { it.toLong() shl 48 or lower } }.parallelStream().filter { seed ->
        val floor = floor(seed)
        // players can break bedrock but not place it
        bedrock.all { floor.isBedrock(it) }
    }.toList().minByOrNull { seed ->
        val floor = floor(seed)
        holes.count { floor.isBedrock(it) }
    }
}

private fun floor(seed: Long) = XoroshiroRandomSource(seed).forkPositional().fromHashOf(FLOOR).forkPositional()

private fun PositionalRandomFactory.isBedrock(block: Block) = at(block.x, block.y, block.z).nextFloat() < 0.2f
