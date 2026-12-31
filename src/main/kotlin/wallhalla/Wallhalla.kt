package wallhalla

import meteordevelopment.meteorclient.MeteorClient
import meteordevelopment.meteorclient.addons.MeteorAddon
import meteordevelopment.meteorclient.systems.modules.Category
import meteordevelopment.meteorclient.systems.modules.Modules
import wallhalla.modules.Clip
import wallhalla.modules.MoveFix
import wallhalla.modules.PlayerTracker
import wallhalla.modules.PortalDupe
import wallhalla.modules.VillagerReroll
import wallhalla.recon.Recon
import wallhalla.recon.ServerTraces
import wallhalla.seed.SeedCracker

val CATEGORY = Category("Wallhalla")

class Wallhalla : MeteorAddon() {
    override fun onInitialize() {
        Modules.get().add(Clip())
        Modules.get().add(MoveFix())
        Modules.get().add(PlayerTracker())
        Modules.get().add(PortalDupe())
        Modules.get().add(Recon())
        Modules.get().add(SeedCracker())
        Modules.get().add(VillagerReroll())
        MeteorClient.EVENT_BUS.subscribe(ServerTraces)
        MeteorClient.EVENT_BUS.subscribe(WaypointExtras)
    }

    override fun onRegisterCategories() = Modules.registerCategory(CATEGORY)

    override fun getPackage() = "wallhalla"
}
