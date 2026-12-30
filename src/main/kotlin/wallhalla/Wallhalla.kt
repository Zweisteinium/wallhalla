package wallhalla

import meteordevelopment.meteorclient.MeteorClient
import meteordevelopment.meteorclient.addons.MeteorAddon
import meteordevelopment.meteorclient.systems.modules.Category
import meteordevelopment.meteorclient.systems.modules.Modules
import wallhalla.modules.Clip
import wallhalla.modules.MoveFix
import wallhalla.modules.PlayerTracker

val CATEGORY = Category("Wallhalla")

class Wallhalla : MeteorAddon() {
    override fun onInitialize() {
        Modules.get().add(Clip())
        Modules.get().add(MoveFix())
        Modules.get().add(PlayerTracker())
        MeteorClient.EVENT_BUS.subscribe(WaypointExtras)
    }

    override fun onRegisterCategories() = Modules.registerCategory(CATEGORY)

    override fun getPackage() = "wallhalla"
}
