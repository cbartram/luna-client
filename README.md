<!-- PROJECT LOGO -->
<br />
<div align="center">
  <a href="https://github.com/cbartram/luna-client">
    <img src="data/resources/logo.png" alt="Luna logo" width="128" height="128">
  </a>

<h3 align="center">Luna Client</h3>

  <p align="center">
    The desktop and browser client for the Luna #377 game server.
    <br />
    <a href="#quick-start"><strong>Quick start</strong></a>
    ·
    <a href="#settings">Settings</a>
    ·
    <a href="#browser-client">Browser client</a>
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

The client that connects to the [Luna game server](https://github.com/cbartram/luna). One shared Java source builds
both a desktop application and a browser version.

![The Luna client in resizable mode](data/resources/luna-2006-fullscreen.png)

This repository is a fork of [luna-rs/luna-client](https://github.com/luna-rs/luna-client). It adds world
supersampling, status orbs, a transparent chatbox, and a setup that takes one command.

# Quick start

**1. Start a server.** The fastest way is Docker. See the [server quick start](https://github.com/cbartram/luna#quick-start)
for the other options.

```bash
docker run -d --name luna -p 127.0.0.1:43594:43594 -v luna-data:/var/lib/luna --stop-timeout 90 ghcr.io/cbartram/luna:latest
```

**2. Start the client.**

```bash
git clone https://github.com/cbartram/luna-client.git
cd luna-client
./gradlew run
```

That is the whole setup. The first run downloads JDK 21 if you do not have it, downloads the game cache, builds the
client, and opens it. You only need Git and any Java 11 or newer to launch Gradle.

**3. Log in.** The client connects to `127.0.0.1:43594`. Type any username of up to 12 characters and any password to
create an account.

On Windows, `./gradlew` works in PowerShell and Git Bash. In the classic Command Prompt, type `gradlew` instead.

Only want to play? [Luna 2006](https://luna2006.rs/) is the world hosted by the upstream project, with its own
player downloads.

# Settings

Everything is configured in [`client.properties`](client.properties), and each value is described there. The client
also saves your preferences to that file, so check `git diff client.properties` before you commit.

| To | Change |
| --- | --- |
| Join a server on another machine | `connectHost` and `connectPort` |
| Use a server's own login keys | `rsaModulus` and `rsaExponent`, from the server's public key |
| Start in a fixed size window | `clientSize=0` |
| Keep the game cache somewhere else | `cacheDirectory`, a path that ends in `luna/cache` |

Several options can be switched while you play by typing a command into the chat box:

| Command | What it does |
| --- | --- |
| `::resize` and `::regular` | Switches between the resizable and the fixed size window |
| `::supersample 1` to `::supersample 4` | Renders the world at a multiple of its size and scales it down for smoother edges. `1` is off |
| `::orbs` | Toggles the hitpoints, prayer, run, and special attack orbs beside the minimap |
| `::transparentchat` | Toggles the transparent chatbox in resizable mode |
| `::modernui` | Toggles the orbs and the transparent chatbox together |
| `::xpdrops` | Toggles the experience drops in the top right corner of the game view |
| `::xpdrops group` | Shows the experience of one tick as one drop with an icon per skill, or one drop per skill |
| `::escclose` | Toggles Esc closing the open interface, dialogue or prompt (on by default) |
| `::shiftdrop` | Toggles Shift click to drop inventory items (off by default) |
| `::keybind` | Lists the side tab each F key opens. `::keybind F4 prayer` changes a key, `::keybind F4 none` clears it, and `::keybind reset` restores the defaults |
| `::hideroofs` | Toggles always hiding roofs and upper floors, not only while you stand under a roof (off by default) |
| `::uiscale 100`, `125`, or `150` | Scales the interface in resizable mode |
| `::renderthreads auto` or a number | Sets how many threads draw the world |
| `::fpslimit <fps>` | Caps the frame rate |

Supersampling is the most demanding option. If the game feels slow, type `::supersample 1`.

F1 to F12 open the side tabs: Combat, Skills, Quests, Inventory, Equipment, Prayer, Magic, Friends, Ignores, Options,
Emotes and Music by default. In the browser, F11 stays the browser's fullscreen key and opens no tab. Tab opens a
reply to the last player who sent you a private message; on a chat line that starts with `::`, or before anyone has
messaged you, it brings back the last command instead.

# Share a client

```bash
./gradlew jar
```

This writes `build/libs/luna-dev.jar`, a single file that holds the client, your `client.properties`, and the game
cache. Anyone with Java 21 can start it with `java -jar luna-dev.jar`. Set `connectHost` before you build if the jar
should join a server on another machine. See
[Play with friends](https://github.com/cbartram/luna/blob/master/docs/GETTING_STARTED.md#play-with-friends) for the
server side.

# Browser client

The browser preview also needs [Node.js 24](https://nodejs.org/) and npm.

```bash
npm --prefix browser ci
./gradlew :browser:browserSite
node browser/serve.mjs
```

Open [http://127.0.0.1:8090/](http://127.0.0.1:8090/) while your server is running. To host the browser client for
other people, see [Browser deployment](docs/DEPLOYMENT.md).

# Use your own cache

Builds download the cache that the Luna server tests against and check its SHA-256. To use another one, pass a ZIP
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
| `./gradlew compileJava :browser:compileJava` | Compiles the desktop and browser targets. Run this before every commit |
| `./gradlew jar verifyClientJar` | Builds the desktop jar and checks what is packaged in it |
| `./gradlew allClientBuilds` | Builds the desktop jar and the browser site |

The build pins JDK 21 in `gradle/gradle-daemon-jvm.properties`, so it does not matter which Java your `JAVA_HOME`
points at. In IntelliJ, open the folder as a Gradle project. If the import complains about the JVM version, set
**Settings > Build Tools > Gradle > Gradle JVM** to a JDK 21.

A change in `src/` has to compile for both targets. The browser build compiles the same source against small
stand ins for the desktop classes, so a method that exists on the desktop can be missing there.

| Path | What lives there |
| --- | --- |
| `src/` | The shared Java client: game logic, packets, rendering, and interfaces |
| `browser/src/main/java/` | The browser entry point and platform adapters |
| `browser/web/` | The browser page, input and presentation support, and asset loading |
| `buildSrc/` | Cache download, validation, and preparation used by the build |
| `test/` | Regression fixtures, run with `./gradlew clientTest` |
| `data/bootstrap/` | The generated, ignored cache seed and its integrity manifest |

More detail: [maintaining the shared client](docs/UPSTREAM.md) and [browser deployment](docs/DEPLOYMENT.md).

# Compatibility

This client targets revision 377 and is developed alongside the Luna server. Other revision 377 servers need
compatible login encryption, packet handling, and cache data. Verify them with your chosen server.
