# MultiMode 1.1.0 (Spigot/Paper/Purpur, aimed at 1.18 to 26.x, Java 17+)

1.17 and older are not supported.

Compiled, but NOT yet tested on a running server. Try it on a test server or a backup first:
it replaces inventories in the lobby (a first-time copy is kept in data.yml under "backup").

## Setup (as OP)
1. Put MultiMode-1.1.0.jar in plugins/ and restart.
2. Make a lobby: stand in it and run /mm setlobby
3. In the lobby: /bw set bedwars     (arena + join bot where you stand)
4. In the lobby: /sv set survival    (world + join bot where you stand)
5. Click the Survival bot, then inside survival:
   /sv set economybot
   /sv set shulker animated      (or: static)

## Owner controls
Shift + left click a shop bot, economy bot or shulker = editor.
/bw edit, then: set shopbot | set wait | set spawn <color> | set bed <color> | set gen <type> | set removegen
/bw set botname <name>   /bw set shopname <name>   /sv set botname <name>   /sv set econame <name>
Colors use & codes, e.g. /bw set botname &cBedWars
/sv set sellprice <coins>   (item in hand)      /mm removebot
/bw start   (skip the countdown)

## PvP (no commands)
Lobby hotbar: PvP Menu sword (Profile, Duel, Free For All), Kits, My Profile.
Owner: sword > Owner setup: save kit, duel area points A and B, FFA spawn.
To make a kit: /gamemode creative, fill your inventory, then "Save my inventory as a kit".
Duel areas and FFA must be in the lobby world.

## Players
/lobby /bw leave /shop /sell hand|all /ah /ah sell <price> /bal /pay /daily /sethome /home /tpa /tpaccept

## Limits
One BedWars arena (4 teams, up to 16 players, starts at 2). Custom arenas must be above Y=40.
One survival world, without Nether or End. Data is stored in YAML files.
