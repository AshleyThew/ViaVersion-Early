# ViaVersion-Early

An unofficial fork of [ViaVersion](https://github.com/ViaVersion/ViaVersion). Its only purpose is to support the newest Minecraft snapshot, pre-release or release candidate before upstream ships public support for it. Everything else should stay identical to upstream.

When asked to "update to the latest snapshot" (or similar), run the whole process below from start to finish without asking for confirmation at each step. Stop and ask only where a step says to.

## Ground rules

- **Standalone project.** Do not touch, deploy to, or propose changes for any real server as part of this process. Testing happens on a throwaway local server only. Deploying anywhere is a separate request.
- **Public since 2026-12-09, always marked unofficial.** Releases go on this repo's GitHub Releases page and on the fork's own SpigotMC and BukkitDev pages, under the name ViaVersion-Early. Never publish under the plain ViaVersion name, never use upstream's logo or pages, and always say that issues must not be reported upstream. Publishing a release anywhere other than GitHub is done only when asked.
- **Keep GPL-3.0 intact.** Keep every licence header, and give new files the same header as their neighbours.
- **Keep the diff against upstream small.** Only add what the new Minecraft version needs. Do not refactor or "improve" upstream code.
- **Audit before adopting.** Any commit taken from a third-party fork must be read first (see "Borrowing someone else's work").
- **Commits:** short plain subject lines, no trailers, no hard-wrapped bodies.

## Remotes and branches

- `origin` is this repo; `main` is the only branch that matters.
- Upstream is `https://github.com/ViaVersion/ViaVersion.git`, branch `master`. Add it as a remote named `upstream` if it is missing.
- `main` is always "upstream `master` plus our commits on top".

## The update process

### 1. Find the target Minecraft build

- Read `https://piston-meta.mojang.com/mc/game/version_manifest_v2.json`. The target is `latest.snapshot`, unless `latest.release` is newer, in which case the target is the release.
- Get the target's protocol number from `version.json` inside its client or server jar (`protocol_version`).
  - A release uses the plain number (for example 778).
  - A snapshot, pre-release or release candidate has bit 30 set. Subtract 1073741824 (0x40000000) to get the snapshot number that ViaVersion registers (for example 1073742177 becomes 353).
- Find what the fork supports now: the last entries in `api/src/main/java/com/viaversion/viaversion/api/protocol/version/ProtocolVersion.java`. A line such as `register(778, 353, "26.4")` means release protocol 778, snapshot protocol 353. A line without the middle number, such as `register(778, "26.4")`, means the full release.

### 2. Bring in upstream

- Fetch upstream `master`.
- **If upstream now supports the target itself** (its `ProtocolVersion.java` and `protocols/` directory already contain it), our work for that version is obsolete. Stop and say so: the right move is to reset `main` to upstream plus only the fork housekeeping (this file, the README note, the workflow changes), and that discards commits, so ask before doing it.
  - Build 7 (upstream 5.13.0, the first upstream release with 26.4) was done differently, as the owner asked: upstream `master` was merged into a new branch with a merge commit (no rebase, no force push), upstream's side was taken for every conflict, and only the fork commits that upstream does not cover were re-applied on top, each re-checked against upstream's code and tests. That keeps `main`'s history and is a good default for the next time upstream catches up.
- Otherwise rebase `main` onto upstream `master`. Before rewriting anything, create a tag such as `backup/<date>` on the old `main` and push it. Resolve conflicts in favour of upstream's structure, re-applying our additions on top. Push with `--force-with-lease`.
- If upstream has not moved, skip the rebase.

### 3. Work out what the new build changed

Compare the build the fork currently supports against the target.

- **Same version line, next build** (for example rc-1 to rc-2, or the last release candidate to the release): the protocol is usually unchanged apart from its number. Confirm rather than assume: generate the vanilla data reports for both server jars and diff them.
  - `java -DbundlerMainClass=net.minecraft.data.Main -jar server.jar --reports --output <dir>` writes `reports/packets.json`, `registries.json`, `blocks.json` and others.
  - If the reports are identical, the change is the protocol number only (step 4a).
- **Anything else changed**, or a new version line has started (for example the first snapshot after a release): do the full pass in step 4b.

Mojang's jars have been unobfuscated since 26.1, so the network code can be read directly. Decompile both server jars (Vineflower works) and diff `net/minecraft/network/protocol/**`, `net/minecraft/network/codec/**`, `net/minecraft/core/component/**`, the entity data serializers and the particle types.

### 4a. Protocol number only

- Update the snapshot number in the version's `register(...)` line in `ProtocolVersion.java`. For a full release, confirm the release number and drop the snapshot number, using the two-argument form like every other released version.
- One build accepts one snapshot number. Moving to a newer build drops the older pre-release clients, which is fine.

### 4b. Real protocol changes

Follow the shape of the newest existing module under `common/src/main/java/com/viaversion/viaversion/protocols/` and of the commit that added it (`git log --diff-filter=A -- <that directory>`). The 26.3 to 26.4 commit touched these places, which is the checklist for a new version:

- `api/.../protocol/version/ProtocolVersion.java`: register the version.
- `common/.../protocol/ProtocolManagerImpl.java`: register the new protocol class.
- `api/.../type/types/version/VersionedTypes.java`: add the versioned types entry.
- `common/.../protocols/v<old>to<new>/`: the protocol class, packet enums for any changed packet IDs, rewriters (block, item, entity, particle, tag, command, component) and storage.
- `api/.../minecraft/entities/EntityTypes<new>.java`: when the entity list or hierarchy changed.
- `api/.../minecraft/data/StructuredDataKey.java` and `api/.../minecraft/item/data/**`: when item data components changed shape.
- `api/.../type/types/**`: when a wire format changed (chunks, particles and so on).
- `common/.../protocol/shared_registration/def/*Registrations.java` and the shared `rewriter/` classes: when a shared packet handler needs a version split.
- `common/src/main/resources/assets/viaversion/data/`: the mapping files (below).
- `gradle.properties`: `projectVersion` (keep the `-mc<version>-SNAPSHOT` form) and `mcVersionRange`.
- A unit test next to the existing ones for anything with real logic.

Mapping files come from the [ViaVersion/Mappings](https://github.com/ViaVersion/Mappings) generator. Read that repo's README at the time and follow it, since its steps change; in outline, it builds a generator jar, produces `mapping-<version>.json` from a server jar, takes a hand-filled diff file for anything renamed or removed, and compiles the result into the `.nbt` files this repo ships. Check first whether upstream's Mappings repo already has files for the target, and use those if so.

Remember the direction: this plugin lets a **newer client** join an **older server**. The server never sends content that only exists in the new version, so the job is remapping IDs and packet layouts, not inventing fallbacks for new blocks or mobs. Packets the new client sends that the old server does not know must be translated or cancelled.

### 5. Build

- `./gradlew build` runs the unit tests and writes the jar to `build/libs/`.
- The wrapper needs JDK 17 or newer.
- On the maintainer's Windows machine, Gradle only starts with `JAVA_TOOL_OPTIONS=-Djdk.net.unixdomain.tmpdir=C:\Users\Public\udtmp` set, using JDK 21 for Gradle. Minecraft 26.x itself needs JDK 25.

### 6. Test with a real client

No bot library supports a brand-new snapshot, so test with the real game. Keep all of this in a scratch directory outside the repo; do not commit scripts, jars or worlds.

**Server**

- Use Paper for the latest **released** Minecraft version (the newest version this fork translates from), downloaded from the PaperMC Fill v3 API with its checksum verified.
- `server.properties`: `online-mode=false`, `server-ip=127.0.0.1`, a non-default port, `white-list=false`, RCON enabled on another port, a flat world.
- The only plugin is the freshly built jar. Confirm the log shows ViaVersion loading and detecting the server version.

**Client**

- Download the target version's client jar, libraries and assets using its version JSON from the Mojang manifest, verifying each SHA-1. Windows native jars go on the classpath like any other library.
- Launch `net.minecraft.client.main.Main` directly with a made-up `--username`, `--accessToken 0`, a `--gameDir` of its own, `--assetsDir`, `--assetIndex`, and `--quickPlayMultiplayer 127.0.0.1:<port>`. An offline-mode server accepts this without a real account.
- Before the first launch, write `options.txt` in the game directory with `onboardAccessibility:false` and `skipMultiplayerWarning:true`. Without them the client sits on the "Welcome" screen and never connects.
- The client build must match the snapshot number registered in step 4. A mismatched build is refused.
- If the scratch directory's path contains a space, pass the classpath inline. A Java `@argfile` splits the path at the space.
- The client writes its log to `logs/latest.log` under the directory it was started from, not under the game directory.

**Tour (drive it over RCON, checking after each stage that the player is still listed by `list`)**

- Put the player in creative at a known spot.
- Place every block, summon every entity type, show every particle, give every item. Take the name lists from the client jar (`assets/minecraft/blockstates`, `items`, `particles`, and the `entity.minecraft.*` keys in `lang/en_us.json`).
- Particles that need options (dust, block, item, vibration, trail, entity_effect and similar) must be sent with valid options, or the server rejects them and they go untested.
- Give items with custom components: custom model data, custom name with a font, lore, consumable, food, equippable, tooltip display, armour trim, written book, fireworks, player head.
- UI packets: title, action bar, boss bar, sidebar scoreboard, team colour, clickable chat, effects, sounds, weather, world border.
- Put the player back in creative, then teleport to the Nether, the End and back, then kill the player. A survival player can die from the fall after a teleport, which ends the tour early. Do the kill **last**: a dead player cannot be respawned over RCON, and particles are not sent to a dead player.

**Pass criteria**

- The client stays connected through every stage.
- The server log has no ViaVersion warnings or errors after the join.
- The client log has no decode errors or disconnects after "Connecting to". Authentication and Realms errors before that are expected with a fake token.
- The only commands the server rejects are for content that exists only in the new version.
- A screenshot of the game window shows the world, entities and HUD rendering.

Also say what the tour does not cover: inventory clicks, menus, movement, combat, resource packs, proxies and online-mode encryption.

**Online-mode login (when the login code changes)**

- Join with a real, logged-in client against `online-mode=true` servers of several versions, both Paper and Spigot, from the newest version the fork translates from (26.3) back to 1.8.8. Tested versions: see the History entry.

### 7. Ship

- Commit, push `main`, and confirm the `Build` workflow run is green and uploaded the `Artifacts` artifact. Start it with `gh workflow run Build --ref main` if a push did not trigger it.
- Create a GitHub release once the tour has passed and the build is green:
  - Use the jar from that green run (`gh run download <run-id> -n Artifacts`), not a local build, so the release is exactly what CI built.
  - Tag `mc<target build>`, for example `mc26.4-rc-2` or `mc26.4`; add `-2`, `-3` for a rebuild of the same target. Pass the full commit hash as `--target`.
  - Title is the Minecraft build's name. Mark it `--prerelease` unless the target is a full Minecraft release.
  - Notes: the unofficial-fork warning, which client builds it accepts, known limitations, what was tested and not tested, and the upstream commit it is based on.
- Stop the test server and close the test client.
- Report: the target build and protocol numbers, whether upstream was rebased in, what changed, the tour results, what was not tested, and the links to the build and the release.

## Daily update check

`.github/workflows/update-check.yml` runs once a day (and on demand). It opens an issue assigned to the maintainer when Mojang publishes a release, pre-release, release candidate or snapshot that `ProtocolVersion.java` does not register, and keeps one open issue listing new commits on upstream `master`. Close the matching issue when the update or rebase is released. It finds its own issues by a hidden `update-check:` marker in the body, so do not remove that line.

## Known limitations of the current code

- **Online-mode login.** 26.4 replaced the RSA login with an X25519 key exchange. Since build 7 this is upstream's implementation (`v26_3to26_4/crypto`, `provider/SessionAuthenticationProvider`, `bukkit/providers/BukkitSessionAuthenticationProvider`): ViaVersion runs the 26.4 exchange with the client, answers the server's old exchange itself, and on Bukkit-family servers (Spigot, Paper) wraps the server's session service so the server's own Mojang session check asks about the server id the 26.4 client used. The hook is installed at the first 26.4 login that needs it, not at startup.
  - Upstream 5.13.0 read the server's services record through `RecordComponent` accessors, which are null on Spigot-mapped servers, so it failed on Spigot 1.19 to 1.21.11 and Paper 1.20.4 (and every Paper before the switch to Mojang mappings in 1.20.5). Builds 7 to 9 read the record through its fields instead (build 6 did the same). Upstream merged the same fix (ViaVersion/ViaVersion#5188) after 5.13.0, and since build 10 the fork uses upstream's code, with no change on top. Upstream's version still finds the record with `Class#isRecord` and its session service through `getRecordComponents`, and needs the exact canonical constructor; the fork's build 7 to 9 version also accepted a record whose record attribute was removed by remapping, and fell back to any constructor taking the fields in order. Upstream's version (the PR branch, identical to what was merged) reached the server's own session check on Paper 1.20.4 and 1.21.11 and Spigot 1.19.2, 1.20.4 and 1.21.11 (`dl\up\hook-session.out`). Checked with the build 10 jar on 2026-12-13 (`dl\hookcheck\matrix-b10.txt`): it reaches the server's own session check on the same servers as the fork's earlier version (Paper 1.8.8 to 26.3, Spigot 1.19.2 to 26.3, and the three AlwaysOnline 6.5.1 setups). Checked on 2026-12-12 with an offline encryption bot (`dl\hookcheck\`): upstream 5.13.0 kicks on Paper 1.20.4, Spigot 1.19.2, 1.20.4 and 1.21.11, and with AlwaysOnline 6.5.1 on Spigot 1.21.11; the fork's build reaches the server's own session check on all of Paper 1.8.8, 1.12.2, 1.16.5, 1.19.2, 1.20.4, 1.21.11 and 26.3, Spigot 1.19.2, 1.20.4, 1.21.11 and 26.3, and AlwaysOnline 6.5.1 on Paper 26.3, Spigot 26.3 and Spigot 1.21.11. Spigot 1.16.5 does not start on Java 17, which ViaVersion needs.
  - The config option `translate-online-mode-login` (default `true`) is kept from earlier builds; it is not part of upstream. With it `false`, or if the hook cannot be installed, the player is disconnected with "This server does not support online mode logins of 26.4+ clients". A failed hook also logs "Failed to hook into the session service, 26.4+ clients can't join this server in online mode" with a stack trace, at the first such login. (Build 6 logged "26.4+ clients cannot join this server in online mode without a proxy: <reason>" at startup instead, with a different kick message.)
- Only the Bukkit platform provides the session hook. On every other platform the default provider reports it unavailable, so a 26.4+ client is disconnected with the message above whenever the server asks for encryption; build 6 behaved the same. ViaVersion 5 no longer runs on BungeeCord at all (it fails to load there). A Velocity build that speaks 26.4 itself (the rig's 4.3.2-SNAPSHOT build 54 does) handles 26.4 clients without ViaVersion, so ViaVersion on such a proxy is not involved in the login.
- **1.19.1 and 1.19.2 servers** need `enforce-secure-profile=false` for any newer client; otherwise the server kicks with "Missing profile public key" after a successful login.
- **Cancelling item use** (since build 9). When a 26.4 client cancels using an item (it does so when the game pauses), the fork sends a release, so on pause a drawn bow fires and a trident is thrown, as older clients did when the game resumed. Every other item just stops being used. Since build 10 this is upstream's code (ViaVersion/ViaVersion#5190).
- **Biomes on servers before 1.15** (since build 8, upstream's code since build 12). 26.4 clients get the server's real per-column biomes there, so `emulate-26_3-biome-zoom` has no effect on those servers. Upstream's version reads the columns from the first four sections of the chunk, which every world on those servers has (256 blocks high).
- **Block biomes at chunk borders** (since build 7). With `emulate-26_3-biome-zoom` on (the fork's default), the fork resolves every block's biome like the 26.3 client did, reading the cells of neighbouring chunks, and sends a neighbour's biomes again once when cells it reads arrive or change. Upstream's zoom clamps corners outside the chunk to the chunk edge, because it does not keep neighbouring chunks, so near chunk borders it differs from vanilla (0.43% of blocks over the recorded Paper 26.3 corpus). This is on purpose: accuracy wins over upstream's simpler code. A neighbour that is not loaded yet is treated the same way until it arrives.

## Borrowing someone else's work

Other forks in the ViaVersion network often have a new version working first. Using one as a base is fine, after checking it:

- Diff it against upstream at its merge base and pin the exact commit hash.
- Build scripts, the Gradle wrapper, dependencies and CI files must be unchanged, or every change understood.
- Added code should import only ViaVersion, Netty, fastutil, `java.util` and test libraries. Look for network, file, process, reflection, class-loading and crypto use, hidden characters, and anything keyed to a specific player name, UUID or address.
- Binary data files must be plain NBT with registry names only.
- Keep the original author's commits and authorship in the history.

## History

- The 26.4 support is based on MWHunter's `feat/26.4` branch at commit `a255a0956` (audited), plus a protocol number change for rc-2.
- 26.4 released on 2026-12-08. The release is identical to rc-2 apart from the protocol number (778, no snapshot number) and the world data version, so the only change was the `register(...)` line.
- 2026-12-09: 26.4+ clients can join online-mode Spigot and Paper servers without a proxy (see "Online-mode login" above). Nine protocol fixes from an audit against vanilla: level events remap their block states, removed level events are played as sounds, `CANCEL_USE_ITEM`, the `intentionally_empty` sound, command argument context key set ids, the `item_snowball` particle, `current_down`, the swapped point of interest ids, stripping the connection properties from the handshake host, and backfilling tags. Block biome conversion is faster and changed neighbours are re-sent once. Items without sounds use the registered empty sound. Unsolicited login `options_applied` packets are rejected.
  - Online-mode joins verified with a logged-in 26.4 client and no proxy on: Paper 26.3, 1.21.11, 1.20.4, 1.19.2, 1.16.5, 1.12.2 and 1.8.8; Spigot 26.3, 1.21.11, 1.20.4 and 1.19.2. Servers before 1.20.5 were then checked for staying online with an offline client.
  - Fixed along the way: on servers before 1.20.5 the shared `RegistryDataRewriter.updateEnchantmentTerm` replaced `match_block` enchantment conditions with an effect-shaped dummy, which 26.4 clients reject (`channeling`). The 26.4 rewriter overrides it; every module after 26.3 inherits the base bug, so check it on the next version too.
  - When the next version after 26.4 is added, two more shared pieces need it: `DefaultRegistrations` applies `RegistryRegistrations.registerCommands1_19` (the 1.19-format `CommandRewriter1_19_4`) to every protocol from 1.19 on, but 26.4 changed the commands packet (Protocol26_3To26_4 replaces it with `CommandRewriter26_4`), so protocols from 26.4 on need a command rewriter that reads the 26.4 format. And the shared `ParticleRewriter.registerExplode26_4` (used `.since(v26_4)`) reads the now-optional explosion sound with `SoundRewriter.handleSoundHolder`, which cancels the whole explode packet when the sound has no mapping, where it should only leave the sound out (as `BlockItemPacketRewriter26_4` does).
- 2026-12-09, build 4: fixed modern clients being kicked with "You are sending too many packets!" a few seconds after dying on a 1.8 server. A 1.8 server answers a dead player's movement with position corrections, and ViaVersion kept sending movement and emulated idle packets while the client sat on the death screen, so corrections and teleport confirms ping-ponged until ViaVersion's own packet limiter kicked the player. The 1.8 to 1.9 step now tracks whether the player is dead (from the health update; cleared by join game, respawn or health above zero) and drops movement and idle packets while dead, as a real 1.8 client does.
  - Files: `v1_8to1_9/storage/MovementTracker.java`, `v1_8to1_9/rewriter/PlayerPacketRewriter1_9.java`, `v1_8to1_9/task/IdlePacketTask.java` and `v1_21to1_21_2/Protocol1_21To1_21_2.java`, with `DeadPlayerMovement1_9Test`. These are upstream files; upstream merged the build 5 version (see build 10).
- 2026-12-10, build 5: corrected the build 4 death fix, which stopped all movement from the moment health hit zero. A 1.8 server only finishes a death after accepting 20 movement packets, so the body did not slide with knockback and the server never marked the player dead until respawn. The first 20 movement and idle packets after death now go through, and only then does movement stop.
  - Same four upstream files and test as build 4. Upstream merged the same change as ViaVersion/ViaVersion#5178 after 5.13.0; since build 10 the fork uses upstream's code and keeps only `DeadPlayerMovement1_9Test`.
- 2026-12-09, build 4: performance. Per-block biome conversion for 26.4 clients (`v26_3to26_4/data/BlockBiomes26_4.java`) numbers blocks by biome directly and works out cell offsets only next to biome borders: about 20% faster with byte-identical output (checked by tests and against the previous code on 13,189 recorded Paper 26.3 chunks). The 1.13 to 1.14 chunk rewrite (`v1_13_2to1_14/rewriter/WorldPacketRewriter1_14.java`, an upstream file) checks heightmap and light flags once per palette entry instead of once per block. Measured with Sightline; the harness is in the test rig's `perf-test\`.
- 2026-12-10, build 6: items with no durability left no longer disappear for 26.4 players. They were missing from advancement icons and toasts, item-break particles (shown as missing-texture particles), dialogs, chat hover items and shulker box, bundle and crossbow contents, because 26.4 clients refuse to build an item whose damage is at or above its max damage. The 26.4 step now sends such items with one durability left and puts the real damage back on items the client sends to the server.
  - Files: `v26_3to26_4/rewriter/BlockItemPacketRewriter26_4.java` and `v26_3to26_4/rewriter/ComponentRewriter26_4.java` (the fork's own 26.4 step), with `ZeroDurability26_4Test`. Upstream fixed the same symptom in its own way ("Replace 0 durability for 26.4 clients"): once upstream's 26.4 support is public, prefer theirs and drop this change.
  - Not checked with a real client: inventory clicks and creative edits on zero-durability items are covered by unit tests only.
- 2026-12-10, build 6: kick and ban messages with hover text reach players again. A login-phase kick whose message contained hover text made ViaVersion throw on every server on 1.21.5 or newer with a newer client, so the player saw a generic "Internal Exception" instead of the server's message; kicks from servers on 1.21.4 or older reached 1.21.5+ clients without their hover text, because the json was left in the old format. The json hover handling in `NBTComponentRewriter` now works like the nbt one, and the 1.21.4 to 1.21.5 step converts the login disconnect message like every other component.
  - Files: `rewriter/text/NBTComponentRewriter.java` and `protocols/v1_21_4to1_21_5/rewriter/ComponentRewriter1_21_5.java`, with `NBTComponentRewriterJsonTest` and `LoginDisconnect1_21_5Test`. These are upstream files and the bug is upstream issue ViaVersion/ViaVersion#5179. Upstream fixed the `NBTComponentRewriter` part itself (see build 7); the 1.21.4 to 1.21.5 login disconnect conversion is kept on purpose although upstream declined it (see build 10).
  - Known gap: item hovers in login kicks from servers on 1.20.4 or older arrive without the item's custom name.
- 2026-12-12, build 7: based on upstream ViaVersion 5.13.0, the first upstream release with official 26.4 support. Upstream's 26.4 implementation is now the base (login key exchange, session hook, biome handling, zero durability, level event sounds, JSON hovers and so on); the fork keeps only what upstream does not have or does worse. Version stays `5.13.0-mc26.4-SNAPSHOT`, jar name and unofficial labelling unchanged. Merged, not rebased (see step 2).
  - Kept on top of upstream: the 1.8 death movement fix (builds 4 and 5, upstream PR #5178 still not merged) with `DeadPlayerMovement1_9Test`; the 1.14 chunk speed-up; the 1.21.4 to 1.21.5 login disconnect conversion (part 2 of the build 6 hover fix; upstream fixed part 1 in "Handle JSON hover events for 1.21.5+ as well"); zero durability on top-level items (upstream only handles nested items and hovers); stripping the handshake host properties of every 26.4 handshake (upstream only does it for hosts over 255 characters); cancelling item use the way vanilla does for `CANCEL_USE_ITEM`; the `extinguish_fire` level event sound and the block states of the silent-destroy and brush-complete level events; the `intentionally_empty` sound in registries, item hovers and the empty-sound check; the snowball item particle; the `current_down` radius; flowing fluids in enchantments; the swapped lightning rod and test instance POI ids; the `sounds_wooden` block sound tag and the renamed entity tags; vanilla-exact block biomes across chunk borders (see the biome option below); the session hook on Spigot-mapped servers and the `translate-online-mode-login` option (see Known limitations).
  - Dropped for upstream's approach: the fork's own 26.4 login implementation, `match_block` enchantment terms (upstream writes a valid empty `all_of`), per-argument command context key set ids (upstream sends the generic set), rejecting unsolicited login `options_applied` packets, the JSON show_item hover conversion (upstream drops item components from JSON hovers), and every 26.4 snapshot, release candidate and release commit.
  - Biomes: upstream's `emulate-26_3-biome-zoom` option is kept by name but now defaults to `true` in this fork, and when on it uses the fork's resolution (neighbour chunks included, changed neighbours re-sent once) instead of upstream's edge-clamped zoom. On 400 random chunk columns: fork 100% of blocks match vanilla 26.3, upstream zoom 98.68% (exact away from chunk edges), upstream's blocky default 94.39%; cost about 1.05 ms vs 0.95 ms per 24-section column. With the option off, upstream's blocky expansion is used.
  - New fix: upstream 5.13.0 disconnected every 26.4 client right after login on servers that enable compression in the send promise and add the decompressor after ViaVersion's decoder (seen offline on Paper 1.8.8 and 1.12.2; an online-mode join on Spigot 1.20.4 also failed without the fix, 2 of 2 tries, and works with it, 3 of 3): it holds compression back until the client acknowledges it, and ViaVersion only fixed the handler order on the next write. `BukkitDecodeHandler` now fixes the order itself. Build 6 was not affected. Upstream merged the same fix (ViaVersion/ViaVersion#5189) after 5.13.0; since build 10 it is upstream's code.
  - Checked against build 6: probe suite 90 MATCH (same 2 DIFF as build 6), tour, item hovers in login kicks on 1.21.11/1.21.4/1.20.4 (42/42), 1.8 deaths, zero durability, custom enchantments, older clients with and without ViaBackwards 5.13.0, offline joins from 1.8.8 to 26.3, online-mode joins with a real signed-in client on Paper 1.8.8, 1.12.2, 1.16.5, 1.19.2, 1.20.4, 1.21.11 and 26.3, Spigot 1.19.2, 1.20.4, 1.21.11 and 26.3, and through BungeeCord to a Paper 26.3 backend, and the recorded chunk corpus.
  - Not changed: `NBTComponentRewriter` (upstream's fix replaced the fork's), `ItemRewriter` advancement positions (upstream has the same fix).
- 2026-12-12, build 8: two fixes on top of build 7.
  - Cancel item use (upstream issue ViaVersion/ViaVersion#5185): when a 26.4 client cancels using an item (for example by opening the pause menu), the fork sends a release for every item except bows, crossbows and tridents, which works on every server version and in both hands with no slot switch. Bows, crossbows and tridents in the main hand on 1.16+ servers still use the slot switch. Files: `v26_3to26_4/rewriter/EntityPacketRewriter26_4.java`, `v26_3to26_4/storage/ProtocolStorables26_4.java`, with `Protocol26_4Test`.
  - Biomes on servers before 1.15 (upstream PR ViaVersion/ViaVersion#5184 fixes the same thing with a different design): 26.4 clients get the server's real per-column biomes, 100% match instead of about 98%. Files: `v1_14_4to1_15/rewriter/WorldPacketRewriter1_15.java` and `storage/BiomeColumnsStorage.java` (upstream files), `v26_3to26_4/rewriter/BlockPacketRewriter26_4.java`, with `BiomeColumns26_4Test`. At the next rebase, check whether upstream merged #5184 and drop the fork's copy if so.
- 2026-12-12, build 9: cancel item use is now one line, the same as upstream PR ViaVersion/ViaVersion#5190. A 26.4 client's `CANCEL_USE_ITEM` is sent to the server as `RELEASE_USE_ITEM`, on every server version and in both hands. Older clients keep using an item while the game is paused and send a normal release when it resumes, so a release is the faithful translation (pointed out by an upstream reviewer); build 8's hotbar and off hand item tracking and the slot switch for bows, crossbows and tridents on 1.16+ are removed. Files: `v26_3to26_4/rewriter/EntityPacketRewriter26_4.java`, `v26_3to26_4/storage/ProtocolStorables26_4.java`, with `Protocol26_4Test`. Upstream merged #5190 after 5.13.0 (see build 10).
- 2026-12-13, build 10: based on upstream `master` at 287141a0b (5.13.1-SNAPSHOT, after the 5.13.0 release), merged with a merge commit like build 7. Version `5.13.1-mc26.4-SNAPSHOT`.
  - Upstream merged four of the fork's fixes, and the fork now uses upstream's code for them: dead player movement on 1.8 servers (#5178, builds 4 and 5), reading the session service record through its fields (#5188), the compression order on older servers (#5189) and cancel use item as a release (#5190). Upstream's code behaves the same as build 9 for the death movement, the compression order and cancel use item. For the session record it is the fork's PR as submitted, which is simpler than the build 7 to 9 code (see Known limitations). `DeadPlayerMovement1_9Test` and `Protocol26_4Test` stay; the death test no longer checks `MovementTracker#isDead`, which upstream's version does not have.
  - New from upstream: on servers before 1.17, 1.17+ clients see the smoke of dying mobs again (#5045), and the build fetches its Gradle plugins through the PaperMC repository instead of Maven Central.
  - Kept on purpose although upstream closed ViaVersion/ViaVersion#5191: the conversion of legacy hover and click events in login disconnect messages for 1.21.5+ clients from 1.21.4 and older servers (`v1_21_4to1_21_5/rewriter/ComponentRewriter1_21_5.java`, `LoginDisconnect1_21_5Test`). The maintainer's reason was that old clients never rendered those events. Do not drop it at a rebase.
  - Still kept on top of upstream: the 1.14 chunk speed-up; the login disconnect hover conversion above; zero durability on top-level items; stripping the handshake host properties of every 26.4 handshake; the `extinguish_fire` level event sound and the block states of the silent-destroy and brush-complete level events; the `intentionally_empty` sound; the snowball item particle; the `current_down` radius; flowing fluids in enchantments; the swapped lightning rod and test instance POI ids; the `sounds_wooden` block sound tag and the renamed entity tags; vanilla-exact block biomes across chunk borders with `emulate-26_3-biome-zoom` on by default; real biome columns on servers before 1.15 (build 8, upstream PR #5184 still not merged); the `translate-online-mode-login` option.
- 2026-12-13, build 11: picking blocks and entities (middle click) works for 1.21.4+ clients on Bukkit servers older than 1.21.4 the way it did for older clients. Those clients ask the server to do the pick, and `BukkitPickItemProvider` answers it; it gave nothing for wall signs, torches, banners, heads and coral fans on 1.13 to 1.19 servers, for item frames and every entity except mobs, and nothing or the wrong item for crops, stems, potted plants, redstone wire, tripwire, cocoa, filled cauldrons, plant blocks, candle cakes and piston heads. It now gives what the older vanilla client picked (checked against the decompiled 1.18.2 and 1.21.3 clients); on 1.9 to 1.12 signs and banners pick and directional blocks no longer use the block data value as damage; ctrl-pick copies block entity data on all 1.13+ servers except container contents; spawners pick nothing below 1.19.4.
  - File: `bukkit/.../providers/BukkitPickItemProvider.java` (an upstream file, the bug is upstream's). Plain Bukkit API, no NMS. A copy on upstream `master` is the branch `fix-pick-item` in AshleyThew/ViaVersion (review PR 5 there); not sent upstream yet. At the next rebase, check whether upstream fixed it and drop the fork's copy if so.
  - Checked with the probe bot on Paper 1.8.8, 1.12.2, 1.16.5, 1.18.2, 1.19.2, 1.20.4 and 1.21.3, creative and survival, against upstream `master` (rig `pick-test\`): no previously correct case changed. Still wrong: mob spawn eggs on 1.16.5 and older (no API), banners on 1.8.8, blocks without an item form on 1.12 (skulls, beds, doors, cakes, repeaters, flower pots), and 1.9 to 1.11 servers, which have no `Material#isItem` and pick no blocks. Not run: 1.13 to 1.15, Spigot, a real client.
- 2026-12-14, build 12: based on upstream `master` at 520437d32, merged with a merge commit like builds 7 and 10. Version stays `5.13.1-mc26.4-SNAPSHOT`.
  - New from upstream: real biome columns on servers before 1.15 (ViaVersion/ViaVersion#5184), the dying pose on 1.14 servers, entity events shared fully between protocols, no buffer handling for inactive connections, fewer allocations in recipe rewriting, the new potions in serverbound item data, the interpolation flag of 26.4 entity data when the server sends one (#5195), a faster 26.3 to 26.4 biome expansion and a packet wrapper that keeps its values in one array.
  - Upstream's pre-1.15 biome columns replace the fork's build 8 version. The 1.15 conversion now passes the 256 columns through in the biome array for 26.4 clients and `BlockPacketRewriter26_4` spreads them over every section, so the fork's `BiomeColumnsStorage` (which held the columns per chunk until the same packet reached 26.4) is removed. `BiomeColumns26_4Test` now runs upstream's code path (the 1.15 conversion, then the 26.4 chunk) and passes every case it checked before: columns in both zoom modes, chunks held back or sent twice, uniform columns, biome -1 turned into 0, and 1.15+ servers left alone. The cases about stored columns of dropped packets and forgetting them on join no longer apply, as nothing is stored.
  - Kept on purpose: the fork's vanilla-exact block biomes across chunk borders (`data/BlockBiomes26_4.java` and the per-player cells in `ProtocolStorables26_4`), not upstream's zoom (see Known limitations). Upstream's optimisations in f6fe75218 (skipping the maths when all eight corners match, per-axis squares, packing the indexes directly) were already in the fork's version, so nothing was ported and its output is unchanged: `BlockBiomes26_4Test` passes and the recorded corpus (13,189 Paper 26.3 chunks, 633,072 sections) gives exactly the same bytes. With the option off, upstream's faster quart expansion is used.
  - `BukkitPickItemProvider` keeps the build 11 version.
  - Still kept on top of upstream: the 1.14 chunk speed-up; the login disconnect hover conversion; zero durability on top-level items; stripping the handshake host properties of every 26.4 handshake; the `extinguish_fire` level event sound and the block states of the silent-destroy and brush-complete level events; the `intentionally_empty` sound; the snowball item particle; the `current_down` radius; flowing fluids in enchantments; the swapped lightning rod and test instance POI ids; the `sounds_wooden` block sound tag and the renamed entity tags; vanilla-exact block biomes across chunk borders with `emulate-26_3-biome-zoom` on by default; middle-click picking on older Bukkit servers (build 11); the `translate-online-mode-login` option.
  - Taken from open upstream pull requests (not merged upstream yet). At each rebase, check every one: once upstream merges it, drop the fork's copy for upstream's code; if upstream rejects it, decide again whether to keep it.
    - #5201 (florianreuth), as submitted: the `minecraft:mod_list` payload a 26.4 client sends during configuration is not passed to older servers; 26.3 clients never sent it (`ClientHandshakePacketListenerImpl#handleLoginFinished`).
    - #5200 (florianreuth), reduced: when a 26.4 client pings a server whose address resolved elsewhere (SRV records), it sends the resolved host and port with the entered address in the `_o` parameter; 26.3 clients pinged the entered address (`ServerStatusPinger`) and joined the resolved one (`ConnectScreen`). For status pings the fork now sends the entered host and port. Joins needed nothing, because the fork already strips every query parameter. The fork's version also ignores a malformed `_o` value or port instead of failing. Test: `Protocol26_4Test#testStatusPingUsesEnteredAddress`.
    - #5199 (CryLegende), with a corrected comment: items with a custom name, item name or lore in text components get `tooltip_display` with `split_lines` false. It matters for items in dialogs: 26.4 dialogs wrap item tooltips at 170 pixels unless told not to (`Tooltip#createForItem`), 26.3 dialogs never wrapped them. Chat hovers do not wrap on 26.4 (`GuiGraphicsExtractor#setTooltipForNextFrame`), so the PR's description is wrong there, but the change is harmless. Test: `LongTooltipLines26_4Test` (from the PR).
    - Not taken: #5194 (idle movement through the movement provider; a maintainer said the current 1.21.2+ handling is how it is meant to work, and the Bukkit part feeds packets into the server's handler), #5171 (attack speed base 23.2; the client never applies held item attribute modifiers itself, so the axe case could not be shown). Upstream's 8c575f0ed (in this build) already fixes what closed #5196 was about.
- 2026-12-15, build 13: based on upstream `master` at 9ce745ee2, merged with a merge commit. Version stays `5.13.1-mc26.4-SNAPSHOT`.
  - New from upstream: the teleport reply position rewrite that fixes the riding teleport loop on 1.8 servers (ViaVersion/ViaVersion#5041). Upstream also merged #5201 (mod list filter), identical to the fork's build 12 copy, so that one is no longer a fork change.
  - 26.4.1-rc-2 clients are accepted: `ProtocolVersion.v26_4_1 = register(779, 355, "26.4.1-rc-2")` and `Protocol26_3To26_4` is registered for both 26.4 and it. The rc's wire protocol is identical to 26.4 (every network, registry and data class in the client jar matches). 779 is a placeholder, 355 the rc's snapshot number. When 26.4.1 final ships, read its protocol number and diff the jar again: if it is 778, drop `v26_4_1` and make 26.4 a sub-version range; if it is 779, rename the entry to `register(779, "26.4.1")`. rc-1 is not registered.
- 2026-12-16, build 14: based on upstream `master` at 82f305a9f, merged with a merge commit. Version stays `5.13.1-mc26.4-SNAPSHOT`.
  - New from upstream: 26.4.1 as protocol 779 with an empty `Protocol26_4To26_4_1`. This replaces build 13's placeholder `v26_4_1` entry for 26.4.1-rc-2, so rc-2 is no longer accepted.
  - Fork only: `ProtocolVersion.v26_4_1_rc3 = register(780, 356, "26.4.1-rc-3")`, and `Protocol26_4To26_4_1` is registered for both 26.4.1 and it, so 26.4.1-rc-3 clients (snapshot protocol 356) can join before the release. rc-3 differs from rc-2 on the wire only in length limits of the mod list payload, which the fork drops. 780 is a placeholder: remove the entry once 26.4.1 is released, or replace it if another release candidate comes first.
- 2026-12-17, build 15: based on upstream `master` at 66d297686 (the 5.13.2 release), merged with a merge commit. Version `5.13.2-mc26.4-SNAPSHOT`.
  - New from upstream: 26.4.1 clients send game rules as registry ids in `SET_GAME_RULE` (`Protocol26_4To26_4_1`, `GameRules26_4_1`), on-ground tracking that ignores teleport confirms on 1.8 servers, `split_lines` false for items in dialogs, and keeping TCPShield handshake hosts unchanged.
  - 26.4.1-rc-4 clients are accepted instead of rc-3: `ProtocolVersion.v26_4_1_rc4 = register(780, 357, "26.4.1-rc-4")` on `Protocol26_4To26_4_1`. rc-3 sent game rule names, so it cannot share upstream's 26.4.1 translation and is dropped. rc-4 differs from rc-3 on the wire only in `ServerboundSetGameRulePacket` (registry id instead of name, value at most 64 characters, at most 256 entries); `GameRules26_4_1` matches rc-4's `game_rule` registry order exactly (59 rules, from the rc-4 server's `--reports`). 780 stays a placeholder.
  - Conflicts: `RegistryDataRewriter26_4` keeps the fork's empty sounds, flowing fluids and particle fixes plus upstream's dialog `split_lines`; the fork's own copy of that (`keepLongTooltipLines`, from #5199) is dropped, since upstream's covers every dialog item and 26.4 only uses `split_lines` for widget tooltips, not chat hovers. The handshake takes upstream's TCPShield check (hosts up to 255 characters that contain `///` are left alone, because TCPShield signs the full host) and keeps the fork's status ping `_o` handling, which now also leaves TCPShield hosts alone.
  - Build note: an incremental build after a version bump can keep the old version in `plugin.yml` (the version is not a declared input of `processResources`); build with `clean` after changing `projectVersion`.
