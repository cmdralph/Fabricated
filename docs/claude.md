# Fabricated: engineering memory

This file is the starting point for anyone (human or agent) working on Fabricated. **Read it first, then
[`roadmap.md`](roadmap.md)** (what comes next, and what is open). It holds the architecture map, the rules the
code follows and the commands to run before committing. [`README.md`](README.md) says which document holds what and
when it changes. The longer design documents remain the reference for details:
[`ARCHITECTURE.md`](ARCHITECTURE.md) (pipeline, isolation, caching, security), [`RESEARCH.md`](RESEARCH.md) (verified
facts about NeoForge, FML and Fabric), [`COMPATIBILITY.md`](COMPATIBILITY.md) (what works, per version and module),
[`API.md`](API.md) (Fabricated's public API), [`CHANGELOG.md`](CHANGELOG.md) (what changed and how it was
verified), [`PORTING.md`](PORTING.md) (the 1.20.1 and Forge evaluation and the porting record) and
[`../CONTRIBUTING.md`](../CONTRIBUTING.md) (layout, build, adding a version).

## Working rules

- **Branches** (`roadmap.md`, *Branches*): each platform is on its own branch, with the same folder structure. `main`
  holds the shared code (`core`, `api`, `fabric-loader-api`, `loader/common`, `mc/shared`, `mc/mc.gradle`, the code
  both Forge platforms share, the shared CI scripts and the documents) and NeoForge (`loader/neoforge`, `mc/neoforge`,
  `ci/neoforge`). `forge` adds Minecraft Forge 52 for 1.21.1 and Forge 61 to 67 (`mc/forge`, `ci/forge`),
  `forge-legacy` Forge 43 for 1.19.2 (in beta) and Forge 47 for 1.20.1 (`mc/forge-legacy`, `ci/forge-legacy`); both
  build the discovery services in `main`'s `loader/forge-shared`. Work on `main` goes from `claude/dev`, Forge work from
  `claude/dev-forge` or `claude/dev-forge-legacy` (cut from the platform branch), one pull request per task, its full
  matrix green. Shared changes land on `main` first and reach the platform branches only through
  `scripts/sync-platform-branch.sh`: it merges `main` into a working branch made from the platform branch, keeping its
  own platform and leaving NeoForge's out, and that branch's pull request is squash-merged like every other, with a
  title that starts as the script's commit does (`chore: sync <platform> with main`), by which the next sync finds the
  last one. Code is never copied across branches. A platform branch is never merged into `main` or into a working
  branch for it: it would bring its platform along, and a second merge base, which GitHub reports as a conflict and on
  which no CI runs. Before a release every platform branch is synced with `main`. 1.20.1 targets Forge 47.4, and modern
  Forge builds with ForgeGradle (`RESEARCH.md` §8).
- **Shared modules stay Java 17** (`RESEARCH.md` §8, D2): `core`, `api` and `fabric-loader-api` compile
  their main code with `release = 17`, so the build rejects what 1.19.2's and 1.20.1's Java 17 can't load. Not
  available there: a `List`'s `getFirst`/`getLast`/`removeFirst`/`addFirst` (Java 21's sequenced collections: use
  `get(0)`, `get(size() - 1)`, `remove(0)`, `add(0, e)`; a `Deque`'s and ASM's `InsnList`'s own methods are fine),
  `switch` with type patterns (use an `instanceof` chain), record patterns, and an `instanceof` pattern of the
  expression's own type (use a null check). Tests and `loader/neoforge` stay at Java 21; `loader/common` keeps to
  Java 17 too, as `forge-legacy` compiles it there (checked on 2026-10-25 with `javac --release 17` against the shared
  modules' jars).
- **Verify, never assume.** A Minecraft, NeoForge, FML or Fabric API class, method or field is used only after
  reading it: in this repository, in the NeoForge sources for that line (`neoforged/NeoForge` branches `1.21.1`,
  `1.21.11`, `26.1.x`, `26.2.x`, `26.3.x`, `26.4.x`; the Minecraft code NeoForge changes is in `patches/`), in Forge's
  (`MinecraftForge/MinecraftForge` branches `1.19.2`, `1.20.1`, `1.21.1`, `1.21.11`, `26.1.2`, `26.2`, `26.3`, `26.4`), or in
  the Fabric API sources at the tag this version's plan names (`fabricApiVersion` in `mc/<platform>/<version>/src/fabricated/resources/META-INF/fabricated/fabric-api-plan.json`).
  Signatures differ between versions (Fabric's renderer API changed between 26.2 and 26.3, for example). Anything
  that can't be checked is marked `UNVERIFIED` in `roadmap.md`.
- **Behaviour changes only fix a proven defect.** The commit message names the file, the failure and why tests
  missed it.
- **Commits batch a concern, not a file:** related changes (a fix with its tests
  and docs, a round of core bytecode work, the CI changes of a pass) go in one commit, made once they are done and
  checked, not after each edit. The subject is a strict Conventional Commit, `type(scope): summary` (`fix(preflight):`,
  `feat(core):`, `fix(security):`, `ci:`, `docs:`); the body says why, and for a fix, why the tests missed it.
- **No placeholders** in merged code (`CONTRIBUTING.md`): an unsupported feature is reported in
  `fabric-bridge-report.txt`, `COMPATIBILITY.md` and `roadmap.md`, not stubbed.
- **Pull requests are merged once CI is green on their final commit:** drive the PR to green, squash-merge it (every
  pull request, sync pull requests included) with a title that is a Conventional Commit summarising the pull request,
  then continue on the working branch. Never force-push or reset a branch without the owner's say.
- **Local first, one pull request per task:** verify locally (the `coreOnly`
  build, the touched version's jars and test mods, a local server smoke where it helps: *Building and verifying*),
  commit in logical steps and push in batches. Each push gets the unit tests and CI's fast job (one touched version on
  a server). The full matrix runs once a task is done, on its pull request into `main`, `forge` or `forge-legacy`, and
  before a release; by hand (`workflow_dispatch`, with `extended` for the extended runs) only when a task needs that
  evidence. Never push just to see CI, and no polishing rounds: cleanup is a task of its own.
- **Lightweight and readable over clever.** No abstraction without a second user, no dead code, no duplicated
  utilities. A refactor must measurably reduce coupling or duplication.

## Building and verifying

| What | Command | Where it runs |
|---|---|---|
| Minecraft-independent modules and all unit tests | `./gradlew -Pfabricated.coreOnly=true build` | anywhere (Maven Central only) |
| One version's jar and the test mods | `ci/build.sh <platform> <minecraft>` (`./gradlew :mc:neoforge-26.1.2:fabricatedJar :mc:neoforge-26.1.2:testmods` on NeoForge; the tasks are in `ci/<platform>/platform.sh`) | needs `maven.neoforged.net`, Mojang and `maven.fabricmc.net` |
| A Forge platform's version | on that platform's branch (`forge`, `forge-legacy`), the same way | needs the platform's maven and Mojang |
| Everything on NeoForge | `./gradlew build` | same |
| A real server with the test mods, checked | `ci/smoke-server.sh <platform> <minecraft> <loader version> <work dir>` (on the game's Java) | locally or CI |
| A real client with the test mods, checked | `ci/smoke-client.sh` (same arguments) | CI; locally with Xvfb and Mesa |
| A version's part of CI's runs, or some of its runs | `ci/smoke.sh <platform> <minecraft> <server\|client\|mods\|corpus> [<run>...]` (`ci/runs.tsv`) | same |
| CI's own scripts and manifests | `python3 -B -m unittest discover -s ci -p 'test_*.py'` | anywhere |

**Local builds.** The cloud container reaches `maven.neoforged.net`, `maven.minecraftforge.net`, Mojang and
`maven.fabricmc.net` (checked on 2026-10-27; a session whose network policy blocks them can run only the `coreOnly`
build). Every version builds locally, and a server smoke runs locally on the game's Java (`/root/.gradle/jdks` holds
17 and 25, `/usr/lib/jvm` 21). NeoForge's builds compile against the game as NeoForge's installer patches it
(`disableRecompilation` in `mc/platform-neoforge.gradle`), as CI always did: ModDevGradle recompiles the decompiled
game unless `CI=true`, which fails on 26.2 and later (NeoForge's access transformer line for the anonymous class
`HolderSet$1` doesn't reach its sources). `compileJava` doesn't check mixin targets or injection points: those fail when the game applies
them, which a server or client run shows. A pull request changing documentation alone (`docs/`, `*.md`) runs no CI,
and a push of it runs only the unit tests.

**CI** (`.github/workflows/ci.yml`, one workflow, the same on every branch). Its plan job (`ci/plan.py`) reads the
version folders the branch holds (`mc/<platform>/<version>/gradle.properties`) and what the change touched: a version's
own folder touches that version, a platform's folders (`mc/<platform>`, `loader/<platform>`, `ci/<platform>`; the
`forge-shared` ones both Forge platforms) its versions, anything else but documentation and the release every version.
- A push to a working branch gets the unit tests and, beside them, the fast job: one touched version built and booted
  on a server with the test mods (the version whose folder alone changed, else the newest). Both stand down while the
  branch has an open pull request into `main`, `forge` or `forge-legacy`, whose full matrix runs on each push.
- The full matrix runs on pull requests into those branches (the versions they touch), by hand (`workflow_dispatch`,
  with `extended`) and when the release workflow calls it (`workflow_call` with the commit's `ref`: every version, each
  jar uploaded as `jar-<platform>-<minecraft>`).
- A push to `main`, `forge` or `forge-legacy` (a merge) builds what it changed and fills the caches.

The full matrix builds each version once (`ci/build.sh`, with the tasks its platform's adapter `ci/<platform>/platform.sh`
names) and runs its game runs (`ci/runs.tsv`) in parts, each a job of its own (`ci/smoke.sh`): `server`, `client`,
`mods` (other people's mods) and with `extended` `corpus`. The harness, `ci/smoke-server.sh` and
`ci/smoke-client.sh`, is every platform's; the adapter installs and launches its loader. Each run is checked against
the manifest `ci/checks.tsv` by `ci/check-log.py`, which prints PASS, FAIL or SKIP per check (a test mod check that
another mod's module answers logs `<check> SKIPPED: <why>`) and adds the run to a JSON summary, uploaded as
`checks-<platform>-<minecraft>-<part>`. A check gates where its row says and its run's `gates` admit it (`all`, `own`:
only the checks naming the run, `none`: informational); an informational run becomes a gate once it held on two
extended runs in a row (CI-1). A platform or version a check doesn't apply to has its reason in the row's `why_not`,
which the support matrix shows. A version's CI pins are in its folder: the loader in `gradle.properties`, Fabric API in
its `fabric-api-plan.json`, the plugin hosts, the Sodium and Iris pairs and Sodium with its Fabric addons in
`ci_plugin_hosts`, `ci_renderers`, `ci_fabric_renderers` and `ci_sodium_addons`. The caches: Gradle's home per version, keyed by the build files (setup-gradle); each loader
version's server and client install; the pinned downloads (Fabric API, the pinned Modrinth builds but the Sodium addons',
HeadlessMC, mc-runtime-test). Only pushes to the base branches write them, everything else reads them, and the release builds
from an empty Gradle home.

**What CI proves, per version** (`ci/runs.tsv`, `ci/checks.tsv`):
1. Unit tests (core, fabric-loader-api, api), CI's own scripts and the mixin inventory.
2. A real dedicated server with the test mods (every check gates), with the official Fabric API jar, with stand-ins
   for the mods Fabricated shares a game with, refusing Sinytra Connector and a second Fabricated jar, and leaving out a
   mixin that failed as Mixin applied it, with the diagnostics block naming it in the log, the crash report and the
   next report; and Fabricated alone, no test mod and no other mod, which starts with discovery finding nothing
   (`server-alone`, CI-20).
3. A real client, started headlessly with HeadlessMC, that joins a singleplayer world with the test mods, then with
   Fabric API and the renderer API test mod: Fabric block models drawn in chunk sections (also inside a vanilla
   multipart model), as moving blocks and with the breaking overlay, Fabric's and the platform's model formats, and
   Fabric API's client modules (gates).
4. Other people's mods: on NeoForge Sodium and Iris, Continuity and the recipe viewers' plugins on every run; with
   `extended`, the difficult mods' Fabric builds on every platform (gates, CI-1), and the mod corpora and the test
   mods on the newest and on the oldest loader build the jar accepts (`server-newest`, `server-oldest`, CI-20;
   informational).

## Architecture

### How a Fabric mod reaches NeoForge at runtime

FML's discovery calls Fabricated's `FabricCandidateLocator` (registered through `META-INF/services` in the
`loader` source set), which claims every jar in `mods/` that has a `fabric.mod.json` and no
`neoforge.mods.toml`. `FabricDependencyLocator` then runs core's `Pipeline` over all candidates at once. The jar
goes through `SafeArchive`, its metadata is parsed, and the dependency graph and the Fabric API module plan are
resolved. Each surviving mod is then translated: remapped from intermediary to Mojang names on 1.21.1 and 1.21.11
(identity on 26.x), its mixins checked against NeoForge's patched game bytecode by pre-flight, and its access widener
turned into an access transformer. A mixin pre-flight finds Mixin would stop the game on is left out when the mod's own code can't
depend on it (self-contained: no interface it adds, no accessor or invoker), and the mod loads without it (only the
failing injector when the mixin adds no fields its injectors could share); otherwise the mod is disabled with the
reason (LEAVE-1, `MixinPreflight.Context`). A cached overlay is generated holding `neoforge.mods.toml` with `modLoader="fabricated"`.
FML loads the jar plus overlay as an ordinary mod file, applies the access transformers and mixin configs itself,
and hands each mod to `FabricLanguageLoader`, which makes a `FabricModContainer` and adds to the mod's scan data the
annotations other mods' NeoForge builds look for plugins by (JEI, EMI, REI, Jade: core's `Interop`, from the mod's
entrypoints and the data file `interop.json`). The overlay's `mods.toml` also carries the mod's custom values, where
NeoForge mods read them (mod properties, and namespaced ones as file and entry keys too). Fabricated's in-game mod
(`FabricatedMod`) then runs the Fabric entrypoints. `main` runs on the first `RegisterEvent` after the attribute
registry's (registries are open then). `client` runs in `Minecraft`'s constructor (`MinecraftEntrypointsMixin`), and
`server` after `main` on a dedicated server. When a Fabric mod calls the Fabric API, the call goes either to a
module Fabricated vendors and bridges to NeoForge events ("native", `mc/neoforge/<version>/src/fabricapi` plus the bridges in
`mc/neoforge/common*`) or to the module's upstream code from the player's Fabric API jar ("pass-through"), whose mixins
passed pre-flight. Calls to the Fabric Loader API go to core's `FabricLoaderRuntime`.

Fabric code also sees NeoForge's own mods, as built-in mod containers (`NeoForgeMods`, loader): the ones NeoForge
found, and the ones nested in their files (jar-in-jar). Every NeoForge dependency locator is handed the same root
files, so the nested mods NeoForge's jar-in-jar locator adds are invisible to Fabricated's locator, however late it
runs; their `mods.toml` are read in place by core's `NestedNeoForgeJars` instead (Sodium for NeoForge nests its mod
in a service jar). A NeoForge mod's `modproperties` become its Fabric custom values, and the ids its `fabric:provides`
property lists are present too. That is how NeoForge mods speak to Fabric code: Sodium's
`fabric-renderer-api-v1:contains_renderer` makes Indigo stand down, and it provides `indium`. Of two copies of a
NeoForge mod the newest counts. The Fabric builds of mods that only work as their NeoForge build (Sodium, Iris) are
disabled with a message naming it, and a Fabric build that can't run next to a NeoForge mod (Iris's next to Sodium
for NeoForge) is refused even on request: both are data, core's `compat-plan.json` (`CompatPlan`), never a branch on
a mod id in code. The classes of those jars (and of Fabricated's
own Fabric API, and on 26.x the other Fabric mods' jars) are core's `InstalledClasses`: pre-flight checks a Fabric
mixin into one of them as it checks one into the game, and the cache entry keeps the SHA-256 of each installed class it read, so updating that NeoForge mod
translates the Fabric mod again (`ModTranslator.installedUnchanged`). The game's own files (`minecraft`, `neoforge`)
are not among them, so pre-flight of mixins into the game is unchanged by what else is installed.

### Modules and the dependency graph

```
fabric-loader-api   (Fabric Loader's public API, Apache-2.0; no deps)
api                 (Fabricated's public API for NeoForge mods; no deps)
core  ──api──► fabric-loader-api, api       (pure Java, release 17; compileOnly ASM)
mc/neoforge/<version>        (one Gradle project per Minecraft version, MDG)
  ├─ source set loader  = loader/common + loader/neoforge ──► core   (FML SPI only; early-services class loader)
  ├─ source set main    = in-game NeoForge mod  ──compileOnly──► loader output, core
  │     sources: mc/neoforge/<version>/src/main/java + mc/neoforge/<version>/src/fabricapi/java (vendored native Fabric API modules)
  │              + the folders the version's `shared_sources` lists: mc/neoforge/common (all; renamed for 1.21.1 and 26.4),
  │                mc/neoforge/common121 (1.21.1, 1.21.11), mc/neoforge/common12111 (1.21.11, 26.x), mc/neoforge/common26 (26.x),
  │                mc/neoforge/common26early (26.1.2, 26.2), mc/neoforge/common26late (26.2 and later), mc/neoforge/common263
  │                (26.3 and later), and what 26.4 doesn't compile: mc/neoforge/commonto263 (1.21.1 to 26.3), common12111to263, common26to263
  │     compileOnly: the jars of the plan's pass-through Fabric API modules (typed calls), in Mojang's names: as
  │       published on 26.x, remapped from Intermediary's by core's remapper on 1.21.1 and 1.21.11 (remapFabricApi)
  ├─ source sets testmod, testmodbroken, testmodfrapi  ──compileOnly──► Fabric API (all its modules), fabric-loader-api, api
  │     sources: the groups of mc/shared whose names say they serve the version (by Minecraft version, for every
  │       platform), and the platform's half (TestPlatform, FrapiPlatform, its own hooks' checks) in its folders
  └─ fabricatedJar = loader classes + core + fabric-loader-api + api + META-INF/fabricated/game-mod.jar (main)
```

**Illegal edges: none.** Checked: `core`, `api` and `fabric-loader-api` have no Minecraft, NeoForge or FML
dependency (their `build.gradle` files list only `fabric-loader-api`, `api`, ASM and JUnit), nothing depends on a
`mc/*` project, and there are no cycles. `loader` sees FML only (`gameDependencies(sourceSets.loader)`, from
`mc/platform-neoforge.gradle`, gives it the game too, but it references FML SPI types only, so it runs before the game
exists); `loader/common` names no loader types at all, so another platform's branch reuses it. The in-game mod
reaches `loader` and `core` through NeoForge's parent class loader at runtime (`compileOnly`), never the reverse.

`api/` is Fabricated's own small public API (see `API.md`), not a re-implementation of Fabric API: those are the
vendored modules in `mc/neoforge/<version>/src/fabricapi` and the bridges in `mc/neoforge/common*`.

### The version seam

| Seam | How | Type-safe? |
|---|---|---|
| Which code a version gets | Gradle source directories (the version's `shared_sources` property, read by `mc/mc.gradle`): each version compiles only its own and the shared folders it lists, under `mc/<platform>/` or, for an entry with a slash, from the repository root (`mc/forge-shared`: what the Forge versions compile as it is, with its version groups) | compile-time |
| Which loader a version builds for | The folder its project is in, `mc/<platform>/<version>` (`neoforge`, `forge` or `forge-legacy`): `mc/platform-<platform>.gradle` (build plugin, mod descriptor, `gameDependencies`) and the discovery services next to `loader/common`: `loader/neoforge`, or `loader/forge-shared` for both Forge platforms, each with the variant the version's `loader_variant` names (NeoForge's `fml` or `modlauncher`, Forge's `modern` or `fml47`, `mc/mc.gradle`). A branch holds its own platform's folders (`main` NeoForge's); `-Pfabricated.platforms` picks among them (all it holds by default) | compile-time |
| Discovery services → FML | `META-INF/services` in the `loader` source set: `IModFileCandidateLocator`, `IDependencyLocator`, `IModLanguageLoader`, `ClassProcessor` | compile-time against FML SPI |
| Version facts → core | `META-INF/fabricated/version.properties` (generated: Minecraft version, namespace, Mixin versions) and `fabric-api-plan.json` (data, per version) | data, validated when parsed |
| Discovery → in-game mod | `FabricatedState.get()` (a `volatile` static in `loader`, published once discovery ends) | compile-time |
| In-game mod → pass-through Fabric API modules | 26.x renderer API: typed calls, compiled against the module's own jar, in classes loaded only when the module is (`FabricBlockRendering`). Model loading formats: the same (`FabricModelFormats`, shared). Every pass-through module's jar is a compile dependency, remapped to Mojang's names on 1.21.x (`mc/mc.gradle`). Other modules, by `Class.forName` + `MethodHandle`s: `HudBridge`, `ScreenRenderBridge`, `FabricSoundStreams`, `FabricResourceConditions` (shared), `PictureInPictureBridge`, `FabricExtraModels` (shared), `HudRenderCallbackBridge`, `FabricFluidTint` (1.21.11), `FabricAdvancementReload` (26.3) | typed / reflective |
| Fabric mods → Fabricated | mixins and class tweakers, applied by FML; Fabric's injected interfaces added by `FabricClassProcessor` at class load | bytecode |

### Mixins

All Fabricated-owned mixin configs use `"required": true` and `"defaultRequire": 1`, so a missing target or injection
point fails at startup, in CI. Five injections set `require = 0` on purpose, each with a fallback:
`MinecraftEntrypointsMixin` (client entrypoints before `Thread.currentThread()`, with a `TAIL` fallback),
`MinecraftStartedMixin` (`CLIENT_STARTED` as `run()` starts, else on the first client tick),
`ChunkGeneratorFeaturesMixin` (only needed while NeoForge's `refreshFeaturesPerStep` exists), 26.2's and 26.3's
`ScreenEffectParticleMixin` (only needed while NeoForge asks a model's particle sprite there without the level), and 1.21.1's
`GuiVanillaStacksMixin` (Fabric mods' HUD layer hooks run as NeoForge adds vanilla's first stack to its HUD, else as
`Gui`'s constructor ends, the report naming the layers they added, which aren't drawn then). The full inventory (target, injector, point and versions of every mixin) is in [`MIXINS.md`](MIXINS.md).

### Threading model

| Thread | Fabricated code that runs there |
|---|---|
| FML discovery (early services; may be a worker pool) | `FabricCandidateLocator`, `FabricDependencyLocator` → core `Pipeline` (translates mods with `parallelStream()`), `TranslationCache` |
| Any class-loading thread | `FabricClassTransforms`, called by `FabricClassProcessor` and `DefaultBridgeProcessor` (FML 10 to 12) or `FabricClassTransformer` (1.21.1); it only reads `FabricatedState`'s discovery result |
| Mod construction / mod-bus events | `FabricatedMod`, native module registration, entrypoints (`main` on the first `RegisterEvent`) |
| Render thread | client entrypoints (in `Minecraft`'s constructor), HUD/screen bridges, client networking handlers, moving blocks and the breaking overlay (`MovingBlockRenderMixin`, `BlockBreakingRenderMixin` → `FabricBlockRendering`, with their own per-thread renderer and emitter) |
| **Chunk-section compile workers (several at once)** | `SectionCompilerMixin` → `FabricBlockRendering` for every block: the decision is a `ClassValue` (and, for a vanilla multipart or weighted model, a field of the model, written once with the same answer by any thread); the Fabric renderer and emitter are per thread (`ThreadLocal`); nothing else shared is mutated |
| Any thread that collects a block's parts (1.21.11: Sodium's chunk builders, the render thread) | NeoForge's level-aware `collectParts` → `FabricBlockRendering.collectParts` for a Fabric model: the decision is the same `ClassValue`; the mesh it emits into and the models being collected are per thread (`ThreadLocal`); the block atlas's sprite finder is Fabric API's, safely published |
| Resource reload executors | reload listeners of native modules (`fabric-resource-loader-v1`), model discovery (`ModelManagerExtraModelsMixin`) |
| Server thread | lifecycle, entity, interaction, loot, transfer and networking bridges |

## Fabric's renderer API (FRAPI)

### What exists, per version (verified against Fabric API sources)

| | 1.21.11 (0.141.6) | 26.1.2 (0.155.3) | 26.2 (0.161.0) | 26.3 and 26.4 (0.169.4) |
|---|---|---|---|---|
| `fabric-renderer-api-v1` | pass-through (its mixins NeoForge's code can't take left out, M5) | pass-through | pass-through | pass-through |
| `fabric-renderer-indigo` (the renderer) | pass-through | pass-through | pass-through | pass-through |
| Fabric models in the **world** (chunk meshing) | **yes**, 1.21.11's `FabricBlockRendering` | **yes**, `FabricBlockRendering` | **yes** | **yes** |
| Fabric models as **parts** of a vanilla multipart or weighted model | **yes** | **yes** (the whole block goes through Fabric's renderer) | **yes** | **yes** |
| Fabric models in item / block entity rendering | not tested in CI | upstream's mixins apply (not tested in CI) | same | same |
| Moving blocks (pistons, falling blocks) and the breaking overlay | **yes**, from parts made from the model's quads | **yes** | **yes** | **yes** (moving blocks may be forced translucent) |
| Block outlines, a moving block's glow outline | from the parts made from the model's quads | block outlines from the model's parts, as NeoForge sees them; moving blocks have no outline | block outlines: same; the glow outline by Fabric's renderer (M2b) | same as 26.2 |

The 26.x surface is **not** the 1.x API most documentation describes. There is no `RenderMaterial`,
`MaterialFinder` or `BlendMode`. Material state is per quad, on `MutableQuadView`: `chunkLayer`,
`itemRenderType`, `emissive`, `diffuseShade` (26.1.2, 26.2) or `shadeDirectionOverride` (26.3 and 26.4),
`ambientOcclusion(TriState)`, `foilType`, `shadeMode`, `animated`, `tintIndex`, `atlas`, `tag`. Models implement
`FabricBlockStateModel.emitQuads(QuadEmitter, BlockAndTintGetter, BlockPos, BlockState, RandomSource, Predicate<Direction>)`,
injected into vanilla's `BlockStateModel`. `Renderer` has three methods: `quadEmitter(Consumer)`, `mutableMesh()`
and `altModelBlockRenderer(ao, cull, BlockColors)`.

### Design decision: bridge to the registered renderer, don't write a second one

Indigo, the reference renderer, already loads on 26.x and already is an `int[]`-backed, stride-encoded quad
emitter. Fabricated therefore doesn't duplicate it. A second renderer would add thousands of lines with no
user-visible gain. What was missing is the seam between FRAPI and the places NeoForge draws blocks. All of it goes
through `FabricBlockRendering` (`mc/neoforge/common26/.../rendering`), which with `FrapiDefaults` and the mixins of
`fabricated-renderer.mixins.json` is the only code that names the renderer API's types:

- **The decision.** `FabricBlockRendering.draws(model)` is true when the model's class implements `emitQuads` itself:
  the declaring class of the resolved method is neither `FabricBlockStateModel` (whose default only draws the parts
  NeoForge sees) nor a `net.minecraft` class (vanilla models get upstream's equivalents through its own mixins). It's
  cached per class in a `ClassValue`. A vanilla multipart or weighted model (`MultiPartModelMixin`,
  `WeightedVariantsMixin`) answers for its parts instead, once, in a field of the model; when one part is a Fabric
  model, the whole block goes through Fabric's renderer, which draws the vanilla parts too.
- **Chunk sections.** `SectionCompilerMixin` wraps NeoForge's `ModelBlockRenderer.tesselateBlock` call in
  `SectionCompiler.compile` (NeoForge's overload that also takes its additional section renderers) with a
  `WrapWithCondition`. A Fabric model is drawn by `Renderer.get().altModelBlockRenderer(...)` into an emitter whose
  consumer writes each finished quad into `getOrBeginLayer(startedLayers, builders, quad.chunkLayer())`, the
  section's own buffers, as upstream does on Fabric.
- **Moving blocks** (pistons, falling blocks). `MovingBlockRenderMixin` does the same where moving blocks are drawn
  (26.1.2: `BlockFeatureRenderer.renderMovingBlockSubmits`; 26.2, 26.3: `MovingBlockFeatureRenderer.buildGroup`),
  into the moving block render type of each quad's layer. An outline submit (a glowing falling block, 26.2 and 26.3)
  goes the same way, into the outline of that render type in the outline's colour, as upstream does (M2b).
- **The breaking overlay.** The overlay takes model parts. `BlockBreakingRenderMixin` wraps NeoForge's level-aware
  `collectParts` call there (26.1.2: `BlockFeatureRenderer.renderBreakingBlockModelSubmits`; 26.2, 26.3:
  `LevelRenderer.submitBlockDestroyAnimation`) and adds a Fabric model's emitted quads, turned back into vanilla
  quads, as one part. The overlay itself is unchanged.
- **1.21.11: parts made from a Fabric model's quads.** `mc/neoforge/1.21.11/.../rendering/FabricBlockRendering` draws Fabric
  models through Fabric's renderer only in the chunk sections NeoForge compiles (`SectionCompilerMixin`, which also
  skips collecting their parts there). Everywhere else, NeoForge's level-aware `collectParts` (declared on
  `BlockStateModel` by `BlockStateModelMixin`, for a model that doesn't implement it) gives a Fabric model parts made
  from the quads it emits into a per-thread mesh: one `SimpleModelWrapper` per render layer, each quad from
  upstream's `toBakedQuad` plus NeoForge's colours, normals and ambient occlusion flag. That is what moving blocks,
  blocks drawn as entities, NeoForge's translucent outline pass, other mods and a renderer mod meshing sections
  itself (Sodium for NeoForge has no Fabric renderer there) draw. A model asked again while it emits, and a caller
  passing air (NeoForge's deprecated overloads), get the vanilla parts.
- **A renderer to bridge to.** Indigo stands down for any mod whose metadata says it contains a Fabric renderer,
  including a NeoForge mod's `modproperties`. Once the client initializers ran, `registerFallbackRenderer` registers
  Indigo's renderer if none registered (Sodium for NeoForge 1.21.11 says it has one but doesn't ship it); Indigo's own
  hooks stay off then.

- **NeoForge-aware defaults.** `FrapiDefaults`, declared on `BlockStateModel` and `BlockStateModelPart` by
  `fabricated-renderer.mixins.json` (loaded only with `fabric_renderer_api_v1`, through FML's `requiredMods`):
  a model without its own `emitQuads` collects its parts with NeoForge's level-aware `collectParts`, and a part's quads
  keep NeoForge's part and quad ambient occlusion, as in Forgified Fabric API. Upstream's defaults drop both, which
  breaks NeoForge models whenever Fabric's renderer draws them: inside a Fabric wrapper model, or every model when a
  renderer such as Sodium meshes the world through the renderer API. Being declared on a `net.minecraft` interface,
  the default still counts as "draws nothing of its own" for `draws(model)`.

Upstream's own hooks for these places stay skipped because they send *every* block (every moving block, every
breaking overlay) through Fabric's renderer. On NeoForge that would drop level-aware `collectParts`, dynamic tints,
`Block.shouldRenderFace` with a position, per-part and per-quad ambient occlusion and NeoForge's enhanced lighter.

### FRAPI architecture rules (enforceable)

1. **No allocation and no boxing per block or per quad** in Fabricated's emission paths. Hooks on per-block calls
   use `@WrapWithCondition` or `@Inject`, never `@WrapOperation` (whose `Operation.call(Object...)` boxes primitives
   and allocates an array). Decisions are `ClassValue`s or fields, not maps keyed by models. Two exceptions, where the
   caller keeps the quads and draws them without Fabric's renderer: the breaking overlay (26.x) copies the broken
   block's quads once per frame, because the game draws them after the call returns (vanilla copies its parts list
   there too), and on 1.21.11 a Fabric model's parts for NeoForge's `collectParts` are made each time they're asked
   for (moving blocks every frame, a renderer mod's meshing once per section build). Only Fabric models' blocks pay.
2. **Quad data has one owner, the active renderer.** Fabricated reads quads through `QuadView` and never keeps
   them (vanilla quads made from them for the game, as for the breaking overlay, are the game's). If Fabricated ever gets its own encoder, its `int[]` stride, offsets and
   bit masks live in one constants class that every reader and writer uses.
3. **Emitters and Fabric block renderers are thread-confined.** One per thread and use (`ThreadLocal`), bound to a
   section or a frame's buffers only for the duration of one call, never shared, never stored in a static field. Indigo's
   block renderer captures its thread's light cache when it is made, so sharing one across threads is a bug.
4. **Version-agnostic FRAPI code lives in `mc/neoforge/common26`** behind the narrow seam above. Version-specific code goes in
   `mc/neoforge/<version>` with a one-line comment naming the API difference that forces it. 1.21.1 and 1.21.11 have
   their own (`mc/neoforge/1.21.1`, `mc/neoforge/1.21.11`).
5. **Every cache has an explicit lifecycle tied to what it caches.** A cache keyed by a `Class` is a `ClassValue`
   (class lifetime, no pinning). A cache of baked models, sprites or atlases is cleared in a reload listener, or it
   lives in a field of the reloaded object itself. No static map keyed by models, states or identifiers outlives a
   resource reload.
6. **Classes that name a pass-through module's types load only after that module is known to be loaded.** The check
   (`FabricLoader.isModLoaded`) lives in a class that names only Minecraft and Fabricated types, and the code using the
   module sits in a nested holder class. Mixins that name them go in their own config, registered in the in-game mod's
   `neoforge.mods.toml` with `requiredMods` set to the module's NeoForge id (`fabricated-renderer.mixins.json`).
7. **New hot-path code needs an allocation assertion.** For Minecraft-independent code, a `core` unit test measures
   `com.sun.management.ThreadMXBean#getThreadAllocatedBytes` around a warmed-up loop and asserts zero. Where the zero
   is the compiled code's (C2's escape analysis takes out an iterator or a box the interpreter and C1's code make), the
   loop is a method of its own, warmed up by calls of it and measured in one call, and the test is tagged `allocation`:
   core's `allocationTest` task (part of `check`) runs those alone with `-Xbatch`, which makes each compile as its
   method's calls reach the threshold, so the warm-up leaves the method compiled however loaded the machine is. For code
   that only runs in the game, the CI client run is the test, and the allocation argument goes in the commit message
   (which call allocates nothing, and why).

## Mixin conventions

- Fabricated's own mixins live in `io.github.cmdralph.fabricated.neoforge.mixin` (client ones in `.client`; the
  renderer API's, `fabricated-renderer.mixins.json`, in `io.github.cmdralph.fabricated.neoforge.rendering.mixin`), and
  Forge's in packages under `io.github.cmdralph.fabricated.forge`. Each config owns its package (the build fails if one
  config's package contains another's).
- Mixins Fabricated adds to vendored native modules keep upstream's package (`net.fabricmc.fabric.mixin...`).
- Prefer `@Inject`, `@WrapWithCondition`, `@ModifyExpressionValue` and `@WrapOperation` (off hot paths) over
  `@Redirect` (only one mod can redirect a call) and `@Overwrite` (never).
- Methods a mixin adds to a target's interface are prefixed `fabricated$`. Handlers are named `fabricated$<what>`.
- Use `ordinal` only together with a comment saying which call it means, and why it's stable.
- `require = 0` only with a fallback, documented in the class Javadoc and in this file.
- Target methods by name and descriptor when the class has overloads that NeoForge changed.
