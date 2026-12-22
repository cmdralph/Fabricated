# Fabricated: changelog

What changed, and how it was verified, newest first. What is open and what comes next is in
[`roadmap.md`](roadmap.md); this file is the history.

## 2026-12-22: why Essential's client now and then hung in CI (HANG-1)

- **HANG-1** closed: not Fabricated's. On Linux, Minecraft 26.3 looks for its Vulkan library as it starts while Essential
  loads one of Java's on a thread of its own, and the two can block each other in the C library's loader, before any mod
  loads. Read in the harness's look from outside at the client that hung in run 51097142416, the first with its threads.

## 2026-12-22: Forge runs pre-launch entrypoints before it constructs any mod (ENTRY-5)

- **ENTRY-5** (P0), fixed on Forge 43 to 67: a Fabric mod whose pre-launch entrypoint works through Mixin, as Essential's
  loader does, could now and then stop the game as it started ("Attempted to pop prepare.pre.attach.methods.plugin but
  the stack is empty", seen once, on a Forge 52 client). Those entrypoints ran beside other mods' construction; they now
  run as Forge makes the last Fabric mod's container, before it constructs any mod. Forge's mod list isn't filled yet
  then; a Fabric mod can still register its config through Forge Config API Port there. Verified on servers and
  clients of all eight Forge versions, with Essential's two launches on each; the race itself was not reproduced.

## 2026-12-22: early writes and Fabric conditions on Forge 52 to 67 (REG-15, REG-16, CI-8, MIX-3)

- **REG-15** (P0), fixed on Forge 52 to 67: a Fabric mod that built a block or an item before Forge's registration, such as
  from its pre-launch entrypoint, stopped the game with "Registry is already frozen", with or without Fabric API.
- **REG-16** (P1), fixed on Forge 52 to 67: a Fabric mod can add to a vanilla registry, such as the custom stats, before its
  main entrypoint.
- **CI-8** (P1), fixed on Forge 52 to 67: a Fabric resource condition named in `forge:condition` is asked, and written back.
  Before, the data didn't load, or, for a data pack registry's entry (from 26.3 recipes, advancements and loot tables too),
  the world didn't. Not beside a mod providing Fabric API's resource conditions module. Forge 52 also has a check of a
  Fabric brewing recipe.
- **MIX-3** (P3): Forge's mixin configs require `@Overwrite`, as NeoForge's do, so a method that would silently replace a
  game method stops the launch. Forge 43's and 47's own configs are still to do.
- **HANG-2** closed: Minecraft 1.21.1's own fault, gone by 1.21.11. A stopping server can wait for itself to unload a chunk
  that was called back; the four hangs seen in CI were all on 1.21.1.
- **HUD-9** leaves the open findings for the roadmap's *Not in this pass*: hooks of Apoli and Puzzles Lib in the health
  drawing NeoForge split up stay a known limit the report names. The repair tried could move a hook without what it needs.
- **CORPUS-131** and **CORPUS-66** confirmed by release dry run 50931202289: the advanced corpus's client joins and leaves its
  world on Forge 1.19.2, and Origins' screen no longer holds it on 1.21.1. **CORPUS-133** opened: on Forge 1.19.2 and 1.20.1 that client's
  clicks and key presses on a screen asked none of Fabric API's events.
- **CI**: Forge's fast matrix starts a server without Fabric API, and a small test mod writes to registries from pre-launch.

## 2026-12-21: PolyPlus 2.7.11 joins a world on NeoForge, channels announced after the join (NET-18, NET-19, NET-20)

- **NET-18** (P0), fixed on every NeoForge version: PolyPlus 2.7.11, released the same day, stopped the game as it
  joined a world. It sends Fabric API's own `RegistrationPayload` to announce its channels, a class Fabricated's
  networking module didn't have. It has it now, and sends it as NeoForge's register packet.
- **PROVIDER-24** (tests): both checks of payload sizes (NET-17) know that Forgified Fabric API keeps a size and never
  reads it, so `client-ffapi` no longer fails on 26.1.2 and 26.2 for it.
- **CORPUS-131** (P1), fix to be confirmed by the next extended run: a client on Forge 1.19.2 with BCLib 2.1 closed its
  connection as it joined. BCLib adds two registries by two mixins of one name, and Fabricated kept only the first one's
  hook. The advanced corpus run no longer asks for vanilla's debug lines, which never reached its log; the Forge test
  mod logs why a connection closes instead.
- **NET-19** (P1), fixed on every NeoForge version: channels a server or client announces or withdraws after the join now
  reach `canSend`, `getSendable` and the channel events. What a connection keeps of them is bounded.
- **NET-20** (P2), fixed on every NeoForge version: a register packet a mod constructs itself no longer fails to encode.
- **Found** by the v0.6.0-beta.5 release's dry run, whose `client-polyfrost` runs take the newest PolyPlus.
- **Verified** (local runs, 2026-12-21): the servers on all six NeoForge versions; on 26.3 `registration-payload` fails
  with the packet left as the mod made it. PolyPlus itself and Forgified Fabric API's client run in extended CI alone.

## 2026-12-21: CI's clients get all their JVM options, corpus clients close a waiting screen, a hung client is looked at from outside (CORPUS-66, HANG-1)

- **The game got only the first of its JVM options** on every client run: HeadlessMC joins its arguments with spaces and
  splits the result itself. So mc-runtime-test ran its game tests, its default, where CI had turned them off, and
  CORPUS-131's debug level never arrived. The options now carry their own quotes (`client_jvm_args`).
- **CORPUS-66:** the corpus clients close a screen that waits for the player's choice (Origins') and name it in a
  warning, so the run finishes and says what loaded.
- **HANG-1**, diagnosis only: when a client's JVM answers no SIGQUIT, the harness reads its threads from `/proc` and with
  `jhsdb jstack`, and says when no Java process but the launcher's is left. The threads that launch the game are shown
  too.
- `SMOKE_JVM_ARGS`, which no run needs, is gone.
- **Verified:** CI's script tests; read in HeadlessMC 2.10.0's and mc-runtime-test 4.5.2's source that the options arrive
  and that each game version's build then logs the "Successfully finished." the harness waits for. No client has run
  with it yet, and `jhsdb` has not yet met a game that hangs.

## 2026-12-21: Iris's particles on NeoForge 1.21.1, JEI's key binding reset on NeoForge 26.2 to 26.4 (IRIS-3, LAMBDA-15)

- **IRIS-3** on NeoForge 1.21.1: where NeoForge leaves no place for Iris's translucent particle hook, its two other
  particle phase hooks are left out with it, so particles are all drawn, once. Before, block breaking and translucent
  particles would not have been drawn (read in the code, not seen in play). Iris loses its order of particles and its
  translucent particle shader there.
- **LAMBDA-15** on NeoForge 26.2 to 26.4: JEI's hook of the key binding screen's reset button applies. NeoForge adds a
  lambda of its own before vanilla's, which it changes and gives the next number.
- **Verified:** core's whole build; Iris-shaped and JEI-shaped mixins against the real classes of NeoForge 21.1.265 and
  26.1.2 to 26.4 and vanilla's. No client has run with either yet.

## 2026-12-21: chat and early blocks beside Forgified Fabric API on Forge 1.20.1 (CHAT-1, REG-15)

CI's run with Forgified Fabric API found two faults in the entry below before it was merged into `forge-legacy`.

- **CHAT-1** on Forge 47: Fabricated leaves ordinary chat to Forgified Fabric API's own message module, which decorates it
  in Forge's chat event. With both, a message was decorated twice. The test takes the one answer that differs, a
  decorator run on Forge's worker thread, as the provider's.
- **REG-15** on Forge 47: a block or an item built before Forge's registration takes its holder from a frozen registry
  too. The check had passed because Fabric API's registry sync, in every run but that one, holds the bootstrap's freeze
  back; that, and not Forge, is also why it passes on Forge 52 to 67 (`roadmap.md`).
- **Verified** (local run, 2026-12-21): the server on Forge 1.20.1 with a stand-in for the registry sync module, where
  `early-content` failed without the fix and passes with it. Forgified Fabric API itself runs in CI alone.

## 2026-12-21: Ledger logs an item put on a campfire (LOCAL-6), and stems on Forge (SEAM-12)

- **LOCAL-6** (P1), fixed on NeoForge 21.1 to 26.3 and Forge 52 to 66: Ledger's logging of an item put on a campfire was
  left out. The platforms' `CampfireBlock.useItemOn` no longer holds the block entity in a local where the player's stat is
  awarded; they keep the campfire cast from it, the same object, which the hook now takes.
- **SEAM-12** on Forge: vanilla's farmland check in a crop's growth speed goes back for melon and pumpkin stems (1.19.2 to
  1.21.11) and the pitcher crop (1.20.1 on), so Fabric mods' hooks of it run for them. A stem on 26.x keeps Forge's.
- **SCREEN-4** (P3): the report says why FancyMenu's title screen condition is left out on NeoForge 1.21.11 to 26.4 and
  Forge, as it did on NeoForge 1.21.1 (SCREEN-3).
- **PROVIDER-19** closed. **HANG-1** and **HANG-2** each happened three times by now, read in CI's logs, and are faults to
  trace; **PRE-27** and **SIG-4** stay open, with what was read of them (`roadmap.md`).
- **Verified** (local run, 2026-12-21): core's build and tests; pre-flight over the real `CampfireBlock` of NeoForge
  21.1, 26.1.2 and 26.2 and Forge 52. Ledger and Balm themselves run in extended CI alone.

## 2026-12-21: chat decorators and early registration on Forge 1.19.2 and 1.20.1 (CHAT-1, REG-15)

- **CHAT-1** (P2), fixed on Forge 43 and 47, so on every version: Fabric API's `ServerMessageDecoratorEvent` runs for
  ordinary chat, after Forge's own chat event and on the message it leaves, and not for a message the event cancelled.
- **REG-15** (P0), fixed on Forge 47 for a Fabric mod that registers a block or an item from `RegistryDataLoader`'s class
  initializer, as WorldWeaver does on 26.3: "Can not register to a locked registry" stopped the game. Forge 52 to 67
  need no fix there. What is open on Forge is in `roadmap.md`.
- **Forge 43** reports a stop only for the resource reload failure the client stops on (`MinecraftReloadFailureMixin`,
  CORPUS-129), not for one the game recovers from. Read in Forge's code; it hasn't run on a client.
- **FLUID-7's check** of a fish in a water-tagged Fabric fluid, and of the game's own water checks, runs on Forge 43 and 47
  too, and `chat-decorator` checks that a Fabric decorator runs on the server's thread.
- **HANG-2**, seen once in CI on NeoForge 1.21.1, is in `roadmap.md`: a client that never finished leaving its world.
- **CI's script tests** run on the platform branches again: those of `ci/smoke.sh` needed NeoForge's adapter, which only
  `main` has, and stopped there. The three that check the adapter itself are left out where it isn't.
- **Verified** (local runs, 2026-12-21): the runs `server` and `server-standins` on Forge 1.19.2 and 1.20.1, and `server`
  and `server-fapi`, whose Fabric API the decorator needs, on NeoForge 1.21.1 and 26.4, with no check failing. Without
  the fixes `chat-decorator` failed on both Forge versions and `early-content` on 1.20.1; with FLUID-7's mixin taken out,
  `fluid-types` fails there too. Not run: clients, 1.19.2's chat preview.

## 2026-12-21: a Fabric model's sprite in the view from inside its block, on NeoForge 26.2 and 26.3 (PART-5)

- **PART-5** (P3), fixed on NeoForge 26.2 and 26.3: the view from inside a Fabric block model shows the model's level-aware
  particle sprite. NeoForge asked the model with an empty level there. 26.1.2 and 26.4 ask with the level themselves, so
  26.1.2 never had the fault, though the finding named it.
- **Checked** in CI by `frapi-screen-effect-sprite`, new on NeoForge 26.1.2 to 26.4, which looks at the level and the position the
  model is asked with. The four versions build, and the 26.1.2 and 26.3 servers pass (local run, 2026-12-21). Beside
  Forgified Fabric API on 26.2, whose renderer module leaves NeoForge's empty level, the check is skipped (release dry run
  50931202289).

## 2026-12-21: chat decorators on Forge 52 to 67 (CHAT-1)

- **CHAT-1** (P2), fixed on Forge 52 to 67 as on NeoForge: Fabric API's `ServerMessageDecoratorEvent` runs for ordinary
  chat, after Forge's own chat event and on the message it leaves, and not for a message the event cancelled. It is still
  open on Forge 43 and 47 (`roadmap.md`).
- **REG-15** doesn't happen on Forge where WorldWeaver builds its block: the check for it, now run on Forge 52 to 67
  too, passes there on a server without a fix.
- **The check of payload sizes with a decode predicate** (NET-17) failed on Forge 26.3, where Fabric API's own networking
  runs: it checks the size only of a payload it joins from parts, and the test sent one whole. It asks for that refusal
  only on NeoForge now, where Fabricated checks every payload.
- **Verified** (local runs, 2026-12-21): the run `server` on Forge 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3 and 26.4 and on
  NeoForge 26.3 and 26.4, with no check failing. Without the fix, `chat-decorator` failed on Forge 1.21.1 and 26.3. Not
  run: clients.

## 2026-12-21: NeoForge 1.21.1's jar asks for 21.1.186 (LOOT-5)

- **LOOT-5** (P1): on NeoForge 21.1.1 to 21.1.185 a Fabric mod using the loot API stopped the server, or a client's
  world, from loading, as those builds lack what it asks NeoForge for. The 1.21.1 jar now asks for 21.1.186 (June 2025)
  or later, so NeoForge names the version to install.
- **Verified** (local runs): `server`, `server-fapi`, `server-alone` and `server-oldest` on NeoForge 1.21.1 with no check
  failing, `server-oldest` on 21.1.186; 21.1.185 refuses to start, naming the version it needs.

## 2026-12-21: WorldWeaver on NeoForge, chat decorators, payload sizes, old library copies and older NeoForge builds (REG-15, CHAT-1, NET-17, CACHE-5, CI-20, MIXEXT-5, LOOT-6, LOADER-8)

- **REG-15** (P0 with WorldWeaver 26.302 on 26.3, so with BetterEnd and BetterNether), fixed on every NeoForge version: a
  Fabric mod that builds a block or an item before NeoForge's registration events no longer stops the game with
  "Registry is already frozen". Fabricated opened a frozen registry for an early registration (REG-3), but not for the
  holder a block takes in its constructor. Forge's half is open (`roadmap.md`).
- **CHAT-1** (P2), fixed on every NeoForge version: Fabric API's `ServerMessageDecoratorEvent` runs for ordinary chat, as
  on Fabric, and not for `/say`, `/msg` and the like alone. It runs after NeoForge's own chat event, on the message that
  leaves, and not for a message the event cancelled. Forge's half is open.
- **NET-17** (P3), fixed on NeoForge 1.21.11 to 26.4: the largest size a mod gives `PayloadTypeRegistry.registerLarge` is
  enforced by Fabric's rule. A larger payload closes the connection before the mod's codec reads it, whole or in
  NeoForge's parts, and a negative size is refused at registration. NeoForge still joins the parts up to its own limit
  first.
- **CACHE-5** (P3), fixed on NeoForge 1.21.11 and 26.x: the copy of a jar left without Fabric Loader's API (Forgified
  Fabric API's nested loader, up to 64 MiB) is kept in the translation cache and deleted once no launch has used it for
  `cache.maxUnusedLaunches` launches; nothing deleted it before. The older `.fabricated/loader-api` folder goes too.
- **MIXEXT-5, LOOT-6** (P0), fixed: with a Fabric mod, the game stopped on NeoForge 26.1.2 before 26.1.2.114 and on 26.3
  before 26.3.0.92, in v0.6.0-beta.4 too. One of Fabricated's hooks had a form older MixinExtras releases can't read, and
  its loot bridge asked unnamed loot tables for their names.
- **LOADER-8** (P1): the jars ask for NeoForge 26.1.2.95, 26.2.0.49-beta and 26.3.0.24-beta or later, the first builds the
  test mods' server starts on. On an older one NeoForge now names the version to install, where the game stopped.
- **CI-20** (CI only): `server-alone` starts Fabricated as the only mod on every NeoForge version, and `server-oldest`
  (extended, informational) runs the test mods on the oldest NeoForge build the jar accepts. `ci/smoke.sh` runs on
  macOS's bash 3.2. The first runs on old builds found the three above and **LOOT-5** (open): a Fabric mod using the loot
  API stops NeoForge 21.1.1 to 21.1.185.
- **Verified** (local runs, 2026-12-21): the runs `server`, `server-fapi`, `server-standins` and `server-alone` on all six
  NeoForge versions, with no check failing; `server-oldest` on each, which passes but on 1.21.1 (LOOT-5); and the shared
  modules' 954 unit tests. Not run: clients, Forge, and
  WorldWeaver itself.

## 2026-12-18: the v0.6.0-beta.4 release notes cover what landed since 2026-11-19

- `docs/releases/v0.6.0-beta.4.md` adds NeoForge 26.4 (beta), Fabric API 0.169.4 on NeoForge 26.3, and CORPUS-132,
  PRE-38, PKG-7, PKG-8, FLUID-6, FLUID-7, EVENT-1, LOADER-7, NET-15, NET-16, LIB-4 and CFG-5. The version is unchanged:
  v0.6.0-beta.4 was never published, as GitHub was unreachable.

## 2026-12-17: Fabric mods using Forge Config API Port work on NeoForge 26.4 (CFG-5, CI-18)

- **CFG-5** (P0 with Traveler's Backpack), fixed on NeoForge 26.4: Fabricated provides Forge Config API Port's Fabric
  API version 6, the port's for 26.4, on NeoForge's config system, as it does version 5, and a mod's references to the
  port's copies of FML's config classes, which version 6 moved to packages of its own, are NeoForge's. Before, a mod
  using it failed to start (`ClassNotFoundException: fuzs.forgeconfigapiport.fabric.api.v6.ConfigRegistry`), and
  Traveler's Backpack's data, naming items it never registered, then stopped the game. The port's own jar can't load
  there: FML 13 seals the loaded config type that its config classes implement.
- **CI-18** (CI only), fixed: the check of early configuration tasks (NET-15) failed beside a mod that refuses clients
  without it, as Tech Reborn does, and beside Fabric API's mod protocol sync, an early task of its own that the check's
  client can't answer. The test's connection now stays open when it is refused, and a check of its own fails on a
  refusal where no such mod is installed; where another mod's early task runs first, the check is skipped, naming it.
- **Verified:** the build of every NeoForge version, core's tests (the renames and the screen constructors in
  `PlatformRenamesTest`, `theConfigPortOfMinecraft264IsReplacedToo`), CI's script tests and the mixin inventory; every
  server scenario on NeoForge 26.4, 26.3 and 1.21.1 (local runs, 2026-12-17), with the test mod's new check of version
  6 (`neoforge-config-port`). A 26.3 server whose mods refuse the test's client in both events passes
  `early-configuration-tasks`, and `early-configuration-refused` fails there. Version 6's screens are read in the code
  and unit-tested alone (`roadmap.md`, *Unverified*).

## 2026-12-17: CI's dropped item check no longer depends on the world's spawn being dry (CI-17)

- **CI-17** (P3, CI only), fixed: where the world's spawn was under water, the item the renderer API's test mod leaves
  beside the player floated up, out of view, and `frapi-item-dropped` failed (NeoForge 1.21.11's client in the extended
  run 50157775439). Its cell is a structure void now, which water can't flow into.
- **Verified:** on a 1.21.11 server, under water, an item in a cell of air rose 1.8 blocks in about six seconds, and one
  in a structure void stayed where it was; the test mods build for every NeoForge version. No client has joined a world
  under water since.

## 2026-12-17: mixins that use an optional mod's classes no longer stop the game without that mod (CORPUS-132)

- **CORPUS-132** (P0 on Forge 26.2 and 26.3 clients with the advanced corpus's mods), fixed on every version: a Fabric
  mod's mixin may name a class of an optional mod that isn't installed, in code that only runs with that mod, as on
  Fabric. Forge's Mixin, and NeoForge 1.21.1's and 1.21.11's, looked the class up and stopped the game
  (`ClassMetadataNotFoundException: net.irisshaders.iris.api.v0.IrisProgram`, without Iris), and every version's class
  writer did where such a mixin keeps an object of the class where another path keeps something else. The class stays
  absent, so a mod looking for it still finds none. The same holds for a client's class a mixin names on a dedicated
  server. Where any other class of the game, Fabric Loader or Fabric API is missing, which Fabric has, nothing changes:
  Forge's Mixin, and NeoForge 1.21.1's and 1.21.11's, stops on it and the next launch leaves the mixin out (APPLY-1).
- **Verified:** the build of every NeoForge and Forge version, core's, the loader API's and the API's tests, CI's script
  tests and the mixin inventory, on every platform branch; a local run of every server scenario on every NeoForge and
  Forge version (2026-12-17). The new check `absent-class` failed without the fix on NeoForge 1.21.1, 1.21.11 and 26.2
  and on Forge 1.20.1 and 26.3, and on Forge 26.3 with any one of the fix's parts taken out. In
  CI, the full matrix of all three branches passed, its clients included, and in Forge's extended run 50142849276 the
  advanced corpus's clients on 26.2 and 26.3, which had stopped on the crash, started and joined a world.

## 2026-12-17: the 1.19.2 batch's review: hostile mods checked in bounded time, shadows another class of the mod may use (CORPUS-123, CORPUS-125, SEC-12)

- **CORPUS-123**, more: a mixin's shadow of a field the platform retyped is not pointed at Fabricated's bridge where
  another class of the mod names the mixin (one nested in it, or a mixin extending it, whichever config lists it or
  plugin adds it), as that class may read the field too and would find none. The mixin stays left out, the report naming
  the other class. No mod is known to have it.
- **SEC-12**, for the shadows' check and repair, and for a mod's reads and writes of a retyped or private field: a
  mixin's class is no longer read again for each shadow its target lacks (201 s for 8,000 of them), what a mixin does
  with a value it reads through a bridge is followed in bounded time (88 s for one method before), a class's fields are
  no longer listed again at each use of one (5.5 s for 10,000 uses in a class of 10,000 fields), and a long field name
  no longer takes long at each use (18 s for 130,000). The first two came with this batch.
- **Verified:** core's tests, the new ones failing before, and NeoForge 1.21.1's server part. No mod's shadow was pointed
  at a bridge in a game since.

## 2026-12-16: Essential 1.5.3 no longer crashes the client on Minecraft 1.21.1 and 1.21.11 (PRE-38)

- **PRE-38** (P0 for clients with Essential 1.5.3), fixed: its refmap limits how many members each field reference may
  match (`field_33816{,1}:Ljava/util/List;`). Pre-flight read that as a pattern naming no field and left out the
  accessors reading one, so the game crashed as it opened its first screen (`NoSuchMethodError: ... getDrawables()`).
  The name before the limit is now read, as Mixin reads it, and so is the descriptor after it where the runtime names
  apart what Intermediary names alike (REMAP-5). The descriptor's pattern no longer reads a hostile string again from
  each of its members (SEC-12): 125,000 characters of them took over 3 seconds.
- **CI-16** (CI only), fixed: the extended client with Sodium's Fabric addons takes builds pinned together
  (`ci_sodium_addons`), Sodium 0.9.4 among them. It took the addons' newest builds beside the Sodium pinned
  with Iris, 0.9.2, which those released on 2026-12-08 and 2026-12-09 refuse.
- **Verified:** core's tests, three of which failed before, and CI's script tests. Remapping and pre-flight of
  Essential 1.5.3's jar against NeoForge 21.11.45's patched client leave out none of its accessors, where 33 findings
  left them out before, and change no other finding. In the extended run 49913442093, `client-essential` and
  `client-essential-first` pass on all five NeoForge versions, and `client-sodium-addons` on 26.1.2, 26.2 and 26.3. No
  Forge client has run Essential 1.5.3.

## 2026-12-14: a Fabric mod's fluid tagged as water is water to the game's own checks (FLUID-7)

- **FLUID-7** (P2), fixed on NeoForge 1.21.1 to 26.2 and Forge 1.19.2 to 1.21.11: in a Fabric mod's fluid tagged
  `minecraft:water`, the game counts an entity as in water and under water, as on Fabric, so a fish keeps its air instead
  of suffocating. There the platforms answered some or all of the game's checks of the water tag (`isInWater`,
  `isUnderWater`, `isEyeInFluid`, `getFluidHeight`) for their own water alone: on NeoForge 1.21.1 and those Forge versions
  a fish lost its air, on NeoForge 1.21.11 a mob was in water but never under it, and on 26.1.2 and 26.2 its eyes were
  in none. What else the game decides by them follows, read in the code and UNVERIFIED in game: the splash on entering,
  the slower mining under water, and on Forge 1.21.11 moving through it as through water, not lava. On 26.4 the game's
  own `isInWater` and `isUnderWater` count only its own water, on Fabric too.
- **Verified:** the build of every NeoForge and Forge version, core's, the loader API's and the API's tests, CI's script
  tests and the mixin inventory, on every platform branch; a local run of the server and Fabric API scenarios on every
  NeoForge and Forge version (2026-12-14). Check `fluid-types` has a cod now, up to 26.3: in the tagged fluid it keeps
  its air and the game's four checks say it is under water, in the untagged one it loses its air and they say no.
  Without the fix it failed on NeoForge 1.21.1, 1.21.11, 26.1.2 and 26.2 and on Forge 1.19.2, 1.20.1, 1.21.1 and
  1.21.11, and passed on NeoForge 26.3 and Forge 26.1.2 to 26.3. No client has run in a game with the change, and CI
  hasn't run it yet.

## 2026-12-13: Minecraft 26.4 on NeoForge and Forge, Fabric API's generated events, its newest release on 26.3 (EVENT-1, LIB-4, FLUID-6, LOADER-7, NET-15, NET-16, SCREEN-5)

- **Minecraft 26.4 on NeoForge** 26.4.0.34-beta, and from 26.4.0.32-beta on (Java 25, Fabric API 0.169.4), in beta as
  NeoForge's 26.4 builds are: the same native Fabric API modules as on 26.3. Fabric's fluid API is `fabric-block-api-v1`'s there, and NeoForge,
  which has no fluid types any more, asks a Fabric fluid itself; `fabric-mod-protocol-api-v1` loads from Fabric API's
  jar. What differs from 26.3 is in the [support matrix](COMPATIBILITY.md#support-matrix).
- **Minecraft 26.4 on Forge** 67.0.6, and from 67.0.3 on (Java 25, Fabric API 0.169.4), in beta as Fabricated's 26.4 builds are: the same
  three native Fabric API modules as on Forge 26.3 (`fabric-api-base`, `fabric-loot-api-v3`,
  `fabric-key-mapping-api-v1`), and every other module of the jar loads. Forge 67 keeps its fluid types, but a fluid is
  one class there: Fabricated's fluid type for a Fabric fluid is 26.4's own, the hooks for a bucket made before its fluid
  and for a living entity's travel through one are only on the versions to 26.3, and a Fabric fluid's drowning and a
  boat's floating are left to the fluid type. The registry freeze is hooked on the registry builder, where
  `BuiltInRegistries.freeze()` is gone. The renderer API's particle hooks that asked Forge for what it now asks itself
  are only on 26.1.2 to 26.3, and 26.4 has mixins of its own for multipart models and the overlay inside a block.
  Fabric's creative tab pages replace Forge's with `fabric-creative-tab-api-v1` installed. What differs from 26.3 is in
  [COMPATIBILITY.md](COMPATIBILITY.md#minecraft-264-on-forge) and the [support matrix](COMPATIBILITY.md#support-matrix).
- **Forge 26.3** runs Fabric API 0.169.4 too: its native modules follow 0.169.4's, and Fabric API's key mapping
  contexts apply there and on 26.4 (a press reaches only the key mappings whose context is active), `UNVERIFIED in game`.
  `fabric-mod-protocol-api-v1` loads from Fabric API's jar, and so do the decode predicates of its payload types.
- **NeoForge 26.3** runs Fabric API 0.169.4, and its releases back to 0.164: the native modules follow 0.169.4's. From
  0.168 on, 14 of the modules Fabricated loads from Fabric API's jar were disabled (commands, rendering, screens, key
  mappings, recipes among them), and every mod requiring them (EVENT-1). Fabric API's data-driven biome modifiers, land
  path type lookups, key mapping contexts, payload types with a decode predicate and info bar HUD element work there as
  on 26.4.
- **Commands on NeoForge 26.4:** Fabric API's `ClientCommands.refreshCommandCompletions()` finds the commands packet:
  NeoForge makes the client's suggestions without the vanilla method upstream's mixin remembers it in.
- **EVENT-1**, fixed: the event invokers Fabric API generates from its release 0.168 (`EventFactory.create`) work on
  NeoForge, where each mod is a Java module of its own, and on Forge 26.3 and 26.4, which carry the same fix. Without it
  the first such event stopped NeoForge's server's start. A listener type in a Forge mod whose `module-info` doesn't open
  its package can't be served, a known limit.
- **LIB-4**, fixed on 26.4: Fabric API's command module loads, without its checks inside Brigadier, which NeoForge and
  Forge load without mixin support, and without its check of an argument's type: the platforms' client commands take
  Brigadier's own types, NeoForge's own among them, and a NeoForge client with Fabric API crashed as it joined a world.
  A server command whose requirement, suggestions or argument type the game can't use fails as the game builds its
  commands, not as the mod builds the command.
- **LOADER-7**, fixed: `fabric-mod-protocol-api-v1` (26.3 and 26.4) loads: Fabricated has the version predicate parser
  it takes from Fabric Loader's internals, and keeps the client's brand. Forge 26.3 and 26.4 share the parser.
- **NET-15**, fixed on every NeoForge version: the configuration tasks a Fabric mod adds in
  `ServerConfigurationConnectionEvents.BEFORE_CONFIGURE` finish before the game's own configuration starts, as on
  Fabric; they ran after its registry sync. `addTask` can be called at any time.
- **LOOT-4**, fixed on NeoForge and Forge 26.3 and 26.4: the two methods of `ContextIntProviders` (`compostable`,
  `cooking`) that Fabric API's loot module opens to every mod are open; a Fabric mod calling one got an
  `IllegalAccessError`.
- **NET-16**, fixed on NeoForge 1.21.11 to 26.4: a payload whose codec skips the packet (`SkipPacketDecoderException`),
  as one Fabric API's decode predicate refuses does on 26.3 and 26.4, is ignored, as on Fabric. NeoForge disconnected
  the player.
- **FLUID-6** (P2), fixed on every Forge version and NeoForge 1.21.1 to 26.3: in a Fabric mod's fluid tagged
  `minecraft:water`, mobs that breathe under water (guardians, turtles, the undead) keep their air instead of drowning,
  and a vehicle that dismounts under water, such as a horse or a pig, throws its rider off, as in water. On 26.4 the
  same holds in a Fabric fluid that drowns entities by `canDrownIn`. Fish, which manage their own air, are
  FLUID-7's.
- **SCREEN-5** (P3), fixed on NeoForge 1.21.11 to 26.4 and Forge 61 to 67: where another mod cancels drawing a screen
  (`ScreenEvent.Render.Pre`), Fabric API's `ScreenEvents.afterExtract` (`afterRender` on 1.21.11) no longer runs without
  the `beforeExtract` it belongs to: both platforms post their event after the drawing for a cancelled one too.
- **Vanilla's calls NeoForge asks its own way** (SEAM-6, SEAM-8, SEAM-9) are put back on 26.4 in its new shapes: the
  item checks where NeoForge's default answers no, the eyes in water, which it asks of the fluids themselves, and a
  block's sound set. Hooks of an entity's step and fall sounds are left out there, a known limit the report names. The
  report's hint on the mobs' shears checks no longer answers for a hook of another check beside them, and the held
  item renderer's hint covers 26.2 and later, which renamed it. On Forge 67 the sound set calls are put back in Forge's
  shapes, an entity's step and fall sounds among them, and the description of Forge's own class transformers covers
  26.4 (CORPUS-78).
- **CI:** checks that every Fabric API module loads, on every loader and version's server and client
  (`fapi-modules-load`, `fapi-client-modules-load`), that a command registered through Fabric API exists on NeoForge,
  that declared mod protocols load, that generated events call their listeners, that the early configuration tasks
  run first, and that a payload a decode predicate refuses leaves the connection open. Forge 26.3 and 26.4 run the
  checks of mod protocols, decode predicates and generated events too: their tests moved to `mc/shared/26.3+`, which Forge
  compiles, and run with Fabric API's jar; `forge-key-mapping` covers 26.4. mc-runtime-test, which starts and stops the
  clients, has no build for 26.4 (2026-12-17): the build makes a stand-in from its source there (MIT, `NOTICE`), which is
  only in CI's artifacts.
- **Build:** ModDevGradle 2.0.150, which 26.4 needs. NeoForge's versions compile against the game as NeoForge's
  installer patches it, locally as in CI, so 26.2 and later build locally too.
- **Verified:** the build of every NeoForge and Forge version, core's, the loader API's and the API's tests, CI's script
  tests and the mixin inventory, on every platform branch; a local run of every server scenario on NeoForge 26.4 and
  26.3 and on Forge 26.4, 26.3, 1.20.1 and 1.19.2 (2026-12-13 and 12-14), and of the server, Fabric API and stand-in
  scenarios on 1.21.1, 1.21.11, 26.1.2 and 26.2 on both; every server scenario again on 1.21.1 to 26.4 on both, with the
  changes of 2026-12-16 and 12-17 and Forge 26.4 on 67.0.6 (2026-12-17); NeoForge 26.3's Fabric API scenario with 0.164.0's jar (all but
  the mod protocol check, whose module it hasn't got). The checks of EVENT-1, LOADER-7, LIB-4 and NET-16 failed without
  the fix on NeoForge, and FLUID-6's on NeoForge 1.21.1 and 26.3 and on Forge 1.19.2, 1.20.1, 1.21.1 and 26.3. Without
  the game: Fabricated's mixins against each NeoForge version's patched classes, client and server; Fabric API's jar
  through the whole translation on NeoForge 26.1.2 to 26.4 and on Forge 26.3 and 26.4, which disables no module; and
  Forge's HUD bridge over Forge's own HUD layers on 26.3 and 26.4, where the elements 26.4's new methods and 26.3's new
  element lost are drawn again. SCREEN-5 is read in the code alone. CI's extended run 50157775439 on
  NeoForge passed every gating check on 26.4, server and client, with Sodium, Iris's Fabric build, the plugin hosts,
  Essential, the Polyfrost stack, malilib's mods and Flashback too. On Forge no client has run in a game with these changes, and CI
  hasn't run them.

## 2026-12-07: ImmediatelyFast's access widener on Forge 43, members Minecraft ships under their official names, members the platforms name apart (CORPUS-130, REMAP-7)

- **CORPUS-130** (P0 on Forge 43 clients with ImmediatelyFast 1.4), fixed: a Fabric mod's access widener or class
  tweaker line naming a member by the official name Minecraft ships it under, which Forge renames, applies to that
  member. Such lines were left out, the report saying the member didn't exist: on Forge 1.19.2 those for the members of
  the rendering classes Minecraft ships unobfuscated (`com.mojang.blaze3d`), and on Forge 1.19.2 and 1.20.1 those for
  the methods Minecraft keeps under their official names (a functional interface's `create` or `codec`). ImmediatelyFast
  1.4's lines opening `GlStateManager.BLEND`, `DEPTH` and `RenderSystem.shaderLightDirections` apply, where its read of
  `BLEND` crashed the client as it drew its first frame in a world (`IllegalAccessError`); UNVERIFIED in game. On
  Forge 1.19.2 and 1.20.1 a line making a method Minecraft keeps under its official name extendable (a dispenser
  behaviour's `dispense`) lets a mod's class override it. A line naming a member the class inherits is still left out,
  as Fabric's widener changes only the class's own, the report naming the member as the line does. On NeoForge and
  Forge 52 and 61 to 66, whose games keep the official names, those lines apply as before.
- **REMAP-7** (P1), fixed: a Fabric mod's access widener or class tweaker line naming a member by an Intermediary name
  that the platform's names give to more than one member applies to the line's member. Such lines were left out, the
  report saying the member didn't exist: on NeoForge 1.21.1, 16 such members, among them `ServerLevel.sleepStatus` and
  `ServerPlayer.textFilteringEnabled`; on Forge 1.19.2 and 1.20.1, 89 and 101, among them the records' fields and
  their accessors. A line naming such a method on a class overriding it applies to the override, and a line naming a
  member its class hasn't got is still left out, also where the class has a member of the name another class gives
  it. No mod is known to have hit it; a line naming a method is UNVERIFIED in game.
- **Verified:** core's tests, the pipeline test failing without each change, CI's script tests and the mixin inventory
  on `main` and `forge-legacy`; Forge 43's server part, whose check of the test mod's widener opening a field failed
  without the change (`IllegalAccessError`) and passes with it; Forge 43's and 47's, whose check of the test mod's
  class overriding the method its widener makes extendable failed without the change (`IncompatibleClassChangeError`)
  and passes with it; NeoForge 1.21.1's, Forge 43's and 47's, whose check of the test mod's widener opening a field by
  an Intermediary name the platform gives apart per owner failed without the change (`IllegalAccessError`) and passes
  with it; their reports otherwise as before (local runs). No member line of Fabric API 0.77's or 0.92's access
  wideners names a member Forge renames from its official name. In MCPConfig's 1.19.2 jar of the client's and the
  server's classes in Forge 43's names, every member a widener line can name, by its official or its Intermediary
  name, takes the name that jar declares; ImmediatelyFast 1.4's lines all name members of that jar.

## 2026-12-01: BCLib's worlds on Forge 43, MoreCulling's known limit, and the stop naming whose code registered Forge's entry (CORPUS-121, CORPUS-128, CORPUS-129)

- **CORPUS-128** (P0 on Forge 43 with BCLib 2.1), fixed: a Fabric mod's mixin replacing vanilla's map of the data pack
  registries with a copy, as BCLib 2.1's does to add its surface rules' registry, keeps the data pack registries Forge
  and Forge mods add later. New worlds failed with "Missing registry: ResourceKey[minecraft:root /
  forge:biome_modifier]"; BCLib, BetterNether and BetterEnd now make their world on Forge 43. A mod's map that removes
  or replaces one of the registries stays as the mod made it.
- **CORPUS-129**, a known limit on Forge 1.19.2: MoreCulling 0.17's Fabric build stops the client during its first
  resource reload, where Forge rebuilds the block states' caches before the block models are baked and MoreCulling's
  culling shape hook finds no model. The diagnostics block, in the log and the crash report, names MoreCulling, where
  Forge's error named no mod. MoreCulling's Fabric build is left out of Forge 43's client corpus run.
- **CORPUS-121**, the stop as Forge registers its own entry again: it names the Fabric mod whose code registered the
  entry, with the class, and the entrypoint that ran where that is another mod's; for a nested jar it names the mod that
  bundles it, whose Forge build to use. With Create 0.5's Fabric build it names Porting Lib Base, in Create's jar, and
  Porting Lib Loot's main entrypoint, and says to use Create's Forge build, where it said to use the Forge build of
  Porting Lib Loot, which has none. Where the code isn't shown, it says the entry was registered while the mod's
  entrypoint ran.
- **CORPUS-125**, more: Forge 43's bridge of a biome source's possible biomes no longer calls `possibleBiomes()`, so a
  mod overriding that method to read the set, or hooking it, no longer overflows the stack; an End source's custom
  biomes are in one set, so a change in place and a set written read back as on Fabric, and a set a mod writes before
  the game first reads it is the one the game reads, the custom biomes put into it; a later read leaves the set as it
  is.
- **CORPUS-123**, more: where a getter-only bridge gives a stand-in, which the in-game mod marks as one (Forge 43's,
  47's and 52's particle providers by raw id), or gives a map, a collection, an iterable, an iterator or a stream,
  marked or not, a mixin's read of it is taken where the call uses it at once: an element's lookup or change,
  `computeIfAbsent`, `compute`, `computeIfPresent`, `merge`, `putAll` and `clear`, a count, a membership test,
  `forEach`, a pass over its values or keys, a copy of them into one of the JDK's collections or maps, or a stream of
  them ended within the call. A mixin keeping a view, an iterator or a stream of what it reads past the call, writing
  through a view, asking for its entries (whose `setValue` the particle providers refuse, where vanilla's map takes it)
  or calling `replaceAll` is left out, the report saying why; so is one keeping a view of a map a bridge gives unmarked,
  where the map may be the platform's own. Where the bridge gives the platform's own object of another type (a mob
  bucket's entity type, a brewing mix's potion or item), any call on it is taken.
- **CORPUS-127**, the corpus runs: a build CI pins (the Sodium and Iris pairs) stays where a dependent asks for another,
  and a release date that isn't a string no longer stops the fetch. **CORPUS-120**, the report: an entrypoint's failure
  is described where the mapping table fails to load.
- **Open on Forge 43** (`roadmap.md`): ImmediatelyFast 1.4's Fabric build crashes the client as it draws its first frame
  in a world, its access widener's entries for the game's unobfuscated rendering classes left out (CORPUS-130); the
  advanced corpus's client is disconnected as it joins its world (CORPUS-131).
- **Verified:** core's tests, CI's script tests and the mixin inventory on `main` and `forge-legacy`, the new tests of
  the stop's line failing with the frames unread and without the bundling mod; Forge 43's server part, whose data pack
  registries check failed without CORPUS-128's change, and whose possible biomes checks failed without CORPUS-125's (the
  reentry check catching the `StackOverflowError`, the End source's change in place and set written not reading back);
  Forge 43's corpus runs (local): the advanced corpus server, and the advanced client's integrated server, make their
  world with BCLib, BetterNether and BetterEnd, the client corpus without MoreCulling gets past its resource reload into
  its world (failed checks from 41 to 10), and with Create's Fabric build kept the stop names Porting Lib Base, in
  Create's jar, Porting Lib Loot's entrypoint and Create's Forge build.

## 2026-11-20: Forge 43's corpus, again: an interface mixin's @ModifyArg, a mixin's shadow of a field Forge retyped, the stop as Forge registers its own entry again, the corpus's dependencies (CORPUS-121, CORPUS-123, CORPUS-126, CORPUS-127)

- **CORPUS-126** (P0 on Forge 43 with BCLib 2.1), fixed: a `@ModifyArg` in an interface mixin applies where the
  running Mixin applies no injector in an interface mixin (SpongePowered's 0.8.5, on Forge 43 and 47), as Mixin's own
  `@ModifyArg` would: BCLib's mixin adding its data pack registry of surface rules was left out, and a world couldn't
  be made with BCLib, BetterNether or BetterEnd. A `@ModifyArgs` there is still left out.
- **CORPUS-123** (P0 on Forge 43 clients with Friends and Foes, P1 with TerraBlender 2.0), fixed: a Fabric mod's
  mixin shadowing a field Forge retyped, which the in-game mod bridges, reads and writes it through the bridge where
  that means what it meant on vanilla's field. TerraBlender 2.0 loads on Forge 43, and Friends and Foes' particles are
  registered there, where the client stopped loading its resources. Where the bridge gives a stand-in of Forge's value
  and the mixin hands what it reads on, as Fabric API's registry sync does with the particle providers, the mixin stays
  left out, the report saying why.
- **CORPUS-121**, a known limit on Forge 1.19.2: where a Fabric mod's entrypoint registered an entry of Forge's own
  and the game stops as Forge registers it again, the diagnostics block and the report name the mod and say so. Create
  0.5's Fabric build, whose Porting Lib registers `forge:loot_table_id`, is left out of Forge 43's corpus runs; use
  Create's Forge build there.
- **CORPUS-122** is a known limit (P3): no mod is known to be affected by Forge 43 loading some mixin plugins before
  the language adapters are created.
- **CORPUS-127**, the corpus runs: where Fabric mods ask for different builds of a dependency, the one published last
  is fetched, so Better Mineshafts gets the YUNG's API it needs on Forge 43.
- **CORPUS-120**, the report: a game class's Intermediary name the game couldn't find is said to be the mod's own
  only on a dedicated server, for a client class; elsewhere the line says it may be Fabricated's remapping miss and
  points to the report.
- **CORPUS-125**, more: a Fabric mod's read or write of a biome source's possible biomes through its own subclass,
  from another of its classes, goes through the bridge too, and the set it reads is what the game reads, an End
  source's custom biomes too. The bridges of the brewing mix, the particle providers and a mob bucket's type only
  get their value: a mod's write of one still fails.
- **Open on Forge 43** (`roadmap.md`): a world still can't be made with BCLib 2.1, its map of the data pack
  registries leaving out Forge's own (CORPUS-128); MoreCulling 0.17 stops a client at its first resource reload
  (CORPUS-129).
- **Verified:** core's tests (836), CI's script tests and the mixin inventory on `main` and `forge-legacy`; Forge 43's
  server, client and mods parts, with new checks of an interface mixin's `@ModifyArg`, a mixin's shadow of the particle
  providers, an End source's possible biomes and the plain client's new world, each failing without its change; Forge
  43's corpus runs before and after (local): the main corpus server's failed checks went from 70 to 2, the advanced
  server and client load TerraBlender, Better Mineshafts and BCLib's surface rules mixin, and with Create's Fabric build
  kept the stop names Porting Lib Loot; Forge 47's server part and advanced corpus server, and NeoForge 1.21.1's server
  part and corpus server, left out the same mixins as their bases.

## 2026-11-19: Forge 43's first corpus runs: item stacks of items registered later, 1.19.2's built-in biome registry, a biome source's possible biomes and vanilla's item property methods (CORPUS-117 to CORPUS-120, CORPUS-125)

- **CORPUS-118** (P0 on Forge 43 with Wilder Wild), fixed: on Forge 43 and 47 an item stack made of an item not
  registered yet holds that item, as vanilla's does, where Forge's patch of the stack looked the item up and threw.
  Wilder Wild's wandering trader offers name block items it registers later, so its main entrypoint failed on Forge 43,
  and what it had registered stopped the advanced corpus server and client.
- **CORPUS-119** (P1), fixed: on Forge 43 a Fabric mod's main entrypoint can register into 1.19.2's built-in biome
  registry, which Forge manages and kept locked while the entrypoints ran: BetterNether's and BetterEnd's biomes,
  registered through BCLib's biome API, failed both mods.
- **CORPUS-125** (P0 on Forge 43 with Wilder Wild), fixed: a Fabric mod's own read or write of a biome source's
  possible biomes, vanilla's set, which Forge 43 keeps as a supplier of its own, goes through a bridge of the set in
  Fabricated's in-game mod. FrozenLib, in Wilder Wild, replaces that set as the server is made, which stopped it with
  `NoSuchFieldError`. On every platform, a Fabric mod's write of a field the platform retyped now calls the in-game
  mod's bridge setter where it has one, as its reads already called the getter.
- **CORPUS-117** (P1), fixed: on Forge 43 vanilla's `ItemProperties` methods taking a clamped property function, which
  Fabricated puts back where Forge replaced them, are public, as Fabric API 0.77's transitive access widener makes
  vanilla's for every mod. Create's, Tech Reborn's, Modern Industrialization's, Moonlight's, Traveler's Backpack's,
  Enhanced Block Entities' and Better Combat's entrypoints failed calling them.
- **CORPUS-120**, the report: an entrypoint failing on a game class the game hasn't got, named by Intermediary (a
  client class on a dedicated server), is said to be the mod's own, as it fails so on Fabric too. Better Combat's main
  entrypoint fails so on a server beside First-person Model.
- **Open on Forge 43** then (how each ended is the next entry, 2026-11-20): Create's Fabric build for 1.19.2 stops the
  game, its Porting Lib registering Forge's own `forge:loot_table_id` (CORPUS-121; use Create's Forge build); a world
  can't be made with BCLib 2.1, its registry of surface rules added by a `@ModifyArg` in an interface mixin, which
  Fabricated doesn't apply on Forge 43 (CORPUS-126); Friends and Foes' Fabric build stops the client loading its
  particles and TerraBlender 2.0's stays disabled, their mixins shadowing fields Forge keeps otherwise (CORPUS-123; use
  their Forge builds); some Fabric mods' mixin plugins load before Fabricated creates the language adapters, as Forge 43
  hands Mixin the mods' files unsorted (CORPUS-122). Forge's event bus logging misses for javassist's classes is noise
  (CORPUS-124).
- **Verified:** core's tests, CI's script tests and the mixin inventory on `main` and `forge-legacy`; Forge 43's server,
  client and mods parts, with new checks of an item stack made before its item is registered (Forge 47's server part
  too), a biome registered into the built-in biome registry, a biome source's possible biomes read and replaced by
  vanilla's names, and vanilla's item property methods called from a mod's class, each failing without its fix; Forge
  43's four corpus runs before and after the fixes (local): the advanced server's failed checks went from 60 to 54 and
  the advanced client's from 41 to 36, Wilder Wild's, BetterNether's and BetterEnd's main entrypoints and seven mods'
  client entrypoints no longer failing, while the main corpus server and client still stop on CORPUS-121; without Create
  the main corpus server reaches its world with only the language adapter check failing (CORPUS-122).

## 2026-11-19: OneConfig 1.8.0's UI works on NeoForge: a service a Fabric jar declares with another jar's classes (PKG-6)

- **PKG-6** (P0 for clients with OneConfig 1.8.0), fixed: OneConfig 1.8.0's jar declares its UI bridges as services
  whose classes are in a jar it nests. A Java module can only declare the service providers it has, and those
  declarations were left out, so OneConfig found none of its bridges, and its screens, PolyPlus's main menu and world
  creation screen among them, failed every frame. The module holding a service's classes now declares it, whichever of
  the jars comes first, where each class is served from one of the mod's own jars (any of those nested with it), or one
  of them has it byte for byte, whichever mod's module serves it: a jar's file goes with the package it gives up to
  another mod's module, as on Fabric's class path. A service file naming a class no Fabric mod has, or classes of
  several mods, is still left out, and the report says why; so is one the platform would read otherwise than Fabric does
  (not named as a class in a package, a line naming no class, and on NeoForge 21.1 a class name with a comment after it
  or bytes that aren't UTF-8), one naming a class served from another mod's jar with other bytes, and two jars' files of
  one service naming other providers.
- **PKG-7** (P3, no case seen), fixed: a service file going with a package its jar gave up to another jar's module is
  placed the same way, by where its classes are, so one naming a class no jar has is left out. No service file disables
  its mod any more: where its providers can't be declared together, it is left out and the mod loads.
- **PKG-8** (P0 where it applies, no mod seen), fixed: a Fabric jar's own service file with a comment after a class
  name, which ServiceLoader on Fabric reads as the class name, stopped the game on NeoForge 21.1, whose module reader
  takes the whole line as the name; one whose bytes aren't all UTF-8, which ServiceLoader reads with replacement, made
  Forge 52 and later refuse the mod; and one named without a package that lists a provider stopped every platform.
  NeoForge 21.1 now leaves out such an own file, so that the mod loads without that service; NeoForge 21.11 and later
  leave out one not named as a class in a package; on Forge the module declares each file as ServiceLoader reads it, in
  its order, a line or a file not naming a class left out, and a file of other bytes left out of the module with its
  providers declared all the same. The report says so for each. A jar of the mods folder is read by the platform's own
  discovery first, a known limit: on Forge 43 and 47 it stops on a comment after a class name, bytes that aren't UTF-8,
  a name not a class's in a file that lists a provider, or a line naming no class; on Forge 52 and 61 to 66 on a name
  not a class's in a file that lists a provider, or a line naming no class, and bytes that aren't UTF-8 end its early
  discovery; on NeoForge 21.1 bytes that aren't UTF-8 stop it, its early window showing "Failed to initialize the mod
  loading system and display". None of these name the jar outside a stack trace, and there is no crash report or
  Fabricated report.
- **The test mod** nests two jars with the providers of services its own jar declares, one of them in a package of the
  test mod's own, which ServiceLoader must find in the game (`nested-service`, `split-package-service`, on every
  platform), and the first has a service file of its own with a comment after its provider's name, which Forge's own
  discovery doesn't read (`commented-service` on Forge and NeoForge 21.11 and later, `commented-service-left-out` on
  NeoForge 21.1).
- **CI's `client-polyfrost` run** gives PolyPlus vanilla's world and connecting screens (its `customWorlds` and
  `customConnecting` off), as mc-runtime-test creates its world through vanilla's and PolyPlus 2.1.6 and 2.2.0 show
  world creation in a screen of its own. A run of `ci/runs.tsv` can put a config file the repository holds in
  `ci/config` in the client's config folder (`config:<file>`, a path from the repository's root; one leading out of
  `ci/config` stops the run).
- **Discovery allocates less** on NeoForge 21.11 and later, about 5 MB a launch: the packages of the game's and the
  mods' jars are read with each folder's name made once (`ModulePackages`), where FML makes it for every file. On
  NeoForge 26.2 a local server-fapi run allocates 298 to 300 MB, 68 to 69 MB in its cached launch, where it allocated
  303 to 304 MB and 74 to 75 MB; CI's benchmark had failed there twice, at 10.2% and 10.3% over its baseline. The
  packages are FML's own over the 215 jars of NeoForge 21.11, 26.2 and 26.3.
- **Verified:** core's tests (862), CI's script tests and the mixin inventory; each of 42 mutants of the service
  placement and reading fails a test, and a 43rd changes nothing. The package guard allocates as main's did; the startup
  benchmark's server-fapi run on NeoForge 1.21.1 allocates 107 to 109 MB in its cached launch against main's 106 (107
  with main's test mods), the rest the test mod's two nested jars. NeoForge 1.21.1's, Forge 47's and Forge 52's server
  parts pass, `nested-service` and `split-package-service` among their checks, which failed on NeoForge 1.21.1 without
  the fix, and NeoForge 1.21.1's corpus server run passes, its left-out mixins as before. NeoForge 1.21.1's server part,
  which the test mod's own file with a comment stopped before the game started, passes with the nested jar's such file
  left out (`commented-service-left-out`); NeoForge 1.21.11's server run, Forge 47's server part and Forge 52's find its
  provider (`commented-service`). OneConfig 1.8.0 on NeoForge 1.21.1 and 1.21.11 finds every bridge and no screen of its
  fails, and `client-polyfrost` passes on both (46 and 43 checks). On NeoForge 1.21.1's client, a mods-folder jar with a
  Latin-1 byte in a service file stops the game in NeoForge's early discovery, as the known limit says.

## 2026-11-19: The v0.6.0-beta.4 release notes and version

- **Fabricated 0.6.0-beta.4** adds Minecraft 1.19.2 on Forge 43, in beta, with Fabric's renderer API and the Fabric
  builds of Sodium and Iris for 1.19.2, and fixes Fabric mods that crashed a server or a client, lost a hook or kept a
  client from exiting; a crash a Fabric mod is involved in names it. Its notes,
  [`docs/releases/v0.6.0-beta.4.md`](https://github.com/cmdralph/Fabricated/blob/main/docs/releases/v0.6.0-beta.4.md),
  say what changed since v0.6.0-beta.3 on every platform, on NeoForge, on Forge 52 and 61 to 66 and on Forge 43, what
  the support matrix gained, upgrading and the known limits that are new.
- **Version 0.6.0-beta.4** in `gradle.properties`, as the release workflow requires of every branch, with the README's
  status and build example, ARCHITECTURE's status, the roadmap's plan, the bug report form's version placeholder and the release
  workflow's example to match; the `forge` and `forge-legacy` READMEs name the release, link its notes and give its
  jars' names. The jars are `fabricated-neoforge-0.6.0-beta.4+mc<minecraft>.jar` (1.21.1, 1.21.11, 26.1.2, 26.2, 26.3)
  and `fabricated-forge-0.6.0-beta.4+mc<minecraft>.jar` (1.19.2, 1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3), twelve
  in all, Forge 1.19.2's the first released.
- **Verified:** CI's script tests and the mixin inventory; every link in the notes and in the READMEs changed resolves,
  the notes' links into the repository checked against `main`'s files and anchors.

## 2026-11-18: a crop's growth speed and the eye-in-water check where the platforms ask their own extensions (SEAM-12, SEAM-9); a `@Pseudo` mixin with nothing to apply to is named (PRE-37)

- **SEAM-12** (P2), fixed: Balm's custom farmland and Farmer's Delight Refabricated's rich soil hook a crop's growth
  speed, where NeoForge takes the crop's state in place of its block and both platforms ask the soil's `canSustainPlant`
  and `isFertile` in place of vanilla's farmland and moisture checks; their hooks were left out. Fabricated now puts
  vanilla's checks back where the platforms' defaults answer as they do: on NeoForge for the soils that are vanilla's
  farmland or no farm block, on Forge for the crops keeping their own soil checks and plant type, the moisture check
  for vanilla's farmland; a soil or crop of a NeoForge or Forge mod answering those checks itself works as before. A
  hook of vanilla's method by its descriptor is pointed at NeoForge's, its handler given the block NeoForge works out
  of the state. On Forge a stem's and the pitcher crop's growth stays Forge's, which the report names for such a hook;
  the cactus's, mushrooms' and stems' fruit's soil checks stay a known limit the report names (SEAM-12).
- **SEAM-9** (P2), fixed: on NeoForge 26.x, vanilla's `isEyeInFluid(FluidTags.WATER)` goes back in the mining speed and
  the HUD's air bubbles for an entity whose eyes are in vanilla's water, lava or no fluid: Artifacts' underwater mining
  speed and FrozenLib's air bubbles apply, with water at the eyes whatever else is there too. With the eyes in no fluid
  or in water the check asks NeoForge's fluid interaction twice before vanilla's call (on 26.3 three passes over its
  trackers with the call, where NeoForge's own check makes one) and allocates no more than NeoForge's check. With a
  mod's fluid alone at the eyes NeoForge's own check runs. The other fluid checks, the fluid pushing and, on Forge 64 to
  66, Fabric API's custom fluids stay a known limit the report names (SEAM-9).
- **PRE-37** (P3), fixed: the report names a `@Pseudo` mixin whose target is missing, where what the target belongs to
  is there (Minecraft, Fabric API, a package an installed jar holds), in one INFO line: Mixin skips it. Polymer's
  mixins of Fabric's registry sync on NeoForge are named so; a mixin of a mod that isn't installed stays silent.
- **OVERLOAD-5** (P0 where it applies, no mod seen), fixed: a hook of a call whose arguments end with the types of its
  method's parameters (a `@Redirect`, a `@WrapWithCondition`, a `@ModifyReceiver`, a `@ModifyArg` of all its arguments),
  or a `@Redirect` of an array's element, in a method NeoForge or Forge reduced to a call of an overload taking one more
  parameter, was moved there with a bridge handing it the overload's parameters in its own arguments' place, which Mixin
  refuses as the mixin applies. Its own arguments are now told from its kind and its point, a constructor's and a
  written field's among them, and it moves as it is wherever the overload adds its parameter after those it takes; only
  one taking all of them where the overload adds its own among them gets a bridge.
- **The report's line for a class kept as the platform has it** names the method the native mod's mixin hooks, beside
  the mod and the mixin: of its injector's methods, the one holding the calls that change.
- **Checks:** `vanilla-growth` (wheat on moist farmland grows at vanilla's speed through hooks of the farmland or
  moisture check and of the method by vanilla's descriptor, and the platform's block overriding the soil checks answers
  itself) on every NeoForge and Forge version, and `vanilla-eyes` (a fake player mines slower with its eyes in water,
  through a hook of Artifacts' shape) on NeoForge and, with Fabric API, Forge 47 to 66.
- Verified: core's tests; NeoForge 1.21.1's and 26.1.2's server and client parts and Forge 47's and 52's server parts,
  `vanilla-growth` and `vanilla-eyes` passing there and in NeoForge 1.21.11's `server` (`vanilla-growth` in Forge 43's
  `server-fapi` too); on the corpus servers Balm's growth speed hooks apply (their left-out rows from 2 to 0 on NeoForge
  1.21.1, Forge 47 and 52, 3 to 1 on NeoForge 1.21.11 and 2 to 1 on 26.1.2), Farmer's Delight Refabricated's on NeoForge
  1.21.1 and 1.21.11 and Artifacts' mining speed hook on NeoForge 26.1.2, and Polymer's two registry sync mixins are
  named on NeoForge 1.21.1 and 26.1.2, each run passing. Forge 47's client with Fabric API bakes its models through the
  before-bake hook, which moves as it is. NeoForge 26.2 and 26.3 don't build locally: their classes, from their
  installers, take the growth speed's and the eye check's rows as 26.1.2's do.

## 2026-11-18: Supplementaries' lumisene on NeoForge and Forge (LEAVE-6)

- **LEAVE-6** (P0 on NeoForge 21.1 and Forge 47 and 52 with Supplementaries' Fabric build), fixed: lit lumisene sets the
  blocks around it alight through vanilla's `FireBlock.checkBurnOut`, which NeoForge and Forge 52 to 66 give the side the
  fire comes from, and Forge 43 and 47 replace with `tryCatchFire`, taking it too. The mod's invoker of vanilla's method
  was left out, and once lumisene burnt the blocks around it the call failed and the server stopped. Where the
  platform's method only passes such a parameter on to methods of the platform's own code, whose code ignores it, which
  Fabricated checks in the platform's classes as the mod is translated, the game class gets a method with vanilla's
  parameters that calls the platform's with the value the platform's own first call passes (here the west side), and the
  mod's invoker calls that. Any Fabric mod's invoker of such a method of the game's is served the same way.
- **What differs:** the call runs the platform's fire spread, as the platform's own calls do, not vanilla's: how likely
  a block is to catch is the platform's flammability, TNT is set off by the TNT block's own caught-fire hook, before the
  burnt block is replaced (after it on Forge 43, as in vanilla), and Forge 43 and 47 use the fire's chance where vanilla
  uses its age. A NeoForge or Forge mod's block that overrides the flammability or caught-fire extension is asked for
  the west side, whatever side the invoking mod meant. Blocks keeping the platform's defaults ignore the side.
- **Where it can't be served:** where the platform's method uses the parameter otherwise, the invoker is left out as
  before, and the report says why, a known limit. Where the game class, as it loads, isn't the one the mod was
  translated against, it gets a method of that name that throws instead: the game starts, and only a call of the
  invoker fails, with an error saying why, which the log gives as the class loads and the report once loading
  completes.
- **Checks:** `vanilla-fire-invoker`: the test mod's invoker of vanilla's `checkBurnOut` burns oak planks on every
  platform. `invoker-bridge-overrides`: on each pinned platform build, every override in the game's and the platform's
  classes of what such a parameter reaches ignores it (`TntBlock.onCaughtFire` does), which Fabricated doesn't check as
  the game starts; a newer platform build isn't checked.

Verified with core's unit tests, CI's script tests and the mixin inventory on the three branches; each of the checks
the proof, the class-load step, the cache and the guard make, changed one at a time, fails a test. Pre-flight on the
`FireBlock` classes of NeoForge 21.1, 21.11 and 26.1.2 and Forge 43, 47, 52, 61, 64, 65 and 66 bridges the invoker on
each, and the class declares the bridge as it loads, or a stub where its code doesn't back it. The guard is OK on the
ten builds, in about a second (2.4 s on NeoForge 1.21.11, read through Mojang's mappings). NeoForge 1.21.1, Forge 52 and Forge 47 built, and their servers' runs pass, the test mod's invoker burning the
planks; on NeoForge 1.21.1 without the change it failed pre-flight. In their server corpus runs Supplementaries'
invoker is the only left-out line that changed, now served.

## 2026-11-18: Fabric's renderer API on Forge 43, Minecraft 1.19.2 in beta, Sodium and Iris for 1.19.2 (PLAT-8, PLAIN-2)

- **Fabric's renderer API on Forge 43:** it is bridged through Fabric API 0.77's Indigo as on Forge 47, with the same
  code: a Fabric block model is drawn in chunk sections, alone and inside a vanilla multipart or weighted model, as a
  falling block, as a block a piston moves and with the breaking overlay, and a Fabric item model in the hotbar, the
  hand, an item frame and on the ground; a model that throws fails alone (FRAPI rule 8). The bridge's block renderer
  calls and its Forge hooks are `mc/forge-legacy/common`'s, its failure list and mixin plugin `mc/forge-shared`'s base
  group's, and its falling block and multipart hooks `1.19.2-1.21.1`'s. Forge 43's own are its chunk section compiler's
  and block renderer's calls, which take one more argument than Forge 47's, and what Indigo 0.77 does otherwise: it
  moves a block by its offset only where upstream's hooks did, and has no transform depth to pop to. The renderer test
  mod is one for both versions (`mc/forge-legacy/common/src/testmodfrapi`); on 1.19.2 it puts its models in place as
  the model bakery finishes, as Fabric API 0.77 has no model loading plugins.
- **Checks:** `client-fapi` runs on 1.19.2 with the renderer test mod, and `frapi-forge-moving-block`,
  `frapi-forge-breaking`, `frapi-forge-legacy-piston` and the test mod's checks gate there. `frapi-model-plugin`,
  `frapi-model-plugin-part` and `forge-client-model-bake-events` stay out on 1.19.2: Fabric API 0.77 has no model
  loading plugins.
- **Sodium and Iris for 1.19.2:** `client-sodium-indium` and `client-sodium-iris` run Sodium 0.4.4, Indium 1.0.9 and
  Iris 1.6.11, the last builds for 1.19.2, pinned by Modrinth version id, as informational runs.
- **PLAT-8** (P0), fixed: Sodium 0.4 nests JOML, which Minecraft 1.19.2 doesn't ship; Fabricated left the copy out for
  the platform's, and Forge 43's client stopped as Mixin read Sodium's mixins. A platform descriptor now names the
  provided libraries its game lacks, and a mod's copy of those stays the mod's.
- **PLAIN-2** (P1), fixed: MCPConfig for 1.19.2 renames the members of the classes the official jar keeps unobfuscated
  (`RenderSystem`, `GlStateManager`), which Fabric mods name by their official names. Fabricated renamed their methods
  in code only: fields, a mixin's shadows of them, its accessors and invokers, its selectors without an owner and
  strings naming `com/mojang/blaze3d`'s members kept the official names. Pre-flight refused Iris 1.6 on Forge 43, and
  let through, its renderer setup hook was left out and the client stopped. All of these take SRG's names now.
- **SEC-12** (P1), fixed: remapping a Fabric jar's strings took time growing with the square of a run of letters, and a
  string of a few thousand path segments overflowed the stack, on every platform: TOKEN-1's pattern for a class
  Intermediary keeps with nested classes it names. The remapper's patterns now start only where no identifier or path
  character comes before them (a nested class token after a path's lead, `/`, `./` or `.`, keeping it), and take their
  parts possessively.
- **PLAIN-2, as Mixin reads these members:** a mixin's selector by name alone takes the name of the one overload Mixin
  picks on Fabric, the first of vanilla's of that name in the game's class, and stays a name alone (pinned by its
  descriptor where the platform's class has another method of that runtime name); a selector the refmap keys is left to
  the refmap; a member a mixin's targets name apart stays, with a note; an empty accessor target is left out for the
  inferred one; an accessor takes the one field whose name differs only in case, as Mixin does. PLAT-8's rule holds for
  a jar of a library's classes with mixin configs too (PLAT-7's check). What PLAIN-2 still leaves is in `roadmap.md`.
- **1.19.2 in beta:** the support matrix has a Forge 1.19.2 column, with what doesn't work there in its notes and under
  *Unsupported on Forge*; the README, the bug report form and the roadmap name it.
- Verified (local runs, 2026-11-17 and 18): core's tests and CI's script tests, Forge 43's and 47's descriptor test
  (`loaderTest`); both versions build; Forge 43's and 47's
  server and client parts pass; on Forge 43 the mods part's plugin hosts, malilib and Essential runs pass (Modrinth has
  no Flashback for 1.19.2), and Sodium with Indium and Iris with them reach their world, every smoke check passing; the
  mixin inventory matches the sources.

## 2026-11-17: Screen input hooks on NeoForge 21.1 and Forge, Essential's draw screen event, and the HUD and screen hooks the report now explains

- **LAMBDA-14** (P1), fixed: Fabric mods' hooks of a screen's key, character and mouse input now apply where NeoForge or
  Forge hand the input to the screen their own way. On NeoForge 21.1 and Forge 52, owo-lib's braid layers get typed
  characters; on Forge 52, JEI's character hooks apply, as they did on NeoForge 21.1 and Forge 47; on Forge 61 to 66,
  Architectury's screen click and release events fire; ReplayMod's character hooks apply on NeoForge 21.1. Not yet
  checked in a game: ReplayMod's on Forge 47 and 52, Essential's key and character hooks on NeoForge 21.1, Forge 47
  and 52, and FancyMenu's mouse drag hook on Forge 61 to 66.
- **SCREEN-3** (P1), fixed: SpruceUI's screen render events apply on Forge 64, and Essential's draw screen hooks on
  NeoForge and on Forge 47 to 64 (Essential's, and SpruceUI's on Forge 61, not yet checked in a game).
- **Known limits the report now names**, each in `COMPATIBILITY.md`: NeoForge's HUD layers, which split vanilla's
  hotbar and player health methods (Farmer's Delight Refabricated's comfort and nourishment overlays, Artifacts',
  GlitchCore's, Apoli's, Puzzles Lib's and Do a Barrel Roll's HUD hooks; HUD-8); Forge 52's mouse input, which Forge
  hands the screen inside its own event factory (owo-lib's and Architectury's mouse wrappers); the Controls screen's
  reset of every key, which resets key modifiers the platforms' way (JEI's); Forge 61 to 66's item tooltips in
  container screens (ShulkerBoxTooltip's previews; SCREEN-3); and NeoForge 21.1's title screen, which draws its own
  branding lines where vanilla draws its version string (FancyMenu's hook of it; SCREEN-3). A redirect of the typed
  character's call on Forge 52, which Forge makes inside its own hook, stays out, its line saying why.
- **Verified:** core's tests; NeoForge 1.21.1's, Forge 52's and Forge 64's server and client parts, with new checks of
  a wrapper of the typed character's call (NeoForge 1.21.1, Forge 52) and of the screen's click and release calls
  (Forge 64 to 66); the corpus clients of NeoForge 1.21.1, Forge 52 and Forge 64 and NeoForge 1.21.1's advanced corpus
  client, where the hooks named above as fixed apply and those named as known limits carry them in the report.

## 2026-11-17: FrozenLib's shovel behaviours on NeoForge and Forge (SEAM-13); the report names the plant, hopper and fluid hooks Fabricated can't serve (SEAM-12, SEAM-14, SEAM-9)

- **SEAM-13** (P1), fixed: FrozenLib's shovel behaviours, which Wilder Wild's blocks use, were left out on NeoForge
  1.21.1 to 26.2 and Forge 47 to 65. Their hooks look for vanilla's path lookup, its campfire check and its air check above
  the path in `ShovelItem.useOn`, which the platforms make through the block state's tool modifications (and Forge
  through the level's empty block check). Fabricated now puts vanilla's calls back there for the blocks and levels
  keeping the platforms' defaults, after the platform's tool modification event and the held item's check of the action,
  as those defaults make them: a block of a NeoForge or Forge mod answering its tool modifications itself, and an event
  listener's answer, work as before. 26.3's shovels flatten through their item's data, with no `ShovelItem`.
- **SEAM-12**, **SEAM-14**, **SEAM-9** (P2), open: where the platforms ask a soil's extensions in plant growth and
  survival (Balm's custom farmland, Farmer's Delight Refabricated's rich soil), look a hopper's containers up their own
  way (FrozenLib's hopper API on NeoForge 1.21.11 to 26.3, Lithium's hopper on Forge 47), or check and push fluids
  through their fluid types (Lithium's fluid caches, Wilder Wild's mesoglea, FrozenLib's water-like fluids,
  Expandability's swimming events, Artifacts' underwater mining speed, Milk Lib), the hooks stay out: the platforms'
  code there doesn't answer as vanilla's does for every block or fluid keeping their defaults. The report now names
  each a known limit, saying what doesn't work.
- Verified: core's tests; the test mod's new `vanilla-shovel` check (a FrozenLib-style behaviour, a path, a doused
  campfire and a block overriding the platform's extension) on NeoForge 1.21.1 and 26.1.2 and Forge 43, 47 and 52;
  NeoForge 1.21.1's server and client parts and Forge 47's server part; on the advanced corpus servers FrozenLib's shovel hooks apply (its left-out rows from 5 to 1 on NeoForge
  1.21.1, 9 to 5 on NeoForge 26.1.2, 4 to 0 on Forge 52 and 6 to 2 on Forge 47), each run passing, and the hooks left
  out for SEAM-12, SEAM-14 and SEAM-9 carry their known limits.

## 2026-11-17: Forge 43 for Minecraft 1.19.2 builds on the `forge-legacy` branch

- **A second legacy Forge version:** `forge-legacy` builds Fabricated for Minecraft 1.19.2 on Forge 43.5.2
  (`mc/forge-legacy/1.19.2`, the Gradle project `:mc:forge-legacy-1.19.2`, the jar
  `fabricated-forge-<version>+mc1.19.2.jar`), beside Forge 47 (1.20.1). It isn't released and isn't in the support
  matrix. What Forge 47 and 43 share is one copy: `mc/forge-legacy/common`, the `mc/forge-shared` and `mc/shared`
  groups that start at 1.19.2, and the loader's `fml47` variant, whose descriptor has an entry per version.
- **What it ships:** the seven Fabric API modules Fabricated ships natively on Forge 47 (base, biome, dimensions, key
  bindings, loot v2, loot tables, particles), vendored from Fabric API 0.77.0+1.19.2, the last release for 1.19.2, and
  its plan for the rest of 0.77's modules (`fabric-api-plan.json`). Forge Config API Port's Fabric API is version 4's
  there, in Forge's own packages, as the port has it for 1.19.2. Fabric's renderer API isn't bridged on Forge 43
  (`docs/COMPATIBILITY.md`, *Unsupported on Forge*).
- **What Forge 43 changes, which Fabricated puts back:** vanilla's registries refused a Fabric mod's direct
  registration while Forge's own were open (Forge 47 opens both); Fabric API 0.77's resource loader made the server stop
  on Forge's game jar, and its mods' packs failed to build on Forge's pack constructor; Fabric's object builder needed
  two `ItemProperties` methods Forge 43 replaced, without which it, and every Fabric mod needing it, didn't load on a
  client: core's pre-flight now takes a vanilla method the in-game mod restores under its SRG name for the game class's
  (`RestoredFields`); Fabric's flammable blocks of a non-flammable material didn't burn; Fabric's point-of-interest
  helper couldn't add a block's states; Fabric's tooltip components threw where Forge gathers a tooltip's components;
  a new world enabled a Fabric mod's optional built-in data packs; and Fabric's HUD callback, which Forge's GUI never
  reached, fires where Forge's GUI ends its HUD drawing.
- **How it was verified:** the 1.19.2 jar and test mods build (`ci/build.sh forge-legacy 1.19.2`), and CI's server,
  client and mods parts pass locally with Fabric API 0.77.0, the checks 1.19.2 can't take (what vanilla 1.19.2 or
  Fabric API 0.77 lacks, and the renderer API's) excluded with their reasons in `ci/checks.tsv`. Two new client checks
  of the forge-legacy test mod, Fabric's tooltip component callback and a new world's optional data pack, pass on both
  versions; 1.20.1 still builds and passes its server and client parts. Every Forge version's diagnostics config
  (`mc/forge-shared`) serves Forge 43 too, its worker thread hook from `1.19.2-1.21.1`, and the four apply-failure
  launches pass on 1.19.2. 1.19.2's benchmark baselines are recorded (`ci/bench.tsv`).

## 2026-11-17: Fabric ingredients as JSON on Forge, Farmer's Delight on Forge 52 clients, REI's and Puzzles Lib's packs on NeoForge, Forge 66 clients exit as they close

- **CORPUS-115** (P2), fixed: on Forge 52, Fabric API's custom ingredients couldn't be written as JSON ("Modders must
  implement Ingredient.codec"), so Supplementaries' dynamic sign post recipes weren't generated; on Forge 52 and 61 to
  66 the same held for a Fabric mod's own ingredient. Such an ingredient is now written as on Fabric, by the vanilla
  codec Forge's wraps, Fabric API's custom form included, and read back by Forge's codec.
- **ENUM-9** (P1), fixed: Farmer's Delight Refabricated loads on Forge 52 clients. Its mixin into
  `RecipeBookCategories` adds the cooking pot's recipe book categories and injects into `getCategories`; Forge 52
  makes the categories with the enum's own factory, and the injector now stays in the mixin that adds them, where it
  was refused before and the mod disabled.
- **PROVIDER-23** (P2), fixed: on NeoForge 1.21.11 to 26.3 the native resource loader has what REI's and Puzzles Lib's
  Fabric builds call of Fabric API's internals. A mod resource pack creator a mod makes with the pack type alone
  offers the mods' packs and the built-in ones, so REI's fallback of recipes read from the data packs, where the
  server sends none, has the mods' recipes; and a pack a mod hides through Fabric API's pack interface is hidden as
  NeoForge hides its own, so Puzzles Lib's mods' internal packs are no longer in the pack screens. Traveler's
  Backpack's hook that keeps its menus closed in a ReplayMod replay, and Polymer's hooks of Fabric's registry sync,
  have nothing to apply to on NeoForge, whose menus and registry sync replace upstream's: `COMPATIBILITY.md` says so.
- **CORPUS-116** (P2), fixed: a Forge 65 or 66 client with Forge Config API Port's Fabric build, or any Fabric mod watching
  a file with night-config's default file watcher, wrote a crash report after the player quit and exited 15 s later.
  The watcher Forge's night-config runs kept the game up; Fabricated now stops it as the client closes, where Forge
  stops its own config watchers.
- **Verified:** core's tests and CI's script tests; NeoForge 1.21.11 and 26.1.2 and Forge 52 and 66 built, their
  server and client parts pass, with new checks of a Fabric mod's own ingredient and Fabric API's custom one written
  as JSON (Forge), of the resource loader's creator and pack interface (NeoForge from 1.21.11), and of a Fabric mod's
  config file watch, after which the client must still exit (Forge 61 to 66). Forge 65's and 66's client runs fail
  the exit check without the fix, as Forge 66's corpus client did. Forge 52's corpus server generates Supplementaries' sign post
  recipes, its corpus client loads Farmer's Delight, and NeoForge 26.1.2's corpus server no longer reports REI's and
  Puzzles Lib's calls of the internals. NeoForge 26.2 and 26.3 don't build locally, and Forge 61, 64 and 65 weren't
  built.

## 2026-11-17: A diagnostics block names the Fabric mod a crash involves; Forge leaves out a mixin that failed (APPLY-3)

- **The diagnostics block:** when the game stops on an error a Fabric mod is involved in, Fabricated writes one block,
  in the log and at the start of the crash report's details, on every loader and Minecraft version:
  ```
  ---- Fabricated: a Fabric mod was involved ----
  Fabric mod:  Ledger (ledger) 1.3.5, ledger-1.3.5+1.21.1.jar
  Mixin:       ledger.mixins.json:AnvilScreenHandlerMixin, into net.minecraft.world.inventory.AnvilMenu
  Loader:      NeoForge 21.1.200, Minecraft 1.21.1, Fabricated 0.6.0-beta.3
  Fabricated:  leaves this mixin out from the next launch (logs/fabric-bridge-report.txt says why)
  ```
  It names the Fabric mod (its name, id, version and jar file), its mixin and the class Mixin applied it to, or the
  mod's class in the stack trace, the loader and the versions, and what Fabricated does about it; with several mods,
  up to three, the most likely first. It names a mod only where that is certain, and an error it can't tie to a Fabric
  mod gets no block. `COMPATIBILITY.md` says how to read it, under *Troubleshooting: the diagnostics block*.
- **The report** has the block too, under each mixin left out for failing in the last launch, in *Mixins left out
  (they failed as Mixin applied them in the last launch)*.
- **APPLY-3** (P0), fixed: on Forge (47, 52 and 61 to 66), a Fabric mod's mixin that passed pre-flight but failed as
  Mixin applied it stopped every launch the same way. It is now recorded in `.fabricated/mixin-failures.json` and left
  out from the next launch, as on NeoForge, until the mod's jar, Fabricated, Minecraft or Forge changes.
- **APPLY-4** (P0), fixed: on NeoForge 1.21.11 to 26.3, a Fabric mod's mixin that failed as a class the dedicated
  server's start loads after mod loading first loaded stopped every launch and was never recorded: the server's start
  catches the error and only logs it. It is recorded and left out from the next launch now, as on Forge.
- **Verified:** the core unit tests (what the block names, and only where it is certain, its bounds, Forge's names of a
  mixin, the record's class, Fabricated's release on the Loader line), CI's script tests and the mixin inventory; the
  server part of CI's runs on local dedicated servers of NeoForge 1.21.1 and 26.1.2 and Forge 1.20.1, 1.21.11 and 26.3,
  the four launches of the impossible-mixin test mod and the block's checks passing on each (on Forge 1.21.1, the first
  three launches); a Forge 1.21.11 client the impossible mixin stops as it starts has the block in its log and its crash
  report.

## 2026-11-17: Iris's shadows and Inventory Profiles Next's mob buckets on Forge 61 to 66 (LEAVE-5); the report names more known limits (LIMIT-3) and no longer lists enum constants Mixin adds as missing (ENUM-10)

- **LEAVE-5** (P0 on Forge 61 and 64 with Iris and a shader pack casting shadows), fixed where Fabricated can make the
  call: a Fabric mod's accessor or invoker that doesn't fit the platform's game is left out while its mod loads, so a
  call of it fails when the mod makes it.
  - Iris's shadow pass calls vanilla's `LevelRenderer.extractVisibleBlockEntities`, which Forge 61 and 64 give a
    frustum: with a shader pack casting shadows, a Forge 61 client crashed in its first frame in the world. Fabricated
    now adds vanilla's method there, calling Forge's with a frustum every block entity is visible in, which does what
    vanilla's does, and points Iris's invoker, or any Fabric mod's invoker of that method, at it.
  - Inventory Profiles Next's accessor of a mob bucket's entity type, which Forge 61 to 66 keep behind a supplier, reads
    it again, as on Forge 47 and 52.
  - Supplementaries' lumisene on NeoForge 21.1 and Forge 52 (and Forge 47) can't be served: the platforms' fire spread
    takes the side the fire comes from, which no value stands in for. The report names it a known limit, saying the
    server stops once lit lumisene burns the blocks around it, and that Supplementaries' NeoForge build is the way.
- **LIMIT-3** (P3), fixed: the report names these documented known limits next to the hooks they leave out, with what
  doesn't work and, where there is one, what to do: Additional Entity Attributes' water speed (FLUID-5, every platform,
  Forge 47 included), Reach Entity Attributes on Forge 47 (ATTR-2), Porting Lib's ports of Forge's hooks on Forge 47
  (HOOK-5), Ledger's campfire logging (LOCAL-6), OneConfig's key mapping accessor on NeoForge (KEYMAP-1) and
  Supplementaries' lumisene (LEAVE-5). Each names the exact mod's mixins and the reason, and no other mod's hook.
- **ENUM-10** (P3), fixed: on NeoForge 26.1.2 to 26.3 the report listed the enum constants Farmer's Delight
  Refabricated and Flashback add (`SearchRecipeBookCategory.FARMERSDELIGHT_COOKING`,
  `TextureFormat.FLASHBACK_R32_FLOAT`) as missing fields. Mixin adds them there, so they aren't listed any more.
- **REMAP-6** closed, not Fabricated's: bendy-lib 5.1, nested in Emotecraft 2.4.12 for 1.21.1, calls
  `ModelPart$Polygon.comp_3185()`, which Minecraft 1.21.1 doesn't have on Fabric either; the report's linkage line for
  it is right.
- `COMPATIBILITY.md` and `roadmap.md`: Ledger's campfire logging stays out on every version Ledger runs on (NeoForge
  21.1 to 26.3, Forge 52 to 66); Xaero's World Map's hang at exit was seen on NeoForge 21.1, 26.1.2 and 26.3 and Forge
  52, 64 and 65 in the v0.6.0-beta.3 release's run (CORPUS-48).

Verified with core's unit tests, CI's script tests and the mixin inventory; Forge 52, 61, 64, 65 and 66 and NeoForge
1.21.1 and 26.1.2 built. On Forge 61, a client with Sodium's and Iris's Fabric builds and a shader pack with a shadow
program crashed in Iris's shadow pass before the change, and reached its world with every check passing after it, as
Forge 64's did. The
Forge 52, 61 and 64 servers read the pufferfish bucket's type through the test mod's accessor. The NeoForge 26.1.2
client with Flashback lists no linkage warning, where the release's listed two. NeoForge 1.21.1's corpus and advanced
corpus servers name Supplementaries', Additional Entity Attributes' and Ledger's hooks known limits, leaving out as
many hooks as the release's runs did.

## 2026-11-17: CI runs every branch once a week

- **A weekly run** (CI only): every Monday, `.github/workflows/weekly.yml` starts CI's full matrix with the extended
  runs on the heads of `main`, `forge` and `forge-legacy`. Every loader and Minecraft version builds, boots a dedicated
  server and starts a client headlessly with the test mods, and runs the newest loader build and the mod corpora. What
  changes while nothing is pushed then shows up within a week: a new loader build, a Fabric mod's new release, a
  download host that moved. The workflow is `main`'s alone: `scripts/sync-platform-branch.sh` leaves it out of the
  platform branches, as it does the release workflow (`ci/test_sync_platform_branch.py`).

## 2026-11-16: Forge for Minecraft 1.21.1 builds from the `forge` branch

- **The branch layout changed:** Forge 52 (Minecraft 1.21.1) moved from the `forge-legacy` branch to `forge`. `forge`
  holds modern Forge, Forge 52 (1.21.1), 61 (1.21.11) and 64 to 66 (26.1.2, 26.2, 26.3); `forge-legacy` holds legacy
  Forge, Forge 47 (1.20.1), with 1.19.2 next. `main` holds the shared code and NeoForge, as before.
- **Where each Forge version's code is:** Forge 52's in `mc/forge/1.21.1` on `forge` (it was `mc/forge-legacy/1.21.1`),
  beside Forge 61 to 66's (`mc/forge/1.21.11`, `mc/forge/26.1.2`, `mc/forge/26.2`, `mc/forge/26.3` and
  `mc/forge/common`); Forge 47's in `mc/forge-legacy/1.20.1` on `forge-legacy`. What Forge versions share stays on
  `main` (`loader/forge-shared`, `mc/forge-shared`, `ci/forge-shared`). ForgeGradle's build script,
  `mc/platform-forge.gradle`, is on `forge`, whose versions alone it builds. CI's tables (`ci/runs.tsv`,
  `ci/checks.tsv`, `ci/bench.tsv`) list 1.21.1's runs, checks and baselines under `forge`.
- **Nothing changes for players:** the jars keep their names (Forge 52's is
  `fabricated-forge-<version>+mc1.21.1.jar`), the supported Minecraft versions are the same, and each jar requires the
  Forge builds it required (1.21.1's Forge 52 or later).
- **For contributors:** work on Forge 52 goes to `forge` (from `claude/dev-forge`), and its Gradle project is
  `:mc:forge-1.21.1` (`ci/build.sh forge 1.21.1`).

## 2026-11-16: The v0.6.0-beta.3 release notes and version

- **Fabricated 0.6.0-beta.3** is a compatibility release, with no new platform: vanilla's calls go back where Fabric
  mods hook them, hooks follow code the platforms moved, and pre-flight reads more as Mixin does. Its notes,
  [`docs/releases/v0.6.0-beta.3.md`](https://github.com/cmdralph/Fabricated/blob/main/docs/releases/v0.6.0-beta.3.md),
  say what changed since v0.6.0-beta.2 on every platform, on NeoForge, on Forge 61 to 66 and on Forge 52 and 47, what
  the support matrix gained, upgrading and the known limits that are new.
- **Version 0.6.0-beta.3** in `gradle.properties`, as the release workflow requires of every branch. The jars are
  `fabricated-neoforge-0.6.0-beta.3+mc<minecraft>.jar` (1.21.1, 1.21.11, 26.1.2, 26.2, 26.3) and
  `fabricated-forge-0.6.0-beta.3+mc<minecraft>.jar` (1.20.1, 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3), eleven in all.
- **Discovery allocates less at the first launch:** 22% to 24% less on Minecraft 26.x and 4% to 14% less on 1.20.1 to
  1.21.11, by the baselines of CI's benchmark (`ci/bench.tsv`) against v0.6.0-beta.2's: archive entries are read into
  one array, each game class is read once per discovery, and class files are searched for names without copying them
  into strings.
- **The documents describe the release:** `roadmap.md` lists what comes next, with the open findings, what the corpus
  runs still show and CI's times as they are now; the bar a beta release holds is in `CONTRIBUTING.md`'s release steps.
  `COMPATIBILITY.md`'s Forge limits name Ledger's campfire logging on Forge 52, and its support matrix says that CI
  runs Sodium for NeoForge without Iris on 1.21.1 and 1.21.11; `README.md` lists 1.21.1's native key binding module and
  where the hooks left out are listed. This file's entries since v0.6.0-beta.2 no longer tell their review rounds.
- **Verified:** CI's script tests and the mixin inventory; every link in the notes and in the documents changed
  resolves; each finding has one ID, and none the roadmap lists as open is in `FINDINGS.md`. The support matrix's
  version pins are those of `mc/<platform>/<version>/gradle.properties` on `main`, `forge` and `forge-legacy`.

## 2026-11-16: Ledger logs the fire an explosion starts on 1.21.1 (PRE-36); why its campfire logging stays out (LOCAL-6)

- **PRE-36** (P1), fixed: on NeoForge 1.21.1 and Forge 1.21.1 (52), Ledger didn't log the fire an explosion starts. Its
  hook takes the iterator of the fire loop in `Explosion.finalizeExplosion` by its type, a local the method's local
  variable table doesn't name, and Fabricated read such a local from that table alone and left the hook out. It now
  judges a local taken by its type alone where the hook applies, as Mixin types the method's slots from its code: the
  hook applies where exactly one local of the type is there, with every other local the hook takes, at as many of its
  points as it requires, and stays out otherwise, the report saying whether the method holds none there or several. A
  hook whose locals can't all be told there stays out, as before.
- **LOCAL-6** (P1), open: Ledger's logging of an item put on a campfire stays out on NeoForge 21.1 and Forge 52.
  Their `CampfireBlock.useItemOn` tests the block entity as a campfire and uses its slot again before the player's stat
  is awarded, where Ledger's hook takes it (`@Local BlockEntity`): no local holds it there, which the report now says.
  It isn't Mixin's count of the method's frames, which Fabricated records again on Forge (CORPUS-79) and which FRAME-2
  tracks on NeoForge: Mixin finds the same locals there with the frames recorded expanded.
- FRAME-1, fixed (`FINDINGS.md`), is no longer listed among the roadmap's open findings.
- Verified: core's tests (the new ones fail without their change), CI's script tests and the inventory. Mixin's own
  local computation (`Locals.getLocalsAt` of Fabric's Mixin 0.16.4, which NeoForge 21.1 runs, and of SpongePowered's
  0.8.7, which Forge 52 runs) run on NeoForge 21.1.265's, Forge 52.1.21's and vanilla 1.21.1's `CampfireBlock` and
  `Explosion`, and compared with Fabricated's judgement at every call and field access of the game's methods on
  NeoForge 21.1 and 21.11 and Forge 47 (SpongePowered's 0.8.5), 52 and 61: Fabricated never says a local is found where
  Mixin finds none or several, nor that a method holds none where Mixin finds one. NeoForge 1.21.1's and Forge 52's
  advanced corpus servers against runs before the change: Ledger's explosion fire hook applies, with no Mixin error;
  its campfire hook stays out as before, its report line now saying the method holds no such local there; nothing
  else in the reports or the checks changes.

## 2026-11-13: Hooks in a private method the platform replaced at each of its calls (STRUCT-2); truer report lines for hooks vanilla's code lacks too (PRE-34) and for interface mixins' injectors on Forge 47 (PRE-35)

- **STRUCT-2** (P1), fixed: Forge 47 replaced `FireBlock`'s private `checkBurnOut`, which vanilla's `tick` calls for
  each of the six blocks around a fire, with `tryCatchFire`, taking the side the fire comes from too. Moonlight's hooks
  around the burnt block's removal (its fire consume event, which Supplementaries and Amendments use) were left out.
  A hook at the start or end of a private method of vanilla's the platform replaced so at each of its calls now runs in
  the platform's method, its handler given vanilla's parameters where every call passes them alike; one at a call or
  field access inside it runs there too where the platform's method makes that call in its place, with the mod's
  other hooks into the method, and may share values through MixinExtras' `@Share` (also at STRUCT-1's methods). Which
  of a mod's hooks move is decided once for each mixin, so that hooks keeping state together, sharing a value or set
  inside one method apply together or not at all; where another hook may be into the method without pre-flight
  telling, they stay out.
  Moonlight's hooks apply on Forge 47. Forge 52 to 66 and NeoForge keep the method's name and bridge such hooks as
  before. Supplementaries' invoker of vanilla's method has nothing to call there: it stays out, and the report names it
  a known limit (a call of it fails, which lit lumisene burning the blocks around it would make).
- **PRE-34** (P3), fixed: a hook whose point vanilla's own method lacks too, as Supplementaries' hook of Arclight's
  creeper explosion, was reported as Forge or this Minecraft version having changed the method; the report now says
  vanilla's method doesn't have it either.
- **PRE-35** (P3), fixed: on Forge 47, an interface mixin's injector of a kind Fabricated applies there itself, left out
  because Forge's code lacks its point (Fabric API's recipe remainder redirects, Reach Entity Attributes' container
  reach checks), was reported as one Forge's Mixin doesn't apply; the report now says what Fabricated finds missing.

Verified with core's unit tests (the new and updated ones fail without the change), CI's script tests and the mixin
inventory, and on Forge 47's corpus and advanced corpus servers against the same build without the change: Moonlight's
two fire hooks are pointed at Forge's `tryCatchFire` and apply, the other changed report lines are the reasons above
and the hint of STRUCT-1's methods, and every check is as before. Pre-flight run on the fire classes of Forge 47, 52,
61 and 64 to 66 and NeoForge 21.1, 21.11 and 26.1.2 moves hooks of Moonlight's shape on Forge 47 only, the others
bridging them as before.

## 2026-11-13: Apoli's sleep and drop hooks follow vanilla's code into NeoForge's lambda and the platforms' toss hook (LAMBDA-13, OVERLOAD-4)

- **LAMBDA-13** (P2), fixed: on NeoForge 1.21.1, Origins' power preventing sleep didn't: NeoForge runs a player's sleep
  checks in a lambda whose result its sleep event gets, and Apoli's hook there cancels the sleep, which Fabricated didn't
  move into the lambda. A hook taking MixinExtras' `@Cancellable` now follows a call into such a lambda where cancelling
  there returns what vanilla's code there returns: the lambda's code is vanilla's, and the value the hook sets is built
  as vanilla's returns there are and as none of the platform's own (a problem, not "no problem"). Otherwise it stays
  out as before.
- **OVERLOAD-4** (P2), fixed: on NeoForge 1.21.1 and Forge 1.21.1 (52), Origins' powers changing the item a player drops
  didn't run: both platforms drop it through their toss event hook, which makes vanilla's drop call itself. A
  `@ModifyArg` of such a call is now pointed at the hook's call where the hook passes the value on unchanged, as a
  check of its code proves; otherwise it stays out as before.
- FrozenLib's registry hook taking the new entry's id by its type on NeoForge 1.21.11 and 26.1.2 was checked: it applies
  there, taking NeoForge's copy of the id.
- Verified: core's tests and CI's script tests; NeoForge 1.21.1's, 1.21.11's and 26.1.2's and Forge 52's advanced corpus servers
  against runs before the change: the two hooks apply where the platform moved the code, with no Mixin error, and nothing
  else in the reports or the checks changes.

## 2026-11-12: Vanilla's calls of a block state or a stack put back where the platform asks an extension of it (SEAM-8), PRE-30's naming of a local by its slot extended to slices and assignments (PRE-33)

- **SEAM-8** (P1), fixed: where vanilla asks a block state or a stack itself, NeoForge and Forge ask an extension of it
  taking more, whose default leads back to vanilla's code: the block's friction (`getFriction(level, pos, entity)`) in
  the movement of living entities, items, experience orbs, boats and flying mobs; the state's sound type
  (`getSoundType(level, pos, entity)`) in a block's placing, an entity's step and fall sounds (on NeoForge 21.1 alone of
  NeoForge's), a horse's steps, a sniffer's digging and, on the client, a block's hit and break sounds; the piglin's
  check of gold (1.20.1, 1.21.1) or safe armour (`makesPiglinsNeutral`); the sweep attack's box (`getSweepHitBox`); and
  on NeoForge an item's enchantment level (`getEnchantmentLevel`, whose default posts NeoForge's level event). Fabric
  mods' hooks of vanilla's calls found nothing there and were left out: FrozenLib's friction API (Wilder Wild's),
  Artifacts' snowshoes, Spell Engine's and Porting Lib's friction hooks, Wilder Wild's snowlogged placing sound,
  BetterNether's piglin-neutral armour, Pehkui's scaled sweep attacks and Apoli's enchantment level power. Where a
  Fabric mod's mixin hooks such a call, vanilla's code now goes back for the objects whose classes keep the platform's
  defaults, which make that code, the platform's level event following vanilla's enchantment level as its default posts
  it; a block or item overriding the extension (a NeoForge or Forge mod's) is asked as the platform has it, without the
  hook. Forge's sound type default asks the block where vanilla asks the state, so there a state class declaring
  vanilla's `getSoundType` again keeps the platform's call; 1.21.1's piglin defaults compare the material with gold's by
  identity where vanilla asks `Holder.is`, so the check goes back only where the two agree (every material but gold's
  under another holder). A call's result stored at once is stored by vanilla's branch too, so Porting Lib's
  `INVOKE_ASSIGN` hooks of vanilla's friction find it, each branch storing it once, the branches meeting after the
  platform's store. A class names neither platform's extension there (NeoForge's `FlyingMob`): the check finds it as it
  runs. A NeoForge or Forge mod's mixin of the platform's code there, or of the extensions' defaults, keeps the class as
  the platform has it. A hook of vanilla's friction in `Leashable.angularFriction` (1.21.11 on), an interface's method,
  stays out, a known limit the report names; NeoForge 21.11 on makes the sweep's box in `attack` for an overload of its
  own, which isn't put back. The test mod wraps vanilla's friction in an item's movement and slides an item over stone,
  packed ice and a block of the platform's kind overriding the extension (`vanilla-friction`: every server run beside
  Forgified Fabric API's, on both platforms); Forge 65 and 66 slow an item on the ground by the air drag once more than
  vanilla, which the check reads from stone. Beside Forgified Fabric API on NeoForge 1.21.1 and Forge 47 `LivingEntity`
  keeps the platform's calls: its entity events mixin there lists a method name the class doesn't have, which the seam
  conflict check can't tell from what moves. NeoForge 21.11 on makes the sweep attack's box in `attack` for an overload
  of `doSweepAttack` of its own, never calling vanilla's: a hook there applies and never runs, which pre-flight notes
  and the report names as a known limit.
- **PRE-33** (P0), fixed: with vanilla's friction back in `LivingEntity.travel`, Porting Lib's friction hook, a
  `@ModifyVariable` at its `INVOKE_ASSIGN` in a slice taking the float by its type, stopped the Forge 47 corpus server
  ("Found 2 candidate variables"): Forge 47's Mixin keeps the elytra branch's float there past its scope, through same
  frames, as PRE-26 found for an `@Local`. PRE-30's naming of such a local by its slot judged no slice and no
  assignment: it now picks the instructions in the slice as Mixin does, and an assignment's as Mixin's `AfterInvoke`
  does (after the store), its rules as they were, and SEAM-8's put-backs name the stored local from vanilla's store on,
  as from the platform's. The put-back's frame after the platform's store had left the friction's local untold to
  pre-flight's reading of Mixin's locals, so PRE-30's repair of Apoli's slipperiness hook didn't apply on Forge 52 and
  its advanced corpus server stopped ("Found 4 candidate variables"): a frame just after a store that lists the slot
  keeps the stored local, as Mixin looks it up there. PRE-30's check of a local taken by its type judges sliced and
  `INVOKE_ASSIGN` injectors too, at Mixin's instructions, leaving out one the repair can't name the local of.
- The answers the put-backs' checks keep by class (SEAM-3, SEAM-4, SEAM-6, SEAM-8) are a `ClassValue`'s, read without a
  lock on the checks' per-tick paths, where the server's and the client's threads ask at once, and kept no longer than
  each class; the `ClassValue` is a hidden class the game class defines in its package, its methods naming only the
  JDK's classes as before.
- Pre-flight's view reads a class whose put-backs are all SEAM-8's (`LivingEntity`, `Entity`, `BlockItem`...) by the
  rows' methods alone and writes it with its other methods copied as they are; a class naming no row's call by its
  descriptor (NeoForge 26.x's `Entity`) isn't parsed; the rewrite's states share their unchanged locals and stack.
- Verified: core's tests, CI's script tests and the inventory; the rewrite of every class concerned, read in NeoForge
  21.1.265's, 21.11.45's and 26.1.2.116's and Forge 47.4.28's (under SRG's names), 52.1.21's, 61.2.4's, 64.1.5's,
  65.1.5's and 66.1.0's classes, passes ASM's analyzer and the JVM's verifier. Local servers of NeoForge 1.21.1 and
  26.1.2 and Forge 47, 52 and 66 (Forge from trial merges into `forge` and `forge-legacy`): every check passes,
  `vanilla-friction` among them. The corpus servers against runs before the change: NeoForge 1.21.1's and Forge 52's
  advanced corpus apply the hooks named above, Forge 47's corpus Artifacts', Friends & Foes' and Porting Lib's; every
  check as before. Discovery on NeoForge 26.1.2's server with Fabric API allocates 276 to 280 MB (baseline 271 MB).

## 2026-11-12: A local taken by ordinal follows an injector into the method the code moved to (OVERLOAD-3), mixins of the native resource loader's pack finder (PROVIDER-22)

- **OVERLOAD-3** (P1), fixed: FrozenLib 2.2.4's bone meal API was left out on NeoForge 1.21.1 and Forge 52. Its hook in
  `BoneMealItem.growCrop` takes `@Local(ordinal = 0) BlockState`; the platforms deprecate `growCrop` for
  `applyBonemeal`, which also takes the player, and pre-flight moves hooks there (DEPRECATED-1), but followed a
  handler's `@Local` only by name or by type alone. A local taken by its ordinal now follows too where the method
  passes its parameters on to the other with the inserted one, as the instruction pushing each argument shows (a plain
  load of the parameter in its place, never stored into; the inserted argument no parameter's), and no two locals of
  the type made alike need telling apart: the local is a parameter, found in its parameter's place, or vanilla's one
  other local of the type at the point where the other method has one too, made by the store the two methods' code
  aligned places with certainty. An alignment can be certain and wrong where the platform makes a local as vanilla
  does, so it is trusted no further. The `@Local` gets the ordinal the local has there, as Mixin counts; the hook
  stays out where the locals in scope differ between points, where a stack map frame drops one (Mixin drops a slot's
  local at a frame holding a null there), or where Forge's Mixin, keeping locals past their scope, may keep others. As
  Mixin, an ordinal is read before a slot or a name. FrozenLib's behaviours run in `applyBonemeal`, after the
  platform's bone meal event. Apoli's bed-spawn and drop hooks don't
  share the cause (a cancellable callback in the lambda NeoForge runs `startSleepInBed`'s code in, a call NeoForge's
  toss event makes in another class) and stay out, as does Additional Entity Attributes' water speed constant, which in
  NeoForge's `sinkInFluid` would apply to every fluid.
- **PROVIDER-22** (P2), fixed: YUNG's API (every YUNG structure mod) hooks Fabric API's internal
  `ModResourcePackCreator`, the pack finder upstream gives each pack repository: the pack type its constructor took,
  and the end of its `loadPacks`, where it offers its locate replacer's data pack. That pack adds the vanilla structures
  YUNG's mods replace or remove to the `c:hidden_from_locator_selection` tag other mods' structure locators read
  (`/locate`'s redirection is YUNG's other hooks, which applied). Fabricated's native resource loader had the class
  for its pack source alone, so the three hooks were left out on 1.21.1. Every version's class now has the part of
  upstream's instance shape those hooks use: the pack type, the constructor taking it and the known-packs flag, and
  `loadPacks`, which offers the built-in packs as before; the pack finder each repository gets through NeoForge's
  `AddPackFindersEvent` is one (1.21.11 and 26.x, where YUNG's 26.1.2 build hooks the class there, had the same gap).
  Upstream's constructor taking the type alone, its `activationInfo` and flag fields (`forClientDataPackManager`,
  from 1.21.11 `forKnownPacksManager`), `CLIENT_RESOURCE_PACK_PROVIDER` and `registerModPack` aren't there, so a
  mixin of those is still left out. The test mod hooks the class as YUNG does (`pack-creator-hooks`): on 1.21.1 a data
  pack it offers at the end of `loadPacks` must be among the server's packs; from 1.21.11 its hook there must run for
  the server's creator, whose built-in pack the server has.
- Verified: core's tests (691, OVERLOAD-3's failing before its change), CI's script tests and the inventory; NeoForge
  1.21.1, 1.21.11 and 26.1.2 build, and Forge 52 on a branch made from `forge-legacy` and synced with this one. Local
  servers pass every check: NeoForge 1.21.1, 1.21.11 and 26.1.2 (`pack-creator-hooks` with the test mods, with Fabric
  API, with stand-ins and beside Forgified Fabric API), Forge 52, each as before but for the new check. On the advanced
  corpus servers of NeoForge 1.21.1 and Forge 52, against runs before the change, FrozenLib's hook is pointed at
  `applyBonemeal` and applies, and on NeoForge 1.21.1 YUNG's three hooks apply and the server loads its locate
  replacer's pack; nothing else changes, and the checks are as before. Pre-flight finds nothing in YUNG's 26.1.2
  build's mixin against NeoForge 26.1.2's class. NeoForge 26.2 and 26.3 don't build locally. 17 pairs of vanilla and
  platform methods compiled by javac: each OVERLOAD-3 move takes the local real Mixin's ordinal names there (Fabric's
  0.16.5, SpongePowered's 0.8.5), the others stay out; taking out any one of its checks fails one of its tests.

## 2026-11-12: Pre-flight reads an @At's opcode as Mixin does (PRE-30) and a selector in the refmap without its whitespace (PRE-31); a mob's shear call is SEAM-6's known limit

- **PRE-30** (P1), fixed: pre-flight kept only the instructions of an `@At`'s `opcode`, whatever its point, where Mixin
  reads one only for a field access (one of the four field opcodes; any other it takes as none), a jump and a local
  (above 0). A call point with an `opcode` found no call, and its hook was left out though Mixin applies it: Apoli's
  slipperiness power in Origins 1.13 (`onGround()` with `opcode = 180` in `LivingEntity.travel`) and Wilder Wild's
  sculk vein hook (`opcode = 0`), on NeoForge 21.1 and Forge 52. One rule now decides it for every point pre-flight
  reads, and a local point matches plain loads and stores only, as Mixin does, never an int's increment. Apoli's hook
  takes its float by its type alone; in `travel` as shipped Mixin finds the one, but once another mod's injector there
  has stored and loaded a local of its own past the method's locals, Mixin brings back the floats the method dropped
  before (its resurrection of exposed locals), and the Forge 52 server stopped as Mixin applied the hook. A local taken
  by its type, an `@Local`'s or a `@ModifyVariable`'s, is now judged as Mixin's discriminator finds it: past `this`,
  ambiguous where any instruction the point picks has more than one, and a `@ModifyVariable` whose method declares
  others of its type is named by its slot, on every platform, which no other injector can make ambiguous.
- **PRE-31** (P2), fixed: pre-flight looked a selector up in the mod's refmap as written, where Mixin strips its
  whitespace first and the refmap's keys are written without it. Modern Industrialization's hook adding the resources
  of its `generated_resources` folder to a world's packs names `PackRepository.openAllSelected ()` with a space: on
  Forge 47, where a Fabric mod's refmap maps its names to SRG's, it was left out. The seam conflict check reads a NeoForge
  or Forge mod's mixin strings the same way now.
- Hooks of a mob's `shear` call in `mobInteract` are SEAM-6's known limit, as hooks of the shears check guarding it
  were: NeoForge and Forge 47 to 64 shear a mob from the shears item, through their shearable extension (Ledger's
  logging of a sheep's and a snow golem's shearing, eight hooks on NeoForge 21.1 and Forge 52).
- Verified: core's tests (686; each new case failing before its change), CI's script tests and the inventory; NeoForge
  1.21.1, Forge 52 and Forge 47 build. Against runs before the change, every check as before, and no apply failure in
  the logs: on the advanced corpus servers of NeoForge 1.21.1 and Forge 52, Apoli's and Wilder Wild's hooks apply and
  Ledger's shear hooks carry the known limit, and on Forge 47's Apoli's and fzzy_config's hooks apply; Apoli's
  slipperiness hook, and its death message hook, whose method declares another `String`, are named by their slots; on
  Forge 47's corpus server Modern Industrialization's hook applies; NeoForge 1.21.1's server part is as before.

## 2026-11-12: The report says what the platform changed of a method's parameters or a field's type (PRE-32)

- **PRE-32** (P3), fixed: where NeoForge or Forge changed the parameters of a method a Fabric mod's mixin hooks, or the
  type of a field it reads, the report said the method was renamed or removed, or that the platform changed the class.
  It now names what the method takes or what the field is ("NeoForge or this Minecraft version changed its
  parameters: ServerEntity.sendPairingData takes (ServerPlayer, PacketAndPayloadAcceptor)"). The hooks stay left out,
  known limits now listed in the compatibility notes: Polymer's entity tracking hooks on NeoForge 1.21.1, Carpet's
  payload codec hook on NeoForge, Debugify's MC-121706 fix on NeoForge and Forge.
- Verified: core tests, CI's script tests and the mixin inventory; on a NeoForge 1.21.1 advanced corpus server the
  report names the types for Polymer's, Cobblemon's, Carpet's, Debugify's and Ledger's left-out hooks, and its checks
  and other lines are as before.

## 2026-11-12: CI's clients stay in their world until the integrated server has had as long there (CI-15)

- **CI-15** (P3, CI only), fixed: mc-runtime-test quits once the client's player has ticked 100 times, whatever the
  integrated server did meanwhile, and a server more than two seconds behind skips the ticks it missed. Forge 26.3's
  client with Fabric API once missed `frapi-moving-block-outline` with its server 78 ticks behind: a falling block is
  sent to the client as it spawns, its glowing flag only with the server's next tick. The test mod now holds
  mc-runtime-test's tick hook, the extension point its controller class offers, from the tick its count is up until
  the server has run 100 ticks with the player, 60 seconds at most, and logs how the hold ended, which the new gating
  `client-hold` check reads to tell the hold ran. A server that kept up is there first and nothing waits; a check that
  never logs still fails, the checks waiting on the server deciding where the hold gave up.
- Verified: CI's script tests and the mixin inventory; the test mods build for NeoForge 1.21.1, 1.21.11 and 26.1.2.
  No client ran: none can start here (no display or GPU).

## 2026-11-12: Vanilla's item checks put back where the platform asks the stack's actions (SEAM-6), a default bridge no longer taken for an override (SEAM-7)

- **SEAM-6** (P1), fixed: NeoForge and Forge ask the stack's `canPerformAction` of an action where vanilla asks
  whether the item is its shears (the beehive's harvest, the pumpkin's carving, the tripwire's disarming; on Forge 65
  and 66 a sheep's, a snow golem's, a mooshroom's and a bogged's shearing too), its fishing rod (the fishing hook's check of the
  player's hands, and on the 1.20.1 and 1.21.1 client which hand the line comes from) or, up to 1.21.1, its shield (a
  player's shield damage, a piglin's shield). Fabric mods' hooks of vanilla's check found nothing there and were left
  out, or wrapped another check: BCLib's shears hooks, which let the items of the common shears tag act as shears,
  Porting Lib's tool action hooks in Create, and Fabric API 0.164's own hook letting any fishing rod item keep its line
  (Forge 66). Where a Fabric mod's mixin hooks such a check, it now goes back for the stacks whose classes keep the
  platform's default, which answers no for these actions as vanilla's check does; an item overriding
  `canPerformAction` (vanilla's own tools, the platform mods' tools, BCLib's shears) is asked as the platform has it,
  without the hook. On the 1.20.1 and 1.21.1 client the elytra layer's own `shouldRender`, whose default is vanilla's
  check for the elytra, goes back the same way for the layers keeping it (Apoli's elytra power). A NeoForge or Forge
  mod's mixin of the platform's code there, or of `ItemStack.is`, keeps the class as the platform has it. Hooks of a
  mob's shears check where the platform shears it from the shears item (NeoForge; Forge 47 to 64), and of the client's
  map and crossbow checks in the held item and item frame renderers, which the platforms ask of the item's class, stay
  left out: known limits the report names. The test mod wraps the tripwire's check and disarms a tripwire with a stick
  (through the hook), dirt and shears (`vanilla-items`: NeoForge, every run; Forge, with Fabric API).
- **SEAM-7** (P1), fixed: in Forge 47's corpus server run the test mod's hook of vanilla's removal in `destroyBlock`
  never ran (`calcite broke to Block{minecraft:air}, not the hook's tuff; the hook of vanilla's removeBlock ran 0 times
  for 2 breaks`). Porting Lib's `BlockStateExtensions` (in Create and Farmer's Delight Refabricated) brings a second
  default of `onDestroyedByPlayer` to `BlockState`, beside `IForgeBlockState`'s, so Fabricated declares the method
  there, calling Forge's default (CORPUS-11). SEAM-3's check, whether the state's class or the block's declares the
  method, counted that bridge as an override, and every block broke the platform's way, out of the hooks' sight. The
  class was put back and the wrapper applied, as pre-flight said; on Fabric vanilla calls `removeBlock` itself and the
  hook runs. The bridges are now synthetic, as a method no source declares, and the check doesn't count such a
  method, a compiler's bridge still counting; the bridge's code moved from the loader to `DefaultBridge`, as it was.
  The same holds for SEAM-4's `canHarvestBlock` check and on every platform.
- The seam conflict check reads each NeoForge or Forge mod's mixin once for all the classes Fabricated puts code back
  in, where it read them all again for each class, and works out a class's rewrite only where a mixin may hook it.
  The checks the put-backs add read the answers kept for the classes first and make nothing, where they made the
  lookup's arrays at each call (36 bytes a check on average): the item checks run every tick and every frame.
- Verified: core's tests (671, SEAM-7's failing before its change), CI's script tests and the inventory; NeoForge
  1.21.1 and 26.1.2 and Forge 47, 52 and 66 build; local servers pass every check (NeoForge 1.21.1, 26.1.2; Forge 47,
  52, 66), `vanilla-items` among them, and beside Forgified Fabric API (NeoForge 1.21.1 and 26.1.2, Forge 47); on the
  advanced corpus servers of NeoForge 1.21.1, Forge 52 and Forge 66 and Forge 47's corpus server, against runs before
  the change, only the hooks above change, and the checks are as before, but for Forge 47's corpus server, where the
  block breaking and harvest checks now pass (SEAM-7). The client rows are checked by unit tests only. Discovery on
  NeoForge 26.1.2's server with Fabric API allocates 269 to 271 MB, from 265 to 267 MB.

## 2026-11-12: Vanilla's harvest check put back where the platform's code makes it (SEAM-4), returns picked by ordinal read against vanilla's code (VANILLA-5), native mixins read through their refmaps (SEAM-5)

- **SEAM-4** (P1), fixed: NeoForge and Forge ask the block state's `canHarvestBlock` in the server's `destroyBlock`, and
  a hook of theirs in `BlockBehaviour.getDestroyProgress`, where vanilla asks `player.hasCorrectToolForDrops(state)`, so
  Fabric mods' hooks of that call were left out: Apoli's harvest power (whether a player harvests a block, and how fast
  they mine it) and with it its block-break action (SHARE-2), and Porting Lib's harvestable blocks in Create. Where a
  Fabric mod's mixin hooks the call, it now goes back where the platform's own code makes it the same way: in
  `destroyBlock` for the blocks whose classes keep the platform's `canHarvestBlock`, in `getDestroyProgress` always, and
  on Forge only for players whose class keeps `Player.hasCorrectToolForDrops`. The platforms' harvest check events still
  fire and decide: NeoForge's after the call, as its default posts it, Forge's inside it. A block overriding
  `canHarvestBlock` is checked as the platform has it. A NeoForge or Forge mod's mixin of the platform's code there
  keeps the class as the platform has it, as for SEAM-3. Hooks of the held item's `canAttackBlock` or `canDestroyBlock`
  in `destroyBlock` stay left out, a known limit the report names: both platforms ask it inside their block break event,
  whose listeners may overrule it. The test mod wraps the call in both places and breaks stone, deepslate, andesite
  (which the platform's event lets it harvest) and a block overriding `canHarvestBlock` with a bare hand
  (`vanilla-harvest`: NeoForge, every run; Forge, with Fabric API).
- **VANILLA-5** (P1), fixed: Forge's `destroyBlock` returns where the held item's `onBlockStartBreak` says so, before
  vanilla's last returns, so Apoli's block-break action, which picks vanilla's creative and survival returns by ordinal,
  would run on Forge 52, now that SEAM-4 lets it apply, where a restricted player's break is refused and after a
  creative break, and not after a survival one. A hook picking a return by ordinal, in a method whose patch adds
  returns, is now pointed at the return in the place of vanilla's, as pre-flight reads it against vanilla's code
  (VANILLA-1), and the report says so. Where the patch merges one of vanilla's returns with another, the hook would run
  on both paths, and stays as it was (BetterNether's mushroom hook in `MushroomBlock.canSurvive`).
- **SEAM-5** (P2), fixed: on Forge 47, whose mods name the game's methods by Mojang's names that their refmaps map to
  SRG's, a Forge mod's mixin of a method of `PistonStructureResolver`, the server's game mode or `BlockBehaviour` kept
  the class as Forge has it, whatever it hooked, as the seam conflict check read its strings as written. It now reads
  them as the mixin's refmap maps them, as Mixin does, the refmap read only for a mixin that may concern such a class.
- Pre-flight's view of the classes it puts calls back in now reads only the methods it rewrites, and checks the members
  they name once for all of them: NeoForge 26.1.2's server game mode and `BlockBehaviour` together cost 5.1 MB as first
  read, where the game mode alone cost 4.0 MB before; the client's game mode 2.8 MB, from 3.9 MB.
- Verified: core's tests (646), CI's script tests and the inventory; NeoForge 1.21.1, 1.21.11 and 26.1.2 and Forge 47,
  52 and 66 build; local servers pass every check (NeoForge 1.21.1, 26.1.2; Forge 47, 52, 66), `vanilla-harvest` among
  them, skipped where Forgified Fabric API's mixin keeps the class; on the advanced corpus servers of NeoForge 1.21.1,
  Forge 47 and Forge 52, against runs before the change, only the hooks above change, and the checks are as before.
  Discovery on NeoForge 26.1.2's server with Fabric API allocates 379 to 381 MB, from 376 to 378 MB, most of it the
  test mod's new hooks: with the test mod as before, 377 to 379 MB.
- A hook at every return picked explicitly (`ordinal = -1`), in a method whose patch adds returns, is left as it is. A
  return of vanilla's whose place the two alignments disagree on counts as sharing the picked return's place where
  either pairs it there (Forge 52's `destroyBlock`). Native mixins' selectors are read as Mixin reads them, for every
  seam: on Forge, a Forge mod's mixin of another of `Player`'s methods selected by a name with a quantifier (`tick*`),
  an owner or a `@Desc` doesn't keep the server's game mode and `BlockBehaviour` as Forge has them. The harvest check
  runs before the block is removed, as the platforms ask it.

## 2026-11-11: Vanilla's block-breaking calls put back for the blocks keeping the platform's default (SEAM-3), shares across mixins (SHARE-2)

- **SEAM-3** (P1), fixed: NeoForge and Forge break a block in `destroyBlock`, the server's and the client's, through the
  block state's `onDestroyedByPlayer`, where vanilla removes it itself (`removeBlock` and `destroy` on the server,
  `setBlock` with the fluid's block on the client), so Wilder Wild's, FrozenLib's and Apoli's hooks of those calls were
  left out and Carpet's warned about: snowlogged blocks didn't leave their snow, waterlike blocks their water. Where a
  Fabric mod's mixin hooks one of those calls, `destroyBlock` now makes vanilla's calls there for a block whose classes
  keep the platform's default, and the platform's call for one overriding it, which breaks exactly as before. The
  platform's own steps vanilla doesn't make there stay out of hooks' sight (Forge's server's `playerWillDestroy`: a
  wrapper of it is a known limit). A NeoForge or Forge mod's mixin of the platform's code there keeps the class as the
  platform has it, as for SEAM-1. The platforms' block break events fire on both paths. The test mod wraps the server's
  `removeBlock` and breaks calcite, stone and a block overriding `onDestroyedByPlayer` (`vanilla-break`: NeoForge, every
  run; Forge, with Fabric API).
- **SHARE-2** (P2), fixed: a hook sharing a local with another mixin's left-out hook through a namespaced `@Share` now
  goes with it, as one of the same mixin did (SHARE-1): Apoli's break action, which reads the broken block its harvest
  mixin keeps, stays left out with that mixin's harvest wrapper.
- Each class reads the block check's helpers afresh, so classes put back in parallel come out the same (3,200 copies of
  NeoForge 1.21.1's class on 8 threads), and pre-flight's view reads a class whose rewrite throws as the platform has
  it; such a rewrite is named in the report's environment, with what it threw. The check of a class keeping the default
  reads only the classes' own methods, as Forge 66's extensions name client classes, and the class keeps its answers by
  class (48 ns a break), a class that can't be read taken to override. On Forge's server, vanilla's removal put back
  runs `Level.removeBlock`, which Forge's default doesn't call: a native mixin of it keeps the class, as does one of a
  constant in `destroyBlock`, where vanilla's calls bring their `false` and `11`. A hook picking vanilla's one removal
  by ordinal 0, put back in the creative and the survival branch, picks both; the ordinal repair covers
  `@At("INVOKE_ASSIGN")` too. The known limit of Forge's `playerWillDestroy` hooks matches the server's `destroyBlock`
  alone. Fabricated's own `AFTER` on vanilla's path stays two `@Inject`s, as upstream fires it, which a `@Redirect` of
  the calls doesn't take away; a wrapper of the removal in their place would lose the event where an outer wrapper
  doesn't make the call.
- Pre-flight records a class for rewriting, and notes its hook applying, only for the hooks the config's groupings
  leave in, and not for a mixin left out whole: one using a class of an unsupported Fabric API module is left out
  before the check, which takes it as skipped; one Mixin rejects whole as it applies (a problem of the whole mixin in a
  config that isn't required) is taken as left out; and translation tells pre-flight of those it leaves out after the
  check (those using an interface only a mixin left out adds), and leaves out the readers SHARE-2 then names, until no
  more go. SHARE-2 follows only an injector that may set a local, to those that may read it in the same target method,
  from skipped mixins and across the mod's configs; it follows a shared reference on the stack: only a `get` or a `set`
  with it as the receiver tells its use, and one handed on, or set as another reference's value, may be read and set.
- Pre-flight's view rewrites a seam class once, at its first read, and checks what the rewrite names by the classes'
  members' names; the native mixins' decision reads a seam class and works out its rewrite only once a mixin may
  concern it; the ordinal repair and SHARE-2 skip what can't concern them. Discovery on NeoForge 26.1.2's `server-fapi`
  run allocates 375 MB (median of 3), against 370 MB before the change; the test mod's new hook of `destroyBlock` and
  its check's class take 4 of the 5.
- The `vanilla-break` check also asks `AFTER` once for each break on both paths. It is skipped, naming the mixin, where
  a native mod's mixin keeps the game mode as the platform has it (Forgified Fabric API's, in NeoForge's
  `server-coexist` and Forge 47's `server-ffapi`), as the report says and the class shows; elsewhere a skip fails it.
- Verified: core's tests (640) and CI's script tests on the three branches, and their inventories; NeoForge 1.21.1,
  1.21.11 and 26.1.2 and Forge 47, 52 and 66 build. Local servers pass every check: NeoForge 1.21.1 `server` and
  `server-fapi`, NeoForge 26.1.2 `server`, `server-fapi` and `server-coexist` (`vanilla-break` skipped in the last),
  Forge 47 `server-fapi` and `server-ffapi` (skipped in the last), Forge 52 `server-fapi` and Forge 66. A wrapper in
  place of the `@Inject`s of `AFTER` fails `vanilla-break` on NeoForge 1.21.1 (no `AFTER` for the calcite the test
  mod's wrapper keeps as tuff); the `@Inject`s pass it with a `@Redirect` of the removal added to the test mod. On the
  advanced corpus servers of NeoForge 1.21.1 and Forge 47, against runs before the change, only the hooks above change:
  Apoli's removal hook applies, its break action still left out, and the checks are as before (83 and 111 passing).
  `ci/bench.py` passes on the 26.1.2 run against `ci/bench.tsv`.

## 2026-11-11: SEAM-1's decision kept in the cache; Fabric's load conditions decided before other mods' hooks on NeoForge 1.21.1 (COND-1)

- SEAM-1's decision (which classes a native mod's mixin keeps as the platform has them) read every mixin the native
  mods' configs list at each launch with Fabric mods: 193 ms cold and about 140 ms warm for a synthetic 300 native jars
  listing 5,000 mixins. It is now a cache blob keyed by the native jars' paths and file stamps (size, times and file
  key, as the cache tells a changed jar), the seam classes as the platform has them, and Fabricated's build, the game's
  versions and the side: a hit takes 1.7 ms, a miss 243 ms. A damaged or unreadable blob is decided again and
  rewritten; a jar listing mixins without a file (a mod in development) is never cached, and neither is a decision a
  read error made (a list of a jar's mixins, a mixin or a seam class failing to read keeps the class for that launch,
  and the next decides again). On the NeoForge 1.21.1 advanced corpus server the game classes phase, which holds the
  decision, took 24 to 91 ms across runs (few native mods list mixins there).
- **COND-1** (P1), fixed: Moonlight's NeoForge build for 1.21.1 (3.8.3) reads every JSON data loader's
  `fabric:load_conditions` again at the start of applying its files, as NeoForge's own conditions, its
  `all_mods_loaded` asking NeoForge's mod list, which names a Fabric mod by its id with underscores and has none of the
  Fabric API modules Fabricated provides. With it installed, a Fabric mod's recipe, advancement or other JSON data whose
  `fabric:all_mods_loaded` named a Fabric mod with a dash in its id, or such a module, wasn't loaded, though upstream's
  conditions keep it. Fabricated now decides those files first, at the same point (priority 500), with upstream's
  evaluation and the registries upstream gives the recipe and advancement loaders, and gives each file that loads a
  copy without its conditions in its place: upstream's hook finds none and keeps it, and so does Moonlight's. A file
  whose conditions upstream can't parse is left exactly as it is, as upstream keeps it, and no prepared object is
  changed. The test mod's NeoForge 1.21.1 half reads the conditions again as Moonlight does, so the
  `json-loader-conditions` check fails without the fix, and checks that a file whose conditions name a type no mod
  registers keeps them and that the prepared objects are as they were (`json-loader-conditions-as-they-are`).
- Verified: core's tests (625), CI's script tests and the inventory; NeoForge 1.21.1 builds (Forge's installed jars
  carry the same fingerprints, not built here). `SeamConflictsTest` covers a miss, a hit, a jar whose file changed,
  another environment, a damaged, an empty and a misshapen blob, a jar without a file, and a decision a read error
  made, which isn't stored. A local NeoForge 1.21.1 `server-fapi` run passes every check (90), both conditions checks
  among them, at the first load and after `/reload`; with the new in-game mixin taken out of its config, its
  `json-loader-conditions` check fails (`the loader read []`), as with Moonlight, and an evaluator that takes the
  conditions off a file upstream can't parse, or changes the prepared objects in place, fails
  `json-loader-conditions-as-they-are`. A local NeoForge 1.21.1 advanced corpus server with Moonlight's NeoForge build
  in place of its Fabric build, beside Carpet's, loads the test mod's conditioned file (which failed there before),
  passes both conditions checks and keeps the resolver as NeoForge has it, Moonlight's mixin named; it fails only as
  before (CORPUS-113's `/reload` check, and `vanilla-piston`, whose hooks find nothing there).

## 2026-11-11: The client parts' Mesa install past a package mirror that's down (CI-14); GitHub's actions on Node 24

- **CI-14** (P3, CI only), fixed: every client and mods part failed before any test ran when one of the runner's package
  sources was down (`archive.ubuntu.com` answering 503), as `apt-get update` reads every source. Each attempt now
  installs Mesa's EGL packages from the image's package lists first, and refreshes them only where that fails.
- The workflows use the first major of each GitHub action that runs on Node 24, where Node 20 is deprecated and was
  forced onto Node 24 with a warning: `actions/checkout` and `actions/setup-java` v5, `actions/cache/restore` and
  `actions/cache/save` v5, `actions/upload-artifact` v6 and `actions/download-artifact` v7. Their release notes list no
  other change that applies here: the artifacts are downloaded by name or pattern, not by ID, whose extraction path
  `download-artifact` v5 changed.

## 2026-11-11: Vanilla's piston stickiness methods put back where Fabric mods hook them (SEAM-1), what reads a capture Mixin skips left out (SEAM-2)

- **SEAM-1** (P1), fixed: NeoForge 21.1, 21.11 and 26.1.2 and every Forge version replace `PistonStructureResolver`'s
  `isSticky` and `canStickToEachOther` with the block state's `isStickyBlock` and `canStickTo`, so Carpet's, FrozenLib's
  and Moonlight's hooks of them were left out and their sticky blocks didn't stick. Where a Fabric mod's mixin hooks
  one of them, both methods are now put back as the class loads, answering as the platform's code does, and the
  resolver calls them where vanilla does: the mods' `@Inject`s, `@Redirect`s, `@WrapOperation`s and `@Shadow`s apply as
  on Fabric, and the report notes each. Platform mods' sticky blocks, and slime and honey, stick as before; NeoForge
  26.2 and 26.3 keep the methods. A table in core (`VanillaSeams`) holds the method and the platform's code for it, so
  the other seams the platforms replaced can follow as rows. The test mod hooks both methods and checks two pushes
  (`vanilla-piston`, every platform and version).
- **SEAM-2** (P1), fixed: with SEAM-1, Carpet's redirect of the line's check applied on NeoForge 21.1 to 26.1.2 and
  Forge 47, while its capture of the line's positions, finding other locals there, was skipped: with its `chainStone`
  rule on, a piston pushing a chain along its axis threw a `NullPointerException`. Pre-flight now tells where Mixin
  skips a locals capture at each of its points and notes it; the injectors left reading what only such captures store
  in the mixin's own fields are left out alone, where STATE-1 could leave them out alone and they share no `@Share`
  local or `ThreadLocal` with an injector that stays. An alternative capture that applies, storing the same field,
  keeps everything; otherwise nothing changes and the report says why. Carpet's line redirect is left out there, as
  before SEAM-1; its other hooks of the resolver apply. Rewriting such a capture into MixinExtras `@Local`s, which would keep Carpet's chains
  sticking along a push, is left for later.
- A class is rewritten only where a member of a Fabric mod's mixin names or shadows a seam: Lithium's and Carpet's
  other mixins of the resolver leave it as the platform has it. The rewrite at load is all or nothing: where it throws,
  the class loads as the platform has it and one error names it. SEAM-2 doesn't judge `@At("NEW")` points, which
  Mixin's versions inject at and count differently.
- Native mods' mixins (SEAM-1): putting the methods back moves the resolver's own `isStickyBlock` and `canStickTo`
  calls into them, and Moonlight's NeoForge build (3.8.3 for 1.21.1) wraps those calls in a required config. A class
  isn't rewritten where an installed native mod's mixin hooks the platform's code that would move, or a place the move
  shifts, or where what it hooks can't be told: the class stays as the platform has it, the Fabric mods' hooks of its
  seams find nothing, as before SEAM-1, each with a line naming the native mixin, and the report's environment names it
  too. The decision is read from the native mods' mixins at translation and is part of the translation cache key, so a
  translation is redone when the native mods change it. NeoForge's installed jars list their mods' mixins too, from
  their mods.toml and manifest, as Forge's did.
- Verified: core's tests (619), CI's script tests and the mixin inventory; NeoForge 1.21.1 and 26.1.2 and Forge 47, 52
  and 66 build (NeoForge 26.2 and 26.3 don't build locally), and the rewrite finds vanilla's five calls in every
  platform's own class. Local servers with the test mods pass every check on NeoForge 1.21.1 and 26.1.2 and Forge 47,
  52 and 66. On the local advanced corpus servers of those five the mods' hooks of the resolver are noted as applying
  and the new check passes; NeoForge 26.1.2 and Forge 47 pass every check, NeoForge 1.21.1 and Forge 52 fail only
  CORPUS-113's, Forge 66 only CORPUS-114's and REG-13's, as before. With SEAM-2 the reports of the advanced corpus
  servers of NeoForge 1.21.1, 26.1.2 and Forge 47 gain Carpet's two lines alone (its capture skipped, its line redirect
  left out with it), and the main corpus servers of NeoForge 1.21.1 and Forge 47 report the same as before; with
  Carpet's `chainStone` on (its `carpet.conf`), a piston a scarpet app places to push a chain threw before SEAM-2 on
  NeoForge 1.21.1 and pushes it after, there and on Forge 47. A local NeoForge 1.21.1 advanced corpus server with
  Moonlight's NeoForge build in place of its Fabric build, beside Carpet's, starts; the resolver isn't rewritten, the
  report names Moonlight's mixin in its environment and on each of Carpet's and the test mod's seven hooks, and only
  the test mod's `vanilla-piston` check (its hooks finding nothing, as they should) and its json loader conditions
  check (Moonlight's NeoForge build has a mixin of NeoForge's conditions) fail beyond CORPUS-113's.

## 2026-11-11: Known limits explained in the report (SPAWN-1, SCREEN-2, REG-13)

- Three failures no generic change can fix now say so where they show, with what to do and their finding, instead of
  "the mod needs an update" or the platform's exception alone. Core's `KnownLimits` is a short table of them: a
  pre-flight finding matches by the platform and its message, an entrypoint's failure by the class and message of its
  root cause. The line is added after the suggestion of a finding that leaves its hook out or disables its mod, never a
  warning (a `@Group`'s member that didn't apply while its group did), and after the failure's cause in the report,
  the log and the loading warnings. Nothing loads or is left out differently.
- **SPAWN-1** (P1, known limit): NeoForge and Forge make vanilla's `Mob.checkSpawnRules` and `checkSpawnObstruction`
  inside their own spawn position event's hook, so Architectury's spawner and world generation spawn hooks, and Friends
  and Foes' world generation one, are left out on every version: "Known limit: NeoForge and Forge run spawn checks
  through their own event, so Fabric hooks of those checks can't apply; use the mod's NeoForge or Forge build
  (SPAWN-1)".
- **SCREEN-2** (P1, known limit): Forge 65 and 66 draw the screen in `ForgeLayerInstance.drawScreen`, which reads the
  screen itself, so Architectury's, FancyMenu's and SpruceUI's wrappers of the screen's render call are left out there
  (on Forge 61 and 64 Architectury's and FancyMenu's apply at Forge's static hook, HOOK-2): "Known limit: Forge draws
  screens through its own layer code, so wrappers of a screen's render call can't apply; use NeoForge or the mod's
  Forge build (SCREEN-2)".
- **REG-13** (P1, known limit): Forge's registries tell entries apart by equality, so Wover Story's two equal
  point-of-interest types fail its main entrypoint on Forge 66, two objects by the identity hashes Forge's message
  gives (one object registered under two names, the same hash twice, gets no hint): "Known limit: Forge's registries
  take two equal entries for one, so the mod's second one can't be registered; use NeoForge or the mod's Forge build
  (REG-13)".
- Verified: core's tests (`KnownLimitsTest`, a case per limit, a warning, one object registered twice and lines that
  aren't one; `PipelineTest`, a left-out spawn check hook's line), CI's script tests and the mixin inventory. On a
  local NeoForge 1.21.1 corpus server Architectury's three spawn hook lines and Friends and Foes' one end with
  SPAWN-1's line, in the translating launch and the cached one; the run's checks pass, and its mods loaded and
  disabled (140 and 1) are the release run's.

## 2026-11-11: Fabric HUD layers added in `Gui`'s constructor drawn on NeoForge 1.21.1 (HUD-7)

- **HUD-7** (P2), fixed: vanilla's `Gui` constructor builds its two HUD layer stacks, then reads its root stack, where
  Fabric mods add their layers to a stack they capture (Apoli's resource bars, Origins 1.13). NeoForge 21.1 builds each
  stack as a layer manager of its own and never makes that read, so pre-flight left such hooks out. NeoForge 1.21.1's
  in-game mod adds a seam for the read, holding vanilla's stacks as the constructor holds them there, and calls it as
  NeoForge's constructor adds vanilla's first stack to its HUD, telling NeoForge's stacks by the layers they hold;
  pre-flight points the hooks at it. Each layer a hook adds becomes a layer of NeoForge's stack, before NeoForge's first
  layer of the vanilla layer after it, under the stack's condition, and NeoForge's layers and its mods' keep NeoForge's
  order. A vanilla layer a hook takes out or replaces isn't drawn: NeoForge's layers for it draw nothing, under their
  names, and a replacement is drawn where it was. Where NeoForge's constructor doesn't add its stacks as Fabricated
  knows them, the hooks run as the constructor ends and the report names the layers they added, which aren't drawn;
  nothing fails.
  Mixin injects at a field access in a method another mixin merged only from a mixin of higher priority, so the seam's
  mixin has the lowest and pre-flight checks it. Pre-flight makes the seam anew on each read of `Gui`, as mods are
  translated in parallel, and marks every method Fabricated's mixins add as merged, so a selector matching any number
  of methods leaves them out, as Mixin does. NeoForge 1.21.11 and 26.x have no such stacks: vanilla dropped them in
  1.21.6. NeoForge 1.21.1's test mod adds a layer as Apoli does and replaces vanilla's demo overlay layer
  (`neoforge-client-hud-vanilla-layer`).
- Verified: the core tests, CI's script tests and the mixin inventory; NeoForge 1.21.1, 1.21.11 and 26.1.2 build (26.2
  and 26.3 don't build locally, as before). Locally on NeoForge 1.21.1 the client passes every check, the new one among
  them, with and without Fabric API; the advanced corpus client applies Apoli's hook at the seam, builds its HUD and
  passes the check, then waits on Origins' screen, as before (CORPUS-66); the server passes. A NeoForge 26.1.2 client
  passes, the check skipped there; after the fixes the NeoForge 1.21.1 client and server pass again, the replacement's
  check included. With the stacks never found (a scratch build), the client runs, the test mod's check fails as it
  should, and the report names the layer each stack lost.

## 2026-11-11: Hooks at a method the platform replaced moved to its own (STRUCT-1), Fabric Loader's server hook on every platform (HOOK-4)

- **STRUCT-1** (P1), fixed: YUNG's API's and Friends and Foes' entity processing hooks vanilla's private
  `StructureTemplate.placeEntities`, which NeoForge, Forge 47 and Forge 52 replaced with `addEntitiesToWorld(level, pos,
  settings)` and Forge 61 to 66 with a `placeEntities` taking the settings in the pivot's place; pre-flight left the
  hooks out on every version, so the mods' structure entity processors never ran. Where vanilla's classes show a private
  method the platform replaced with a private one of its own, called once in the place of vanilla's one call, an
  `@Inject` at that call moves to the platform's call, and one at the method's start to the platform's method, its
  handler given vanilla's parameters as vanilla's call read them (from the settings, through their field getters); one
  at its end only where the platform's method returns where vanilla's does. Hooks sharing state move together or not at
  all. Other injectors there stay out, the report saying why: Porting Lib's port of the platform's own entity
  processing, which the platform runs, and Friends and Foes' wrapper of a structure mob's spawn in the method's lambda
  on NeoForge and Forge 47. The rule also serves methods a platform gave another parameter: Carpet's hopper counters and
  FrozenLib's ejection guard at the start of Forge 47's `HopperBlockEntity.ejectItems` apply, where they were left out;
  a hook at the end of `ejectItems`, which returns first where Forge's insert hook took the items, stays out.
- **HOOK-4** (P2), fixed: Fabric Loader's `Hooks.startServer`, which owo-lib's registry freeze follows, was pointed at
  NeoForge's `ServerModLoader.load(boolean)` alone; it now maps to NeoForge 21.1's and Forge's `load()` too, so owo
  freezes after the entrypoints on every dedicated server.
- The test mod hooks `placeEntities` as those mods do (`structure-entity-hooks`) and Fabric Loader's server hook as owo
  does (`loader-server-hook`), on every platform's servers.
- Verified: core's tests (`MixinPreflightTest`, a case for each), CI's script tests and the mixin inventory; NeoForge
  1.21.1, 1.21.11 and 26.1.2 and Forge 47, 52, 61, 64, 65 and 66 build. Locally the servers of NeoForge 1.21.1 and
  Forge 47, 52 and 66 pass both checks, their other checks as before; on the NeoForge 1.21.1 and Forge 47 advanced
  corpus servers YUNG's API's three hooks apply, and on Forge 47's corpus server Friends and Foes' three and owo-lib's
  freeze, Porting Lib's four staying out with the reason, those runs' other checks as before. For the end rule: core's
  tests (a case with the hopper's early return), CI's script tests and the inventory; Forge 47 builds, and on its
  advanced corpus server Carpet's and FrozenLib's `ejectItems` hooks apply, its other report lines and checks as before.

## 2026-11-11: More of Fabric mods' interface mixins applied on Forge 47 (INTERFACE-2), hooks sharing a ThreadLocal left out together (ITEM-2)

- **INTERFACE-2** (P1), fixed: Forge 47's Mixin (0.8.5) applies no injector in an interface mixin, and Fabricated
  applied only an `@Inject` at `HEAD`, `RETURN` or `TAIL` there (INTERFACE-1). It now also applies an `@Inject` at a
  call or a field access, shifted before or after it or not, capturing the locals Mixin works out there; a `@Redirect`
  and MixinExtras' `@WrapOperation` of a call; and a `@ModifyConstant`; each with the target's parameters and
  MixinExtras' `@Local` where Mixin takes them, as Mixin applies them on Forge 52 and 61 to 66, whose Mixin (0.8.7)
  applies these itself. Pre-flight checks such a handler as it checks a class mixin's injector. Origins' armour
  restriction, owo-lib's recipe remainders, Carpet's, ServerCore's and Wilder Wild's hooks apply on Forge 47; Porting
  Lib's custom light and redstone and reach-entity-attributes' reach hooks stay left out, Forge 47 having replaced the
  calls and the constant they hook. Other injectors, slices, `@Coerce` and `@Share` in an interface mixin stay left out
  there, the report saying why. A `@WrapOperation` applies after the other handlers and wraps a call another one
  replaced, as MixinExtras chains them, and a second `@ModifyConstant` of a constant modifies it first, as Mixin does; a
  second `@Redirect` of a call, or a `@Local` the locals there don't tell, leaves the handler out there with a warning
  instead of failing the class, and the locals handlers are given leave out Fabricated's own temporaries. A `@Constant`
  class a cast or an instanceof check names is left out, where it made a class that didn't verify.
- **ITEM-2** (P2), fixed: Fabric API's recipe remainder mixin applied two of its four handlers on Forge 52, and since
  INTERFACE-2 on Forge 47, Forge having replaced the calls of the other two: the two applying hand a stack's remainder
  over through a `ThreadLocal`, which put Fabric's default remainder over a Forge item's own in crafting. A failing
  injector now takes with it the injectors of its mixin that share a `ThreadLocal` of the mod's that one of them stores
  into, each only where its own failure, under its own `require`, would leave it out: one whose failure would disable
  the mod stays, the report saying so. A `ThreadLocal` is stored into where its value, followed on the stack and through
  the locals, is set or removed. A config's plain static field, or a `ThreadLocal` the injectors only read (Fabric API's
  fluid render hooks), groups nothing.
- Forge 47's test mod has an interface mixin into `Container` with each of these, checked by
  `forge-legacy-interface-inject`, `-redirect`, `-wrap-operation` and `-constant`.
- Verified: core's tests (`InterfaceInjectsTest`, a test per kind), CI's script tests and the mixin inventory; Forge 47
  builds. Locally on Forge 47 the server and client parts pass, the four checks among them; the advanced corpus server
  leaves out 4 interface hooks where the release's left out 12, and the corpus server 6 where it left out 9, every other
  hook left out, mod disabled and entrypoint failing as in the release's runs. With ITEM-2 (`MixinPreflightTest`, a case
  for each), Fabric API's `captureStack` and `getStackRemainder` alone join what is left out: on Forge 47's advanced
  corpus server (169 to 171) and corpus server (99 to 101), and on Forge 52's corpus server (52 to 54, from the
  release's run); Forge 52's server part passes. Core's tests also cover the chained handlers, the `@Local`s left out,
  the class constants, a partner kept, one requiring nothing and the value followed; with those, Forge 47's server part
  passes again, and its advanced corpus server leaves out the same hooks, disables the same mods and fails the same
  entrypoints.

## 2026-11-11: Pre-flight's bridges for a supertype and a static handler, instanceof constants, a plugin's own choices

- **LAMBDA-11** (P1), fixed: JEI's and owo-lib's char typed hooks take the `GuiEventListener` vanilla's
  `KeyboardHandler.charTyped` lambdas take, which NeoForge 21.1's, Forge 47's and Forge 52's pass as a `Screen`; they
  were left out. Pre-flight's bridge passes a parameter of the platform's method to a handler taking a supertype of it,
  where the handler takes exactly what vanilla's method takes (by its selector's descriptor, inline or the refmap's, or
  vanilla's method of that name), as Fabric's Mixin requires.
- **LAMBDA-12** (P1), fixed: Forge 47's Mixin refuses a static `@Inject` handler on a method that takes `this`, which
  Fabric's Mixin calls without it; Architectury's screen click and release hooks, which name their lambda twice, were
  left out. Such a handler gets a bridge taking `this`.
- **PRE-29** (P2), fixed: pre-flight refused a `@ModifyConstant` of an `instanceof`, whose handler takes the object and
  the class, and left Lithium's collision context mixin out on every platform. It takes the two shapes Mixin takes where
  Mixin finds an `instanceof` for the constant, and leaves out a mixin whose class constant Mixin finds as a cast, which
  it refuses, or as an instruction the handler doesn't fit; it counts a cast and an `instanceof` among a class's
  constants, as Mixin does.
- **LEAVE-4** (P3), fixed: the mixins a config's own plugin turns down, as Mixin asks it which to apply, are listed
  apart from those pre-flight left out and not counted in the mod's row: Pehkui's version-specific mixins, most of its
  164 to 220 lines a run on 1.20.1 and 1.21.1. Nothing asks a plugin anything: translation makes it hand Fabricated the
  answers it gives Mixin, and turn down, whatever it answers, a mixin pre-flight left out whole, which stays listed for
  Mixin to ask about. That mixin is an empty interface in the translated jar, so it applies nothing where Mixin applies
  it all the same: every mixin of a config whose plugin fails to load, or one whose plugin another jar's copy serves.
- Forge's in-game mod writes the report once the Fabric entrypoints have run, failures or not, as NeoForge's does as
  loading completes: a client whose mods all started kept discovery's report, from before the plugins answered.
- The shared test mod checks each on every platform's server runs: a handler taking the `Property` vanilla's chiseled
  bookshelf lambda takes (bridged where NeoForge's recompiled game, 21.11 and later, takes a `BooleanProperty`), a
  static handler, an `instanceof` constant, and two mixins pre-flight leaves out in its plugin's config, one the plugin
  turns down; a broken test mod's plugin fails to load, and the mixin pre-flight left out of its config applies nothing.
- Verified: core's tests, CI's script tests and the mixin inventory; NeoForge 1.21.1, NeoForge 26.1.2, Forge 47 and
  Forge 66 build. Locally the new checks pass on the NeoForge 1.21.1, Forge 47 and Forge 66 servers. Against the release
  run (42805036593), the left-out sections change only as these findings say: the NeoForge 1.21.1 corpus client lists
  74 lines instead of 82 (JEI's and owo's char typed hooks, Lithium's, and ImmediatelyFast's `MixinGL11`, which its
  plugin turns down, gone; the test mod's one added), the Forge 47 corpus client 173 instead of 184 (Architectury's four
  mouse hooks gone too), and Pehkui's lines on the advanced server fall from 188 to 3 on NeoForge 1.21.1 and from 132 to
  9 on Forge 47, each left one its plugin applies there.
- Verified with those mixins inert, the constants' instructions checked and vanilla's types required: core's tests, CI's
  script tests and the mixin inventory; NeoForge 1.21.1 and Forge 47 build, and their server parts pass, but for Forge
  47's four interface mixin checks (INTERFACE-2), whose test mixins the forge-legacy branch doesn't have yet. On both
  servers Mixin logs the broken test mod's plugin failing, mixes the inert mixin into `MinecraftServer`, and the server
  starts. Forge 47's advanced corpus server keeps Pehkui's 9 left-out lines and the 79 mixins its plugin leaves out;
  its corpus server applies Lithium's two `instanceof` hooks.

## 2026-11-11: Fabric's conditional overlays on the packs of mods built for both loaders (PACK-12)

- **PACK-12** (P0), fixed: with Fabric API, a NeoForge mod's built-in pack declaring both loaders' conditional overlays
  (Tectonic's) stopped the server loading its data packs (#400). Fabric API's hook on the reading of a pack's metadata
  replaced the list NeoForge adds its `neoforge:overlays` to with an immutable one, and on 26.x failed the whole pack on
  a `fabric:overlays` naming a condition nothing registers (Terralith's, Tectonic's). The plans leave that hook out on
  NeoForge and Forge 52 and 61 to 66, and the in-game mod applies `fabric:overlays` with upstream's conditions: not for
  a pack declaring NeoForge's own, which keeps those, and a section that can't be read is left out with one warning
  naming the pack. On NeoForge 26.x a Fabric mod whose `pack.mcmeta` can't be read loses its pack with NeoForge's own
  error, where it stopped every pack loading.
- New checks: the test mod reads a native-like pack, two unreadable ones and a Fabric one through the game's pack
  metadata with Fabric API (`pack-overlays`, `forge-pack-overlays`, `pack-overlays-warned`), and a NeoForge run has a
  Fabric mod whose `pack.mcmeta` isn't JSON (`server-unreadable-pack`).
- Verified: core's unit tests (566) and CI's script tests; the mixin inventory on all three branches. NeoForge 1.21.1,
  1.21.11 and 26.1.2 and Forge 52, 61, 64, 65 and 66 built locally, their `server-fapi` runs passing; the new check
  failing on NeoForge 1.21.1, 1.21.11 and 26.1.2 with the jars before the fix; servers with Fabric API, Terralith and
  Tectonic starting on NeoForge 1.21.1, 1.21.11 and 26.1.2, Tectonic's built-in pack with NeoForge's overlays; the hook
  standing down beside Forgified Fabric API (`server-coexist`, NeoForge 1.21.1 and 26.1.2); Forge 47 building. NeoForge
  26.2 and 26.3 compiled against their games with javac.

## 2026-11-11: Loot pools a Fabric mod makes with vanilla's constructor (LOOT-3)

- **LOOT-3** (P2), fixed: BCLib's loot pool mixin makes pools with vanilla's `LootPool` constructor, which Forge 47
  replaces with one taking a `String` name too and NeoForge with one taking an `Optional<String>`, so on Forge 47 the
  pools BetterNether adds through BCLib, its piglin bartering table's among them, weren't added. A Fabric mod's call of
  vanilla's constructor now calls the platform's with no name, as the platform's builder does, the report noting it,
  and a widener line naming vanilla's opens the platform's. Forge 52 and 61 to 66 keep vanilla's constructor. The class
  passes now rewrite the overlay's copy of a class where translation rewrote one, the copy that loads. The test mod
  makes a pool with vanilla's constructor, compiled against a stand-in of it (`vanilla-loot-pool`, every NeoForge
  version and Forge 47).
- The linkage check now reports a game constructor a mixin calls that the platform lacks.
- Not LOOT-3: on 1.21.1 BetterNether's bartering table isn't built on any loader, Fabric's included: BCLib 21.0.13
  looks for the table builder's pools as a `List`, which 1.21.1's builder keeps in an `ImmutableList.Builder`.
- Verified: core's tests, CI's script tests and the mixin inventory; NeoForge 1.21.1, 1.21.11 and 26.1.2 and Forge 47,
  52, 61 and 66 build (NeoForge 26.2 and 26.3 don't build locally, on main as it is either). Locally the Forge 47 advanced
  server passes its 98 checks with no "ERROR building loot table" or "Unable to building bartering table" line, BCLib's
  call noted in its report; the NeoForge 1.21.1 advanced server passes the new check, failing only CORPUS-113's; the
  NeoForge 26.1.2 advanced server passes its 75 checks; the Forge 52 and 66 server runs pass all their checks.

## 2026-11-10: CurseForge's changelog is the release's notes

- **CurseForge's changelog** is now the GitHub release's text after its title: the notes in `docs/releases/<tag>.md`,
  whose `# ` title must name the version, with the commits the jars were built from and their checksums. It was this
  file's entry naming the version, a record of the work rather than notes for players. CONTRIBUTING's release steps
  say so.
- Verified: CI's script tests (`test_curseforge.py`, the title rule among them) and the script's dry run of the
  v0.6.0-beta.2 notes as the release workflow writes them.

## 2026-11-10: A dropped connection read as a race of Polymer's and Fabric API's (NET-14)

- **NET-14**, not Fabricated's: the Forge 47 advanced client lost its connection as it joined, when a custom payload
  reached the play handler before Fabric API's networking addon was set. Polymer lets the client play before the
  server's play handler exists, the handler takes payloads from early in its constructor, and Fabric API makes its addon
  at the constructor's end. Fabric 1.20.1 runs the same code (read in the jars, not run there). No change.
- Verified: a local Forge 47 advanced client with a scratch diagnostic of each payload's handler held its connection,
  joined its world and waited on Origins' screen, as on Forge 52; the run before it, without the diagnostic, lost its
  connection.

## 2026-11-10: Point-of-interest holders a Fabric mod stores kept as the platform's types (POI-4)

- **POI-4** (P0), fixed: BCLib puts vanilla's holders into the map of point-of-interest types by block state, which
  Forge 47 keeps by type, so a barrel placed in world generation stopped the Forge 47 advanced client. Forge 47's
  in-game mod has the field hold a view of Forge's map whose writes store a holder's type, so every reader, Forge's
  own included, finds Forge's values. Forge 47's test mod stores a holder as BCLib does (`forge-legacy-poi-holder`).
- **LOOT-3** stays open: repairing a mod's own call of a constructor Forge changed needs a pass Fabricated doesn't have.
- **NET-14** (open): past POI-4 the Forge 47 advanced client joins its world and loses its connection, a custom
  payload reaching a play handler without Fabric API's networking addon.
- Verified: CI's script tests and the mixin inventory; Forge 47 builds. Locally on Forge 47 the advanced client's
  integrated server generates its world and passes its checks; the advanced server, the server and client parts and
  the server corpus pass, pre-flight leaving Lithium's replacement of the map out (POI-2).

## 2026-11-10: What the natively shipped Fabric API modules' wideners open, opened (BIOME-6)

- **BIOME-6** (P0), fixed: BCLib sets a final field of `BiomeGenerationSettings` without `@Mutable`, which works on
  Fabric because Fabric API's biome module's access widener makes it mutable. Forge 47 ships that module natively,
  without the widener, so BetterEnd's biome features stopped the Forge 47 advanced corpus. Forge 47's in-game mod now
  has an access transformer with what the native modules' upstream wideners open (the biome module's and the particles
  module's; the other five have none), but `Biome`'s climate field, which Forge 47's coremod needs private. Forge 47's
  test mod sets the field as BCLib does (`forge-legacy-widened-access`).
- **POI-4** (open): BCLib puts vanilla's holders into the map of point-of-interest types by block state, which Forge 47
  keeps by type, so a barrel placed in world generation stops the game. **LOOT-3** (open): BCLib's loot pools, made with
  vanilla's constructor, which Forge 47 changed, aren't built.
- Verified: CI's script tests and the mixin inventory; Forge 47 builds. Locally on Forge 47, with MODIFIER-3, JAVA-1
  and REMAP-5, the advanced server starts with every check passing, and the advanced client's integrated server creates
  its world, then stops on POI-4; the server and client parts pass.

## 2026-11-10: Turned-off Forge modifiers kept apart, mods built for a newer Java disabled, record component names on SRG (MODIFIER-3, JAVA-1, REMAP-5)

- **MODIFIER-3** (P0), fixed: MODIFIER-2 made each of a Fabric jar's Forge biome modifiers Forge's `forge:none`, one
  object, so YUNG's Extras' three put it under three names and Forge 47's and 64's registries refused the second. Each
  is now Forge's `add_features` into no biome, a new object for each file. Forge has no structure modifier that changes
  nothing but `forge:none`, so a Fabric jar's Forge structure modifiers stay as they are (MODIFIER-4, open).
- **JAVA-1** (P0), fixed: Ledger's 1.20.1 jar is built for Java 21, and Mixin raised `LivingEntity` to its mixin's
  class version, which Forge 47's Java 17 can't load. A Fabric mod whose entrypoint classes, or the mixins of a config
  without a plugin, are of a newer Java than the game's is now not loaded, with the Java it needs.
- **REMAP-5** (P1), fixed: Intermediary gives a record component's field and its accessor one name, which SRG names
  apart, so Bobby's accessor of `OptionInstance$IntRange` kept its intermediary name on Forge 47 and its entrypoint
  failed. A selector's descriptor now picks the member where the name alone maps to two.
- **BIOME-6** (open): BCLib sets a final field of `BiomeGenerationSettings` that Fabric API's biome module's access
  widener opens on Fabric, and Forge 47's native module doesn't; it now stops the Forge 47 advanced corpus.
- Verified: the core unit tests (558); CI's script tests and the mixin inventory; Forge 47, 52 and 64 build. Locally a
  Forge 64 advanced server starts, failing only the ingredient checks (CORPUS-114); the Forge 47 advanced server, with
  Ledger disabled, and client, with Bobby's accessor applied, load their registries and create their worlds, then stop
  on BIOME-6; a Forge 52 advanced server is as before.

## 2026-11-10: The v0.6.0-beta.2 release notes and version

- **Fabricated 0.6.0-beta.2** adds Minecraft 1.21.1 on Forge (Forge 52), runs one test suite on every loader and
  Minecraft version, and fixes what Fabric mods with deep hooks met on Forge. Its notes,
  [`docs/releases/v0.6.0-beta.2.md`](https://github.com/cmdralph/Fabricated/blob/main/docs/releases/v0.6.0-beta.2.md),
  say what changed since v0.6.0-beta on each platform, give Fabric's renderer API by platform, the support matrix with
  what CI gates where, upgrading and the known limits.
- **Version 0.6.0-beta.2** in `gradle.properties`, as the release workflow requires of every branch. The jars carry the
  full version: `fabricated-neoforge-0.6.0-beta.2+mc<minecraft>.jar` (in v0.6.0-beta
  `fabricated-0.6.0+mc<minecraft>.jar`) and `fabricated-forge-0.6.0-beta.2+mc<minecraft>.jar`. README's status, branch
  table (Forge 52 on `forge-legacy`) and build example, ARCHITECTURE and CONTRIBUTING's release steps (the workflow's
  modes, its eleven jars, CurseForge) say so.
- **`COMPATIBILITY.md` matches CI for the release:** Forge 1.21.1's column follows `ci/runs.tsv` (its plugin hosts,
  Sodium's renderer, the difficult mods and the corpora); login queries, OneConfig with PolyPlus and Continuity on
  Forge read as unchecked, and Forge's energy as unbridged; the support matrix shows the loader and Minecraft versions
  each jar requires; the Forge section describes CI as it runs.
- **This file's headings and entries** no longer name the passes' task numbers.
- **Verified:** CI's script tests and the mixin inventory; every relative link in the notes and the READMEs resolves on
  the branch it is published from.

## 2026-11-10: Cleanup: dead code and duplicated helpers in core and the loaders

- **Smaller, same behaviour:** core's main code went from 33,704 to 33,646 lines and the loaders from 5,388 to 5,340
  (`loader/neoforge` 1,818 to 1,747, `loader/forge-shared` 2,610 to 2,540, `loader/common` 960 to 1,053 as it now holds
  what both took from it). Gone: members, a parameter and record components nothing used on any branch, an unused
  install overload and import in the loaders; merged: the helpers `LibraryAdapters` copied from `LibraryBridges`, the
  annotation attribute removal two repairs each had (`Annotations.remove`), the unique field two repairs built alike,
  and the mods.toml reading `NeoForgeMods` and `ForgeMods` repeated (`PlatformMods`, in `loader/common`); comments that
  named moved or renamed code, or sat above the wrong member, fixed. Fabricated's public API (`docs/API.md`) is unchanged.
- Verified: the core unit tests (556, as before, none removed), CI's script tests and the mixin inventory; NeoForge
  1.21.1 and 26.1.2 build, and with this branch synced into `forge-legacy` and `forge`, Forge 47, 52 and 66 build.

## 2026-11-10: A Fabric jar's Forge biome modifiers turned off; the Forge 52 advanced server starts (MODIFIER-2)

- **MODIFIER-2** (P0), fixed: YUNG's Extras' Fabric jar carries its Forge build's biome modifiers, which Forge applies
  beside what the mod's Fabric code adds, so its desert decorations went in twice and Biomes O' Plenty's lush desert
  stopped chunk generation. A Fabric jar's Forge biome and structure modifiers are now turned off on every Forge
  version, as its NeoForge ones are (MODIFIER-1); a Forge mod's own stay as they are.
- Verified: the core unit tests; Forge 52 and 66 build. Locally the Forge 52 advanced server starts, failing only the
  resource loader's `/reload` check, in Wover's tag handler as on NeoForge 1.21.1 (CORPUS-113); the Forge 52 advanced client joins its world, its HUD
  layer check passing with Apoli's hook applied, and then waits on Origins' origin screen, as on NeoForge 1.21.1. A
  Forge 66 advanced server starts with ACC-6's accessors, failing only checks that failed before.

## 2026-11-10: A retyped field's accessor for other mods' calls; REG-14 on every Forge version (ACC-6)

- **ACC-6** (P0), fixed: Forge retypes a chunk generator's features field, and Wover's generator module calls its
  biome module's accessor of it with vanilla's type, which only that module's own calls followed: the Forge 52
  advanced server and client stopped creating their levels. Such an accessor keeps a method of vanilla's type for
  other mods' calls; each mod is still translated on its own.
- **REG-14** now runs on Forge 47 and Forge 61 to 66 too.
- **CI-13** (CI only), fixed: the parts' install of Mesa's EGL library is stopped and tried again when it hangs on the
  package mirror, where one had held a part for 25 minutes.
- Open: YUNG's Extras' Fabric jar carries its Forge build's biome modifiers, which Forge applies beside what the mod's
  Fabric code adds, so desert decorations go in twice and Biomes O' Plenty's lush desert stops chunk generation
  (MODIFIER-2): the Forge 52 advanced server and client stop there next. Drawing a Fabric mod's HUD layers on NeoForge
  21.1 (HUD-7) takes a pre-flight repair and a NeoForge bridge; not in this release.
- Verified: the core unit tests, CI's script tests and the mixin inventory on every branch; Forge 47, 52, 61 and 66
  build. Locally the Forge 52 advanced server and client create their levels, where they stopped before; the Forge 47
  and Forge 66 server parts pass, every check of their runs.

## 2026-11-10: Forge 52's advanced corpus stops: Apoli's HUD layers, a registry value a mod changes (HUD-6, VANILLA-4, REG-14)

- **HUD-6** (P0), fixed: Forge 52 keeps the HUD layers vanilla's `Gui` adds by name and fills vanilla's lists only as
  the constructor ends, so Apoli, which adds its HUD to such a list there, stopped the client. On Forge 52 the lists
  now hold their layers as vanilla's do, and what a Fabric mod puts in them is drawn in Forge's order.
- **VANILLA-4** (P1), fixed: a hook a Fabric mod places at every read of a field, or every call, that vanilla makes
  once ran again where a platform's patch repeats it on the same path, as Forge 52's `Gui` constructor reads its layers
  twice; pre-flight pins such a hook to vanilla's place.
- **REG-14** (P0), fixed: Moonlight changes the leatherworker's point-of-interest type after it is registered, and
  Forge's registry, which finds its values by their equality, lost it: the Forge 52 server stopped saving its new
  world. Forge's maps are brought up to date before Forge takes a registry's snapshot.
- Open: Wover's generator calls an accessor of Wover's biome module for a field Forge retypes, which only that module's
  own calls follow (ACC-6): the Forge 52 advanced server and client stop next creating their levels. On NeoForge 21.1
  Apoli's HUD hook is left out, as NeoForge builds the HUD another way (HUD-7). Forge 61 to 66 have no such layer
  lists.
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 52 builds. Locally a Forge 52
  client with the test mods passes every check, the new HUD layer check among them; the Forge 52 advanced client gets
  past its HUD with Apoli's hook applied once, and the advanced server saves its world's data, both then stopping on
  ACC-6; the regular Forge 52 server part passes, every check of its six runs (Forgified Fabric API has no Forge
  52 build).

## 2026-11-10: What stopped a corpus run, and two corpus checks that aren't Fabricated's (CI-12, CORPUS-114, CORPUS-113)

- **CI-12** (CI only), fixed: the digest CI prints for a corpus run that failed or is informational now opens on what
  stopped the game: CI's reason, a crash report, or, for a game that didn't start, the console's last exception chain,
  and it leaves out exceptions logged at debug level. The Forge 47 advanced client's digest had ended on a harmless
  probe of the MixinExtras version, while the real stop, Mixin's failure on FrozenLib's gravity hook, was only on the
  console.
- **CORPUS-114**, not Fabricated's: with Polymer, the Forge 66 advanced server failed two of the test mods' checks that
  ingredients go over the network. Polymer's ingredient codec needs the packet context Fabric API sets only while a
  packet is sent, and the checks write their ingredients outside a packet, where Polymer fails on Fabric too. A real
  connection has the context.
- **CORPUS-113**, not Fabricated's, is also the fourth round's NeoForge 1.21.1 advanced server failure: `/reload` fails
  in WorldWeaver's biome tags, as on Fabric, so the resource loader's listener doesn't run a second time.
- Verified: CI's script tests, with a new one for the digest; locally, a Forge 66 server with the advanced corpus and
  one with Polymer alone fail the same two checks on Polymer's codec, and a NeoForge 1.21.1 advanced server fails only
  the `/reload` check, in WorldWeaver's code.

## 2026-11-10: Forge's fourth-round stops: Mixin's Guava, field initialisers, pack sources (LIB-3, PRE-28, PACK-11)

- **LIB-3** (P0), fixed: Fabric's Mixin carries Guava and Gson in its own package, and Wover's item API uses that Guava;
  Forge's Mixin carries neither, so on Forge 52 and 64 to 66 BetterEnd's, BetterNether's, BCLib's and Wover's
  entrypoints failed and the advanced servers stopped. A mod's references there now name the game's own Guava and Gson,
  where the running Mixin lacks them.
- **PRE-28** (P0), fixed: Forge's Mixin refuses a mixin whose field initialisers branch or store into an array, which
  Fabric's Mixin merges; Cobblemon's item renderer hook stopped the Forge 52 client. Pre-flight computes such a field's
  value in a method the mixin adds, which the initialiser calls, and leaves out a mixin it can't repair so.
- **PACK-11** (P0), fixed: FrozenLib's resource pack API left the client's pack sources immutable and Forge 61's own
  pack finders couldn't be added, which stopped the client; the fix NeoForge and Forge 47 had (PACK-1) now runs on every
  Forge version.
- Open: Wover Story's two point-of-interest types are equal, and Forge's registry takes them for one (REG-13); no
  generic fix. Forge 47's advanced client stopped on FrozenLib's gravity hook, fixed by PRE-26 since; the
  `MixinExtrasBootstrap` exception the digest shows is a harmless debug-level probe.
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 47, 52, 61 and 66 build. Locally a
  Forge 66 advanced server starts, where the fourth round's never did, with every Fabric entrypoint but Wover Story's
  running; a Forge 52 advanced client repairs Cobblemon's two mixins and applies the item renderer's, and its Fabric
  entrypoints run, before it stops on Apoli's HUD hook (open); a Forge 52 advanced server runs its entrypoints and then
  stops creating its world in Forge's registry snapshot (open); a Forge 61 advanced client joins its world and exits
  normally, every check passing, where the fourth round's stopped as it started.

## 2026-11-10: A startup and memory benchmark in CI

- **The benchmark:** each version's server part measures, in its run with Fabric API, what the JVM's threads allocate
  during Fabricated's discovery in the first launch (every Fabric mod translated) and in a second with everything
  cached, and the live heap once the server started, after a full GC. `ci/bench.py` compares them with their baselines
  in `ci/bench.tsv` and writes the table to the job's summary. A metric more than 10% over its baseline fails, unless
  the pull request records the new value there with its reason. Wall times are only reported.
- **CI-1:** Forge 52's run with the Fabric builds of Sodium and Iris gates now, having held on two extended runs in a
  row.
- Discovery's log line and the report's *Launch timings* also say what the JVM allocated meanwhile ("2702 ms, 894 MB
  allocated"); counting it takes about 2 ms of a NeoForge launch.
- NeoForge 26.2 and 26.3, which don't build locally, and every Forge version are recorded from CI's runs, where the
  local baselines of the other three held within 1%. Forge's runs launch once, so its cached allocation is only
  reported.
- Verified: the core unit tests, CI's script tests and the mixin inventory; the workflow with actionlint. Locally the
  Fabric API server ran three times each on NeoForge 1.21.1, 1.21.11 and 26.1.2 (1.21.1 four more times while choosing
  the metrics): the allocations held within 1% and the heap within 2%, and each run passed the comparison.

## 2026-11-10: FrozenLib's gravity hook on Forge 47 (PRE-26)

- **PRE-26** (P0), fixed: Forge's Mixin keeps a local among those it finds at a point after the local's scope has ended,
  where only same frames come between, so FrozenLib 1.9.3's `@Local double` at the first `Vec3.add` call in
  `AbstractMinecart.tick` found four doubles on Forge 47, where the method has one in scope, and a server with FrozenLib
  stopped. Pre-flight counts a `@Local` taken by its type among the locals Forge's Mixin keeps, and names the one in scope
  by its ordinal among them; where that can't be told and Mixin keeps more than one, the hook is left out.
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 47 builds. Locally, a Forge 47 server
  with Fabric API, FrozenLib, Origins, Carpet, Balm, GlitchCore and Polymer applies FrozenLib's gravity hook, which takes
  the gravity, and starts and stops normally (95 checks pass, none fails); the Forge 47 server part (7 runs, 407 checks)
  passes, none failing.

## 2026-11-10: Points of interest with Lithium, and mods mapping them themselves on Forge (POI-2, POI-3)

- **POI-2** (P1), fixed: Lithium's Fabric build replaces the platform's map of point-of-interest block states with a copy
  as the class loads, so on Forge every type registered later (Fabric API's helper's among them) was unknown to the
  game. Pre-flight leaves out a mixin that replaces a field the platform fills with its own object; Lithium loses only
  that optimization.
- **POI-3** (P0), fixed: on Forge 52 and 61 to 66, Friends and Foes and Moonlight failed to start ("is defined in more than
  one PoI type"): they map a type's states through vanilla's method, which Forge's registry has already mapped, as on
  NeoForge (POI-1). The same fix now runs on Forge.
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 52 builds. Locally the Forge 52 server
  corpus starts every Fabric mod and passes the object builder check; REG-6's check of Moonlight's registry fails (open).

## 2026-11-09: Forge 52's client corpus reaches its world: arrays in mixins, wildcard injectors (SUPER-2, WILD-1)

- **SUPER-2** (P0), fixed: SpongePowered's Mixin, which Forge runs, looks up the class of a mixin's call's owner as it
  binds the calls of a detached mixin or one in a hierarchy with mixins, and stops on an array's: MoreCulling's shape
  cache clones an array, and the Forge 52 client corpus stopped before its window. A mixin's calls of an array's methods
  name `Object`, which declares them, where SpongePowered's Mixin runs.
- **WILD-1** (P0), fixed: an injector selecting every method of its target (`method = "*"`) is judged in the methods
  Mixin scans, and its call is followed into the platform's hook: Balm's drag hooks, at a call Forge 52 moved into its
  own hook, stopped the client next.
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 52 builds. Locally, the Forge 52
  client corpus reaches its world and exits normally, 3 checks failing (the object builder's point of interest and
  REG-6's, open).

## 2026-11-09: The advanced corpus's left-out hooks on Forge: dimension changes, Apoli's tool check and constructor heads (PRE-24, PRE-25, CTOR-7)

- **PRE-24** (P1), fixed: Forge 47 moved `ServerPlayer`'s `changeDimension(ServerLevel)` into an override of the
  overload taking a teleporter, which `Entity`'s method calls; Carpet was disabled and five mods' dimension change
  hooks left out. An injector into an override the platform moved so goes to the overload's override.
- **PRE-25** (P0), fixed: Apoli's `@ModifyVariable` takes the second boolean in scope at `ItemStack.mineBlock` in
  `destroyBlock`, which Forge 47's patch leaves the only one there; Mixin injected nothing and a Forge 47 server with
  Origins stopped. Pre-flight now reports a modifier whose ordinal is past the locals Mixin can see, and gives it
  vanilla's local's ordinal where vanilla's code tells.
- **CTOR-7** (P1), fixed: on Forge 61 to 66, `CTOR_HEAD`, `HEAD` with a static handler, and a hook a repair moves into
  another constructor are marked unsafe, as Fabric's Mixin takes them (FrozenLib, ImmediatelyFast, Wover); a constructor
  point that finds nothing is reported missing (owo's, as on NeoForge).
- **PRE-26** open: FrozenLib 1.9.3's `@Local double` in `AbstractMinecart.tick` stops a Forge 47 server, whose Mixin
  counts locals past their scope.
- Not repaired, with the evidence in `roadmap.md`: the Forge 47 hooks at `StructureTemplate.placeEntities`, which Forge
  replaced with its own entity processing; the Forge 64 to 66 screen render wrappers, where Forge's call doesn't take
  the screen; piston stickiness, block breaking wrappers and item checks the platform asks its extensions instead.
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 47 and Forge 66 build. Locally, a
  Forge 47 server with Fabric API, Carpet, Origins, Balm, GlitchCore and Polymer starts and stops normally (95 checks
  pass, none fails), Carpet loaded and every dimension change hook and Apoli's applied; a Forge 66 server with FrozenLib
  3.0.3 and WorldWeaver applies FrozenLib's and Wover's constructor hooks and starts. The Forge 47 server part (7 runs,
  407 checks) and client part (2 runs, 142 checks) pass, none failing.

## 2026-11-09: ReplayMod 1.20.1 on Forge 47: the configs a mod adds from its code checked, its jar accepted (MIXCFG-1, SEC-11)

- **MIXCFG-1** (P0), fixed: pre-flight checked only the mixin configs a mod's metadata lists, so the eight ReplayMod adds
  from its code reached Mixin unchecked, and one of their hooks stopped a Forge 47 client. Translation reads the names
  a mod's code passes to `Mixins.addConfiguration` as constants and checks those configs as listed ones; the mod's
  call reads them as rewritten. A name the code computes is reported as unchecked.
- **SEC-11** (P2), fixed: SafeArchive accepts a directory's entry repeated with no content (ReplayMod 1.20.1's
  `assets/`); a repeated file, or a repeated directory entry with content, stays refused.
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 47 and NeoForge 1.21.1 build.
  Locally, a Forge 47 client with Fabric API and ReplayMod 1.20.1-2.6.23 loads ReplayMod and joins its world (61 checks
  pass, none fail), and Forge 47's client part passes.

## 2026-11-09: The advanced corpus's stops on Forge: FrozenLib, ReplayMod and Origins (ENUM-8, LOADER-6, MULTI-2, PLAT-7)

- **ENUM-8** (P0), fixed: FrozenLib's `@Shadow @Final @Mutable` of `MobCategory`'s values array made it non-final
  before Forge's enum extender, which finds the array only while it is final, ran; the Forge 61 server stopped as the
  enum loaded. Pre-flight drops `@Mutable` (and the shadow's `@Final`) from such a shadow or accessor, and the extender
  makes the array writable itself.
- **LOADER-6** (P0), fixed: SpongePowered's Mixin 0.8.6 and 0.8.7 (Forge 52, 61 to 66) give a config a mod adds by name
  alone no environment; ReplayMod's plugin adds most of its configs so, and every Forge 61 to 66 client stopped at
  launch. The mod's calls go to the overload that gives the default environment.
- **MULTI-2** (P0), fixed: a Fabric jar whose `mods.toml` is a placeholder for Sinytra Connector (Origins 1.10.2's) is a
  Fabric mod on Forge too; Fabricated's mod locator keeps it from Forge's mods-folder scan, where Forge refused the
  launch for the missing `connectormod`.
- **PLAT-7** (P0), fixed: past MULTI-2, Origins' nested MixinExtras Fabric jar, under an id Loom generated, loaded with
  its init config, which shadowed the platform's of the same name, and MixinExtras never started on Forge 47. A
  platform library's own jar with mixin configs isn't loaded, whatever its id.
- **MIXCFG-1** open: pre-flight doesn't check the configs a mod adds from its code; one of ReplayMod 1.20.1's stops a
  Forge 47 client once its jar is accepted, so SafeArchive keeps refusing its repeated `assets/` entry until then
  (SEC-11, open). Origins on a Forge 47 server stops next on Apoli's
  `@ModifyVariable` in `ServerPlayerGameMode.destroyBlock` (compatibility baseline).
- Verified: the core unit tests, CI's script tests and the mixin inventory; Forge 66 and Forge 47 build. Locally, a
  Forge 66 server with FrozenLib 3.0.3 starts with its mixin applied; a Forge 66 client with ReplayMod 1.21.11 applies
  its added configs and joins its world (54 checks pass, none fail); a Forge 47 server loads Origins 1.10.2 as a Fabric
  mod, and MixinExtras starts there.

## 2026-11-09: The Fabric builds of Sodium and Iris on Forge 52 (IRIS-2, FRAPI-13)

- **IRIS-2** (P1), fixed: pre-flight disabled Iris's Fabric build on Forge 52, whose vanilla `ParticleEngine.render`,
  deprecated, calls itself where Forge meant its overload taking a frustum, so IRIS-1's repairs found no overload to
  move Iris's particle hooks to. `OverloadRepairs.replacementOf` now takes, where a deprecated method calls none, the
  one method of its name taking its parameters and one more. Loaded, Iris overflowed the stack, as its particle pass
  calls vanilla's method: Forge 52's in-game mod points that call at the overload (`ParticleEngineRenderMixin`).
- **FRAPI-13** (P3), fixed: Sodium meshed Fabric block models on Forge 52 all along; the 1.21.1 renderer test model
  logged its terrain line only in vanilla's chunk section level, not in Sodium's. Of what of Sodium doesn't apply
  there, its model overwrites (left out by pre-flight) cost only speed, its hook into NeoForge's block entity walk has
  nothing to hook, and its window hooks miss only where Forge's early window is off (its driver workarounds).
- `client-sodium-fabric` runs on Forge 52, informational until it holds on two extended runs (CI-1). Verified locally: that run (58 checks passing, none failing) and the
  client part on Forge 52, `client-sodium-iris` and the client part on Forge 47, `client-sodium-fabric` on NeoForge
  1.21.1, the core unit tests and NeoForge 1.21.1's build.

## 2026-11-09: Fabric mods' own model loaders on Forge 52, and Forge 47's and Forge 61 to 66's own checks on it (MODEL-5, CI-8)

- **MODEL-5** (P2), fixed: Forge 52 failed a block model naming a Fabric mod's own loader, as Forge 47 did before
  CORPUS-92; Forge 47's model loader code serves it from `mc/forge-shared/1.20.1-1.21.1`, and the renderer test mod's
  key check asks each platform's forms (`FrapiPlatform`). The client's no-failed check gates on every forge-legacy
  version.
- **CI-8**: Forge 47's own checks and Forge 61 to 66's network ingredient, load condition and damage event checks run
  on Forge 52, shared in `mc/forge-shared` (through the shared `TestCompat` where 1.21.1 names things otherwise). They
  found NET-13 (P1, a Fabric mod's own ingredient and Fabric API's custom ones threw in Forge 52's network codec, as
  CORPUS-85 on Forge 61 to 66), DROP-1 (P1, Forge 52 took a dying entity's drops before Porting Lib's hook, as
  CORPUS-105) and ACC-5 (P1, no bridges of the fields Forge 52 replaced, as CORPUS-37 and CORPUS-94), each fixed with
  Forge 47's or Forge 61's code; the language file check needs no fix there. Open in CI-8: a brewing recipe and a
  recipe condition check in 1.21.1's APIs.
- Verified locally: Forge 52's and Forge 47's server and client parts, and Forge 66's server part, pass with 0 FAIL;
  without the fixes the Forge 52 runs fail the drop capture check and disable the test mod over its accessors.

## 2026-11-09: Forge 52 at parity, the security and robustness review

- **Forge 52 (1.21.1)**: ITEM-1, INTERACT-1, FRAPI-11, CFG-4, FUEL-2, LAMBDA-10 and PACK-10 fixed, HUD-5 closed (no
  fault), FLUID-4's hook moved to upstream's point. Most of the code is Forge 47's or Forge 61's, moved into
  `mc/forge-shared` rather than copied. Open: MODEL-5 (a Fabric mod's own model loaders) and CI-8 (test-mod checks not
  yet ported). Verified locally: Forge 47's and Forge 52's server and client parts pass with 0 FAIL.
- **Security**: SEC-6 (P1, a class claiming a huge attribute made ASM before 9.9 throw `OutOfMemoryError` out of
  discovery; now one mod is disabled), SEC-7 (an action waiting for the entrypoints that throws stops no other),
  SEC-8 (the no-network test sees method references and class literals, and scans the API), SEC-9 (CI's one
  non-GitHub action pinned to a commit), SEC-10 (P1 on NeoForge, a Fabric jar's `module-info.class` could stop every
  mod loading; it is left out, as Fabric's class path ignores it) and CACHE-4 (Forge's language provider jar was
  deleted from the cache every seventh launch). Open: CACHE-5 (old copies of jars left without Fabric Loader's API
  are never deleted). Each fix has a regression test; CACHE-4's was checked on a Forge 52 server run.

## 2026-11-09: Hooks at the start of a method NeoForge deprecated for an overload its class calls in its place (ARMOR-1)

- **ARMOR-1** (P1), fixed: Fabric API's armour renderers never ran on NeoForge 21.1. Their hook is at the start of
  `HumanoidArmorLayer.renderArmorPiece`, which NeoForge deprecated for an overload that `render` calls four times where
  vanilla's calls the method four times, and PRE-20 moved only the hooks at such a method's returns. A hook at its
  start now moves to the overload's start, through PRE-20's bridge, where the platform's class calls the overload in
  place of each of vanilla's calls of the method: both private, as many calls in the same methods, each inside as many
  loops. `ModelBlockRenderer.tesselateBlock`, which other classes call once per render type, doesn't qualify, so
  Indigo's hook there stays (FRAPI-5). The 1.21.1 renderer API test mod registers an armour renderer for a helmet an
  armour stand wears (`fapi-armor-renderer`). Read in the game jars, the rule holds for 2, 9 and 8 of the methods
  NeoForge 21.1, 21.11 and 26.1.2 deprecated so; Fabric API's injectors name only `renderArmorPiece`, while the
  Fabric builds of Sodium (1.21.11, 26.1.2) and Iris (1.21.11) CI pins get a hook each moved that ran nowhere before.
  Verified locally: the 1.21.1 client part (the armour renderer check failing without the change) and server part,
  the clients with Fabric API on 1.21.11 and 26.1.2, and those Sodium and Iris runs pass.

## 2026-11-09: Injectors into a method NeoForge deprecated for an overload (PRE-20), Biomes O' Plenty and Porting Lib's GUI utilities rechecked

- **PRE-20** (P2), fixed: pre-flight disabled Figura on the 1.21.1 advanced corpus client (extended run 42624614743).
  NeoForge 21.1 deprecated `HumanoidArmorLayer.renderArmorPiece` for an overload that also takes the limb animation's
  values, which its `render` calls instead; the old method only passes its parameters and six zeros on. Two of Figura's
  hooks there, taking the method's parameters, weren't moved, as the overload repair bridged one worked-out value only,
  and its hook at the method's return stayed on a method nothing calls. An `@Inject` handler taking a method's
  parameters now gets them from a bridge where the method passes them on in order followed by defaults, and an
  `@Inject` at the returns of a method the platform deprecated so, for a method it added, moves to the end of that one,
  as at a kept constructor's (CTOR-5). Verified locally: a 1.21.1 client with Figura and Fabric API loads it with the
  three hooks moved and reaches its world, and the 1.21.1 server part passes; no Fabric API injector moves by the new
  end rule on 1.21.1, 1.21.11 or (read in the jars) 26.x.
- **ARMOR-1** (P1, UNVERIFIED on real mods), opened: Fabric API's armour renderers never run on NeoForge 21.1, as their
  hook is at the start of that deprecated method. Moving hooks at a deprecated method's start is left out of PRE-20:
  Indigo's block renderer hook would draw Fabric models in each of NeoForge's per render type calls, where Fabricated
  draws them once (FRAPI-5).
- **CORPUS-22** and **CORPUS-93** rechecked against the mods CI ran: Biomes O' Plenty's Fabric build on 1.21.11 (NeoForge
  replaced the fluid tags on the eyes with its fluid types) and Porting Lib's GUI utilities on Forge 47 (Forge gathers
  the tooltip components itself) stay disabled; no generic repair keeps their hooks' meaning, and both have NeoForge or
  Forge builds (Biomes O' Plenty's, Create's). The corpus baseline's rows say so.

## 2026-11-08: The v0.6.0-beta release: nested jars bounded per launch (SEC-5), the ship criteria audited, the release notes, the runs that held on the release heads gated

- **SEC-5** (P3), reopened and fixed: the optimization pass closed it as won't fix, but the beta's stability bar asks
  that the limits on nested jars hold across all the jars of a launch (item 4), so the decision didn't stand. All the
  top-level jars of a launch now share one budget for what their nested jars extract to the cache, eight top-level jars'
  worth (8192 jars, and 4 GiB with the default `maxTotalUncompressedBytes`), and each keeps its own (1024 jars and that
  limit). A nested jar past either is rejected, the report naming the limit, and takes nothing from either; before, a
  rejected jar still counted against its top-level jar. The size is several times a large pack's: a top-level jar's own
  budget was already far above any mod's, Fabric API nesting one jar per module. `CandidateScannerTest` covers fourteen
  jars each within its own budget, of whose libraries the launch's takes twelve. SEC-5 moves to the top of
  `FINDINGS.md`.
- **The optimization pass on the Forge branches**, done: #317 into `forge` (`e36f420`) and #318 into `forge-legacy`
  (`b76710d`), synced from #316: the loaders on the lazy mapping table and the in-game mod found by its recorded hash,
  the discovery phases' timings in the report, CI-3 in their smoke scripts and CI-4's pins on Forge 61 to 66. Verified
  in PR runs 42529794259 and 42529805694 and extended runs 42529812463 and 42529814940: every job passed.
- **The ship criteria audited** against the release heads before this change (`main`'s extended run 42527530813, the
  Forge branches' above): every gate passed on every version, and no P0 or P1 is open. The informational runs' misses
  are the corpora's: on 1.21.1 the advanced client stays on Origins' screen (CORPUS-66) and the corpus client hung as
  mc-runtime-test stopped it (CORPUS-48, this run only; the run before passed), and the advanced server's `/reload`
  fails in Wover's code, on Fabric as here (**CORPUS-113**, new, open, not Fabricated's: read in Wover's source, its
  biome tags' handler drops the context the biome registry's bootstrap made once the tags first load, and a `/reload`
  loads the tags again without that bootstrap). Which informational targets become gates before the beta was the
  owner's call (criterion 2): each whose run passes two extended runs on the release heads, the rest shipping as known
  limits (the owner's decision).
- **The release notes** (`docs/releases/v0.6.0-beta.md`): what changed since v0.5.1-alpha on NeoForge, Forge 61 to 66
  and Forge 47, Fabric's renderer API by platform, upgrading and the known limits. `README.md`'s status says beta, and
  `ARCHITECTURE.md` the launch's budget.
- **Two extended runs on each release head**, every job passing: `main` 42533784185 and 42535987817 (on `6bda4de`),
  `forge` 42535034947 and 42536321030 (on `5ef9f3a`), `forge-legacy` 42534631585 and 42536323160 (on `a0a8f4b`).
- **The targets' runs that held on both are gates** (criterion 2, as the owner decided). On `main`: the client with
  Fabric API (every version), Sodium for NeoForge on 1.21.11, its 26.x run with Iris (whose log's checks were gates
  already), Forgified Fabric API and Sodium for NeoForge on 1.21.1's client, Continuity (every version), Forgified
  Fabric API's renderer (1.21.1, 26.1.2 and 26.2), Sodium and Iris for NeoForge with CI's shader pack (26.x), their
  Fabric builds with it (every version), Sodium Extra and Reese's Sodium Options next to Sodium for NeoForge (26.1.2
  and 26.2), and OneConfig with PolyPlus (every version). On `forge`, Forge 66's glow outline; on `forge-legacy`, the
  client with Forgified Fabric API. Each gate checks what both runs' logs showed: every smoke check passes, and its
  own checks where it has them (the named mods load, Iris uses the pack, every block comes through the other renderer,
  Continuity's connected textures reach a chunk section, no Fabric mod is disabled).
- **Known limits instead**, in the release notes: the corpora, as 1.21.1's advanced client stays on Origins' screen
  (CORPUS-66) and corpus clients with Xaero's World Map hang as mc-runtime-test stops them (CORPUS-48, 26.2 and 26.3),
  in both runs and both the mods' own; 26.3's Sodium addons, whose builds there ask for a newer Sodium (0.9.3-beta.4)
  than the one CI pins with its Iris (0.9.3-beta.1, CI-4); and OneConfig and PolyPlus on Forge, not run. Decided here:
  the newest NeoForge build's server run stays informational, as it is no target (it tries a build the release doesn't
  pin, ahead of time), and so do the Forge branches' listings of the newest Forge builds and of the libraries on the
  compile classpath, which check nothing.
- **`COMPATIBILITY.md` and the Forge tables matched to CI** (criterion 4): 1.21.11's loot API row (v2 loads too),
  1.21.1's rows for 0.116's deprecated and client-only modules, the native module count on 1.21.1 in the roadmap (19:
  particles and key bindings), the viewers' run (a gate since the compatibility work), the corpus state on the release
  head; on the Forge branches, Forge 47's resource conditions and renderer API rows (they load whole: the warnings are
  repairs) and the overlay's flicker fix, which applies on Forge 47 too.
- **Verified:** core's tests (`./gradlew -Pfabricated.coreOnly=true :core:test`); the gates on the final tree in an
  extended run on each branch's pull request.
- **Next:** the draft release for the owner to check and publish.

## 2026-11-08: Cached launches measured and shortened, the cache shared between launches, library modules the platform lacks, the Forge mixins inventoried

- **Launch timings:** discovery's log line names how long each phase took (the in-game mod, platform packages, NeoForge
  mods, providers, the vanilla game, the pipeline, the hand-over), and the report has a "Launch timings" section with
  them and the pipeline's own (scan, mappings, game classes, translation, assembly), so a player's shared report shows
  them too. The server smoke's second launch, which the stand-ins' run gates, also runs for the Fabric API server and
  the corpus server (`SMOKE_WARM_LAUNCH`) and prints both launches' timings; the corpus server's lines were above what
  the job log keeps, so the corpus jobs' summary now repeats them (from the next extended run on).
- **PERF-2** (a cached launch repeated work): 1.21.x's mapping table is read when a translation, pre-flight or a mod
  first needs it (`LazyMappingTable`), not on every launch; its hash, which cache keys hold, is still taken up front,
  and the cache keeps the table's blob for the launches that don't read it. The in-game mod's cached copy is found by
  the hash its build records (`gamemod.sha256` in `version.properties`), so a launch no longer reads and hashes
  `game-mod.jar`. Archive entry names are checked in one pass, without a regular expression or a split: opening a
  26,000-entry jar in a fresh JVM took 175 to 263 ms and takes 64 to 78 ms; a test compares the new check with the
  former over 300,000 random names. In a cached launch (extended run 42522554523 against PR run 42518900058) the
  mappings phase went from 76 to 112 ms to 9 to 13 on 1.21.x, the in-game mod's from 44 to 59 ms to 19 to 23 on 1.21.1,
  and the vanilla game's from 31 to 96 ms to 26 to 49; the Fabric API server's discovery from 471 to 554 ms to 406
  to 492 on 1.21.x.
  Correction to `ca6dd2b`'s message: the in-game mod phase dropped on 1.21.1 only; on 1.21.11 and 26.x it stayed within
  the runners' spread, so there the jar's read wasn't most of it. 26.3's after run is slower in every phase alike, those
  no change touched included, as runners differ by up to a third (the same code took 342 ms cached on 26.1.2's Fabric API
  server in PR run 42521740905, 524 to 530 ms in the other two). The NeoForge mods' declarations and nested jars, PERF-2's
  last suspect, cost 16 to 23 ms on 1.21.1 and 40 to 68 ms on 1.21.11 and 26.x with CI's few NeoForge mods: split as
  **PERF-3**, open, unmeasured on a large pack. *Performance baselines* in `roadmap.md` has the cold and cached launches
  per version, before and after. For the Forge loaders, the cache finds a nested jar it stored by its hash alone
  (`storedNested`). PERF-2 moves to `FINDINGS.md`.
- **PERF-1** measured: the packet context's `@WrapMethod` costs about 15 to 20 ns and 56 bytes a packet over a plain
  call (a microbenchmark of the same shape), about 0.4 ms a second at 20,000 packets a second. Decision: no change. It
  moves to `FINDINGS.md`.
- **FC-5, FC-6, FC-7** (the translation cache): two launches sharing a game directory no longer delete the files the
  other's game uses when both translate a mod, nor drop each other's use from the index, which is saved under a lock
  after merging (FC-6). Decision on FC-5: the hash memo trusts a file's metadata rather than read every translated jar
  on each launch, its stamp adding the creation time for Windows. Cleanup deletes a link itself, never its target, and
  the cache refuses a Windows junction among its directories (FC-7, open until checked on Windows, where junctions
  exist). `TranslationCacheTest` covers two cache instances at once and a tree holding a symbolic link.
- **PLAT-2:** in LWJGL's, Netty's and Log4j's families a Fabric mod's package is the platform's only where the
  platform's loaders have one of its classes, so a module the game doesn't ship (LWJGL's NanoVG, Netty's HTTP codec)
  stays in the mod nesting it, as PLAT-1 did for night-config. Unit tests; no mod in CI nests one.
- **CI-3, CI-4** (CI only): a client run crossing midnight UTC checks its whole game log, the rotated part in front
  (CI-3). The 26.x Sodium client runs a pinned pair of Sodium and Iris builds (`ci_renderers` in each version's
  `gradle.properties`): Sodium 0.9.3-beta.4 for 26.3, published since the last green run, refuses Modrinth's newest
  Iris for 26.3, which failed the gate with nothing of Fabricated's involved (CI-4, opened and verified in PR run
  42521740905). The extended run's gate on the Fabric builds of Sodium and Iris failed on 26.3 the same way (extended
  run 42522554523), so those are pinned too (`ci_fabric_renderers`): on 1.21.11 and 26.x the pairs Forge's extended run
  41848003908 passed with, the same builds as NeoForge's on 1.21.11, 26.1.2 and 26.2; 1.21.1, whose ids no kept log
  names, keeps the newest. Both move to `FINDINGS.md`.
- **CI-5** (CI only): the test mod's client block entity check missed on both of 26.1.2's clients with the Fabric
  builds of Sodium and Iris in extended run 42524794672, which stopped having loaded no block entity, where the same
  builds passed it in extended run 42522554523. Its chest went two blocks south of the joining player, where the
  renderer API test mod puts its terrain block for a player facing south, as a new player does: both are placed in
  the same tick, the terrain block replaced the chest before the client was sent it, and a world with no other block
  entity near spawn left the check nothing to see (in both clients the terrain block was at the chest's place). The
  chest now goes behind the player. PROVIDER-19's miss on the client with Forgified Fabric API, which has that test
  mod too, is likely the same. CI-5 moves to `FINDINGS.md`.
- **Hand-offs from the renderer API work:** `MIXINS.md` has the Forge branches' configs, the test mods' included (84
  mixins in 24 configs on `forge`, 85 in 13 on `forge-legacy`), generated from their sources in its per-config tables'
  format, so `scripts/check-mixin-inventory.py` passes on each branch. Found on the way: the Forge configs but one leave
  `overwrites.requireAnnotations` unset (**MIX-3**, open). **PERF-4** (a Fabric model's first throw in a chunk section
  held a Forge 47 worker about 1.4 s): Indigo builds vanilla's crash report for the throw, which gathers the system's
  details, before Fabricated's guard sees it; Forge 61 to 66 guard Indigo's own call into the model. Decided: no change
  before the beta, as it comes with a broken model and rule 8 pays it once per model class.
- **Cleanup:** access widener records no longer keep the `transitive` flag nothing read. Decided, kept: the
  `fabricapi-overrides` copies between versions (ten of the 19 files are identical copies of four classes, and the
  import script applies each version's to its own import) and the retired config keys, so 0.5 configs don't warn.
- **Decided, won't fix:** P3-2 (reloads overlap only when a command queued during one starts another, and the effect is
  a loot table's source label in Fabric's events) and SEC-5 (nesting is bounded per jar by what the player puts in
  `mods/`, where a jar runs its own code anyway). Deferred: opening the vanilla game jar only when pre-flight reads it,
  as the cache key would then need the jar's identity, and the name check took most of its cost. Both rows move to
  `FINDINGS.md`.
- **Verified:** core's tests; PR run 42521740905 (every version's server, client and mods jobs, the 26.x Sodium gate
  with the pinned pairs among them); extended run 42522554523 on `476e9a2`: every job passed but 26.3's mods, whose
  gate on the Fabric builds of Sodium and Iris failed on Sodium's new beta (CI-4); extended run 42524794672 on
  `8f7f353`, with the Fabric builds pinned: every job passed, 26.3's mods included, but 26.1.2's mods (CI-5); PR run
  42526436993 on `66894c7`. CI-5's fix is checked by the PR run and the extended run on #316's last commit.
- **Next:** these changes on the Forge branches (the shared code by the sync script, their loaders on the lazy mapping
  table and the in-game mod found by its recorded hash, the discovery phases' timings, CI-3 in their smoke scripts,
  CI-4's pins for the difficult mods' Sodium and Iris), then the release.

## 2026-11-04: Fabric mods' command argument types and attribute modifications on a client with Forgified Fabric API (PROVIDER-12, PROVIDER-18), CORPUS-48 closed, PRE-19 verified

- **PROVIDER-12** (P0 for packs with Forgified Fabric API on NeoForge 21.1, 26.1.2 and 26.2 clients with a Fabric mod
  registering its own command argument type; was P2): read in its sources, its command API keeps the argument types
  Fabric mods register and registers them only in NeoForge's registration event for argument types, from a listener its
  mod adds as NeoForge builds it. Fabricated runs Fabric initializers on a client in `Minecraft`'s constructor, after
  that event, so a Fabric mod's argument type was never registered there. Extended run 41853133188 showed what that
  does: the 1.21.1 client with it couldn't place the player in the world ("Unrecognized argument type"), so no
  singleplayer world could be joined; decision: P0, as PROVIDER-13. Once a client's initializers have run, with the
  registries open, the argument types its module holds are registered as its listener registers them
  (`ProviderArgumentTypes`). The reading also corrects the finding: its recipe API's ingredient type and its fluid
  rendering's setup listener come from its own mod constructors (each of its modules runs its own entrypoints there),
  so they don't depend on Fabricated's timing. `ArgumentTypeTest`: the test mod registers an argument type and a
  command taking it, and every server and client run checks it as the server starts; it is skipped where
  `fabric-command-api-v2` isn't loaded, since the test mod's first dependency on it disabled the test mod in the runs
  with Fabricated alone (PR run 41853138096). The informational runs' summary now repeats the client with Forgified
  Fabric API's renderer, whose 26.x results the job log's tail had lost. Verified in extended run 41858750959 on
  1.21.1, 26.1.2 and 26.2. It moves to `FINDINGS.md`.
- **CORPUS-48 closed**, not Fabricated's: extended run 41853133188's thread dump (26.3) shows a lock cycle between
  Xaero's World Map and mc-runtime-test's stop. The integrated server's world unload waits for the world's capabilities,
  which Xaero's map thread holds while it joins a task it gave the render thread (`Minecraft.submit`, its bytecode
  printed in extended run 41858750959), and the render thread is joining the server thread in `MinecraftServer.halt`,
  called from mc-runtime-test's stop. A player's quit keeps running the render thread's tasks while it waits for the
  server (NeoForge 21.1's `waitForServer`), so it doesn't meet the cycle. Decision: nothing to change in Fabricated; the
  client runs already stop such a hang 2 minutes after the world is reached, and the evidence step's bytecode for it
  is gone. It moves to `FINDINGS.md`.
- **PROVIDER-17 and PROVIDER-18**, opened and verified: the 26.1.2 and 26.2 clients with Forgified Fabric API failed
  three checks, first seen in extended run 41858750959's summary. Two are the provider's (PROVIDER-17), read in its
  26.1.2 and 26.2.x sources: its packet context's keys are null once its context class is initialized first (the class
  initialization cycle NET-7 found in upstream's code, reproduced with the same two classes in a plain JVM), and it
  binds no context as NeoForge's splitter decodes a payload; and its HUD registry draws an element attached to a vanilla
  one as a layer of its own, whatever vanilla's layer checks. The test mods skip those checks with these answers where
  another mod provides the module, as for PROVIDER-10, and `COMPATIBILITY.md` lists them. The third was Fabricated's
  timing (PROVIDER-18, P2): a Fabric mod's default attribute modification from its main initializer didn't apply on the
  client, while the dedicated server with it passes. The bytecode step showed that the provider runs the event once, in
  NeoForge's `EntityAttributeModificationEvent`, which on a client fires before Fabric initializers run in `Minecraft`'s
  constructor. A listener of Fabricated's, registered as it loads, notes the listeners the provider's run has; once a
  client's initializers have run, those registered since run with the provider's own context
  (`ProviderAttributeModifications`), and none where the provider hasn't run the event yet. Verified in extended run
  41871298631: none of the three fails on 26.1.2 or 26.2. Both move to `FINDINGS.md`, and the bytecode step's dump for
  PROVIDER-18 is gone.
- **PROVIDER-19 opened** (CI only, UNVERIFIED): in that run the 26.1.2 client with Forgified Fabric API reported its
  client block entity check neither way, which it passed in the run before; the provider's lifecycle module is
  upstream's. The bytecode step's lines on how a client left its world now cover that client, for the next extended run.
- **PRE-19 verified** on Forge 47 (`forge-legacy` #314, the sync bringing the corpus summary's new lines): its row
  said `forge-legacy` doesn't read vanilla's code, which it does, from the SRG-named game jar Forge's installer leaves.
  The Forge corpus summary now lists the injectors pre-flight moved to the method the platform calls in place of
  theirs (`ci/corpus-summary.sh`), and in extended run 41870373636 the Forge 47 corpus server and client moved Puzzles
  Lib's break speed hook to `getDigSpeed`, which Mixin applied with no failure. It moves to `FINDINGS.md`.

## 2026-11-04: SIG-3 verified, Fabric models' level-aware particle sprites on Forge (PART-4), and Forgified Fabric API on Forge 47 (PROVIDER-14 to 16)

- **SIG-3 verified** on Forge 61 (`forge` #310's sync): the 1.21.11 client with Fabric API logged "frapi outline
  extraction event OK" and "frapi end extraction event OK" (run 41831625310). It moves to `FINDINGS.md`.
- **PART-4** (P2 on Forge 61 to 66 clients with Fabric API, for Fabric block models whose particle sprite depends on
  the level): Forge asks a block model for its particle sprite with its model data where upstream's hooks ask Fabric's
  level-aware one, in three places those hooks don't reach: the screen effect inside a block (Forge's own lookup,
  `getOverlayBlock`), block markers on Forge 64 to 66 (Forge's constructor) and block particles (Forge's
  `TerrainParticle.updateSprite` sets the sprite again after upstream's hook). The Forge in-game mod asks Fabric's
  level-aware sprite in all three; a model with its own sprite for Forge's model data that isn't a Fabric model keeps
  Forge's call. The Forge renderer test mod checks its breaking particles, a block marker and the screen effect.
  Decision: Forge 65's check of the screen effect is left out, since Forge 65 draws no block's screen effect at all (it
  submits one only where a listener cancelled `RenderBlockScreenEffectEvent`). On 26.3 a block blocks the view only
  where it suffocates, which is a tag of blocks there (`minecraft:causes_suffocation`), so the test data puts the test
  block in it, as a real mod's full block would be. Verified in PR run 41846333237.
- **PART-5** opened (P3 on NeoForge 26.x clients): the same screen effect asks the plain sprite on NeoForge 26.1.2 to
  26.3, whose plans leave upstream's hook out with nothing in its place; on 26.3 NeoForge's own lookup is the reason,
  which the plans don't name. NeoForge's `updateSprite` is level-aware already, so only the screen effect is left.
  Decision: P3, as the view from inside a block is the only place it shows.
- **Forgified Fabric API on Forge 47** coexists (`forge-legacy` #311): its Forge build for 1.20.1 (0.92.6) runs beside
  Fabricated, its modules used as they are. The server with it is a gate on every run since it passed two extended
  runs in a row (41833110379 and 41840874477, CI-1); the client with it is informational, in extended runs, and
  passed in 41843817779. Its builds for 1.21.1 and 26.x are NeoForge ports, so Forge 61 to 66 have none, and a jar with
  its own copy of Fabric Loader is refused there (PROVIDER-2).
- **PROVIDER-14** and **PROVIDER-15** (the provider's, read in its source): its loot API calls every mod's table
  vanilla's (Forge builds mod packs as built in); its key binding API has no late refusal; its fake player is Forge's,
  which drops every packet; its fuel registry answers through Forge's burn time event; it switches a default-enabled
  pack on as the options load, before the entrypoints on Forge; its transfer bridge reports a millibucket's remainder
  as 0 mB, gives Fabric mods' items no fluid capability, never updates the context for a Forge item's handler, and
  simulates each insertion into a Forge item handler on the handler as it stands. Decision: the Forge 47 test mod takes
  these as the provider's answers (SKIPPED, as NeoForge's does, PROVIDER-8) and checks the rest; the Forge docs list
  them.
- **PROVIDER-16** (P2 for packs with Forgified Fabric API on Forge 47): Fabricated's transfer bridge registered beside
  the provider's, as the provider check reads the plan and the native and mixin modules, and the transfer module is in
  none of them. The bridge now registers only where the transfer module is a Fabric mod Fabricated runs, on both Forge
  branches. Verified in extended run 41843817779.

## 2026-11-04: HUD-4 verified, and a refmap's full descriptor into a method Forge gave a parameter (SIG-3)

- **HUD-4 verified** on Forge 47 (`forge-legacy` #308) and Forge 61 to 66 (`forge` #307): the test mods' hooks in the
  HUD method run on every Forge version, at its start and end on Forge 47 (a cancel at the start stops the drawing) and
  at its end and the crosshair call on Forge 61 to 66. It moves to `FINDINGS.md`.
- **SIG-3** (P2 on Forge 61 clients with Fabric API): Forge 61's `LevelRenderer.extractBlockOutline` also takes whether
  to draw the outline, and Fabric API's refmap names vanilla's full descriptor, so pre-flight found no method for
  rendering-v1's outline hook and left it out, with the three hooks sharing its extraction context (the frame's start,
  its frustum and the world border's extraction): `WorldRenderEvents.AFTER_BLOCK_OUTLINE_EXTRACTION` and `END_EXTRACTION`
  never fired. A selector naming a descriptor no method has now means the one method of its name and return type
  taking its parameters with one or two more, in order one way only, and SIG-1's and SIG-2's bridges take it.
  `MixinPreflightTest.anInjectionWhoseSelectorNamesVanillasDescriptorIsBridgedIntoTheMethodTheBuildGaveMoreParameters`.
  SIG-1's test named the method alone, as Ledger's selector does. To verify on Forge 61 in the Forge sync.

## 2026-11-04: Fabric mods' own HUD hooks on Forge (HUD-4)

- **HUD-4** (P1 on Forge clients for mods drawing on the HUD from their own mixins: malilib, and so MiniHUD, Tweakeroo
  and Litematica): Forge 61 to 66's patch of vanilla's HUD method (`Gui.render`; on 26.1.2 `Gui.extractRenderState`,
  on 26.2 and 26.3 `Hud.extractRenderState`) hands the drawing to Forge's layers behind `if (Boolean.valueOf(true))`
  and returns before vanilla's calls, so a hook at the method's end or at one of those calls applied and never ran.
  malilib's overlay hook is at the end on 1.21.11 and 26.1.2 (read in its sources). Forge 47's GUI overrides the method
  and never calls it, so no hook in it ran there, malilib's included. Pre-flight's new repairs (`SkippedCode`): an
  `@Inject` at the end of a method the platform's patch returns before moves to its returns, the patch's included,
  where every other return still reached is one; an `@Inject` at a call of the target's own method in the code the
  patch skips moves to that method's start (its returns, after the call), where the platform's code it hands the work
  to makes the call and nothing else in the target does, for a handler that isn't cancellable and takes no locals and
  either none of the method's parameters or all of them, passed on in order; and an `@Inject` at the start or end of a
  method the platform never calls moves to the seam Fabricated's own mixins add for it (`fabricated$start$` and
  `fabricated$end$` with the method's name), which they call where the platform's override starts and ends,
  cancelling it where a hook at the start cancelled. Decision: other injectors into that code stay as they are and
  never run; the Forge docs list them. The Forge syncs add Forge 47's seams and the test mods' checks.
  `MixinPreflightTest.anInjectionAtTheEndOfAMethodThePatchReturnsBeforeIsPointedAtItsReturns`,
  `...AtACallInCodeThePatchSkipsIsPointedAtTheCalledMethodWhereThePlatformMakesTheCall` and
  `...AtTheStartOrEndOfAMethodThePlatformNeverCallsIsPointedAtFabricatedsSeam`; `RestoredFieldsTest` for the seams.
  No test had a mixin into code a patch skips, and no Forge test mod hooked the HUD method itself.

## 2026-11-04: Item storages in items on Forge 61 to 66 and NeoForge 1.21.1, Iris's and Flashback's Fabric builds on Forge, and PLUGIN-1, IRIS-1 and CORPUS-89 verified

- **Item storages in items** (`forge` #298, and NeoForge 1.21.1 here): a Fabric mod's bag or backpack
  (`ItemStorage.ITEM`) and a Forge or NeoForge mod's item handler of a stack now see each other on Forge 61 to 66 and
  NeoForge 1.21.1, as fluid storages in items already did; NeoForge 1.21.1 listed them as unsupported. Each side
  answers for its own mods' items: the platform's handler for a Fabric mod's item comes from Fabric's lookup, a slot
  holding the stack as the context, and Fabric's lookup falls back to the platform's handler for a platform mod's
  item, which acts on a copy that replaces the item in the context, in the transaction. Decision: the platform's item
  handler of a stack can't hand back another stack, as a fluid handler's container can, so a move a Fabric storage
  would make by leaving another item, or a different count of it, in the container's place is aborted, simulated or
  not: the items moved would be lost to a caller holding the container. Forge 47 has nothing to cross, as Fabric API
  for 1.20.1 has no `ItemStorage.ITEM`. The test mods check both ways: the platform's code fills and empties a Fabric
  mod's bag, its own stack showing each change, and Fabric code a platform mod's pouch in a slot, an aborted
  transaction leaving it unchanged; a Fabric mod's sack that would take a stone by becoming another item is refused
  it. With Forgified Fabric API on NeoForge 1.21.1, which bridges neither, those checks are skipped with its reason.
- **Iris's and Flashback's Fabric builds on Forge:** Iris's reached its world beside Sodium and Indium on Forge 47,
  every smoke check passing, in two extended runs in a row (`forge-legacy` 41812049541 and 41814777463), as it does on
  Forge 61 to 66 in their gate; Flashback's did on Forge 61 to 66, on 64 to 66 in two runs in a row since PLUGIN-1's
  fix (`forge` 41812044187 and 41814772147). Decision: their refusals are lifted on Forge (decision 3), so the
  compatibility plan refuses only WTHIT's Fabric build and the mixed renderer pairs; the Forge branches' syncs of this
  change turn their runs into gates that load them by default. The plan's `runsOn` stays, with no entry using it now,
  for a build a gate runs on one loader before the other. Modrinth has no Fabric build of Flashback for 1.20.1.
- **Iris's Fabric build on NeoForge 1.21.1:** it loads with Sodium's since IRIS-1's particle repair, as NeoForge 21.1's
  `ParticleEngine.render` goes over its particles' map's keys as Forge 47's does, and the client passed every check in
  two extended runs in a row (`main` 41808295452 and 41814836613). Its load is now part of the gate there, and the run
  with CI's shader pack, informational, runs on 1.21.1 too.
- **Verified:** PLUGIN-1, IRIS-1 and CORPUS-89 (in the corpus runs on #304 and its syncs, `main` 41808295452, `forge`
  41812044187 and `forge-legacy` 41812049541, it disabled no mod wrongly), moved to FINDINGS. Essential's second
  launch on Forge 66, which timed out once in 41812044187, passed in 41814772147; the Forge corpus summaries now print a
  timed-out game's main threads from the dump CI takes before it stops the game, should it recur.

## 2026-11-04: Iris's particle hook on Forge 47 (IRIS-1), MixinConstraints' Forge abstraction on Forge 64 to 66 (PLUGIN-1), malilib's set, Sodium and Essential on Forge, and mods extending a nested mod that isn't loading (CORPUS-89)

- **IRIS-1, the particle hook** (P1 for Iris's Fabric build on Forge 47; `main` #303): Iris redirects the read of
  `ParticleEngine.RENDER_ORDER` in `render`, the list vanilla's loop goes over, so that each of its passes renders the
  particle types it picks: a copy of the list without the opaque types, or a list of its own. Forge 47 keeps vanilla's
  `render` only to call an overload taking a frustum, and that overload goes over the keys of the particles' map
  instead. Forge orders the map by `RENDER_ORDER` and puts Forge mods' own types after vanilla's. Left out, the hook
  would have Iris's mixed setting, which shaders off use too, draw every particle twice. Decision: pre-flight points
  the redirect at that loop through a bridge (`KeyedLoops`). While the bridge calls the handler, Iris's reads of
  `RENDER_ORDER` see the map's other keys after the list's elements, and the loop then goes over the types Iris picks.
  A pass that copies the list so keeps Forge mods' types, and a list of Iris's own leaves them out, as Iris treats a
  type added to the list on Fabric. The repair matches the shape (a static list a constructor orders a map field by,
  that map's `keySet()` gone over in the method or the overload it calls), not Forge's names. Forge 47's first run
  after the sync (41807866185) still refused the hook: Forge 47 runs vanilla's code under its SRG names and its own
  under theirs, so the overload (`render`) isn't named as vanilla's method (`m_107336_`). The repair now also takes
  the method the platform deprecated vanilla's for (`main` #304).
- **PLUGIN-1** (P0 for Flashback's Fabric build on Forge 64 to 66; `main` #303): MixinConstraints 1.0.8, which Flashback
  nests, calls `LoadingModList.get().getModFileById(id)` in its Forge abstraction, built for Forge 47. Forge 64 made
  `LoadingModList` an interface whose methods are static and whose `get()` is private, so the call can't link
  (`IncompatibleClassChangeError`), and MixinConstraints' mixin plugin stopped the game as Mixin selected Flashback's
  config. Decision: translation makes a Fabric mod's call of such a method through the accessor a call of the static
  method (`PlatformStatics`), in FML's packages only, and only where the code can't link as built. A receiver kept in
  a local is left as it is. The `forge` run on #303's sync (41807861551) still stopped Flashback on Forge 64 to 66:
  Forge's private `get()` returns its implementation (`LoadingModListImpl`), not the interface the mod's call names,
  and the repair required the two to match. It now takes the interface's private static `()` method of that name,
  whatever it returns (`main` #304). Tests missed it because the test's interface returned itself from `get()`, as the
  mod's call has it; it now returns an implementation class, as Forge's does.
- **malilib, MiniHUD, Tweakeroo and Litematica on Forge** (`main` #303): their Fabric builds reached their worlds with
  every smoke check passing on Forge 47 and 61 to 66, in two extended runs in a row on each Forge branch (41790201492
  and 41796106172, 41790205318 and 41796109577), which makes their run a gate there (CI-1). Decision: the
  compatibility plan's refusal of malilib is lifted on Forge, so the plan no longer lists it, and the Forge branches'
  syncs of this change turn their run into a gate that loads them by default.
- **Sodium and Essential on Forge** (`main` #304): Sodium's Fabric build (with Indium on Forge 47, with Iris's on 61 to
  66) and both of Essential's launches reached their worlds with every smoke check passing on Forge 47 and 61 to 66, in
  two extended runs in a row on each Forge branch (`forge` 41802636538 and 41807861551, `forge-legacy` 41802640600 and
  41807866185), which makes their runs gates there (CI-1). Decision: their refusals are lifted on Forge (decision 3).
  The plan keeps only Sodium's refused pair with Iris for NeoForge, and the Forge branches' syncs turn the runs into
  gates that load them by default. Iris stays refused on Forge until Forge 47's run gates it with IRIS-1's fix, and
  Flashback until its Forge 64 to 66 runs pass.
- **ENTRY-4 and GROUP-2 verified** in the Forge branches' extended runs on #302's sync (`forge` 41802636538,
  `forge-legacy` 41802640600), and moved to the fixed findings: Sodium and Iris reach their world on Forge 66, Sodium's
  hook into the window's creation skipped with its warning, and Essential's second launch loads Essential on Forge 47
  and 61 to 66, every smoke check passing. Iris's shader hook on Forge 47 applies there too; Iris stays refused by its
  particle hook until the sync of #303 (IRIS-1).
- **CORPUS-89** (P2 on every platform for a mod whose nested mod isn't loading): pre-flight disabled Magna on Forge
  47, which Modern Industrialization nests without naming it a dependency, and Modern Industrialization loaded without
  it, its entrypoint then throwing `ClassNotFoundException` for Magna's tool class its items extend. Disabling every
  mod whose nested mod doesn't load would have taken Farmer's Delight and Create with Porting Lib's GUI utilities
  (CORPUS-93). Decision: a mod is disabled with a nested mod that isn't loading only where one of its classes extends
  or implements one of that mod's, which the game can't define without it; the report says which class needs which.
  A mod extending a class of a mod it doesn't nest loads as before, as an optional integration guards such uses.
- **Forge branches:** `forge` #298 and `forge-legacy` #299 sync `main` #302, and Forge's Mixin extension now hands a
  constructor's arguments to the one Forge moved its code into (IRIS-1's shader hook). The evidence steps were read
  and are removed.

## 2026-11-04: A Fabric hook into the window's creation on Forge 66 (ENTRY-4), Iris's shader hook on Forge 47 (IRIS-1, in part), Essential's key hooks on Forge 61 to 66 (GROUP-2), and ENTRY-3 verified

- **Verified:** ENTRY-3 on Forge 64 and 65, in `forge` #298's extended run 41796106172: Sodium and Iris reach their
  worlds with the renderer test mod there and on Forge 61, under Sodium's renderer. Its row moves to FINDINGS. In the
  same run malilib's set reaches its world on Forge 61 to 66, and Flashback on Forge 61. Essential's second launch on
  Forge 61 to 66 (GROUP-2) and Flashback on Forge 64 to 66 (PLUGIN-1) stop as before; the step printing their evidence
  failed on jar names with spaces, which the next `forge` change fixes.
- **ENTRY-4** (P0 for Sodium's Fabric build on Forge 66; `main` #302): Forge 66's client creates its window in its
  constructor before it loads mods, through 26.3's graphics backend; Fabric creates it after Fabric mods' entrypoints.
  Sodium 0.9.3's hook there reads its config to set the window's context hints, and threw. The guard of ENTRY-2 and
  ENTRY-3 now also covers a Fabric mod's hook into code creating the client's window, recognised by its call to GLFW's
  or SDL's window creation, so it needs no list of the game's classes per version. Decision: Sodium's context hint is
  then left out on that start, as Sodium itself leaves it out on a platform with an early loading screen.
- **IRIS-1, the shader hook** (P1 for Iris's Fabric build on Forge 47; `main` #302): Forge 47 keeps `ShaderInstance`'s
  vanilla constructor only to call one taking a `ResourceLocation`, and moves its code there. So Iris's hook at the
  shader's JSON parse has its point in the other constructor, while its handler takes the vanilla one's parameters.
  Decision: pre-flight points the hook at that constructor through a bridge taking its parameters, and gives the mixin
  a field for the vanilla constructor's arguments. Fabricated's Mixin extension on Forge has the vanilla constructor
  store them there before it calls the other one, and clear the field once that returns. The bridge calls Iris's
  handler with them, and doesn't when the field is empty (a construction through the other constructor alone, which
  Fabric doesn't have). No state is shared between threads or instances, and none outlives the construction. Forge's
  half comes with the sync into `forge-legacy`; Iris's redirect in the particle engine is still open.
- **GROUP-2** (P0 for Essential's Fabric build on Forge 61 to 66, its second launch; `main` #302): Essential's key and
  character hooks are each the only member of a group declaring no minimum, at calls Forge's keyboard handler makes
  inside its own hooks. Mixin needs at least one injection of every group, but pre-flight checked only groups declaring
  a minimum, and repaired no group's member, so Mixin stopped the game. A group's only member is now required and
  repaired as an injector alone is: these two move to the hooks' calls. Members of a group with others are still left
  to their group, as each is the mod's alternative for code that differs.

## 2026-11-04: The command an effect comes from in Fabric API's effect events (EFFECT-1), a Fabric hook into the client's constructor on Forge (ENTRY-3), and the difficult mods' first Forge runs

- **EFFECT-1** (P2; `main` #300, `forge` #298): Fabric API's effect events now tell their listeners which command gave
  an effect, on NeoForge 21.11 and 26.x and on Forge 61 to 66. Upstream sets that in a hook into Brigadier, which both
  platforms load without mixins. Decision: Fabricated sets it where vanilla's command execution runs each command,
  which covers a player's, the console's, a function's and a command block's; a mod running a command through
  Brigadier's own dispatcher still gets none, as `COMPATIBILITY.md` says. Verified in #300's run 41791646450 and #298's
  run 41791151681; its row is in FINDINGS. Forge 47's Fabric API (0.92) has no effect events.
- **The difficult mods on Forge** (`forge` #298, `forge-legacy` #299): extended runs now load the Fabric builds of
  Sodium and Iris, malilib with MiniHUD, Tweakeroo and Litematica, Essential and Flashback on a Forge client, on
  request. The first runs (41790201492, 41790205318): malilib's set reaches its world on all five Forge versions;
  Essential's two launches on Forge 47; Flashback on Forge 61; Sodium on Forge 47 and 61. What stopped the others is
  being fixed: Sodium as the Forge 64 to 66 clients start (ENTRY-3), Essential's second launch on Forge 61 to 66 (a
  hook group pre-flight let in, GROUP-2), Flashback on Forge 64 to 66 (its mixin library, PLUGIN-1), and Iris on
  Forge 47 (refused by pre-flight, IRIS-1). The compatibility plan still refuses them on Forge until a run gates them.
- **ENTRY-3** (P0 for Sodium's Fabric build on Forge 64 to 66; `main` #301): Forge loads mods part way through the
  client's constructor, where Fabric runs Fabric mods' entrypoints near its start, and Sodium's hook there read its
  config before its initializer had loaded it. ENTRY-2's guard now also covers a Fabric mod's hook into the client's
  constructor: one that throws before the entrypoints is skipped for that call, with a warning and a report line.
  Sodium's first start's fullscreen default then stays as the game has it.
- **CI:** under Sodium's renderer the Forge smoke runs check that renderer instead of Indigo's guard, and the test
  mods' broken models throw only through that guard (Sodium's renderer has none, as on Fabric). Forge 47's run adds
  Indium, which Fabric mods' block models need under Sodium 0.5 on Fabric too.

## 2026-11-04: Fabric mods' built-in packs enabled by default on Forge 47 (CORPUS-104), CORPUS-104 and PROVIDER-13 verified, and CORPUS-88 and CORPUS-112 closed

- **Verified:** CORPUS-104 on Forge 61 to 66, in extended run 41782561336 (#291). The test mod's built-in pack
  enabled by default is selected, and the corpus clients log no unreadable pack (Artifacts', Terralith's) and reach
  their worlds. On Forge 47, in `forge-legacy`'s extended run 41782464279 (#293), with the same check. PROVIDER-13, in
  `forge-legacy`'s extended runs 41778812320 and 41782464279: the Forge 47 server with Forgified Fabric API gets past
  its data packs, reaches its world and saves it. Their rows move to FINDINGS.
- **CORPUS-104 on Forge 47** (P2; forge-legacy #293): this corrects the last entry's "Forge 47 stays open". Fabric
  API 0.92 does its work for these packs inside its hook at the options' load, with no method of its own to call.
  Decision: the plan leaves that hook out, and the in-game mod does the hook's work in Forge 47's names once the
  entrypoints have run, with the same file of offered packs, so a player's choices carry over. The Forge page says
  so on both branches (forge #294, forge-legacy #295).
- **CORPUS-88** (closed, not Fabricated's): read in Farmer's Delight's jar and REI's sources. Farmer's Delight's
  decomposition display has a unit stream codec holding one instance, its plugin adds another, and neither class
  defines `equals`. So REI's sync refuses it on every platform, Fabric included.
- **CORPUS-112** (closed, not Fabricated's): the Forge 61 corpus client's debug log has 17 of REI's banner displays
  that its display sync couldn't encode (extended runs 41782561336 and 41786931339). Read in the evidence step's
  stack and REI's 1.21.11 sources: REI builds them from the client's registries, which it answers with on a client
  even on the integrated server's thread, and the server encodes them with its own, which have no id for them.
- **CI:** forge #294's evidence steps (their shell run locally under `bash -e`, with a log with the failure, one
  without, and none) served CORPUS-88 and CORPUS-112 and were then removed, so forge's workflow is as it was.

## 2026-11-04: Fabric mods' block model loaders and language files on Forge 47 (CORPUS-92, CORPUS-100, CORPUS-102), Fabric mods' built-in packs enabled by default on Forge 61 to 66 (CORPUS-104), and CORPUS-109 verified

- **Verified:** CORPUS-92 and CORPUS-102, in `forge-legacy`'s extended run 41776560917 (#289, main synced in). The
  Forge 47 corpus client fails none of Supplementaries' or Create's block models. CORPUS-109, in the same run: the test
  mod's recipe condition check passes on the corpus server and client. CORPUS-100, in extended run 41778812320 (#289
  merged): the corpus server no longer skips owo-lib's language file, and the test mod's language check passes. Their
  rows move to FINDINGS.
- **CORPUS-92 and CORPUS-102** (P2; forge-legacy #289): Forge 47's own model reader looked a model's `loader` up among
  Forge's geometry loaders only. Supplementaries' loaders (through Moonlight) and Porting Lib's hook into vanilla's
  model reader instead, as on Fabric. Forge now reads a loader it has, and one in a Forge mod's namespace, as without
  Fabricated, and leaves any other to the Fabric mods' hooks.
- **CORPUS-100** (P3; forge-legacy #289): Forge 47's server read every mod's language file with its own copy of
  vanilla's reader, which no Fabric mod hooks. owo-lib's hook lets its files hold rich text, so Forge's copy refused
  owo's whole file. Forge's `LanguageHook` now hands each file to vanilla's reader, which does what Forge's copy did.
- **CORPUS-104** (cause found; fix on `forge` in #291):
  - Fabric API switches on a Fabric mod's built-in pack that is enabled by default the first time the game offers it.
    It remembers which packs it offered, so a pack the player turns off stays off. It does this as the game's options
    load (read in Fabric API's and Forge's sources).
  - On Fabric the options load after the Fabric mods' entrypoints, which register those packs. Forge loads them before
    its mod loading. So no such pack was switched on, the packs Fabric API remembered were forgotten, and it read the
    mods' packs before their condition types were registered (the log lines on the Forge 61 and 64 corpus clients).
  - Decision: on Forge 61 to 66 the plans leave that hook out, and the in-game mod runs Fabric API's own processing once
    the entrypoints have run, before the game selects its packs. A test mod check covers it. This reuses upstream's
    code, so its file of remembered packs keeps its format.
  - Forge 47 stays open: Fabric API 0.92 does the same work inside the hook itself, so it needs another fix.
- **CORPUS-93** (parked): Porting Lib's GUI utilities' tooltip hook reads its mixin's own field, which another of its
  hooks sets, so LEAVE-3 can't leave it out alone. Treating such reads as stateless would be unsound. Forge's own code
  gathers the tooltip components the module ports, and no corpus mod needs it.
- **CORPUS-89** (open): the rule planned for it (a mod whose nested mod doesn't load is disabled with it) would disable
  Farmer's Delight and Create through Porting Lib's GUI utilities (CORPUS-93), so it needs a narrower rule.

## 2026-11-04: Fabric API's registry entry added event on Forge's registries (CORPUS-108 and CORPUS-111), a translated mod's platform id in Fabric Loader's API (CORPUS-109), CORPUS-105, CORPUS-107 and CORPUS-110 verified, and CORPUS-106 closed

- **Verified:** CORPUS-105, CORPUS-107 and CORPUS-110, in `forge-legacy`'s extended runs 41766943119 and 41770251158
  (#283, main synced in). Both Forge 47 corpora reach a world now. The client joins its world and quits as
  mc-runtime-test does (exit code 0), and its integrated server runs until then. The client logs no `NoSuchFieldError`,
  and REI's only error is the creative tab of CORPUS-108. The test mod's fluid type check passes on the corpus server.
  Their rows move to FINDINGS.
- **Verified:** CORPUS-108 and CORPUS-111, in the CI of #286 and #287, where the test mod's check passes on every Forge
  version, and in `forge-legacy`'s extended run 41772824375 (#286). The Forge 47 corpus client logs no spawn egg or
  search stack error, and EMI, JEI and REI list Artifacts' tab. Their rows move to FINDINGS too.
- **CORPUS-108** (P1; with CORPUS-111, the same cause): Fabric API fires `RegistryEntryAddedCallback`
  from vanilla's registry method. Forge's `NamespacedWrapper` replaces that method on every Forge version, and a Forge
  mod's entries go to Forge's registry alone, so the event never fired for the registries Forge manages (read in the
  sources).
  - Architectury's spawn egg waits on that event for its entity type, so an Artifacts egg kept none. EMI, JEI and REI
    then failed to list Artifacts' tab, and EMI's index of it was left without search stacks (CORPUS-111, whose trace
    run 41770251158 printed).
  - The in-game mods now fire the event for an entry new to such a registry, whether it was registered through
    vanilla's API or through Forge's, each with a test mod check: #286 (`forge-legacy`) and #287 (`forge`).
- **CORPUS-109** (cause found; `Pipeline`): with Moonlight, the test mod's recipes whose `forge:mod_loaded` condition
  names `fabric_resource_conditions_api_v1` didn't load on the Forge 47 corpus server or client.
  - Moonlight's Fabric build asks Fabric Loader for that mod, and Fabric Loader's API knew a translated mod only by its
    Fabric id, its provides and its config aliases.
  - Decision: a translated mod also answers in Fabric Loader's API to the id the platform's list of mods has, as it
    answers to its provides. Fabric mods' ids don't clash on the platform (translation refuses that), so this id names
    no other mod.
- **CORPUS-106** (closed, not Fabricated's): Supplementaries' two cutting recipes name Farmer's Delight's ingredient
  under `type`, the key Farmer's Delight's Forge build reads. Its Fabric build registers the ingredient with Fabric API,
  which reads `fabric:type` only, and no corpus mod reads `type` there (run 41772824375's evidence step). By the code,
  the two recipes fail on Fabric too, with vanilla's error. Decision: left as it is, as other mods' own data errors are
  (CORPUS-29).
- **CI:** `ci/corpus-summary.sh` counts a client as in its world on mc-runtime-test's "Running game tests..." too. That
  is the line it logs on Forge 47, and `smoke-client.sh` already reads it there. Until now, the summary said the
  Forge 47 corpus client reached no world.
- **Docs:** `docs/FORGE.md` and `docs/FORGE-LEGACY.md` are one page again (#286, #287): each had bullets the other
  lacked.
- **Tests:** `PipelineTest` asks for a translated mod by its platform id. The `forge` and `forge-legacy` test mods'
  `ForgeRegistryEntryAddedTest` (#286, #287) checks the entry added event.

## 2026-11-04: Porting Lib's drop capture on Forge 47 (CORPUS-105), Fabric mods' own reads of fields Forge 47 retyped (CORPUS-107), and CORPUS-87, CORPUS-98, CORPUS-99, CORPUS-103, NET-11 and SELF-3 verified

- **Verified:** CORPUS-87, CORPUS-98, CORPUS-99 and CORPUS-103, in `forge-legacy`'s extended run 41762493256 (#281,
  main synced in). The Forge 47 corpus client got past its first resource reload and its first tick, with no Mixin
  error for ImmediatelyFast's AppleSkin mixin, and created its world. The corpus server read Farmer's Delight's and
  Supplementaries' loot modifier lists, and parsed its recipes but two of Supplementaries' that hold Farmer's Delight's
  `tool_action` ingredient (now CORPUS-106). NET-11, in that run and #281's PR run 41763286950: the test mod's
  ingredients come back from the network as they went. SELF-3, in #282's PR run 41763450011: the Forge 26.3 client
  with Fabric API drew a falling Fabric block model as a moving block. Their rows move to FINDINGS.
- **CORPUS-105** (new, P0; `forge-legacy`'s `LivingEntityDropCaptureMixin`, in #283): the corpus client's integrated
  server then crashed at the first mob death. Porting Lib ports Forge's drop capture to Fabric under Forge's names, so
  on Forge its hooks use Forge's capture, and Forge 47 takes the drops for its own drops event before Porting Lib's hook
  at the method's return, which found none and threw. Forge's event still fires first. Then the drops stay captured for
  the hooks at the return, and Fabricated's own hook there, applied after the class's other mixins, adds what is still
  captured to the level, as Forge's code did. Where a listener cancels Forge's event, the capture is left empty, so a
  mod's hook still finds a collection and adds nothing, and the cancellation keeps its meaning. Undoing Forge's own
  event instead would change what every Forge mod listening to it sees. The test mod adds a hook of Porting Lib's shape
  and kills a pig (a server smoke check). UNVERIFIED on NeoForge 21.1, where Porting Lib for 1.21.1 has the same hooks.
- **CORPUS-107** (new, P1; `PrivateFieldReads`, `RestoredFields.bridgedFields`, new): on the Forge 47 corpus client,
  REI's default client plugin failed with `NoSuchFieldError` as it read a brewing mix's `from`, which Forge 47 keeps as
  a holder, so none of its later displays registered. CORPUS-37's bridge, which returns the field's value as vanilla's
  type, served only a mod's accessors of the field. A Fabric mod's own read of a field by a type the game's class
  doesn't give it now calls the bridge, where Fabricated's in-game mod declares one for that field and type, as a read
  of a private field calls the platform's getter (CORPUS-64). The bridges are read from the in-game mod's mixins, as
  pre-flight already read them. Only Forge 47's in-game mod has bridges, so nothing changes elsewhere; the forge-legacy
  sync brings it there.
- **New findings:** CORPUS-106 (P2, UNVERIFIED: Farmer's Delight's `tool_action` ingredient, split from CORPUS-99),
  CORPUS-108 (P2, UNVERIFIED: one of Artifacts' spawn eggs has no entity type as EMI, JEI and REI list its tab),
  CORPUS-109 (P2, UNVERIFIED: the test mod's recipe conditions on the corpus client), CORPUS-110 (P3: the test mod's
  fluid type check took Porting Lib's method of Forge's name; fix in #283) and CORPUS-111 (P3, UNVERIFIED: a null
  collection of search stacks on the corpus client). #283's evidence step prints what each open one turns on.
- **Merged:** #280 (`main`, CORPUS-103), #281 (`forge-legacy`: CORPUS-99, NET-11, Forge 47's constructor point and main
  synced in) and #282 (`forge`, main synced in), each with its CI green. Open: #283 (`forge-legacy`, CORPUS-105 and
  CORPUS-110).
- **Tests:** `PrivateFieldReadsTest.aModsReadOfAFieldThePlatformRetypedCallsFabricatedsBridge` and
  `aBridgedFieldIsReadAsItIsWithoutTheBridge`, and `RestoredFieldsTest` (new), which reads a bridge mixin of Forge 47's
  shape from an in-game mod directory. The `forge-legacy` test mod's drop capture check (`ForgeDropCaptureTest`) and its
  fluid type check's fix are in #283.

## 2026-11-04: Fabric mods' hooks into constructors on Forge 47 through Fabricated's own injection point (CORPUS-103), Fabric API's custom ingredients and Porting Lib's crafting size on Forge 47 (CORPUS-99, NET-11), and CORPUS-95, CORPUS-97 and CORPUS-101 verified

- **CORPUS-103** (`ConstructorPoint`, new; `ConstructorRepairs.constructorPointRepairs`; forge-legacy's
  `ConstructorInjectionPoint`, new): with CORPUS-101 fixed, the Forge 47 corpus client stopped later in its first
  resource reload, with a `NullPointerException` in the particle engine's reload. Dripstone Fluid Lib registers its
  particles' providers from a hook into `Minecraft`'s constructor, shifted 2 past the particle engine's construction,
  and pre-flight had left that hook out: Forge 47's Mixin 0.8.5 takes an `@Inject` into a constructor only at a return,
  and CTOR-4's wrapper took only a hook at a call. Its redirect of the particle reload then read sprite sets that were
  never made. On 0.8.5, pre-flight now names Fabricated's injection point in place of such a point placed after the
  constructor's `super()` call (a handler that isn't cancellable). Forge 47's loader registers that point with Mixin; it
  finds what the original point finds, moved by its shift, and Mixin takes it anywhere in a constructor, as `unsafe`
  does from 0.8.6. It replaces CTOR-4's MixinExtras wrapper, whose code (`constructorCallWrappers`,
  `HandlerBridges.constructorCallWrapper`) is gone. On 0.8.7 such a point is marked `unsafe` as before, its shift now
  counted. The forge-legacy test mod adds a hook of Dripstone's shape into `Commands`' constructor, which the server and
  client smoke checks need, and CTOR-4's hook goes through the point too.
- **CORPUS-99 and NET-11** (forge-legacy, with the next sync): read in Forge 47's, Fabric API's and Porting Lib's
  sources. Forge's patch of `Ingredient.fromJson` reads every ingredient itself before Fabric API's hook can, and
  Fabric API's hook of vanilla's object read then refused each custom ingredient, so every recipe naming one failed.
  The in-game mod now reads an object with `fabric:type` as that custom ingredient where Forge reads an ingredient.
  Porting Lib's crafting size never reached Forge's reader, which checks its own: a size given to Porting Lib is now
  given to Forge, so Create's large mechanical crafting recipes can load. Forge and Fabric API both write -1 before an
  ingredient of their own on the network, and Fabric API's reader took Forge's for its own (NET-11, new): Forge's types
  are now read by Forge. The test mod reads a `fabric:any` alone and in an array, and sends both through a buffer and
  back. Farmer's Delight's `tool_action` ingredient type stays open; the evidence step prints its classes.
- **Verified:** CORPUS-95, in `forge`'s extended run 41755238645 (#278 merged): the Forge 64 corpus client created and
  saved its world. CORPUS-97 and CORPUS-101, in `forge-legacy`'s extended run 41755235266 (#277 merged): no unknown
  condition type on the corpus server, and the client's first resource reload read its item models. Their rows move to
  FINDINGS. CORPUS-87's report section names the handler applied; its first tick waits for CORPUS-103.
- **CORPUS-104** (new, P2, UNVERIFIED): the Forge 61 and 64 corpus clients can't read Artifacts' and Terralith's
  conditional pack overlays ("Unknown resource condition key", Fabric API's own `fabric:not` among them), likely read
  before Fabric API registers its condition types.
- **Merged:** #277 (`forge-legacy`, CORPUS-97 and main synced in), #278 (`forge`, main synced in) and #279 (`main`,
  CORPUS-98), each with its CI green.
- **Tests:** `MixinPreflightTest.anInjectJustAfterAConstructionInAConstructorIsTakenWhereMixinTakesOnlyReturns` replaces
  CTOR-4's wrapper test. It covers a hook shifted 2 past a construction, taken through the point on 0.8.5 and marked
  unsafe on 0.8.7, and one at the `super()` call, left out on both. CTOR-2's test checks the point on 0.8.5. 487 core
  tests pass.

## 2026-11-04: A mixin's own field that the platform declares final (CORPUS-101), two mixins' unique fields of one name on Forge (CORPUS-95), Fabric API's recipe conditions on Forge 47 (CORPUS-97), Fabric jars' loot modifier lists left as they are on Forge (CORPUS-98), AppleSkin's tooltip mixin verified on Forge 47 (CORPUS-96), and the Forge 47 corpus's evidence read (CORPUS-87, CORPUS-93, CORPUS-97 to 99, CORPUS-102)

- **CORPUS-98** (`PlatformDescriptor.readsNeoForgeLootModifiers`, new): the CORPUS-23 overlay turns off a Fabric jar's
  global loot modifiers with NeoForge's never-condition, which only NeoForge reads. On Forge it replaced Farmer's
  Delight's, Supplementaries' and Porting Lib Base's `forge` lists with a stub without `replace`, so Forge 47's manager
  and Porting Lib's both failed on them. Forge 47 to 66 read only the lists in `forge`'s namespace and the modifiers
  they name (read in MinecraftForge's sources), so on Forge the overlay now leaves loot modifiers as the jar ships
  them, and Porting Lib reads them as on Fabric. Forge 47's descriptor must answer the same, and it wrapped Forge's
  method by method, which is how PLAT-6 happened: `PlatformDescriptor.FORGE` is now an instance of
  `PlatformDescriptor.Forge`, which Forge 47's descriptor extends from the next sync. It reaches Forge 47 then.
- **CORPUS-97** (forge-legacy, #277): Forge 47's `CraftingHelper.getCondition` now asks Fabric API's resource
  conditions for a type Forge has no serializer of, and tests that condition on the condition's JSON, as Moonlight's
  bridge does on Fabric. Supplementaries names its own flag condition there. The test mod registers a Fabric condition
  and ships two recipes naming it, which the server smoke checks.
- **Syncs (#277 `forge-legacy`, #278 `forge`):** main synced in with CORPUS-95's fix. Both test mods add two mixins
  with a unique counter of one name, which the server smoke checks keep apart. On `forge`, the CORPUS-95 evidence
  step and the corpus client's Mixin export are gone. On `forge-legacy`, the evidence step prints the condition types
  Forge still doesn't know, the CORPUS-99 recipes (matched on the exception line, no longer catching CORPUS-97's
  `sign_post` recipes) and the report's section on other mods' mixins into Fabric mods (CORPUS-87). Extended runs on
  both verify CORPUS-95, 97, 101 and 87.

- **CORPUS-95** (`MixinRepairs.uniqueFieldRepair` and `InstalledClasses.fieldAdders`, new): the Forge 64 corpus client
  stopped creating its world. #274's evidence step showed why. Fabric API's screen mixin and SpruceUI's (in
  LambDynamicLights) both add `@Unique private Screen tickingScreen` to `Minecraft`, and both hook the loading screen's
  tick. Fabric's Mixin renames the later field, as the earlier mixin took the name. SpongePowered's, which Forge runs,
  prepares every mixin of a class before it adds any field, so it renamed neither and the two mixins shared one field.
  SpruceUI's hook cleared it before Fabric API's read it. Where the running Mixin doesn't see other mixins' fields,
  pre-flight now renames such a field (one that isn't public, and that another installed mixin also adds), with its
  uses in the mixin and its nested classes. `MixinCompat.shadowsMixinFields` is now `seesMixinFields`, as it covers
  both this and CORPUS-74.
- **Merged:** #274 (`forge`, the CORPUS-95 evidence and the FRAPI test mod's twinned block), #275 (`main`,
  CORPUS-101 and the evidence below) and #276 (`main`, CORPUS-95's fix; one 26.2 client job timed out opening its
  window and passed on its one re-run), each with its CI green.

- **CORPUS-101** (`MixinRepairs.platformFinalFieldRepair`, new): with CORPUS-96 fixed, the Forge 47 corpus client got
  past its entrypoints. It then stopped in its first resource reload with an `IllegalAccessError`. Porting Lib's
  `ItemTransformMixin` declares `rightRotation`, the field it ports from Forge, and its setter writes it. Forge 47 declares
  that field final. Mixin adds a mixin's field only where the target has none of that name and type, so the setter wrote
  Forge's final field. Pre-flight now declares such a field (one the mixin writes outside its constructors) a mutable
  shadow, so Mixin makes the platform's field writable. It applies on every platform, and reaches Forge 47 with the next
  sync.
- **Verified on Forge 47** (#271 merged, PR run 41747090265 and extended run 41747101353): CORPUS-96. Fabricated's report
  on the corpus client lists no entrypoint failures, and its logs have no `ClassCircularityError` or `StackOverflowError`.
  Its row moves to FINDINGS. CORPUS-87 is partly verified: AppleSkin's client entrypoint ran with no Mixin error. Its
  first-tick check waits for CORPUS-101.
- **Evidence read** from the same run's evidence step:
  - CORPUS-97: Moonlight's Fabric bridge tests Forge-style recipe conditions through Fabric API's registered ones.
    Forge 47's own check of `conditions` runs first.
  - CORPUS-98, now P1: the loot modifier lists Forge 47 and Porting Lib fail on are Fabricated's own CORPUS-23 stub, with
    NeoForge's never-condition and no `replace`. It replaced Farmer's Delight's, Supplementaries' and Porting Lib Base's
    lists, so none of their loot modifiers applies.
  - CORPUS-99: the oversized patterns are Create's 5 by 5 mechanical crafting recipes, and Create's mud mixing recipe
    has a custom ingredient in its list.
  - CORPUS-93: Forge 47's `renderComponentTooltip` gathers item-aware tooltip components itself.
  - CORPUS-102 (new, P2): Forge 47 doesn't know Supplementaries' and Porting Lib's model loaders, so 29 of
    Supplementaries' block models are missing.
- **Forge (#274):** main synced into `forge`, with forge-shared's manifest mixin lists as on `forge-legacy`, an
  evidence step for CORPUS-95 on Forge 64, and the FRAPI test mod's wrapped broken block twinned in its chunk section.
  The "wrapper kept" check no longer waits for a server renewal, which a lagging integrated server missed on 26.2.
- **Tests:** `MixinPreflightTest.aMixinsOwnFieldTheTargetDeclaresFinalIsMadeAMutableShadowWhereTheMixinWritesIt`
  covers the repaired shape, and three it leaves alone: a target field that isn't final, a write only in a constructor,
  and vanilla's class without the field.
  `MixinPreflightTest.aUniqueFieldAnotherModsMixinAddsTooIsRenamedWhereMixinSeesOnlyTheTargetsOwnFields` covers the
  rename in the mixin and its anonymous class, and five cases it leaves alone: Fabric's Mixin, only the mod's own mixin
  adding the field, a target that declares it, a public field, and a `@Unique` Mixin doesn't read.
  `PipelineTest.onForgeAFabricJarsLootModifiersAreItsOwn` checks that on Forge's descriptor a jar's `forge` and
  `neoforge` lists and its modifier stay the jar's own. 487 core tests pass.

## 2026-11-03: Platform mods' static handlers for Fabric mods' methods on Forge 47 (CORPUS-87), AppleSkin's tooltip mixin circular again (CORPUS-96), the Forge corpus fixes of #268 and #271 verified (CORPUS-79, CORPUS-90, CORPUS-91, CORPUS-94), and the Forge corpus's next stops (CORPUS-95, CORPUS-97 to 100)

- **CORPUS-87** (`NativeModMixins`, new; `FabricClassTransforms.beforeMixin`): ImmediatelyFast's Forge side, which
  Forge 47 loads natively, has a mixin into AppleSkin's `HUDOverlayHandler` with a static `@Inject` handler, written
  for AppleSkin's Forge build. The corpus has AppleSkin's Fabric build, whose method is an instance one, and Mixin
  0.8.5 refuses a static handler there, so the Forge 47 corpus client crashed in its first tick. Where the running
  Mixin refuses it (Forge 47 only: Mixin 0.8.6 and later take it), such a handler is applied as an instance handler,
  as the mod's Fabric side declares it, and the report says so. A handler the mixin calls itself, one Mixin finds
  through a refmap, and one without code or synchronized are left as they are and reported. Forge 47's half lists the
  mixins each Forge mod's manifest `MixinConfigs` names (`NativeModMixins.manifestMixins`; nested Forge mods' through
  `NestedNeoForgeJars.readFile`) and comes with the next sync; with it, pre-flight on Forge also sees the members Forge
  mods' mixins add to Fabric mods' classes.
- **CORPUS-96** (`AccessorShapedMixins.ofRepaired`, `ModTranslator.repairs`): CORPUS-91's fix makes an interface
  mixin's `@Inject`s handlers Fabricated applies, public and synthetic, instead of leaving them out. Mixin takes an
  interface mixin whose methods are all synthetic for an accessor mixin, so AppleSkin's `TooltipComponentMixin`, which
  extends its target, made `ClientTooltipComponent` its own supertype again, as in CORPUS-76: on the Forge 47 corpus
  client REI's main entrypoint threw `ClassCircularityError`, and five client entrypoints `StackOverflowError`. An
  interface mixin the repairs leave in that shape no longer extends its targets, and one keeping a handler Fabricated
  applies is never left out whole. It reaches Forge 47 with the next sync.
- **Verified on Forge 61 to 66** (#268): CORPUS-79 (the test mod's frames probe on every version in PR run
  41718380187; in extended run 41718376778 the Forge 61 corpus client reached its world and the Forge 64 one got past
  ResourcefulLib's hook) and CORPUS-90 (the test mod's loot check on every version).
- **Verified on Forge 47** (#271, PR run 41722621312 and extended run 41723295489): CORPUS-91 (the test mod's oxidizable
  pair; Create's main entrypoint ran on the corpus server and client) and CORPUS-94 (the test mod's bucket accessor; the
  corpus server got through its data reloads and started). The four move to FINDINGS.
- **New on the Forge 47 corpus server**, now that it starts: Supplementaries' recipes fail Forge's condition check on
  `supplementaries:flag` (CORPUS-97, P1), Farmer's Delight's global loot modifier list doesn't read (CORPUS-98), 16
  recipes fail on custom ingredients in arrays or oversized patterns (CORPUS-99), and owo's language file is skipped
  (CORPUS-100). They're open; the next run's evidence step prints the files.
- **CORPUS-95** (new, open): the Forge 64 corpus client then crashed creating its world, with "Screen cannot be
  null" from Fabric Screen API's after-tick hook of the loading screen. Forge 64's `Minecraft` patch leaves
  `doWorldLoad` as vanilla has it, so the next Forge run's evidence step prints that method and the mixins merged into
  `Minecraft`.
- **Tests:** `NativeModMixinsTest`: a static handler for a Fabric mod's instance methods is applied as an instance
  one, and one for a static method is not; a handler found through a refmap, one the mixin calls, and a mixin
  selecting by pattern or targeting its own mod's class are left as they are; the rewritten handler does what the
  static one did, from compressed and expanded frames; a jar manifest's configs list their mixins for the side.
  `NestedNeoForgeJarsTest` reads a nested jar's manifest.
  `PipelineTest.anInterfaceMixinsInjectAtHeadIsKeptForFabricatedToApplyWhereMixinDoesnt` now expects the AppleSkin-shaped
  mixin without its target among its interfaces, and a mixin with one injector applied and one left out to stay listed.
- **CI:** core tests locally (484); the PR run on this change.

## 2026-11-03: Mob buckets' entity type on Forge 47 (CORPUS-94), Forge 66's own loot table naming (CORPUS-90), and the Forge syncs of #270

- **CORPUS-94** (`MixinRepairs.retypedFieldBridge`): pre-flight points an accessor of a field the platform replaced at
  the bridge Fabricated's in-game mod adds for it, as it did for a field the platform gave another type (CORPUS-37).
  Forge 47 replaced `MobBucketItem`'s entity type field with a supplier, so Supplementaries' accessor of it was left out
  and its dispenser behaviours stopped the corpus server's first data reload. Forge 47's in-game mod gets the bridge
  (the bucket's `getFishType`) with the next sync. A target with neither the field's own type nor the bridge is
  reported as before.
- **CORPUS-90 on Forge 66** (`forge`, #268): the earlier entry took Forge 61 to 65's hook as the only one left. Forge
  66 names each loot table itself, in `ForgeHooks.onJsonDataParsed`, after Fabricated's hook has handed it to Fabric's
  events (read in Forge 66's source), so a table Porting Lib Loot named as it was built would stop the load there too.
  The in-game mod's Forge 66 loot config wraps that call to leave a table that already has its name.
- **Syncs:** main is merged into `forge` (#268: the frames repair rewritten for Forge 61 to 66, the loot naming guard,
  the test mod naming dirt's table) and `forge-legacy` (#271: the interface mixins' injectors, a test mod check that a
  pair Fabric API's `OxidizableBlocksRegistry` registers is in vanilla's oxidation map). Their extended runs verify
  CORPUS-79, CORPUS-90 on Forge 61 to 66 and CORPUS-91.
- **Tests:** `MixinPreflightTest.anAccessorOfAFieldThePlatformReplacedInvokesFabricatedsBridge`: with the bridge, an
  accessor of a field the target no longer has invokes it; without it, pre-flight reports the field missing.
- **CI:** core tests locally (480); the PR run on this change.

## 2026-11-03: Forge's compressed frames (CORPUS-79), Porting Lib Loot's table names (CORPUS-90), interface mixins' injectors on Forge 47 (CORPUS-91), and Forge 47's corpus fixes verified

- **Verified on Forge 47** (extended run 41703581030, after #267): CORPUS-86 (the corpus server loaded Moonlight's
  data packs), CORPUS-37 (Porting Lib's accessors and the modules needing them loaded on the server and client),
  CORPUS-77 (owo's client entrypoint ran), CORPUS-80 (Farmer's Delight's entrypoints ran, Supplementaries and Moonlight
  loaded, and the client got past `RecipeBookManager.init`) and CORPUS-84 (the client baked its models). Their rows,
  and CORPUS-36's, which CORPUS-80 fixed, are in `FINDINGS.md`.
- **CORPUS-79, corrected** (`RecordedFrames.counted` and `withExpandedFrames`, new; `droppingChops`, `asFullFrames`
  and `mayDropLiveLocals` removed): the repair the earlier entry describes never ran on Forge 61 to 66, and the Forge
  test mod's probe failed on all four versions (#268's PR run 41703553076 and extended run 41703586244).
  - **Why:** it took the frames Mixin walks to be expanded, as McModLauncher's ModLauncher reads a class. Forge's own
    fork of ModLauncher (10.2, read in its source) reads it with its frames compressed, so the frames Mixin walks state
    only each frame's change, and nothing in the walk corrects the count.
  - **The fix:** before mixins apply to a class a Fabric mod's mixin targets, the Forge branches' Mixin extension finds
    the methods whose locals Mixin would count wrong at some frame (`counted`, from the frames Mixin recorded against
    the same frames expanded) and records their frames again from the method with its frames expanded
    (`withExpandedFrames`, as ASM expands them). Mixin then counts each frame's own locals, as with its
    `CLASSREADER_EXPAND_FRAMES` option, and as Mixin 0.8.5 on Forge 47 and Fabric's Mixin do. It goes into the Forge
    branches with the next syncs.
  - **Decision:** only those methods are recorded again, and only in classes a Fabric mod's mixin targets, so Forge
    mods' injectors elsewhere see Mixin's frames as on Forge without Fabricated. Setting Mixin's option for the whole
    game would change every Forge mod's locals.
- **CORPUS-90** (NeoForge's `LootBridge`; `forge-legacy`'s `LootDataManagerMixin` in #269): with CORPUS-86 fixed, the
  Forge 47 corpus server stopped loading its loot tables: "Attempted to rename loot table ... this is not supported".
  Porting Lib Loot names every table as its builder builds it, and Fabricated's hooks named the rebuilt table again,
  which Forge refuses, even by the same name, as do NeoForge 21.1 to 26.2 and Forge 61 to 65. The hooks now name a
  rebuilt table unless it already has that name. Forge 61 to 65's hook gets the same fix with the next sync.
  Verified on Forge 47 after #269 (extended run 41712171106): the corpus server loaded its loot tables, Porting Lib
  Loot naming every one.
- **CORPUS-91 and INTERFACE-1** (`InterfaceInjects`, new): Forge 47's Mixin 0.8.5 applies no injector in an interface
  mixin and drops one with a non-public method, so pre-flight left such injectors out. Fabric API's `OxidizableMixin`,
  which makes vanilla's oxidation map mutable for its registry, was one, so Create's main entrypoint threw putting its
  copper in the map.
  - **The fix:** where Mixin applies no injector in an interface mixin, translation makes an `@Inject` at `HEAD`,
    `RETURN` or `TAIL` (cancellable or not, its handler taking the callback info alone or after the target's
    parameters) a public synthetic method, which 0.8.5 merges into its target, named for its mixin and marked with
    where it injects. Once the target's mixins have applied, the Forge branches' Mixin extension makes it private
    again and calls it at those points as Mixin's `CallbackInjector` does, failing the class where it injects fewer
    times than its injector requires, as Mixin does. The report says which handlers Fabricated applies and why it
    can't apply the others, which are left out as before. The extension's half goes into `forge-legacy` with the
    next sync.
  - **Decision:** the general fix rather than a patch of the copper map alone. AppleSkin's tooltip hook, Cardinal
    Components' bucket hooks and Fabric API's data generation hooks are the same kind of injector, and Mixin's own
    merge rewrites the handler's code for its target, so Fabricated only adds the calls. Other injectors in
    interface mixins (Fabric API's and owo's recipe remainders, Porting Lib's `@WrapOperation`) stay left out.
- **New findings:**
  - CORPUS-91: Create's main entrypoint throws on Forge 47, as vanilla's oxidation map stays immutable without Fabric
    API's interface mixin, which Forge 47's Mixin doesn't apply (P0).
  - CORPUS-92: Supplementaries' custom block models fail on the Forge 47 client: neither Forge's nor Porting Lib's
    loader registry has its loaders (P2, cause UNVERIFIED).
  - CORPUS-93: Porting Lib's GUI utilities are disabled on the Forge 47 client, as a call its `@ModifyArgs` hooks isn't
    in Forge's method (P2).
  - CORPUS-87, raised to P0: ImmediatelyFast's Forge AppleSkin hook, which Forge loads natively, now crashes the Forge
    47 client at its first tick.
  - CORPUS-94: with CORPUS-90 fixed, the Forge 47 corpus server stops in its first data reload, as Supplementaries
    reads `MobBucketItem`'s entity type through an accessor of a field Forge 47 replaced with a supplier (P0).
- **Tests:**
  - `RecordedFramesTest`, rewritten: Forge's shape counts 8 then 4 locals where there are 7 then 6, and right once
    recorded expanded, with compressed or expanded frames walked; vanilla's shape is over-counted; a chopped long is
    counted as one slot; a method Mixin counts right counts the same; the expanded frames are ASM's `EXPAND_FRAMES`
    ones for an instance method, a constructor with uninitialized values, and a static method with every kind of
    argument.
  - NeoForge's test mod names dirt's table from MODIFY and a builder mixin, and its loot check requires the table to
    load with that name.
  - `InterfaceInjectsTest`, new: handlers marked in translation and merged into an interface are called at `HEAD`
    (cancelled with a value), at each `RETURN` (cancelled at one, with another value), at the `RETURN` an ordinal
    counts, at a `TAIL` returning a long and in a default method, with the callback info's id as Mixin's; the code
    is verified as the class loads; handlers it can't apply are refused with why; a handler finding too few points
    fails the class.
  - `PipelineTest`: AppleSkin's shape, an interface mixin extending its target, keeps its `HEAD` inject for Fabricated
    on Forge and stays as it is where Mixin applies it; the CORPUS-76 test now injects at a call, which Fabricated
    leaves out.
  - The tests' class loader for compiled classes is `testutil.BytesClassLoader`, shared, where three tests each had
    a copy.
- **CI:** core tests locally (479); the PR and extended runs on this change.

## 2026-11-03: Moonlight's codec on Forge 47 (CORPUS-86), owo's and Porting Lib's fixes, and Forge's miscounted frames (CORPUS-79)

- **Verified:** CORPUS-85 (#261 on `forge`; extended run 41682699918): the Forge 65 and 66 corpus clients joined their
  worlds. CORPUS-72 (extended run 41681558702, after #265's sync): Magna and Modern Industrialization loaded on the
  Forge 47 corpus server and client. CORPUS-80 on Forge 61 to 66 (extended run 41682699918): Farmer's Delight loaded
  and ran its entrypoints on the Forge 61, 64, 65 and 66 corpus servers and clients, and every server started.
  CORPUS-85's and CORPUS-72's rows are in `FINDINGS.md`; CORPUS-80 stays open for Forge 47.
- **CORPUS-86** (`IntermediaryRemapper.plainMethod`, `Supertypes`, new; `MappingTable.ownPlainMethod` and
  `isPlainMethod`, `ClassIndex.supertypes`, new; `JarRemapper`): the Forge 47 corpus server stopped loading data packs
  with an `AbstractMethodError` for Moonlight's `CaveFilter.Type`.
  - **The cause:** Intermediary leaves `PlacementModifierType.codec()` under its official name, and SRG names it
    `m_191869_`. PLAIN-1 renamed such a method by its owner, or by name and descriptor where the descriptor names a
    Minecraft class. Moonlight's override returns DataFixerUpper's `Codec`, so it kept `codec`, and the interface's
    method had no implementation.
  - **The fix:** a plain method a mod's class declares, or a call names, takes the name of the same method in its
    nearest supertype declaring it, through the jar's own classes, then the game's. Only Forge 47's SRG table has
    plain methods, so nothing changes on NeoForge or Forge 61 to 66.
  - **Limit:** a class extending another Fabric mod's class isn't followed into that mod.
- **CORPUS-77** (`Pipeline.builtinFiles`): owo's client entrypoint threw "Mod mixinextras has no root path" on Forge
  47. owo's data loader asks every mod for its root, and Fabricated's MixinExtras container took its files from
  NeoForge's mod, which Forge doesn't have. On Forge they are now the in-game mod's, which nests MixinExtras.
- **CORPUS-37, core half** (`MixinRepairs.retypedFieldBridge`, new; `RestoredFields`, `MixinNames`): an `@Accessor`
  of a field the platform gave another type becomes an `@Invoker` of a getter Fabricated's in-game mod adds for the
  field, `fabricated$get$` and the field's runtime name, where the in-game mod has one. It keeps its own name and
  descriptor, so callers are served as before. Pre-flight reads the bridges' declarations from the in-game mod's
  mixins. Without a bridge the accessor still fails pre-flight. The bridges for Forge 47's brewing mix and particle
  providers, which Porting Lib's accessors read, go in with the next `forge-legacy` sync.
- **CORPUS-79, core half** (`RecordedFrames`, new): the cause of ResourcefulLib's crash on the Forge 61 and 64 clients
  is found in Mixin 0.8's source.
  - **The cause:** Mixin computes the locals at an injection point with frame sizes it recorded from the class read
    without expanded frames. It records an appending or chopping frame as at least the method's argument slots.
    Forge's `renderScreenEffect` appends three locals and later chops one: Mixin counts four live locals where six
    are, and drops the `PoseStack` the hook takes.
  - **The check:** `RecordedFrames.droppingChops` walks a method as Mixin does and finds the chops leaving fewer
    locals than their expanded frames state, each judged after the earlier ones are repaired.
  - **Next:** before mixins apply to a class a Fabric mod's mixin targets, Fabricated's Mixin extension on Forge records
    each such chop as a full frame of the locals it states (`RecordedFrames.asFullFrames`). Mixin reads that as the
    frame's locals and none beyond, and every other frame stays as Mixin recorded it, so the locals Mixin finds
    elsewhere don't change. That goes into both Forge branches with the next syncs.
- **New findings:**
  - CORPUS-87: ImmediatelyFast's Forge AppleSkin compat mixin fails against AppleSkin's Fabric build on the Forge 47
    client, and AppleSkin's client entrypoint throws (P2).
  - CORPUS-88: REI can't encode Farmer's Delight's `DecompositionDisplay` on the Forge 65 and 66 clients (P3, not yet
    compared with Fabric).
  - CORPUS-89: a mod whose nested mod is disabled loads and fails at its entrypoint, instead of being disabled with
    the nested mod's reason (P2, split from CORPUS-72).
- **Tests:**
  - `RemapTest.anOverrideOfAMethodOnlySrgRenamesTakesItsNameFromTheTypeItInherits`: an interface, a mod's superclass,
    a game superclass, another plain method, and a mod's own method, which keeps its name.
  - `RecordedFramesTest`: Forge's frame shape drops the local, and none once repaired; a second chop is judged after
    the first's repair; appends of one local each drop none; frames that don't line up with the recorded ones are left
    alone.
  - `PipelineTest.aFieldThePlatformRetypedIsReachedThroughFabricatedsBridge` and
    `MixinPreflightTest.anAccessorOfAFieldThePlatformRetypedInvokesFabricatedsBridge`: with and without a bridge.
  - `PipelineTest.builtInModsHaveTheRootOfWhatProvidesThem`: MixinExtras' root, with and without NeoForge.
- **CI:** core build and tests pass locally (476 tests). The syncs into `forge-legacy` and `forge` carry these, with
  the Forge halves of CORPUS-37 and CORPUS-79, and their extended runs verify them.

## 2026-11-03: Magna's hammers on Forge 47 (CORPUS-72), and Forge's recipe book `init` for Farmer's Delight (CORPUS-80)

- **CORPUS-72** (`CallRepairs.movedCallRepairs`, `vanillasPlace` and `movedInto`, new; `PatchAlignment.token` now
  package-wide): pre-flight disabled Magna on Forge 47, and Modern Industrialization, whose items extend Magna's tools
  and which doesn't name its nested Magna as a dependency, failed at its entrypoint.
  - **The cause:** Magna's hammers break their area from an `@Inject` at `ServerPlayerGameMode.destroyBlock`'s
    `playerWillDestroy` call, which cancels the break. Forge 47's patch moved that call, with vanilla's `removeBlock`
    and `destroy`, into a `removeBlock` of its own that the creative and the survival branch each call, and which
    reaches `playerWillDestroy` through its extensions' `onDestroyedByPlayer`.
  - **The fix:** an `@Inject` at a call the patch moved out of the method, into methods the patch added to the
    game's classes or the platform's code, moves to the place vanilla made the call. That place is found between
    calls both versions make exactly once (the last before the call and the first after it), as an alignment of all
    instructions can't tell it where the patch adds statements looking like vanilla's (Forge's `onBlockStartBreak`
    check). The point moves only when the patched code between those two calls does what vanilla's did, apart from
    loading values: the same jumps to the same places, no jump in from elsewhere, no try block. And the method must
    still make the call. Only an `@Inject` capturing no locals and taking nothing after its `CallbackInfo` moves.
  - **Why not the patch's calls:** at `removeBlock`'s calls, Magna's hook would run after the survival branch damaged
    the tool, and once more for each block of the area Magna checks through `destroyBlock`.
  - **Still open:** a mod whose nested mod is disabled fails at its entrypoint rather than being disabled with it.
- **CORPUS-80 on Forge 47, continued** (`EnumValuesMixins.initKeepsToEnum`, new; `ModTranslator.valuesMixin`'s
  report line). The extended run after #263's sync (41675005964) made Fabric ASM's constants.
  - **The cause:** Farmer's Delight's entrypoint then failed with a `NullPointerException`. Forge's `create` runs `init`
    on each constant it makes, and Forge 47's `RecipeBookType.init` registers the type's tags with
    `RecipeBookSettings`. That ran `RecipeBookSettings`' class initializer while `RecipeBookType` was still initializing
    from `FarmersDelight`'s. The mod's own mixin there adds its type's tags from `FarmersDelight.RECIPE_TYPE_COOKING`,
    which was still null. The client then stopped in Forge's `RecipeBookManager.init`, as the meals category's
    supplier made an item stack of an item the failed entrypoint never registered.
  - **The fix:** Forge's `init` is skipped for the mod's constants also where it reaches another class than the enum.
    Fabric gives them no such hook, and the mod adds its tags itself. An `init` keeping to the enum, as Forge 47's
    `MobCategory.init` filling the map its codec reads, still runs. This reverses the earlier entry's call that Forge
    47's `RecipeBookType.init` should run because it returns.
- **Tests:**
  - `MixinPreflightTest.anInjectionAtACallThePatchMovedIntoAMethodOfItsOwnStaysAtVanillasPlace` compiles a vanilla
    and a Forge-shaped `destroyBlock` with javac and checks that the hook moves before the creative branch. It also
    checks three cases where the hook stays: without vanilla's code, with the patch damaging the tool before the
    branch, and with the patch taking the call out.
  - `EnumValuesMixinsTest`: Forge 47's `RecipeBookType.init` is skipped, and an `init` keeping to the enum isn't.
- **CI:** core build and tests pass locally (468 tests); the mixin inventory check passes. #263 (forge-legacy) and #261
  (forge) carry the earlier fixes; the next syncs carry these, and Forge 47's extended run verifies them.

## 2026-11-03: Fabric ASM's enum additions, for Farmer's Delight on Forge 47 (CORPUS-80)

- **CORPUS-80 on Forge 47** (`EarlyRisers`, `ModTranslator.earlyRisers`, new; `ModTranslator.processMixins`):
  Farmer's Delight adds its recipe book types and search categories with Fabric ASM, whose Mixin plugin can't run on
  Forge. That plugin runs the mod's early riser and serves the enum mixins it makes from Fabric's class loader. Forge's
  class loader takes no added classes, so Mixin dropped the config, and the mod's entrypoint failed on
  `ClassTinkerers.getEnum`.
  - **The fix:** Fabric ASM's config is left out, with an INFO line. Translation reads each early riser's
    `enumBuilder(...).addEnum(...).build()` calls from its code, without running it, and writes the constants as
    enum mixins of its own, in a config it generates. The platform's way with enum mixins takes them from there:
    ENUM-7's ordinary mixin calling Forge's `create` factories on Forge, NeoForge's enum extension file on NeoForge.
  - **Arguments:** given ones are written as constants. Supplied ones come from a helper class next to the
    supplier's class, which runs the supplier as the enum is initialized, once per constant, and fails as Fabric ASM
    does on an array of the wrong length. The supplier's method stops being private so the helper can call it.
  - **Not read:** an early riser doing anything else (another of Fabric ASM's tools, a call of other code, a loop)
    adds nothing, and the report says why. A mod shipping Fabric ASM's access transformer (`silky.at`), which nothing
    applies, gets a warning.
  - Written from Fabric ASM's README, not its MPL-2.0 code (`NOTICE`).
- **Tests:**
  - `EarlyRisersTest` reads an early riser shaped like Farmer's Delight's on a server and a client, with the mapping
    resolver's names. It also reads given arguments of each kind and a lambda supplier, and names the reason for
    five risers it can't read.
  - It loads the generated mixin, helper and supplier class and runs them. The constants are made, the supplier's
    array is passed and then forgotten, and a wrong length fails with Fabric ASM's message.
  - `PipelineTest.fabricAsmsEarlyRisersEnumConstantsComeFromEnumMixinsOfFabricatedsOwn` runs the pipeline with
    Forge's descriptor and Mixin 0.8.5 on a client. It checks that the generated mixins become ordinary ones with the
    enums' `create` factories, that Fabric ASM's config is left out, and that an unreadable early riser and a
    `silky.at` each warn while the mods still load.
- **CORPUS-79 evidence** (on `forge`, #261): the extended corpus client runs with `-Dmixin.dumpTargetOnFailure=true`.
  The bytecode step prints Mixin's dump of `ScreenEffectRenderer` as it had it when ResourcefulLib's hook failed: the
  mixins merged into it before, and the method's code and locals.
- **Docs:** CORPUS-80's and CORPUS-79's rows, `COMPATIBILITY.md` (what is and isn't supported of Fabric ASM),
  `ARCHITECTURE.md` §5, `NOTICE`.
- **CI:** core build and tests pass locally (467 tests). `forge-legacy` takes the fix by the next sync, and its
  extended run verifies it on the Forge 47 corpus.

## 2026-11-03: MoreCulling's shadow of an inherited method on Forge 47 (CORPUS-84), and eleven findings verified

- **CORPUS-84** (`MixinRepairs.inheritedShadowRepair`, new; `MixinPreflight.checkMembersOf`): the Forge 47 corpus
  client stopped baking models, as Mixin applied MoreCulling's `MultipartBakedModel_cacheMixin`.
  - **The cause:** Forge 47 patches `MultiPartBakedModel` to implement its `IDynamicBakedModel` and drops vanilla's
    three-argument `getQuads`, which the interface now gives as a default method. MoreCulling shadows that method, and
    Mixin looks for a `@Shadow` method only among its target's own methods, so it stopped the game ("was not located
    in the target class"). Pre-flight had passed the shadow, as it looks a method up through its supertypes.
  - **The fix:** where the target only inherits the method (an instance method that isn't private), and every use of
    the shadow in the mixin is a virtual call, the shadow is dropped. The mixin's calls then reach the inherited
    method, as on Fabric, and an INFO line in the report says so. Otherwise pre-flight now says that Mixin can't find
    the shadow, which disables the mod, or leaves the mixin out where it can.
- **Merged:** #258 (Forge 61 to 66) and #259 (Forge 47), each green on its final commit.
- **Verified** (extended runs 41658054089 on Forge 61 to 66 and 41658060068 on Forge 47, after the syncs; moved to
  `FINDINGS.md`):
  - ENUM-7 and CORPUS-53: Friends and Foes loads on every Forge 61 to 66 corpus server and client. The four servers
    start and stop normally, the Forge 65 and 66 clients reach their world, and the Forge 61 and 64 clients get past
    their bootstrap.
  - SHARE-1 and CORPUS-54: on Forge 61 both of Balm's crop hooks are left out together, and the corpus client gets
    past `Blocks`.
  - CORPUS-82 and PRE-18: the Forge 66 corpus client passes ImmediatelyFast's hooks, reaches its world and exits
    normally (PRE-18 was verified on Forge 65 before). Mod Menu's cause stays unverified, as its screens don't load
    on Forge (REPL-1).
  - CORPUS-76: the Forge 47 corpus client's model loading, and REI's, ShulkerBoxTooltip's and Traveler's Backpack's
    entrypoints, no longer throw `ClassCircularityError`.
  - CORPUS-55, CORPUS-68 and CORPUS-69: the Forge 47 corpus server and client get past `Fluids` and Lithium's chest,
    and the client makes its `Gui` without Porting Lib's injection failure.
  - LVT-1: the Forge 26.2 corpus server gets past owo's slot mixin, and starts and stops normally.
- **Read** (rows in *Findings*): CORPUS-79's discriminator lists no candidates at all on Forge 61 and 64. Walked by
  hand, Mixin's `getLocalsAt` keeps the `PoseStack` in the jar's method, so what differs is still unknown.
- **Tests:** `MixinPreflightTest.aShadowOfAMethodTheTargetOnlyInheritsIsDroppedForTheInheritedOne` builds Forge 47's
  `MultiPartBakedModel` and MoreCulling's mixin, with and without the prefix. The shadow is dropped and the mixin's
  call is kept. With a non-virtual call, pre-flight reports the shadow instead, and where the target declares the
  method nothing changes. The test fails without the fix.
- **CI fix** (`ci/fetch-corpus.py`): Sodium's and Iris's 26.3 builds for NeoForge also list 26.1.2 and 26.2 on
  Modrinth, so the 26.1.2 and 26.2 mods jobs fetched them. Sodium refused those versions' LWJGL 3.4.1 at launch, and
  the Fabric-models-under-Sodium gate failed (PR run 41665998918). The script now passes over a build whose version
  number or file name names only later Minecraft versions it lists, and fetches the newest build made for the version.
  A build that names no version, or this one or an earlier one, is fetched as before.
- **CI:** core build and tests pass locally (461 tests); the fetch script's choice was checked against Modrinth-shaped
  version lists. The Forge branches take the fixes by the next sync.

## 2026-11-03: Farmer's Delight's enum constants on Forge 61 to 66 (CORPUS-80)

- **CORPUS-80** (`EnumValuesMixins.holderClass`, `withHeldConstants`, `initReturns`, `ModTranslator.valuesMixin`):
  pre-flight disabled Farmer's Delight on Forge 61 to 66.
  - **The cause:** its recipe book type and search category are enum mixins, which Forge's Mixin 0.8.7 doesn't apply.
    ENUM-7 turns such mixins into ordinary ones adding the constants, but not here, because the mod's own classes
    read the constants as fields of the enums (`FDRecipeBookTypes.COOKING = RecipeBookType.FARMERSDELIGHT_COOKING`).
    A mixin can't add those fields.
  - **The fix:** those reads now go to a holder class generated next to the mixins. The holder takes the constants
    from the enum's values by name. If a constant is missing (its mixin didn't apply), the holder fails with the enum,
    the constant and the mixin named.
  - **A second problem, found in Forge's sources:** Forge makes `RecipeBookType` extensible. Its `create` factory
    runs `init` on each constant, and on Forge 61 to 66 `init` calls `RecipeBookSettings.register`, which always
    throws "This is not implemented yet". Once converted, the mixin would have stopped the game as the enum loaded.
    Where `init` can't return, the mixin now cancels it for the mod's own constants only. Fabric gives them no such
    hook, and other mods' constants still go through it.
  - **Limit:** another mod reading these constants as fields still finds none.
  - Forge 47's half of the row (Fabric ASM) is still open.
- **Delegate names:** two converted enum mixins in one config, each with a constant that has a body, gave their
  delegates the same name. The second overwrote the first. Each now gets a free name
  (`ModTranslator.generatedBase`).
- **Merged:** #257 (main), green on its final commit.
- **Opened:**
  - #258 (Forge 61 to 66) and #259 (Forge 47) sync main into the Forge branches.
  - On the Forge branches, the corpus causes now print the locals a discriminator saw (CORPUS-79).
  - Extended runs are dispatched on both branches.
- **Tests:**
  - `PipelineTest.anEnumMixinsConstantsTheModReadsAsFieldsOfTheEnumComeFromAHolderWhereMixinAppliesNoEnumMixins` uses
    Farmer's Delight's shape on Forge's descriptor and Mixin 0.8.7. The mod loads, its readers read from the holders,
    and the recipe book type's mixin skips `init`. It fails without the fix.
  - Two `EnumValuesMixinsTest` tests run the generated code merged into the enum as Mixin would. They check that the
    mod's constant follows the enum's own, that `create` still fails for another constant, that the holder returns the
    enum's own constant, and that a missing constant fails with its message.
  - ENUM-7's pipeline test now disables its second mod with a method of its own in its enum mixin, since a field read
    no longer does.
  - ENUM-5's pipeline test has a second such mixin in its config and checks that each gets its own delegate. It fails
    without the fix.
- **CI:** core build and tests pass locally (460 tests).

## 2026-11-03: interface mixins Mixin would take for accessor mixins (CORPUS-76), the game's other packages (CORPUS-82), and four findings verified

- **CORPUS-76** (`AccessorShapedMixins`, `ModTranslator.leaveOutHandlers`): the Forge 47 corpus client stopped with
  `ClassCircularityError: ClientTooltipComponent`. AppleSkin's `TooltipComponentMixin` extends its target
  `ClientTooltipComponent` for two static injectors, which Forge 47's Mixin 0.8.5 doesn't apply in an interface mixin,
  so pre-flight leaves them out (INTERFACE-1). Left with no method, Mixin takes such an interface for an accessor mixin
  and makes its targets implement it, so the interface was made to extend itself. An interface mixin that leaving out
  methods turns into an accessor mixin is now left out whole where its config lists it and nothing is left for its
  targets; otherwise it no longer names its targets among its interfaces. Fabric API's tooltip hook was affected the same
  way, harmlessly. Both stay left out on Forge 47.
- **CORPUS-82** (`GamePackages`, new): ImmediatelyFast's buffer upload hook stopped the Forge 66 client. It takes
  `@Local(name = "slice", argsOnly = true)` in 26.3's `GlCommandEncoder.writeToBuffer`, a name Forge's Mixin doesn't
  know, which PRE-18's repair turns into the argument's slot. The repair never ran, because pre-flight took only
  `net.minecraft` and `com.mojang.blaze3d` for the game's code. 26.3's GPU backend is in `com.mojang.renderpearl`, so
  the class looked like another mod's and nothing of the mixin was judged. On every version, the game's
  `com.mojang.math` and `com.mojang.realmsclient` classes were missed the same way, by pre-flight and by the linkage
  check. The game's packages are now named once, with the client-only ones for a server's linkage check.
- **Merged:** #254 (Forge 61 to 66) and #249 (Forge 47), each green on its final commit.
- **Verified** (moved to `FINDINGS.md`):
  - CORPUS-78: the Forge 64 corpus server runs with Friends and Foes (extended run 41648273936).
  - CORPUS-83: the Forge 65 corpus client joins its world and exits normally, and the test mod's ingredient round trip
    passes on Forge 61 to 66.
  - CORPUS-81: Ponder's entrypoint no longer fails on the Forge 47 corpus (extended run 41648278525).
  - PLAT-6.
- **Read** (rows in *Findings*):
  - CORPUS-79: MixinExtras rejects ResourcefulLib's implicit `PoseStack` local where Forge 61's and 64's method has
    one.
  - PRE-18 on Forge 66 still waits on CORPUS-82.
- **`NOTICE`** says the Forge Config API Port types are clean-room, as Mod Menu's are.
- **Tests:** `PipelineTest.anInterfaceMixinLeftWithoutItsInjectorsNoLongerMakesItsTargetItsOwnSupertype` uses Forge's
  descriptor and Mixin 0.8.5. Two interface mixins lose their static injectors: one is left out whole, and the other
  keeps only its own interface and that interface's signature. Where Mixin applies the injectors, both stay as the mod
  has them. The test fails without the fix.
- **Tests:** `MixinPreflightTest.aRedirectsLocalArgumentTakenByNameIsTakenByItsSlotWhereMixinDoesntKnowArgumentNames`
  builds a `@Redirect` into 26.3's `GlCommandEncoder`, naming its target once by class and once by string, and checks
  the local now takes slot 1. It fails without the fix.
- **CI:** core build and tests pass locally. The Forge branches take both fixes by the sync.

## 2026-11-03: Forge 64's own spawn list (CORPUS-78), and the corpus after the sync

- **CORPUS-78, fixed again** (`PlatformCoremods.forge`): after the first fix the Forge 61 and 65 corpus servers start
  with Friends and Foes (extended run 41632339327), but the Forge 64 one stopped in world generation on its static
  `@WrapOperation` of a structure mob's `finalizeSpawn` call in `StructureTemplate`. Forge keeps a branch and a target
  list per Minecraft version, and core had described 26.1.2 with 26.1's (Forge 62's), which names `StructureTemplate`;
  Forge 64's own leaves it out, with `Tadpole`, `Villager` and `ZombieVillager`. Each of 1.21.11, 26.1.2, 26.2 and
  26.3 now takes its own branch's list (the same as the tags 61.2, 64.1, 65.1 and 66.1), and no other version takes
  one. `NOTICE` names the 26.1.2 branch.
- **Verified in the corpus** (extended runs 41632339327 and 41632355968, moved to `FINDINGS.md`): CORPUS-74
  (MoreCulling loads on the Forge 65 client, which reaches the world; Forge 47's client passes owo's shadow; the test
  mod check passes on all five Forge versions) and CORPUS-71 (GeckoLib loads on the Forge 65 client). PRE-18 is fixed
  on Forge 65; Mod Menu on Forge 66 is still to verify.
- **Found** (rows in *Findings*): Forge 61 to 66's optional ingredient codec, which throws on the empty ingredient
  Fabric API's recipe sync writes, so the Forge 65 client lost its connection to its own world (CORPUS-83, P0, fix on
  `forge`); ImmediatelyFast's buffer upload hook on Forge 66 (CORPUS-82, P0); Forge Config API Port's `ModConfig`
  constructors on Forge 47, which Ponder calls (CORPUS-81, P1); Farmer's Delight's enum additions, Fabric ASM on Forge
  47 and enum mixins on Forge 61 to 66 (CORPUS-80, P1). CORPUS-79 (ResourcefulLib) now stops the Forge 61 client too,
  and CORPUS-76's evidence points at AppleSkin's interface mixin of `ClientTooltipComponent`.
- **Tests:** `PlatformCoremodsTest` checks each version's list (27 classes on 1.21.11, 23 on the others, none for
  26.1, 26.1.1 or 26.2.1) and that Forge 64's leaves `StructureTemplate` alone; a new `MixinPreflightTest` case
  checks that a wrap of that call moves to Forge's hook on Forge 61 only. The HUD-3 client check hides the GUI until a
  few frames were drawn hidden, not for two seconds: on this PR's NeoForge 26.3 client the world's first frames came
  late, and the game stopped before the check ended (run 41640138317).
- **CI:** core build and tests pass locally. The Forge branches take the fix by the sync.

## 2026-11-03: two Forge pre-flight fixes (CORPUS-74, CORPUS-78), and the Forge corpus stops

- **CORPUS-74** (`MixinRepairs.sharedFieldRepair`, `MixinCompat.shadowsMixinFields`): the Forge 26.2 corpus client
  crashed on MoreCulling's shadow of the mesh Fabric API's renderer mixin adds to `BlockModelRenderState` (extended run
  41590136017), and Forge 47's on owo's shadow of Fabric API's creative screen page (41590139262). Fabric's Mixin finds
  a `@Shadow` field among the fields of the mixins it prepared before; SpongePowered's, which Forge runs, doesn't.
  There such a shadow is now declared as the other mixin declares the field, which Mixin merges with it into one
  field, as on Fabric; one that can't be fails pre-flight. Nothing changes on NeoForge, whose Mixin is Fabric's.
- **CORPUS-78** (`PlatformCoremods.forge`, `MixinNames.isPlatformCode`): with CORPUS-70 and 73 fixed, the Forge 64 and
  65 corpus servers crashed in the server tick on Friends and Foes' hook at a patrol member's `finalizeSpawn` call
  (extended run 41594474962). Forge 61 to 66's `MethodRedirector`, a ModLauncher transformer and so ahead of Mixin,
  points that call at `ForgeEventFactory.onFinalizeSpawn`. Decided: pre-flight reads Forge 61 to 66's game as their
  transformers leave it, as it reads NeoForge 21.1's (CORPUS-61). Their target lists (one per version, copied from
  Forge's 1.21.11, 26.1, 26.2 and 26.3 sources) ship in core, applied as Forge applies them (the methods named and the
  listed classes' synthetic ones), with their field-to-getter reads (in every method but the getter, which differs
  from NeoForge's rule; not `Biome`'s on 26.3); a hook at such a call moves to Forge's hook as it does to NeoForge's.
  Nothing changes on NeoForge or Forge 47. The lists are Forge's files unchanged (LGPL-2.1), credited in `NOTICE`.
- **Forge corpus stops read, fixed on the Forge branches** (#254, #249; the rows in *Findings* and `FINDINGS.md`):
  Fabric mods' registries made in their main entrypoints (CORPUS-70, verified), GeckoLib's early registry writes on
  Forge 61 to 66 (CORPUS-71), objects made before what they hold is registered (CORPUS-73, verified: TechReborn and
  Lootr load), and Fabric API's registry aliases in Forge's registries (CORPUS-75, verified: Waystones' data pack loads
  on the Forge 64 and 65 corpus servers, extended run 41594474962). Found and open: Modern Industrialization without
  Magna on Forge 47 (CORPUS-72), the Forge 47 client's crash on `ClientTooltipComponent` made its own supertype
  (CORPUS-76, now P0), owo's MixinExtras root on Forge 47 (CORPUS-77), and ResourcefulLib's screen effect hook on the
  Forge 64 client (CORPUS-79).
- **CI evidence** (`ci/javap-dump.py`): a `subtypes:` spec lists the classes in the mods' jars and Fabricated's
  translations extending or implementing a class (for CORPUS-76), and `game:` finds Forge's game jars too.
- **Tests:** the renderer test mod closes its minecarts in barriers on NeoForge too, as on Forge (a mob pushing the
  lower one away kept it from being drawn once on Forge 26.1.2).
- **CI:** core build and tests pass locally (the pre-flight, helper and platform transformer suites; five tests new,
  one extended, one rewritten). The Forge branches take the core fixes by the sync, with a test mod check on all five
  Forge versions.

## 2026-11-03: Forgified Fabric API's modules on Forge 47, and owo's slot mixin

- **PROVIDER-13** (`NativeModules.modules`, `NativeModules.standDown`, `Pipeline.providedElsewhere`,
  `Pipeline.Result.alsoProvidedElsewhere`): with coexisting tried on forge-legacy (3b8bdf4), the Forge 47 server with
  Forgified Fabric API stopped loading data packs (extended run 41578329787): Fabricated's fuel hook called
  `FuelRegistryImpl.apply`, which Forgified Fabric API's registry lacks, and a loot table couldn't be cast to
  `FabricLootSupplier`. Only the plan's modules could count as provided, so Fabricated's hooks for modules it passes
  through stayed beside the provider's; and the loot config, in fabric-loot-api-v2's package, stood down whole with
  fabric-loot-tables-v1's table mixins, which Fabricated's own copy of that module (Forgified Fabric API 1.20.1 has
  none) needs. Every module the data files name now counts, for the stand-down and for the in-game mod's bridges, and a
  config keeps the mixins of a sub-package whose module isn't provided (whole only when none is left, or its plugin
  leaves). The NeoForge locator passes the modules; the Forge ones take it by the sync, with fabric-loot-tables-v1's
  initializer running on the provider's fabric-loot-api-v2 events.
- **LVT-1** (`MixinRepairs.withoutUnfoundLocals`, `MixinCompat.readsLocalTypes`): #248's extended run 41578332996
  verified ENUM-7: every Forge 61 to 66 corpus server and client got past `MobCategory`. The Forge 26.2 server then
  stopped as Mixin applied owo's slot mixin: SpongePowered's Mixin (and Fabric's before 0.17.0) looks up the class of
  every local in a mixin method's debug table, and owo's common mixin keeps a client-only rectangle. Where the running
  Mixin does, such a local now leaves the table, which only debuggers read.
- **CI:** core tests pass locally (450, four of them new). #248 (Forge 61 to 66) merged as 2625f01.

## 2026-11-03: Forge's enum factories and Lithium's chest

- **ENUM-7 on Forge, again** (`EnumValuesMixins`): after the last sync (extended run 41574438102) every Forge 61 to 66
  corpus server and client stopped as `MobCategory` loaded, in `MobCategory.init`: Forge's `create` factory registers
  each constant in the enum's map by name, which the class initializer sets after the values array, and the generated
  injector called the factories right after the array. It now calls them at the class initializer's end, as a Forge
  mod's own call would come. The same run got the Forge 61 corpus past Balm's crop hooks (SHARE-1).
- **CORPUS-69** (`MixinRepairs.superOnlyIntrinsic`, `MixinPreflight.checkMerged`): with CORPUS-68 fixed, the Forge 47
  corpus server and client stopped on Lithium's chest mixin (extended run 41574441274), whose `@Intrinsic`
  `setCachedState` only calls the superclass's, there for its `@Inject` to have a method to inject into. Forge 47 patches
  the chest to override that method, and Mixin throws on an `@Intrinsic` its target declares unless Mixin renamed it as
  an interface method. Such a method is now dropped where every target declares it, keeping the target's method, as
  `@Intrinsic` means (nothing is lost: it only stood in for the superclass's); any other `@Intrinsic` the target declares
  is reported as Mixin rejecting the mixin.
- **CI:** core tests pass locally (446, one of them new). The Forge branches take this by the sync (#248, #249), with
  extended runs to verify ENUM-7 on Forge 61 to 66 and CORPUS-69 on Forge 47.

## 2026-11-03: the Forge corpus stops after the sync

- **ENUM-7 on Forge** (`EnumValuesMixins`): after the sync, the Forge 66 corpus client and server got past Mixin and
  stopped in Forge's own enum extender as `MobCategory` loaded (extended run 41569829683): Forge makes that enum
  extensible, and its extender, which runs after Mixin, finds the values array only while it is final, which the
  generated mixin's `@Mutable` shadow had undone. Into an enum Forge makes extensible, the generated mixin now makes
  the constants with the enum's own `create` factories and shadows no values array; with no factory for a constant's
  constructor, the enum mixin stays one and pre-flight judges it.
- **SHARE-1** (`MixinPreflight.leaveOutSharers`): an injector left out takes with it the injectors of its mixin sharing a
  local with it through MixinExtras' `@Share`, which would otherwise read it unset. Balm's 1.21.11 crop hooks share the
  block state so; the second, left alone after CORPUS-54's fix left the first out, stopped the Forge 61 corpus client.
- **CORPUS-54 verified on Forge 47** (extended run 41569833541): Balm's hook is left out and the server goes past it,
  to CORPUS-68, which the Forge branches fix: Forge 47's Mixin 0.8.5 puts the classes it generates for `@ModifyArgs`
  in no module, so a game class naming one fails to load; Fabricated's transformation service adds that module where
  the running Mixin doesn't, as Mixin 0.8.7 does on Forge 61 to 66.
- **CI:** core tests pass locally (445, two of them new). The Forge branches take this by the sync (#248, #249), with
  extended runs to verify ENUM-7, SHARE-1 and CORPUS-68.

## 2026-11-02: compatibility, the difficult mods' Fabric builds first

- **The difficult mods' Fabric builds load on NeoForge** (the owner's decision 3, 2026-11-01): Sodium, Iris, Essential
  (its container and loader), malilib and Flashback load by default (`8cf0106`). A compatibility plan entry now names
  the loaders its refusal is lifted on (`runsOn`); on the others it stands, and the report says the build "isn't
  supported on" that loader. On Forge they stay refused until a Forge run gates them. The mixed renderer pairs and
  WTHIT stay refused everywhere. Their CI runs load them as players will, without `loadUnsupported`, and are gates
  (`547e2c6`): every smoke check passes, each mod is among the loaded Fabric mods, and Sodium's renderer draws Fabric's
  block models. Iris's Fabric build is gated where pre-flight lets it load (not 1.21.1, whose particle hook it can't
  take). A run with CI's shader pack over the Fabric builds is new, informational.
- **Essential's Fabric build** (DOWNLOAD-1, `8bc321a`): its loader downloads Essential as the game starts, when
  NeoForge takes no more mods. Fabricated scans the newest jar it left in the game directory with the mods folder's,
  through the same checks, so Essential loads from the next launch, as a regular mod without its automatic updates; a
  jar older than 30 days is reported. A Fabric mod's jar proposed for the class path as the game runs is no longer
  added untransformed. The owner's decision (2026-11-02): Essential loads this way, from its download in the next
  launch, rather than with its loader patched or refused.
- **A mixin that fails as Mixin applies it is left out from the next launch** (APPLY-1, `6dcc942`, `4e375ad`): the
  failing mixin is recorded by mod, jar hash and the launch's builds in `.fabricated/mixin-failures.json` (bounded,
  validated, written atomically, only Mixin's own throwables believed), through Mixin's error handlers, the crash
  report and mod loading's errors. The first launch still stops.
- **Pre-flight and its repairs**, each from a stop or a lost hook the runs showed: a required soft local capture
  (LOCAL-5, Debugify); an accessor named like a Fabric mod's own method replaces it, as on Fabric (ACC-3, Iris's
  Sodium options); a mixin's own type in its descriptors becomes its target, as Fabric's Mixin does (SELF-1,
  Polydium), but not in an enum mixin (SELF-2, Flashback); a method NeoForge moved into an overload calling through one
  (OVERLOAD-1, PolyPlus's language hooks); vanilla's constructor NeoForge keeps for a flag it added (CTOR-5, Sodium's
  quads on 1.21.1) or for defaults a static method gives (CTOR-6, owo-lib); a variable modifier of an argument no
  target takes (CORPUS-57, Architectury); a local capture out of a method NeoForge reduced to a call of its overload
  (CORPUS-51, FrozenLib); an injector pinned to the one overload its handler takes (OVERLOAD-2, Sodium beside Indigo);
  a relocated MixinExtras read as MixinExtras' own (MIXEXT-4, Essential; `d7a1e6c`'s message says MIXEXT-3); only the
  injectors sharing state with a failing one left out (STATE-1, Fabric API's fluid sprites); a call wrapper taking the
  method's first parameters or coercing the receiver (MODEL-4, Fabric's model modifiers on 1.21.1); a selector naming
  the anonymous class ANON-1 moved a mixin from (ANON-2, Polymer); an `@Inject` at the returns of a private method
  NeoForge deprecated and no longer calls (DEPRECATED-2, every recipe with a Fabric custom ingredient on 1.21.1); a
  call NeoForge gave an argument between instructions its patch repeats (VANILLA-3, Do a Barrel Roll's camera on
  1.21.1); and a Fabric mod's hook into the game's options that throws before the entrypoints, which NeoForge 21.1
  creates before it loads mods, is skipped for that call with a warning (ENTRY-2, Bobby); a `@ModifyArgs` into a lambda
  NeoForge's build gives one more value gets a bridge, and one whose handler fits no target is left out before Mixin
  could stop the launch (CORPUS-58, Ledger's anvil hook); a lambda named as vanilla names it whose creating method the
  patch gave a parameter is found in vanilla's place, as the one method of that name or the one the method kept with
  vanilla's descriptor calls (LAMBDA-9, Litematica's schematic rendering on 26.2); a variable modifier that picks its local by its ordinal, at a load of it, moves to the method the
  platform reduced the method to a call of, where vanilla's code shows the ordinal names the same local there, at
  vanilla's load (PRE-19, Puzzles Lib's break speed hook in Forge 47's `getDigSpeed`; core's tests only, as Forge 47
  doesn't read vanilla's code yet: the Forge sync). A variable modifier picking its local by its type alone, where no
  target method has a local of that type, is treated as Mixin will treat it: left out with the reason where Mixin
  would stop the launch, a warning where it would inject nothing (CORPUS-54: Puzzles Lib's screen effect hook, on which
  the 1.21.1 corpus client crashed in its world, NeoForge keeping the block state in a pair; the Forge corpus's hook
  into `CropBlock.getGrowthSpeed`). LAMBDA-9 verified in extended run 41512581949.
- **Pre-flight reads the game as NeoForge's coremods leave it** (CORPUS-61): NeoForge changes some game classes as they
  load, before Mixin applies any mod's mixins. It points each mob's `finalizeSpawn` call in the classes it lists (22 on
  21.1, 26 from 21.11 on) at `EventHooks.finalizeMobSpawn`, which fires its spawn event, and reads a few fields through
  its getters. Pre-flight read the patched jar, so it passed hooks at those calls that Mixin then found nothing at:
  Carpet's in `NaturalSpawner`, which left the 1.21.1 advanced corpus server waiting on its spawn chunks, and Friends &
  Foes' in `PatrolSpawner`, which crashed the 1.21.1 corpus server. Pre-flight now reads those classes as NeoForge's
  coremods leave them, with each version's list from NeoForge's sources, and the report says so; HOOK-2 then moves such
  hooks to the hook's call, an `@Inject` also to a hook taking the call's receiver as a supertype (Friends & Foes'
  patrol member, as a `Mob`). Verified in extended run 41512581949: both 1.21.1 corpus servers start, with those hooks
  moved. Forge's coremods are the Forge sync's.
- **Linkage:** a mixin adding an interface of a mod that isn't loading, in a config with a plugin, is left out, as the
  plugin would leave it, instead of disabling its mod (LINK-3); elsewhere it still disables the mod (LINK-2).
- **Library classes:** a mixin giving a library class NeoForge loads without mixin support another library's
  interfaces becomes a generated adapter, which the mod's casts of the class's objects to them wrap them in (LIB-2:
  adventure-platform-fabric's `GameProfile` as an Adventure `Identity`, so it loads, and with it OneConfig's chat
  event). The object itself doesn't implement them: `COMPATIBILITY.md` lists what that leaves short of Fabric.
  Verified in extended run 41512581949, on every version's Polyfrost client.
- **Translation:** the members and interfaces Fabric's `@Environment` reserves for the other side are left out as a mod
  is translated (each translation is for one side), keeping the classes' frames, instead of at class load, where
  ModLauncher computed every such class's frames anew and failed on a class an optional mod would provide (ENV-1,
  CORPUS-59: Cobblemon's cooking pot screen naming JEI's runtime, on 1.21.1). Verified in extended run 41496005222.
- **Remapping:** the nested classes of a class Intermediary keeps by name (TOKEN-1: Iris on 1.21.11, ImmediatelyFast on
  1.21.1, CORPUS-52); a library's member for another loader that remapping makes its Fabric member's twin is left out
  (REMAP-4, Elementa in Essential); an accessor Loom named for an intermediary member gets its target written out
  (ACC-4, Do a Barrel Roll's key mixins).
- **Runtime:** Fabric mods' registry freeze handlers are held in every freeze before their main entrypoints (REG-8,
  Flashback); Fabric API's untracked listener marker (NET-9, Flashback); Fabric item models when Indigo stands down
  without a renderer (FRAPI-10, Sodium for NeoForge on 1.21.11); Fabric HUD elements only where vanilla draws the
  element they're attached to, the hidden GUI read where 26.2 moved it (HUD-3); on 1.21.1, Fabric reload listeners
  built with the reload's registry lookup, as upstream builds them, so a tag read as the reload runs is there (CORPUS-50,
  Moonlight's fuel data map naming Supplementaries' tags); the system property FML sets for an empty log marker, which
  no logging reads, removed before Fabric mods run (CORPUS-60, Ledger's configuration); a mixin failing in one of the
  game's worker threads recorded for the next launch to leave out, as APPLY-1 records the others (APPLY-2). All three
  verified in extended run 41496005222.
- **Rendering, FRAPI rule 8** (CORPUS-56): a throw inside a model another wraps through Fabric's wrapper class
  (`ForwardingBakedModel` on 1.21.1, `WrapperBlockStateModel` on 1.21.11 and 26.x) is held where the wrapper called it
  until Fabricated's draw of the Fabric model returns, with the transforms the wrapped model left popped, so the wrapper
  finishes its call; the draw then takes the throw back and NeoForge's renderer draws the block, as before. Continuity
  wraps every block's model and keeps a per-thread transform active through that call: a wrapped model's throw left it
  active, and that worker thread drew no connected textures for the rest of the session (R6 saw it 20 ms after the test
  mod's broken model threw on the same thread; on 1.21.11 and 26.2, Continuity's transform still active on that thread
  right after). R6's check now wraps glass's model in a phase after every other wrapper, and logs Continuity's state
  where it sees no connected texture. Verified on 1.21.1 in extended run 41496005222, and on 1.21.11 and 26.x in
  extended run 41512581949 (R6: 3 of 3 of glass's quads connected on each). Extended run 41501863294 had seen no quad
  at all from Continuity's draw of glass on 26.2, which didn't recur; where R6 sees none, its check now counts the
  quads the model inside Continuity's gives under the same cull test, and the evidence step prints the block models
  that threw while drawn in Continuity's run, with their stacks and the report's rendering lines.
- **Networking** (NET-10): a packet carrying a Fabric payload is encoded once, as on Fabric. NeoForge's packet splitter
  encodes each packet to measure it, then vanilla's encoder encodes it again; Cardinal Components API writes a sync
  payload's buffer in a way that reads it to its end, so the second encoding sent an empty buffer, and every component
  sync failed on the client (Trinkets on the 1.21.1 corpus client, 19 entity syncs; every Cardinal Components mod, in
  singleplayer and with NeoForge clients). Vanilla's encoder now writes the bytes the splitter measured for such a
  packet; other packets are coded as NeoForge codes them. The test mods send a payload with that codec's shape, which
  every client checks arrives whole.
- **Models** (CORPUS-62, 1.21.1): a model's `loader` key naming no loader NeoForge knows, in a Fabric mod's namespace,
  is left to that mod, as on Fabric, where the game ignores it. NeoForge 21.1's deserializer failed such a model after
  Moonlight's Fabric build had read the key in its hook into vanilla's deserializer, so 18 of Supplementaries' models
  (rope knots, flower boxes, faucets and others), 23 more and its way signs' were missing on the 1.21.1 corpus client. A
  loader NeoForge knows is NeoForge's, and any other unknown loader still fails the model. The 1.21.1 renderer test mod
  checks both forms of the key and an unknown NeoForge loader, in a gate.
- **Forgified Fabric API's modules** (PROVIDER-8, 1.21.1): the seven test mod checks that failed with its modules on the
  coexisting client were read in its source, and each is its own: its trapdoor tag, attack block result, sculk
  frequencies and default-enabled packs don't take effect on NeoForge 21.1, and it makes fewer bridges to NeoForge
  (enchanting, creator mod, transfer). `COMPATIBILITY.md` lists them. The test mod skips those items, naming the
  provider's answer, only where that module is another mod's; any other failure still fails. On the servers with its
  modules (PROVIDER-9), three checks asked for what only Fabricated's own modules do: the configuration `DISCONNECT`
  check, whose listener on a connection without a channel never reaches the provider's hook (it fires as the
  connection closes, as upstream's does), the networking bridge's log line, and an alias the test only adds to
  Fabricated's registry sync. Those skip there, saying why. On 26.1.2 and 26.2 (PROVIDER-10), read in its sources: the
  trapdoor tag, attack block result and vibration frequency differ as on 1.21.1; its fluid bridge covers block entities
  only, its combined item providers answer nothing while NeoForge asks an item for its fluid handler, and its view of a
  NeoForge item's fluid handler answers an insert in millibuckets; and a biome modification stays on the server, the
  biome still marked as the known pack's, so clients read their own copy. The test mod skips those items there.
- **Default method bridges on NeoForge 21.1** (CORPUS-63): where an interface a Fabric mod's mixin adds to a game class
  brings a second default of a method beside NeoForge's, the class declares the method on 21.1 too, calling NeoForge's,
  as from 21.11 on (CORPUS-11). On 21.1's ModLauncher nothing from the mods folder runs after Mixin: the loader's
  transformer declares the bridges before it, and a Mixin extension takes them out as Mixin starts on a class it
  applies mixins to and declares them again after, where no mixin declared the method. Without one, Entity Culling
  crashed the 1.21.1 corpus client in its world, on a bed (`AbstractMethodError`, Java 21's error for two such
  defaults). The test mod adds such an interface to `LivingEntity` and calls both defaults on a pig, on every version:
  the bridge itself had never been called in CI.
- **Default method bridges through a superclass** (DEFAULT-1): a default the class has through a superclass's interface
  counts too, as `Mob` has NeoForge's `isMultipartEntity()` through `Entity`; only the class's own interfaces did, so
  such a class got no bridge and either call threw. The method calls the superclass's. The test mod adds such an
  interface to `Mob` and calls both defaults on a pig, on every version.
- **Private game fields** (CORPUS-64): a Fabric mod's read of a field NeoForge (or Forge) keeps private, which its access
  widener can't widen, calls the getter the platform reads it through, as the game's own code does (for
  `Biome.climateSettings`, the climate after biome modifiers). It threw `IllegalAccessError` where it ran: Fabric
  Seasons' biome temperature hook crashed the 1.21.1 advanced client in its world. A write still fails, and a mod's
  mixins into the field's class are left as they are.
- **Enum mixins with other members** (CORPUS-65): an enum mixin into one of NeoForge's extensible enums with methods
  besides its constants, as Farmer's Delight's into `RecipeBookCategories` with an injector into `getCategories`, puts
  its constants in the mod's enum extension file and stays an ordinary mixin with the other methods, which FML doesn't
  refuse, when they use nothing of the enum mixin but its constants, each other and the enum's own methods. Pre-flight
  had disabled Farmer's Delight on the 1.21.1 corpus client. A computed argument goes in a supplier only of the type the
  allowed constructor's generic signature names, and an array as a list where it takes a supplier of a list of its
  elements (the categories' icons): ENUM-3 read only the erased descriptor, and would have handed that constructor a
  supplier of the array, which fails as the recipe book draws its tabs.
- **Forgified Fabric API's data-pack registries** (PROVIDER-11, 1.21.1): a registry a Fabric mod makes with its
  `DynamicRegistries` was never loaded or synced: it hands them to NeoForge only in NeoForge's new data-pack registry
  event, which fires before Fabricated runs Fabric initializers. Once they have run, the provider's module is asked
  again, with a new event to its own mod bus, and NeoForge gets the registries it names that it doesn't have yet.
  Found by PROVIDER-9's check in extended run 41539993361. Read beside it, UNVERIFIED (PROVIDER-12): on a 1.21.1 client
  three of its modules subscribe from their own entrypoints to NeoForge events that have fired by then.
- **Nested jars** (LIMIT-2): jars nested up to eight deep load, where three did; Polymer's bundle nests its modules four
  deep, so its Packet Tweaker was left out and the 1.21.1 advanced client's server crashed as the player joined. The
  per-jar budgets are as they were (1024 jars, the uncompressed size). A config file written with an earlier version's
  defaults reads as today's; a limit the user changed is kept.
- **Build:** `scripts/check-mixin-inventory.py` also runs the build's rule that each of the game mod's mixins is
  assigned a Fabric API module (`mixin-modules.json`), which only a platform build found: extended run 41492025138
  stopped on it, for `UtilMixin`. CI's mod downloads (`ci/fetch-corpus.py`) try a timeout, a dropped connection or a
  server error again, three times at most: extended run 41501863294 lost five gates' mods to slow answers from Modrinth.
  The test mod's client block entity check also reports as the client stops, for a client that quit in the tick it left
  its world in (that run's Sodium client on 26.2 reported neither way), and, for a client still in its world as it
  stops, once the world it drops after `CLIENT_STOPPING` has unloaded its block entities (extended run 41539993361's
  Sodium client on 26.1.2, the run's one failure). The smoke scripts print up to 20 failed test mod checks, not 5, which
  had hidden the biome check of the 26.x runs with Forgified Fabric API. The log digest prints the first stack of each
  kind of linkage error (`AbstractMethodError`, `IllegalAccessError` and the like), however rarely it was logged:
  CORPUS-63's interface was cut from its one line.
- **CI gates added:** the Sodium and Iris, malilib (with MiniHUD, Tweakeroo and Litematica), Essential (both
  launches) and Flashback clients on every NeoForge version; a mixin failure recorded and left out over three server
  launches; the HUD conditions on 26.x; the test mod's freeze handler first running after the main initializers;
  Fabric's custom ingredients in 1.21.1's recipe codec. The 1.21.1 test piston moves every four ticks (`688dea3`), as
  Forge 47's does. The evidence step (`ci/javap-dump.py`, new) prints the bytecode open findings turn on, a long line
  in pieces rather than cut; each client run keeps the smoke checks it failed (`checks-failed.txt`), which the job's
  last step prints, as the log the job keeps loses its first steps' output.
- **Decided** (each mine to make by the brief, logged here): `preLaunch` stays first of the entrypoints, right before
  `main`, instead of moving to the game's start: there NeoForge hasn't built the mods' containers, which set the class
  loaders their classes load with, and the mods it was for gain nothing (Sodium's driver checks would still follow
  NeoForge's early window, Essential's loader is DOWNLOAD-1's). Login queries stay unsupported: the configuration
  phase can't stand in for the login phase their main users answer. ENTRY-1: with `"onEntrypointFailure": "disable"`
  a failed mod's other entrypoints stay skipped, as documented; `COMPATIBILITY.md` lists the wait it can cause.
  A `@Redirect` HOOK-2 moves to a NeoForge hook's call replaces that call, and with it the events the hook fires around
  it: where the redirect's handler makes the original call itself, as Carpet's does when it doesn't mock a spawn, that
  call is made through the hook, as NeoForge's own code there does, so other mods still see the spawn event (CORPUS-61).
  LIMIT-2: the default nesting depth of a mod jar's nested jars is 8, where it was 3, a safety limit raised as Polymer
  needs 4; the jar count and size budgets that bound a jar's whole tree stay.
- **Docs:** KEYMAP-1 is P3, not P2: OneConfig's Controls screen mirrors of its keybinds stay registered with
  Minecraft's keybinds, but NeoForge keeps every binding of a key, so they don't shadow Minecraft's (read in OneConfig's
  source); `COMPATIBILITY.md` says so. `COMPATIBILITY.md` lists the Fabric builds' gaps (the owner's decision, 2026-11-02: no patch for Sodium's
  Fabric build, load it and list them) and how Essential loads; the README and the roadmap's tables say what loads
  where.
- **Open, in the roadmap's findings:** UNVERIFIED: PROVIDER-12 (Forgified Fabric API's 1.21.1 modules' events on a
  client); CI's: CORPUS-66 (the 1.21.1 advanced client waits on Origins' origin screen); partly read: CORPUS-48 (Xaero's
  World Map's world unload, also seen on 1.21.1, where its server thread loops as mc-runtime-test's stop joins it; the
  evidence step now prints that method), KEYMAP-1 (documented), and the Fabric builds' gaps `COMPATIBILITY.md` lists.
  On Forge, the refusals stay until the Forge sync and its runs.
- **Verified:** extended runs 41471044589 and 41477591558, every job green on all five NeoForge versions, the
  difficult-mod gates included, 41512581949, every job green, which verified CORPUS-61, CORPUS-56 on 1.21.11 and 26.x,
  LAMBDA-9 and LIB-2, 41527263549, every job green, which verified NET-10, and 41536167292, every job green, which
  verified CORPUS-62, CORPUS-63, LIMIT-2, PROVIDER-8 and CORPUS-54 on NeoForge, and 41539993361, whose one failure was
  the test mod's client block entity check (above), which verified DEFAULT-1 on all five versions, CORPUS-64 and
  PROVIDER-9, and 41548210823, every job green, which verified CORPUS-65, PROVIDER-11, PROVIDER-10 and the block entity
  check (it passes on the 26.1.2 Sodium and Iris clients); the fixes' findings name the run that verified
  each.

## 2026-11-02: Fabric's renderer API, the Forge branches' half

- **Forge 61 to 66** (#244):
  - **Rule 8 at Indigo's entry points** (`4169249`): upstream's hooks send every block through Fabric's renderer on
    Forge, with nothing between a Fabric model that throws and the chunk section, entity or overlay it takes down. A
    model that throws in a chunk section, as a moving block, with the breaking overlay or as an entity's block is now
    drawn from its parts, and its class from then on (not a wrapper's, FRAPI-7's `FrapiFailures`, now shared by both
    Forge branches in `mc/forge-shared`), logged once and listed in the report; a transform it left pushed is popped.
  - **FRAPI-8** (new, P1, Forge 61, `4169249`): Forge 61 moved the code three of upstream's hooks are in, so pre-flight
    leaves them out and Fabric models drew nothing as moving blocks, with the breaking overlay and as blocks drawn as
    entities. The in-game mod sends a block whose model is a Fabric model, or a multipart or weighted model with one
    among its parts, to Fabric's renderer at those three places, through the overloads Forge's own callers use.
  - **The guards apply only with Fabric's renderer API** (`a46fbae`): Forge loads every config the jar's manifest
    names, and these name the renderer API's types, so the first run's client without Fabric API crashed loading the
    first model class they change. A config plugin (`FrapiMixinPlugin`, shared) keeps them out without the module. The
    two that redirect inside methods upstream overwrites (`BlockStateModelWrapper.update` on 26.x, the breaking
    overlay on Forge 64) run at priority 1100, as Mixin injects into a method another mixin merged only from a higher
    priority. The configs serve `fabric-renderer-api-v1` (`ac40036`), so they stand down with it.
- **Forge 47** (#245):
  - **FRAPI-9** (new, P1, `b020730`): Fabric block models were invisible on Forge 47, as on NeoForge 21.1 (FRAPI-5):
    upstream's hooks look for vanilla's calls, and Forge's section compiler and block renderers call its overloads
    taking model data and a render type. Such a block is drawn through Indigo once, at its first render type: in chunk
    sections by the terrain context Indigo's own chunk build hook prepares (pre-flight keeps it), and as a falling
    block, a block a piston moves, with the breaking overlay and through the block renderer's `renderBatched` by
    Indigo's block context, into Forge's buffer. Items keep Indigo's own hook, and blocks drawn as entities their
    vanilla quads, as upstream draws them on 1.20.1. Rule 8 as on Forge 61 to 66, Forge's renderer drawing the block
    from the quads the model gives.
  - The renderer test mod is written in Mojang's names and reobfuscated to Forge 47's (`71b8be2`: its own remap
    task, as ModDevGradle's `reobfuscate()` wants a published source set). Its piston moves every four ticks
    (`e09d37e`): the client draws a block a piston moves only while its section's mesh holds the moving block, and
    in run 41421652538 every once-a-second move fell in the seconds the client spent meshing the test's section.
  - **Decided:** upstream's fix for the breaking overlay's flicker on renderer API models (`OverlayVertexConsumer`)
    stays left out: Forge 47 picks the overlay's direction the same stable way (`stabilizeDirectionGetNearest`, on by
    default).
- **CI gates added**, in the client run with Fabric API on every Forge version: the renderer test mod's model plugin;
  Fabric models in chunk sections, alone and in a multipart model, as a falling block and with the breaking overlay
  (each with `seam=Fabricated`), as a minecart's block on Forge 61 to 66 and as a block a piston moves on Forge 47;
  items in the hotbar, in hand, dropped and in an item frame; model files of a Fabric type on 26.x; the glowing falling
  block's outline on Forge 65 (Forge 66's informational); rule 8's broken models alone, as a part, inside a wrapper
  and, on Forge 61 to 66, as a minecart's block, each logged once, the wrapper not blamed, the report listing them and
  no transform leaked.
- **Workflows** (`main`): `check.yml`'s Forge build also builds the failing test mod the Forge server smoke installs,
  and `scripts/sync-platform-branch.sh` merges without git's directory rename detection, which took files `main` adds
  in a platform folder a branch left out at the split for renames into the branch's own folders.
- **Found, for the compatibility work:** the two guards in upstream's overwritten methods are required injectors, so a
  mod that overwrites the same method at a priority above 1100 would stop the launch (none known); PACK-6's
  default-enabled packs on Forge are upstream's own code, unchecked there. **For the optimization pass:** on Forge 47 a
  Fabric model's first throw in a chunk section held its worker about 1.4 s before rule 8's fallback ran (likely
  Indigo's crash report for the throw, whose system details query the hardware; not measured), and a model wrapping a
  broken one throws at each rebuild of its section; and `scripts/check-mixin-inventory.py` finds the Forge configs'
  mixins missing from `MIXINS.md` (41 on each Forge branch before R5, 59 on `forge` and 47 on `forge-legacy` after),
  which the Forge workflows don't run.
- **Verified:** the Forge pull requests' full matrices (41421652876 and 41423804163, every gate on every version), and `main`'s
  half's last run, 41406901450 (#243, every gate).

## 2026-11-02: Fabric's renderer API, `main`'s half

- **Rule 8 on every NeoForge seam** (R1, `44d841b`): a Fabric block model that throws in a chunk section, as a moving
  block, with the breaking overlay, as an entity's block or while its parts are made from its quads is drawn by
  NeoForge's renderer from then on, logged once and listed in the report, naming its mod; the transform it left pushed
  reaches no other block.
  - **FRAPI-7** (new, P2, `46383c0`): the throw was put down to every model whose emitter was on the stack, so a model
    wrapping a broken one was marked too. In R6's Continuity run the renderer test mod's broken part, which Continuity's
    `CtmBakedModel` wraps, switched off all of Continuity's models for the session. The throw now goes to the emitter
    call nearest it (core's `ThrowSite`), and a wrapper keeps Fabric's renderer. On 1.21.1 (`dd65318`) NeoForge's
    fallback for such a block went back through Fabricated's `renderBatched` seam to Fabric's renderer, and a block's
    later render types drew it again; each thread now remembers the block that fell back.
- **FRAPI-5** (P1, 1.21.1, `9e3a1f0`, R2): Fabric models were invisible on 1.21.1. They are drawn through Indigo in
  chunk sections, as falling blocks and blocks a piston moves, with the breaking overlay and through `renderBatched`,
  alone or in a vanilla multipart or weighted model.
- **Fabric item models** (R3, `eaf35e7`): checked in the hotbar, in hand, dropped and in item frames on every version;
  no fix needed.
- **FRAPI-6** (new, P1, 26.x, `8f114da`, R4): upstream's overwrite of `BlockStateModelWrapper.update` sent every block
  drawn as an entity through Fabric's renderer, unguarded, and emptied every vanilla and NeoForge block's parts there.
  It is left out; Fabricated fills the state from Fabric models only.
- **PACK-6** (new, P1, `fb872ff`): a built-in resource pack a Fabric mod enables by default was never switched on
  (NeoForge has no such default). It is switched on the first time it is offered, remembered in upstream's
  `data/fabricDefaultResourcePacks.dat`, as on Fabric. `fb872ff`'s message says Continuity's packs are such packs: they
  aren't (they are normal packs the player switches on), corrected in `522c4f1`.
- **Continuity in CI** (R6, `a8f1c38`, informational, every version it has a build for): its default pack selected as a
  player would (`SMOKE_RESOURCE_PACKS`), a glass wall placed, and the test mod checks the glass's quads leave glass's
  sprite. No connected textures seen yet (run 41404975032): on 1.21.1 Continuity's `CtmBakedModel` draws the glass
  through Fabricated's seam with vanilla's sprite; on 1.21.11 and 26.x its sprite hook is left out and the check sees
  vanilla's glass model (CORPUS-56).
- **Forgified Fabric API's renderer beside Fabricated's seams** (R7, `a8fbe84`, extended runs, informational): every
  block the test mod logs names the seam that sent it to Fabric's renderer. With Forgified Fabric API's renderer,
  Fabricated's seams stand down on 1.21.1, 26.1.2 and 26.2 (extended run 41400541531; no 1.21.11 or 26.3 build).
- **Found, for the compatibility work:** MODEL-4 (1.21.1's model modifiers skip a model baked as another's part or
  parent) and CORPUS-56 (no connected textures from Continuity on any version; its sprite hook left out on 1.21.11 and
  26.x).
- **Decided:** 26.x's breaking overlay hands Fabric models `Blocks.AIR` and `BlockPos.ZERO`, as upstream does (its own
  TODO): parity, no fix. R8 (level-aware material flags) stays a candidate. On 1.21.1 a minecart's block comes from
  vanilla's quads, as upstream draws it on Fabric. R6 and R7 stay informational until CI-1's rule makes them gates.
- **Rule 7** (allocation): R2's seams take Indigo's contexts from thread-locals and allocate nothing per block. R4's
  `@Inject` at the head of `BlockStateModelWrapper.update` is cancellable, so Mixin passes each call a new
  `CallbackInfo`, for every block drawn as an entity, Fabric model or not: one small object a call that doesn't escape
  the handler, which C2's escape analysis can remove once the handler is inlined (not measured); NeoForge's path
  otherwise reads the model class's `ClassValue` entry only. FRAPI-7's and PACK-6's code runs on the failure path and
  once per pack load; 1.21.1's memo of the block that fell back is a field write per Fabric block and a thread-local
  read at a block's later render types, and allocates only when a model throws.
- **CI gates added** (every NeoForge version unless said): the renderer test mod on 1.21.1; items; the broken models
  alone, as a part, inside a wrapper and (26.x) as a minecart's block; minecarts' blocks (26.x); `seam=Fabricated` on
  the terrain checks; the default-enabled pack. Core: `ThrowSiteTest`, `DefaultPackTrackerTest`.
- **Verified:** core's 368 tests locally, with `ThrowSiteTest` and `DefaultPackTrackerTest`; the mixin inventory check;
  run 41404975032, every gate but 1.21.1's wrapped model fallback (fixed in `dd65318`); R6's and R7's results in their
  bullets. This pull request's final full matrix is cited in the Forge branches' half's entry.

## 2026-11-02: Parity, the Forge branches' half

- **`forge` and `forge-legacy` synced with `main`** (#240, #241): the engine's PRE-18, CORPUS-33 and LAMBDA-8 fixes,
  checked on Forge where a run reaches them: CORPUS-33 by a Fabric biome modification on Forge 61 to 66 (and
  lithostitched and Terralith loading in the corpus), LAMBDA-8 by load conditions in a JSON data loader on Forge 61 and
  66.
- **Both Forge branches:**
  - **HOLD-2:** content a failed Fabric entrypoint built no longer stops the registries' freeze, and the drop writes
    the report, which Forge has no later write for.
  - **The provider policy and the refusals:** a Fabric API module another Forge mod provides is that mod's, and
    Fabricated's copy, its mixins and its bridges stand down (PROVIDER-1). Sinytra Connector and a second Fabricated
    jar stop the launch with Fabricated's error (DUP-1), and so does a jar carrying its own copy of Fabric Loader, as
    Forgified Fabric API does (PROVIDER-2), at once, as beside such a copy Forge can't build its error screen.
  - **As on NeoForge:** Fabric mods' Mod Menu config screens behind Forge's mod list button, Fabricated's
    `afterEntrypoints` (it never ran on Forge), entrypoint failures in the report and Forge's loading warnings.
- **Forge 61 to 66:**
  - **PACK-5** (new, P2): a world holding a Fabric mod's registry data asked to confirm experimental settings, as Forge
    gives mods' packs no known-pack identity; a Fabric mod's pack now takes Fabric API's.
  - **KEYMAP-3** (new, P1): Fabric API's key mapping module refused every key mapping, as Forge creates the game's
    options before mods load, so a Fabric mod registering one lost its client side. The module is native, its key
    mappings registered on Forge's event with the keys the player saved.
  - **HUD-2** (new, P1): Fabric HUD elements attached around a vanilla element, or replacing it, were never drawn, as
    Forge draws the HUD from layers of its own; the in-game mod wraps those layers.
  - **SCREEN-1** (P1): Fabric's screen input and drawing events fire from Forge's screen hooks.
  - **Load conditions on Forge 61:** Forge's conditional decoder also drops a registry entry whose Fabric conditions
    fail.
- **Forge 47:**
  - **FUEL-1** (new, P1): Fabric's fuels didn't burn, as the hook adding them to vanilla's fuel table, which Forge
    reads, was left out with the rest of upstream's furnace mixin; the in-game mod adds them.
  - **BREW-1** (new, P1): every `FabricBrewingRecipeRegistry` call threw `NoSuchMethodError`, failing the calling mod's
    initializer, as Forge 47 replaced vanilla's constructor of a brewing mix; the in-game mod builds each with Forge's.
  - **HUD-2:** `HudRenderCallback` fires from Forge's `RenderGuiEvent.Post`, as Forge's GUI never calls vanilla's HUD
    method.
- **CI gates added** on every Forge version: both client runs (the client with Fabric API was informational), a
  stand-ins server and a refusal server, load conditions, a biome modification, the failing test mod's dropped holder,
  the test mod's key mapping, its registry data's lifecycle and, on 1.21.11 and 1.20.1, HUD checks; on 26.x a client
  test mod for Fabric API's client modules (key mapping, HUD, screens with synthetic input, client commands,
  lifecycle); on 1.20.1 a fuel and a brewing recipe.
- **Docs:** `docs/FORGE.md` and `docs/FORGE-LEGACY.md` drop "experimental", take their module tables from the green
  runs, say which run checks each bridge on which versions, and list what is unsupported on Forge, with the work that
  takes each on: rendering hooks Forge's code can't take (the renderer API work), item storages in items, the effect
  events' command context, Fabric mods' own HUD mixins, which apply to vanilla's HUD method but never run, and Forgified
  Fabric API (the compatibility work), and what Forge's code rules out (interface mixins on Forge 47, some item,
  lifecycle and object builder hooks). The plans' last UNVERIFIED notes are resolved from Forge's sources.
- **Found, for the compatibility work:** CORPUS-53 (the Forge 61 to 66 corpus clients stop as the game bootstraps, as in
  v0.5.1), CORPUS-54 (a corpus mod's crop growth hook pre-flight passes, on Forge 61 and 47), CORPUS-55 (Forge 47's
  corpus client), and HUD-3 (NeoForge's HUD wrapping misses vanilla's conditions around three elements). PRE-18's
  end-to-end check on Forge waits behind CORPUS-53.
- **Decided:** the owner chose to refuse Forgified Fabric API on Forge now and try coexisting in the compatibility work
  (2026-11-02).
- **Verified:** the Forge pull requests' full matrices (runs 41382942938 and 41385466464, every gate on every
  version) and extended runs (41385577023 and 41386136422, the corpus runs informational).

## 2026-11-02: Parity, `main`'s half

- **NeoForge 21.1:**
  - **KEYMAP-2** (new, P0): Fabric API's key binding module refused every key binding, as NeoForge 21.1 creates the
    game's options before mods load, so JEI, Jade, Simple Voice Chat, Entity Culling and five more corpus mods lost
    their client side. `fabric-key-binding-api-v1` is native on 1.21.1: upstream's API, the key bindings registered on
    NeoForge's key mapping event with the key the player saved.
  - **CORPUS-49** (new, P0): 1.21.1's JSON data loaders ignored Fabric's load conditions (the plan left out upstream's
    hook there as on 1.21.11, where NeoForge's loaders evaluate them); Moonlight's trades stopped the corpus server.
  - **CORPUS-44:** Moonlight's check for Fabric API's internal pack class has a stand-in to find.
  - **CORPUS-45:** a mixin selector naming an overload by its intermediary name alone keeps picking that overload once
    remapped (the mapping table's format 3); pre-flight judges every value modifier's handler.
  - **CORPUS-46:** pre-flight judges constant injection points, so Pehkui's reach mixins are left out, not fatal.
- **NeoForge 21.11, SER-1:** a Fabric mod's call to vanilla's entity data serializer registration works, as on 1.21.1.
- **The engine, for the Forge branches** (their pull requests verify them): a MixinExtras local taking an argument by
  its name (PRE-18); fields a platform retyped to a subtype, as Forge's `featuresPerStep` (CORPUS-33, `RetypedFields`);
  two pre-flight lambda gaps in Forge's data loaders (LAMBDA-8, new); and the provider policy's platform-neutral parts
  moved from NeoForge's locator into core, with a fix for a mixin in another module's sub-package (Forge 47's loot
  config).
- **CI gates added:** 1.21.1's JSON loader conditions, its key binding with the saved key, and the failing test mod's
  unregistered holder (CORPUS-42's drop) on every NeoForge server; the client test mod compiles against the pass-through
  modules a platform adds (`passThroughTestmodfrapiModules`).
- **Found, for the compatibility work:** CORPUS-50 (Supplementaries' missing tags), CORPUS-51 (FrozenLib's registry
  mixin) and CORPUS-52 (ImmediatelyFast's depth state) on the 1.21.1 corpora.
- **Decided:** the owner deferred Forge's item storages in items and the effect events' hook to the compatibility work,
  listed as unsupported until then.
- **Verified:** 350 core tests locally; diagnostics runs 41354788270 (KEYMAP-2, CORPUS-44 and 45 on the 1.21.1
  corpora) and 41362521380 (CORPUS-46 and 49); this pull request's full matrix and an extended run.

## 2026-11-01: The Forge branches' CI from what a change touches

- **`forge` and `forge-legacy` synced with `main`** (#237, #238, by `scripts/sync-platform-branch.sh`): the quick
  check's stand-down, the picker's `--full` and `--all` modes, the docs and version 0.6.0.
- **Their workflows get `main`'s plan job:** a pull request to `forge` runs the Forge versions it touches, a run by hand
  all of them, a merge builds what it changed; each version's Forge, Java and Fabric API pins come from its folder
  instead of reads repeated in each step, Java for the game is selected once, and the version jobs no longer wait for
  the core job. **Decided:** their jobs stay one per version, not split into parts as on `main`, as each boots the game
  four times (six with `extended`).
- **The exit timeout on Forge:** a Forge or Forge 47 client stuck shutting down is stopped 2 minutes after it reached
  its world, as on `main` (CORPUS-48). Where Forge 47's mc-runtime-test logs only "Running game tests...", it doesn't
  arm, as before.
- **Times:** a pull request to `forge` 5.9 minutes (7.5 before: run 41349136428 against 40797440573), to
  `forge-legacy` 7.0 minutes (6 before: 41349147135 against 40797453188, its one version job alone 6.8 minutes, its
  build and clients slower than the last run's).
- **Verified:** the workflow rewrite's replacements each hit as counted, both workflows parse and their `steps`, `needs`
  and `matrix.target` references resolve, the picker on each branch's tree gives its versions and pins, the exit
  timeout on a simulated hang and a normal exit; both pull requests' full matrices green.

## 2026-11-01: CI runs what a change touches, in parallel parts

- **The full matrix from what changed** (`ci/changed-targets.py --full`): a pull request runs the versions it touches (a
  version's own folder that version, shared code all of them), a release tag or a run by hand all of them, and a merge
  into `main` builds what it changed.
- **Built once, tested in parts.** `build.yml` builds each version once and tests its jar and test mods in parallel jobs:
  `server` (the dedicated servers), `client` (the test mods, the platform's libraries and Fabric API, with their gates)
  and `mods` (Sodium and Iris for NeoForge on 26.x, the plugin hosts); with `extended` the newest NeoForge build joins
  `server`, the Fabric builds of the difficult mods join `mods`, and a `corpus` part runs both corpora. A job boots the
  game 8 times at most (16 before), and the version jobs no longer wait for the core job.
- **The quick check stands down** while the branch has an open pull request into `main`, `forge` or `forge-legacy`
  (it asks GitHub, and runs when it can't): each push to such a branch ran both before.
- **A version's pins come from its folder**: the loader version from `gradle.properties`, Fabric API from its
  `fabric-api-plan.json`, and the NeoForge mods whose plugin loading the client checks from `ci_plugin_hosts` (new);
  the workflow repeated them. The unused `experimental` matrix flag is gone.
- **Moved:** 1.21.1's informational client with Forgified Fabric API and Sodium for NeoForge, from every pull request to
  `extended`.
- **Decided:** the game installs are not cached across runs. A part installs one side once, in 10 to 25 seconds, and
  pushes to `main` run no game, so only pull requests would save the installs: an estimated 2 GB each against GitHub's
  10 GB per repository, enough to evict `main`'s Gradle caches, whose loss costs minutes per job.
- **Times** (wall time from the run's start to its last job): a pull request's full matrix 5.4 minutes (11.5 before:
  run 41344142404 against 40795950758 and 41342742615); an extended run 20 minutes (22 before: 41344706881 against
  40800647792), of which the 26.2 and 26.3 corpus clients spent 10 minutes each waiting at their time limit on
  CORPUS-48, and with the exit timeout below 14.3 minutes (41347080112, whose parts waited up to 4.7 minutes for
  runners behind this pull request's own run), those two parts taking 9.7 minutes instead of 18.5 and 15.7. The runner
  time stays about the same (about 48 job-minutes against 46 on a pull request): the same runs, spread over more jobs. The quick check still takes about 5 minutes on a
  branch without a pull request, and 6 seconds with one.
- **A client stuck shutting down is stopped two minutes after it reached its world** (`ci/neoforge/smoke-client.sh`,
  `SMOKE_EXIT_TIMEOUT`), with its threads dumped and the run failed as a timeout would, not at the run's own limit of
  10 minutes. Found by the extended run: CORPUS-48 (new, P2), the 26.2 and 26.3 corpus clients' integrated servers
  waiting in Xaero's World Map's world unload once mc-runtime-test stopped them; in v0.5.1's tag run they exited in
  about a minute. Whether a player's own quit hangs is UNVERIFIED.
- **Verified:** the picker's modes locally on sample changes; both workflows parse and every `steps`, `needs` and
  `matrix` reference resolves; each step's condition evaluated per version and part; this pull request's full matrix
  and an extended run by hand, every gate passing (41347057558 and 41347080112 on the last commit); the quick check
  standing down on this branch's push (run 41344139306); the exit timeout on a simulated game that hangs after its
  finish line and one that exits, and in CI stopping the 26.3 corpus client 2 minutes after its world, with Xaero's
  World Map's unload in its thread dump again (41347080112).

## 2026-11-01: The v0.6.0-beta pass starts; the project and the spec rethought

- **The owner's brief** (2026-11-01): leave alpha, with every branch and Minecraft version at beta quality, in seven
  tasks (roadmap, *The v0.6.0-beta pass*). **The owner's decisions:** all three platforms are held to one stability bar,
  with coverage allowed to differ and what a platform lacks listed as unsupported; Fabric's renderer API keeps Fabric
  API's renderer, and Fabricated builds the seams; the Fabric builds of Sodium, Iris, Essential, OneConfig and PolyPlus,
  and mods like them, are made to run rather than refused for being hard.
- **The rethink** (roadmap): the design holds against its four goals. The gaps found: a Fabric model that throws while
  drawn stops the game (FRAPI rule 8, new), the CI jobs boot the game up to 16 times each, Forge has no renderer test
  and no gated client with Fabric API, and the Forge loaders don't call the engine's provider policy and refusals. Every
  item still experimental has a decision and a task; thirteen informational CI runs each become a gate or go.
- **The beta, redefined** for every platform: the stability bar (now with isolation after code runs), the
  compatibility targets per platform, the ship criteria and what blocks it. **Plans:** FRAPI (R1 to R8) and the
  difficult mods, each with its CI gate.
- **The roadmap** lost its history: the rethinks and decisions of 2026-10-27 and 2026-10-28 and the v0.5.0 plan became
  *Standing decisions* (what still holds; the reasoning stays in this file's entries). ARCHITECTURE's goals and
  non-goals and RESEARCH §4 follow decision 3; `claude.md` allows a session's own working branch.
- **GSON-2** moved to `FINDINGS.md`: the Forge branches fixed it (#233, #234).
- **Version 0.6.0** in development (`gradle.properties`, README's status, ARCHITECTURE), as v0.5.1-alpha is published.
- **Verified:** documents and the version only; the `coreOnly` build and its unit tests pass locally.

## 2026-10-28: v0.5.1-alpha carries the follow-up's fixes

- **The owner's decision:** the world-join crash made the v0.5.1-alpha draft unusable for real packs, so its fixes ship
  in the same release, rebuilt, rather than a later one. The version is 0.5.1 again on `main` (it was 0.6.0 since
  #228) until the release is published; 0.6.0's development resumes after it. README, ARCHITECTURE and the roadmap say
  so.
- **Release notes** (`releases/v0.5.1-alpha.md`): GSON-1 and PKG-5, Fabric Loader's `loadIntoTarget`, Fabricated's file
  by name, the Forge builds' class-path fix (GSON-2) and OneConfig's differences under the known limits.
- **GSON-2:** Forge 47's ModLauncher (10.0.9) makes the game loader's fallback its boot layer's loader, as NeoForge
  21.1's does, so its builds had GSON-1: a local Forge 47 server failed the test mod's stats read with
  "NoClassDefFoundError: com/google/gson/internal/Streams", and passes with the fix. Forge 61 to 66 aren't hit: their
  ModLauncher (10.2.6) leaves the fallback unset, and a local Forge 61 server (1.21.11) read the stats without the fix.
  The Forge branches' sync passes ModLauncher's boot layer loader on both, so `forge-shared` stays one.

## 2026-10-28: Fabricated's file by name in a crash report

- **Fabricated's in-game mod** showed in a crash report's mod list as its cached file, a SHA-256
  (`b175323ddb...jar` in the owner's report). It is now a cache entry like the translated mods,
  `entries/fabricated-<hash>/fabricated.jar`, and NeoForge names it `fabricated.jar`. The old file is cleaned with the
  cache's unused files.
- **Left alone, as the owner said:** resource packs' `pack_format` errors, Essential's `UnionFileSystemProvider.delete`
  error, the missing `ambientsounds` warning and Mixin's "is public and should be specified in value" warnings.
- **Verified:** locally, the 1.21.1 server: FML logs `Found mod file "fabricated.jar"`, every check passes (63).

## 2026-10-28: OneConfig's mixins against Fabric's behaviour

- **Checked, as the owner asked:** OneConfig's mixin plugin asks Fabric Loader nothing (it applies every mixin but its
  toggles), and its config is registered once. Mixin's "Renaming @Accessor method oneconfig$all ..." is Mixin's own
  naming of static interface accessors, as on Fabric (read in Mixin's `MixinPreProcessorStandard`).
- **`NoSuchMethodError: KeyMappingRegistryAccessor.oneconfig$map()`:** NeoForge retyped `KeyMapping.MAP` to its
  `KeyMappingLookup`, so pre-flight leaves the `Map` accessor out (the report's `LEFT_OUT` line). OneConfig catches it
  and warns. A bridge (a `Map` view of NeoForge's lookup) is noted in the roadmap (KEYMAP-1), not built.
- **`NoSuchMethodError: Component.asComponent()`:** adventure-platform-fabric gives `Component` Adventure's
  `ComponentLike` on Fabric. Pre-flight disables it: two of its mixins give library classes NeoForge loads without
  mixin support (authlib's `GameProfile`, Brigadier's `CommandSyntaxException`) Adventure's interfaces, which its API
  casts to (LEAVE-1); LIB-1 bridges only a mod's own interfaces. The `skipMixins` the report suggests loads it.
- **Fabric Loader's `FabricLauncher.loadIntoTarget`** is provided (OneConfig loads its Mod Menu API shim's entrypoint
  with it; the shim's package is OneConfig's own, so the class still can't load, and Fabricated provides Mod Menu's API
  itself). `LauncherTest`.
- **COMPATIBILITY:** what of Fabric's behaviour these can't match, under *Mixins NeoForge's code can't take*.
- **Verified:** `LauncherTest`; the causes read in the owner's log and report, OneConfig's and adventure-platform-fabric's
  public sources, and Mixin's. OneConfig itself runs in CI's informational Polyfrost run only (its 1.21.1 log shows the
  same `oneconfig$map` warning).

## 2026-10-28: Vanilla can't read Gson's internals on 1.21.1

- **The owner's report** (the reference pack on v0.5.1-alpha): joining a world crashed the integrated server with
  "NoClassDefFoundError: com/google/gson/internal/Streams" in vanilla's `ServerStatsCounter.parseLocal`, and OneConfig
  hit the same reading JSON.
- **Cause (GSON-1):** not the package guard, as suspected: it already leaves a Fabric jar's copy of a platform package
  out for every layer the game reads (on NeoForge 21.1 ModLauncher's boot, service and plugin layers), unexported
  packages included, and the pack's report shows no Gson package taken. Gson's module doesn't export
  `com.google.gson.internal`, so NeoForge 21.1's game class loader hands its classes to its fallback, which ModLauncher
  makes the loader of the launcher's libraries; LOADER-2's loader (jars mods add to the class path) replaced that
  fallback with one going to the game loader's parent. Since v0.4.0, on NeoForge 21.1 only (FML 10 to 12 make the
  fallback the parent).
- **Fix:** the loader goes in front of the fallback each platform names (`Fml.gameFallback`). The Forge branches have
  the same call to fix at their next sync (GSON-2, roadmap).
- **Kotlin (PKG-5), found by the new client run:** on NeoForge 21.11 and 26.x every Kotlin package loaded twice,
  Kotlin for Forge's (2.4.0, which FML 10 and later load with its language provider in their plugin loader, no module
  layer) and Fabric Language Kotlin's (2.4.21, in the game's loader). The package guard didn't read the libraries
  NeoForge mods nest. It now does: their packages are the platform's, and a Fabric jar's copy is left out, with a line
  in the report. NeoForge 21.1 was right already (Kotlin for Forge's Kotlin is on a module layer there).
- **Tests:** every server and client run of the test mods reads a player's stats file the way vanilla does, beside a
  new test jar that shades part of Gson (`fabricated-testmod-shade`), whose package the server run requires left out;
  a new client run joins a world with that jar, Kotlin for Forge and Fabric Language Kotlin, and requires Fabric
  Language Kotlin's copy of Kotlin left out for Kotlin for Forge's (gated, where both have builds).
- **Verified:** locally, the stats read failed on the 1.21.1 server with the owner's error before the fix and passes
  after; the 1.21.1 and 26.1.2 servers pass every check (63). For PKG-5, a stand-in NeoForge mod nesting a library
  (which FML 11 lists among its plugins) beside a Fabric jar bundling its package: the Fabric copy is left out on 26.1.2
  and on 1.21.1, every check passing (63). The new client run, Kotlin for Forge and Fabric Language Kotlin in CI.

## 2026-10-28: Start of 0.6.0, toward 0.6.0-beta

- **v0.5.1-alpha** is a draft release (the owner's choice), built by the release workflow from `main` at `7163547`
  (after #227), `forge` at `aff5b0e` and `forge-legacy` at `5a1ff6a`, for the owner to publish.
- **Version 0.6.0** in development (`gradle.properties`, README's status, ARCHITECTURE), as 0.5.0's was started.
- **Beta defined** (roadmap, *Beta: what 0.6.0-beta means*): NeoForge's on every version, the Forge platforms
  previews; a stability bar (no launch stops for Fabricated, no open P0 or P1 on NeoForge, no open finding on untrusted
  input, upgrades that keep a game directory, the 1.x API stable); compatibility targets as gates (the test mods, the
  renderer and Sodium runs, packs with Forgified Fabric API, the corpora, the owner's reference pack); a launch-cost
  baseline; and ship criteria. What blocks it today: SER-1, CORPUS-44 to 46, FRAPI-5, SEC-5, the informational runs
  not yet gates, PERF-2. The roadmap's *Next release* says 0.6.0-beta.

## 2026-10-28: v0.5.1-alpha

- **Version 0.5.1** (the owner's choice: a patch release of v0.5.0-alpha), API 1.1.0 as T1 made it.
- **Release notes:** `docs/releases/v0.5.1-alpha.md`. README (its status, Connector refused), ARCHITECTURE (the
  version) and the roadmap (the update's plan, in *Next release*) say so.
- **Then:** the Forge branches are synced with `main` for their jars, the full matrix with the extended runs goes on
  every branch and version, the release workflow builds the jars without publishing, and the owner decides the tag.
- **The release's runs:** the extended runs on `main` (40762508369), `forge` (40763699822) and `forge-legacy`
  (40763704487) and the release workflow's build (40763724245, ten jars and their checksums, nothing published) were
  green. **CORPUS-47 is verified on the real mods:** the 1.21.1 client with OneConfig 1.5.2 and PolyPlus 1.3.15 leaves
  OneConfig's chat mixin out, with adventure-platform-fabric disabled and explained, and reaches a world (to
  `FINDINGS.md`). The 1.21.1 corpus runs stop where the release notes say (CORPUS-44, 45; CORPUS-46's cause found:
  Pehkui's reach mixin finds no target on NeoForge 21.1).
- **Found by those runs, fixed before the release (the owner's choice):**
  - **PROVIDER-6:** with Forgified Fabric API, a Fabric initializer making a registry with its `FabricRegistryBuilder`
    threw, as NeoForge refuses a registry after its new-registry event, and Fabricated runs initializers later than
    Connector does. NeoForge's check lets one through while a Fabric entrypoint runs (`RegistryManagerLateRegistryMixin`,
    always on). The test mod makes a registry the builder's way on every run, and the server with Forgified Fabric API
    requires its registry made; with another mod's registry sync, it checks what mods need of it (made, entries,
    callback, sync flag), not Fabricated's attributes and aliases.
  - **DUP-2:** on NeoForge 21.1 a second Fabricated jar ended in a module error after DUP-1's refusal, which CI's check
    didn't catch (it read the refusal's text). The other Fabricated jars are now claimed and never loaded, and the
    refusal checks fail on a module error.
  - **Found by this change's CI (PROVIDER-7, not Fabricated's):** with the test mod's initializers now running beside
    Forgified Fabric API, its 26.x item API stopped the servers: it answers NeoForge's equipment slot query for an item
    with Fabric's slot provider by casting the item to an entity. The 26.x test mod skips its item checks when another
    mod provides that module; recorded in the roadmap.
  - **Noted, not fixed (ENTRY-1):** a mod failing its initializer after registering a configuration task can leave a
    singleplayer join waiting (the test mod's 1.21.1 client with Forgified Fabric API, before PROVIDER-6).
- **Verified:** locally, the 1.21.1 and 26.1.2 servers with the test mods pass every check, the new one among them,
  which fails without the fix; both refusals stop the launch with their message and no module error on both versions,
  where the second-jar one failed on 1.21.1 before. In CI (run 40772701272) every other job passed, the clients' new
  check and both refusals on all five versions among them; with Forgified Fabric API the test mod's registry is made on
  1.21.1, 26.1.2 and 26.2, and the 1.21.1 client joins a world and exits normally where it waited before.

## 2026-10-28: Cleanup

- **Duplicated logic merged:** `Pipeline`'s two maps of NeoForge mods by id now share one rule, the newest copy of a
  mod (as NeoForge loads), where `providedElsewhere` had kept the first it met; one byte search for an annotation
  descriptor (`Annotations.mentions`) where `EnvironmentStripper` and `MultiLoaderJars` each had one; the engine
  modules' Java 21 toolchain, Java 17 target, repository and JUnit setup in one block of the root build, where `core`,
  `api` and `fabric-loader-api` each repeated it.
- **Dead code:** `MultiLoaderJars.forNeoForge`, which only its tests called (they ask `fabricReason`); 1.21.1's own
  copy of the login listener accessor, which made its shared login code cast to an accessor it didn't apply (MIX-2,
  found completing `MIXINS.md`).
- **Outdated docs:** `claude.md` and `PORTING.md` described the one-tree model (building a Forge version on `main`, the
  Forge workflows on pull requests to `main`, every branch holding every platform) and the test-mod and pass-through
  compile setup per version; the roadmap called CACHE-3 and ARCH-1 open and listed cross-platform copies to merge that
  now live on separate branches. `MIXINS.md`, which lists every mixin, was about 60 short: completed, with
  `scripts/check-mixin-inventory.py`, which the core CI job runs, so a mixin added without its row fails.
- **Checked, kept:** `ChunkGeneratorFeaturesMixin` (NeoForge declares `refreshFeaturesPerStep` on all five versions);
  the Forge conditions in the shared build files and core's Forge descriptor and helpers (the Forge branches use them,
  and a sync would delete what `main` deletes); the fluid render helpers' one shared handle (merging them would couple
  two classes for three lines); access widener `transitive` flags and the retired config keys (roadmap, *Noted at the
  cleanup*). No public API change (`docs/API.md` unchanged).

## 2026-10-28: Sharing packs with Sinytra's ecosystem

- **The specification, rechecked** against what packs hold (roadmap, *Rethink, 2026-10-28*): Fabricated replaces
  Sinytra Connector and shares packs with its libraries. Who owns what, in one table: Connector and a second Fabricated
  jar refused; Forgified Fabric API's modules (and those NeoForge mods bundle) theirs; Fabric Loader's API always
  Fabricated's; Kotlin the platform's; Connector placeholders loaded as the Fabric mods they are.
- **Considered and not done:** running beside Connector, keeping Fabricated's modules over Forgified Fabric API's,
  requiring Forgified Fabric API, patching its behaviour where it differs (PROVIDER-5).
- **Noted for the Forge branches:** their loaders still have to call the shared provider policy and refusals; whether
  Forge 47 packs mix Connector or Forgified Fabric API with Fabricated is UNVERIFIED.
- **Corrected:** the roadmap's statements of the one-tree model (its vision, the 2026-10-27 rethink's first item, the
  parity table), now each platform's own branch. No code changed.

## 2026-10-28: Coexistence fixes and refusals

- **The reference pack** (the owner's 1.21.1 log, report and mod list: Forgified Fabric API, Sodium and about 130
  Fabric mods): it stopped on PROVIDER-1's `ResolutionException`, fixed in T1. Of its seven disabled mods, five were the version and
  `fabric` dependency checks T1 fixed (VER-2, DEP-1); adventure-platform-fabric (mixins into library classes NeoForge
  loads without mixin support) and languagereload (a `@Redirect` whose call NeoForge's build doesn't make) stay
  disabled, each explained in the report with a fix to try. The pack itself was not run here.
- **Fixed** (each in `FINDINGS.md`): PROVIDER-3 (a Fabric mod's container shows its files as NeoForge reads them, so
  Forgified Fabric API's resource loader no longer stops the server on a built-in pack with its NeoForge build's
  sections), PROVIDER-4 (the API read `NATIVE` for a module another mod provides when a skipped copy came first in the
  report), DUP-1 (a second Fabricated jar is refused).
- **The reference pack's next stop, fixed (CORPUS-47, UNVERIFIED on the real mods until the extended run):** OneConfig's
  chat mixin needs adventure-platform-fabric, which OneConfig nests and pre-flight disables, and Mixin stopped CI's
  Polyfrost client attaching it (run 40683010866). A mixin that calls into a class of a Fabric mod that isn't loading is
  now left out of a config that isn't required or has a plugin (Mixin's attach error stops the game for any config):
  its mod is translated again without it, and the report lists it under *Mixins left out (they need a Fabric mod that
  isn't loading)*. A required config without a plugin still disables its mod (CORPUS-15).
- **The owner's decision, done:** Sinytra Connector beside Fabricated is refused with an error naming both jars, and
  Fabricated loads no Fabric mod (roadmap, *Decisions, 2026-10-28*). **Decided, not asked:** a second Fabricated jar is
  refused the same way; the shared detection is in core (`ConflictingJars`) for the Forge branches' next sync.
- **Noted, not Fabricated's:** PROVIDER-5, Forgified Fabric API's networking refusing a payload in the `minecraft`
  namespace (NET-4), which failed the test mod's initializer on CI's 1.21.1 client run with it and so skipped the test
  mod's client entrypoints. The test mods now skip that case (and NET-3's) when another mod provides networking, and
  the smoke checks print `SKIP` for a check a test mod reports as skipped.
- **CI:** the server run with the real Forgified Fabric API keeps the test mods again and must take the test mod's
  built-in pack; a server run per version with a stand-in for Connector, and one with a second Fabricated jar, must
  each stop with Fabricated's error.
- **Verified locally:** core tests; 1.21.1, 1.21.11 and 26.1.2's jars and test mods build; the 1.21.1 server smoke run
  passes every check; the Connector and second-jar refusals stop the launch with the error on 1.21.1 (FML 4) and
  26.1.2 (FML 11). The real Forgified Fabric API runs are CI's only.

## 2026-10-28: A branch per platform

- **The owner's request:** `main` is NeoForge's branch with the shared engine; Forge and Forge 47 code each live only
  on their own branch, with the same folder structure. This replaces the one tree of 2026-10-26 to 2026-10-27
  (`claude.md`, *Branches*; roadmap, *Decisions, 2026-10-28*).
- **`main`:** the Forge platforms' folders, workflows and branch READMEs left (`loader/forge*`, `mc/forge*`,
  `mc/platform-forge*.gradle`, `mc/forge-mixinextras.gradle`, `ci/forge*`, `build-forge*.yml`, `branch-readme.yml`,
  `docs/readme/`), and COMPATIBILITY's Forge table moved to the Forge branches' `docs/FORGE.md` and
  `docs/FORGE-LEGACY.md`. `settings.gradle` configures the platforms whose folders a branch holds; the quick check
  builds the branch's platform for shared changes; the release workflow builds each platform's jars from its own
  branch (`main`, `forge`, `forge-legacy`, pinned when it starts); `scripts/sync-platform-branch.sh` merges `main` into
  a Forge branch, keeping its platform and leaving NeoForge's out.
- **Decided, not asked:** no branch is deleted; the shared build file (`mc/mc.gradle`) keeps its few Forge conditions,
  so a sync merge never conflicts on it; `forge-shared` is kept on both Forge branches, and a change to it is made on
  both.

## 2026-10-28: Sharing the game with Forgified Fabric API

- **The owner's report:** a v0.5.0-alpha 1.21.1 pack with Forgified Fabric API and Sodium for NeoForge stopped before
  any mod ran: "ResolutionException: Modules fabricated and fabric_screen_handler_api_v1 export package
  net.fabricmc.fabric.api.screenhandler.v1 to module bettermounthud".
- **Reproduced** with stand-ins (a NeoForge mod with that id and package; a plugin library with Fabric Loader's
  packages): two causes, Fabricated's native Fabric API modules against a NeoForge mod's copy (1.21.1, 1.21.11) and its
  Fabric Loader API against Forgified Fabric Loader's (1.21.1, with or without Fabric mods).
- **The owner's decisions** (roadmap, *Decisions, 2026-10-28*): Fabric API modules yield to the mod that provides
  them; Fabric Loader's API is always Fabricated's.
- **Fixed** (each in `FINDINGS.md`): PROVIDER-1 (a module another mod provides is that mod's; Fabricated's copy stands
  down with its mixins and bridges), PROVIDER-2 (another jar's copy of Fabric Loader's API is left out as FML reads
  it), VER-2 and DEP-1 (`1d4699d`: Forgified Fabric API's version and its umbrella's `provides` satisfy Fabric mods'
  dependencies), NAME-1 (translated jars named after their mod in FML's logs, not `remapped.jar`), LINK-4 (the linkage
  check now counts installed NeoForge mods' classes: the owner's report warned of classes Forgified Fabric API has, and
  with PROVIDER-1 a Fabric API module from the official jar would have been dropped for one). A jar whose NeoForge
  metadata is a placeholder for Sinytra Connector (`connector:placeholder`) is loaded as the Fabric mod it is.
- **API 1.1.0:** `FabricApiModule.Status.PROVIDED_BY_MOD` (`docs/API.md`); no other change.
- **Checked, no change needed:** Continuity's Fabric jar carries such a placeholder (read in its source) and loads as
  the Fabric mod it is, with or without Forgified Fabric API; LambDynamicLights' jar was not read here (UNVERIFIED).
  Kotlin for Forge's Kotlin is the platform's, and Fabric Language Kotlin's bundled copy is left out (`PackageGuard`).
  Discovery: on the stand-in runs 2.2 to 2.8 s cold for 8 translated Fabric mods and 0.6 to 0.9 s warm, every
  translation from the cache; the report's 3.9 s cold for about 120 mods is about 30 ms a mod.
- **CI:** a gated server run on every version with `ci/neoforge/standins.py`'s mods (a module provided straight and
  nested, a copy of Fabric Loader's API with its language loader service, two versions of a nested library, and a
  second launch that must take every translation from the cache); a server run with the newest Forgified Fabric API,
  Kotlin for Forge and Fabric Language Kotlin (the server must start); a 1.21.1 client run with Forgified Fabric API
  and Sodium (informational).
- **Verified locally:** core tests (329); the in-game mods and test mods of 1.21.1, 1.21.11 and 26.1.2; their server
  smoke runs with and without the stand-ins, every check passing. 26.2 and 26.3 build only in CI (*Unverified and
  blockers*); their `native-modules.json` were written from v0.5.0's in-game mods and are checked by the build.
- **CI on #217:** the real Forgified Fabric API (26.1.2, 26.2) was taken for the provider of its modules, with no
  package conflict, and then stopped the server in its own resource loader, on the test mod's built-in pack
  (PROVIDER-3, open for T4); that run now leaves the test mods out.
- **Noted, open:** PROVIDER-3, DUP-1 (two Fabricated builds in one mods folder go undetected).

## 2026-10-28: The 1.21.1 corpus before v0.5.0

- **Extended runs on `main` before the release** (`b409300`): NeoForge 40625072551, Forge 40625075054, Forge 47
  40625077485, all green (the corpus runs are informational). Their corpus summaries showed the 1.21.1 corpus servers
  stopping; the other versions' were as before.
- **The owner's decision:** fix the 1.21.1 corpus first, in its own pull request, then release.
- **Fixed** (each with its cause in `FINDINGS.md`):
  - **CORPUS-39:** `FabricBlockSettings.create()` was missing on 1.21.1 (TechReborn, Traveler's Backpack): an earlier
    change had merged it into `of()`, but both keep Fabric's own names in Intermediary.
  - **CORPUS-40:** vanilla's block entity type builder (1.21.1 only) lacked Fabric's injected `build()` (Farmer's
    Delight).
  - **CORPUS-41:** NeoForge 21.1 refuses mods' calls to vanilla's `EntityDataSerializers.registerSerializer`, which
    Fabric mods for 1.21.1 make, having no Fabric registry (Moonlight, Friends and Foes): such a call now registers
    the serializer in NeoForge's synced registry.
  - **CORPUS-42:** content a Fabric mod built before its entrypoint failed stopped the registries' freeze (every
    NeoForge version): once an entrypoint has failed, the leftover holders are dropped with an error naming them.
  - **CORPUS-43:** on NeoForge 21.1 a Fabric mod shading checker-qual's annotations (Axiom) stopped module resolution:
    the packages of every ModLauncher layer the game reads now count as the platform's.
- **Merged (#211, `8970aab`), then the extended run again** (40683010866, green): CORPUS-41 to 43 cleared (Moonlight
  and Friends and Foes register their serializers; the leftover holder is dropped, with its error; the advanced
  server resolves its modules). Loading now went further and showed the next layer.
- **The owner's decision on that layer:** one bounded round, then the release whatever the next run shows.
  - **Fixed:** the rest of CORPUS-39, my incomplete fix: `FabricBlockSettings`' 26 setters under Fabric's own names
    (`requiresTool()`, `sounds(...)` and the others), found by comparing every public method of the native modules'
    classes with the official 0.116.17 jar.
  - **Known limits of v0.5.0-alpha**, open in the roadmap: CORPUS-44 (Moonlight needs an internal class of Fabric
    API's resource loader; the 1.21.1 corpus server stops), CORPUS-45 (a LambDynamicLights hook applied to the wrong
    `getLightColor` overload stops the 1.21.1 corpus client; cause UNVERIFIED), CORPUS-46 (the 1.21.1 advanced runs
    stop past module resolution; cause UNVERIFIED), CORPUS-47 (the 1.21.1 OneConfig client).
- **The final extended run** (#213 merged as `bf3f49a`; run 40691316584, green): Traveler's Backpack loads;
  TechReborn stopped at one more `FabricBlockSettings` name, `luminance(ToIntFunction)`, which my comparison by name
  and parameter count had missed. Added, and the comparison redone by exact descriptor (nothing else missing). The
  1.21.1 corpus server still stops at Moonlight (CORPUS-44) and the client at LambDynamicLights (CORPUS-45), as
  recorded; no further extended round, as decided.
- **Noted, open:** HOLD-2 (the Forge ports have no CORPUS-42 drop yet), SER-1 (NeoForge 21.11 refuses vanilla's
  serializer registration too; no Fabric mod for 1.21.11 has been seen calling it).
- Decided here: CORPUS-41's hook stays 1.21.1's (SER-1); CORPUS-42 drops holders only after an entrypoint failure, so
  content never registered without one still fails as on Fabric.
- Verification: NeoForge 1.21.1, 1.21.11 and 26.1.2 compile; the 1.21.1 and 1.21.11 server smokes pass locally (60
  of 60 checks), the 1.21.1 test mod now checking `create()`, the builder's `build()` and a serializer registered
  through vanilla's method. CORPUS-42 and CORPUS-43 were reproduced locally first (a throwing test mod that builds a
  fluid; a jar shading a checker-qual annotation): each stopped the 1.21.1 server without its fix and starts with it.
  #211's full matrix on `962ba0e` (run 40681622872) was green. For the setters: the API comparison, then the 1.21.1
  server smoke locally (60 of 60, the test mod calling some of them).

## 2026-10-28: Cleanup before v0.5.0

- **Pre-flight's structure (ARCH-1):** the injector repairs run from one ordered table, and the repair families are
  classes of their own (`LambdaRepairs`, `OverloadRepairs`, `CallRepairs`, `ConstructorRepairs`, `LocalRepairs`,
  `MixinRepairs` for the class-level and member repairs) over the run's shared lookups (`PreflightClasses`,
  `PreflightPart`). `MixinPreflight` (4,075 lines, now 1,175) keeps the checker and its public API; no behaviour
  change.
- **Duplicated sources merged** (about 3,700 lines): NeoForge 1.21.1's and 1.21.11's identical sources move to a new
  shared folder, `mc/neoforge/common121` (transfer, networking, loot, biome and content registry code, NeoForge
  mixins, test-mod parts: 58 files, both versions compiling to the same classes); biome and login sources whose copies
  together covered an existing shared folder move there; Forge's `BlockBreakEvents` and `ForgeMods` move to
  `mc/forge-shared` and `loader/forge-shared`. What a new kind of shared folder would merge (the loot mixins Forge and
  NeoForge both have, `fabricapi-overrides`) is noted in the roadmap.
- **Dead code and stale configuration:** the unread `fabric_loader_api_version` property (CFG-2), an unused
  parameter, a `canHydrate` form NeoForge 21.1 doesn't have; comments that described research-era placeholders,
  files that don't exist or the wrong folders.
- **CI:** the corpus client no longer runs Xaero's World Map apart (CORPUS-2 is fixed); the smoke scripts print
  failed checks without a pipe into `head` (CI-2); the Forge smoke servers no longer dump the installer's layout and
  the Mojang names the native modules were checked against.
- **Documents** brought up to date with the code: 1.21.1 in the current-state claims (ARCHITECTURE, PORTING,
  COMPATIBILITY, claude.md), the layout tree, the config parser and logging, the crash attribution Fabricated doesn't
  do, MIXINS.md's configs and counts for every version, the Forge READMEs' folders, the jar counts, NOTICE's paths and
  bundled Intermediary versions, the API jar (not attached to releases). The compatibility plan's reason for malilib
  says PIP-1 restores the map it uses.
- Decided here: the retired config keys stay accepted and ignored at 0.5.0, so older configs don't warn. Forge 47's
  fluid storages keep no component guard on purpose: its fluids and Fabric's variants both carry NBT, which
  `FluidUnits` translates (Forge 61 to 66's guard exists because components can't be).
- Verification: core's build and its 322 tests; NeoForge 1.21.1, 1.21.11 and 26.1.2 and Forge 1.21.11, 26.1.2 and
  1.20.1 compile locally, and javap of every class of NeoForge 1.21.1 and 1.21.11 matches before and after the
  `common121` move. NeoForge 26.2 and 26.3 don't build in this container (*Unverified*); the pull request's full
  matrix covers every version.

## 2026-10-28: Minecraft 1.21.1 on NeoForge 21.1

- **The owner's decision:** the whole 1.21.1 NeoForge target before the release (server, client, bridges, corpus),
  rather than a server preview.
- **A loader for NeoForge 21.1:** its FML 4 still runs on ModLauncher, so NeoForge's loader classes come in two
  variants (`loader/neoforge/src/fml` and `src/modlauncher`, each behind an `Fml` facade), chosen by the version's
  `loader_variant`. Mojang's mappings are found where NeoForge 21.1's installer leaves them (a NeoForm-versioned
  folder).
- **The in-game mod for 1.21.1:** the shared code builds for it through a renamed copy (`renamed_classes`:
  `Identifier=ResourceLocation`) and small version helpers; what only 1.21.11 and later need moved to
  `mc/neoforge/common12111`, and 1.21.1 has its own versions of the hooks whose targets differ. Fabric API 0.116.17
  with 18 native modules (`fabric-resource-loader-v0` for v1, and `fabric-particles-v1`, as on Forge 47), fuel through
  NeoForge 21.1's data map and burn time event, and the plan skips of 1.21.11.
- **Storage and energy bridges** on NeoForge 21.1's handler capabilities: the Forge bridge, ported, with fluid data
  components crossing both ways and Team Reborn's energy API on blocks and in items. Decided here: items in items stay
  unbridged on this version, as on Forge.
- Defects the port found, fixed:
  - **SCAN-2:** classpath scans got `union:` URLs from NeoForge 21.1's jar handler; mod jars now open as the JDK's
    zip file system, and Fabric mods' directories are answered first.
  - A connection closed during configuration crashed the 1.21.1 server: the networking bridge named 1.21.11's
    accessor; it now asks Fabric API's `ServerConfigurationNetworking.getServer`.
  - Fabric's item settings weren't applied to `Item.Properties` on 1.21.1 (`NoSuchMethodError`).
  - **REG-7:** on the first 1.21.1 client run, Fabric's main and client entrypoints ran at the end of `Minecraft`'s
    constructor, after the first resource reload's common setup had closed registration ("Registry is already
    frozen"): NeoForge 21.1 loads mods inside the constructor, so they now run right after it has.
  - **COLOR-2:** with the Fabric API jar, `fabric-rendering-v1` (and the modules that need it) was off on the 1.21.1
    client: NeoForge 21.1 keeps block and item colours in maps, as on Forge. The plan leaves out upstream's lookups
    and the in-game mod reads NeoForge's maps, as on 1.21.11 for blocks.
  - **SHADER-2:** past COLOR-2, upstream's shader hooks named NeoForge's shaders twice
    (`neoforge:neoforge:shaders/...`), so the first resource reload failed and the client never reached a world.
    NeoForge 21.1 resolves shader namespaces itself, as Forge 47 does: the plan leaves the hooks out (SHADER-1).
  - **PART-3:** with the Fabric API jar, `fabric-particles-v1` was off on the 1.21.1 client: NeoForge 21.1 keys the
    particle engine's providers by id, as Forge 47 does. Fabricated now ships the module, ported from Forge 47's
    (PART-1).
- **The test mod on 1.21.1:** the shared parts through `TestCompat`, 1.21.1 versions of the parts whose Fabric API
  differs, and the same log lines, so the smoke scripts stay one; they check mob conversion where 0.116 has no effect
  events. The test mod's resource loader dependency and its built-in pack's formats are build properties.
- **CI:** 1.21.1 joins NeoForge's full matrix and the release. The mods reading plugins are pinned to the builds its
  first run fetched; REI 16 names its common plugins `REIServerPlugin`, so the test mod's REI plugin is a class per
  version. The client smoke checks the native particles module on 1.21.1, and a gate checks Fabric API's client
  modules there (colour providers, the HUD callback) in the run with the Fabric API jar.
- Decided here: **Fabric renderer API models in chunk sections on 1.21.1 come after this change** (FRAPI-5, open):
  1.21.11's bridge is built on that version's block model parts, so 1.21.1 needs one of its own, measured on its
  corpus first. The module loads.
- Decided here: **Forge for 1.21.1 is not in this release.** It is Forge 52, an older FML and ModLauncher than the
  Forge 61 to 66 the `forge` folder targets, so it would need a loader variant and an in-game mod of its own.
- Verification: core's tests; local server smokes, all 60 checks: 1.21.1 without and with Fabric API 0.116.17 (25
  Fabric mods loaded, 18 modules native), 1.21.11 and 26.1.2 after the shared changes. Local 1.21.1 client smokes,
  all 36 checks, without and with Fabric API 0.116.17 (34 Fabric mods loaded, none disabled; the colour and HUD checks
  pass). CI's first 1.21.1 run (40606962688) found REG-7 and the REI plugin's interface. The pull request's full
  matrix on `26d3c4a` (#209): build run 40612982248 (every NeoForge version), build-forge run 40612982336 (after one
  re-run of Forge 26.2's job, whose client timed out setting up its window in Forge's early display) and
  build-forge-legacy run 40612982268, all green. The corpus has not run on 1.21.1 yet: pull requests skip it (it
  runs with `extended`).

## 2026-10-27: Forge development sped up, and the Forge corpus runs reaching the game

- **Shared Forge code:** the discovery classes both Forge loaders had in two identical copies (the class transformer and
  the transformation service, the translated jars' module metadata, the jar reader, the loader hooks, the nested jar
  reader) and the language provider live once in `loader/forge-shared`, which both platforms read, as `mc/forge-shared`
  does for the in-game mod. The quick check counts it as both Forge platforms'. Behaviour-neutral: Gradle found both
  platforms' jars up to date after the move.
- **The Forge corpus runs tested nothing of Fabricated's:** every Forge corpus server and client but Forge 64's stopped
  on an injected interface, because Forge was in its error state. A check for that (LAYER-1: each injected interface
  looked up among the game layer's modules, a warning where none or several have its package) found the cause:
  - **LOADERR-1:** with a loading error Forge loads only Minecraft and Forge, and Fabricated still transformed the
    game's classes, crashing in Forge's place. Fabricated now leaves them alone, so Forge's own error shows. The two
    Fabric jars Forge itself refuses (JEI's on Forge 61 to 66, YACL's on Forge 47) are left out of the corpus runs.
  - **JIJ-1:** Forge's jar-in-jar locator added the NeoForge-listed nested jars of translated Fabric jars a second
    time, untranslated: Forge 64's game layer failed to resolve. A translated jar now hides that list from Forge; the
    Forge test mods nest a jar listed both ways, gated on both platforms.
  - **MIXEXT-3:** discovery missed the MixinExtras Forge 61 to 66 offer, so mods depending on it were disabled; the
    in-game mod now nests 0.5.5 on every Forge version, from one shared script.
  - **REPL-1:** Forge Config API Port's Fabric jar was left out on Forge too, where nothing provides its API; it loads
    now. Mod Menu's stays out on Forge (its title screen hook stopped the Forge 66 client), with a report line that
    says so.
- Past those, the corpus runs reach the game (85 to 151 Fabric mods load, where Forge loaded only itself) and the next
  stops, fixed here and checked locally:
  - **PLAT-5:** core counted NeoForge's whole namespace as every platform's, so the port's copies of NeoForge's config
    classes were left out on Forge. The platform loader's own packages are now the platform descriptor's.
  - **PRE-17:** a variable modifier at a load of a local of a type the method no longer loads (Puzzles Lib's break
    speed hook, in a method Forge 47 reduced to a call) passed pre-flight and stopped the Forge 47 server. It is now
    left out. Moving it to the method Forge replaced it with is open (PRE-19).
  - **LINK-2:** a mixin adding an interface only a mod that isn't loading has (Porting Lib's base module on the
    Forge 47 client) left the game unable to define its target. Its mod is now disabled with the reason, plugin or not.
    Decided here: the mod is disabled even when its config's plugin might skip that mixin, as the alternative is a
    game that doesn't start; leaving out only the mixin is open (LINK-3).
- Open, in the roadmap: the `@Local` hooks of ImmediatelyFast and Mod Menu that pre-flight lets through on the Forge 65
  and 66 clients (PRE-18), and Forge 61 to 66's retyped `featuresPerStep`, which lithostitched and Fabric API's biome
  modifications write (CORPUS-33).
- Verification: the core build and its tests (`MixinPreflightTest`, `PipelineTest`, `PlatformLibrariesTest`); local
  Forge 66 and Forge 47 server smokes after each change, with and without Fabric API (27, 35, 34 and 40 checks);
  build-forge run 40570195894 and build-forge-legacy run 40570200260 on `d43a19e`, with their corpus logs. The full
  matrix runs on this change's pull request.

## 2026-10-27: the design rethought against its goals, and CI in two tiers

- The design and the way it is worked on, checked against the four goals (light, robust, safe, fast) for drift,
  over-engineering and dead ends: `roadmap.md`, *Rethink*. The engine holds; what changes is the process around it,
  and Forge parity keeps to Fabric API's own modules with targeted bridges rather than ports of NeoForge's native
  modules.
- **One pull request per task, into `main`** (the owner's decision), replacing one pull request per release branch and
  pass and decision D6. `forge` and `forge-legacy` get the same head at a release. Decided here: those two merges go
  by pull request without a CI run of their own, as `main`'s pull request already ran their full matrix on that code.
- **A quick check on each push** (`check.yml`): the unit tests and, for each platform the push changed, one version
  built and booted on a server with the test mods. `ci/changed-targets.py` picks the version from the changed paths:
  the version whose folder alone changed, else the platform's newest; shared code boots NeoForge's newest. Its Gradle
  cache entries stay on the working branch, which the next push reads.
- **The full matrix** (`build.yml`, `build-forge.yml`, `build-forge-legacy.yml`) runs on pull requests to `main`, on
  release tags (`v*`) and by hand, each for the platforms a change touched; the Forge workflows ran on pull requests
  to their branches before. A push to `main` only builds, which keeps `main`'s Gradle caches current for pull
  requests. NeoForge's informational runs (the newest NeoForge build, other mods' Fabric builds, Polyfrost, the two
  corpora) run on release tags and by hand with `extended`; every gate still runs on each pull request.
- **A job installs the game once** (`ci/install-cache.sh`): the first run of a version keeps its pristine install and
  the job's later runs copy it instead of running the official installer again. Locally, a Forge 66 server run took 50
  seconds with the installer and 28 with the copy, passing the same 26 checks.
- `claude.md` holds the new workflow (local first, push in batches, the full matrix once per task) and corrects the
  old note that the container can't reach the game's mavens. NeoForge 26.2 and 26.3 still don't build locally: JST
  2.0.10 never applies an access transformer to an anonymous class, here NeoForge's own `HolderSet$1 contents()`. CI
  builds them, for a reason still UNVERIFIED.
- Verification: `actionlint` on every workflow, `bash -n` on the scripts, `ci/changed-targets.py` on sample path sets,
  two local Forge 66 server smokes sharing one install. The full matrix runs on this change's pull request.

## 2026-10-27: Fabric's after-damage event on Forge 61 and 64

- **DAMAGE-1** (Forge 61, 64): Fabric API fires `ServerLivingEntityEvents.AFTER_DAMAGE` at the end of `hurtServer`,
  reading the damage dealt from vanilla's copy of it before blocking, which Forge 61's and 64's patches drop. On Forge
  64 upstream names the copy, so the hook was left out and the event never ran. On Forge 61 it takes the second float
  local, there the damage a shield blocked, so the event reported that as the damage dealt. The plans now skip the
  hook, and a mixin of the in-game mod fires the event with the damage `applyItemBlocking` is asked about. Forge 65 and
  66 keep the copy, and upstream's hook applies there.
- The forge test mod hurts a pig wearing a helmet twice: `ALLOW_DAMAGE` refuses the first hit, whose damage must not
  reach the pig, and the second, a falling block's, must fire `AFTER_DAMAGE` with 2.0 dealt and 1.5 taken.
- Verification: build-forge run 40544079471 on `1f6d837`: `damage events OK` on every version's server and client with
  Fabric API, and no failed check.

## 2026-10-27: Fabric's use and attack callbacks on Forge, and its sleep time event on Forge 47

- **SLEEP-2** (Forge 47): Fabric API asks `EntitySleepEvents.ALLOW_SLEEP_TIME` by redirecting the day check as a player
  tries to sleep and as a sleeping one ticks. Forge 47's patches replace both calls with its `SleepingTimeCheckEvent`,
  which checks the time only when no listener answers, so pre-flight left upstream's two hooks out and a Fabric mod
  letting players sleep in the daytime was never asked. The in-game mod now answers Forge's event from Fabric's, last,
  when no Forge mod has, and the plan skips upstream's two hooks. Fabric API for 1.21.11 and later has no such event:
  the bed rule, an environment attribute, decides when players may sleep.
- Fabric's use and attack callbacks (`UseItemCallback`, `UseBlockCallback`, `UseEntityCallback`, `AttackBlockCallback`,
  `AttackEntityCallback`) are asked through Forge's own interaction code on all five Forge versions, and their answers
  hold. Upstream's hooks apply as they are (pre-flight already renames the captured value the entity hook shadows), so
  nothing is bridged. The test mods' fake player uses an item, a block and an armor stand, and attacks the block and the
  stand, with Fabric API. A server without players ticks no chunk's entities at its first tick, so the armor stand's
  part waits for the test site's chunk, forced, to tick them.
- The Forge storage checks' descriptions name the tank item checks they also run.
- Verification: build-forge-legacy run 40536945888 and build-forge run 40536950507 on `a6e851f` pass, with the
  interaction check on every Forge version's server and client with Fabric API, and the daytime sleep on Forge 47's.
  The hooks left out and repaired are the ones before, but for SLEEP-2's two on Forge 47, now skipped by the plan.

## 2026-10-27: Fabric storages and Forge's item and fluid handlers on Forge

- Fabric mods' item and fluid storages and Forge mods' item and fluid handlers see each other on blocks on all five
  Forge versions, as `main`'s bridge has them on NeoForge: a Fabric mod's block entity has Forge's `ITEM_HANDLER` and
  `FLUID_HANDLER` capabilities, from Fabric's whole lookup, and Fabric's lookups fall back to the capabilities of a
  Forge mod's block entity. Each side answers for its own mods' blocks, told apart by namespace.
- Forge's handlers move at once or only simulate; Fabric's storages move in transactions that may be undone. A Forge
  handler seen as a Fabric storage simulates while a transaction is open and moves once the outermost one commits, so
  an aborted transaction never reaches a Forge mod's machine; items a handler then refuses are dropped at its block and
  logged. A Fabric storage seen as a Forge handler runs each call in a transaction of its own. Fluids move in whole
  millibuckets; on Forge 61 to 66 a fluid carrying data (Fabric's components, Forge's tag) doesn't cross.
- Fluid storages in items cross too: a Fabric mod's tank item has Forge's `FLUID_HANDLER_ITEM` capability, and
  `FluidStorage.ITEM` falls back to a Forge mod's item's. Forge's handler acts on the stack it belongs to, Fabric's
  storage on an item in a context, so the capability's context is a slot holding that stack: when Fabric's storage
  leaves the same item with other data, the data is written into the stack, as Forge's own tank handlers change it in
  place, and another item (an empty cell for a full one) becomes the handler's container. The other way, Forge's
  handler acts on a copy of one of the context's items, and the copy it leaves replaces that item in the transaction; a
  change that doesn't show in the item is refused, as a fluid kept in Forge's capability data would be lost.
- The Forge test mods check both ways with Fabric API: Forge's code fills and drains a Fabric mod's storages through
  the capabilities, and Fabric's code reaches a Forge mod's `ItemStackHandler` and `FluidTank` through the lookups, an
  aborted transaction leaving them as they were and two insertions in one transaction taking no more than the slots
  hold. For items, Forge's code fills and drains a Fabric mod's cell, which becomes another item when full, and its
  gauge, which keeps its fluid as damage, its own stack showing the change; Fabric's code fills and drains a Forge mod's
  cell in a machine's slot, an aborted transaction leaving it as it was. The first form of the Forge 47 check stopped
  the server without Fabric API at its first tick (locally): the JVM's verifier loaded Fabric's `Storage` for the test
  class's lookup providers. The test mods name Fabric's transfer API only in a class they load once the module is there.
- Verification: build-forge-legacy run 40518392639, build-forge run 40518397685 and build run 40518403486 on `e798dbc`
  pass, with the storage check on every Forge version's server and client with Fabric API; build-forge-legacy run
  40524838775 and build-forge run 40524844590 on `3a21a84` pass with the item checks added. The hooks left out and
  repaired are the ones before.

## 2026-10-27: Fabric's before-bake model modifiers on the Forge 47 client

- **MODEL-3** (Forge 47): Forge moved the code of the model baker's `bake` into an overload that also takes the sprite
  getter, and pre-flight moved the hooks whose points went there but not a variable modifier, so
  `fabric-model-loading-api-v1`'s before-bake hook was left out and `ModelModifier.BEFORE_BAKE` never ran. A variable
  modifier that picks its local by type now moves too.
- The Forge 47 test mod registers a model loading plugin whose before-bake and after-bake modifiers must both see the
  models baked, with Fabric API.
- With Fabric API, Fabric API's model loading module loads whole on the Forge 47 client (`COMPATIBILITY.md`).
- Verification: build-forge-legacy run 40508573809, build-forge run 40508578596 and build run 40508582533 on `6ee91f6`
  pass, with the model check on Forge 47's client, which now leaves out 26 hooks instead of 27. Forge 61 to 66 and
  NeoForge leave out and repair exactly the hooks they did on `b2ae04e`; NeoForge's informational client runs vary in
  checks that vary between runs on their own (the advanced corpus client on 1.21.11, the Sodium clients on 26.1.2).

## 2026-10-27: Fabric's screen mouse and key events on the Forge 47 client

- **LAMBDA-7** (Forge 47): Forge's patch made the lambdas a screen's clicks and releases run in take `this`, where
  Mixin 0.8.5 refuses Fabric API's static handlers, and reordered the key lambda's captured values around four `int`s,
  so pre-flight left out `fabric-screen-api-v1`'s eight hooks there and `ScreenMouseEvents` and `ScreenKeyboardEvents`
  never ran. Pre-flight now bridges them: a bridge that takes `this` calls a static handler where the running Mixin
  refuses it, and values of one type are placed by how vanilla's lambda and Forge's use each.
- The Forge 47 test mod sends a click and a key press, and their releases, through the game's own handlers once a screen
  ticks; its listeners refuse them, and with Fabric API all four events must be asked.
- With Fabric API, no hook of `fabric-screen-api-v1` is left out on the Forge 47 client any more (`COMPATIBILITY.md`).
- Verification: build-forge-legacy run 40501046056, build-forge run 40501049571 and build run 40501052876 on `b2ae04e`
  pass, with the screen check on Forge 47's client, which now leaves out 27 hooks instead of 35. Forge 61 to 66 and
  NeoForge leave out and repair exactly the hooks they did on `1c6acbe`.

## 2026-10-27: Hooks into the lambdas of Forge 47's patched classes

- **LAMBDA-6** (Forge 47): Forge's patched classes are compiled from its sources, so their lambdas carry javac's names
  where Fabric mods name vanilla's by their SRG names, and pre-flight left such hooks out. It now finds the lambda
  Forge's class creates in vanilla's place, through vanilla's SRG class. With Fabric API, an entity waking from a block
  `ALLOW_BED` admits now gets the occupation event, a loot table's `fabric:load_conditions` are checked, and the screen
  tick events and data generation's tag hooks apply: the server leaves out 17 hooks instead of 21.
- **REMAP-3** (Forge 47): a refmap's keys kept the intermediary names translation rewrote in the annotations, so
  selectors carrying the mod's names in their descriptor resolved to nothing (Fabric API's mouse and key hooks).
- The first form of LAMBDA-6 with REMAP-3 stopped the Forge 47 client with Fabric API as it started (run
  40486499715): the mouse hooks resolved to Forge's lambdas of vanilla's SRG names, which take `this`, and Mixin 0.8.5
  refused their static handlers. Pre-flight now checks a handler's static modifier as the running Mixin does and leaves
  out a hook it would refuse; Mixin 0.8.6 on, and Fabric's, take a static `@Inject` handler on a method that takes
  `this` (Fabric API's furnace hook on Forge 66).
- The Forge 47 test mod checks that a loot table whose conditions fail doesn't load, and that the hay block is
  unoccupied once the armor stand wakes.
- **LAMBDA-7**, open: on the Forge 47 client, Fabric's screen mouse and key events stay left out, as Forge's patch made
  the mouse lambdas take `this` and reordered the key lambda's captured values.
- Verification: build-forge-legacy run 40493629134, build-forge run 40493632747 and build run 40493637403 on `1c6acbe`
  pass, with both new checks on Forge 47 with Fabric API, the Forge 47 client with Fabric API passing, and Forge 61
  to 66 and NeoForge leaving out the hooks they did. Locally the Forge 47, 61 and 66 servers with Fabric API matched
  the runs before but for the hooks LAMBDA-6 applies.

## 2026-10-27: Fabric's block break and sleep events on every Forge version

- **BREAK-1** (Forge 47, 61 to 66): Forge's `destroyBlock` leaves the calls upstream's block break hooks look for to a
  private `removeBlock`, so `PlayerBlockBreakEvents` never ran with Fabric API: a Fabric mod refusing a break saw
  nothing and the block broke. The in-game mod now fires the events at the same points of Forge's method, and the plan
  skips upstream's two hooks.
- **SLEEP-1** (Forge 47, 61 to 66): a block a Fabric mod admits as a bed (`EntitySleepEvents.ALLOW_BED`) became a red
  bed as an entity lay down on it: upstream's hook stands a red bed in for the block, and Forge sets the occupation on
  that stand-in. The in-game mod now sets the occupation of the block that is there and runs Fabric's occupation and
  sleeping direction events where Forge decides them.
- The test mods' fake player breaks two blocks, one refused, and an armor stand sleeps on a hay block their listeners
  admit, with Fabric API, on every Forge version. Local servers showed both defects first on Forge 61 and Forge 47.
- The test mods' checks at the first server tick build next to the world's spawn (`14a8a38`), whose chunks are
  generated before that tick, instead of at fixed coordinates: on a Forge 64 client with Fabric API whose spawn lay 500
  blocks out, generating the chunk the fluid check built in held the integrated server up for 6 s, and the networking
  round trip missed the end of the run (run 40477583258).
- **LAMBDA-6**, open: on Forge 47, hooks into lambdas of the classes Forge patched are left out, as those lambdas carry
  other names than vanilla's SRG ones (five of Fabric API's, among them its hooks into waking up from a bed).
- Verification: build-forge run 40480632085 and build-forge-legacy run 40480636318 on `14a8a38` pass, with both checks
  on every version, no check failing in any run, and every module's status the one `COMPATIBILITY.md` lists. The first
  forms of the hooks failed CI (runs 40471745403 and 40474864505): MixinExtras sugar, which Forge can't serve without
  Fabric API, and a selector Forge 66's `startSleeping` didn't match.

## 2026-10-27: Fabric's block dust tint event on the Forge 61 client

- **PART-2** (Forge 61): Forge decides whether a block's breaking particles are tinted through its block extensions'
  `areBreakingParticlesTinted`, where upstream's block dust tint hook looks for vanilla's grass check, so pre-flight
  left the hook out and `ParticleRenderEvents.ALLOW_BLOCK_DUST_TINT` never ran. The plan now leaves that hook out, and
  the in-game mod asks the event where Forge decides the tint, as Forge 47's module does. Forge 64 to 66 keep vanilla's
  check, where upstream's hook applies.
- The Forge 61 test mod registers a tint listener, and its client makes a stone particle as it joins: with Fabric API
  the listener must be asked.
- Verification: build-forge run 40465983140 on `40b2277` passes the check on Forge 61's client with Fabric API, with no
  check failing in any of the four versions' runs, and every module's status on Forge 61 to 66 is the one
  `COMPATIBILITY.md` lists. The NeoForge build, which compiles the same stand-ins, passes in build run 40465987692.

## 2026-10-27: Fabric's particles on the Forge 47 client

- **PART-1** (Forge 47): Forge keeps the particle engine's factories by the type's id, where upstream's accessor reads
  them by raw id, so every client with the Fabric API jar turned `fabric-particles-v1` off. Fabricated now ships the
  module on Forge 47: upstream's API in Mojang's names, with Fabric's factories and their sprite sets registered through
  the engine's own methods once vanilla's are in. Forge 47 also replaced the grass check that upstream's block dust tint
  hook looks for with its own tint check, so the hook wraps Forge's.
- The Forge 47 test mod registers a particle type and a factory that takes a sprite provider. Both client runs check
  that the engine finds the factory and that the provider holds the sprite its `particles/sparkle.json` lists.
- With the Fabric API jar, no module is disabled on Forge 47's client any more (`COMPATIBILITY.md`). Forge 61 makes the
  same change to the tint check, where pre-flight leaves upstream's hook out: PART-2, open.
- Verification: build-forge-legacy run 40463821244 on `9f36f23` passes all 94 checks, the particle check in both client
  runs, and the factory was registered before the particle engine existed. Its pre-flight findings and error digest
  match the run before but for the particles module. The first run, 40463271569 on `f2c2029`, stopped compiling: Java
  17's javac rejected upstream's anonymous particle type class, which `9f36f23` names.

## 2026-10-27: Fabric networking checked on every Forge version

- Fabricated passes `fabric-networking-api-v1` through on Forge, and nothing checked that a Fabric mod's packets get
  through Forge's network stack. With Fabric API, the test mods now register a payload (Forge 61 to 66, in that
  version's payload type registry) or a channel (Forge 47, in 1.20.1's buffers). The client sends a ping as it joins
  the integrated server, the server answers with the value plus one, and the client logs the answer.
- It works on all five without a change: Forge 47 needs no `SimpleChannel` port for Fabric's networking, so the
  roadmap's Forge 47 goal is down to storages on its capabilities.
- Verification: build-forge run 40459230700 and build-forge-legacy run 40459233646 on `27c44e6` pass the round trip on
  all five Forge versions, with every gated check passing.

## 2026-10-27: Fabric mods' commands on every Forge version, and hooks into constructors on Forge 47

- **CTOR-4** (Forge 47): SpongePowered's Mixin 0.8.5 takes an `@Inject` into a constructor only at a return, so
  pre-flight left out Fabric API's hook into `Commands`' constructor, which fires `CommandRegistrationCallback`: no
  Fabric mod's command was registered on Forge 47. Model loading's hook into `ModelBakery`'s constructor disabled
  `fabric-model-loading-api-v1`, and `fabric-models-v0` with it. Where the running Mixin takes only returns, such a
  hook at a plain call now becomes a MixinExtras `@WrapOperation` of that call, which runs the handler with the
  constructor's parameters just before the call (or just after it, for `shift = AFTER`).
- Fabric commands are now checked on all five Forge versions: with Fabric API, the test mods register a command
  through the event, and the server and client runs check that the server's dispatcher has it. On Forge 61 to 66 the
  hook applies at the point pre-flight marks unsafe (CTOR-2). On Forge 47 the test mod also hooks `Commands`'
  constructor itself, with and without Fabric API.
- **REG-6** (Forge 47): Fabric API moves vanilla's check of the built-in registries to the server's or client's start,
  where it also saw Forge's own registries, and every run with Fabric API logged two "Registry 'forge:…' was empty
  after loading" errors. The check now passes over empty registries Forge manages, and both smoke scripts check that
  none is reported.
- `COMPATIBILITY.md`: on Forge 47, `fabric-command-api-v2` loads whole, model loading loads with one baking hook left
  out, and `fabric-models-v0` loads. Only particles is still off on the client.
- Verification:
  - Build-forge-legacy run 40455097129 on `2e6de46`: all 91 checks pass, the CTOR-4 and command checks among them.
    The client with the Fabric API jar reaches a world with model loading, and Forge's loading warnings drop from
    three to one.
  - Run 40453946866 on `ed94021` shows no empty-registry error, and its error digest otherwise matches the run before.
  - Build-forge run 40455404563 on `aac8e1e` passes the command check on Forge 61 to 66, server and client, with every
    earlier check passing.
  - `MixinPreflightTest` runs the generated wrapper against stand-ins for the callback info and `Operation`, and core's
    whole suite passes (310 tests).

## 2026-10-27: Fabric's rendering modules on Forge clients with the Fabric API jar

- **COLOR-1** (Forge 61 and 47): pre-flight disabled `fabric-rendering-v1` on every client with the Fabric API jar, and
  the modules needing it (the renderer API, Indigo and model loading on Forge 61; the deprecated rendering and renderer
  registry modules on Forge 47). Forge keeps colour providers in a map by registry holder under the name of vanilla's
  list by id, which upstream's colour provider lookup shadows. As on NeoForge 1.21.11, the plans leave that lookup out
  and the in-game mods add one reading Forge's map (block colours on Forge 61, block and item colours on Forge 47). The
  test mods check that Fabric's registry finds grass's provider and none for stone.
- With the module loading, the clients met four defects, each fixed in turn:
  - **LOCAL-4** (Forge 61): Indigo's `@Local(ordinal = 0) Map` named a map Forge's patch adds before vanilla's, and the
    first chunk section crashed. An `@Local` by type and ordinal now names vanilla's local of that ordinal.
  - **CTOR-3** (Forge 47): a `@ModifyArg` with an instance handler landed before a `this(...)` call Forge's patch added,
    which Mixin refuses at launch. Pre-flight reports such `@ModifyArg`, `@ModifyArgs` and `@Redirect` points.
  - **PRE-16** (Forge 47): pre-flight took a `@ModifyVariable`'s `STORE` point as present wherever the method stored any
    local. Where the annotation names the local's slot, the point now picks that slot's loads or stores only.
  - **SHADER-1** (Forge 47): Forge 47 resolves the namespaces of shader programs, their stages and imports itself, and
    upstream's rewrite of a stage's name added the namespace again. Forge 47's plan leaves both shader mixins out.
- **DATAGEN-2** (Forge 61 to 66): the data generation module's client mixin wraps a map lookup in a lambda Forge's build
  lacks or makes without it, and pre-flight disabled the module on every client with Fabric API. The plans leave out
  that one handler; its hooks act only in data generation.
- `COMPATIBILITY.md`'s Forge table is now the more limited of the server and client runs with Fabric API on the current
  head, so a module that loads on the server but loses hooks or is turned off on the client shows it. Every module loads
  on Forge 61 to 66; on Forge 47 the client turns off model loading (a constructor hook Mixin 0.8.5 can't take),
  `fabric-models-v0` with it, and particles (an accessor to a map whose type Forge changed).
- Verification: the colour check passes on Forge 61 (runs 40440936469 and 40449926126) and Forge 47 (40448563135), and
  in 40449926126 (`8d652ce`) and 40448563135 (`6254b9d`) every server and client check passes on all five Forge
  versions, the client with the Fabric API jar reaching a world on each. LOCAL-4 is verified in 40442885891, CTOR-3 in
  40442888840 and PRE-16 in 40445904919, each getting the Forge client past the defect; NeoForge's runs on the core
  changes' heads (40442891137 and 40445910558) pass as before. Core's whole suite passes (309 tests).

## 2026-10-27: Forge clients with the official Fabric API jar

- Both Forge workflows start the client a second time, with the official Fabric API jar the server run downloads. The
  run is informational. Its first runs found three defects, each stopping a Forge client with Fabric API before or as
  it reached its world:
  - **FLUID-3** (Forge 61): Fabric's fluid overlay hook matched nothing in Forge's patched fluid renderer, which Mixin
    treats as a critical failure at the first resource reload. Forge 61's plan leaves it out.
  - **NET-8** (Forge 64 to 66): Fabric's networking codec for `minecraft:register` was handed Forge's channel list and
    the join failed. The in-game mod writes Forge's own payloads with Forge's encoder.
  - **SUPER-1** (Forge 64 to 66): SpongePowered's Mixin, which Forge runs, rebinds a mixin's call to an interface's
    default method to the target class when the mixin's superclass isn't the target's, and Fabric's renderer mixin into
    a record crashed drawing the first block. Core gives such a mixin its target's superclass where SpongePowered's
    Mixin runs. Fabric's Mixin, which NeoForge runs, fixed the rebinding in 0.15.0.
- **LOG-1**: the in-game mod's loot mixin config asks for a `minVersion`, so Mixin no longer logs an error for it.
- The client-only modules' cells in `COMPATIBILITY.md`'s Forge table come from the new run.
- Verification: in runs 40433805134 and 40433807263 on `cd3e633`, the client with the Fabric API jar reaches a world and
  passes every check on all five Forge versions (on Forge 61 to 66 it crashed or never joined in run 40427976979), and
  every gated server and client check passes as before. `DetachedSupersTest` and core's whole suite pass (306 tests).

## 2026-10-27: Fabric mods' client entrypoints on Forge, with a client run in CI

- Fabric mods' client entrypoints run on Forge 61 to 66 and on Forge 47: in Forge's registry events, right after the
  main entrypoints, with the registries still open, as Fabric runs them after the main ones. Fabric Loader's game
  instance is the `Minecraft` instance by then, since Forge starts loading mods inside its constructor.
- Both Forge branches start a client in CI, a gate on all five versions (`smoke-client.sh`): HeadlessMC starts the Forge
  client headlessly with the test mod, mc-runtime-test's Forge build joins a singleplayer world and quits, and the run
  checks the client entrypoint, its order after the main one, the game instance, and the server runs' registry,
  CORPUS-31 and CORPUS-32 checks. The step prints a digest of the game log's errors and warnings.
- **REG-5** (`FINDINGS.md`): the first client runs found that CORPUS-32's late freeze crashed every Forge 61 to 66
  client with a Fabric mod while mods finished loading ("Registry is already frozen"), on `forge` since #166. The late
  freeze now opens the registries first, as Forge does before its own registry work.
- Verification: on `0c18ee3`, build-forge run 40423879536 and build-forge-legacy run 40423882886 pass every server and
  client check on all five versions; before the fix, every Forge 61 to 66 client crashed (run 40421970060). On
  `888a88a` (runs 40425756894 and 40425759555, green) the clients' digests hold no error from Fabricated: Forge's DNS
  hook, the offline account, the dummy assets' missing sounds, the test mod's fluid block without models, and Mixin's
  notice that the in-game mod's `fabricated-loot.mixins.json` gives no `minVersion`.

## 2026-10-26: the built-in registries' freeze after the main entrypoints, on every platform

- **CORPUS-32** (`FINDINGS.md`): past CORPUS-31, the advanced 26.3 corpus stopped at BetterNether's and BetterEnd's main
  entrypoints: Wover makes its item definitions in a mixin into `BuiltInRegistries.freeze`, which Fabric API runs after the
  initializers, and NeoForge and Forge run during the bootstrap, so subscribing to them threw. Now the bootstrap freezes the
  registries without running `freeze`, and `freeze` runs at the platform's first freeze after the main entrypoints, on
  NeoForge and on both Forge ports.
- Verification: the test mods log when their mixin into `freeze` runs. Before the fix it ran before the main initializers on
  every gated run but Forge 47's with Fabric API (manual runs 40412219630, 40412223343 and 40412227160); after it, after
  them on every one (runs 40412785689, 40413572254 and 40413576589). The advanced 26.3 corpus's server starts and its client
  reaches a world. The test mods now build their bootstrap content as the registries' contents are created, so the
  CORPUS-31 check no longer depends on where the freeze runs, and the step that printed the game's classes for this is gone.

## 2026-10-26: content built before the main entrypoints, on every platform

- **CORPUS-31** (`FINDINGS.md`): since the advanced corpus picked up BetterX's 26.302.0 builds, its 26.3 server and
  client stopped at the game's bootstrap, at an entity type BetterNether builds before its main entrypoint registers it.
  Fabric API leaves the registries open until the initializers have run; NeoForge and Forge freeze them during the
  bootstrap, before any mod is constructed, and check the content waiting for its registration. HOLD-1 kept that
  content for one later freeze on NeoForge clients only. Now the main entrypoints count as still to run from the
  game's start on NeoForge, and the Forge ports get the same through two mixins, one of them on Forge's own registry
  wrapper, whose `freeze` replaces vanilla's.
- Verification: a reproduction in every test mod, content built as the bootstrap freezes the registries and registered
  by the main initializer, stopped every gated run on all three platforms before the fix (manual runs 40396396049,
  40397083895 and 40397088976). The smoke scripts now check that content is registered; with Fabric API on Forge, whose
  registry sync moves the bootstrap's freeze, the run accepts that no freeze came before the main initializer.

## 2026-10-26: Fabric mods that depend on each other

- **ORDER-1** (`FINDINGS.md`), reported on Forge 47 ("Mod Sorting failed", "Detected Cycles"): every translated mod's
  descriptor ordered it after each Fabric mod it depends on, so two mods depending on each other, which Fabric allows,
  made a cycle every platform's sorter refuses, and the game stopped. Fabricated now leaves out one ordering of each
  cycle, found by a depth-first walk over the Fabric mods' orderings, and the report names it under *Load order*.
- Verification: `LoadOrderingsTest` and `PipelineTest`'s new case pass with core's whole suite (321 tests); the new
  Pipeline case failed before the fix, its descriptors holding both cycles. Each platform's server smoke loads two Fabric
  mods that depend on each other and must start.

## 2026-10-26: Forge's server runs as gates

- Both server runs on every Forge version are gates now, the one with Fabric API included, as v0.5.0's goals set once
  their checks held: after CI-1 and PLAT-4, every check passed in both runs on all five versions (manual runs
  40385962374 and 40385967190), and the only lines not seen were checks that apply elsewhere. Those now run only where
  they apply: the default attributes check with Fabric API on 26.x, the advancement check with Fabric API on 26.2 and
  26.3. A check that applies and fails fails the run, as a server that doesn't start does. The lines read from Forge's
  debug log (its mod locator, its language provider, MixinExtras on Forge 61 to 66) stay reported only, as Forge words
  its debug output as it likes.
- The Forge READMEs, the roadmap's parity table and `COMPATIBILITY.md` describe the runs as gates.

## 2026-10-26: the project rethought, a parity table, Forge's own private fields

- **The roadmap looks forward only.** Its findings log had grown to four fifths of its 240,000 characters: the fixed
  findings move, unchanged, to [`FINDINGS.md`](FINDINGS.md), and a finding moves there in the change that fixes it;
  the open ones stay. Its long accounts of the Forge ports move, unchanged, to `PORTING.md` §7 ("Where it stands"),
  and stale "this pass" markers name their milestone. The roadmap opens with *How the project fits together* (one
  engine, three platforms, one tree, and five rules that keep the work on track) and a parity table: each capability
  on NeoForge, Forge 61 to 66 and Forge 47.
- **`COMPATIBILITY.md` covers the Forge builds:** each Fabric API module's status on Forge 61, 64, 65, 66 and 47, taken
  from the Fabric API runs' reports on #157 and #158, and the bridges the in-game mod adds there.
- **Branches:** a release branch takes only merges from `claude/dev` and `branch-readme.yml`'s commits, and is never
  merged back (`claude.md`): merging one back would bring its `.github/README.md`, and #157's first head showed what a
  release branch merged back while it moves on does (two merge bases, a conflict, no CI).
- **CI-1** (`FINDINGS.md`): three of the Forge smoke scripts' informational checks read a line in `debug.log` as NOT SEEN
  when `grep -q` ended their pipeline under pipefail, which is why they changed between runs of the same code.
- **PLAT-4** (`FINDINGS.md`): on Forge, Fabricated widened fields Forge's own coremod needs private, as it knew only
  NeoForge's list. Reproduced first, with the Forge test mods' access wideners opening `BucketItem`'s fluid: Forge 61
  and 66 failed to load `BucketItem` and the servers exited; Forge 47 skipped its redirect. Each platform's descriptor
  now holds its list (NeoForge's, Forge 61 to 66's, Forge 47's in SRG's names), and the converter's warnings name the
  platform's loader.
- Verification: core's tests pass locally (the converter's new case among them). On `6db114a` (manual runs 40385962374
  and 40385967190) both Forge servers start on all five versions, the field stays private with no transformer error,
  and no check fails: 46 to 48 checks on Forge 61 to 66, whose only lines not seen are the checks that apply to other
  versions, and 56 on Forge 47, every one of them in both runs (CI-1 brought back the language provider's).

## 2026-10-26: one working branch, one folder per platform

- The owner's decision: `claude/dev` is the only working branch and holds every platform; it is merged into `main`,
  `forge` and `forge-legacy` alike, so the three hold the same tree and differ in the CI that builds them and their
  README. `claude/dev` took both Forge branches in by merge. Both had added their discovery services as
  `loader/forge`: the `forge` branch's stay there, `forge-legacy`'s (Forge 47's) are in `loader/forge-legacy`.
- One folder per platform and Minecraft version: `mc/neoforge/<version>`, `mc/forge/<version>` and
  `mc/forge-legacy/1.20.1`, the projects `:mc:<platform>-<version>`, with each platform's shared sources beside them
  (`mc/neoforge/common*`, `mc/forge/common*`) and the test sources every platform uses in `mc/shared` (the broken test
  mods, the stand-ins for other mods' APIs). The platform is the folder a version is in, so the `platform` and
  `loader_dir` properties are gone, and `legacyforge` is `forge-legacy` everywhere but ModDevGradle's plugin id. CI's
  scripts are in `ci/<platform>`.
- `settings.gradle` configures the platforms `-Pfabricated.platforms` names (`neoforge` by default, a list, or `all`),
  so a build applies one platform's plugin. Each branch's workflow builds its platform and skips a change to other
  platforms' folders alone. The release workflow builds all nine jars from one commit.
- `forge` and `forge-legacy` show their own README: `docs/readme/<branch>.md`, which `branch-readme.yml` copies to the
  branch's `.github/README.md` (GitHub shows it before the root README, which stays `main`'s). The root README lists
  the three branches. `CONTRIBUTING.md`, `claude.md` and `PORTING.md` §1 and §5 describe the new model.
- Verification: `settings.gradle` lists `:mc:neoforge-1.21.11` to `:mc:neoforge-26.3` by default and
  `:mc:forge-legacy-1.20.1` with `-Pfabricated.platforms=forge-legacy`, refuses an unknown platform, and with `all`
  reaches `:mc:forge-1.21.11`, whose ForgeGradle setup needs a download the cloud sandbox blocks. Compiling and running
  each platform is left to its branch's CI on the pull requests: #156, #157 and #158, all from `8359033`, merged with
  each branch's CI green. NeoForge's matrix passed on all four versions, with the 26.3 corpus runs' error digest as on
  #153. Forge 61, 64, 65 and 66 started both servers with 42 or 43 checks passing and none failing, fluid types OK in
  both runs, as on #154. Forge 47 passed 27 checks, then 26 and the language provider line, as on #155.
  `branch-readme.yml` then wrote each Forge branch's `.github/README.md`.

## 2026-10-26: development of 0.5.0

- `fabricated_version` is 0.5.0 on all three branches, once v0.4.0-alpha's draft release held the jars the release
  workflow built from `main`, `forge` and `forge-legacy` as they stood after #153, #154 and #155. The README's status
  line and `ARCHITECTURE.md`'s version follow.

## Released: v0.4.0-alpha

The entries from here down are in v0.4.0-alpha (its notes: [`releases/v0.4.0-alpha.md`](releases/v0.4.0-alpha.md)).

## 2026-10-26: a release workflow, and v0.4.0-alpha's notes

- `.github/workflows/release.yml` cuts a release by hand: it pins `main`, `forge` and `forge-legacy` (or given commits)
  when it starts and builds the nine jars each branch's CI builds (NeoForge's four from `main`, Forge 61, 64, 65 and 66
  from `forge`, Forge 47 from `forge-legacy`), from an empty Gradle cache. It checks that each commit builds the tag's
  version and that exactly the nine jars came out, then writes their SHA-256 checksums and appends the commits and
  checksums to the notes. Mode `build`, the default, stops there, for review; `draft` and `publish` create the release,
  and GitHub creates the tag at `main`'s pinned commit when it is published. Only `main`'s copy creates a release, and
  never over an existing tag. The previous releases' jars were uploaded by hand. The steps are in `CONTRIBUTING.md`.
- `docs/releases/v0.4.0-alpha.md`: the notes for everything since v0.3.0-alpha, from this file and the roadmap.
- Verification: the workflow parses, each of its scripts passes `bash -n`, and the notes step ran locally on placeholder
  jars. Its first run in `build` mode is recorded in the next entry.

## 2026-10-26: Intermediary to SRG names for Forge on 1.20.1, shared class transforms

- `MappingComposer.composeSrg` builds the table for Forge 47 (`forge-legacy`, L3), whose game has Mojang's class
  names and SRG member names: members from MCPConfig's obfuscated → SRG mappings in TSRG v2 (`joined.tsrg`, which
  Forge's installer keeps as `mcp_config-<version>-mappings.txt`), classes from Mojang's mappings; a class Mojang's
  file doesn't name keeps its intermediary name, as on a 1.21.11 server. Checked on 1.20.1's Intermediary and
  MCPConfig's `joined.tsrg`: all 68,666 Intermediary members map (the few names Intermediary gives two fields, and
  record components, through the owner and descriptor). Unit tests for descriptors, a shared field name without
  them, a server's file and malformed input.
- Fabric's class transforms (environment stripping, injected interfaces, default bridges) move from NeoForge's class
  processors into `FabricClassTransforms` in `loader/common`, which the processors call, so the forge branch's
  transformation service applies the same code (F3 step 4). No change in behaviour.
- The report names the platform's loader (`PlatformDescriptor.loaderName()`): on Forge its environment line said
  "NeoForge: 61.2.4" and, without mappings, it told players to reinstall NeoForge (the forge branch's server smoke).
  Its other messages and pre-flight's name it too (PLAT-3): about sixty reasons, suggestions and notes said NeoForge
  whatever the platform. They read as before on NeoForge; those about NeoForge itself or its data (the compatibility
  plan's reasons, a NeoForge build's sections that translation leaves out, NeoForge's extensible enums) keep its
  name. Tests: a report through Forge's descriptor, a missing target class with the loader named Forge (272 core tests).
- owo-lib's roadmap row (CORPUS-20) was stale: the corpus shows it loaded on every version since LEAVE-3 and LIB-1b,
  with the mixins NeoForge's code can't take left out.
- A Fabric jar's NeoForge-build global loot modifiers are turned off (CORPUS-23): Artifacts' failed to decode on every
  NeoForge version, 72 to 144 errors a 26.1.2 run, though Fabric reads none. Each file gets a `neoforge:never` condition,
  which NeoForge skips on 1.21.11 to 26.3, and 1.21.11's list names none of them; a mod depending on Porting Lib, which
  reads the same folder on Fabric, keeps its own. Recorded, not changed: vanilla's pack metadata errors for two 1.21.11
  mods' packs, which NeoForge loads anyway (CORPUS-26). Test: 273 core tests.
- `fabric-biome-api-v1` is native on 1.21.11, 26.1.2 and 26.2 too (BIOME-1, as on 26.3): upstream's API and biome
  source mixins, with the modifications applied by a NeoForge biome modifier on NeoForge's builders. Upstream's module
  replaces biome fields NeoForge doesn't read, and its weather changes read the climate field NeoForge's coremod keeps
  private, which fails when it runs (Fabricated's class tweaker conversion logs it on every run with Fabric API; no
  corpus mod changes the weather). NeoForge's biome info there doesn't hold environment attributes: they are replaced
  on the biome, as upstream does, and the biome is then sent to clients. The test mod checks a spawn, a temperature and
  (before 26.3) a sky colour on every version. Imported with the repository's script; its re-import also showed NET-7's
  edit to the imported `PacketContext` would be lost, so that edit now lives in each version's overrides.
- Pre-flight checks an injector's `allow` as well as its `require` (ALLOW-1): Mixin stops the game when an injector
  applies more often than it allows, whatever the config's `required`. Found by the Forge branches' runs with the official
  Fabric API jar: `fabric-item-api-v1`'s furnace hook allows one injection and the patched furnace of Forge 47 and 61
  makes the call twice. Such an injector is now left out (or its mod disabled) with the reason. A method several
  selectors name counts once, as in Mixin (LambDynamicLights' lightmap hook on 1.21.11). Test: 274 core tests.
- A mixin config declaring a compatibility level the running Mixin doesn't know declares the last one it knows
  (LEVEL-1). Found by forge's run with the official Fabric API jar: Fabric API for 26.x declares JAVA_25, Forge 64 to
  66 run Mixin 0.8.7, whose levels end at JAVA_21, and Mixin stopped the server reading the config. Mixin only logs a
  mixin class compiled for a newer Java. NeoForge's Mixin is not affected. Test: 276 core tests.
- On Forge 47, pre-flight leaves out the injectors of interface mixins (INTERFACE-1). Mixin 0.8.5, which Forge 47
  runs, applies none there and drops such a mixin whole with an error line, which happened to four Fabric API 0.92
  mixins while the report said the modules loaded in full. The rest of such a mixin now applies, and the report names
  what doesn't. Mixin from 0.8.6, on NeoForge and Forge 61 to 66, is not affected. Test: 277 core tests.
- On Forge, an `@Inject` into a constructor follows SpongePowered's Mixin (CTOR-2): it takes such a hook only at a
  return or, from 0.8.6, at a point marked `unsafe`, where Fabric's takes any point after `super()`. A point after the
  constructor's `super()` call is marked `unsafe` on Forge 61 to 66, so fabric-command-api-v2's hook into `Commands`
  applies instead of hanging Forge 61's server; on Forge 47 such an injector is left out. Test: 279 core tests.
- On Forge 47, the methods Intermediary leaves under their official names take SRG's names too (PLAIN-1): 230 on
  1.20.1, among them the functional interfaces' `open`, `createMenu`, `accept` and `codec`. Calls to them, overrides of
  them and lambdas implementing them kept their official names, and Fabric API's resource pack lambda stopped the server
  (AbstractMethodError). A descriptor without Minecraft classes is matched by its owner only, so a mod's `Runnable.run`
  keeps its name. Test: 278 core tests.
- FINAL-2 is verified on Forge 47 (forge-legacy #125): no access transformer error, the server reaches "Done" and all
  38 Fabric API modules' main entrypoints run, the recipe API's included. The Forge branches' transformation services
  target every class the shared class transforms change (`classesBeforeMixin`; forge #128, forge-legacy #125). The
  26.x corpus's remaining errors were traced to the mods themselves: FrozenLib's "Unable to read config entry" on a
  fresh config directory (CORPUS-27) and Wilder Wild 26.3's reinforced deepslate blockstate without its mixin
  (CORPUS-28). Forge 47's biome coremod failing with Fabric API installed is recorded for L4 in the roadmap.
- No Fabric API module disabled on either Forge branch any more. `fabric-dimensions-v1` loads on Forge 61 to 66
  without its DataFixerUpper mixins (forge #140), and is native on Forge 47 (forge-legacy #141): a Fabric teleport goes
  through Forge's teleporter without the End's platform or credits, and Forge's own lenient codec stands in for
  upstream's codec hook; with Fabric API, no module of 0.92.12 is disabled on Forge 47 any more. On Forge 64 to 66, `fabric-object-builder-api-v1` and, with it,
  `fabric-data-attachment-api-v1` load (forge #142): Forge's attribute builder keeps its entries in a map of its own,
  so upstream's accessor is left out, and the in-game mod gives the attribute copy Forge's constructor and runs
  `FabricDefaultAttributeRegistry.MODIFY` in Forge's attribute modification event (upstream's hook fired at bootstrap
  on Forge, before any listener existed); a cow's armor set through MODIFY is what the game reads. Content registries
  (Forge 64 to 66) and data generation (Forge 61 to 66) load without the hooks Forge's code can't take (forge #144):
  with the official Fabric API jar, no module is disabled on any Forge version Fabricated targets.
- Native loot modules on both Forge branches. On Forge 61 to 66, `fabric-loot-api-v3` and `fabric-api-base` (forge
  #137, a port of `main`'s): Fabric's loot table events run from Forge's loot table event, and from a hook into the
  registry decode on Forge 66, whose loot skip is gone; the in-game mod's mixins use no MixinExtras sugar, after its
  first run showed Forge's MixinExtras failing `@Local` without Fabric API. On Forge 47, `fabric-loot-api-v2`,
  `fabric-loot-tables-v1` and `fabric-api-base` (forge-legacy #138), which were disabled as Forge 47's loot pools are a
  list. Tech Reborn's 26.1.2 recipes of type `reborncore:padded`, which its code doesn't register, are recorded as the
  mod's own (CORPUS-29).
- SKIP-1 is verified: main's tag removal check passes on all four versions with Fabric API (#133), Forge 47's Fabric
  API run reads `fabric:remove` (forge-legacy #132, whose in-game mod is now reobfuscated to SRG's names and has mixins
  of its own), and Fabric API's tag module loads on Forge 61 to 66 with both removals applied (forge #134, the forge
  branch's first in-game mixin). On Forge 47, `fabric-biome-api-v1` is native on Forge's biome modifiers (forge-legacy
  #135, a port of BIOME-1): Fabric's biome changes reach the biome Forge reads, and Forge's field-to-method coremod,
  which failed while Fabric API was installed, applies again.
- A mixin member left out by name takes the class's stores to its field with it (SKIP-1). Left in, Mixin pointed them
  at the target's field of that name: fabric-tag-api-v1's `TagFileMixin` initialises its own `remove` list, and with
  the field left out the empty list was written over the platform's `remove` after the record's constructor set it, so
  with Fabric API's tag module passed through neither `fabric:remove` nor NeoForge's (or Forge's) `remove` took
  anything out of a tag. Found by forge-legacy's Fabric API run on #132. In a constructor the initialiser's whole
  statement goes, as Mixin refuses an initialiser that doesn't end in its field's store; elsewhere the store becomes
  pops of its operands. The test mod checks both removals on every version. Test: 288 core tests.
- FINAL-1's `final` is removed at class load instead of by an access transformer line (FINAL-2): Forge 47 makes
  `Ingredient.toNetwork` final with its own access transformer, and the engine refused the mod's `-f` next to Forge's
  `+f`, so Forge 47's Fabric API server exited at start on forge-legacy's run on #125. The translation's metadata lists
  the methods (schema 39); `FabricClassTransforms` clears the flag after the platform's access transformers have run.
  Test: 286 core tests.
- Branches (`PORTING.md` §4.1 and §7): with the official Fabric API jar passed through, the server starts on Forge 61,
  64, 65 and 66 (`forge`, #122; Forge 66's plan leaves out the loot and advancement API's loading hooks, which cast
  the `Optional` Forge 66 decodes) and on Forge 47 (`forge-legacy`, #123; its plan leaves out registry sync's
  `SaveLoadingMixin`, and the Fabric mods' dynamic registries join Forge's list of data pack registries).
- A Fabric mod's class overriding a game method the platform declares final and vanilla doesn't loads (FINAL-1): Forge
  47 makes `Ingredient.toNetwork` final, which Fabric API's recipe API overrides in `CustomIngredientImpl`, and its
  entrypoint failed with IncompatibleClassChangeError on forge-legacy's run on #123. The mod's access transformer
  removes that `final`, with vanilla's code telling which methods the platform made final. Test: 286 core tests.
- A hook into a lambda named by vanilla's number takes the lambda NeoForge's build creates in its place (LAMBDA-5):
  NeoForge's `Blocks` patch makes the powered rail's constructor reference a lambda, so each later lambda of `Blocks`
  is numbered one more, and Wilder Wild's penguin spawn hooks into the ice blocks' spawn predicates were left out on
  every version (lambdas of other parameters had their names); a lambda of the same parameters would have taken the
  hook without a word. With vanilla's code, the lambdas a method creates are aligned with vanilla's by their shape and
  code. Test: 285 core tests.
- On Forge 61 to 66, a `@ModifyVariable` taking an argument by its name with `argsOnly` takes its slot instead (ARGS-1):
  SpongePowered's Mixin names arguments `arg` and their slot there, so Fabric API's resource loader hook taking
  `enableProfiling` in `SimpleReloadInstance.create` failed and Forge 65's server timed out on #115; Fabric's Mixin
  takes argument names from 0.17.0. The slot comes from the game's or vanilla's local variable names, else from the
  only argument of the handler's type; otherwise pre-flight reports the injector. Test: 284 core tests.
- A `@Local(name = ...)` finds a local a recompiled build names otherwise (LOCAL-3): Fabric API's lifecycle hook takes
  `@Local(name = "level") ServerLevel` at `ServerLevel.close()` in `MinecraftServer.stopServer`, which Forge 64's build,
  recompiled from decompiled source, names `levelx`, the method declaring another `level` before it; MixinExtras found
  no such local in scope and Forge 64's server stopped on #115. Where exactly one local of the type is in scope at the
  injection point, its name is added to the `@Local`'s; otherwise pre-flight reports the name as out of scope there
  (it took the name as present when the method declared it anywhere). Test: 283 core tests.
- PLAIN-1 joins a method whose official name Intermediary renames elsewhere, where the descriptor differs: three
  unrelated `get(F)` methods Intermediary renames kept `IoSupplier.get()` (SRG's `m_247737_`) out of the table, and
  Fabric API's resource pack stopped Forge 47's server on #116 (NoSuchMethodError). 77 more methods on 1.20.1, mostly
  functional interfaces' (`BlockEntityType.BlockEntitySupplier.create`, `MenuType.MenuSupplier.create`,
  `EntityType.EntityFactory.create`), which lambdas in most content mods implement. Checked on Fabric API 0.92.12:
  17 of its references to such methods were left unmapped, none now. Test: 282 core tests.
- On Forge 47, a mixin's shadow of a value an anonymous class captures, or of its outer instance, finds it under
  javac's name (CAPTURE-3): SRG names those fields as any other (`f_143670_`), and Forge's build of a class it patches is
  recompiled, which names them `val$entity` and `this$0`. Vanilla's class, from Forge's installed game, tells such a
  shadow by its synthetic field. Fabric API's interaction events were disabled for it on #113. Test: 281 core tests.
- Pre-flight reads the field or method an `@Accessor` or `@Invoker` without a value names as Mixin's `AccessorName`
  does (ACC-2): a name all in upper case keeps its case. It read Fabric API registry sync's `setX_SIDE_LENGTH` as
  `x_SIDE_LENGTH`, missed the refmap's `X_SIDE_LENGTH` and disabled the module on Forge 47 (forge-legacy's run on
  #113). The same accessor in any mod was judged alike on NeoForge. Test: 280 core tests.
- PLAIN-1 covers refmaps and annotation strings too: a method reference with its owner and descriptor whose name
  Intermediary leaves takes SRG's name. Fabric API's transfer refmap names `DispenseItemBehavior.dispense` (SRG's
  `m_6115_`) as `DropperBlockMixin`'s `@At` target, which Forge 47's pre-flight left out on #113. Checked on Fabric API
  0.92.12's 57 refmaps with 1.20.1's Intermediary and `joined.tsrg`: that target is the only one. Test: 280 core tests.
- LEVEL-1 and INTERFACE-1 read the running Mixin's release without its build metadata: Forge reports
  `0.8.5+Jenkins-b310.git-…`, which the table of SpongePowered's releases didn't match, so forge-legacy's run on
  #113 still had Mixin drop the four interface mixins. Test: 277 core tests.
- Branches, recorded in `PORTING.md` §3 and §4.1: `forge` runs a translated Fabric mod on Forge 61 (1.21.11) too, and
  applies Fabric's class transforms through a ModLauncher transformation service (#87, #90: fourteen server checks on
  Forge 61 and 64 to 66); `forge-legacy` runs one on Forge 47.4.28, remapped to SRG names, its mixin applied (#89: ten
  checks), after three Forge 47 differences the smoke found (providers' `scanFile`, file infos, securejarhandler's
  primary path).
- Mods can add entrypoints to Fabric Loader's internal storage (LOADER-4). FrozenLib adds those its `frozenlib.json`
  files declare from its mixin plugin, and its Fabric build registers its events' listeners only from
  `FabricLoader.getEntrypoints`; on Fabricated the storage didn't exist, so Wilder Wild's 26.3 block changes (its
  reinforced deepslate pillar, random ticks for its froglights and firefly bush) were never registered. CORPUS-28's
  blockstate warning, put down to Wilder Wild before, was this: the corpus run on #145 no longer logs it, nor
  FrozenLib's lookup error. `FabricLoaderImpl`'s storage and adapter fields now
  work, adding to Fabricated's loader, and Fabricated's containers extend Fabric Loader's `ModContainerImpl`. Tests:
  the runtime used as FrozenLib uses it, the linkage check accepting FrozenLib's call (core and loader API tests
  pass), and a server check on every version: the test mod's mixin plugin adds an entrypoint the same way and its main
  entrypoint runs it.
- Forge 66 runs Fabric API's advancement events (`forge`, #146): Forge decodes each advancement as an `Optional`
  (its conditional data), which upstream's loading hook casts to an advancement, so the plan leaves that hook out and
  the in-game mod's own hook on the same decoding runs upstream's code on the advancement inside, found by reflection
  as the module is passed through. A version's project names the in-game mod's extra mixin configs
  (`game_mod_mixins`). Test: the forge test mod sets a vanilla advancement's reward through `MODIFY`, which the server
  loads on Forge 65 and 66 with Fabric API.
- A mixin's private method no longer hides a default method its target inherits (HIDE-1, #150). Mixin renames a
  `@Unique` method only where the target class declares it, so `fabric-entity-events-v1`'s private `self()` helper,
  merged into `LivingEntity` as it was, left every mob without Forge's `IForgeLivingEntity.self()` (an
  `AbstractMethodError` in the Fabric API runs of forge #147, whose pig met Forge's fluid hooks); NeoForge's
  `ILivingEntityExtension.self()` is a default the same way. Translation renames such a method, with its calls in the
  mixin and the classes nested in it, and notes it. Tests: unit tests with the JVM's behaviour before and after, an
  end-to-end translation test (313 core and loader API tests), and a gated server check on every version ("hidden
  default OK"): the test mod gives `LivingEntity` the same helper and calls NeoForge's `self()` on a pig.
- Fabric mods' fluids get Forge fluid types on Forge 61 to 66 (`forge`, #147) and Forge 47 (`forge-legacy`, #151): Forge
  throws "Mod fluids must override getFluidType" for any fluid without one, which every Fabric fluid is. The in-game mod
  gives each family one, registered under its source's id and read from Fabric's attributes (Fabric API's transfer
  module when present) and, for entities, from the fluid's tags; an entity moves through a Fabric fluid that isn't water
  as through air, as on Fabric. On Forge 61 to 66 the test mod's check passes in both runs (#147, with HIDE-1 merged
  in). On Forge 47 both runs report the test mod's two families' types (the test mod registers them in Intermediary's
  names, with new stand-ins); the in-game mod's MixinExtras injectors now have their targets in the refmap (MixinExtras'
  annotation processor beside Mixin's), and Forge's own members are marked unremapped.
- Recorded, not changed: Wilder Wild's 1.21.11 models name a texture `bminecraft:lock/sand` and read an undeclared
  `#texture` (CORPUS-30), which the 1.21.11 advanced client logs.

## 2026-10-25: branch reorganisation, a glowing moving block's outline, 1.21.11 server linkage noise, platform seams

**Plan.** The owner renamed the working branch to `claude/dev` and replaced `1.20.1-legacy` with `forge-legacy` (Forge
for 1.20.1 and other legacy versions); `forge` and `forge-legacy` were fast-forwarded to `main`, and `main` gained an
updated README and `.claude/settings.json`. Then two items from the rendering track and the reports.

- Docs follow the new branches (`claude.md`, `PORTING.md`, `RESEARCH.md` §8, roadmap; D1 no longer lists NeoForge
  47.1), and the README's latest edit gets a few grammar and meaning fixes.
- M2b (26.2, 26.3): a glowing moving block's outline is drawn by Fabric's renderer, into the outline's buffers, as
  upstream does; NeoForge drew it from the model's parts, which a model with only `emitQuads` doesn't have. The test
  mod's falling blocks glow, and the FRAPI gate checks that the outline pass reached Fabric's renderer.
- LINK-1: on a 1.21.11 dedicated server, classes left in Intermediary's names are client code (the server's mappings
  name only the server's classes), so mods using client classes no longer fill the report with "missing class
  net.minecraft.class_NNN" warnings (about 650 on PR #66's run; 5 on run 40227052304).
- L1 seams for the Forge branches (`PORTING.md` §6, items 2 and 3, and item 4's trigger): the loader's NeoForge
  services in `loader/neoforge` and its six loader-free helpers in `loader/common`; NeoForge's part of the build in
  `mc/platform-neoforge.gradle`; the shared source folders from each version's `shared_sources`, the pass-through
  Fabric API jars where `namespace=OFFICIAL`; `build.yml` builds pull requests to `main` only. Checked by printing
  every version project's source sets, declared dependencies and placeholders before and after (only the loader's
  folders differ), then CI on all four versions (PR #69).
- The branches' build plugins are pinned in `settings.gradle` (ModDevGradle's `legacyforge` at `main`'s version,
  ForgeGradle 7.0.40); `main` applies neither. Research for the branches is in `PORTING.md` §4 and §5: ForgeGradle 7
  needs Gradle 9.3 or later and `legacyforge` configures on Gradle 9.7.0 in a scratch build.
- The branches' scaffolds (compile only, each built by the branch's own workflow for pull requests to it):
  `forge-legacy`'s `mc/1.20.1` on `legacyforge` with Forge 47.4.28 (#71) and `forge`'s `mc/forge-1.21.11` on
  ForgeGradle with Forge 61.2.4 (#72). Their first CI runs settled risk R1 (`legacyforge` builds on Gradle 9.7.0, in
  1 min 13 s) and showed ForgeGradle 7.0.40 building on it (4 min 18 s, of which 3 min 47 s preparing Forge); both
  pins moved to the newest builds those runs listed on Forge's maven. Work on them happens on `claude/forge-legacy`
  and `claude/forge`.
- LOADER-5: Fabricated reports Fabric Loader 0.20.1 (its public API is 0.19.5's), so mods built against 0.20, such
  as Sodium Extra on 26.x, are no longer refused for an old loader; mods declaring 0.20 get Mixin behaviour 0.17.5,
  lowered to the running Mixin.
- PRE-15: pre-flight sees a method another mixin adds as a soft implementation (`@Implements` with a prefix), which
  Mixin merges without the prefix, so ShulkerBoxTooltip's ender chest hook no longer disables it on 26.x.
- The build declares Fabric's exclusive repository before the platform's, so the `forge` branch's 26.x projects
  configure (#75).
- CAPTURE-2: when an anonymous class captures several values of one type under other names in NeoForge's build,
  pre-flight tells them apart by their place in vanilla's class, checked against the order each method reads them
  in, so Ledger's and malilib's hooks into `ChestBlock`'s menu provider can apply on 1.21.11.
- LOCAL-2: an `@Local` taken by type where NeoForge's patch added a local of that type gets the ordinal of vanilla's
  local, found as the one whose store aligns with vanilla's code (Ledger's item pickup logging, Puzzles Lib's fog
  hook).
- Forge's dialect, from the forge branch's first runs with a translated Fabric mod (#85): each dependency has
  `versionRange="*"`, as Forge reads a missing range as Maven's range for `""`, which holds no version (checked with
  Maven's `VersionRange`); and `PlatformDescriptor.packMetadata` gives a translated mod a `pack.mcmeta` on Forge, which
  reads no mod's pack without one, where NeoForge makes one (null for NeoForge). Unit tests for both.
- `MappingComposer` reads Mojang's mappings in TSRG v1 too, as Forge 61's installer keeps them (descriptors in Mojang's
  names, fields without descriptors): fields sharing an obfuscated name in a class are told apart by descriptors the
  caller gives (`FieldDescriptors`; on Forge, from the installed game in Mojang's names). `RemapTest` composes the
  same table from TSRG as from ProGuard.
- PORTING §4.1: what F3 step 3's runs answered (on Forge 64 to 66 a translated Fabric mod loads, runs its entrypoints
  and has its mixin applied; Forge 61's mapping files and game jars), and the union file system's search order
  corrected. Roadmap: CORPUS-23 (what a fix needs, and why it waits) and CORPUS-25 (Terralith's spawn settings).
- The platform profile's descriptor part (`PORTING.md` §6 item 5): `PlatformDescriptor` decides where a translated
  mod's descriptor goes, how it reads, what the overlay's manifest adds and whether enum extension files are used;
  NeoForge's is today's `neoforge.mods.toml`, so nothing changes on `main`. `PlatformDescriptor.FORGE`, for both
  Forge branches, writes `META-INF/mods.toml` in Forge's dialect (read in Forge 47's and 66's `ModInfo` and
  `ModFile`): each dependency states `mandatory`, which Forge refuses a dependency without, the mixin configs go in
  the manifest's `MixinConfigs`, and there are no `[[mixins]]`, enum extensions or `[[accessTransformers]]` (Forge
  reads `META-INF/accesstransformer.cfg` by default). `PipelineTest` translates with it.
- CORPUS-24, closed: Ledger's "NOT NULL constraint failed: players.player_name" on the 26.x advanced servers is
  Ledger's own, met through the test mod's Fabric fake player (read in its source and the logged stack).
- F3 design for modern Forge recorded in `PORTING.md` §4.1, and the branches' first F3 step: a plugin-layer language
  provider nested in the `forge` jar, compile only (on `claude/forge`).
- The 26.x note on NeoForge's translucent outline pass is corrected: NeoForge decides it from the model's
  context-free material flags (not its parts), which Fabric's contract makes correct everywhere; a candidate for
  accuracy, not a fault.

## 2026-10-21 (pass after PR #67): the platform decisions, and Java 17 for the shared modules

**Plan.** The owner decided the evaluation's open questions: 1.20.1 targets Forge 47.4 first (NeoForge 47.1
best-effort), the shared engine keeps to Java 17 from now on, modern Forge builds with ForgeGradle, and secondary
branches get CI through pull requests only. D3 and D4 were left to this session and are recorded as provisional.

- D2 as a build rule: the main code of `core`, `api` and `fabric-loader-api` compiles with `release = 17` (tests and
  the toolchain stay at 21), so the compiler rejects what Java 17 can't load. 66 calls of Java 21's sequenced
  collections became index calls, 8 type-pattern switches became `instanceof` chains (three of them as small helper
  methods), and 3 `instanceof` patterns of the expression's own type became null checks. No behaviour changes: the
  281 unit tests pass unchanged, and the classes are Java 17 class files (version 61).
- `RESEARCH.md` §8: decisions D1 to D6 and the build paths per branch; `claude.md`: the Java 17 rule with what to use
  instead; `PORTING.md`: decisions recorded, L0 and F0 done, §6 item 1 done, D6's CI policy; `CONTRIBUTING.md`,
  `ARCHITECTURE.md`: the shared modules' Java level.

## 2026-10-21 (pass after PR #66): 26.3 stable, and the platform evaluation

**Plan.** PR #66's run (`9431800`) was green everywhere. Every 1.21.11 report reads vanilla's jar in Mojang's names
through its mappings, and Do a Barrel Roll loads on 1.21.11 clients too, so it now loads on every supported client.
LEFT_OUT went from 182 to 183 on 1.21.11 (Do a Barrel Roll's `InGameHudMixin`, counted now that the mod loads) and is
unchanged on 26.x. NeoForge's 26.3 line left beta (its `26.3.0-stable` tag), and the owner set a two-track plan:
`main` stays the active branch, `1.20.1-legacy` is in an architectural evaluation phase, and Forge gets a branch of
its own later.

- 26.3 is a stable target: CI pins NeoForge 26.3.0.95 and no version is experimental, so the 26.3 job is a gate like
  the others. README, CONTRIBUTING, ARCHITECTURE, COMPATIBILITY and RESEARCH no longer call it a beta.
- `PORTING.md`: the evaluation of the shared engine and the build for Minecraft 1.20.1 (Forge 47.4 first, NeoForge
  47.1 best-effort) and for Minecraft Forge on the versions `main` covers. It covers what carries over, the Java 17
  blockers, the facts each branch rests on (with sources), the build and CI layout, the behaviour-neutral seams to
  add on `main` first, the phases to a stable engine on each branch with exit criteria, risks, and the decisions
  the owner makes before any branch work starts.
- `claude.md`: the branch rule (shared modules change only on `main`; branches merge it and add files of their own).
  Roadmap: the platform tracks, and VANILLA-2 as seen on `9431800`.
- REG-4: on 26.3.0.95 the advanced corpus server and client stopped loading registries (Wilder Wild's features could not
  find FrozenLib's `config_predicate_provider` registry). NeoForge now loads from `RegistryDataLoader.WORLD_REGISTRIES`,
  which Wover replaces with a copy of its own, so registries added later were lost: Fabric mods', and NeoForge's own
  (`neoforge:biome_modifier`). Fabricated brings such a copy up to date whenever a Fabric registry is added and once
  mods have loaded; the test mod replaces the list as Wover does, so the server gate checks it.
- CI: the log digest cuts an error's text after 60 lines (NeoForge's registry report had pushed the rest of the summary
  out of the readable log), and the dedicated servers' summary lists Fabricated's warnings and errors.

## 2026-10-21 (pass after PR #65): vanilla's code on 1.21.11

**Plan.** PR #65's run (`9b322e1`) was green everywhere. Do a Barrel Roll loads on every 26.x client, each report names
its build ("Fabricated build", a digest per version), and none of the new rejections fired on the real corpus.
Do a Barrel Roll is still disabled on 1.21.11 clients. NeoForge's 1.21.11 camera patch is the one 26.x has, but
vanilla's 1.21.11 jar is obfuscated, so pre-flight had no vanilla code to read there.

- VANILLA-2: the loader finds vanilla's jar on 1.21.11 too and reads it through the Mojang mappings NeoForge's
  installer left. Each class is remapped from the obfuscated names to Mojang's. A member gets the name the class
  declaring it maps it to, found up the vanilla jar's own hierarchy.
- CACHE-3: the cache's index forgets a name it looked up but never stored (a failed translation), once unused for as long
  as the entries it would have named.
- CORPUS-22 (open): Biomes O' Plenty on 1.21.11 is disabled for a hook on a call NeoForge's patch removed. The hook's
  mixin shares state with the rest of the mod, so it can't be left out alone.
- Roadmap: VANILLA-1 recorded as seen on `9b322e1`.

## 2026-10-21 (health pass after PR #64): untrusted input, cache keys, bridged handlers

**Plan.** Before more mods: a review of the whole engine on four fronts. Stability of the translation pipeline and
pre-flight across 1.21.11 and 26.x, the untrusted-input model for Fabric jars, overhead and lightweightness, and
drift from the design documents. Four read-only reviews traced their findings to code; each defect below was
reproduced or shown by a test that fails without its fix.

- SEC-1: one crafted jar disabled every Fabric mod: a very long mixin config path or version overflowed the stack in a
  pattern, and the scan caught only checked exceptions. Now bounded and checked without recursion, and whatever a
  jar's metadata throws rejects that jar alone.
- SEC-2: a `neoforge.mods.toml` of blank lines hung discovery for minutes (a quadratic pattern). Now linear.
- SEC-3: a hostile mixin class in one jar failed, and blamed, every other mod whose pre-flight read it. Now skipped as
  unreadable.
- SEC-4: an entry may inflate past the size its header declares, which the ratio check and memory reservations
  trusted. Such an entry is refused when read.
- CACHE-1: the cached linkage result ignored overrides and installed NeoForge mods (a `skipMixins` didn't bring a
  disabled mod back). Its key now holds each mod's translation and the NeoForge mods.
- CACHE-2: a new build of the same version reused older translations unless the schema was bumped by hand, which six
  repairs didn't do. The build now records a digest of Fabricated's code and data, which the keys include.
- BRIDGE-1: bridging a handler left its MixinExtras expression annotations behind. They move with the injector.
- BRIDGE-2: a handler's independence from its mixin's other injectors was judged mid-repair. Now on the mixin as
  written.
- VANILLA-1: on PR #64's last run (`f80f687`) Do a Barrel Roll still didn't load on 26.x clients: the call NeoForge put
  in place of vanilla's, `setRotation(FFF)`, wasn't taken for an overload with one more argument, as which float is the
  added one can't be told by types. The old `setRotation(FF)`, which NeoForge keeps forwarding `(yRot, xRot, 0F)`, now
  tells it.
- Kept, with its comment corrected: `BlockApiCacheInvalidationMixin`, whose stated reason was stale but which also
  passes NeoForge mods' capability invalidations to Fabric's caches.
- CI: no game matrix for a change to documentation alone (`paths-ignore`), and time limits on the jobs. Commit and
  merge conventions recorded in `claude.md`: a commit per concern, Conventional Commit subjects, one push per round.
- Docs: the design documents corrected where the code had moved on (module classification, the cache's layout and
  key, the security and performance claims, renderer status on 1.21.11, the mixin inventory); fixed findings that sat
  in the open table moved to the fixed one.
- Open: SEC-5 (no budget across all jars), PERF-1 (allocation per packet, unmeasured), PERF-2 (startup work repeated
  with a warm cache), CACHE-3 (index entries never cleaned), ARCH-1 (`MixinPreflight`'s size and repair ordering).

## 2026-10-21 (pass after PR #63): vanilla's code for injection points, client stopping

**Plan.** PR #63's last run (`2036fbe`) passed the new client module gate on every 26.x version once HUD-1 was fixed,
and Freecam loads on 1.21.11. Do a Barrel Roll is still disabled everywhere: its camera hooks pick calls by ordinal,
and NeoForge's patches add and replace calls, so pre-flight, which only has NeoForge's code, can't tell which call an
ordinal meant; and an ordinal that still occurs may land on another call than the mod's, unnoticed.

- VANILLA-1: on 26.x the loader finds vanilla's game jar next to the libraries, and pre-flight aligns vanilla's version
  of a target method with this game build's. An injection point picked by ordinal follows vanilla's instruction: to its
  ordinal here, or to the overload call NeoForge's patch put in its place (with a bridged handler). Where the
  alignment can't tell (a repeated sequence), nothing moves.
- CI: the client test mod also checks that Fabric's `CLIENT_STOPPING` reaches mods; its FAILED line for a HUD element
  never appeared on `4046a27`, though it was logged from that event.
- LIFE-1: and on `c03acb1` the check failed on 26.1.2, 26.2 and 26.3. Fabricated fired `CLIENT_STOPPING` from NeoForge's
  `GameShuttingDownEvent`, which only `Minecraft.stop()` posts, and only while the game runs; a run loop that ends
  otherwise (mc-runtime-test's) never got it. It now fires from NeoForge's `ClientStoppingEvent`, which
  `Minecraft.destroy()` posts where Fabric API fires the event, on 1.21.11 and 26.x.
- Roadmap: HUD-1 and MIXEXT-2 recorded as seen on `2036fbe` and `2380938`.
- VANILLA-1 on `c03acb1`: every 26.x server and client found vanilla's jar, and Lithostitched's terrain hook moved to
  the call vanilla's ordinal meant; no version left out more hooks. Do a Barrel Roll's hook at the mirrored camera's call
  didn't move: its replacement sits beside an instruction the patch repeats (`-xRot`, then `-roll`), which the front and
  back alignments pair differently, and only an identical range was answered. Now the range both share is.

## 2026-10-21 (pass after PR #62): Fabric API's client modules in a gate, HUD elements, Freecam on 1.21.11

**Plan.** PR #62's last run (`1810c80`) moved Polymer's codec hook and three of Ledger's hooks on 1.21.11, with every
client in its world. The test mods check Fabric's renderer and model loading APIs in the world, but none of the client
modules nearly every client mod uses (key mappings, HUD elements, screen events, client commands), which Fabricated
passes through with some of their mixins left out and bridged from NeoForge's events instead. Of the advanced corpus,
Freecam is still disabled on 1.21.11 for its MixinExtras requirement alone.

- CI: on 26.x, the Fabric API client run's test mod registers a key mapping, two HUD elements (one added last, one
  attached after chat), screen init and draw listeners and a client command; a new gate step requires each to have
  worked once the player is in the world. A HUD element is reported the first time it is drawn: the first run checked
  40 ticks after joining, while the world's loading screen could still hide the HUD.
- HUD-1: Fabric HUD elements attached before or after a vanilla element (and replacements and removals of one) were
  never drawn on NeoForge: upstream keeps the vanilla elements' roots by identity, and Fabricated's HUD bridge looked
  them up with equal ids of its own. It now uses upstream's `VanillaHudElements` constants. Found by the new gate.
- MIXEXT-2: a mixin config asking for MixinExtras 0.5.4 or 0.5.5 on NeoForge 1.21.11's 0.5.3 asks for 0.5.3 instead, as
  those releases only fixed bugs its mixins run the same without, unless it has a `@Redirect` at several injection
  points. Freecam asks for the version it is built with: on `2380938` it loads on 1.21.11, none of its hooks left out,
  with the advanced client in its world.
- Roadmap: CAPTURE-1 and LAMBDA-4 recorded as seen on `1810c80`.

## 2026-10-21 (pass after PR #61): what NeoForge's 1.21.11 build names otherwise

**Plan.** PR #61's last run (`8c7718c`) moved architectury's entity and explosion events, Carpet's fill updates and
the bone meal hooks, with every advanced client in its world. Some hooks are still left out only on 1.21.11, where
NeoForge's build is recompiled from decompiled source and names or numbers some synthetic members otherwise.

- CAPTURE-1: a shadow of a value an anonymous class captures (`val$...`) that the class has under another name matches
  the one captured value of its type there, and is renamed: Polymer's registry codec hook on 1.21.11.
- LAMBDA-4: a lambda named without a descriptor is found by the parameters its `@Inject` handler takes: Ledger's
  portal hook on 1.21.11.
- Roadmap: SPLIT-2, LOCAL-1 and DEPRECATED-1 recorded as seen on `8c7718c`.

## 2026-10-21 (pass after PR #60): hooks into code NeoForge moved or deprecated

**Plan.** PR #60's last run (`36b6f96`) was as clean as PR #59's, and the advanced clients' linkage check no longer
named Polymer's creative tab call (CTOR-1). Of the hooks pre-flight still left out, several target code NeoForge's
patches moved elsewhere in the same class: architectury's entity and explosion events, Carpet's fill updates,
FrozenLib's and Wilder Wild's bone meal hooks.

- SPLIT-2: architectury's entity add event hooks `PersistentEntitySectionManager.addEntity`, whose code NeoForge's build
  moved into `addEntityWithoutEvent`, which an entry point skipping NeoForge's event calls too; Carpet's fill updates
  rule changes a constant NeoForge's `Level.setBlock` tests in `markAndNotifyBlock`. Both are pointed at the split-off
  code now. Moves (HOOK-2, HOOK-3, SPLIT-1) take a handler whose state no other injector of its mixin shares.
- LOCAL-1: architectury's explosion event takes the entities' list at the loop in `ServerExplosion.hurtEntities`, whose
  code NeoForge moved into an overload also taking the blocks' list; the moved hook's `@Local` gets the ordinal of the
  list the overload didn't add, as it already did at a method's end.
- DEPRECATED-1: an injection into a method NeoForge marks deprecated, whose code moved into the one method of its class
  it calls with one more parameter, moves there as into an overload: FrozenLib's bone meal hook into `growCrop`, now
  `applyBonemeal` taking the player. One at a call of such a method moves to the replacement's call the game build
  makes instead: Wilder Wild's at `useOn`'s call of `growCrop`. A handler a repair moved onto a bridge is no longer
  bridged again by the repairs after it (an `@Inject` without sugar taking the method's parameters was).
- Roadmap: CTOR-1 recorded as seen on `36b6f96`.

## 2026-10-21 (pass after PR #59): calls of game code NeoForge changed

**Plan.** PR #59's last run (`e00f341`) had every advanced client in its world on all four versions, with no failed
check. ANON-1 moved Polymer's codec and item stack hooks on every version, and HOOK-3 moved Ledger's explosion hook on
three. Beyond the hooks still left out, the advanced clients' linkage check named one call of game code NeoForge's build
doesn't have, on every version.

- CTOR-1: a subclass of `CreativeModeTab` calling vanilla's constructor (Polymer's tabs for a server's item groups)
  calls NeoForge's constructor taking a builder, with a builder Fabricated makes from vanilla's arguments. NeoForge's
  patches give vanilla's constructor eight more parameters, and Polymer swallows the `NoSuchMethodError`, so a server's
  Polymer item groups never showed in the creative inventory. Translation schema 36.
- Roadmap: SPLIT-1 and SIG-2 recorded as seen on `1b48295`, ANON-1 and HOOK-3 on `e00f341`.

## 2026-10-21 (pass after PR #58): anonymous classes as NeoForge's build numbers them

**Plan.** PR #58's last run had every advanced client in its world on all four versions, with no failed check; what is
left is mostly the hooks LEAVE-1 leaves out. A group of them name anonymous game classes.

- ANON-1: a mixin naming an anonymous game class that doesn't fit it is pointed at the one anonymous class of the same
  class that does (its selectors, shadows and injection points all there). NeoForge's build, recompiled from decompiled
  source, numbers some anonymous classes otherwise than Mojang's (inferred), so Polymer's codec hooks, No Chat Reports'
  JSON codec hook and Ledger's and malilib's chest hooks were left out on every version.
- HOOK-3: an `@Inject` at a call NeoForge's build makes through methods of its own (a default method of an extension
  interface calling another) is pointed at the call of NeoForge's that leads there: Ledger logs blocks explosions
  remove at a `setBlock` NeoForge makes in `IBlockExtension.onBlockExploded`.

## 2026-10-21 (pass after PR #57): Fabric's packet context, filled and bound everywhere packets are coded

**Plan.** PR #57's last run showed the 26.2 and 26.3 advanced clients joining their worlds for the first time
(NET-6), then losing the connection on Fabric's recipe sync, and the 26.1.2 advanced client stopping at its first
chunk on a feature order cycle.

- NET-7: NeoForge's packet splitter encodes each packet before vanilla's encoder, to measure it, and decodes the
  packets it reassembles; both now run with the connection's Fabric `PacketContext` bound. The context also holds what
  Fabric API puts in it: the server and its registries once the server's login listener exists, the player's profile
  once login succeeds (both sides), and the client's registries once its play listener exists. Polymer's ingredient
  codec read no context while the splitter measured the recipe sync, which closed the connection, and Polymer warned
  that chunk packets lacked the registries. The context's keys live in a class of their own: as
  `PacketContextImpl`'s, they read as null through `PacketContext`'s constants whenever a connection's context
  initialized first (the client runs with the test mods alone and with the recipe viewers): a class's initialization
  first initializes the interfaces with default methods it implements, before the class's own keys are set. The test
  mod sends a payload large enough to be split, whose codec checks the context on both sides.
- MODIFIER-1: a Fabric jar's NeoForge biome and structure modifiers (its NeoForge build's, which Fabric never reads)
  become modifiers over no biome or structure (`neoforge:none` is gone from 26.x's biome modifiers, and stopped the
  26.1.2 advanced client on the first try). YUNG's Extras' 26.1.2 Fabric jar carries its desert decorations as a
  NeoForge biome modifier and adds them from its Fabric code too, so they went into desert biomes twice: the 26.1.2
  advanced client stopped on a feature order cycle in a Biomes O' Plenty desert (inferred). The corpus scan found the
  files.
- HOOK-2: an injection at a call NeoForge's patches moved into a hook of theirs (a static method taking the call's
  receiver and arguments, at most one more, that makes the call) is pointed at the hook's call, its handlers bridged as
  for an overload. Architectury's screen render events, FancyMenu's screen hooks and Inventory Profiles Next's overlay
  were left out on every version: NeoForge renders the screen inside `ClientHooks.drawScreen` (26.2 on: `extractScreen`).
  A handler using the mixin's own state isn't moved: jGui (ReplayMod) keeps the screen's graphics from a
  `@ModifyArg` at the same call for its `@Inject` after it, and the moved `@Inject` alone crashed the 26.2 advanced
  client on `5069513`.
- SPLIT-1: an injection into code NeoForge's patches split off into a method of its own (`Level.setBlock`'s neighbour
  updates, now in `markAndNotifyBlock`) is pointed at that method when it alone holds the injection points, nothing
  else in the class calls it and the handler neither depends on the original method nor uses the mixin's own state:
  Carpet's update suppression.
- SIG-2: an `@Inject` handler taking a method's vanilla parameters, the callback info and MixinExtras sugar gets a
  bridge taking the parameters NeoForge's build gives the method, one more: Ledger's fire hooks take a `@Local` after
  the callback info, which SIG-1's bridge doesn't carry, and stayed left out on every version.
- PRE-14: pre-flight checks a `@ModifyVariable` handler's parameters as Mixin does (the variable, then the target's
  first parameters, as many as it takes): Farmer's Delight's crop growth hook takes `getGrowthSpeed`'s vanilla
  parameters, NeoForge's build takes a block state first, and Mixin stopped the 1.21.11 corpus server once ENUM-6 let
  the mod load. The hook is now left out (LEAVE-1) and the mod loads. Asking for all of the target's parameters, as
  first written, disabled Balm and Waystones on every corpus run.
- LEAVE-3: a failing injector whose handler uses nothing of its mixin's own (no field of the mixin, no call to its
  methods) is left out alone even when the mixin adds an interface the mod's code uses: owo-lib's `GuiRendererMixin`
  hooks a field read NeoForge's `GuiRenderer.close` doesn't make, which disabled owo on every advanced client. A unit test
  covers a handler that keeps state of the mixin's, which still fails.
- LIB-1b: an accessor mixin into a library class NeoForge loads without mixin support is served by a generated class,
  as LIB-1's interfaces are: owo-lib's accessor of JOML's `Matrix3x2fStack` fields, which disabled owo on every
  advanced client. The accessor stays in its config, which Mixin needs to load it as the mod's interface; unit and
  pipeline tests run and translate one.
- FLUID-2: on 26.2 and 26.3, an entity's fluid lookups by tag answer for a mod's fluid tag, as vanilla's do, where
  NeoForge's build threw for any tag but water's and lava's: Biomes O' Plenty's screen overlay asks whether the eyes
  are in its blood, which crashed the 26.2 advanced client once it joined its world. The tag stands for its fluids'
  type, or for none when they have none or several. The test mod asks with its own fluid's tag.
- ENUM-6: a class tweaker's enum constants no longer need Mixin 0.17.1 when NeoForge's loader adds them from the mod's
  enum extension file (ENUM-1), or when no enum mixin adds them on this side (a client enum's, on a server). Farmer's
  Delight Refabricated was disabled on every 1.21.11 corpus run, whose NeoForge runs Mixin 0.16.5. A pipeline test runs
  both cases with Mixin 0.16.5; the translation schema is bumped.
- CI: the client smoke test logs the modules of the libraries LIB-1's bridges reflect on, and the advanced corpus
  step lists the NeoForge biome and structure modifiers its Fabric jars carry: NeoForge applies them, Fabric doesn't, and
  the 26.1.2 advanced client stopped on a feature order cycle in one Biomes O' Plenty biome (inferred cause to check: a
  feature added both by a mod's Fabric code and by its NeoForge data).

## 2026-10-21 (pass after PR #56): Polymer's handshake, Carpet's Brigadier hooks, and Do a Barrel Roll's jar

**Plan.** PR #56's last run showed every 26.x advanced server starting (ITEMCOMP-1) and the 1.21.11 advanced client
past Polymer's codecs (PRE-13), stopping where NeoForge refuses to send Polymer's handshake. The 26.x advanced clients
still stop on Do a Barrel Roll's camera hook.

- NET-5: a payload NeoForge has no registration for is sent, as vanilla sends it, where NeoForge threw: no NeoForge or
  Fabric mod declared it, so a mod put it on the wire with its own codec (Polymer's handshake, which Polymer's own hook
  receives).
- LIB-1: a mixin into a library class NeoForge loads without mixin support that only gives the class interfaces of
  the mod, implemented with the class's fields and its own methods, becomes a generated class: its methods become
  static ones reading and writing the fields through reflection, and the mod's casts to the interfaces, checks against
  them and calls of their methods (method references too) call that class. Carpet's two mixins into Brigadier's
  command node and dispatcher, which remove a script's commands, disabled Carpet on every version. Unit tests compile
  such a library, mixins and mod with javac, translate them and run the result; the translation schema is bumped.
- MULTI-1: a jar with both Fabric's and NeoForge's metadata is a Fabric mod when its NeoForge side starts nothing of
  its own (Java's language loader, no class with NeoForge's `@Mod`) and its Fabric side has entrypoints. Do a Barrel
  Roll's 26.x Fabric jars keep the NeoForge build's `neoforge.mods.toml`, so NeoForge loaded them itself and applied
  their Fabric mixins, which stopped every 26.x advanced client (CORPUS-18). The mixin diagnostics pointed there: no
  line of Fabricated's report named the mod, and NeoForge's mod list did (the jar's entries weren't listed; the next
  run's log names each jar Fabricated takes this way).
- NET-4: a Fabric payload type in the `minecraft` namespace, which NeoForge refuses to register (BetterEnd's ritual
  update), goes as vanilla's own payloads do: NeoForge's codec lookup gets its Fabric codec, each side announces the
  ones it receives with `minecraft:register` as Fabric does, and the vanilla path of the custom payload handler hands
  them to Fabric's receivers. The test mod sends one both ways.
- NET-6: on 26.x, packets are decoded and encoded with the connection's Fabric `PacketContext` bound, as upstream's
  networking module does; Polymer's hello payload failed to decode without it (26.2 advanced client).
- ATTR-1: on a client, the check that living entity types have attributes waits for the main entrypoints, where
  Fabric mods register them; it logged an error for each of their entity types before (BetterNether's).
- CI: the mixin diagnostics also print what the report says of the failing mixin's mod (CORPUS-18).

## 2026-10-21 (pass after PR #55): Polymer's payload codecs, and default components on 26.3

**Plan.** PR #55's last run showed the 26.1.2 and 26.2 advanced servers starting (LAMBDA-3), Tectonic's pack loading
(PACK-4) and Freecam disabled with its reason (MIXEXT-1). The next stops: the 1.21.11 advanced client on Polymer's
payload codec, the 26.3 advanced server on Fabric's default component event.

- PRE-13: an `@Inject`'s or `@ModifyExpressionValue`'s call point moves to the overload NeoForge's patches call with
  more arguments after the named ones, as its custom payload packets call `CustomPacketPayload.codec` with the
  protocol and direction. Polymer's codec hooks were left out, and its hello payload then failed to encode.
- ITEMCOMP-1: on 26.x, Fabric's default component changes run once the items' components are bound, as upstream runs
  them, not in NeoForge's event before the binding: Wover's predicate reads an item's components.
- SIG-1: LAMBDA-3's bridge also takes a method NeoForge gave more parameters after the ones a handler takes (Ledger's
  fire logging, `FireBlock.checkBurnOut` with a face).
- CI: the mixin diagnostics also print the overlays they found and the report's lines on the mixin (CORPUS-18).

## 2026-10-21 (pass after PR #54): lambdas NeoForge's patches change, and MixinExtras requirements

**Plan.** PR #54's runs showed every 26.x advanced server stopping at world creation on Wover's world state, and the
1.21.11 advanced client stopping on Freecam's MixinExtras requirement.

- LAMBDA-3: an `@Inject` into a lambda whose captured values NeoForge's build orders differently, or captures more of,
  gets a bridge taking the lambda's parameters as the game has them. Wover's hook into `WorldLoader`'s registry load,
  which publishes its world state, and FrozenLib's into `RegistryDataLoader`'s were left out before.
- MIXEXT-1: a mod whose mixin config asks for a newer MixinExtras than NeoForge ships is disabled with that reason,
  instead of MixinExtras stopping the game. The translation schema is bumped.
- PACK-4, finished: a built-in pack's metadata is read from the translated files when translation changed them (PR #54
  only left the NeoForge sections out of the copy, and Tectonic's pack was still skipped). The test mod's built-in pack
  has such a section.
- GROUP-1: pre-flight checks injector groups' minimums, as Mixin does; a group too few of whose injectors can apply is
  left out of a self-contained mixin (or fails the mod), instead of stopping the game as owo-lib's did.

## 2026-10-21 (pass after PR #53): main entrypoints where Fabric runs them, and late payload types

**Plan.** PR #53's runs showed the 26.x malilib clients and the 1.21.11 advanced server stopping on payload types
registered after NeoForge's network registration (MiniHUD, Ledger), Axiom failing again for reading the client in its
main entrypoint, and Flashback not loaded for one large native library.

- NET-3: a Fabric payload type registered after NeoForge's payload registration event is registered with NeoForge
  then, with its registry reopened for it; an id NeoForge has for the other direction is registered again for both.
  The test mod registers one as the server starts, and the client sends it after joining.
- CORPUS-16: on a client, main entrypoints run with the client ones, in `Minecraft`'s constructor, where Fabric Loader
  runs them, with the registries opened again. What NeoForge fills once its registration events end takes what they
  register: default attributes (Fabric's attribute modification event runs after the client initializers, as upstream
  runs it), spawn placements, fluid types and the creative tabs' order; Forge Config API Port configs registered then
  are loaded right away; late tooltip providers go before or after all component tooltips. A dedicated server keeps
  the old order. Client checks: the game instance exists in main, and a tab registered there comes after the vanilla
  tabs.
- POI-1: a point-of-interest type registered through vanilla's `PoiTypes.register` (Fabric API's helper, WorldWeaver)
  no longer fails as defined twice: NeoForge maps its states as it is registered, vanilla then again. BetterEnd's and
  BetterNether's main entrypoints threw there on the 26.2 advanced client. The servers' missing BetterEnd content
  (CORPUS-19) is still unexplained: they logged no such failure.
- LOADER-3: `ResourceBundle.getBundle` with a `ResourceBundle.Control` in a Fabric mod's code makes the same lookup
  through Fabricated's `ResourceBundles`: Java refuses a control from a named module, and LuckPerms loads its
  translations so. The translation schema is bumped.
- CORPUS-21: the compatibility plan refuses Flashback's Fabric build. Its registry freeze hook starts Flashback, whose
  start-up needs the client, on the first freeze: NeoForge freezes at bootstrap, Fabric API only after the client
  initializers. It stopped the 1.21.11 advanced corpus client at bootstrap.
- LIMIT-1: one archive entry may be 128 MiB (was 64 MiB): Flashback ships a 71 MB native library. The limits on the
  whole archive and the compression ratio check are unchanged.
- HOLD-1: with CORPUS-16, every 26.x advanced client stopped at NeoForge's freeze before `Minecraft` exists on
  BetterNether's entity types, made before its main entrypoint registers them. While the main entrypoints are still to
  run, that freeze keeps such waiting holders for the registration; the freeze after them checks them as vanilla does.
- HOOK-1: an `@Inject` after Fabric Loader's `Hooks.startServer` (owo-lib's registry freeze) is pointed at NeoForge's
  `ServerModLoader.load`, where Fabricated runs the entrypoints that hook marks. owo's group stopped the 1.21.11,
  26.1.2 and 26.2 corpus servers.
- PACK-4: a Fabric jar's built-in packs lose the `neoforge:` sections of their `pack.mcmeta` too (Tectonic's pack was
  skipped on the 26.x advanced servers).
- SIDE-1: a dependency on a mod installed for the other side only is a suggestion there, as Fabric Loader resolves it:
  Emotecraft, which requires the client-only key binding module, loads on a server again.
- CI: when Mixin stops a client on an injector pre-flight passed, the summary prints the handler's annotations and its
  target methods' code (CORPUS-18); the server summaries list entrypoint failures and slow entrypoints (CORPUS-19).
- Roadmap: PR #53's results (PIP-1, BIOME-2 and LOADER-2 verified as far as the next failure), and what is still open:
  FrozenLib's entrypoint injection (LOADER-4), BetterEnd's payload type in the `minecraft` namespace (NET-4), Freecam's
  MixinExtras requirement on 1.21.11 (MIXEXT-1), and Wover's world state at world creation (CORPUS-19, whose data
  pack errors are gone).

## 2026-10-21 (pass after PR #52): picture-in-picture renderers, and mixins into what other mods' mixins add

**Plan.** PR #52's runs showed malilib (MiniHUD, Tweakeroo, Litematica) still refused for the picture-in-picture
renderer map NeoForge replaced (CORPUS-13), and owo-lib disabled partly for a hook into a method Fabric API's own mixin
adds to the creative screen.

- PIP-1: the GUI renderer has vanilla's map of picture-in-picture renderers again, which NeoForge replaced with renderer
  pools: renderers Fabric mods put in it (malilib's) prepare the states NeoForge has no pool for, and pre-flight sees the
  map. CI loads malilib, MiniHUD and Tweakeroo on their own until it is verified; the compatibility plan still refuses
  malilib meanwhile.
- PRE-12: a field or method a target lacks that an installed Fabric jar's mixin adds to it is not judged by pre-flight
  (Mixin merges every mixin's members before it injects): owo's hook into the `updateSelection` Fabric API's creative
  tab mixin adds. The result is cached with the adding mixin's class.
- BIOME-2: `Biome.attributes` is widened where NeoForge leaves it a plain field (1.21.11, 26.1.2, 26.2): a field stays
  private only where the game's class has the getter NeoForge's coremod reads it through, not wherever any version's
  coremod names it. Fabric API's biome module stopped the 1.21.11 advanced corpus server reading it.
- LOADER-2: a jar a Fabric mod adds to the class path while running (Fabric Loader's `addToClassPath`, or its legacy
  launcher's `propose`, which LuckPerms uses for the libraries it downloads) is found for the classes no mod's module
  has: Fabricated puts a URL class loader in front of the fallback FML's module class loader hands those to.
- Roadmap: what PR #52's last runs showed, still open: Do a Barrel Roll's camera mixin on 26.x (CORPUS-18), BetterEnd's
  content on the 26.x advanced servers (CORPUS-19), owo's two remaining mixins (CORPUS-20), and what NeoForge runs
  before `Minecraft` exists (CORPUS-16).
- The translation schema is bumped (pre-flight's results change).

## 2026-10-21 (pass after PR #51): biome modifications on 26.3, and what the advanced corpus stopped on

**Plan.** Run 384 (PR #51's last) confirmed the 1.21.11 corpus client reaches a world with Friends and Foes loaded
(MIX-1's plugin-mixin repair). The remaining stops were Fabric API's biome module on 26.3 (BIOME-1: the corpus server
and client crash creating a world), a mixin pre-flight passed that failed once the game ran (Polymer), and an accessor
pre-flight couldn't repair (JourneyMap).

- BIOME-1: on 26.3 Fabricated ships `fabric-biome-api-v1`. Upstream's biome modifications replace `Biome` fields
  NeoForge keeps private and no longer reads (NeoForge reads its modifiable biome info), so adding a mob spawn, which
  is an environment attribute on 26.3, crashed world creation. They now run as a NeoForge biome modifier
  (`fabricated:fabric_biome_api`, declared by Fabricated's data pack) on NeoForge's builders, Fabric's phases mapped
  onto NeoForge's; upstream's API and biome source mixins ship unchanged. A version can now declare mixin configs of
  its own (`version_mixin_configs`). The test mod adds a spawn and changes plains' temperature on 26.3, and checks both
  once the server has started. Not built or run locally (Mojang's and NeoForge's servers are unreachable here): CI is
  its first build. Run 385 (this PR's first): it builds, the test mod's checks pass, and the 26.3 corpus client and
  server, which crashed on it, reach a world and start. With the corpus mods the test mod's spawn wasn't in plains,
  though (the corpus server's check failed); the cause wasn't in the log's tail. One way it can happen: a biome whose
  spawns aren't an overlay, which NeoForge doesn't write spawns into; such spawns are now set on the attribute as
  upstream sets them, and the check reports what plains has when it fails.
- RET-1: pre-flight took `@At("RETURN", ordinal = n)` as present in any method with code. Polymer's stream codec
  injector asks for a second return this game build's `decode` doesn't have: it passed pre-flight and stopped the
  advanced corpus at startup (1.21.11 server, run 383; 26.1.2 client, run 384). Return points now count returns as
  Mixin does.
- ACC-1: JourneyMap's `EditBoxAccessor` declares `isEditable()Z`, which `EditBox` already declares without public
  access, so Mixin can't generate it and JourneyMap was disabled on every version (runs 381 to 383). The repair that
  points such an accessor at the existing method now covers non-public ones too, made public by the mod's access
  transformer.

- DELEGATE-1: NeoForge keeps vanilla's `MappedRegistry.register(key, value, info)` as a call to an overload taking an
  id first. FrozenLib's registry mixin captures the new entry's id at the method's end, which the kept method no longer
  has, so FrozenLib and Wilder Wild were disabled on every version (runs 381 to 384). Injectors on such a method now
  move to the overload: a handler taking the method's parameters gets them from a bridge taking the overload's, and a
  captured local is found there by name, or by type as the one local of that type besides the added parameter. The
  repair moving injectors into an overload also stopped moving a handler that takes the method's parameters unchanged,
  which would have failed once the game ran.

- RES-1: the advanced corpus client stopped on every version while Mixin prepared Lattice's config (Axiom's and
  Flashback's config library): its plugin reads Minecraft's `/version.json` through its own class, which on NeoForge
  looks only in the mod's own module, while Fabric's unnamed modules see the whole class path. A Fabric mod's
  `Class.getResource(AsStream)` calls now go through Fabricated's `ClassResources`, which asks the class loader too when
  the module has no such file. The test mod checks it on every version.
- SHADOW-1: Server Translations shadows the captured `val$codec` of vanilla's anonymous `EncoderCache$2`, which NeoForge's
  1.21.11 build names otherwise. Pre-flight looked the field up through the class's supertypes, one of which (a
  DataFixerUpper interface) it has no bytes of, so it couldn't tell, and the mixin stopped the 1.21.11 advanced corpus
  server (run 385). A shadowed field is now looked for in the target class only, as Mixin does, and one of a captured
  variable is pointed at the only captured field of its type, as accessors of them already were.
- CORPUS-15: GlitchCore's client render helper mixin uses Fabric API's client rendering module, which a dedicated
  server doesn't load, so GlitchCore was disabled on every corpus server (run 385), and Biomes O' Plenty with it. A mod
  only for the other side no longer counts as one that isn't loading: on Fabric it isn't there either, and a mixin
  using it is in a class only that side loads.
- REMAP-2: ReplayMod adds some of its mixin configs to Mixin itself instead of listing them in its metadata; on 1.21.11
  their refmaps weren't remapped and still named intermediary classes, which stopped the advanced corpus client (run on
  `b0f3606`). Refmaps of the mixin configs at a jar's root are now remapped, listed or not.
- REQ-1: pre-flight took an injection point found in any of an injector's target methods as enough, while Mixin counts
  the injections in all of them against `require`. FrozenLib wraps a call in two methods with `require = 2`, and
  NeoForge's 1.21.11 build moved it out of one, which stopped the 1.21.11 advanced corpus (run on `b0f3606`).
  Pre-flight now counts them. LAMBDA-2: an injector at a call NeoForge's build moved into a lambda of the method
  (here an `Optional` callback) gets the lambda added to its methods, so FrozenLib's hook applies there.
- LEAVE-2: an interface mixin with only handlers (no accessor, invoker or shadow) counts as self-contained, so one that
  can't apply is left out instead of disabling its mod (owo-lib's debug hooks into DataFixerUpper on 26.2).
- OBF-1: on 26.x, a mod whose mixins name intermediary classes (a build for 1.21.11 or older) is disabled with the
  build to install: Modrinth lists Do a Barrel Roll's 1.21.11 build for 26.2, which crashed the 26.2 advanced corpus
  client (run on `b871cd5`).
- PACK-1: a pack repository's sources stay mutable for NeoForge's pack finders when a Fabric mod replaced them with
  an immutable set, as vanilla has them: FrozenLib's resource pack API does, which crashed the 26.1.2 advanced corpus
  client in `Minecraft`'s constructor (run on `b871cd5`). The test mod checks it on every version.
- PACK-3: a Fabric mod's built-in packs take Fabric API's known-pack identity (namespace `vanilla`, the pack's id, the
  mod's version). Without one, the registry entries a built-in pack adds were experimental, and creating or loading a
  world with them asked for a confirmation that Fabric never shows. The test mod checks its built-in pack's damage type
  is stable.
- PACK-2: a Fabric mod's built-in packs are read with translation's changed files over the jar's, so DATA-1 reaches
  them too (Tectonic's worldgen modifiers are in its built-in pack). The test mod checks a damage type under
  `neoforge:false` in its own data and in its built-in pack on every version.
- DATA-1: a Fabric jar's data files lose their `neoforge:conditions`, which Fabric never reads: Tectonic's name a
  condition type only its NeoForge build registers, which stopped the 1.21.11 advanced corpus server (run on `b871cd5`).
  The Fabric build's own `fabric:load_conditions` still decide.
- DATAGEN-1: Fabric API's data generation module loads (from the player's Fabric API jar, as on Fabric): Wover's block
  and item entrypoints load its tag providers at startup and failed without it, so BetterEnd and BetterNether registered
  nothing and the 26.2 and 26.3 advanced corpus servers stopped loading their data (run on `b871cd5`). Its hooks act
  only when the `fabric-api.datagen` property is set. Its tag appender mixins, which add removal methods NeoForge's tag
  appenders already have, and on 26.3 its loot sub-provider mixins are left out (data generation only).
  Fabricated's native registry sync gained upstream's `DynamicRegistriesImpl.FABRIC_DYNAMIC_REGISTRY_KEYS`, which
  the module's dynamic registry provider reads: without it the linkage check disabled the module (run on `3e39947`).
- ENUM-5: an enum mixin into one of NeoForge's extensible enums that its enum extension file can't carry (a name not
  starting with the mod's id, a constant with a body of its own) becomes an ordinary mixin adding the constants to the
  enum's values from its class initializer, as mods' own NeoForge builds do; FML refuses only enum mixins. A constant's
  body becomes a delegate class where the enum forwards the overridden method to one (Wilder Wild's tundra grass colour).
  UNVERIFIED in the game until the advanced corpus runs.
- ENUM-4 (reverted): letting enum mixins into NeoForge's extensible enums through to Mixin, on the reading that NeoForge
  didn't refuse them, crashed the 26.2 and 26.3 advanced corpus at startup on Wilder Wild's: FML's
  `FMLMixinFeatureValidator` refuses them (run on `b0f3606`). Such a mixin disables its mod again.
- Run on `fad7762` (this PR): CI green; RES-1 and BIOME-1 pass on 26.3; FrozenLib and Wilder Wild load on the 26.3
  advanced client (DELEGATE-1, ENUM-4). The advanced corpus still stopped before reaching a world, for three new
  reasons, each fixed here:
  - LOADER-1: FrozenLib's mixin plugin injects its entrypoints into Fabric Loader's internal storage, and its code
    names internal classes Fabricated lacked, which stopped 26.2 and 26.3 at startup. The classes now exist, with no
    instance to reach, so FrozenLib's reflective lookup fails as it plans for and it runs its entrypoints itself.
  - AT-1: one mod's access widener made `InstrumentItem.getInstrument` final (Fabric's implicit final for an accessible
    private method) and another's extended it; NeoForge refuses the conflict, which stopped 1.21.11. That implicit final
    isn't written any more, so the lines merge to Fabric's result.
  - REG-3: Wover creates its registries through vanilla's `BuiltInRegistries`, and registers entries in vanilla ones,
    while NeoForge processes its data pack registry event, after NeoForge froze them, which stopped 26.1.2. A frozen
    built-in registry written to then is opened: the root until NeoForge's registration ends, as it is for
    `FabricRegistryBuilder`; any other registry before NeoForge's registration events, which open and freeze every
    registry themselves. The test mod checks both, from where Wover writes (run on `b0f3606` showed the root part
    working, then Wover's next write).
- CI prints the causes of a server or client crash report (a mod loading crash's issues are below its description).
- The translation schema is bumped (28): translations cached by a build before PR #51 are made again.

Run 384 also showed, still open: Moonlight's reload listener on 26.1.2 (CORPUS-16), and on 26.3 the advanced corpus
server stopping on BIOME-1 as well.

## 2026-10-21 (pass after PR #50): more Fabric mods load, and run

**Plan.** The corpus showed one mixin NeoForge's code can't take disabling a whole mod, and with it every mod that
needs it. Load those mods without what can't apply where nothing else depends on it, then check what the mods that
now load do as the game runs, with deep-hook mods in a corpus of their own.

- LEAVE-1: a failure in a self-contained mixin (no interface added to its target, no accessor or invoker, so nothing
  outside it calls into it) no longer disables the mod. Only the failing injectors are left out when the mixin adds
  no fields of its own; the whole mixin goes when it does, as its injectors may share them. A mixin the mod's own code
  calls into still disables the mod, as do enum mixins into NeoForge's extensible enums. The report lists what was
  left out in its own section, the mod's row counts it, and the log names those mods at startup. Run 379, with whole
  mixins left out: the corpus disabled 2 or 3 mods per version (owo, Friends and Foes, and Farmer's Delight
  Refabricated on 1.21.11, whose enum extensions need a newer Mixin), down from 7 to 10 on run 377. Balm, Waystones,
  JEI, No Chat Reports, Moonlight, YUNG's mods, Comforts, Expandability and codecui loaded, and every gate passed.
- SCAN-1: Fabric mods find their package directories while their entrypoints run. YUNG's API scans its own package
  with Reflections to find what it registers, which starts from the package's directory; NeoForge's class loader finds
  only files (read in FML's source), so the scan found nothing and the 26.1.2 corpus client crashed loading
  registries once LEAVE-1 let YUNG's API load (run 379). The thread's context class loader now also finds the Fabric
  mods' directories. Core's tests cover finding them; the test mod scans one of its packages as Reflections does.
  Run 381: every version passed the new gate, and YUNG's mods no longer stopped the 26.1.2 client.
- Moonlight's 26.1.2 Fabric build reads `Minecraft.getInstance()` in its main entrypoint, which runs before
  `Minecraft` exists on NeoForge (CORPUS-16, open): its entrypoint is marked as failed, and on run 381 its reload
  listener, finding its setup never ran, then stopped the 26.1.2 corpus client.
- ENUM-3: an enum mixin whose constants are built from values computed when the class loads (a registered object, a
  static array) becomes a NeoForge enum extension too: the arguments come from a method Fabricated generates next to
  the mod's mixins, which runs the mixin's code for them when NeoForge adds the constant, in suppliers where NeoForge
  reserves the mixin's constructor for one taking them. That is what still kept Friends and Foes from loading on
  every version. Core's tests define the generated classes and call them as NeoForge's loader does. Run 382: Friends
  and Foes loaded on every version. Loading, it showed two more problems: MIX-1 below, and on 26.3 Fabric API's own
  biome module, which writes a field NeoForge keeps private when a mod adds a spawn (BIOME-1, open: world creation
  crashed).
- MIX-1: Fabric's Mixin declares the injection points of `@Redirect`, `@ModifyArg`, `@ModifyArgs` and
  `@ModifyVariable` as arrays, and MixinExtras 0.5.3 on NeoForge 1.21.11 reads a `@Redirect`'s as one annotation: the
  1.21.11 corpus client crashed on Friends and Foes' (run 382). An array of one is now rewritten as that point. Run
  383 still crashed: the `@Redirect` is in a mixin Friends and Foes' plugin adds only when it finds mc-runtime-test
  (CI's client driver), and the mixins a plugin adds were checked but not repaired. They now get the same repairs
  (`PipelineTest.mixinsAPluginAddsGetTheRepairsOfListedOnes`).
- VER-1: a Fabric jar whose version doesn't start with a digit stopped the launch, as NeoForge's loader refuses such
  a version: every advanced corpus run of run 381 stopped at startup on a library FancyMenu nests
  (`animated-gif-lib-1.7`). It is now written as `0+<version>`.
- LOOT-2: Fabric's loot table handlers run for one table at a time. NeoForge fires its loot event on parallel
  workers, where Farmer's Delight builds a tag that REI's mixin isn't safe for: the 26.3 corpus client crashed
  loading registries on run 381 (upstream's own hook runs in that parallel parse too, read in its source).
- CI: an advanced corpus of Fabric mods with deep hooks (world generation, gameplay systems, camera, sound, replays,
  server tools) runs on a server and a client of its own; run 381 fetched 35 to 45 of them per version, and its
  pre-flight disabled Carpet (Brigadier is a library NeoForge loads without mixin support), JourneyMap (an accessor
  of a method the game has), FrozenLib with Wilder Wild (a captured local NeoForge's registry lacks) and, on 1.21.11,
  Biomes O' Plenty and Emotecraft. WorldEdit's jar is a NeoForge mod too and is out of that list. Each corpus log gets
  a digest of its errors with the first stack of the most frequent (`ci/log-digest.py`), which found the stacks of
  both crashes above; REI's "Failed to fill display" errors (CORPUS-17) come without one.

## 2026-10-20 (pass after PR #49): renderer and deep-hook mods

**Plan.** Find out why CI failed on `main` after PR #49, then broaden which mods load, renderer-changing and
deep-hook mods first, keeping facts about other people's mods in data. Where a mod can't run on NeoForge, the report
says why and what to install instead.

- `main`'s failure (run 368, the plain 26.1.2 client): the client launcher stopped with status 255 before the game
  wrote a log, on code whose other clients passed. Run 365's plain 1.21.11 client failure left no readable log
  either. The smoke script now launches once more when the launcher stops before the game starts, and the CI
  summary prints the launcher's last lines whenever a run has no game log.
- Compatibility-plan entries can say what to do instead (`suggestion`). Essential's Fabric builds are refused with
  the reason: its loader is a stub that downloads Essential and injects it through Fabric Loader internals. malilib
  and WTHIT entries name their NeoForge builds.
- The linkage check covers mods' references to Fabric Loader, against the classes Fabricated provides. A missing
  one is a warning, and never drops a Fabric API module.
- CORPUS-15 is fixed: a mod is disabled when a required mixin without a plugin calls code of a Fabric mod that
  isn't loading. The report names that mod, instead of Mixin crashing at class load. Core's unit tests cover it.
- CI: corpus runs list every disabled mod with its reason, and any Fabric Loader internals a mod reaches for. A
  new informational run puts Fabric addons of Sodium (Sodium Extra, Reese's Sodium Options) next to Sodium for
  NeoForge on 26.x.
- Fabric's renderer API on 1.21.11 has the NeoForge-aware defaults 26.x has: level-aware parts, NeoForge's
  ambient occlusion, and the colours and normals of NeoForge's quads. Run 370 stopped at the 1.21.11 build (the
  vendored `TriState` stub also needed its `BooleanFunction`); run 371 passed on all four versions, the new 1.21.11 checks included.
- On 1.21.11, everywhere NeoForge collects a model's parts outside the chunk sections it compiles, a Fabric model's
  parts are now made from the quads it emits, one part per render layer, keeping what NeoForge's quads carry. Moving
  blocks, the breaking overlay, blocks drawn as entities, NeoForge's translucent outline pass, other mods and Sodium
  for NeoForge see Fabric models (CI checks the parts, a falling block and Sodium; the other callers are where
  NeoForge's code collects parts). That replaces this pass's earlier moving-block mixin. The test mod's Fabric models
  are now plain models with no parts of their own, as Fabric mods write them, so the check that NeoForge's parts of
  one hold its quads (baked colour kept) can only pass through the conversion (run 372: 1 part, 6 quads).
- Sodium for NeoForge 1.21.11 says in its metadata that it contains a Fabric renderer its NeoForge build doesn't
  ship (read in its 1.21.11 source), so Indigo stood down and Fabric's renderer API had none (run 372: no parts under
  Sodium). Once the client initializers ran, Fabricated now registers Indigo's renderer when none registered. Run
  374: under Sodium for NeoForge 1.21.11, the test block and the multipart part with it were meshed in Sodium's own
  section level.
- The 1.21.11 checks for the breaking overlay and the moving block now tell what is drawn by the game's frames on
  the stack, as the level a caller passes doesn't: 1.21.11 hands the overlay a `BlockBreakingRenderState` (run 376),
  a moving block's render state, and collects a moving block's parts with the client level. So the moving block line
  of runs 371 and 372 came from the breaking overlay, and the falling block itself went unchecked until now. A first
  stack check also matched its own method name (run 374).

## 2026-10-20 (pass after PR #48): generalizing

**Plan.** First features and fixes, generalized wherever a rule can replace a case: what a mod declares, its
mixins and its custom values decide what Fabricated does, and the facts about other people's mods that can't be
derived stay data (`compat-plan.json`, `interop.json`). Then a last phase of cleanup, refactoring, performance and
security review in the same pass.

- Custom values reach NeoForge mods where they read them, and the entrypoint conventions are data (CONV-1). Core's
  187 unit tests pass, among them one reading the generated `mods.toml` with NeoForge's parser.
- Results of the run on `main` after PR #48 (run 359) and of run 360 on `f9ec04e`: every gate passed on all four
  versions. With malilib and WTHIT out (CORPUS-13), the corpus clients reach their worlds again. Pre-flight disabled
  six mods on 1.21.11 and five on 26.3; the summary now prints their reasons in full. One was generically repairable:
  resourcefullib's wrapper of a record constructor NeoForge gave a component (PRE-10), whose handler also takes a
  `@Local` (PRE-11). The others need NeoForge builds: Balm and JEI (CORPUS-3), Friends and Foes (its wrapped
  `Mob.checkSpawnRules` and `checkSpawnObstruction` calls are one NeoForge hook there, and it adds constants to
  `MobCategory` and `Raid$RaiderType`, extensible enums NeoForge doesn't let mixins change), No Chat Reports (a mixin
  into authlib, a library NeoForge loads without mixin support).
- An enum mixin into a named enum translates when its names already start with the mod's id (ENUM-2).
- Fabric's renderer API loads on 1.21.11 (M5): its plan leaves out the upstream mixins NeoForge's build conflicts with,
  Fabricated gives the model baker's sprite getter its sprite finders (upstream's mixin reads captured-variable fields
  NeoForge's recompiled game names differently: it takes them from the constructor's arguments instead, told apart by
  atlas), and Fabric block models, alone and in vanilla composites, are drawn in chunk sections. Run 365 logged both
  checks on 1.21.11 (now a gate); the corpus client there no longer crashes on Continuity's mixin. 1.21.11's renderer
  mixin config is empty, as the shared `mods.toml` declares it for the renderer API (run 364 stopped in pre-loading).
- Bridges pass a handler's MixinExtras sugar on (PRE-11), so resourcefullib's wrapper is repaired at last. A review of
  this pass's changes found two defects, both fixed: non-finite custom numbers broke the generated `mods.toml`
  (TOML-1), and a model class naming a missing type crashed chunk compilation (FRAPI-4). CORPUS-15 is recorded open.
- Run 366 on `1e8d1dd`: every gate passed on all four versions. resourcefullib loads on 26.3 (PRE-11), the 1.21.11
  corpus client reaches its world, and Fabric models are meshed under Sodium and Iris on 26.x. Run 365's failure of the
  plain 1.21.11 client didn't recur on the same code for that client; its log had scrolled out of reach, so the CI
  summary now repeats that client's failed checks and errors.

## 2026-10-21: item storages bridged, Fabric fluids get fluid types, shader pack evidence

**Summary.**
- Storages in items are bridged: a NeoForge machine fills a Fabric mod's tank item through
  `Capabilities.Fluid.ITEM`, a Fabric machine a NeoForge mod's through `FluidStorage.ITEM`, each item changed through
  the other side's access to where it is (`AccessItemContext`, `ContextItemAccess`). That crosses back in one
  transaction (the handler calls the access), which the transaction mirrors couldn't do, so they now stand for each
  other: a NeoForge transaction opened for a Fabric one takes a borrowed snapshot in `FabricTransactions`, and a
  Fabric transaction opened for a NeoForge one gets no mirror in `NeoTransactions`. The documented limitation (a
  storage using one on the other side in the same transaction) is gone with it.
- Each side of the storage and energy bridges answers for its own mods' content, told apart by namespace (XFER-1):
  NeoForge's capabilities for Fabric mods' blocks and items come from Fabric's whole lookups, fallbacks included, and
  Fabric's lookups fall back to NeoForge's capabilities for NeoForge mods' blocks and items. Neither side asks the
  other back, so the guard against it is gone, and NeoForge code no longer runs Fabric's item lookup for every
  NeoForge mod's item it inspects. The test mod's NeoForge-side content moved to a namespace of its own, and its
  Fabric energy block offers its energy through a fallback.
- Energy with Team Reborn's library (`EnergyBridge`), loaded only when a Fabric mod brings it; compiled against
  never-packaged stand-ins of its API (`integrationstubs`), its lookups found by id.
- `/fabricated why <mod>` (one mod's outcome and suggested fix) and `/fabricated disable|enable <mod>` (its entry in
  `config/fabricated.json`, for the next launch, its other settings kept; comments in the file are not). CI: the test mod runs them from the
  server console and reads the config back.
- The corpus gains Fabric tech mods (Modern Industrialization, Tech Reborn), for the transfer and energy bridges.
- Fabric mods' fluids get NeoForge fluid types (FLUID-1, found by the corpus): one per family, registered, its
  name, light, temperature, viscosity and bucket sounds read from Fabric's `FluidVariantAttributes`, how entities
  behave in it from the fluid's tags as vanilla does (`minecraft:water` makes it water to them; any other leaves
  them alone). Living entities move through a fluid that isn't water as through air, where NeoForge would leave them
  hanging (26.2 and later) or move them as in lava (1.21.11). On 1.21.11, whose renderer and `FluidVariantRendering`
  read textures from the type's client extensions, those come from the fluid's Fabric render handler, water's
  without one. `FluidFlowEvents.ALLOW` (26.2+) now reaches Fabric fluids too, which have types to hook. CI: the test
  mod registers a fluid of each kind, checks that both of a family's fluids share one registered type, its light and
  name, and which is water-like, places one in the world, and checks that a pig falls through a column of it.
- Pre-flight checks `@WrapMethod` handlers' parameters against the method they wrap (PRE-6, a crash of the 26.2
  Polyfrost client): a mismatch disables the mod with the reason instead of crashing the game.
- Pre-flight repairs an injector at a call NeoForge's patches give one more argument (PRE-7, ShulkerBoxTooltip):
  the injection point moves to the overload, and a handler that takes the call's arguments gets a bridge leaving the
  added one out (and, for `@WrapOperation`, putting it back for the original call). Injectors in a named `@Group`
  are left to their group, by every repair (PRE-7's first version moved one of Iris's alternatives), and require
  nothing on their own (PRE-8), as in Mixin.
- Results of the dispatched run on `ae39988` (run 351): all versions green. ShulkerBoxTooltip loads on every version;
  the corpus clients reach their worlds with 6 mods disabled on 1.21.11, 6 on 26.1.2, 5 on 26.2 and 3 on 26.3. The
  26.2 Polyfrost client no longer crashes on Polydium (PRE-6). The informational 26.2 client with the Fabric builds of
  Sodium and Iris crashed on Iris's `MixinLevelRenderer` group (fixed in the next commit, above).
- Fabric's configuration-phase `DISCONNECT` events fire on the server and the client (NET-1).
- A jar whose service file names a provider class it doesn't have no longer stops the game from starting (PKG-4,
  found by the widened corpus: spark's): the file is left out of its module, with a report note.
- A broken accessor or invoker is left out alone, so its interface still applies and the mod's casts to it work
  (PRE-9; malilib's crashed the 1.21.11 corpus client with its whole interface left out). Failing the mod instead,
  tried first, disabled OneConfig, Iris's Fabric build and adventure-platform-fabric.
- A reload listener a mod registers from its mixin into `Minecraft`'s constructor, before NeoForge's event, is added
  through that event instead of stopping the game (RELOAD-2, found by the widened corpus).
- Results of the dispatched run on `ae2eee1` (run 355): every gate passed on all four versions. The corpus got past
  FML's module scan with spark's two service files left out. The 1.21.11 corpus client then crashed on malilib's
  accessor (PRE-9, fixed in the next commit), and the 26.x clients and servers stopped in FML's loader on Zoomify's
  universal jar, a NeoForge mod too that needs Kotlin for Forge (CORPUS-12: taken out of the corpus).
- Results of the dispatched run on `fbc4d06` (run 356): every gate passed on all four versions. The corpus servers
  ran; the corpus clients stopped at "Initializing game" on a reload listener registered before NeoForge's event
  (RELOAD-2). Failing a mod over a broken accessor (PRE-9's first form) disabled OneConfig (and with it PolyPlus and
  Polydium), Iris's Fabric build and adventure-platform-fabric, and the Polyfrost client crashed starting its server
  ("No platform-specific hooks found for adventure platform"); both are reworked in the next commit. Iris loaded the
  shader pack on 26.1.2 and 26.3.
- Results of the dispatched run on `fab3e29` (run 357): every gate passed on all four versions, the early reload
  listener check included. The Polyfrost clients reached their worlds again, and Iris's Fabric build loaded and
  meshed terrain on 26.x. Iris loaded the shader pack on 26.1.2 and 26.2; the 26.3 shader step ended after 7 seconds
  without the line (why is UNVERIFIED). The corpus servers ran; every corpus client got past RELOAD-2 and then
  crashed on malilib's accessor, which malilib calls while the game starts (CORPUS-13: malilib, Tweakeroo, MiniHUD
  and WTHIT taken out of the corpus).
- Results of the dispatched run on `61d0b0c` (run 353): every gate passed on all four versions, the configuration
  disconnect check included. The informational corpus server and clients stopped at FML's module scan on every
  version (PKG-4, fixed in the next commit).
- The mod corpus gains 24 popular Fabric mods (libraries, interface, rendering, performance and content), so its
  runs show more of what fails.
- The energy check takes Team Reborn's library from Tech Reborn's or Modern Industrialization's jar
  (`ci/nested-jar.py`) where the library has no build of its own on Modrinth.
- Results of the dispatched run on `cbe5511` (run 350, XFER-1): all versions green. The energy check ran and passed
  on 26.1.2, 26.2 and 26.3, with the library taken from Tech Reborn's jar (6.0.5, 6.1.1, 6.2.0); Modrinth has no build
  of it for 1.21.11, of its own or nested. Every corpus client reached its world; pre-flight disabled 7 mods on
  1.21.11 (owo, JEI, Farmer's Delight, Continuity, Balm, ShulkerBoxTooltip, and one the summary cuts off), 7 on
  26.1.2 (Moonlight, CodecUI, ShulkerBoxTooltip, Balm, Comforts, owo, and one cut off), 6 on 26.2 (ShulkerBoxTooltip,
  Balm and Waystones, owo, JEI, Comforts) and 4 on 26.3 (ShulkerBoxTooltip, JEI, Balm and Waystones). The 26.2 corpus client no longer
  crashes on a Fabric fluid (FLUID-1). The 26.2 Polyfrost client crashed on Polydium's `@WrapMethod` (PRE-6, fixed in
  the next commit).
- Results of the dispatched run on `9621e53`: all versions green. Iris logged `Using shaderpack: fabricated-test` on
  26.1.2, 26.2 and 26.3, with every Fabric renderer check passing under the pack. The transfer check (item and fluid
  cells both ways) and the commands check pass on all four versions. The energy check ran nowhere: Modrinth has no
  build of Team Reborn's library for any of them. The 26.2 corpus client crashed on a Fabric fluid (FLUID-1).
- Results of pull request #47 on `4e9542e`: all versions green. With `BlockStateModelDefaultsMixin` gone, the renderer
  API checks on 26.x pass (the bridges declare its two methods). On 1.21.11 the corpus disables the same 7 mods as
  before, so checking mixins into other Fabric mods there disabled none that worked. The new run with Sodium, Iris
  and a shader pack passes every Fabric renderer check on 26.3; whether Iris loaded the pack is UNVERIFIED (the job
  log tool reaches only the log's last lines, which the summary step fills): the summary now prints Iris's lines.

## 2026-10-21 (late, 7): one way to resolve conflicting defaults

**Summary.**
- Results of pull request #46 on `d3a8e49`: all versions green. On 1.21.11 the model loading API loads again, its
  wrapper models' `emitQuads` calls listed as linkage warnings, the "Fabric model loading API (1.21.11)" check
  passes, and the corpus client reaches its world (7 mods disabled by pre-flight, as before: Balm, Waystones,
  ShulkerBoxTooltip, owo, Continuity, JEI, Farmer's Delight). The 26.3 corpus report of the run before (`89311cd`)
  shows Entity Culling's bridge, and that client reached its world (CORPUS-11).
- `BlockStateModelDefaultsMixin` is gone: it declared NeoForge's `createGeometryKey` and `particleMaterial` on
  `BlockStateModel` by hand, where Fabric API's renderer adds `FabricBlockStateModel`'s defaults of both. The
  translation finds both pairs (the 26.3 report listed them) and `DefaultBridgeProcessor` declares them the same way.

**Verification.** Core: 175 tests pass. The removed mixin's methods are what the bridges declare (`Owner.super` of
NeoForge's `BlockStateModelExtension`); CI's renderer API checks on 26.x call them on Fabric models, and a missing
declaration crashes there (`IncompatibleClassChangeError`), as it did before the mixin existed. CI: see the pull
request.

## 2026-10-21 (late, 6): conflicting default methods an added interface brings (CORPUS-11)

**Summary.**
- Results of pull request #45 on `cd0a119`: all versions green. FML accepts the enum extension file, Farmer's Delight
  loads on 26.3 and the corpus client's player joins its world (ENUM-1 works). The POLY-1 regression check passes in
  every client run.
- CORPUS-11: Entity Culling 1.11.3's interface mixin gives `BlockEntityRenderer` a second default
  `getRenderBoundingBox`, beside NeoForge's, and the game crashed on the first renderer declaring neither. Translation
  now finds such defaults, for mixins' interfaces and class tweakers' injections, and a class processor declares each
  on its target after Mixin applies, where no mixin declared it, calling NeoForge's default.

- CI on `5a3c446`: green, and the 26.3 corpus client reached its world with Farmer's Delight and Entity Culling, but no
  bridge was reported: the game class index read only Minecraft's jar, not NeoForge's, where its extension interfaces
  are. It now reads NeoForge's jar after Minecraft's.
- CI on `57027f6`: red. With the bridges found, declaring them before Mixin made Fabricated's own
  `BlockStateModelDefaultsMixin` fail (it declares two of them, Mixin won't overwrite without `@Overwrite`), and every
  client stopped. They are now declared after Mixin, only where no mixin declared the method.
- CI on `89311cd`: the 26.x versions green. The 26.3 corpus report shows Entity Culling's bridge
  (`BlockEntityRenderer` gets `getRenderBoundingBox`, calling `IBlockEntityRendererExtension`'s default) and the
  client reached its world; it also found the two `BlockStateModel` pairs Fabricated's own mixin declares. 1.21.11 red:
  with NeoForge's classes in the index, the linkage check now resolves methods of patched game classes through
  NeoForge's extension interfaces and could tell the model loading API's wrapper models call a missing `emitQuads` (the
  renderer API's, which its plan loads it without and NeoForge never calls), so it disabled the module and Lootr and
  Traveler's Backpack lost their models. A Fabric API module planned without a dependency is no longer disabled for
  such calls; they stay linkage warnings.

**Verification.** Core: 175 tests pass, among them `DefaultBridgeTest` (a bridge for an interface and a class target;
none for an abstract method, another descriptor, a subinterface of NeoForge's, a target declaring the method, an
absent target) and a pipeline test (an interface mixin's bridge, kept in the cache), and the refused-mods test now
covers bridges. A pipeline test covers the linkage rule (a module planned without the renderer API keeps a call
of its `emitQuads`; another module calling it is disabled), and fails without the change. Entity Culling's history has the mixin (`723866e`) and its removal (`7eb3d3f`). NeoForge injects
`IBlockEntityRendererExtension` into `BlockEntityRenderer` (its `injected-interfaces.json`), a direct superinterface,
as `Owner.super` requires. The class processor's bridge builds only in CI. CI: see the pull request.

## 2026-10-21 (late, 5): NeoForge enum extensions from enum mixins (ENUM-1), a POLY-1 regression test

**Summary.**
- Results of pull request #44 on `f10c484`: all versions green; the 26.3 corpus client reaches its world with Farmer's
  Delight disabled for its enum mixin (CORPUS-10 holds), and the 1.21.11 dedicated server passes the `TAGS_LOADED`
  check.
- ENUM-1: an enum mixin that only adds constants to one of NeoForge's extensible enums becomes the mod's NeoForge enum
  extension file, named in its generated `neoforge.mods.toml`, when NeoForge can take each constant (its name starts
  with the mod's id; a constructor NeoForge allows; constant arguments). Other such mixins still disable their mod.
- POLY-1 regression test: the test mod replaces the server's player list as the Polyfrost stack does, and a smoke
  check reads Fabricated's warning. The POLY-1 diagnostics (the integrated server's pause inputs, the player list's
  placement and removal logs, the mixin lists) are removed.

- CI on `74e82a0`: FML refused the first enum extension file (its `enum` is an internal name, not a descriptor) and stopped
  the 26.3 corpus client while loading; fixed. Enums NeoForge marks indexed or named are not translated.

**Verification.** Core: 171 tests pass, among them the enum extension unit tests (entries, the file's format, and six
cases NeoForge can't take) and a pipeline test (the mod loads with its file and the toml key, its other mixins kept;
a mod whose constant takes a computed argument stays disabled). FML's `EnumPrototype` and `RuntimeEnumExtender` were
read for the format and its rules (the name prefix, `@ReservedConstructor`). The workflow YAML parses and the smoke
scripts pass `bash -n`. CI: see the pull request.

## 2026-10-21 (late, 4): Polyfrost reaches its world (POLY-1), item components before tags loaded (CORPUS-9)

**Summary.**
- Results of pull request #43 on `6f6ae41`: the 26.3 corpus client's crash comes from Jade's Fabric build building an
  item stack in Fabric's `TAGS_LOADED`, which the 26.x bridge fired before NeoForge binds the items' default components;
  the Polyfrost clients' integrated server counts the player while its list returns none, and pauses.
- CORPUS-9: `TAGS_LOADED` after a data load fires once the items' default components are bound, as upstream (26.x).
  The dedicated server's smoke test builds an item stack in it, which found that 1.21.11 never fired it for a data load
  (NeoForge's event there carries a lookup provider, which the bridge skipped): it now fires where upstream fires it.
  On `38082b8` the 26.x servers pass the check and the 26.3 corpus client gets past world creation.
- POLY-1 fixed: NeoForge's `PlayerList.getPlayers()` returns a view made when the list is constructed, so a mixin
  replacing the list left it empty. `getPlayers()` now follows the list in the field. On `38082b8` the Polyfrost
  clients reach their world on 26.3 and 1.21.11 and pass every check.
- CORPUS-10: an enum mixin adding constants to one of NeoForge's extensible enums now disables its mod even when the
  config has a plugin (Farmer's Delight crashed the 26.3 corpus client's server). ENUM-1 plans translating such mixins.
- CI: both player counts, whether each integrated server tick ended paused, and the mixins applied to the integrated
  server and the player list.
- COMPAT-2 (won't fix): the unformatted `[Fabricated] {0} [[...]]` lines are NeoForge's logging (its dedicated server,
  and its 1.21.11 client); 26.x clients and the warnings screen format them.

**Verification.** Core: 168 tests pass; the new pre-flight test fails without the change (the finding was `LEFT_OUT`).
The workflow YAML parses and the server smoke script passes `bash -n`. NeoForge's 26.1, 26.2 and 26.3 branches post
`TagsUpdatedEvent.ServerDataLoad` and then `DefaultDataComponentsBoundEvent(false, false)` in that order, on the same
thread, from `updateComponentsAndStaticRegistryTags`; the client posts its `TagsUpdatedEvent` after
`RegistryDataCollector` has bound the components. NeoForge 1.21.11's `TagsUpdatedEvent` for a data load carries
`registryLookup`, a lookup provider; upstream's 1.21.11 mixin keeps the registries from `ReloadableServerResources`'
constructor. NeoForge's 1.21.11, 26.1, 26.2 and 26.3 branches all patch `getPlayers()` to return `playersView`, an
unmodifiable view initialised from `players` with the list. CI on `38082b8`: 26.1.2, 26.2 and 26.3 green; 1.21.11 red
only on the new `TAGS_LOADED` check (fixed in this push).

## 2026-10-21 (late, 3): the integrated server never ticks

**Summary.**
- Results of pull request #42 on `320123c`: CORPUS-8 holds. The 1.21.11 corpus client reaches its world with 7 Fabric
  mods disabled (listed as warnings); the 26.3 corpus client gets past loading and crashes on an item stack built before
  item components are bound (CORPUS-9). POLY-1: the integrated server places the player and still never ticks; half a
  minute later its list is empty without a removal.
- CI: which server and player list each POLY-1 line is about, the integrated server's pause inputs at each tick, and
  more frames of each `Caused by` in crash reports.
- COMPAT-2 (cosmetic, open): 1.21.11's FML shows Fabricated's warnings with their placeholder unformatted.

**Verification.** The workflow YAML parses. The test mod's new mixins build only in CI; the diagnostics injectors not
every version may have are optional (`require = 0`). CI: see the pull request.

## 2026-10-21 (late, 2): where the player goes missing, warnings that stop CI clients

**Summary.**
- Results of pull request #41 on `7f3550f`: CORPUS-7 holds (the 1.21.11 corpus disables Continuity before launch,
  naming the renderer API class its mixin uses). The thread dumps now have the game's threads. POLY-1: the integrated
  server never ticked and has no player while the client is in its world. The 26.x corpus clients are stopped by
  mc-runtime-test at NeoForge's warnings screen (CORPUS-8).
- CORPUS-8: CI runs with extra mods keep NeoForge's loading warnings off the screen; the summary prints them.
- CI: the test mod logs the player's way into the integrated server and out of it.

**Verification.** The workflow YAML parses and the shell script passes `bash -n`. CI: see the pull request.

## 2026-10-21 (late): mixins that need an unsupported module, POLY-1 narrowed

**Summary.**
- Results of pull request #40 on `d581ead`: CORPUS-6 holds (the 1.21.11 gate passes: a Fabric-format model file is
  read, and the baked extra models reach the model manager). The 1.21.11 corpus client now gets past model loading and
  crashes on Continuity's renderer API mixin instead (CORPUS-7, fixed here). The Polyfrost clients have no overlay,
  aren't paused and have no chunk at all (POLY-1: the overlay hypothesis is ruled out). The 26.3 corpus client fails
  to read NeoForge's own model files ("zip file closed") during model loading, then closes FML; its shutdown line did
  not print.
- CORPUS-7: pre-flight disables a mod whose mixin uses a class only an unsupported Fabric API module has.
- PRE-5: the classes a mixin uses are collected from its code and annotations too.
- CI: the next POLY-1 diagnostics (packet rate, the integrated server's view, the game JVM's thread dump), the shutdown
  line written to the process's own output, and who calls `Minecraft.stop()`, with its stack.

**Verification.** `:core:test` (167 tests) passes, with `PipelineTest.aMixinUsingAnUnsupportedModuleFailsItsMod`. The
workflow YAML parses and the shell script passes `bash -n`. CI: see the pull request.

## 2026-10-21 (even later): model loading on 1.21.11, thread dumps by SIGQUIT

**Summary.**
- Results of pull request #39 on `e1e19c9`: the 1.21.11 Polyfrost client now reaches its world too, and waits there for
  its chunk as the 26.3 one does (POLY-1). The thread dump section stayed empty: jstack can't attach to the game.
- CORPUS-6: Fabric API's model loading module loads on 1.21.11, without the renderer API (`dropDependencies` in the
  plan), with the bridge 26.x uses for its extra models and Fabric's model formats, now shared. On `e1e19c9` the 1.21.11
  corpus showed exactly the failure this fixes: the client entrypoints of Continuity, Lootr and Traveler's Backpack
  could not find model loading classes, and Continuity's `AtlasManager` mixin then crashed the client.
  On the first CI run of this change every 1.21.11 client with Fabric API crashed: upstream's hook handing the baked
  extra models to the model manager finds no local of their type at the end of NeoForge's `ModelManager.apply`. It is
  left out on 1.21.11, and Fabricated hands them over from NeoForge's bake event call.
- CI: the thread dump before the timeout is taken with SIGQUIT. For a client that ends without reaching a world, the
  test mod's shutdown hook prints which thread ended the game and from where (the 26.x corpus clients close FML right
  after model loading with no error).
- CORPUS-1: a translated Fabric mod's `pack.mcmeta` loses the sections only NeoForge reads, as on Fabric, so the
  corpus no longer logs errors for Terralith's and Lithostitched's NeoForge overlays.
- CI: half a minute into its world, the test mod logs the client's overlay (with its reload's progress), whether it
  is paused, and whether its chunk and any others arrived. Hypothesis for POLY-1 (UNVERIFIED): the integrated server
  stops while the client is paused, and an overlay pauses it with no screen open. Polydium's `MixinHideReloadOverlay`
  keeps a reload's `LoadingOverlay`, hidden, until the reload is done, so a reload that never finishes would leave the
  player waiting for a chunk the server never sends.

**Verification.** `:core:test` (166 tests) passes, with `PipelineTest.aModuleLoadsWithoutTheDependenciesItsPlanDrops` and
`TranslateHelpersTest.packMetadataLosesOnlyNeoForgeSections`.
The workflow YAML parses; the shell script passes `bash -n`; the summary's new awk was run on a sample. The Minecraft
modules build in CI only: see the pull request, including the new 1.21.11 gate "Fabric model loading API".

## 2026-10-21 (later still): where the Polyfrost world stalls

**Summary.**
- Results of pull request #38 on `039fd37`: with Polydium's marker, no prompt opens; the 26.3 client waits in its world
  for its chunk, which never arrives (POLY-1).
- CI: the summary prints the render and server threads near the timeout, or the start of the thread dump when it has
  neither.

**Verification.** The workflow YAML parses, and the summary's new lines were run, as parsed, on sample dumps (with both
threads, and with a jstack error only). CI: see the pull request.

## 2026-10-21 (later): Polyfrost reaches a world

**Summary.**
- Results of pull request #37 on `97bb819`: with ROOT-1, OneConfig's client entrypoint runs, and the 26.3 Polyfrost
  client reaches a world, where Polydium asks whether to switch to Vulkan. The world test waits for no screen to be open,
  so the run ended at its timeout.
- CI: Polydium's marker is created before the Polyfrost run, as after a player answered its prompt (POLY-1).

**Verification.** The workflow YAML parses. CI: see the pull request.

## 2026-10-21: every mod has a root

**Summary.**
- Results of pull request #36 on `6c17ffa`: "late vanilla reload listener OK" passes on all four versions, and the
  1.21.11 Polyfrost client no longer crashes on RELOAD-1. Every version then fails in OneConfig's list of mods, with
  the frames that name it.
- ROOT-1: built-in mods and nested NeoForge mods have a root path, as every mod has on Fabric.

**Verification.** Core: `./gradlew -Pfabricated.coreOnly=true build` green locally, with a new `PipelineTest` case.
CI: see the pull request.

## 2026-10-20 (night, latest): late reload listeners

**Summary.**
- Results of pull request #35 on `8ca959a`: the summary names each Polyfrost client's stop. 1.21.11 crashed on
  RELOAD-1; on all versions OneConfig's client entrypoint throws `NoSuchElementException` (POLY-1), and on 26.x the game
  then stops by itself. The 1.21.11 corpus client crashes on CORPUS-6.
- RELOAD-1: a reload listener registered the vanilla way after NeoForge sorted them is added last instead of throwing.
- CI: each first error of a client that reached no world comes with its exception's first frames.

**Verification.** The workflow YAML parses and the summary's awk was run, as parsed, on a sample log. Client check "late
vanilla reload listener OK". CI: see the pull request.

## 2026-10-20 (night, later): prefixed shadows on obfuscated versions

**Summary.**
- Results of pull request #33 on `cf41167`: on 26.1.2 and 26.3 the Polyfrost run disables no jar and no client crashes
  (NATIVE-1 and ADV-1 fixed). The report confirms Skiko's runtime jars sit beside `skiko-awt`.
- REMAP-1: a `@Shadow` with a prefix (`shadow$comp_925`) is remapped on 1.21.11; adventure's shared jar failed
  pre-flight on it. On `5b42545` it loads, and the 1.21.11 Polyfrost run disables only Fabric API's model loading
  module.
- POLY-1 (open): no Polyfrost client reaches a world yet; the summary now prints what stopped each one. The 26.x
  corpus clients reach no world either on `5b42545` (their logs end after model loading, without a crash report),
  which the same output will explain.
- CI: the summary prints the last log lines of a client that reached no world, and its render thread near the timeout
  (POLY-1).

**Verification.** Core: `./gradlew -Pfabricated.coreOnly=true build` green locally, with a new `RemapTest` case. CI:
see the pull request.

## 2026-10-20 (night): native libraries of jars without classes, mixin configs of nested jars

**Summary.**
- PKG-2 (pull request #31) and PKG-3 (#32): MixinSquared's Fabric jar loads beside OneConfig's copy of its common
  classes. On `b2b91e8` the Polyfrost run disables 1 jar (ADV-1) and both clients get to "Initializing game".
- NATIVE-1: the root files of a nested jar without classes are served by the modules beside it too, as Skiko needs
  for its native library. The Polyfrost summary prints which modules serve them.
- ADV-1: a mixin config a mod declares but its nested jar holds is applied by that jar (adventure-platform-fabric).

**Verification.** Core: `./gradlew -Pfabricated.coreOnly=true build` green locally, with new `PipelineTest` and `CandidateScannerTest` cases. CI:
see the pull request.

## 2026-10-20 (later): split packages, registries for client initializers, review fixes

After pull request #28, from its last CI runs and an independent review of its diff.

**Summary.**
- PKG-1: a package split between Fabric jars (Kotlin and Compose libraries, OneConfig's modules, MixinSquared) is
  served by one module instead of disabling the later jar. Found by the Polyfrost CI run, where Polydium then
  crashed on its MixinSquared selector.
- REG-2: the registries are open while Fabric client initializers run, as Fabric API leaves them; Xaero's Minimap
  stopped the corpus clients. Likely CORPUS-2's cause too.
- Review fixes: PRE-3 (a cached pre-flight result outlived the install of a mod it couldn't check), PRE-4, DISC-2,
  CFG-3, and the baked colour gate (FRAPI-2b). One `MixinPreflight` constructor, one constant for Fabricated's mod id.
- CI: the plugin hosts' builds are pinned per version and the run is a gate; the test mod's field-reference Jade
  entry is now valid on Fabric (Jade's Fabric build in the corpus failed on it).
- Results on `72f5472` (pull request #29): the corpus clients run through and Xaero's World Map reaches a world
  (CORPUS-2 fixed by REG-2); the Polyfrost run disables 3 jars instead of 18. Then PLAT-1: night-config's JSON
  module was taken for the platform's. The CI summary now prints each crash's description and errors.

**Verification.** Core: `./gradlew -Pfabricated.coreOnly=true build` green locally, with new tests (`PackageGuardTest`,
split packages and a target installed later in `PipelineTest`, javac's names in `MixinPreflightTest`). CI: see the pull
request.

## 2026-10-20: rendering-pipeline track, R3, plugins for recipe viewers, audit

Pull request #28. `docs/progress.md` became this roadmap.

**Summary.**
- The rendering-pipeline track above, from source research and CI's first run of Sodium's and Iris's Fabric builds
  (`loadUnsupported`, a new config option): both load and reach a world on 26.2, then Sodium crashed on its first
  block quad. Fixed generically (SODIUM-1, a pre-flight repair), along with FRAPI-2.
- R3: pre-flight checks mixins into Fabricated's Fabric API and installed NeoForge mods (nested ones too); the cache
  keeps the fingerprints of the classes it read and translates again when one changes.
- Plugins for JEI, EMI, REI and Jade reach their NeoForge builds; Jade's per-mod settings too.
- A code audit: REG-1 (P0 on current NeoForge 26.3 builds) fixed, with a CI run on the newest NeoForge build; JVM
  errors no longer swallowed in three places; duplication and stale docs removed. No dead code found in core.
- Fabric's start-up order: language adapters are created before any Fabric mod's mixin plugin loads (PolyPlus and
  Polydium rely on it). Pre-flight also checks mixins into other Fabric mods on 26.x, stops judging members another
  mod's mixin may add (PRE-2), notes `skipMixins` entries that name nothing (CFG-1), and only looks up well-formed
  class names.
- CI: gates for FRAPI-2 and the constructor repair; informational runs with OneConfig and PolyPlus, and with Xaero's
  World Map alone so the rest of the corpus reaches a world (CORPUS-2).

**Verification.** Core: `./gradlew -Pfabricated.coreOnly=true build` green locally, with new unit tests
(`InstalledClassesTest`, `PluginAnnotationsTest`, pre-flight of installed-mod targets, the bridge repair,
cache invalidation in `PipelineTest`, nested classes in `NestedNeoForgeJarsTest`). CI on `dbdff1d`: all versions green,
the Fabric Sodium/Iris run as described. CI on the later commits: see the pull request.

## 2026-10-19 (night): Fabric model formats (M4), and renderer mods (Sodium, Iris)

Pull request #23 (merged as `1ebfc5b`): M4. Pull request #24: renderer mods.

**Summary.** Fabric's custom model formats now work next to NeoForge's (M4: MODEL-1 and MODEL-2 fixed), and a new
pre-flight repair points an injection at a call NeoForge's code makes through a subtype (Lithostitched loads). For
renderer mods, the research (Sodium `dev`/26.2/26.1.2/1.21.11, Iris, Forgified Fabric API, NeoForge, FML) found that
Sodium for NeoForge already ships its own Fabric renderer API implementation and switches it on whenever
`fabric_renderer_api_v1` is a loaded mod, which Fabricated plus Fabric API gives it. Fabric block models are then
meshed by Sodium itself, so no Sodium-specific code is needed in Fabricated. What broke on that path is fixed:

- **DISC-1**: NeoForge mods nested in jars (jar-in-jar) were invisible to Fabric code (Sodium's mod is nested in a
  service jar). `NestedNeoForgeJars` and `NeoForgeMods` read them.
- **IND-1**: NeoForge `modproperties` weren't visible to Fabric code, so Indigo didn't stand down for Sodium's
  renderer. They are now Fabric custom values, and `fabric:provides` ids are present (Sodium provides Indium).
- **FRAPI-1**: upstream's `emitQuads` defaults drop the level, the model data and NeoForge's ambient occlusion when
  Fabric's renderer draws a NeoForge model, which under Sodium is every model. `FrapiDefaults` has the
  NeoForge-aware defaults, as Forgified Fabric API does.

Sodium's and Iris's Fabric builds are now refused with a message naming their NeoForge builds, and a Fabric mod's
Sodium integration (its options page, its overrides of Sodium's mixin options) is written where Sodium for NeoForge
reads it.

**Verification.** Core: 144 tests, 0 failures (local). The loader's TOML reading was compiled against night-config
3.8.0 and run on Sodium's real `neoforge.mods.toml`. CI on `08e9a5f` (#23's head): all four versions green. In the
26.3 corpus run Lithostitched loads (the subtype repair applies to `PendingRegistrationMixin#loadFromResource`), and
Traveler's Backpack's "Expected BackpackDynamicModel" errors are gone (four "Missing FluidModel" errors remain, see
CORPUS-5). CI on `75e5867`: the renderer gate's new check, a NeoForge `DelegateBlockStateModel` inside a Fabric
model getting the chunk section's level, passes on 26.1.2, 26.2 and 26.3.
CI on `7fe52ed` ran Sodium and Iris for NeoForge from Modrinth with Fabric API and the renderer API test mod (26.1.2:
Sodium 0.9.2, Iris 1.11.4; 26.2: Sodium 0.9.2, Iris 1.11.4; 26.3: Sodium 0.9.3-beta.1, Iris 1.11.7). On 26.1.2 and 26.3
every check passes: Indigo stands down ("Different rendering plugin detected"), Sodium meshes the Fabric test model on
its chunk builder thread (the level is Sodium's `LevelSlice`), the NeoForge model inside it gets that level, and the
falling block and the breaking overlay are drawn through Sodium's renderer. On 26.2 every check but the falling block
passed: the test dropped it from a fixed offset beside the player, and in that world (blocks placed at y=74) it likely
never fell into view before the client quit, six seconds after the blocks were placed. The test now drops each copy
down a cleared column beside the test block, onto a support at eye level, whatever the terrain.

## 2026-10-19 (later): Fabric models as moving blocks, in the breaking overlay and inside vanilla models

Pull request #22 (base `main` at `b7ff2a8`, after #21 merged). Roadmap items M2 and M3.

**Summary.** Fabric block models are now drawn everywhere NeoForge draws blocks, except outlines: chunk sections
(M1), moving blocks pushed by pistons or falling, and the breaking overlay (M2). A vanilla multipart or weighted model
with a Fabric model among its parts goes through Fabric's renderer as a whole (M3). Only those blocks take Fabric's
path; every other block keeps NeoForge's. `FabricTerrain` became `FabricBlockRendering`, still the only class naming
the renderer API's types. On 26.1.2, upstream's `@Overwrite` of the breaking renderer (every model through Fabric's
renderer) is left out in favour of the same hook as on 26.2 and 26.3.

**Verification.** CI run 246 (`1596fff`): all four versions green. The 26.x gate now requires four lines, logged by
the test models: `frapi terrain OK` and `frapi nested terrain OK` (section worker threads), `frapi moving block OK`
(a falling copy of the test block) and `frapi breaking OK` (the server sends breaking progress), on 26.1.2, 26.2 and
26.3. On 26.1.2 the breaking overlay hands the model the air block state, as NeoForge's own code there does (and as
upstream's replacement did); 26.2 and 26.3 hand it the block's state. The same run shows `08aff28`'s constructor
repair also applying to a corpus mod: Lithium's `EntityCollisionContextMixin#initVars`.

## 2026-10-19: audit, fixes, and Fabric's renderer API in the world

Branch `claude/great-ramanujan-9lcl5m`, pull request #21 (base `main` at `6664f72`).

**Summary.** A full audit of the loader, core and Minecraft-facing code for faults that only show in production
(threading, leaks across world switches, mixin fragility, swallowed exceptions, Windows file system behaviour,
memory). Fifteen defects are fixed (one P1, seven P2, seven P3). Eleven smaller or unconfirmed ones are deferred
with reasons. No P0 (crash on a normal launch, data loss) was found. Fabric's renderer API now draws Fabric block models into
NeoForge's chunk meshes on 26.x. That work found a P1: Fabric's model-loading modifiers never ran on NeoForge 26.x,
because of how Mixin picks a constructor. The architecture map, FRAPI design and rules, and mixin conventions are
in `claude.md`. The inventory of every mixin is in `MIXINS.md`.

**Verification.** `./gradlew -Pfabricated.coreOnly=true build`: 150 tests, 0 failures (local). The
Minecraft modules, server and client runs are verified by CI on every push (see `claude.md`, *Building and
verifying*). Run 233 (`e0c5ffa`): every version green except the new renderer API gate on 26.x. Its cause is fixed in
`08aff28`. Runs 236 and 237 (`3211d56`, every code change in this session): all four versions pass every gate,
including the renderer API gate on 26.1.2, 26.2 and 26.3.

