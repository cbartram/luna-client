<!-- PROJECT LOGO -->
<br />
<div align="center">
  <a href="https://github.com/cbartram/luna-client">
    <img src="data/resources/logo.png" alt="Luna logo" width="128" height="128">
  </a>

<h3 align="center">Luna Client</h3>

  <p align="center">
    The desktop client for the Luna #377 game server.
    <br />
    <a href="#quick-start"><strong>Quick start</strong></a>
    ·
    <a href="#settings">Settings</a>
    ·
    <a href="#development">Development</a>
    ·
    <a href="https://github.com/cbartram/luna">Server</a>
  </p>
</div>

[![Java 21](https://img.shields.io/badge/java-21-orange.svg)](https://adoptium.net/)
[![Revision 377](https://img.shields.io/badge/revision-377-blue.svg)](https://github.com/cbartram/luna)
[![Discord chat](https://img.shields.io/discord/1235328604506685551)](https://discord.gg/bqkGY7cmVX)

---

The Java desktop client that connects to the [Luna game server](https://github.com/cbartram/luna).

![The Luna client in resizable mode](data/resources/luna-2006-fullscreen.png)

This repository is a fork of [luna-rs/luna-client](https://github.com/luna-rs/luna-client). It adds world
supersampling, status orbs, a transparent chatbox, and a short setup. It leaves out upstream's browser
client.

# Quick start

**1. Start a server.** The fastest way is Docker. See the [server quick start](https://github.com/cbartram/luna#quick-start)
for the other options.

```bash
git clone https://github.com/cbartram/luna.git
cd luna
./gradlew rsakeygen -PrsaOutputDir=data/net/rsa
docker compose up -d
```

**2. Start the client.**

```bash
git clone https://github.com/cbartram/luna-client.git
cd luna-client
```

Every server makes its own login key, and the client needs the public half of it. Open `client.properties` and copy the
two values from the server's `data/net/rsa/rsapub.json`:

```properties
rsaModulus=<modulus from rsapub.json>
rsaExponent=<exponent from rsapub.json>
```

Then start it with `./gradlew run`. The first run downloads JDK 21 if you do not have it, downloads the game cache,
builds the client, and opens it. You only need Git and any Java 11 or newer to launch Gradle.

**3. Log in.** The client connects to `127.0.0.1:43594`. Type any username of up to 12 characters and any password to
create an account. With "Stay logged in" ticked, the next start shows "Play now as" with your name instead, and one
click logs in. The password is never saved. `~/luna/credentials.properties` logs in to your account, so do not share it.

On Windows, `./gradlew` works in PowerShell and Git Bash. In the classic Command Prompt, type `gradlew` instead.

Only want to play? [Luna 2006](https://luna2006.rs/) is the world hosted by the upstream project, with its own
player downloads.

# Settings

Everything is configured in [`client.properties`](client.properties), and each value is described there. The client
also saves your preferences to that file, so check `git diff client.properties` before you commit.

| To | Change |
| --- | --- |
| Join a server on another machine | `connectHost` and `connectPort` |
| Join a server with another login key | `rsaModulus` and `rsaExponent`, from that server's `rsapub.json` |
| Start in a fixed size window | `clientSize=0` |
| Keep the game cache somewhere else | `cacheDirectory`, a path that ends in `luna/cache` |

The options tab (the wrench) holds the settings panel. Its home page has brightness, music and sound effect volume,
the fixed or resizable layout, and a button for each category:

| Page | Settings |
| --- | --- |
| Display | Layout, Window mode (windowed, no border or fullscreen), UI scaling (100%, 125% or 150% in resizable mode), Reset window size, Brightness, Hide roofs, Draw distance, Frame limit, Show FPS, Supersampling, Render threads, GPU renderer |
| Interfaces | Status orbs, Transparent chatbox, Click through chatbox, Chatbox shadow, Transparent side panel, XP drops, XP drop setup, Skill XP tooltips, Newer sprites, Newer models |
| Overlays | True tile, Tile marks, Object marks, NPC area, NPC south west tile, NPC outline |
| GPU (from GPU renderer on the Display page) | GPU renderer, Anti aliasing (off, 2x, 4x, 8x or 16x), Remove color banding, Detailed water, and which GPU draws the world or why none does |
| XP drops (from XP drop setup) | Show XP drops, Group XP drops (one drop per tick), Position (right, centre or left of the game view), Text size, Speed, Colour, Skill icons |
| Audio | Music volume, Sound effects, Title screen music |
| Chat | Chat effects, Split private chat, Colored messages |
| Controls | One mouse button, Player attack and NPC attack (whether Attack is the left click: by level, always right click, left click, or hidden), Middle mouse camera, Shift click drop, Esc closes interfaces, Accept aid |
| Keybinds | The key that opens each side tab, Keys close side panel, Shift click walk here (with Shift held, a left click on an NPC, object or anything else in the game view walks there), and Restore defaults |

Click a check box to flip it, a slider to set it (or drag it), and the arrows of a choice to step through its values;
right click a choice to pick any value. To change a key, click it and press the new one: Esc cancels, and Backspace, or
Clear in its right click menu, leaves the tab with no key. Every change applies at once. Client settings are saved in `client.properties`;
brightness, volumes, mouse buttons, chat effects, split private chat and accept aid belong to your account on the
server, and all of them but accept aid are also saved as the defaults the login screen starts with.

Newer sprites and Newer models read an Old School cache of revision 243, which you have to bring yourself. Put its
`main_file_cache.dat2` and `.idx` files in `luna/osrs-cache` in your home folder, or name another folder in
`modernSpriteCache`. The client only reads it.

Supersampling is the most demanding option. If the game feels slow, set it to Off.

The GPU renderer draws the world with OpenGL on the graphics card instead of the processor. It is off by default and
needs Windows or Linux and a driver with OpenGL 3.3. Only an NVIDIA card on Windows was tested; with
another make the client says so once in the chat. Anti aliasing smooths the edges in the world, except those of holes
inside a texture, such as in fences and leaves. Remove color banding (off by default) blends the visible steps in the
shading of ground, walls, models and textures into smooth gradients; it only works while the GPU renderer is on.
Detailed water (off by default in released clients) draws the sea, rivers and ponds clear over sand at the shore,
turquoise further out and blue at sea, with drifting waves and foam, instead of their texture. It thins out where it
meets the land. Waterfalls run down their slope, fountains and basins move, and swamps are murky. Fishing spots are
small splashes on the water instead of a few white drops. It needs the GPU renderer as well.
While the GPU renderer is on it takes the place of Supersampling, which does nothing then, and neither does Render
threads.
If the renderer fails, the client draws with the processor until you start it again, and the GPU page says why. If the
client does not start or shows no world with it, set `gpuRenderer=false` in `client.properties`.

Window mode makes the desktop window cover the screen it is on: No border is a borderless window, and Fullscreen is
exclusive fullscreen, which minimises when you switch to another window. Both use the resizable layout: a fixed layout
comes back when you return to a normal window, and choosing Fixed returns to one. Alt+Enter switches between a normal
window and the full screen mode you last picked (No border at first). Leaving a full screen mode puts the window back where it was, at its old size, and the client
remembers the mode and whether the window was maximised.

The XP button left of the compass shows or hides the XP drops with a left click; right click it and choose Setup to open
the XP drops page.

The overlays highlight places in the game world. True tile (off by default) shows the tile the server has you on, which is a
step ahead of where you are drawn while you move. To mark something, hold Shift and right click it: Mark tile, Mark for
one object or NPC, or Mark all for every NPC with that name. The same menu takes the mark away again. A marked NPC shows
all the tiles it covers for the server, with its south west tile standing out; NPC outline adds a line around its model.
Marks are kept in `world-marks.txt` beside `client.properties`, except those of single NPCs, which last until you log in
again.

With Middle mouse camera on (the default), hold the middle mouse button over the game view and drag to turn the camera
left and right and tilt it up and down. The camera and minimap zoom you pick with the mouse wheel are saved and come back
the next time the client starts.

With Click through chatbox on, clicks on the chat messages of the transparent chatbox reach the game view behind them,
while the scrollbar, the input line and the chat buttons keep their clicks. Right click the input line to turn it off
again. Hovering a skill in the skills tab shows its experience, the experience of the next level and what is left, as
long as Skill XP tooltips is on (the default).

The XP drops page of the settings panel (right click the XP button beside the minimap, Setup) can put a counter and a
progress bar above the XP drops. The counter shows the experience of all skills (Total), what you gained since you logged
in or reset it (Session), or that of the skill you trained last (Recent). The bar fills towards the next level of the
skill you trained last. Hover either for the numbers, as long as Skill XP tooltips is on. Both are off by default and hide
together with the XP drops.

F1 to F12 open the side tabs: Combat, Skills, Quests, Inventory, Equipment, Prayer, Magic, Friends, Ignores, Settings,
Emotes and Music by default. The Keybinds page can give a tab a letter, a number or another plain key instead, such as Q
for the inventory; W, A, S and D stay with the camera. A plain key opens its tab only while nothing you type goes into
the chat line or a prompt, and Space and the number keys answer an open dialogue first. Tab opens a
reply to the last player who sent you a private message; on a chat line that starts with `::`, or before anyone has
messaged you, it brings back the last command instead.

Clicking the open side tab leaves the side panel open. In the resizable layout, turn on Keys close side panel to have
the open tab's key close it: only the two rows of tab stones stay, and the game view takes the rest. Click any tab, or
press its key, to open it again; a tab the server opens, or an interface such as the bank, opens it too. Transparent
side panel draws the side panel's contents over the game view, under a light tint, without the stone background.

The globe button below the minimap opens the world map over the game; Ctrl+M and `::worldmap` open it too. Drag it to
look around, zoom with the mouse wheel or the + and - buttons, and switch between the surface, underground and special
area maps with the button in its top left corner. A yellow arrow marks where you are, and Focus centres the map on you
again. Esc or the X closes it. Right click the globe and choose Pop out to open the map in its own window, which you can
resize and keep open beside the game.

# Share a client

```bash
./gradlew jar
```

This writes `build/libs/luna-dev.jar`, a single file that holds the client, your `client.properties`, and the game
cache. Anyone with Java 21 can start it with `java -jar luna-dev.jar`. Set `connectHost` before you build if the jar
should join a server on another machine. See
[Play with friends](https://github.com/cbartram/luna/blob/master/docs/GETTING_STARTED.md#play-with-friends) for the
server side.

# Use your own cache

Builds download the cache that [`cache.properties`](cache.properties) names and check its SHA-256. It is the revision 377
cache with newer map areas added, such as Prifddinas and Darkmeyer, and the server needs the same version. See
[The game cache](https://github.com/cbartram/luna/blob/master/docs/CACHE.md). To use another one, pass a ZIP
of the same cache your server uses. It must contain `main_file_cache.dat` and `main_file_cache.idx0` through
`main_file_cache.idx4`.

```bash
./gradlew run -PcacheZip=/path/to/cache.zip
```

You can find caches on [OpenRS2](https://archive.openrs2.org/caches). In PowerShell, quote the argument:
`"-PcacheZip=C:/path/to/cache.zip"`.

# Development

| Command | What it does |
| --- | --- |
| `./gradlew run` | Builds and starts the desktop client |
| `./gradlew compileJava compileTestJava` | Compiles the client and its test fixtures. Run this before every commit |
| `./gradlew jar verifyClientJar` | Builds the desktop jar and checks what is packaged in it |

The build pins JDK 21 in `gradle/gradle-daemon-jvm.properties`, so it does not matter which Java your `JAVA_HOME`
points at. In IntelliJ, open the folder as a Gradle project. If the import complains about the JVM version, set
**Settings > Build Tools > Gradle > Gradle JVM** to a JDK 21.

| Path | What lives there |
| --- | --- |
| `src/` | The Java client: game logic, packets, rendering, and interfaces |
| `buildSrc/` | Cache download, validation, and preparation used by the build |
| `test/` | Regression fixtures, run with `./gradlew clientTest` |
| `cache.properties` | The version and download of the game cache |
| `data/bootstrap/` | The generated, ignored cache seed and its integrity manifest |

# Compatibility

This client targets revision 377 and is developed alongside the Luna server. Other revision 377 servers need
compatible login encryption, packet handling, and cache data. Verify them with your chosen server.
