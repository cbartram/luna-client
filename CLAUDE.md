# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

The Java 21 client for the Luna revision 377 (2006 era) game server ([cbartram/luna](https://github.com/cbartram/luna)). It is a partially deobfuscated original client. One source tree in `src/` builds both a desktop AWT application and a browser client (compiled to JavaScript and WasmGC by TeaVM).

This repo is a fork of `luna-rs/luna-client` (remote `upstream`) that adds world supersampling, status orbs, a transparent chatbox, and one command setup. Upstream is merged in regularly (see `docs/UPSTREAM.md`), so keep diffs to shared code small and do not mass rename obfuscated identifiers (`anInt34`, `method123`, `ScenegraphMember10` and similar). Renames cause merge conflicts with upstream.

## Commands

The Gradle daemon is pinned to JDK 21 by `gradle/gradle-daemon-jvm.properties`, so `JAVA_HOME` does not matter. On first use the build downloads the game cache and checks its SHA-256.

| Command | Purpose |
| --- | --- |
| `./gradlew run` | Build and start the desktop client. Connects to `connectHost:connectPort` from `client.properties` |
| `./gradlew compileJava :browser:compileJava` | Compile both targets. Needs no cache. This is what CI runs; run it before every commit |
| `./gradlew clientTest` | Run every regression fixture under `test/` |
| `./gradlew runStatusOrbsTest` | Run one fixture. The task is `run` plus the fully qualified class name with dots as underscores, e.g. `runluna_CacheBootstrapTest`, `runsign_MidiPlayerTest` |
| `./gradlew jar verifyClientJar` | Build `build/libs/luna-dev.jar` and check its manifest, bundled cache and settings |
| `./gradlew allClientBuilds` | Desktop jar plus the browser site |
| `./gradlew check` | `clientTest` and `verifyClientJar`. The browser `verifyBrowserGraphics` and `verifyBrowserCacheFile` tasks are skipped because their sources under `browser/src/test/java` are not in the repo |

Browser client (needs Node.js 24):

```bash
npm --prefix browser ci
./gradlew :browser:browserSite        # add -PbrowserDebug for source maps and unobfuscated output
node browser/serve.mjs                 # http://127.0.0.1:8090/, proxies the /game WebSocket to the game server
```

Only the `compileJava` tasks avoid the cache; `jar`, `run` and `:browser:browserSite` all go through `prepareReleaseCache`. `browser/package.json` has a `test` script but there is no `browser/test/`, so `npm test` does nothing useful.

Build properties: `-PcacheZip=/path/cache.zip` uses a local cache instead of the download (it must contain `main_file_cache.dat` and `idx0` through `idx4`). `-PcacheUrl` and `-PcacheSha256` must be passed together. `-PclientProperties=other.properties` selects a different root profile for the browser build only.

### Tests

Fixtures in `test/` are plain classes with a `main()` method, not JUnit. The Gradle `test` task is disabled. A fixture fails by throwing, and usually prints `<Name> passed` on success. Each `*Test.java` file automatically gets its own `run...` task. They run headless except `ClientRenderTimingTest`, `JagAppletTimingTest`, `ResizableClientInputTest` and `WindowModeTest` (the `appletFixtures` list in `build.gradle`; they construct a real `client` but open no window). Most fixtures call `luna.ClientConfigurationFixture` to point `client.properties` and `user.home` at temp folders so the real cache and settings are not touched; use it in new fixtures. `clientTest` has had baseline failures on `master`, so compare against `master` before assuming a failure came from your change.

Hand built `Model`s in fixtures silently draw nothing unless they are small (under about 530 units), set all three face colour arrays (`faceColorsA/B/C`), and are hovered above their origin.

## Architecture

### Desktop startup and game loop

`ClientLauncher.main` loads `luna.ClientConfiguration`, applies the Java2D flags, then calls `client.main`. `src/client.java` (about 14k lines) is the game itself: login, packet handling, interfaces and menus. Client settings have no `::` commands: they are rows of the settings panel the client draws in the options tab in place of interface 904 (`src/OptionsPanel.java` draws pages and hit tests them, `src/OptionsPages.java` defines the pages and what each row calls in `client`). `JagApplet` owns the game loop, timing and input. Most game classes live in the default package; `src/luna/` holds Luna additions (configuration, cache bootstrap, title screen) and `src/sign/` holds `signlink` and audio.

Rendering: `SceneGraph` and `Model` feed `SpanRasterizer`, which `ParallelRasterizer` splits across render threads (`renderThreads`, 0 means serial). `SceneSupersampler` renders the world at 1x to 4x and averages it down. With `gpuRenderer=true` the same traversal runs through `GpuRenderer.render` first, which records the triangles of the three fillers, draws them with OpenGL and reads the picture back. If it returns false, because of any failure, the software draws that frame and all later ones of the session. Resizable mode layout comes from `ClientLayout`, `ResizableUi`, `ResizableSidebar`, `ResizableMinimap`, `ViewportHudLayout` and `StatusOrbs`.

* A client that starts in fixed mode never calls `updateGameArea`, so a new `ClientLayout.create` option must also be passed in the `layout` field initializer in `client.java`.
* The `JagImageProducer` constructor calls `pushPixels()`, which rebinds the global `Drawable`. Never construct one off the game thread.

### Configuration

`client.properties` at the repo root is the only configuration source. When run from the repo, `ClientConfiguration.rootDirectory()` resolves to the repo root, and `savePreferences` writes every key in its `PREFERENCES` set back into that tracked file. The same file is bundled into the jar and the browser build, so a committed preference value (e.g. `supersample=4`) becomes every user's default. Always review `git diff client.properties` and stage only intended lines. The committed file must keep `connectHost=127.0.0.1`.

In some checkouts `client.properties` is marked `skip-worktree` to hold a local server host and saved preferences (`git ls-files -v client.properties` shows `S`). Git then hides local edits and may refuse branch switches, and the working copy is not what users get, so read `git show HEAD:client.properties` for the committed defaults. To commit an intended change, run `git update-index --no-skip-worktree client.properties`, stage only the intended lines, then set the flag again.

To add a persisted preference: add the key to `PREFERENCES` in `src/luna/ClientConfiguration.java`, add the field and its save entry in both `src/ClientSettings.java` and `browser/src/main/java/ClientSettings.java`, add a default to `client.properties`, and give it a row in `src/OptionsPages.java` (a page holds at most `OptionsPanel.MAX_ROWS` rows; `OptionsPanelTest` checks that every label fits with the real fonts).

### Cache

`buildSrc/` (`DownloadCache`, `PrepareReleaseCache`) downloads or takes the cache ZIP, validates the six core stores, and writes the ignored `data/bootstrap/` seed (`cache.zip` plus `cache.sha256`). The jar bundles that seed and `luna.CacheBootstrap` extracts it at runtime into `cacheDirectory` (default `~/luna/cache`). The mutable cache must never be packaged inside the jar; `verifyClientJar` enforces this. To change assets, supply a new cache ZIP rather than editing the generated seed.

### LWJGL

The desktop client has one third party dependency, LWJGL 3 for the GPU renderer: `lwjgl`, `lwjgl-opengl` and `lwjgl-glfw` in the root `build.gradle`, with natives for Windows and Linux x64. `./gradlew run` and the distribution zip take it from the runtime classpath. Players get only `luna-dev.jar`, so the `jar` task merges the runtime classpath into it, and LWJGL unpacks its natives from there when it is first used.

* `verifyClientJar` checks that the jar holds the classes, all six natives, the licence texts from `data/licenses/` and the manifest values `Multi-Release` and `Enable-Native-Access`. A new library needs its licence text there too, since LWJGL's jars have none.
* `DuplicatesStrategy.FAIL` applies to everything except LWJGL's `.sha1` files, so a file that two libraries share stops the build until the `jar` task says what to do with it.
* The browser build does not have the dependency (`browser/build.gradle` has its own `dependencies` block), so shared code that imports `org.lwjgl` fails `:browser:compileJava`.
* `LwjglNativesTest` loads the native library. Run it against the packed jar with `java -cp "build/libs/luna-dev.jar;build/classes/java/test" LwjglNativesTest`.

### Browser build (shared source boundary)

`browser/build.gradle` task `generateSharedSources` copies `src/**/*.java` into `browser/build/generated/shared/` and rewrites imports: `java.awt.*`, `java.applet.*`, `javax.swing.*`, `java.net.Socket`, `java.net.InetAddress` and `java.io.RandomAccessFile` become small adapters under `browser/src/main/java/luna/browser/`. TeaVM then compiles the result. Consequences:

* Any file in `browser/src/main/java/` with the same relative path as one in `src/` replaces it in the browser build. Currently: `ClientSettings`, `GpuRenderer`, `JagApplet`, `JagFrame`, `JagImageProducer`, `JagSocket`, `OsrsSpriteCache`, `ParallelRasterizer`, `TitleArtwork`, `WorldMapWindow`, `luna/CacheBootstrap`, `luna/ClientPaths`, `luna/ClientResources`, `luna/ClientStartup`, `sign/signlink`, `sign/MidiPlayer`, `sign/WavePlayer`. A change to one of these in `src/` usually needs a matching change in the browser copy.
* The AWT adapters implement only what the client uses (e.g. `luna.browser.awt.Rectangle` has no `union`, `intersects` or `contains(Rectangle)`). Code in `src/` that compiles for the desktop can fail `:browser:compileJava`, so always compile both targets. Either stay within the adapter API or add the method to the adapter in `browser/src/main/java/luna/browser/awt/`. Fixtures in `test/` are desktop only and may use full AWT.
* `javax.swing.` is rewritten to `luna.browser.swing.`, which does not exist, so Swing can only be used in shared files that have a browser replacement (currently `JagApplet` and `luna/ClientStartup`).
* The task patches `ClientConfiguration.get()`, `rootDirectory()` and `savePreferences(...)` by exact signature string. Changing those signatures breaks the browser build until the patch in `browser/build.gradle` is updated. In the browser, `rootDirectory()` is `/files` and preferences go to browser storage through `luna.browser.BrowserConfiguration`.
* Never add `browser/src/main/java/client.java` (the build rejects it) and never edit files under `browser/build/`.
* The browser build leaves out `src/Gl*.java`. Only files with such a name may import `org.lwjgl`, and only the desktop's `src/GpuRenderer.java` may refer to them. Their fixtures need a GPU and run only with `LUNA_GPU_TEST=1` (`test/GpuTests.java`).

`browser/web/` is the page, input, audio and cache loading JavaScript. `browser/serve.mjs` is the local preview server and WebSocket proxy, and `browser/gateway.mjs` is a standalone WebSocket to TCP proxy. Hosting is covered in `docs/DEPLOYMENT.md`.

## CI

The job in `.github/workflows/build.yml` only runs when `github.repository == 'luna-rs/luna-client'` and the repo is public, so it never compiles anything on this fork and pull requests here get no real checks. Run `./gradlew compileJava :browser:compileJava` (and `clientTest` when touching tested code) locally before merging.

## Instructions

It is okay to commit and push directly to master in this specific project. Do not create feature branches for things unless specifically asked to do so.
When launching the client to test with always turn all the sound off both at the login screen and in game before running your tests.

### Project board

Issues for this repo and its sibling are tracked on the GitHub project "Luna" (https://github.com/users/cbartram/projects/3, columns Backlog, Ready, In progress, In review, Done). When reading and implementing issues from it, move each card across the board as the work goes:

* When you start an issue, move its card to **In progress**.
* When it is implemented and verified (compiled, tested), move it to **In review**, even if Christian has not committed it yet.
* Leave the move to **Done** to Christian.
* Mention the moves in your final message.

```bash
# list cards with their item ids and status
gh project item-list 3 --owner cbartram --format json --limit 200 \
  --jq '.items[] | "\(.id) | \(.status) | \(.content.repository)#\(.content.number) | \(.title)"'
# move one card: pass its item id and the option id of the new column
gh project item-edit --project-id PVT_kwHOAB5NJc4BvfG1 --field-id PVTSSF_lAHOAB5NJc4BvfG1zhtfIZI \
  --id <item id> --single-select-option-id <option id>
```

Status option ids: Backlog `f75ad846`, Ready `61e4505c`, In progress `47fc9ee4`, In review `df73e18b`, Done `98236657`.
