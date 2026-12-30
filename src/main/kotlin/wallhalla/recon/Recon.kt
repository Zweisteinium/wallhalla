package wallhalla.recon

import meteordevelopment.meteorclient.events.game.ReceiveMessageEvent
import meteordevelopment.meteorclient.events.packets.PacketEvent
import meteordevelopment.meteorclient.events.world.TickEvent
import meteordevelopment.meteorclient.gui.GuiThemes
import meteordevelopment.meteorclient.settings.BoolSetting
import meteordevelopment.meteorclient.systems.modules.Module
import meteordevelopment.meteorclient.utils.network.MeteorExecutor
import meteordevelopment.orbit.EventHandler
import net.minecraft.client.multiplayer.ClientPacketListener
import net.minecraft.network.protocol.game.ClientboundCommandSuggestionsPacket
import net.minecraft.network.protocol.game.ClientboundSetTimePacket
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket
import wallhalla.CATEGORY
import wallhalla.debug
import java.net.InetSocketAddress
import java.util.TreeMap

private const val ID = 7100
private const val MAX_COMMANDS = 100
private const val RUNNING = "This server is running "
private val NAME_VERSION = Regex("""^(\S+) version (\S+)""")
private val BUILT_IN = setOf("minecraft", "bukkit", "spigot", "paper", "purpur")
private val VANILLA_COMMANDS = """
    advancement attribute ban ban-ip banlist bossbar clear clone compute damage data datapack debug debugconfig defaultgamemode deop dialog
    difficulty effect enchant execute experience fetchprofile fill fillbiome forceload function gamemode gamerule give help item jfr kick kill
    list locate loot me msg op pardon pardon-ip particle perf place playsound posteffect random recipe reload return ride rotate save-all
    save-off save-on say schedule scoreboard seed setblock setidletimeout setworldspawn spawnpoint spectate spreadplayers stop stopsound
    stopwatch summon swing tag team teammsg teleport tell tellraw test tick time title tm tp transfer trigger version w waypoint weather
    whitelist worldborder xp
    ? about bukkit callback icanhasbukkit mspt paper pl plugins restart rl spigot timings tps ver server
""".trim().split(Regex("\\s+")).toSet()

// on = the window is open. closing it keeps what we know until you join another server
class Recon : Module(CATEGORY, "recon", "Opens a window with everything the server gives away: software, mods, plugins, commands, anti-cheat.") {
    private val pluginVersions = settings.defaultGroup.add(
        BoolSetting.Builder().name("plugin-versions").description("Asks /version for every plugin, one per second. Admins see that in the server log.").defaultValue(true).build()
    )

    // name -> version
    val plugins = TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER)
    // command -> what comes after it
    val commands = TreeMap<String, List<String>>()
    var servers = emptyList<String>()
        private set
    var software: String? = null
        private set
    var updates: String? = null
        private set
    var host: String? = null
        private set

    private val completions = ArrayDeque<String>()
    private val completed = mutableListOf<String>()
    private val questions = ArrayDeque<String>()
    private val beats = ArrayDeque<Long>()
    private var versionCommand: String? = null
    private var askedVersions = false
    private var wait = 0
    private var connection: ClientPacketListener? = null
    private var screen: ReconScreen? = null

    override fun onActivate() {
        if (mc.currentServer == null) {
            error("Only works on a server.")
            toggle()
            return
        }
        screen = null
        beats.clear()
        if (connection != mc.connection) reset()
    }

    private fun reset() {
        connection = mc.connection
        plugins.clear()
        commands.clear()
        servers = emptyList()
        software = null
        updates = null
        host = null
        questions.clear()
        completed.clear()
        completions.clear()
        // completing "/" gives all commands, "/version " all plugins and "/server " all servers of a proxy, without running anything
        completions += listOf("", "version ", "bukkit:version ", "ver ", "about ", "server ")
        versionCommand = null
        askedVersions = false
        val address = (connection!!.connection.remoteAddress as InetSocketAddress).address
        MeteorExecutor.execute { host = address.canonicalHostName.takeIf { it != address.hostAddress } }
        debug { "recon on ${mc.currentServer!!.ip}, brand ${connection!!.serverBrand()}" }
    }

    val progress get() = when {
        completions.isNotEmpty() -> "reading ${completions.size} commands"
        questions.isNotEmpty() -> "asking ${questions.size} versions"
        else -> null
    }

    // the server sends the time every 20 ticks
    val tps get() = if (beats.size < 2) null else minOf(20.0, (beats.size - 1) * 20e9 / (beats.last() - beats.first()))

    val ping get() = mc.connection?.getPlayerInfo(mc.player!!.uuid)?.latency ?: 0

    @EventHandler
    private fun onTick(event: TickEvent.Post) {
        if (screen == null) {
            screen = ReconScreen(GuiThemes.get(), this).also {
                it.onClosed { if (isActive) toggle() }
                mc.gui.setScreen(it)
            }
        }
        // one by one, cause the server only answers the latest. some don't answer at all
        if (--wait > 0) return
        val command = completions.removeFirstOrNull()
        if (command != null) {
            mc.connection!!.send(ServerboundCommandSuggestionPacket(ID + completed.size, "/$command"))
            completed += command
            wait = 5 + ping / 50
        } else if (!askedVersions) {
            askedVersions = true
            askVersions()
            screen!!.reload()
        }
    }

    private fun askVersions() {
        val command = versionCommand ?: return
        questions += command
        if (pluginVersions.get()) questions += plugins.keys.map { "$command $it" }
    }

    @EventHandler
    private fun onReceive(event: PacketEvent.Receive) {
        when (val packet = event.packet) {
            is ClientboundCommandSuggestionsPacket -> if (packet.id >= ID) {
                event.cancel()
                val names = packet.suggestions.map { it.text }
                mc.execute {
                    val command = completed.getOrNull(packet.id - ID) ?: return@execute
                    debug { "completed /$command: $names" }
                    onCompletion(command, names)
                    wait = 0
                    screen?.reload()
                }
            }
            is ClientboundSetTimePacket -> mc.execute { if (isActive) onBeat() }
        }
    }

    private fun onCompletion(command: String, names: List<String>) {
        when (command) {
            "" -> {
                if ("bukkit:version" in names) versionCommand = "bukkit:version"
                names.filter { ':' in it }.map { it.substringBefore(':') }.filter { it !in BUILT_IN }.forEach { plugins[it] = "" }
                val own = names.filter { ':' !in it && it !in VANILLA_COMMANDS }
                own.forEach { commands[it] = emptyList() }
                completions += own.take(MAX_COMMANDS).map { "$it " }
            }
            "server " -> servers = names
            // servers also list commands you can't use, so take one that answers
            "version ", "bukkit:version ", "ver ", "about " -> if (names.isNotEmpty()) {
                versionCommand = command.trim()
                // the command list only had them in lowercase
                names.forEach { plugins -= it; plugins[it] = "" }
            }
            else -> {
                val players = mc.connection!!.onlinePlayers.map { it.profile.name }.toSet()
                val [known, others] = names.partition { it in players }
                commands[command.trim()] = if (known.isEmpty()) others else others + "<player>"
            }
        }
    }

    // one command every 20 server ticks never gets you kicked for spam, even if the server lags
    private fun onBeat() {
        beats += System.nanoTime()
        if (beats.size > 10) beats.removeFirst()
        questions.removeFirstOrNull()?.let { mc.connection!!.sendCommand(it) }
    }

    @EventHandler
    private fun onMessage(event: ReceiveMessageEvent) {
        val text = event.message.string
        debug { "message while recon: $text" }
        val [name, version] = NAME_VERSION.find(text.removePrefix(RUNNING))?.destructured ?: run {
            if (text == "Checking version, please wait..." || text.startsWith("This server is not running any plugin")) event.cancel()
            return
        }
        when {
            text.startsWith(RUNNING) -> {
                software = "$name $version"
                updates = text.lines().getOrNull(1)?.trim(' ', '*')?.removePrefix("You are ")
            }
            name in plugins -> plugins[name] = version
            else -> return
        }
        event.cancel()
        screen?.reload()
    }
}
