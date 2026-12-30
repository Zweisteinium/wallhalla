package wallhalla.recon

import meteordevelopment.meteorclient.MeteorClient.mc
import net.minecraft.client.multiplayer.ServerData
import net.minecraft.network.chat.Component
import net.minecraft.server.permissions.Permissions
import net.minecraft.world.level.GameType
import java.util.TreeMap

private val BUNGEE = Regex("""^(.+) <- (.+)$""")
private val VELOCITY = Regex("""^(.+) \((.+)\)$""")
// parts of the loader itself
private val LOADER = setOf("minecraft", "vanilla", "c", "fabric", "forge", "neoforge", "bungeecord")
private val HOSTERS = mapOf(
    "your-server.de" to "Hetzner", "ovh." to "OVH", "contabo" to "Contabo", "yourvserver.net" to "netcup", "amazonaws.com" to "AWS",
    "googleusercontent.com" to "Google Cloud", "vultrusercontent.com" to "Vultr", "linode" to "Linode"
)

// list = many short entries, name and version
class Group(val title: String, val rows: List<Pair<String, String>>, val list: Boolean = false)

private fun group(title: String, vararg rows: Pair<String, String?>) =
    Group(title, rows.mapNotNull { [label, value] -> if (value.isNullOrBlank()) null else label to value })

@Suppress("RedundantNullableReturnType")
fun Recon.serverGroups(): List<Group> {
    val connection = mc.connection!!
    val server = mc.currentServer!!
    val login = ServerTraces.login!!
    val level = mc.level!!
    val brand = connection.serverBrand().orEmpty()
    val bungee = BUNGEE.find(brand)?.groupValues
    val velocity = VELOCITY.find(brand)?.groupValues
    // offline accounts get a version 3 id
    val realAccount = connection.localGameProfile.id.version() == 4
    val version = ServerTraces.viaVersion ?: ServerTraces.version.orEmpty()
    // null on 26.4.1 until you saw them in the server list
    val shown: Component? = server.version
    val message: Component? = server.motd
    val listed = server.state() != ServerData.State.INITIAL
    val players = connection.onlinePlayers.groupBy({ it.gameMode }, { it.profile.name })
    val hours = level.levelData.gameTime / 72_000

    return listOf(
        group(
            "Server",
            "Software" to (software ?: (bungee?.get(2) ?: velocity?.get(1) ?: brand).replaceFirstChar { it.uppercase() }),
            "Updates" to updates,
            "Minecraft" to if (ServerTraces.viaVersion != null) "$version, others through ViaVersion" else version,
            "Shown as" to shown?.string.takeIf { listed && it != version },
            "Message" to message?.string?.lines()?.joinToString(" / ") { it.trim() },
            "Address" to server.ip,
            "IP" to connection.connection.remoteAddress.toString().substringAfter('/'),
            "Hoster" to host?.let { name -> HOSTERS.entries.find { it.key in name }?.value ?: name.split('.').takeLast(2).joinToString(".") },
            "Host name" to host,
            "Proxy" to (bungee?.get(1) ?: velocity?.get(2) ?: if (realAccount && !login.onlineMode) "Yes, but it hides its name" else null),
            "Behind it" to servers.joinToString(),
            "Resource pack" to ServerTraces.resourcePacks.joinToString(),
            "Links" to connection.serverLinks().entries.joinToString { "${it.displayName().string} ${it.link}" }
        ),
        group(
            "Protection",
            "Anti-cheat" to (ServerTraces.antiCheat() ?: "None seen"),
            "Accounts" to if (realAccount) "Only real ones" else "Cracked ones too",
            "Chat" to if (login.enforcesSecureChat) "Must be signed" else "Unsigned is fine",
            "Your rights" to rights()
        ),
        group(
            "World",
            "Worlds" to login.levels.map { it.identifier().toString().removePrefix("minecraft:") }.sorted().joinToString(),
            "Difficulty" to listOfNotNull(
                level.difficulty.displayName.string, "locked".takeIf { level.levelData.isDifficultyLocked }, "hardcore".takeIf { login.hardcore }
            ).joinToString(),
            "Running for" to "${hours / 24}d ${hours % 24}h",
            "Spawn" to level.respawnData.pos().toShortString(),
            "Border" to if (level.worldBorder.size < 59_000_000) "%,.0f blocks wide".format(level.worldBorder.size) else null,
            "Distance" to "${login.chunkRadius} chunks view, ${login.simulationDistance} simulation"
        ),
        group(
            "Players",
            "Online" to "${connection.onlinePlayers.size} of ${login.maxPlayers}",
            *GameType.entries.filter { it != GameType.SURVIVAL }.map { it.name.lowercase().replaceFirstChar(Char::uppercase) to players[it]?.joinToString() }.toTypedArray(),
            "Bedrock" to connection.onlinePlayers.filter { it.profile.id.mostSignificantBits == 0L }.joinToString { it.profile.name }
        )
    )
}

fun Recon.contentGroups(): List<Group> {
    val mods = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
    val ids = buildSet {
        addAll(ServerTraces.channels)
        addAll(ServerTraces.advancements)
        ServerTraces.content.values.forEach(::addAll)
    }
    ids.map { it.substringBefore(':') }.filter { it !in LOADER && it !in plugins }.forEach { mods[it] = "" }
    for ([id, version] in ServerTraces.packs) if (id.startsWith("fabric-")) mods["fabric-api"] = "" else mods[id] = version

    val [plain, detailed] = commands.entries.partition { it.value.isEmpty() }
    return listOf(
        Group("Plugins (${plugins.size})", plugins.toList(), list = true),
        Group("Mods and data packs (${mods.size})", mods.toList(), list = true),
        Group("Own commands (${commands.size})", buildList {
            detailed.forEach { add("/${it.key}" to it.value.joinToString()) }
            if (plain.isNotEmpty()) add("Others" to plain.joinToString { "/${it.key}" })
        }),
        Group("Custom content", ServerTraces.content.toSortedMap().map { [registry, ids] -> registry.substringAfterLast('/') to ids.sorted().joinToString() }),
        group("Raw", "Channels" to ServerTraces.channels.filter { it.substringBefore(':') !in LOADER }.sorted().joinToString())
    )
}

private fun rights(): String {
    val permissions = mc.player!!.permissions()
    return when {
        permissions.hasPermission(Permissions.COMMANDS_OWNER) -> "Owner"
        permissions.hasPermission(Permissions.COMMANDS_ADMIN) -> "Admin"
        permissions.hasPermission(Permissions.COMMANDS_GAMEMASTER) -> "Gamemaster"
        permissions.hasPermission(Permissions.COMMANDS_MODERATOR) -> "Moderator"
        else -> "Normal player"
    }
}
