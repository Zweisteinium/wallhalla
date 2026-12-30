package wallhalla.recon

import meteordevelopment.meteorclient.MeteorClient.mc
import meteordevelopment.meteorclient.gui.GuiTheme
import meteordevelopment.meteorclient.gui.WindowScreen
import meteordevelopment.meteorclient.gui.widgets.WLabel
import meteordevelopment.meteorclient.gui.widgets.containers.WContainer
import meteordevelopment.meteorclient.utils.render.color.Color

private const val WIDTH = 300.0
private val LONG_WORD = Regex("""(\S{34})\S{3,}""")
private val RED = Color(255, 90, 90)
private val ANTI_CHEATS = setOf(
    "aac", "aac5", "anticheatreloaded", "grimac", "horizon", "intave", "karhu", "kauri", "lightanticheat", "matrix", "negativity",
    "nocheatplus", "polar", "spartan", "themis", "verus", "vulcan"
)

class ReconScreen(theme: GuiTheme, private val recon: Recon) : WindowScreen(theme, "Recon") {
    private var status: WLabel? = null

    override fun initWidgets() {
        val top = add(theme.horizontalList()).expandX().widget()
        status = top.add(theme.label(status())).expandX().widget()
        top.add(theme.button("Copy")).widget().action = Runnable { mc.keyboardHandler.clipboard = text() }

        val columns = add(theme.horizontalList()).widget()
        columns.spacing = 16.0
        for (groups in listOf(recon.serverGroups(), recon.contentGroups())) {
            val column = columns.add(theme.verticalList()).top().widget()
            groups.filter { it.rows.isNotEmpty() }.forEach { draw(column, it) }
        }
    }

    private fun draw(column: WContainer, group: Group) {
        column.add(theme.horizontalSeparator(group.title)).expandX().padTop(6.0)
        val table = column.add(theme.table()).expandX().widget()
        table.horizontalSpacing = 8.0
        group.rows.forEachIndexed { i, [label, value] ->
            if (group.list) {
                table.add(theme.label(label).color(if (label.lowercase() in ANTI_CHEATS) RED else theme.textColor()))
                table.add(theme.label(value).color(theme.textSecondaryColor())).expandCellX()
                if (i % 2 == 1) table.row()
            } else {
                table.add(theme.label(label).color(theme.textSecondaryColor())).top().minWidth(95.0)
                table.add(theme.label(LONG_WORD.replace(value, "$1..."), WIDTH)).expandCellX()
                table.row()
            }
        }
    }

    private fun status() = listOfNotNull(
        recon.tps?.let { "%.1f TPS".format(it) }, "${recon.ping} ms", "${mc.connection!!.onlinePlayers.size} online", recon.progress
    ).joinToString("  |  ")

    override fun tick() {
        super.tick()
        if (mc.connection != null) status?.set(status())
    }

    private fun text() = (recon.serverGroups() + recon.contentGroups()).filter { it.rows.isNotEmpty() }.joinToString("\n\n") { group ->
        group.title + group.rows.joinToString("") { [label, value] -> "\n  $label: $value".trimEnd(' ', ':') }
    }
}
