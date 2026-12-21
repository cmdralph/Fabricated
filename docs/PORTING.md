# Fabricated beyond modern NeoForge: the 1.20.1 and Forge evaluation

Status: **in progress**: both Forge targets run the game on dedicated servers and clients, `forge` at F4 and
`forge-legacy` at L4 (§7 has the detail; `COMPATIBILITY.md`'s support matrix compares the platforms). Written
2026-10-21; the owner's decisions are in §8 and `RESEARCH.md` §8. Of §6's seams on `main`, items 1 to 4 are done, and
item 5's descriptor part. NeoForge stays the primary platform: Minecraft 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3 and 26.4, all
five on stable NeoForge lines. This document
says what of the engine carries over to Minecraft Forge for 1.20.1 and other legacy versions (branch
`forge-legacy`) and for the versions `main` covers (branch `forge`), what the build needs, what must change on `main` first, and in which order the work goes.
Facts about other projects cite their repository, ref and file; what could not be checked is marked UNVERIFIED.

## 1. Branch model

| Branch | Platform | Phase | Its CI and documents |
|---|---|---|---|
| `main` | NeoForge 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3, 26.4 | active, the primary platform | `ci.yml`, the same workflow on every branch, with `ci/neoforge`; the root `README.md` |
| `forge` | Minecraft Forge 52 for 1.21.1, 61 for 1.21.11 and 64 to 67 for 26.1.2 to 26.4 | F4: native modules on Forge's events (§7) | `ci.yml`, with `ci/forge`; `COMPATIBILITY.md`'s *Forge* section |
| `forge-legacy` | Minecraft Forge for 1.20.1 (Forge 47.4, §3.1) and 1.19.2 (Forge 43.5, §3.3) | L4: native modules on Forge 47's events (§7); 1.19.2 in beta | `ci.yml`, with `ci/forge-legacy`; `COMPATIBILITY.md`'s *Forge* section |

NeoForge needs no legacy branch: its 1.20.1 build is a 2024 fork of Forge 47.1 (§3.1), so the legacy line is Forge's.

How code flows. Each platform is on its own branch, with the same folder structure:
`main` holds the shared modules (`core`, `api`, `fabric-loader-api`, `loader/common`, `mc/shared`, `mc/mc.gradle`, the
Gradle wrapper, the shared CI in `ci`, and the code both Forge platforms share: `loader/forge-shared`,
`mc/forge-shared`, `ci/forge-shared`) and NeoForge's folders (`loader/neoforge`, `mc/neoforge/<version>`,
`ci/neoforge`, `mc/platform-neoforge.gradle`); `forge` and `forge-legacy` hold the shared modules and their own
platform's folders (`mc/forge`, `ci/forge`; `mc/forge-legacy`, `ci/forge-legacy`). Shared changes go to
`main` and reach the Forge branches only through `scripts/sync-platform-branch.sh`, which merges `main` into a working
branch made from the Forge branch, keeping the branch's own platform and leaving NeoForge's out, then a pull request
into the branch, squash-merged as every pull request is; Forge work goes to its branch by pull request from a working
branch made from it (`claude/dev-forge`, `claude/dev-forge-legacy`); a Forge branch is never merged into `main`, and no
code is copied between branches.

## 2. What of the engine is portable

Measured on `main` at PR #65 (`01c2fdf`): `core` 16,242 lines, `fabric-loader-api` 3,608, `api` 184, `loader`
1,458. About **80 % (17,100 of 21,500 lines) assumes neither NeoForge nor a Minecraft version**: the archive
sandbox, the translation cache, JSON, metadata parsing, dependency resolution, the Fabric Loader API, the linkage
check, the remapping machinery and nearly all of mixin pre-flight work on bytes and data alone.

| Area | Portable? | What binds it |
|---|---|---|
| `archive` (SafeArchive, limits), `cache`, `json`, `config`, `report`, `core/api`, `runtime`, `bytecode`, `metadata` | yes | `ModIds` already reserves `forge`. |
| `resolve` (FabricApiPlan, DependencyResolver, CompatPlan) | yes, data-driven | |
| `resolve` (MultiLoaderJars, PlatformLibraries, NestedNeoForgeJars, CandidateScanner) | no | `neoforge.mods.toml`, `net/neoforged/fml/common/Mod`, `javafml`, platform package prefixes; `CandidateScanner` drops a mod's nested MixinExtras because NeoForge provides one. |
| `mixin` (pre-flight, repairs, PatchAlignment, HandlerBridges) | about 96 % | `LOADER_HOOKS` (`ServerModLoader.load`), `IExtensibleEnum`, `net/neoforged/` hook heuristics; Mixin behaviour levels are Fabric-fork semantics (`MixinCompat`); MixinExtras features are assumed present. |
| `remap` (MappingTable, JarRemapper, IntermediaryRemapper) | yes | Driven by the mapping table. |
| `remap` (MappingComposer, OfficialClasses) | per version | Tiny v1 + ProGuard → Mojang names only. |
| `translate` (LibraryBridges, LinkageAnalysis, DefaultBridge) | yes | |
| `translate` (PackageGuard, ResourceLookups, Interop) | FML family | JPMS mod modules, which Forge's FML also uses (UNVERIFIED for 1.20.1's SecureJarHandler details). |
| `translate` (ModsTomlWriter, EnumExtensions, EnumValuesMixins, PlatformRenames, MixinCompat, about 270 lines of ModTranslator) | no | The `neoforge.mods.toml` dialect (`[[mixins]]` with `behaviorVersion`, `[[accessTransformers]]`, `enumExtensions`, `type="optional"`), NeoForge's enum extension format, NeoForge's patched names, `neoforge:conditions`, `neoforge/biome_modifier` paths. |
| `loader` | no (977 of 1,458 lines) | FML 10+ SPI: `IModFileCandidateLocator`, `IDependencyLocator`, `IModLanguageLoader`, `ClassProcessor`, `JarContents`; NeoForge's installer layout. |

**Java level.** `core`, `api` and `fabric-loader-api` compiled with `release = 21`, which 1.20.1's Java 17 can't load.
A trial compile at `--release 17` found only two kinds of blocker: 66 calls of `List.getFirst/getLast/removeFirst/
addFirst` (Java 21's sequenced collections; 3 of them in `fabric-loader-api`) and 8 `switch` statements with type
patterns (53 labels, in `PatchAlignment`, `InjectionPoints`, `LinkageChecker`, `EnumExtensions`, `LibraryBridges`,
`EnumValuesMixins` and `LinkageAnalysis`), plus 3 `instanceof` patterns of the expression's own type, which Java 17
rejects. No record patterns, `when` guards or newer APIs. The tests use about 160 more `getFirst`/`getLast` calls.
Generated classes already target Java 17. Since D2 the main code of the three modules compiles at `release = 17`
(tests at 21), with those calls and switches rewritten.

**Where platform facts already come in as data.** `version.properties` (Minecraft version, namespace, Mixin
behaviour floor and fallback, build digest), the per-version `fabric-api-plan.json`, `compat-plan.json`,
`interop.json`, the bundled `intermediary.tiny`, and `Pipeline.Input`, through which the loader hands core the game's
classes, the platform's packages, the installed mods, the mapping supplier and vanilla's jar. That is the seam the
other platforms build on.

## 3. Minecraft 1.20.1 and 1.19.2

### 3.1 Platform facts

| Fact | Evidence |
|---|---|
| Forge for 1.20.1 is maintained: branch `1.20.1`, tags 47.0 to 47.4, commits into 2026-10. | MinecraftForge/MinecraftForge `1.20.1` (`d13dd32`, about 47.4.28) |
| NeoForge's 1.20.1 build is a fork of Forge 47.1: same `forge` artifact and mod id, `net.minecraftforge` packages, its FML from FancyModLoader 47.2.x; last commit 2024-05-28. | neoforged/NeoForge `1.20.1` (`a3317fc`), its `build.gradle`; neoforged/FancyModLoader `1.20.1` |
| Discovery SPI is forgespi 7.0.1: `IModLocator.scanMods()` and `IDependencyLocator.scanMods(loaded)` return lists of `ModFile`s built by `ModFileFactory`; languages come from `IModLanguageProvider`, whose file visitor registers loaders with `ModFileScanData.addLanguageLoader`. No `IModFileCandidateLocator`. | MinecraftForge/forgespi (`d2b38bf`), `forgespi/locating`, `forgespi/language` |
| A `mods/` jar providing a locator joins ModLauncher's service layer and is then left out of normal mod loading; language providers load from the plugin layer and need an `Implementation-Version`. | Forge `1.20.1`: `ModDirTransformerDiscoverer.java:28-33`, `ModsFolderLocator.java:49`, `LanguageLoadingProvider.java:79,97` |
| Metadata is `META-INF/mods.toml`; dependencies use `mandatory`, not `type`; no `[[mixins]]` (Mixin reads the jar manifest's `MixinConfigs`); `clientSideOnly` and an `accessTransformers` list only from 47.3.25 and 47.4.20. | Forge `ModInfo.java:215`, `ModFileInfo.java`; SpongePowered/Mixin `releases/0.8.5` `MixinPlatformAgentDefault.java:43` |
| In production, classes have Mojang names and members SRG names (`f_90987_`, `m_…_`); the launch handlers name the domain `srg`. | Forge `CommonClientLaunchHandler.java:20`, its `accesstransformer.cfg`, `FMLLoader.java:163` |
| The installer leaves MCPConfig in the libraries (`de/oceanlabs/mcp/mcp_config/1.20.1-20230612.114412`), keyed by obfuscated names as Intermediary is: `mcp_config-<v>-mappings.txt` (MCPConfig's `joined.tsrg`, TSRG v2 `obf srg id`) and `-mappings-merged.txt` (`tsrg2 left right`: Mojang's class names, SRG's member names), the zip itself; and in `net/minecraft/server/<v>/` Mojang's `server-<v>-mappings.txt` (ProGuard), the slim and extra jars and `-srg.jar`, vanilla's classes in the names Forge runs them with. | Forge `build.gradle:1383-1595` (installer processors); the server installer of 47.4.28 (#89's smoke). Other launchers' installs are UNVERIFIED. |
| Mixin is upstream 0.8.5, not Fabric's fork; MixinExtras is not bundled (mods nest `mixinextras-forge`). Java 17. | Forge `build.gradle:65,167,308` |
| No JSON enum extensions: only `IExtensibleEnum` with static `create` factories on enums Forge patched. No `ClassProcessor` equivalent: ModLauncher's `ITransformationService` (from `mods/`, explicit targets) or JS coremods. | Forge `IExtensibleEnum.java`, `RuntimeEnumExtender.java`; ModLauncher 10.0.9 `ITransformer.java` |
| The old capability system (`LazyOptional`, `AttachCapabilitiesEvent`), `SimpleChannel` networking, `forge:conditions` read by serializers rather than codecs; `RegisterEvent` exists. | Forge `1.20.1` sources |
| Fabric API's last 1.20.1 release is 0.92.12+1.20.1 (Fabric Loader 0.16.10). The renderer API is the old one (`RenderMaterial`, `MaterialFinder`, `RenderContext`). Fabric mods for 1.20.1 were built against Fabric's Mixin 0.12.5 to 0.15.5, and from Fabric Loader 0.15 on with MixinExtras 0.3 to 0.4. | FabricMC/fabric `0.92.12+1.20.1`; FabricMC/fabric-loader tags, `gradle.properties` |

Prior art: Sinytra Connector (MIT) targets Forge 47.4 on 1.20.1. It remaps Fabric jars from Intermediary to SRG at
load time, nests MixinExtras, and relies on a separate Forgified Fabric API. Fabricated takes nothing from it (the
project's rule); it only shows the platform can carry this design.

**Target choice.** MinecraftForge 47.4.x is the maintained line and the one the 1.20.1 ecosystem uses; NeoForge 47.1
is the same code base two years older (no `clientSideOnly`, no `accessTransformers` list). The plan targets Forge
47.4 on `forge-legacy`; NeoForge 47.1 is not a target, as NeoForge needs no legacy branch. Owner decision D1.

### 3.2 What each subsystem needs on 1.20.1

| Subsystem | Carries over | Needs |
|---|---|---|
| Archive sandbox, cache, JSON, metadata, dependency resolution, Fabric Loader API, linkage check | as is | Java 17 class files. |
| Remapping | the machinery | A second target namespace: Mojang class names with SRG member names. `MappingComposer.composeSrg` (in): Intermediary joined on obfuscated names with MCPConfig's obfuscated → SRG file in TSRG v2 for the members and with Mojang's mappings for the class names; every one of 1.20.1's 68,666 Intermediary members maps. Still to do: `MappingResolver` reports `srg` as the runtime namespace; access transformers come out in SRG member names. |
| Vanilla code for pre-flight (VANILLA-1, VANILLA-2) | `OfficialClasses`' design | The same remapper with MCPConfig's SRG names instead of ProGuard's. |
| Mixin pre-flight and repairs | the checker and every generic repair | Platform facts as data: no behaviour levels (upstream 0.8.5), Forge's patch names and hooks instead of NeoForge's, and a gate on what the running MixinExtras supports (pre-flight assumes MixinExtras today). Fabric mods built against Fabric's Mixin fork may use what upstream 0.8.5 lacks: an open question, answerable only with a corpus (risk R2). |
| MixinExtras | | Provided by Fabricated: kept when a Fabric mod nests it (today it is dropped because NeoForge has one), else bundled. |
| Mod descriptor | the overlay mechanism | A `mods.toml` writer in Forge's dialect: `mandatory`, `MixinConfigs` in the manifest, access transformers at `META-INF/accesstransformer.cfg`. |
| Enum extensions (ENUM-1 and later) | the analysis | A different application: NeoForge's JSON doesn't exist. Options are an `ITransformationService` adding the constants, or letting Mixin apply the enum mixins directly, as on Fabric. Whether Forge refuses enum mixins is UNVERIFIED. |
| Injected interfaces and default bridges (`FabricClassProcessor`, `DefaultBridgeProcessor`) | the class transforms | An `ITransformationService` whose transformers target the classes the mods' injection tables name (known after discovery, which ModLauncher calls `transformers()` after). |
| Discovery and language loading (`loader`) | the helpers (FabricatedInfo, FabricatedState, ProposedJars, ClassResources) | A new adapter on forgespi 7. The locator jar leaves normal mod loading, so Fabricated ships as a service jar with its language provider and in-game mod nested and served by the locator. The in-game mod is already a nested `game-mod.jar`; the language provider needs its own `LANGPROVIDER` jar. |
| Native Fabric API modules and bridges (`mc/*`) | the design, not the code | Re-vendored from Fabric API 0.92.12, bridged to Forge 47's events, capabilities (`LazyOptional`), `SimpleChannel` networking and serializer-based conditions. The renderer bridge targets the old renderer API. |
| Data packs | the stripping and translation logic | Forge's keys (`forge:conditions`, `forge/biome_modifier`) and 1.20.1's formats. |

**Fabric API 0.92.12 for 1.20.1 (D3, read 2026-10-25 from FabricMC/fabric tag `0.92.12+1.20.1`).** 43 modules. D3
makes native the 14 of `main`'s 16 native modules (1.21.11's plan) that exist there: `fabric-api-base` 0.4.32,
`fabric-api-lookup-api-v1` 1.6.37, `fabric-block-api-v1` 1.0.12, `fabric-content-registries-v0` 4.0.13,
`fabric-crash-report-info-v1` 0.2.20, `fabric-entity-events-v1` 1.6.1, `fabric-events-interaction-v0` 0.6.6,
`fabric-item-api-v1` 2.1.29, `fabric-lifecycle-events-v1` 2.2.23, `fabric-networking-api-v1` 1.3.15,
`fabric-object-builder-api-v1` 11.1.5, `fabric-registry-sync-v0` 2.4.1, `fabric-screen-handler-api-v1` 1.3.34 and
`fabric-transfer-api-v1` 3.3.6. `main`'s other two native modules don't exist yet in 0.92.12: `fabric-loot-api-v3` and
`fabric-resource-loader-v1`, whose 1.20.1 predecessors `fabric-loot-api-v2` and `fabric-resource-loader-v0` pass
through on `main`; whether Forge 47's patches leave their hooks in place is for L4, with pre-flight against Forge's
game jar. Three modules have no `main` counterpart: `fabric-blockrenderlayer-v1`, `fabric-client-tags-api-v1` and
`fabric-mining-level-api-v1` (pass-through until L4 says otherwise); `fabric-gametest-api-v1` stays unsupported. The
plan file itself (`mc/forge-legacy/1.20.1`'s `fabric-api-plan.json`) marks native only the modules Fabricated ships,
seven on Forge 47 (§3.3), and the others load from the player's jar: a native entry before Fabricated ships the module
would hide the player's copy.

### 3.3 Minecraft 1.19.2 (Forge 43)

`mc/forge-legacy/1.19.2` builds Fabricated for Forge 43.5.2 (`:mc:forge-legacy-1.19.2`), on ModDevGradle's
`legacyforge` plugin as 1.20.1 does, with Java 17. What Forge 43 shares with Forge 47 is the same code:

| Part | Forge 43 against Forge 47 | Where it is |
|---|---|---|
| Loader (discovery, language provider) | The same SPI signatures (forgespi 6.0.0, ModLauncher 10.0.8, securejarhandler 2.1.4), Mixin 0.8.5 and SRG names. | `loader/forge-shared/src/fml47`, which serves both; `ForgeDescriptor` has one entry per version: the Minecraft version, the pack formats (1.19.2's data packs 10, resource packs 9) and the coremods (Forge 43 has `field_to_method.js`, with the fields Forge 47's lists, and no spawn event transformer). |
| Remapping | Intermediary 1.19.2 to Mojang's class names and SRG's member names, from the MCPConfig Forge 43's installer leaves. | `intermediary_commit` and `intermediary_sha256` in the version's `gradle.properties` |
| In-game mod | About a quarter of Forge 47's sources differ: 1.19.2 predates the registry rewrite (`Registry.*` in place of `BuiltInRegistries`), `GuiGraphics`, the new creative tabs and the loot data manager. | Shared code in `mc/forge-legacy/common` (both versions' `shared_sources`) and the `mc/forge-shared` groups that start at 1.19.2; `renamed_classes` (`net.minecraft.core.registries.BuiltInRegistries=net.minecraft.core.Registry`) compiles shared sources against 1.19.2's names; the rest in each version's folder. |
| Native Fabric API modules | The seven of Forge 47 (base, biome, dimensions, key bindings, loot v2, loot tables, particles), vendored from Fabric API 0.77.0+1.19.2 (`src/fabricapi/UPSTREAM.properties`), whose biome API is version 9, not 13. | `mc/forge-legacy/1.19.2/src/fabricapi`, the implementation parts that differ in its `src/main` |
| Test mods | The shared suite; what vanilla 1.19.2 or Fabric API 0.77 lacks is left out, each check's exclusion in `ci/checks.tsv`. | `mc/shared/1.19.2` (shared with no other version) beside the groups that start at 1.19.2; Forge's half in `mc/forge-legacy/common/src/testmod`, with `ForgeTestCompat` per version |

Forge 43 differs from Forge 47 where the in-game mod has a version of its own:

- **Registries:** the root registry is never frozen; `Bootstrap.bootStrap` calls `Registry.freezeBuiltins`, which the
  freeze after the Fabric mods' entrypoints wraps; vanilla's registries keep a registered entry's holder in their map of
  intrusive holders, and Forge's in `NamespacedHolderHelper`; Forge's wrapper of a registry it manages stays locked
  against vanilla's API from its vanilla snapshot on, which Fabricated opens with Forge's registry, as Forge 47 does;
  Forge 43 has two wrappers, one for defaulted registries.
- **Packs:** Forge's pack constructor takes whether a pack is hidden, which a Fabric mod's lambda of vanilla's
  constructor doesn't implement; Forge reads vanilla's resources from the game's jar through its module, where Fabric API
  0.77's mixin looked for it on the default file system.
- **Client:** `Gui.render` takes a `PoseStack`; Fabric API 0.77 fires its HUD callback inside the method, which
  Fabricated fires where Forge's GUI ends its HUD; Forge 43 replaced `ItemProperties`' overloads taking a clamped
  function, which the in-game mod restores for Fabric API 0.77's object builder; a block reads only the models its block
  state names (1.20.1 reads every model file); Forge gathers a tooltip's components itself, where Fabric API 0.77 asked
  its tooltip component callback inside `Screen.renderTooltip`, so Fabricated asks it where Forge looks its mods'
  factories up; Forge's world creation screen starts a new world from a list of packs of its own, where Fabric API 0.77
  replaced vanilla's starting packs with its own, so Fabricated adds those to Forge's; the terrain particle keeps
  vanilla's grass check, where Fabric API 0.77's particle tint hook finds it.
- **Config:** Forge Config API Port's Fabric API for 1.19.2 is its version 4, in `net.minecraftforge.api`, which the
  in-game mod provides.
- **Content:** Forge 43 takes a block for flammable only where its material is, which Fabric's flammable block registry
  doesn't ask; the set of block states with a point of interest is a view of Forge's map, which Fabric's
  point-of-interest helper adds to; vanilla's own pack is named `Default`, which Fabric's loot table sources read;
  Forge removed the trade factory's check that every villager type has a trade.

Fabric's renderer API is bridged on Forge 43 as on Forge 47, through Fabric API 0.77's Indigo, which passes through:
the bridge (`FabricBlockRendering`, the piston, weighted and multipart models' mixins) is `mc/forge-legacy/common`'s,
the falling block's and the multipart model's `mc/forge-shared/1.19.2-1.21.1`'s, and Forge 43's own are the chunk
section compiler's and the block renderer's mixins, whose `renderBatched` and `tesselateBlock` take whether to ask
the model for its data too, and `IndigoVersion`: Indigo 0.77 leaves a block's offset to its caller and has no way to
ask a render context for its transforms. The renderer API test mod is shared too (`common/src/testmodfrapi`, each
version's `FrapiCompat`); on 1.19.2, which has no model loading plugins, it puts its models in place as the model
bakery finishes, and places an item from the game's frames on the stack.

## 4. Minecraft Forge (modern)

| Fact | Evidence |
|---|---|
| Forge is maintained for the versions `main` targets: branches `1.21.11` (Forge 61, recommended build 61.2), `26.1.2` (64.1 RB), `26.2` (65.1 RB), `26.3` (66.1 RB, 2026-10-21), `26.4` (67.0); for 1.21.1 there is branch `1.21.1` (Forge 52). The builds CI pins are on Forge's maven (`maven.minecraftforge.net`), where the build and CI's installs get them. | MinecraftForge/MinecraftForge branches and tags; `ci/forge-shared/platform.sh` |
| Discovery is forgespi 8.0: the same `IModLocator`/`IDependencyLocator` list shapes as 1.20.1, `ModFile`s built by `ModFileFactory` over `SecureJar`; `IModLanguageProvider` in the plugin layer. No `ClassProcessor`: `ITransformationService` from `mods/` (called after the mod scan); JS coremods are gone. | MinecraftForge/forgespi `8.0`; Forge `26.3` `ModDiscoverer.java`; ModLauncher `LaunchPluginHandler.java:38-43` |
| `META-INF/mods.toml` with `mandatory`; no `[[mixins]]` (manifest `MixinConfigs`), no `enumExtensions`; access transformers as a top-level list. | Forge `26.3` `ModFileParser.java:33`, `ModFile.identifyMods` |
| Mojang names at runtime on 1.21.11 (26.x is unobfuscated); upstream Mixin 0.8.7; MixinExtras 0.5.4 added by Forge when a mod's manifest declares mixin configs (`MixinConfigs`). | Forge `1.21.11` `build.gradle:183-188` ("runtime official mappings") and its `mappings-channel = "official"`; `JarInJarDependencyLocator.java:74,236` |
| EventBus 7: each event has its own static bus (`X.BUS.addListener`), events are records or `MutableEvent`s, cancellation is a listener's return value, `Event.Result` gone. Every bridge Fabricated has is written against NeoForge's bus. | MinecraftForge/EventBus 7.0.x |
| Old capabilities, `ChannelBuilder` networking (with a payload channel), no data maps, `AddGuiOverlayLayersEvent` for HUD layers, `forge:condition` (single object), `IExtensibleEnum` only. | Forge `26.3` sources |
| Forge is LGPL-2.1 with an exception for mods using it through ordinary Java mechanisms; ModLauncher LGPL-3.0. Calling these APIs from a GPL-3.0 mod appears compatible (not legal advice). | Forge `LICENSE.txt` |

So a `forge` branch keeps `core` and the remapping as they are (the same names at runtime as on NeoForge), and
rewrites `loader` (forgespi 8, close to the 1.20.1 adapter) and every bridge in `mc/*` (EventBus 7, capabilities,
networking, HUD layers). The build tool for modern Forge is ForgeGradle, not ModDevGradle (which supports NeoForge
and, through `legacyforge`, Forge up to 1.20.1): ForgeGradle 7 (7.0.40, 2026-09-11, on the Gradle plugin portal, as
Forge's own MDKs use for 1.21.11 to 26.3), which needs Gradle 9.3 or later and declares Gradle 9.7's isolated projects
supported (read in its source, `ForgeGradlePluginEntry`, and history). Its Mavenizer, which prepares the game, runs on
Java 25 for every target and downloads from Forge's maven. A version project depends on
`minecraft.dependency("net.minecraftforge:forge:<mc>-<forge>")`; mixin configs are declared in the jar manifest's
`MixinConfigs`, as `mods.toml` has no `[[mixins]]`. It builds on our Gradle 9.7.0: the `forge` branch's first CI run
(cmdralph/Fabricated#72) prepared Forge 1.21.11 with Mojang's mappings in 3 min 47 s and built the project in 4 min
18 s. Forge's newest 1.21.11 build on its maven that day was 61.2.4.

### 4.1 F3 design: discovery and translation on Forge 61 to 66

Read in source (2026-10-25): Forge `1.21.11`, `26.1.2`, `26.2` and `26.3`, forgespi 8.0.0, ModLauncher 10.2.6,
securemodules 2.2.24 and Mixin 0.8.7, the versions all four Forge targets ship. The discovery classes are the same
on 61 to 66; two internals differ on 61 (`FMLLoader.getLanguageLoadingProvider()` is an instance method, and
`ModLoader.addWarning` is an instance method where 66 has a static one). What the Forge server and client runs answered
is below the design, from *What the first runs answered* on.

**Each NeoForge SPI Fabricated uses, and Forge's counterpart.**

| `loader/neoforge` today | Forge | What differs |
|---|---|---|
| `IModFileCandidateLocator` (`FabricCandidateLocator`) | `IModLocator.scanMods()` → `List<ModFileOrException>`, SERVICE layer, during ModLauncher's scan (`FMLServiceProvider.beginScanning`) | No priority and no claiming. Forge's mods-folder locator skips a jar without `META-INF/mods.toml` and `FMLModType` silently, so Fabric jars need no claim. Its one exclusion list, `ModDirTransformerDiscoverer`'s, is private: Fabricated's mod locator, which runs first, adds to it by reflection a Fabric jar whose `mods.toml` is a placeholder for Sinytra Connector (MULTI-2); MULTI-1's other case, a Fabric build that kept its other build's metadata, doesn't carry over. Only `ModFile` instances are accepted. |
| `IDependencyLocator` (`FabricDependencyLocator`) | `IDependencyLocator.scanMods(Iterable<IModFile>)`, SERVICE layer, after every mod locator | Chained: each gets the files found so far, earlier dependency locators' included. A layer's providers come before its parents' (JDK `ServiceLoader`, checked with a JDK test), and fmlloader is in BOOT, so Fabricated's locators should run before Forge's (unverified). The only error path is a fatal `EarlyLoadingException`: no warnings. |
| `IModLanguageLoader` (`FabricLanguageLoader`) | `IModLanguageProvider` with a nested `IModLanguageLoader.loadMod(IModInfo, ModFileScanData, ModuleLayer)`, PLUGIN layer | Its version comes from the package's `Implementation-Version`, which must be present in production. Its file visitor registers a loader for every mod id of a file (`addLanguageLoader`), or loading fails. `loadMod` runs for every file before any mod is constructed. |
| `ClassProcessor` (`FabricClassProcessor`, `DefaultBridgeProcessor`) | `ITransformationService` from a jar in `mods/`, returning `ITransformer<ClassNode>`s, SERVICE layer | `transformers()` is called after FML's scan, so discovery's state exists. Transformers run between the launch plugins' BEFORE and AFTER phases and Mixin works in AFTER: every transformer runs before Mixin, and always with `COMPUTE_FRAMES`. A step after Mixin (what `DefaultBridgeProcessor` is) is impossible from `mods/`: launch plugins load only from BOOT. |
| `NeoForgeMods` | the same forgespi calls (`IModFile.getModInfos()`, `IModInfo`) over `getSecureJar()` | The platform's files are `minecraft` and `forge`; nested mods use `META-INF/mods.toml` where `core` reads `neoforge.mods.toml` (`NestedNeoForgeJars`, `MultiLoaderJars`): the platform profile (§6 item 5). |

**R3: one download carrying the three parts.** ModLauncher's layers are BOOT, SERVICE(BOOT), PLUGIN(BOOT) and
GAME(PLUGIN, SERVICE): plugin-layer code can't see service-layer classes. The layout read through, link by link:

- **The outer jar, in `mods/`**, holds today's merged loader, core and APIs, with `Automatic-Module-Name:
  io.github.cmdralph.fabricated` and service files for `IModLocator`, `IDependencyLocator` and
  `ITransformationService`. `ModDirTransformerDiscoverer` finds it by those files and puts it in SERVICE (an
  automatic module's `provides` come from its service files; the duplicate entries one per service are ignored), and
  the mods-folder scan then leaves it out. So Forge's jar-in-jar locator never sees what it nests: Fabricated
  returns its nested parts itself.
- **`META-INF/fabricated/lang-provider.jar`** (new): manifest `FMLModType: LANGPROVIDER`, an
  `Implementation-Version`, its own `Automatic-Module-Name`, and the `IModLanguageProvider` service file.
  Fabricated's `IModLocator` extracts it to the cache and returns `ModFileFactory.FACTORY.build(SecureJar.from(path),
  this, parser)`; the manifest type puts it in PLUGIN. It may use only forgespi, fmlcore and the JDK, and loads its
  container by name from the game layer's `fabricated` module, as Forge's own Java provider does.
- **`META-INF/fabricated/game-mod.jar`**: today's game mod with its `mods.toml` (javafml) and `MixinConfigs` in its
  manifest. Fabricated's `IDependencyLocator` returns it; it loads in GAME as type MOD and holds
  `FabricModContainer`, which sees fmlcore (PLUGIN) and `FabricatedState` (SERVICE).
- **Translated mods**: `new ModFile(SecureJar.from(metadata, filter, jar, ..., overlay), this,
  ModFileParser::modsTomlParser)` with the overlay **last**: securemodules' union file system searches its last path
  first ("later elements are first in search order", `UnionFileSystem`), and the manifest and primary path come from
  the last too, so the overlay's files win without a filter hiding the jar's. Mixin reads `MixinConfigs` from the
  overlay's manifest (verified, below). `ModJarMetadata`'s constructor is package-private: Fabricated has its own `JarMetadata`.
- The three parts share no package (GAME's automatic modules read every module).

Fallbacks, both read in source: return the language jar as a PLUGIN `Resource` from
`ITransformationService.beginScanning`; or no language provider at all, `modLoader="javafml"` with a generated
`@Mod` class per overlay (a change to `core`).

**The port of `loader/neoforge`.** `loader/common` is reused unchanged: `ProposedJars`' reflection holds (Forge's
`TransformingClassLoader` is a securemodules `ModuleClassLoader`, which has `setFallbackClassLoader`), reached from
GAME code through a new public hook; `VanillaGameJar` needs Forge's server layout (on 1.21.11 the installer also
writes `net.minecraft:<side>:<mc>:official` jars), and any change to it goes to `main`.

| `loader/neoforge` | `loader/forge-shared` | Change |
|---|---|---|
| `FabricCandidateLocator` | `FabricModLocator implements IModLocator`: lists Fabric jars (no `META-INF/mods.toml`), returns the language provider's `ModFile` | small rewrite |
| `FabricDependencyLocator` | same name: the `Pipeline.Input` assembly carries over; the glue (`FMLLoader` facts, `SecureJar` for `JarContents`, platform packages from the BOOT and SERVICE layers, warnings through `FabricatedState`, MixinExtras as data) is rewritten | about 40% rewritten |
| `FabricLanguageLoader` | `FabricLanguageProvider` (new `langprovider` source set) and `FabricModContainer` (`mc/forge-shared`) | rewrite |
| `FabricModContainer` | extends fmlcore's `ModContainer` (`matches`, `getMod`) | simpler rewrite |
| `FabricClassProcessor` | `FabricTransformationService` and an `ITransformer<ClassNode>`; the `ClassNode` code carries over | new wrapper |
| `DefaultBridgeProcessor` | the same transformer, before Mixin: Mixin replaces a target method its mixin also declares, unless `requireOverwriteAnnotations` or `@Intrinsic`; whether that changes the bridges' meaning is unverified | needs a test |
| `IntermediaryMappings` | `load()` unchanged; `locate` without `LibraryFinder` (Forge 61 writes `net.minecraft:<side>:<mc>:mappings@tsrg`; its format is unverified) | partial |
| `NeoForgeMods` | `ForgeMods`, over `SecureJar`, platform files `{minecraft, forge}` | port |

New: `ForgeLoaderHooks` (public, package `io.github.cmdralph.fabricated.loader`), `FabricJarMetadata`, and the
build changes in `mc/platform-forge.gradle`. `core` needs the platform profile (§6 item 5): the Forge descriptor
writer, the nested and multi-loader `mods.toml` paths, and who provides MixinExtras (Forge's jar-in-jar locator adds
`mixinextras-forge` for a mod whose manifest has `MixinConfigs`).

**Order of work on `forge`.** (1) The `langprovider` source set, compiled against forgespi and fmlcore only, the
nested jar and the service files. (2) The R3 prototype: locator, language provider, container, game mod. (3) The
dependency locator, `ForgeMods` and mappings. (4) The transformation service. (5) Warnings and MixinExtras.
Compile-only CI covers compilation, the layer separation (the source sets' classpaths enforce it), checks on the
built jar (nested manifests, service files, no shared packages) and unit tests of the transformer and of the overlay
order; everything else needs a server smoke.

**What the first runs answered** (the `forge` branch's CI, 2026-10-25). (1) ForgeGradle's loader classpath holds
fmlcore and fmlloader (`<mc>-<forge>`), forgespi 8.0.0, modlauncher 10.2.6, securemodules 2.2.24, Mixin 0.8.7 and
MixinExtras 0.5.4 (#79). Booting a Forge server with the Fabricated jar on Forge 61, 64, 65 and 66 (#82): (2) Forge
lists Fabricated's mod and dependency locators before its own (`Found Mod Locators : (fabricated:…),(mods folder:null),…`,
`Found Dependency Locators : (fabricated:…),(JarInJar:null)`); (4) it takes the language provider from the cache as a
`LANGPROVIDER` file and reads its version (`Found language provider fabricated, version 0.4.0+mc…`); the in-game mod the
dependency locator hands it loads from the cache and `javafml` constructs it. The service jar is listed once per
service, and the module finder ignores the duplicates, as read. (7) Forge's jar-in-jar locator finds its
`mixinextras-forge` option but loads nothing while no file declares `MixinConfigs`. The in-game mod still lacks a
`pack.mcmeta` ("Missing metadata in pack mod:fabricated"), since given one (#83).

**What step 3's runs answered** (#85, runs 40246417333, 40247170411 and 40247865746). On Forge 64, 65 and 66 the server
smoke's Fabric test mod (no Fabric API: entrypoints and a `MinecraftServer` mixin) is found, translated and handed to
Forge as a mod file; Forge reads the overlay's generated `mods.toml` (`PlatformDescriptor.FORGE`) and the language
provider attaches the mod's container; its main and server entrypoints run from the in-game mod, and (5) its mixin
applies, Mixin having read the overlay's `MixinConfigs`. (7) Forge's jar-in-jar locator then adds its
`mixinextras-forge`. Mixin 0.8.7 logs that the config's `JAVA_21` is above the highest level it knows (`JAVA_13`) and
sets it anyway, and logs an error for a config without `minVersion` (most Fabric configs). What the runs found broken,
and fixed: Forge reads every container's `contextExtension` as it makes it the active one (`ModLoadingContext`), so
Fabric mods' containers must set it (on the branch); a dependency without `versionRange` reads as Maven's range for
`""`, which holds no version, so `ModSorter` finds the translated mods' optional dependency on Fabricated unsupported
(the Forge dialect writes `versionRange="*"`); and Forge reads no mod's pack without `pack.mcmeta` ("Missing data
pack"), where NeoForge makes one (`PlatformDescriptor.packMetadata`). (3) On Forge 61 the server installer leaves in
`libraries/net/minecraft/server/1.21.11/` the bundler jar, `-unpacked.jar` (vanilla, obfuscated), `-official.jar`
(vanilla in Mojang's names, 7163 classes) and `-mappings.tsrg`: TSRG v1 from Mojang's names to the obfuscated ones,
method descriptors in Mojang's names, fields without descriptors, so fields sharing an obfuscated name in a class
are told apart through `-official.jar` (`MappingComposer.FieldDescriptors`). Forge's `minecraft` mod file has Forge's
own jar (`libraries/net/minecraftforge/forge/<version>/`) as its path, so the libraries are found from there. The
Fabric mods' entrypoints run as the in-game mod is constructed, not yet where Fabric runs them, and client entrypoints
don't run. Still open: 6, 8, 9, 10.

**Steps 3 and 4 on all four versions** (#87, #90). On Forge 61 (1.21.11) the test mod is translated through Forge's
TSRG mappings and Intermediary, which the 1.21.11 build bundles as `main`'s does, and pre-flight reads vanilla from
`-official.jar`; the smoke's eleven checks pass on Forge 61 and 64 to 66. Step 4: `FabricTransformationService`, which
ModLauncher loads from the Fabricated jar's service file into the service layer and asks for transformers after FML's
scan, applies `FabricClassTransforms.beforeMixin` (`loader/common`, shared with NeoForge's class processors) to the
classes discovery named; on all four versions the test mod's class-tweaker interface is on `MinecraftServer` and its
client-only method is stripped on the server (fourteen checks). Default bridges (CORPUS-11) are not added on Forge:
they must come after Mixin, which no transformer from the mods folder does; a launch with classes that need them says
so.

**What L3's first runs on Forge 47 answered** (#89, Forge 47.4.28, 1.20.1). The forge branch's adapter ports with three
differences, each found by the server smoke: Forge 47's `AbstractModProvider` implements neither `initArguments` nor
`scanFile` (the locators extend `AbstractJarFileModProvider`, whose `scanFile` walks a file's classes, which is how FML
finds the in-game mod's `@Mod`); its `ModFile.getModInfos()` fails on a file without mod metadata (Forge's own language
and library jars), which FML's code filters out by `getModFileInfo()` first; and its securejarhandler (2.1) takes a
jar's primary path, where Mixin 0.8.5 reads `MixinConfigs`, from the first path it is given while searching the last
first (it reads the manifest backwards through `JarInputStream`s), where securemodules takes both from the last. So on
Forge 47 the overlay comes first and the union file system's filter hides from the other paths each file the overlay
has. Mojang's server mappings name only the server's classes (5448 of the 7413 MCPConfig names); the composed table has
all 67,559 members. Mixin 0.8.5 accepts the config's `JAVA_17` (above its highest known level, `JAVA_13`) and logs an
error for a config without `minVersion`, as 0.8.7 does on Forge 61.

**Questions only a run answers.** (1) Does ForgeGradle's compile classpath hold fmlloader, fmlcore, forgespi,
modlauncher and securemodules? (2) Do Fabricated's locators run before `ModsFolderLocator` and the jar-in-jar
locator (the debug lines "Found Mod Locators" and "Trying locator")? (3) On Forge 61, the Mojang mappings file's name
and format, whether the `official` jars exist, and the server's vanilla jar path. (4) Is the `LANGPROVIDER` file
accepted from the cache, PLUGIN resolved, and the provider's version read? (5) Do Forge and Mixin read the overlay's
`mods.toml` and `MixinConfigs`? (6) Does the transformer run before Mixin, what does `COMPUTE_FRAMES` cost, and do
default bridges applied before Mixin behave as on NeoForge? (7) Is MixinExtras added? (8) Does the `ProposedJars`
fallback work? (9) How does the service jar reach SERVICE in a development run (`ClasspathLocator` drops service
providers)? (10) Where can a locator read the program arguments?

## 5. Build and CI

**Today.** `settings.gradle` includes every `mc/<platform>/<version>` with a `build.gradle` as the project
`:mc:<platform>-<version>`, for the platforms the branch holds (`main` NeoForge's, `forge` and `forge-legacy` theirs;
`-Pfabricated.platforms` picks among them). Each applies its platform's build plugin (`net.neoforged.moddev`, `net.minecraftforge.gradle` or
`net.neoforged.moddev.legacyforge`) and the shared `mc/mc.gradle`. That script takes the platform from the folder,
and the shared source folders from the version's `shared_sources` property, under `mc/<platform>/` (NeoForge's
`common`, `common121`, `common12111`, `common26`, `common26early`, `common26late`, `common263`, and `commonto263`, `common12111to263` and `common26to263`), or from the
repository root for an entry with a slash (`mc/forge-shared`, the code both Forge platforms compile as it is); a version whose game classes have older names
compiles a renamed copy of them (`renamed_classes`, 1.21.1's `Identifier=ResourceLocation`). It applies `mc/platform-<platform>.gradle` (the plugin's
settings, the mod descriptor, `gameDependencies`), builds the in-game mod as `game-mod.jar` and merges `loader`
(`loader/common` and `loader/neoforge`, or `loader/forge-shared` for both Forge platforms: their discovery classes and
language provider, with Forge 43's and 47's differences below the game in its variant, `loader_variant`), `core`, `api` and
`fabric-loader-api` into `fabricatedJar` (§6, items 2 and 3). The test sources every platform shares are in `mc/shared`.
CI is one workflow and harness for every platform (§6, item 4): each platform's adapter, `ci/<platform>/platform.sh`,
names its build tasks, its installer and how it launches the game.

**1.20.1 with ModDevGradle's `legacyforge` plugin.** MDG ships `net.neoforged.moddev.legacyforge` at the same
version as the main plugin (our 2.0.150 has it): "support for developing mods against MinecraftForge and Vanilla
Minecraft versions 1.17 up to 1.20.1", configured as `legacyForge { version = "1.20.1-47.3.0" }`, NeoForge 47.1
through `setNeoForgeVersion`. It reobfuscates the `jar` task to SRG (`reobfJar`; other jars through
`obfuscation.reobfuscate(...)`), and mixin refmaps come from `mixin { add sourceSets.main, '<name>.refmap.json' }`
with the `MixinConfigs` manifest attribute (neoforged/ModDevGradle `LEGACY.md`). Its own CI builds on Gradle 8.14; its
Gradle 9 fix is in 2.0.94. On 2026-10-25 a scratch build on Gradle 9.7.0 with MDG 2.0.142, one project on
`net.neoforged.moddev` and one on `legacyforge` (both ids declared in `settings.gradle`, as `main` now does), configured
without deprecation warnings and planned a reobfuscated jar; executing it needs Forge's maven, which the sandbox
can't reach. **`forge-legacy`'s first CI run (cmdralph/Fabricated#71) then built the 1.20.1 project with it on Gradle
9.7.0** (`createMinecraftArtifacts`, both compiles, the jar) in 1 min 13 s: risk R1 is settled. Forge's newest 1.20.1
build on its maven that day was 47.4.28 (the branch tip of 2026-10-13); an access transformer for 1.20.1 names members
by SRG name. The `mc/forge-legacy/1.20.1`
project (and `mc/forge-legacy/1.19.2`) applies it, reobfuscates `game-mod.jar` (loader classes name no game members),
builds against Java 17, and uses its own source folders (`mc/forge-legacy/common` and `mc/forge-shared`):
`mc/neoforge/common` is NeoForge's and 1.21's (45 of its 149 files import `net.neoforged`).

**CI.** A 1.20.1 job: Java 17, Forge's installer from `maven.minecraftforge.net` (`--installServer`,
`--installClient`), HeadlessMC launching `forge-47.x`, and mc-runtime-test's `1.20.1` LexForge asset (its 1.20.1
module has Fabric and LexForge builds; NeoForge 1.20.1 is marked partial in its README). `ci/fetch-corpus.py`
already takes the loader as an argument.

## 6. Work on `main` first (seams)

Each of these is behaviour-neutral for NeoForge, lands on `main` through a pull request with CI, and is what makes
`main` mergeable into the branches without breaking them. Per the rule against abstractions without a second user,
the abstractions below are added when the branch work starts (owner decision D2 on timing), not before.

1. **Java 17 for the shared modules** (done, D2): `release = 17` for the main code of `core`, `api`,
   `fabric-loader-api` (toolchain and tests stay 21): the 66 sequenced-collection calls, 8 type-pattern switches and
   3 own-type `instanceof` patterns rewritten. Without it, any later `getFirst()` on `main` breaks a branch at merge
   time with no textual conflict.
2. **One loader per platform** (done): `loader/` moved to `loader/neoforge` (the FML SPI services, `NeoForgeMods`,
   `IntermediaryMappings`, which uses NeoForge's `LibraryFinder`), chosen per target by its platform (a
   `loader_dir` property until 2026-10-26, when the folder a version is in became its platform); the six platform-free helpers (`ClassResources`, `FabricatedInfo`, `FabricatedState`,
   `ProposedJars`, `ResourceBundles`, `VanillaGameJar`) are in `loader/common`, which names no loader types.
3. **The build split** (done): `mc/mc.gradle` keeps what every target shares; `mc/platform-neoforge.gradle` has MDG's
   `neoForge {}` block, the descriptor's placeholders and `gameDependencies(sourceSet)`, the one call the shared
   script makes for a source set's game and loader classes. The version conditions are keyed on properties: the
   shared source folders on `shared_sources`, the pass-through Fabric API jars on `namespace` (`OFFICIAL`), the
   FRAPI test mod's folder on the first shared folder that has one. Checked behaviour-neutral by printing every
   version project's source sets, declared dependencies and placeholders before and after: only the loader's
   folders differ.
4. **CI** (done): one workflow, `ci.yml`, the same on every branch, runs on pull requests and pushes; `ci/plan.py`
   picks the versions a change touches and the JDK each runs on, and the runs and checks are data (`ci/runs.tsv`,
   `ci/checks.tsv`). The smoke scripts take the loader version as a parameter.
5. **A platform profile** (data, per target, part of the cache key): the descriptor path and dialect, the
   platform's package prefixes and provided libraries, who provides MixinExtras, the data-pack keys, the Mixin facts
   (absorbing `mixin.*` from `version.properties`), the loader hook map, the rename table and the coremod-private
   fields, plus the runtime namespace. Two small interfaces where data isn't enough: the descriptor writer and the
   enum extension strategy. A second `MappingSupplier` for SRG. The descriptor part is in (F3 needs it):
   `PlatformDescriptor` in `core` gives the descriptor's path, its writer, the overlay manifest's extra attributes
   and whether the platform reads enum extension files; the loader passes it in `Pipeline.Input`, NeoForge's being
   `PlatformDescriptor.NEOFORGE` (today's `ModsTomlWriter`), Forge's `PlatformDescriptor.FORGE` (for both Forge
   branches: `META-INF/mods.toml` with `mandatory` dependencies, mixin configs in the manifest's `MixinConfigs`, no
   enum extensions). A Forge version's own descriptor (Forge 47's) extends `PlatformDescriptor.Forge`, so it answers
   Forge's for whatever it doesn't change (PLAT-6). `NestedNeoForgeJars` takes the nested jars' descriptor path the same way. The rest follows as
   each branch needs it.
6. **Tests that name NeoForge** (`NestedNeoForgeJarsTest`, `MultiLoaderJarsTest`, `PlatformRenamesTest`, …) run
   against the NeoForge profile, so a branch can run them against its own.

## 7. Roadmap

### forge-legacy (1.20.1)

| Phase | Work | Exit criterion |
|---|---|---|
| L0 Evaluation (done) | This document; decisions D1 to D6. | Decisions recorded (§8). |
| L1 Seams on `main` | §6, items 1 to 6, by pull request (items 1 to 4 done, and item 5's descriptor part; the rest of 5, and 6, as the branches need them). | `main` green on all four versions after each; `core` builds at release 17. |
| L2 Scaffolding | Merge `main` into `forge-legacy`; `mc/forge-legacy/1.20.1` on `legacyforge` (R1 settled first); Fabric API 0.92.12 plan (which modules native); compile only. | `:mc:forge-legacy-1.20.1:fabricatedJar` builds in CI (done: the project in #71, and the Fabric API plan). |
| L3 Discovery and translation | forgespi 7 adapter (locator, dependency locator, language provider, nested jars); Intermediary → SRG composer from MCPConfig; Forge descriptor writer; MixinExtras provision; class transforms through `ITransformationService`. | The test mods' server smoke passes on Forge 47.4 (entrypoints, registries, mixins, access wideners). Done (#88, #89, #92, #93, #97, #98, #100): the adapter (the forge branch's, ported), `MappingComposer.composeSrg`, `ForgeDescriptor` (Forge's dialect, 1.20.1's `pack_format`, Forge as the report's loader), the transformation service, the main and server entrypoints in Forge's registry events with the registries open, MixinExtras 0.5.5 nested in the in-game mod for Forge's jar-in-jar locator. The gated smoke passes 20 checks: discovery, translation, the in-game mod, packs, entrypoints, an item registered by Intermediary names and kept after freezing, a private field read through the access widener, a mixin in SRG names, a `@WrapMethod`, an injected interface, a stripped client method, and Forge's loading warnings naming a Fabric mod that wasn't loaded (#103). |
| L4 Native Fabric API | Lifecycle, registries, networking on `SimpleChannel`, resource loader, events, transfer on `LazyOptional` capabilities, the old renderer API; client smoke with HeadlessMC and mc-runtime-test (done, `bd45389`). First, from the informational run with the official Fabric API 0.92.12 jar (#107: 36 modules load, 13 client-only are skipped): pre-flight disables registry sync (`DebugLevelSource` fields), both loot modules (`LootTable.pools` is a `List` on Forge), interaction events, dimensions (`changeDimension` takes an `ITeleporter`) and tags, so those come first; the server then stopped on the furnace hook (ALLOW-1, fixed in `core`). | Server and client smoke gates green; Fabric API 0.92.12 boots. |
| L5 Corpus and stabilisation | 1.20.1 corpus from Modrinth; pre-flight repairs against Forge 47's patches, vanilla code through MCPConfig; Fabric's Mixin fork features measured (R2). | Release criteria met (`CONTRIBUTING.md`, *Releasing*). |

**Where it stands.** Minecraft Forge for 1.20.1 (Forge 47.4) and other legacy versions, built with ModDevGradle's
`legacyforge`. L3's server smoke passes on Forge 47.4.28, a gate since #97: a translated Fabric mod is discovered,
remapped to the names Forge runs the game with (Mojang's classes, SRG's members, composed from the files Forge's
installer leaves), loads, runs its main and server entrypoints in Forge's registry events with the registries open,
registers an item by Intermediary names, reads a private field its access widener opens, has its mixins applied (one
through MixinExtras 0.5.5, which Fabricated nests for Forge 47, which ships none), its injected interfaces added and
its other side's members stripped (#88, #89, #92, #93, #97, #98, #100: 19 checks; §3 and
§7). With the official Fabric API 0.92.12 jar passed through, the server starts on Forge 47 (#123): 38 modules'
main entrypoints run, after PLAIN-1, CTOR-2, ACC-2, CAPTURE-3, LOCAL-3 and ARGS-1 on `main`, and the branch's plan
leaving out registry sync's `SaveLoadingMixin`, which replaced Forge's list of data pack registries (its biome and
structure modifiers) with vanilla's; the Fabric mods' dynamic registries are added to Forge's list instead. With
FINAL-1 and FINAL-2 on `main` the recipe API's entrypoint runs too: all 38 modules' main entrypoints (#125). The
minecraft mod container holds vanilla's resources (#130), and the tag API loads (#131) and reads tag files'
`fabric:remove` (#132). With #132 the in-game mod is reobfuscated to SRG's names and has mixins of its own, with the
refmap Mixin's annotation processor writes: the base of every native module (L4). The first, `fabric-biome-api-v1`
on Forge 47's biome modifiers (#135, a port of BIOME-1), applies Fabric's biome changes where Forge reads them, and
Forge's field-to-method coremod applies again (upstream's access widener had opened `Biome.climateSettings`, which
the coremod needs private, so its whole biome transform failed while Fabric API was installed): a spawn and a
temperature added to plains reach the biome Forge reads, with and without Fabric API. `fabric-loot-api-v2` and
`fabric-loot-tables-v1` are native since #138, with `fabric-api-base` (they were disabled: Forge 47's loot pools are
a list): Fabric's loot events run where `LootDataManager` applies the parsed tables, and the test mod's pools added
through both versions and its replaced table are in the tables the game keeps, each event seeing its table's
source. `fabric-dimensions-v1` is native since #141: Forge 47 moved vanilla's dimension change into its own
`changeDimension`, which takes a teleporter, so the End hook gives a Fabric teleport a teleporter that asks for no
portal and isn't vanilla's (no obsidian platform, no credits leaving the End), and upstream's codec hook is left to
Forge's own lenient codec (its fix for MC-197860). An armor stand teleported to the End lands at its target with no
platform built, with and without Fabric API, and with Fabric API every module of 0.92.12 loads. Fabric mods' fluids
have Forge fluid types since #151 (the forge branch's port): Forge 47's `travel` moved an entity in any mod fluid as
in water, so a Fabric fluid that isn't water leaves it to move as through air. The test mod registers two fluid
families in Intermediary's names, and both runs report their types registered under their ids, lava's light, the
block's description id, water to entities only where tagged, and a pig falling through the other. The in-game mod's
MixinExtras injectors now have their targets in the refmap too (MixinExtras' annotation processor beside Mixin's,
which left `travel` in Mojang's name at first), and Forge's own members are marked unremapped. Fabric mods' client
entrypoints run since `bd45389` (the forge branch's port), right after the main ones in Forge's registry events, and a
client run with HeadlessMC and mc-runtime-test is a gate (`ci/forge-legacy/smoke-client.sh`): the client joins a
singleplayer world, and the test mod's client entrypoint runs after its main one with Fabric Loader's game instance
set. mc-runtime-test's 1.20.1 build runs the game tests it finds before quitting, and exits with an error if one
fails. With the official Fabric API jar too, the client reaches a world (an informational run). `fabric-rendering-v1`
loads there since COLOR-1, its colour provider lookup reading Forge's maps by registry holder, past CTOR-3, PRE-16 and
SHADER-1, which its shader hooks met on Forge 47. `fabric-particles-v1` is native since PART-1 (it was disabled:
Forge 47 keeps the particle engine's factories by the type's id, where upstream's accessor read them by raw id): the
in-game mod registers Fabric's factories and their sprite sets through the engine's own methods, and asks the block
dust tint event where Forge decides the tint, which replaced the check upstream's hook looks for. A factory the test
mod registers is found by the engine, with its sprite in the particle atlas, with and without Fabric API, and with
Fabric API no module is disabled on the client any more (run 40463821244).
Forge 47 needs the same block break and bed bridges as Forge 61 to 66 (BREAK-1, SLEEP-1), and Fabric's sleep time
event answers Forge 47's own, which replaced the day check upstream's hooks look for (SLEEP-2). Fabric's use and attack
callbacks need no bridge: upstream's hooks apply, as on Forge 61 to 66. Its patched classes are
compiled from Forge's sources, so their lambdas carry javac's names where Fabric mods name vanilla's by their SRG names:
pre-flight finds the lambda Forge's class creates in vanilla's place (LAMBDA-6), which applies Fabric API's hooks into
waking up from a bed and into loot tables' conditions. Its Mixin, 0.8.5, refuses a static `@Inject` handler on a method
that takes `this`, which the later releases take: Fabric API's hooks into the two mouse lambdas Forge's patch made take
`this` go through a bridge that does, and those into the key lambda whose captured values it reordered get them in
vanilla's order, placed by their use in vanilla's lambda (LAMBDA-7), so Fabric's screen mouse and key events run.
Model loading loads since CTOR-4: Forge's Mixin 0.8.5 takes a hook into a constructor only at a return, so pre-flight
names Fabricated's own injection point in place of one placed after the constructor's `super()` call (CORPUS-103, which
replaced CTOR-4's wrapper of a call). The in-game loader registers the point with Mixin; it finds what the hook's point
finds, moved as that was, and Mixin takes it anywhere there. That also applies Fabric API's hook into `Commands`'
constructor, so Fabric mods' commands register (checked with Fabric API, on the server and the client), and Dripstone
Fluid Lib's into `Minecraft`'s, shifted past the particle engine's construction. Forge 47 moved
the code of the model baker's `bake` into an overload that also takes the sprite getter; pre-flight moves Fabric API's
before-bake hook, a variable modifier picking its local by type, there as it moves the others (MODEL-3). Fabric's
networking needs no `SimpleChannel` port: with Fabric API, a ping the client sends on a channel as it joins comes back
from the integrated server (run 40459233646). Fabric's storages reach Forge 47's old capabilities on blocks and fluid
storages in items, both ways: a Forge handler, which moves at once or simulates, seen as a Fabric storage only simulates
until the outermost transaction commits, and an item's handler and storage change the item by replacing it, as both
sides' own do. Item storages in items have nothing to cross to: Fabric API for 1.20.1 has no lookup for them
(`ItemStorage.ITEM`). NeoForge needs no legacy branch.

### forge

| Phase | Work | Exit criterion |
|---|---|---|
| F0 Evaluation (done) | This document; decision D5. | Decided: ForgeGradle. |
| F1 Seams on `main` | The same as L1, plus nothing Forge-only: EventBus 7 bridges live in the branch's `mc/*`. The branches' build plugins are pinned in `main`'s `settings.gradle` (done). | |
| F2 Scaffolding | ForgeGradle build for 1.21.11 (Forge 61) and 26.x (64 to 66); compile only. | Jars build in CI (done: 1.21.11, #72; 26.x, #74). |
| F3 Discovery and translation | forgespi 8 adapter (shared design with L3; designed in §4.1, in the order given there); descriptor writer; class transforms. | Server smoke on one version. Steps 1 to 4 done (#85, #87, #90, #95, #96, #99): 18 server checks on Forge 61 and 64 to 66, the main and server entrypoints in Forge's registry events with an item registered and kept. Step 5 done (#102): a Fabric mod that wasn't loaded is named in Forge's loading warnings (19 checks). The client's entrypoints run since `86360bc`, with a gated client run. |
| F4 Bridges | Native Fabric API modules against EventBus 7, old capabilities, `ChannelBuilder` networking, `AddGuiOverlayLayersEvent`. First, from the informational runs with the official Fabric API jars (#108): Forge 61 to 66 run SpongePowered's Mixin 0.8.7, which stopped Forge 64 to 66 on Fabric API's JAVA_25 level (LEVEL-1, fixed in `core`); Forge 61 stopped at bootstrap on the furnace hook, as Forge 47 did (ALLOW-1, fixed in `core`). Pre-flight disables dimensions (`TaggedChoice` is a library class there), tags and datagen (methods Forge's patches add), and on 26.x object builder (Forge changed `AttributeSupplier.Builder`'s field), data attachment (needs it) and content registries (Forge's fluid hooks), so those come first. | Server and client smoke gates on every version. |
| F5 Corpus | As L5. | Release criteria. |

**Where it stands.** Minecraft Forge 52 and 61 to 67 for the versions `main` covers, built with ForgeGradle. Forge 52
(Minecraft 1.21.1) builds on `forge` since #463, with Forge 61 to 66's discovery services (`loader/forge-shared`'s
`src/modern`: securemodules, Mixin 0.8.7 and Mojang's names) and the code it compiles as other Forge versions do in
`mc/forge-shared`, and its own in-game mod beside that, as it has EventBus 6 and 1.21.1's game
(`mc/forge/1.21.1/gradle.properties`). F3 steps 1 to 4 done:
on Forge 61 (1.21.11) and 64 to 66 (26.x) a translated Fabric mod is discovered, loads, runs its main and server
entrypoints in Forge's registry events with the registries open, registers an item that stays in the frozen registry,
has its mixins applied, its injected interfaces added and its other side's members stripped, and the report names
Forge (#85, #87, #90, #95, #96, #99: 18 server checks on each version; §4.1). With the official
Fabric API jar passed through, the server starts on all four (#122): Forge 64 and 65 once ARGS-1 took a
`@ModifyVariable`'s argument by its slot, Forge 66 once its plan left out the loot and advancement API's loading hooks,
which cast what Forge 66 decodes as an `Optional` (its conditional data); seven modules load without some of their
mixins, where Forge's code differs. The tag API loads too since #134 (it was disabled: Forge's `TagFile` has its own
`remove`): the plans leave out the members `main` leaves out on NeoForge, and the in-game mod's first mixin reads tag
files' `fabric:remove` into Forge's list, checked with and without Fabric API (one more module's entrypoint runs on
Forge 61 and 66). `fabric-loot-api-v3` is native on all four since #137 (a port of `main`'s, with `fabric-api-base`
native too, which its events need without a Fabric API jar): Fabric's loot table events run from Forge's
`LootTableLoadEvent` on Forge 61 to 65 and from a hook into the registry decode on Forge 66, whose loot skip is
gone; a test mod's pool added in `MODIFY` reaches dirt's table, with and without Fabric API. The in-game mod's own
mixins use no MixinExtras sugar: without Fabric API, Forge's MixinExtras couldn't load the Mixin class `@Local`
needs and the server didn't start (caught on #137's first run). `fabric-dimensions-v1` loads since #140: the plans
leave out its DataFixerUpper mixins, which Forge loads without mixin support, and `V2832Mixin`, which casts to the
interface they add. `fabric-object-builder-api-v1` loads on Forge 64 to 66 since #142, and
`fabric-data-attachment-api-v1` with it: Forge keeps an attribute builder's entries in a map of its own, so the plans
leave out upstream's accessor of vanilla's, and a pseudo mixin in the in-game mod copies an entity type's defaults
for `FabricDefaultAttributeRegistry.MODIFY` with Forge's constructor. MODIFY runs in Forge's attribute modification
event: upstream's hook fired as the built-in registries froze, which Forge does at bootstrap, before any Fabric mod
had registered a listener. A cow's armor set through MODIFY is what the game reads on all three (with Fabric API).
Content registries (Forge 64 to 66) and data generation (all four) load since #144, without the hooks Forge's code
can't take: content registries' four swimming hooks (Forge decides swimming from fluid types), and data generation's
mixins that add methods Forge's classes already declare or hook block loot iteration Forge replaced, lost in data
generation only. With the official Fabric API jar, no module is disabled on any of the four any more. Fabric API's
advancement events run on Forge 66 since #146: the in-game mod wraps Forge's conditional decoding of each advancement
and runs upstream's code on the advancement inside (upstream's hook, which casts what Forge decodes, stays left out);
a vanilla advancement's reward set through `MODIFY` is what the server loads on Forge 65 and 66 (with Fabric API).
Fabric's storages reach Forge's capabilities on blocks and fluid storages in items on all four, both ways, as on Forge
47; a fluid carrying data doesn't cross, as Fabric's variants carry components where Forge's stacks carry a tag, and a
tank item's stack is changed in place through a patch of its components. Item storages in items cross too (`forge`
#298): Forge code puts items in a Fabric mod's bag through Forge's item handler of its stack, and Fabric code in a
Forge mod's through `ItemStorage.ITEM`. Forge's handler of a stack can't hand back another stack, so a move that would
leave another item, or a different count of it, in the bag's place doesn't happen through it.
Fabric mods' fluids have Forge fluid types since #147 (a port of `main`'s): Forge throws "Mod fluids must override
getFluidType" for any fluid without one, which every Fabric fluid is, so the in-game mod gives each family one,
registered under its source's id and read from Fabric's attributes and the fluid's tags, and an entity moves through a
Fabric fluid that isn't water as through air, as on Fabric (Forge moved it as through lava). Its check passes in both
runs on all four, with Fabric API once HIDE-1 on `main` renamed `fabric-entity-events-v1`'s private `self()`, which
had hidden Forge's `IForgeLivingEntity.self()` from every mob. Fabric mods' client entrypoints run since `86360bc`, in
Forge's registry events right after the main ones, with the registries still open and Fabric Loader's game instance
set: Forge starts loading mods inside `Minecraft`'s constructor, so the instance exists by then. A client run is a gate
on all four versions (`ci/forge/smoke-client.sh`): HeadlessMC starts the Forge client headlessly with the test mod,
mc-runtime-test's Forge build joins a singleplayer world and quits, and the run checks the client entrypoint, its
order after the main one, the game instance, and the server runs' registry, CORPUS-31 and CORPUS-32 checks. Its first
runs found REG-5, a crash CORPUS-32's late freeze caused on every Forge 61 to 66 client. Next: native modules on
Forge's events where `main` has them on NeoForge's (entity and interaction events). A second client run, with the
official Fabric API jar, is informational: it found FLUID-3 (Forge 61), NET-8 and SUPER-1 (Forge 64 to 66), and with
them fixed the client reaches a world on all four. On Forge 61 `fabric-rendering-v1` and the renderer modules load
since COLOR-1 (the colour provider lookup reads Forge's map by registry holder) and LOCAL-4 (Indigo's capture of
vanilla's map of buffers by layer), as on Forge 64 to 66, where Indigo draws Fabric models since SUPER-1; on all four
the data generation module loads on the client since DATAGEN-2, and a command registered through Fabric API's event
reaches the server's dispatcher (its hook marked unsafe, CTOR-2). Forge 61's `TerrainParticle` decides the tint of a
block's breaking particles through its block extensions, where upstream's block dust tint hook looks for vanilla's grass
check, so the in-game mod asks Fabric's event there, as Forge 47's module does (PART-2, run 40465983140). On all four,
and on Forge 47, Forge's `destroyBlock` and its bed handling don't make the calls upstream's block break and bed hooks
look for, so the in-game mod fires Fabric's block break events and asks its bed occupation and sleeping direction
events at Forge's calls (BREAK-1, SLEEP-1; without that, a block a Fabric mod admitted as a bed became a red bed). Its
hooks use no MixinExtras sugar, which Forge's Mixin can't serve without Fabric API installed. Fabric's use and attack
callbacks need no bridge: upstream's hooks apply to Forge's interaction code, as the test mod checks on all four.
Forge 61's and 64's `hurtServer` drop vanilla's copy of the damage before blocking, which upstream's after-damage hook
reads (by name on Forge 64, where it was left out, and by position on Forge 61, where it read the damage a shield
blocked), so the in-game mod fires that event there (DAMAGE-1).

Forge 67 (Minecraft 26.4, Java 25) builds from `mc/forge/26.4`, which compiles the folders `mc/forge` shares with the
other 26.x versions but not the two that end at 26.3 (`commonto263`, `common26to263`): what they hold, fluids, the
registry freeze, model data and the screen draw events, changed in Forge 67, and 26.4 has its own half. It is a beta,
as NeoForge 26.4 is: its server runs pass locally with the test mods alone and with Fabric API's jar (2026-12-13), no CI
run has covered it, and no client has run in a game. What differs from Forge 66 is in `COMPATIBILITY.md`'s *Minecraft
26.4 on Forge*.

Order: `main` first, always. L1 serves both branches; after it, L2 to L5 and F2 to F5 can proceed in either order
or in parallel, as the owner sets priorities. The two branches' adapters share their shape (forgespi 7 and 8 have
the same locator interfaces), so the second one is a port of the first.

## 8. Risks and decisions

| ID | Risk | Mitigation |
|---|---|---|
| R1 | ModDevGradle `legacyforge` on Gradle 9.7 is untested upstream. | Settled: `forge-legacy`'s first CI run built the 1.20.1 project with `legacyforge` on Gradle 9.7.0 (#71). Should a later Gradle break it, fix forward (a ModDevGradle update on `main`): a branch-local older wrapper won't do, as the branch takes `main`'s Gradle wrapper with every sync. |
| R2 | Fabric mods for 1.20.1 were built against Fabric's Mixin fork (0.12.5 to 0.15.5); upstream 0.8.5 may lack what they use. | Measure on the corpus in L5; pre-flight reports the gap per mod rather than crashing. |
| R3 | Discovery: the locator jar leaves normal mod loading, and a language provider must sit in the plugin layer; how a single download carries all three parts is UNVERIFIED. | A layout for Forge 61 to 66 read through in source, with two fallbacks (§4.1); prototyped in F3 (and L3) before the bridges. |
| R4 | SRG names: every name-bearing data file (access transformers, refmaps, rename tables) must target members by SRG name. | One mapping table drives all of them, as Intermediary → Mojang does today. |
| R5 | CI cost: every target adds about 25 minutes per run. | A quick check of one version per touched platform on each push, the full matrix on the task's pull request into its base branch (2026-10-27, replacing D6); docs-only changes build nothing. |

Decisions (the owner's, 2026-10-21; D3 and D4 delegated, both provisional until the phase that fixes them):

- **D1:** 1.20.1 targets MinecraftForge 47.4, on `forge-legacy`; NeoForge's 1.20.1 fork is not a target (2026-10-25).
- **D2:** Java 17 constraints are kept from now on: the shared modules' main code compiles at `release = 17` (§6
  item 1, done), so `main` can't write code the legacy branch can't load.
- **D3:** native on 1.20.1 is `main`'s native set where Fabric API 0.92.12 has the module; fixed in L2 against the
  1.20.1 corpus.
- **D4:** the 1.20.1 release criteria are `main`'s gates: server and client smoke, the client module gate, Fabric API
  booting, and corpus runs with no crash and every mod left out reported with its reason.
- **D5:** modern Forge builds with ForgeGradle (7.0.40, pinned in `settings.gradle`: Gradle 9.3 or later; builds on
  9.7.0, #72).
- **D6:** CI runs on secondary branches for pull requests only; a push builds only `main` (already so in
  `build.yml`). Replaced on 2026-10-27: one pull request per task into its base branch (`main`, `forge` or
  `forge-legacy`) runs the full matrix for the versions it touches, and each push to a working branch gets the quick
  check (`claude.md`, *Working rules*).
