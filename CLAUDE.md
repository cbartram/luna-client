# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

The Java 21 client for the Luna revision 377 (2006 era) game server ([cbartram/luna](https://github.com/cbartram/luna)). It is a partially deobfuscated original client, built as a desktop AWT application. This fork has no browser client, see [No browser client](#no-browser-client).

This repo is a fork of `luna-rs/luna-client` (remote `upstream`) that adds world supersampling, status orbs, a transparent chatbox, and a short setup. Upstream is merged in regularly (see [Syncing with upstream](#syncing-with-upstream)), so keep diffs to shared code small and do not mass rename obfuscated identifiers (`anInt34`, `method123`, `ScenegraphMember10` and similar). Renames cause merge conflicts with upstream.

## Commands

The Gradle daemon is pinned to JDK 21 by `gradle/gradle-daemon-jvm.properties`, so `JAVA_HOME` does not matter. On first use the build downloads the game cache and checks its SHA-256.

| Command | Purpose |
| --- | --- |
| `./gradlew run` | Build and start the desktop client. Connects to `connectHost:connectPort` from `client.properties` |
| `./gradlew compileJava compileTestJava` | Compile the client and its fixtures. Run it before every commit |
| `./gradlew clientTest` | Run every regression fixture under `test/`. Not while you work, see "Run only related tests" |
| `./gradlew runStatusOrbsTest` | Run one fixture. The task is `run` plus the fully qualified class name with dots as underscores, e.g. `runluna_CacheBootstrapTest`, `runsign_MidiPlayerTest` |
| `./gradlew jar verifyClientJar` | Build `build/libs/luna-dev.jar` and check its manifest, bundled cache and settings |
| `./gradlew check` | `clientTest` and `verifyClientJar` |
| `./gradlew packagePlayer -PreleaseHost=<address> -PreleaseRsaModulus=<modulus> -PreleaseVersion=1.2.0` | Pack the client for players with a Java runtime: an MSI on Windows (needs the WiX Toolset 3 on the `PATH`), a folder on Linux. `-PpackageType=app-image` makes the folder on Windows too |

Only the `compileJava` task avoids the cache; `jar`, `run` and everything that needs the test classes go through `prepareReleaseCache`.

Build properties: `-PcacheZip=/path/cache.zip` uses a local cache instead of the download (it must contain `main_file_cache.dat` and `idx0` through `idx4`). `-PcacheUrl` and `-PcacheSha256` must be passed together.

### Run only related tests

While you work, run only the fixtures that cover what you changed, never all of them. This keeps a task small and in scope. The full run takes many times longer and says nothing useful about code that you did not touch.

* Related fixtures are the ones you added or changed, and the ones that use the classes you changed: `grep -rlE "ClassA|ClassB" test`.
* Name them all in one build: `./gradlew runStatusOrbsTest runluna_CacheBootstrapTest`. For a change without a fixture, `./gradlew compileJava compileTestJava` is enough.
* Do not run `clientTest` or `check` to be safe before a push. CI runs every fixture on every push to `master` that changes more than documentation. Look at its result after your push, and fix what your change broke.
* If a fixture fails that has nothing to do with your change, tell Christian about it and leave it alone.
* Run `clientTest` yourself only when Christian asks for it, or once at the end of a change that reaches every fixture: an upstream sync, the build files, or `luna.ClientConfigurationFixture`.

### Tests

Fixtures in `test/` are plain classes with a `main()` method, not JUnit. The Gradle `test` task is disabled. A fixture fails by throwing, and usually prints `<Name> passed` on success. Each `*Test.java` file automatically gets its own `run...` task. They run headless except `BankTabDragTest`, `ClientRenderTimingTest`, `JagAppletTimingTest`, `ResizableClientInputTest` and `WindowModeTest` (the `appletFixtures` list in `build.gradle`; they construct a real `client` but open no window). Most fixtures call `luna.ClientConfigurationFixture` to point `client.properties` and `user.home` at temp folders so the real cache and settings are not touched; use it in new fixtures. All fixtures pass on `master`, on Windows and on Linux.

Hand built `Model`s in fixtures silently draw nothing unless they are small (under about 530 units), set all three face colour arrays (`faceColorsA/B/C`), and are hovered above their origin.

## Architecture

### Desktop startup and game loop

`ClientLauncher.main` loads `luna.ClientConfiguration`, applies the Java2D flags, then calls `client.main`. `src/client.java` (about 14k lines) is the game itself: login, packet handling, interfaces and menus. Client settings have no `::` commands: they are rows of the settings panel the client draws in the options tab in place of interface 904 (`src/OptionsPanel.java` draws pages and hit tests them, `src/OptionsPages.java` defines the pages and what each row calls in `client`). `JagApplet` owns the game loop, timing and input. Most game classes live in the default package; `src/luna/` holds Luna additions (configuration, cache bootstrap, title screen) and `src/sign/` holds `signlink` and audio.

Rendering: `SceneGraph` and `Model` feed `SpanRasterizer`, which `ParallelRasterizer` splits across render threads (`renderThreads`, 0 means serial). `SceneSupersampler` renders the world at 1x to 4x and averages it down. With `gpuRenderer=true` the same traversal runs through `GpuRenderer.render` first, which records the triangles of the three fillers, draws them with OpenGL and reads the picture back. If it returns false, because of any failure, the software draws that frame and all later ones of the session. Resizable mode layout comes from `ClientLayout`, `ResizableUi`, `ResizableSidebar`, `ResizableMinimap`, `ViewportHudLayout` and `StatusOrbs`.

* AWT counts the window and the mouse in units that Windows display scaling enlarges, 1.5 pixels each at 150%. In the resizable layout with the GPU renderer on, the game draws in pixels instead (`DisplayScale`, `JagApplet.pixelScale`): `clientWidth`, `screenMouseX` and the game view are pixels, while `layout`, `resizedWidth` and the saved window size are units of the window. The login screen, the fixed layout and the software renderer leave the enlarging to AWT. What is drawn over the world in its own size goes through `bindOverheads`.
* A client that starts in fixed mode never calls `updateGameArea`, so a new `ClientLayout.create` option must also be passed in the `layout` field initializer in `client.java`.
* The `JagImageProducer` constructor calls `pushPixels()`, which rebinds the global `Drawable`. Never construct one off the game thread.

### Configuration

`client.properties` at the repo root is the only configuration source. When run from the repo, `ClientConfiguration.rootDirectory()` resolves to the repo root, and `savePreferences` writes every key in its `PREFERENCES` set back into that tracked file. The same file is bundled into the jar, so a committed preference value (e.g. `supersample=4`) becomes every user's default. Always review `git diff client.properties` and stage only intended lines.

In some checkouts `client.properties` is marked `skip-worktree` to hold a local server host and saved preferences (`git ls-files -v client.properties` shows `S`). Git then hides local edits and may refuse branch switches, and the working copy is not what users get, so read `git show HEAD:client.properties` for the committed defaults. To commit an intended change, run `git update-index --no-skip-worktree client.properties`, stage only the intended lines, then set the flag again.

To add a persisted preference: add the key to `PREFERENCES` in `src/luna/ClientConfiguration.java`, add the field and its save entry in `src/ClientSettings.java`, add a default to `client.properties`, and give it a row in `src/OptionsPages.java` (a page holds at most `OptionsPanel.MAX_ROWS` rows; `OptionsPanelTest` checks that every label fits with the real fonts).

A published client takes its defaults from `release/client.properties` instead, so a new key has to be added there too, or `playerSettings` stops the release. Installed clients start with `-Dluna.installed=true`: they keep their settings in `~/luna/client.properties`, and `ClientConfiguration.installed` takes only the `PREFERENCES` keys from that file, so that an update can change the server address and the login key.

### Cache

The default download is the 377 cache with the newer map areas that `data/tools/maps` in the server repo adds, from the bucket `luna-static` on the homelab's SeaweedFS. `cache.properties` names its version, SHA-256 and URL. The server repo has the same file, and both have to name the same version: copy the file over whenever it changes there, and CI warns while the two differ. Numbering and publishing are in `docs/CACHE.md` of the server repo. Upstream PRs keep upstream's pin, which is in `build.gradle` there.

`buildSrc/` (`DownloadCache`, `PrepareReleaseCache`) downloads or takes the cache ZIP, validates the six core stores, and writes the ignored `data/bootstrap/` seed (`cache.zip` plus `cache.sha256`). The jar bundles that seed and `luna.CacheBootstrap` extracts it at runtime into `cacheDirectory` (default `~/luna/cache`). The mutable cache must never be packaged inside the jar; `verifyClientJar` enforces this. To change assets, supply a new cache ZIP rather than editing the generated seed.

`modernSprites` and `modernModels` read a newer Old School cache at runtime from the folder in `modernSpriteCache`. Its sprites and models may not be committed or bundled; the map areas inside the game cache are the exception. `ModernModels` gives definitions their newer look through one hook at the end of each `forId`: it converts models to the 377 layout (`ModernModelConverter`) and appends models, animations and frames after the last 377 number, so code must not take those arrays' lengths for the number of 377 entries. A newer model needs newer animations, so animation numbers from the server go through `ModernModels.npcAnimation` or `playerAnimation`. `data/newer-models.txt` says which newer NPC, renamed item, renamed object and animation belongs to a 377 one. It is made for revision 243, and its `model` lines take off the Christmas hats that this cache has on some NPCs. An empty `modernSpriteCache` means `~/luna/osrs-cache`; never commit a folder of one PC there. Run `ModernModelsTest` with `LUNA_MODERN_SPRITE_CACHE` set to that folder after touching any of this.

### LWJGL

The desktop client has one third party dependency, LWJGL 3 for the GPU renderer: `lwjgl`, `lwjgl-opengl` and `lwjgl-glfw` in the root `build.gradle`, with natives for Windows and Linux x64. `./gradlew run` and the distribution zip take it from the runtime classpath. Players get only `luna-dev.jar`, so the `jar` task merges the runtime classpath into it, and LWJGL unpacks its natives from there when it is first used.

* `verifyClientJar` checks that the jar holds the classes, all six natives, the licence texts from `release/THIRD_PARTY_LICENSES.txt` and the manifest values `Multi-Release` and `Enable-Native-Access`. A new library needs its licence text there too, since LWJGL's jars have none. The libraries may only be passed on together with these texts, so the file cannot go.
* `DuplicatesStrategy.FAIL` applies to everything except LWJGL's `.sha1` files, so a file that two libraries share stops the build until the `jar` task says what to do with it.
* Only `src/Gl*.java` files import `org.lwjgl`, and only `src/GpuRenderer.java` refers to them. Their fixtures need a GPU and run only with `LUNA_GPU_TEST=1` (`test/GpuTests.java`).
* `LwjglNativesTest` loads the native library. Run it against the packed jar with `java -cp "build/libs/luna-dev.jar;build/classes/java/test" LwjglNativesTest`.

### No browser client

Upstream builds a browser client from the same `src/` with TeaVM. Christian removed it from this fork on 2026-12-21 and does not use it. Work on the desktop client only: `browser/`, `:browser:compileJava`, `browserSite`, browser copies of classes and AWT adapters do not exist here, and code in `src/` may use any desktop Java API.

* Do not bring `browser/` back, and do not add browser stubs or copies for new features. Older issues on the project board still list `:browser:compileJava`, a browser copy of `ClientSettings` or browser checks as steps; skip those parts.
* A few small browser hooks stay in `src/` on purpose, such as `resizeBrowserCanvas` and `setBrowserLayoutSize` in `client.java`, and the `web*` and `websocketUrl` keys stay in `client.properties`. They come from upstream. `setBrowserLayoutSize` is also how the desktop lays the interface out on a screen with display scaling; the others do nothing here. Do not clean them up: that is what would cause conflicts in the next merge.
* Removed with it: `docs/UPSTREAM.md`, `docs/DEPLOYMENT.md` and `deploy/`, which are about hosting the browser client, and the holiday title screens (`data/title/`, `SeasonalTitleTheme`, `SeasonalTitleMusic`) with the high resolution title scene that only they could load (`TitleScene`, `TitleFlameRenderer`).

## Syncing with upstream

When Christian asks to sync with, pull from or merge upstream, always remove the browser client, and what else this fork trimmed, again as part of the merge:

```bash
git fetch upstream
git merge --no-ff --no-commit upstream/master
# always, also when the merge had no conflicts
git rm -rf --ignore-unmatch browser deploy docs data/title data/licenses \
    src/luna/SeasonalTitleTheme.java src/luna/SeasonalTitleMusic.java src/luna/TitleScene.java src/luna/TitleFlameRenderer.java
```

* Run the `git rm` on every sync. A browser file that upstream changed shows up as a modify/delete conflict, but one that upstream added comes back silently. The `-f` is needed for those, and `--ignore-unmatch` makes the command safe when there is nothing to remove.
* Then resolve what is left by hand. `settings.gradle` must not include `browser` again, and `build.gradle` must not get its `browserSite` task back. When a change touches both a browser file and `src/`, keep the `src/` part.
* Verify with `./gradlew compileJava compileTestJava`, `clientTest` and `jar verifyClientJar`. `git ls-files browser deploy docs data/title` must print nothing.
* The server repo `luna` is synced at the same time unless Christian names only one. Do not push luna `master` unless asked, because that deploys to the homelab.
* Play the merged client against the merged server before calling the sync done: open the bank, use its tabs and deposit buttons, and click the orbs. Upstream changes can make the server ignore the fork's own buttons without any conflict or failing test.
* Pull requests to upstream are the exception. Base them on `upstream/master`, where the browser client still exists and CI compiles it, so a change to `src/` has to compile with `./gradlew compileJava :browser:compileJava` there.

## CI

`.github/workflows/build.yml` runs `clientTest` and `verifyClientJar` under a virtual display on every push to `master` and on pull requests. `.github/workflows/release.yml` runs the same tests, then packs and publishes. Both, `release/` and `gradle/release.gradle` are fork only: keep them out of upstream PRs, and keep the fork's `build.yml` when a sync conflicts on it.

### Releases

1. Make sure the server that players join runs a build with the same `cache.properties`, see `luna#47`.
2. `git tag v1.2.0 && git push origin v1.2.0`. The version has to be higher than the last one, or the MSI does not replace it.
3. The workflow publishes the MSI, the Linux archive and `SHA256SUMS` as a GitHub release. The text above the list of changes is `release/NOTES.md`.

The server address is the repository variable `LUNA_PUBLIC_HOST` (`gh variable set LUNA_PUBLIC_HOST --repo cbartram/luna-client`), and `LUNA_PUBLIC_PORT` replaces the port. The build refuses addresses that only work at home or inside the tailnet. The public half of the server's login key is the repository variable `LUNA_RSA_MODULUS`, the `modulus` in its `rsapub.json` (`gh variable set LUNA_RSA_MODULUS --repo cbartram/luna-client`, which asks for the value), and the build stops without it. Set it again whenever the server's key is replaced, or the next release cannot log in. No key is committed: `rsaModulus` in `client.properties` is empty and the client does not start until it is filled in, so never commit a filled in one. Started by hand, the workflow builds the packages without publishing them. Never change the upgrade UUID in `gradle/release.gradle`: it is what makes a new MSI replace the installed one.

## Instructions

It is okay to commit and push directly to master in this specific project. Do not create feature branches for things unless specifically asked to do so.
When launching the client to test with always turn all the sound off both at the login screen and in game before running your tests.

There may be many agents working on this project at the same time. Ensure you are coordinating your changes with them and working in separate worktrees to ensure no changes get overwritten
and that changes get committed and pushed to master in an orderly fashion.

When you finish work in a worktree and it is pushed to `master`, always bring Christian's main checkout, `C:/Users/cbart/IdeaProjects/rsps/luna-client`, up to date with it, so that the next run there has the new code:

```bash
git -C C:/Users/cbart/IdeaProjects/rsps/luna-client status -sb
git -C C:/Users/cbart/IdeaProjects/rsps/luna-client pull --ff-only --autostash origin master
```

* `--autostash` keeps local edits such as the saved preferences in `client.properties`. Check with `git status` afterwards that they are still there. If they conflict with the pull, git keeps them in `git stash`: do not drop that entry, and tell Christian.
* If the checkout is not on `master` or has commits of its own, leave it alone and tell Christian. Never reset or clean it.

Once the work is on `master` and the main checkout has it, remove the worktree yourself, without asking:

```bash
git -C <worktree> status --short --ignored                              # only build output may be listed
git -C <worktree> merge-base --is-ancestor HEAD origin/master && echo merged
git -C C:/Users/cbart/IdeaProjects/rsps/luna-client worktree remove <worktree>
```

* Remove only the worktree of your own task. The others in `git worktree list` belong to other agents, also when they look finished.
* If something in it is not committed, or its last commit is not on `master`, keep it and tell Christian. Never use `--force`. Ignored files are deleted without a warning, so move out what is still needed first.

### Project board

Issues for this repo and its sibling are tracked on the GitHub project "Luna" (https://github.com/users/cbartram/projects/3, columns Backlog, Ready, In progress, In review, Done). When reading and implementing issues from it, move each card across the board as the work goes:

* When you start an issue, move its card to **In progress**.
* When it is implemented and verified (compiled, tested), move it to **In review**, even if Christian has not committed it yet.
* Move it to **Done** as part of [wrapping up the story](#wrapping-up-a-story), once Christian says to commit it.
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

### Wrapping up a story

A story is wrapped up when its code is on `master`, its card is in **Done** and its issue is closed. Do all of these when Christian says to commit or wrap up a story:

1. **Commit** in the worktree the work was done in. Run `git fetch origin` first, and if `origin/master` moved, rebase onto it and run the fixtures again. Stage only the files of the story, and check `git diff --cached client.properties` for local settings. The message follows `feat(client): ...` with at most 50 characters after the colon. Christian is the only author: no `Co-Authored-By` line and no mention of Claude.
2. **Push** with `git push origin HEAD:master`, which also works from a detached worktree. Never force it. Then check the CI run of the commit: `gh run list --repo cbartram/luna-client --branch master --limit 3`.
3. **Comment on the issue** with the commit that did it, and name what was left out: `gh issue comment <number> --repo cbartram/luna-client --body "Done in <commit>. ..."`.
4. **Move the card to Done** with the command above. The board then closes the issue by itself, so `gh issue close` right after it fails with "Could not close the issue". Check it with `gh issue view <number> --repo cbartram/luna-client --json state,stateReason`, and close it by hand only if it is still open.

If the push or CI fails, fix that first and leave the card in **In review** and the issue open.
