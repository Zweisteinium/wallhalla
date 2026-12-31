package wallhalla.modules

import meteordevelopment.meteorclient.events.game.OpenScreenEvent
import meteordevelopment.meteorclient.events.packets.PacketEvent
import meteordevelopment.meteorclient.events.world.TickEvent
import meteordevelopment.meteorclient.settings.BoolSetting
import meteordevelopment.meteorclient.settings.EnchantmentListSetting
import meteordevelopment.meteorclient.settings.IntSetting
import meteordevelopment.meteorclient.systems.modules.Module
import meteordevelopment.meteorclient.utils.player.InvUtils
import meteordevelopment.meteorclient.utils.world.BlockUtils
import meteordevelopment.orbit.EventHandler
import net.minecraft.client.gui.screens.inventory.MerchantScreen
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.network.protocol.game.ClientboundMerchantOffersPacket
import net.minecraft.sounds.SoundEvents
import net.minecraft.world.InteractionHand
import net.minecraft.world.entity.npc.villager.Villager
import net.minecraft.world.entity.npc.villager.VillagerProfession
import net.minecraft.world.item.Items
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.EntityHitResult
import net.minecraft.world.phys.Vec3
import wallhalla.CATEGORY
import wallhalla.debug

// no lectern = no job, new lectern = new job with new books. only works as long as nobody traded with him
class VillagerReroll : Module(CATEGORY, "villager-reroll", "Rerolls a librarian until he sells the book you want. Look at his lectern and turn it on.") {
    private val enchantments = settings.defaultGroup.add(
        EnchantmentListSetting.Builder().name("enchantments").description("Stops at any of these.").defaultValue(Enchantments.MENDING).build()
    )
    private val maxPrice = settings.defaultGroup.add(
        IntSetting.Builder().name("max-price").description("Most emeralds you want to pay.").defaultValue(20).range(1, 64).sliderRange(1, 64).build()
    )
    private val maxLevel = settings.defaultGroup.add(
        BoolSetting.Builder().name("max-level").description("Only the highest level, like Efficiency V.").defaultValue(true).build()
    )

    private var lectern = BlockPos.ZERO
    private var villager: Villager? = null
    private var rejected = false
    private var tries = 0
    private var wait = 0
    private var missing = 0

    override fun onActivate() {
        lectern = (mc.hitResult as? BlockHitResult)?.blockPos?.immutable() ?: BlockPos.ZERO
        villager = mc.level!!.getEntitiesOfClass(Villager::class.java, AABB(lectern).inflate(4.0)) { !it.isBaby }
            .minByOrNull { it.distanceToSqr(Vec3.atCenterOf(lectern)) }
        rejected = false
        tries = 0
        wait = 0
        missing = 0
        when {
            !mc.level!!.getBlockState(lectern).`is`(Blocks.LECTERN) -> stop("Look at the lectern first.")
            villager == null -> stop("No villager within 4 blocks of the lectern.")
        }
    }

    private fun stop(reason: String) {
        error(reason)
        toggle()
    }

    override fun getInfoString() = "$tries"

    @EventHandler
    private fun onTick(event: TickEvent.Pre) {
        val villager = villager!!
        if (villager.isRemoved) return stop("The villager is gone.")
        if (--wait > 0) return
        val librarian = villager.villagerData.profession().`is`(VillagerProfession.LIBRARIAN)
        val state = mc.level!!.getBlockState(lectern)
        when {
            state.`is`(Blocks.LECTERN) && rejected -> {
                InvUtils.swap(InvUtils.findFastestTool(state).slot(), false)
                BlockUtils.breakBlock(lectern, true)
            }
            state.`is`(Blocks.LECTERN) && librarian -> {
                mc.gameMode!!.interact(mc.player!!, villager, EntityHitResult(villager), InteractionHand.MAIN_HAND)
                // no answer = out of reach, so try again
                wait = 20
            }
            state.canBeReplaced() && !librarian -> placeLectern()
        }
    }

    private fun placeLectern() {
        val item = InvUtils.findInHotbar(Items.LECTERN)
        if (!item.found()) {
            if (++missing > 100) stop("No lectern in your hotbar. Stand closer to pick it up, or bring a few.")
            return
        }
        missing = 0
        if (BlockUtils.place(lectern, item, true, 0)) rejected = false
        wait = 5
    }

    @EventHandler
    private fun onOpenScreen(event: OpenScreenEvent) {
        if (event.screen is MerchantScreen) event.cancel()
    }

    @EventHandler
    private fun onReceive(event: PacketEvent.Receive) {
        val packet = event.packet as? ClientboundMerchantOffersPacket ?: return
        mc.execute { if (isActive) onOffers(packet) }
    }

    private fun onOffers(packet: ClientboundMerchantOffersPacket) {
        mc.player!!.closeContainer()
        if (packet.villagerXp > 0) return stop("Somebody already traded with him, so his books stay.")
        tries++
        wait = 0
        rejected = true
        for (offer in packet.offers) {
            val books = offer.result.get(DataComponents.STORED_ENCHANTMENTS) ?: continue
            for (enchantment in books.keySet()) {
                val level = books.getLevel(enchantment)
                val price = offer.costA.count
                val name = enchantment.value().description().string
                debug { "reroll $tries: $name $level for $price" }
                val wanted = enchantments.get().any { enchantment.`is`(it) } && (!maxLevel.get() || level == enchantment.value().maxLevel)
                if (!wanted || price > maxPrice.get()) continue
                info("Found $name $level for $price emeralds after $tries tries. Trade once to keep it.")
                mc.player!!.playSound(SoundEvents.PLAYER_LEVELUP, 1f, 1f)
                toggle()
                return
            }
        }
    }
}
