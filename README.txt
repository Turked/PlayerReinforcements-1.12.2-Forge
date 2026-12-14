Player Reinforcements 1.0.3
Minecraft 1.12.2 / Forge 14.23.5.2860 / RLCraft 2.9.3

Install
-------
Build with Java 8 using gradlew.bat build. Install the resulting
build/libs/PlayerReinforcements-1.0.3.jar in the mods folder on the server
and on every client. This mod adds a networked death screen and is required
on both sides. Replace any earlier copy of the JAR on the server and every
client together.
Keep the RLCraft modpack's existing mods and configuration.

Whitelist
---------
Open Whitelist from the Game Menu. Add an online player or test dummy to
allow them to respawn on you immediately. The trashcan beside a name revokes
only that permission. Tab completes a name and Enter adds it. Escape
returns to the Game Menu. The list scrolls when it has more than five rows.
Player permissions are saved with the world. Grants made to test dummies
expire when the dummy disappears.

  /PlayerReinforcements Whitelist List
  /PlayerReinforcements Whitelist Add <player>
  /PlayerReinforcements Whitelist Remove <player>

Respawning
----------
The death screen lists living players you can use as respawn targets. Below
the list, Spawnpoint and World Colony appear side by side.

  Spawnpoint uses a valid personal spawn immediately. Beds, waystones,
  and command-set spawnpoints follow the normal Forge/RLCraft rules.
  World Colony uses the shared flag from PlayerSettlements as soon as a
  World Settlement exists. This destination is instant.
  Players who have whitelisted you are available immediately.
  Other living players are available after two minutes (2400 server
  ticks) when you have no usable personal spawnpoint.
  World Spawn is the fallback when you have no usable personal spawnpoint
  and there are no living player targets or active World Colony.

A sole ready destination is used automatically at death. Once the
selection screen opens, choose a destination manually, even when the
countdown expires or the number of available destinations changes.

Player respawns can cross dimensions. The server checks the
target's current eligibility and looks for a safe nearby location. Normal
death processing, item drops, and Forge clone/respawn hooks still run.

The screen uses Minecraft's font, buttons, death-screen gradient, and GUI
scaling. Scroll the selected player list with the scrollbar, mouse wheel,
Up/Down, Page Up/Page Down, or Home/End. Press Escape to open the Game Menu.
The countdown continues while the menu is open. Operators can press / on
the death screen to clear their own countdown. Chat input stays closed
while waiting to respawn. Player dimensions are hidden by default.

Operator commands
-----------------
  /PlayerReinforcements dummy <runner|still|follow>
  /PlayerReinforcements skipTime [player]
  /PlayerReinforcements colony set
  /PlayerReinforcements colony clear

Spawn a dummy while alive. Runner wanders, still stays put, and follow
follows the player who spawned it. Manual dummies work with testDummies=false.
You can add a dummy to your whitelist. This grants access to the dummy only.
Without a personal spawnpoint, a living dummy still appears as a public
target. Manual dummies disappear on death, owner logout, dimension
unload, or server shutdown. Up to 8 manual dummies per player and 32 per
server can be active.

The testDummies setting still spawns the automatic trio in the default
group. After a default-group wipe, it can return near the first player from
that group who uses their normal spawn or the World Spawn fallback.

skipTime clears the current public-player respawn cooldown. Use it without
an argument for yourself, or specify a player from the server console.

PlayerSettlements supplies its live World Settlement flag automatically.
When no World Settlement is active, operators can stand at a location and
run colony set to save a manual fallback. The mod looks for safe ground near
the flag or saved location. Run colony clear to clear the manual fallback.

Waiting state and cooldown deadlines are saved in the overworld's data.
Disconnecting does not clear the state or restart the cooldown. Time
continues while the server/world ticks and pauses while the server is off.
Offline players become eligible targets after reconnecting if they are alive.

Configuration
-------------
config/playerreinforcements.cfg is created on first launch:

  enableSpectate = false
  enableStratagems = false
  enableRespawnTimer = true
  showTeammateDimensions = false
  testDummies = false
  enableDeathMinigames = true
  minigameReducesRespawnTimer = false
  respawnMode = GROUP_RESPAWN
  respawnCooldown = 2
  respawnCooldownUnit = MINUTES

Set showTeammateDimensions=true on the server to display respawn target
dimensions before spawning. This option supports both true and false;
the server controls the display for every client. When false, the server
also leaves respawn target dimensions out of the status packets.

Test dummies and minigames support both true and false. With
enableDeathMinigames=true, click Minigames beside Open to LAN in the Game Menu
or on the death screen while waiting. The world keeps ticking while the
minigames screen is open, including in single-player. On the death screen,
the timer and player list stay visible even at Minecraft's minimum GUI
size. Choose Flappy Cart or Tetris using the tabs, and use Restart (R) to
start again. Press Space after a loss to restart the same game. Flappy Cart
starts on the first flap. Press Space, W, or Up,
or click the playfield to flap. Each obstacle passed earns one point. In
Tetris use A/D or Left/Right to move, W, Space, or Up to rotate, S or Down
to drop faster, and Enter to drop immediately. Each completed line earns
10 points. Click a game to focus its keyboard controls. Page Up/Page Down
always scrolls the selected respawn list.

Flappy Cart plays Cat and Tetris plays Blocks through the Music slider.
The soundtrack stops when the game ends or you leave the panel. Minecraft
sound effects mark game selection, flaps, block moves, and scores.
Losing plays a short descending note. Opening Minigames loads your best run
and the world's top player and score for each game. Both screens use the
same records, saved in the world data for online and offline players.

Set minigameReducesRespawnTimer=true to remove 10 seconds (200 server ticks)
per point earned on the death screen. The server simulates the games and
awards points.
Restarting or switching games does not award old points again. Reductions
only affect your own remaining public-player cooldown.

Changing any unsupported setting stops loading with:
  error - not implemented yet: <setting>

Spectating, stratagems/pods, alternate respawn modes, alternate timer
settings, and hardcore worlds are unsupported.
Configuration changes take effect after restarting Minecraft/the server.

Development
-----------
Use a Java 8 JDK. The wrapper pins Gradle 5.6.4 and the build pins
ForgeGradle 3.0.197 plus Forge 14.23.5.2860.

  gradlew.bat build
  gradlew.bat test
  gradlew.bat genIntellijRuns

Open the project in IntelliJ and use the generated Minecraft Client run
configuration. For Eclipse, generate the run configuration with
gradlew.bat genEclipseRuns instead.

The generateResources DataGen task creates mcmod.info, pack.mcmeta, and
English localization from build.gradle. Edit those generation sources
and regenerate; do not manually edit generated resources. No textures,
item models, or recipes need to be shipped with the mod. The games use
Minecraft's minecart and ore sprites, and player icons use player skins.

Before using a world, verify on a separate RLCraft 2.9.3 test world with
at least two clients. Check directional grants, removal, and persistence.
Verify solo and simultaneous deaths, target logout or death, reconnecting
mid-countdown, and selecting a destination after the countdown expires.
Also check valid and broken spawnpoints, test dummies, World Colony,
cross-dimension respawns, item drops, and health and death systems.
