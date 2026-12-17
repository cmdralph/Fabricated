<p align="center">
  <img width="835" height="260" alt="fabricated-banner-1280x400" src="https://github.com/user-attachments/assets/0c57fc67-fe07-4fb8-942b-10f4a5080d96" />
</p>

---

<div align="center">

[![Builds](https://img.shields.io/github/actions/workflow/status/cmdralph/Fabricated/ci.yml?label=Builds&branch=main&style=for-the-badge&logo=githubactions&logoColor=white)](https://github.com/cmdralph/Fabricated/actions/workflows/ci.yml?query=branch%3Amain)
[![Nightly Builds - NeoForge](https://img.shields.io/badge/Nightly-NeoForge-blue?style=for-the-badge&logo=githubactions&logoColor=FFFFFF)](https://nightly.link/cmdralph/Fabricated/workflows/ci/main)
[![Nightly Builds - Forge](https://img.shields.io/badge/Nightly-Forge-blue?style=for-the-badge&logo=githubactions&logoColor=FFFFFF)](https://nightly.link/cmdralph/Fabricated/workflows/ci/forge)
[![GitHub Release](https://img.shields.io/github/v/tag/cmdralph/Fabricated?label=Release&style=for-the-badge&logo=github)](https://github.com/cmdralph/Fabricated/tags)
[![CurseForge](https://img.shields.io/curseforge/dt/1775427?label=CurseForge&style=for-the-badge&logo=curseforge&logoColor=white&color=orange)](https://www.curseforge.com/minecraft/mc-mods/fabricated-neoforge)
![Minecraft Versions](https://img.shields.io/badge/Minecraft-1.19.2%20%7C%2026.4-62B47A?style=for-the-badge&logo=minecraft&logoColor=white)
[![License](https://img.shields.io/github/license/cmdralph/Fabricated?style=for-the-badge&color=lightgrey)](https://github.com/cmdralph/Fabricated/blob/main/LICENSE)

</div>

---

Fabricated is a NeoForge mod that loads **Fabric mods and libraries on NeoForge**, for Minecraft
**1.21.1, 1.21.11, 26.1.2, 26.2, 26.3 and 26.4**. Put Fabricated and your Fabric mods in the `mods` folder, and they load
next to your NeoForge mods.

It's built to be:

- **Lightweight.** No dependencies beyond what NeoForge already ships. Translation results are cached, so
  later launches re-check memoised file hashes instead of translating again (NeoForge mods' nested jars are still
  read each launch). Fabricated itself adds nothing to the game.
- **Robust.** Broken Fabric mods are disabled and not allowed to crash your game, whenever that can be decided
  before their code runs. Everything is explained in `logs/fabric-bridge-report.txt`.
- **Safe.** Mod jars are treated as untrusted input. Fabricated never runs mod code while translating, never
  modifies your mod jars, never touches the network, and has no telemetry.

> **Status: beta (v0.6.0-beta.4).** Nearly every Fabric API module loads, and every platform and version is held to
> the same bar in CI, but Fabric mods that patch code NeoForge changed can still lose that hook, or be disabled before
> they run. Read
> [What works today](#what-works-today) before relying on it.

**Platforms and branches.** This README is about NeoForge. Builds for Minecraft Forge, for dedicated servers and
clients, are on their own branches, held to the same bar; the [support matrix](docs/COMPATIBILITY.md#support-matrix)
says what works on each loader and Minecraft version, and
[*Unsupported on Forge*](docs/COMPATIBILITY.md#unsupported-on-forge) what Forge doesn't support yet:

| Branch | Platform | Minecraft | Jars |
|---|---|---|---|
| [`main`](https://github.com/cmdralph/Fabricated/tree/main) | NeoForge | 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3, 26.4 (beta) | `fabricated-neoforge-<version>+mc<minecraft>.jar` |
| [`forge`](https://github.com/cmdralph/Fabricated/tree/forge) | Minecraft Forge 52 and 61 to 67 | 1.21.1, 1.21.11, 26.1.2, 26.2, 26.3, 26.4 (beta) | `fabricated-forge-<version>+mc<minecraft>.jar` |
| [`forge-legacy`](https://github.com/cmdralph/Fabricated/tree/forge-legacy) | Minecraft Forge 43 and 47 | 1.19.2 (beta), 1.20.1 | `fabricated-forge-<version>+mc<minecraft>.jar` |

Each platform is on its own branch: `main` holds the shared engine and NeoForge, `forge` and `forge-legacy` the shared
engine and their own platform. The engine changes on `main` only, and reaches them through a sync pull request
(`scripts/sync-platform-branch.sh`). Each branch's README says how to install its jars.

---

## What works today

Every version below is tested in CI with Fabric test mods. Tests cover Fabric entrypoints (main,
server and client), the Fabric Loader API, registering content, the native Fabric API modules, access
wideners, mixins, and the isolation of broken mods (for example a missing dependency or an impossible mixin).

| Minecraft | NeoForge | Java | Fabric mods use | Status |
|---|---|---|---|---|
| 1.21.1 | 21.1.265 | 21 | Intermediary names (remapped at load) | ✅ test mods pass |
| 1.21.11 | 21.11.45 | 21 | Intermediary names (remapped at load) | ✅ test mods pass |
| 26.1.2 | 26.1.2.116 | 25 | Mojang names (no remapping) | ✅ test mods pass |
| 26.2 | 26.2.0.90 | 25 | Mojang names (no remapping) | ✅ test mods pass |
| 26.3 | 26.3.0.95 | 25 | Mojang names (no remapping) | ✅ test mods pass |
| 26.4 | 26.4.0.34-beta | 25 | Mojang names (no remapping) | 🧪 beta, as NeoForge 26.4 is: test mods pass on a server, not yet checked in a client |

**Fabric API** is the big caveat. Most Fabric mods need it, and many of its modules patch Minecraft code
that NeoForge has already changed. Fabricated handles this per module:

- **Native**: Fabricated ships the module itself. Today that is `fabric-api-base`,
  `fabric-lifecycle-events-v1`, `fabric-networking-api-v1` (login queries excepted),
  `fabric-resource-loader-v1` (`fabric-resource-loader-v0` on 1.21.1), `fabric-registry-sync-v0`,
  `fabric-entity-events-v1`, `fabric-object-builder-api-v1`, `fabric-item-api-v1`, `fabric-block-api-v1`,
  `fabric-events-interaction-v0`, `fabric-loot-api-v3`, `fabric-content-registries-v0`,
  `fabric-transfer-api-v1`, `fabric-api-lookup-api-v1`, `fabric-menu-api-v1` (`fabric-screen-handler-api-v1`
  on 1.21.1 and 1.21.11), `fabric-biome-api-v1`, `fabric-crash-report-info-v1`, and on 1.21.1 `fabric-particles-v1`
  and `fabric-key-binding-api-v1`.
- **Pass-through**: the module is loaded from the official Fabric API jar you install. Fabricated checks
  every mixin against NeoForge's code before loading it ("mixin pre-flight"). Modules whose mixins can't
  apply are disabled, along with every mod that requires them, with an explanation.
- **Unsupported**: the development-only game test modules. Data generation passes through: mods' runtime code
  uses its classes, and it generates nothing unless the `fabric-api.datagen` property is set.

Fabric API modules that can't work are disabled, and the rest load. So Fabric mods that only require Fabric Loader API, 
`fabric-api-base` or pass-through modules that survive pre-flight work today, including mods that add 
reload listeners, built-in packs, their own registries, items and blocks using Fabric's item and block APIs, 
entities with default attributes, block entity types, data attachments or Fabric's interaction events. 
Loot table events, content registries and Fabric's transfer API work too. Per-module details are in [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

**Forgified Fabric API and Sodium for NeoForge** can share the game with Fabricated. A Fabric API module another mod
provides (Forgified Fabric API's modules, the ones Sodium bundles) is that mod's: Fabricated's own copy stands down and
Fabric mods use the provider's. Fabric Loader's API is always Fabricated's: another jar's copy (Forgified Fabric Loader)
is left out as NeoForge reads it. The report says who provides what. **Sinytra Connector** can't run beside
Fabricated (both load Fabric mods): with both installed, or two Fabricated jars, the launch stops with an error naming
them. Details in [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md#mods-that-bring-fabric-api-or-fabric-loader).

Fabric mods can also reach and integrate with NeoForge mods: a Fabric mod's plugins for JEI, REI, Jade, WTHIT and
Simple Voice Chat are found by those mods' NeoForge builds (EMI's are converted too, untested in CI), its config
screen opens from NeoForge's mod list, and its mixins into an installed NeoForge mod are checked before the game
starts.

## What it does not support

- **Fabric API modules that NeoForge conflicts with**, until Fabricated implements them natively (see above).
- **A few Fabric builds Fabricated refuses**: WTHIT's (it refuses NeoForge itself) and the mixed renderer pairs
     (Iris's Fabric build with Sodium for NeoForge, and the reverse). The Fabric builds of Sodium, Iris, Essential,
     malilib and Flashback load on NeoForge and Forge, each checked in CI on every version Modrinth has them for, with
     the gaps [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) lists (Sodium's Fabric build meshes NeoForge's fluids and models
     the Fabric way; prefer Sodium for NeoForge where it exists). `loadUnsupported` loads a refused build for testing.

- **Mods that use Fabric Loader internals** (`net.fabricmc.loader.impl.*`). Only the public Fabric Loader
  API is provided.
- **Fabric mods built for another Minecraft version.** A Fabric mod for 1.21.11 won't run on 26.x and vice
  versa, just as on Fabric.
- **Mixins into library classes** (DataFixerUpper, Brigadier, the JDK). NeoForge loads those without mixin
  support. Pre-flight detects this: a mixin nothing outside it calls into is left out and the mod loads without that
  feature; otherwise the mod is disabled instead of letting it misbehave.
- **Multiplayer client testing.** CI starts a client into a singleplayer world, which covers the client and the
  integrated server, but not a client joining a separate dedicated server.

## Installing

1. Install NeoForge for your Minecraft version with the official installer (client or server).
2. Download the Fabricated jar for **your exact Minecraft version**, `fabricated-neoforge-<version>+mc<minecraft>.jar`,
   from the [releases](https://github.com/cmdralph/Fabricated/releases) or
   [CurseForge](https://www.curseforge.com/minecraft/mc-mods/fabricated-neoforge), and check it against the release's
   `SHA256SUMS.txt`.
3. Put it in the `mods` folder.
4. Put your Fabric mods in the same `mods` folder. If they need Fabric API, add the **official Fabric API
   jar** for your Minecraft version. Fabricated doesn't include or download it, and only loads the parts
   that work on NeoForge.
5. Start the game. Open `logs/fabric-bridge-report.txt` to see what loaded and why anything didn't.

On **1.21.1 and 1.21.11**, Fabric mods use Fabric's Intermediary names, so Fabricated remaps them to Mojang's
names on first load. It needs Mojang's mapping file, which the NeoForge installer already downloads. Nothing
is fetched at runtime.

If a mod exists for both loaders, Fabricated uses the NeoForge version: NeoForge cannot load two mods
with the same id. Remove the NeoForge jar to use the Fabric one.

## Troubleshooting

**Where do I look first?** `logs/fabric-bridge-report.txt`. It is rewritten on every launch, and `/fabricated
report` regenerates it. It lists every Fabric mod with its status (loaded, disabled, rejected, provided
natively, skipped), the reason, and a suggested fix. It also has the Fabric API plan, mixin pre-flight
results, access-widener notes and timings. In game, `/fabricated` prints a one-line summary and `/fabricated disabled`
lists the Fabric mods that didn't load, with why. `/fabricated why <mod>` tells one mod's outcome and the suggested
fix, and `/fabricated disable <mod>` (or `enable <mod>`) switches a mod off (or on) in `config/fabricated.json` from
the next launch, without editing the file by hand (comments in the file aren't kept). On a server, all but the summary work from the console only.

**The game stopped?** When a Fabric mod is involved, `logs/latest.log` and the crash report hold Fabricated's
[diagnostics block](docs/COMPATIBILITY.md#troubleshooting-the-diagnostics-block): it names the mod, its mixin or class,
and what Fabricated does about it.

| You see | Meaning | What to do |
|---|---|---|
| "requires X, which is not installed" | A dependency is missing | Install X for the same Minecraft version. If X is a Fabric API module, check the "Disabled" section: it may have been disabled itself. |
| "Mixin pre-flight failures" | A mixin targets code NeoForge changed | Usually needs the mod (or Fabricated) to be updated. If the feature is optional, skip that mixin (see below). |
| "references code that does not exist at runtime" | The mod calls a Minecraft method NeoForge changed or removed | Fabric API modules with this problem are disabled, unless Fabricated loads the module without the one the code needs (the code then never runs). Other mods still load, with a warning, and may crash when that code runs (`strictLinkage: true` disables them too). The mod needs an update. |
| An error screen naming a Fabric entrypoint | A mod's initializer threw an exception | Update or remove the mod, or set `"onEntrypointFailure": "disable"` to keep loading without it. |
| "packages … clash" | Two mods ship the same Java package (not allowed on NeoForge) | Remove one. Identical duplicate libraries are de-duplicated automatically. |
| "Known limit: …" | A documented limit of this loader and Minecraft version, which Fabricated can't work around | The line says what doesn't work and, where there is a way, what to do. Every known limit is in [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md). |

**Still stuck?** Open an issue with the [bug report form](https://github.com/cmdralph/Fabricated/issues/new?template=bug_report.yml):
it asks for the loader and the versions, the mod list, `logs/fabric-bridge-report.txt` and `logs/latest.log` (or the
crash report).

### Configuration: `config/fabricated.json`

The file is created with defaults on first launch. Unknown or invalid values fall back to the defaults with a
warning in the report, so a bad config never crashes the game.

```json
{
  "schema": 1,
  "onEntrypointFailure": "error",
  "strictDependencies": false,
  "strictLinkage": false,
  "cache": { "enabled": true, "verifyIntegrity": true, "maxUnusedLaunches": 5 },
  "limits": { "maxJarBytes": 268435456, "maxEntryBytes": 134217728, "maxTotalUncompressedBytes": 536870912,
              "maxEntries": 65536, "maxCompressionRatio": 100, "maxNestingDepth": 8 },
  "mods": {
    "examplemod": {
      "disabled": false,
      "skipMixins": ["examplemod.mixins.json:client.FooMixin"],
      "skipEntrypoints": ["client"],
      "aliases": ["example"],
      "ignorePreflight": false,
      "ignoreHints": false,
      "loadUnsupported": false
    }
  },
  "mojangMappingsPath": null
}
```

| Setting | Effect |
|---|---|
| `onEntrypointFailure` | `error` (default): an exception in a Fabric initializer stops on NeoForge's error screen. `disable`: the mod is marked failed, its other entrypoints are skipped, and loading continues. Content it registered before failing stays registered; content it built but never registered is dropped, with an error naming it, so it can't stop the registries' freeze. |
| `strictDependencies` | `true`: a Fabric mod with unmet dependencies stops the game on the error screen instead of being skipped. |
| `strictLinkage` | `true`: also disable mods (not only Fabric API modules) that reference Minecraft code missing at runtime. |
| `cache.*` | Translation cache in `.fabricated/cache` in the game directory. Entries are hash-checked before use and deleted after `maxUnusedLaunches` launches without use. |
| `limits.*` | Safety caps applied to every jar (size, entry count, compression ratio, nesting). |
| `mods.<id>.disabled` | Don't load this Fabric mod. |
| `mods.<id>.skipMixins` | Drop specific mixins (`"config.json:Name"` or `"Name"`), or one member of a mixin (`"config.json:Name#member"`: a handler method, or a `@Shadow` field) so its other injections still apply. |
| `mods.<id>.skipEntrypoints` | Don't run these entrypoint types (`main`, `client`, `server`, `preLaunch`, or custom ones). |
| `mods.<id>.aliases` | Extra ids this mod satisfies as a dependency. |
| `mods.<id>.ignorePreflight` | Load the mod even if mixin pre-flight fails. It may crash. Use for testing only. |
| `mods.<id>.ignoreHints` | Ignore the mod's own `custom.fabricated` hints (see [docs/API.md](docs/API.md)). |
| `mods.<id>.loadUnsupported` | Load a mod whose Fabric build Fabricated refuses (WTHIT's) anyway; a mixed renderer pair stays refused. Expect it to misbehave; this exists for testing support for it. |
| `mojangMappingsPath` | 1.21.1 and 1.21.11 only: path to Mojang's mapping file if NeoForge's installer didn't leave one. |

## Known limitations

- **Fabric API coverage** is the main limit. See [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) for the
  per-module status on each Minecraft version. What is planned is in [docs/roadmap.md](docs/roadmap.md).
- **Hooks into code NeoForge replaced.** Where NeoForge replaced vanilla's code that a Fabric mod hooks, Fabricated
  puts vanilla's call back or points the hook at NeoForge's code where it can prove the hook then does what it does on
  Fabric. The others are left out, and the report says why. The known ones are listed, by mod, under
  [*Mixins NeoForge's code can't take*](docs/COMPATIBILITY.md#mixins-neoforges-code-cant-take-leave-1), and Forge's
  under [*Unsupported on Forge*](docs/COMPATIBILITY.md#unsupported-on-forge).
- **Mixin pre-flight is conservative.** It only reports what it can prove from bytecode. A mixin it can't
  evaluate (wildcard selectors, unusual injection points, a target in another Fabric mod) loads normally. If
  that mixin later fails as Mixin applies it, Fabricated's
  [diagnostics block](docs/COMPATIBILITY.md#troubleshooting-the-diagnostics-block), in the log and the crash report, names
  the Fabric mod and the mixin, and the next launch leaves the mixin out. Mixins into Minecraft, Fabric API and
  installed NeoForge mods (a Fabric addon of a mod's NeoForge build) are all checked.
- **No isolation after mod code runs.** Once a mod's code has run, Java can't unload it. Fabricated then
  explains failures instead of hiding them.
- **Fields NeoForge requires to stay private** (for example, `Biome.climateSettings`) are never widened,
  even if a Fabric access widener asks. A Fabric mod's reads of them call the getter NeoForge reads them through,
  as the game's own code does; code that writes them fails when it runs. The report lists every such case.
- **JPMS packages.** NeoForge requires every Java package to belong to exactly one mod. Fabric allows
  sharing, so clashing Fabric mods are de-duplicated (identical files) or one is disabled, and a package a NeoForge
  mod also has is that mod's.

## For mod developers

NeoForge mods can see which Fabric mods are loaded and run code once their initializers have run. Fabric mods can
detect Fabricated with `FabricLoader.getInstance().isModLoaded("fabricated")`. See [docs/API.md](docs/API.md).

## Building

See [CONTRIBUTING.md](CONTRIBUTING.md). In short:

```bash
./gradlew -Pfabricated.coreOnly=true build          # unit tests, no Minecraft needed
./gradlew :mc:neoforge-26.2:fabricatedJar :mc:neoforge-26.2:testmods   # build/libs/fabricated-neoforge-0.6.0-beta.4+mc26.2.jar
```

## Design and research

- [docs/roadmap.md](docs/roadmap.md): what comes next, the open findings and what is still unverified.
- [docs/FINDINGS.md](docs/FINDINGS.md): every fixed finding, with its cause and how its fix was verified.
- [docs/CHANGELOG.md](docs/CHANGELOG.md): what changed, newest first, and how it was verified.
- [docs/MIXINS.md](docs/MIXINS.md): every mixin Fabricated applies, with its target and injection point.
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md): how the pipeline, isolation, caching and security work.
- [docs/RESEARCH.md](docs/RESEARCH.md): verified facts about NeoForge, FML and Fabric that the design
  relies on.
- [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md): what works, per version and per Fabric API module.

## License

GPL-3.0, see [LICENSE](LICENSE). Third-party material (the Fabric Loader API and vendored Fabric API modules
under Apache-2.0, which GPL-3.0 can include, and Intermediary mappings under CC0) is listed in [NOTICE](NOTICE).
