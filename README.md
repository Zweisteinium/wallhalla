# Wallhalla

[Meteor](https://meteorclient.com) addon that goes through walls, senses players, scouts servers and cracks seeds. One jar for Minecraft **26.3**, **26.4** and **26.4.1**.

Only use it on servers that allow modded clients.

## Install

Put these into the `mods` folder of a Fabric instance:

- [Meteor Client](https://meteorclient.com) for your Minecraft version
- [Fabric Language Kotlin](https://modrinth.com/mod/fabric-language-kotlin) 1.14.4 or newer
- the [Wallhalla jar](../../releases/latest)

Right Shift opens Meteor, the modules are under **Wallhalla**.

## Clip

Turn it on and set the keys. Always takes you to the next safe spot: solid floor, no lava or water, max 22 blocks.

| Key | What it does |
|---|---|
| `up-key` | Through the ceiling |
| `down-key` | Through the floor, without fall damage |
| `forward-key` | Past the wall you look at. Goes over or under it, or straight through if you stand on a boat |

## Player Tracker

Marks every player, or just the ones you list. `list-key` lists them in chat. Only listens to what the server sends anyway.

Green = in sight, yellow = live from the locator bar, gray = old trace.

| Trace | What you get |
|---|---|
| In sight | Exact, up to the server's view distance. Set your render distance at least that high |
| Locator bar | Exact or ±8 blocks. Past 332 blocks only a direction: walk a bit sideways and it gets triangulated |
| Last seen / logged out | Where they left your view. If they stood in a portal, where they come out |
| Death message | Melee kill = both are at the same spot |
| Chat | Coordinates someone writes, Overworld unless they say nether or end |
| Advancement | Only the dimension, e.g. *We Need to Go Deeper* |
| Pets | Where their pet is |
| Wither spawn, dragon death | Direction, from any distance |

## Portal Dupe

Doubles falling blocks with an End portal: sand, gravel, concrete powder, anvils, the dragon egg. Shows green boxes where they have to be placed and places what you hold.

Easiest at the exit portal in the End: build up 29 blocks next to it, everything comes out at the world spawn. In a stronghold the portal needs a solid block right below it, there it comes out on the End platform.

Vanilla and Fabric servers only, Paper blocks it by default. Try it with sand first.

## Villager Reroll

Breaks and places a lectern until the librarian sells the book you want. Set `enchantments` and `max-price`, look at the lectern and turn it on. Then trade once, so he keeps it.

Lock him in next to the lectern, stand close and bring an axe. It walks to every lectern that drops and picks it up, a few spare ones still help. Doesn't work if somebody already traded with him.

## Recon

Opens a window with everything the server gives away. Fills up while you look at it, `Copy` takes it all as text. Only shows what it really found.

| Info | Where it comes from |
|---|---|
| Software and version | `/version`, else the brand the server sends |
| Real Minecraft version | The data pack handshake, or ViaVersion's own message |
| Proxy and the servers behind it | Velocity and BungeeCord sign the brand, `/server` completes the names |
| Plugins | Completing `/version`, plus the command list |
| Mods and data packs | The handshake, plugin channels, advancements and custom content |
| The server's own commands | Completing `/`, then each command for its subcommands |
| Anti-cheat | How it numbers its pings: Grim, Vulcan, Karhu, Intave |
| Rest | Hoster, resource pack, links, accounts, your rights, world age, spawn, border, players in creative or spectator, Bedrock players, live TPS |

Completing is silent, nothing gets run. Only `/version` is, once for the server and with `plugin-versions` once per second for every plugin. Admins see that in the server log, so turn it off to stay quieter.

## Seed Cracker

Calculates the world seed from bedrock. Leave it on while you play, visit the Nether and the Overworld, then open the module and press `Calculate`. Takes a few seconds in the background, `Copy` takes the seed.

Needs 200 Nether chunks, with a low view distance you have to walk a bit. Collects from scratch when you join a server. A few missing bedrock blocks are fine.

Doesn't work if the Nether there is older than 1.18, if a plugin changes the bedrock, or if Nether and Overworld have different seeds. Then it says so instead of showing a wrong seed.

## Move Fix

Stops the "Invalid move player packet received" kick that Meteor's `.vclip` and Criticals cause since 26.3 ([meteor-client#6733](https://github.com/MeteorDevelopment/meteor-client/issues/6733)). Just leave it on.

## Waypoints

Two new toggles in Meteor's own Waypoints module:

- `beams`: shows every waypoint as a beam, also your death positions
- `respawn-point`: keeps a waypoint at your bed or respawn anchor

## Build

Needs **JDK 25**. The jar ends up in `build/libs`.

```
./gradlew build
./gradlew runClient              # test client, singleplayer only
./gradlew runClient -Pmc=26.4.1  # same on another version
```

Something doesn't work on a real server? Start with the Java argument `-Dwallhalla.debug=true`, then all raw data ends up in `logs/latest.log`, marked with `(Wallhalla)`. It contains server addresses, player names and chat, so look through it before you share it.

## License

[GPL-3.0](LICENSE)
