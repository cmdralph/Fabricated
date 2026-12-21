<p align="center">
  <picture><source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/banner-dark.png"><img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/banner-light.png" alt="Fabricated: Fabric mods, running on NeoForge and Forge" width="100%"></picture>
</p>

<p align="center">
  Drop your Fabric mods in the <code>mods</code> folder, and they load next to your NeoForge mods.
</p>

<p align="center">
  <a href="https://github.com/cmdralph/Fabricated/releases"><img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/btn-download.png" alt="Download" height="36"></a>&nbsp;
  <a href="https://cmdralph.github.io/Fabricated-Wiki/"><picture><source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/btn-docs-dark.png"><img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/btn-docs-light.png" alt="Read the docs" height="36"></picture></a>&nbsp;
  <a href="https://cmdralph.github.io/Fabricated-Wiki/reference/compatibility/"><picture><source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/btn-grid-dark.png"><img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/btn-grid-light.png" alt="Compatibility" height="36"></picture></a>&nbsp;
  <a href="https://github.com/cmdralph/Fabricated/issues/new?template=bug_report.yml"><picture><source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/btn-bug-dark.png"><img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/btn-bug-light.png" alt="Report a bug" height="36"></picture></a>
</p>

<p align="center">
  <a href="https://github.com/cmdralph/Fabricated/actions/workflows/ci.yml?query=branch%3Amain"><img alt="Build status" src="https://img.shields.io/github/actions/workflow/status/cmdralph/Fabricated/ci.yml?branch=main&label=build&logo=githubactions&logoColor=white&style=flat-square&labelColor=1c1f26"></a>
  <a href="https://github.com/cmdralph/Fabricated/tags"><img alt="Latest release" src="https://img.shields.io/github/v/tag/cmdralph/Fabricated?label=release&color=f08a68&style=flat-square&labelColor=1c1f26"></a>
  <a href="https://www.curseforge.com/minecraft/mc-mods/fabricated-neoforge"><img alt="CurseForge downloads" src="https://img.shields.io/curseforge/dt/1775427?label=curseforge&logo=curseforge&logoColor=white&color=f16436&style=flat-square&labelColor=1c1f26"></a>
  <a href="docs/COMPATIBILITY.md#support-matrix"><img alt="Minecraft 1.19.2 to 26.4" src="https://img.shields.io/badge/minecraft-1.19.2_to_26.4-5cb874?style=flat-square&labelColor=1c1f26"></a>
  <a href="https://nightly.link/cmdralph/Fabricated/workflows/ci/main"><img alt="Nightly builds for NeoForge" src="https://img.shields.io/badge/nightly-NeoForge-6f8fbf?logo=githubactions&logoColor=white&style=flat-square&labelColor=1c1f26"></a>
  <a href="https://nightly.link/cmdralph/Fabricated/workflows/ci/forge"><img alt="Nightly builds for Forge" src="https://img.shields.io/badge/nightly-Forge-6f8fbf?logo=githubactions&logoColor=white&style=flat-square&labelColor=1c1f26"></a>
</p>

> [!WARNING]
> **Beta (v0.6.0-beta.5).** Nearly every Fabric API module loads, and every platform and version is held to the same
> bar in CI, but Fabric mods that patch code NeoForge changed can still lose that hook, or be disabled before they run.
> Back up your worlds, and read [What works today](#what-works-today) before relying on it.

> [!TIP]
> **There's a docs site:** [cmdralph.github.io/Fabricated-Wiki](https://cmdralph.github.io/Fabricated-Wiki/) has these guides with search, the
> [compatibility matrix](https://cmdralph.github.io/Fabricated-Wiki/reference/compatibility/) you can filter by loader and mod, and every doc and release note.


<br>

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/eyebrow-the-idea.png" alt="01 · The idea" height="20">

## Why Fabricated

<table>
<tr>
<td width="33%" valign="top">

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/card-bolt.png" alt="" height="36">

**Lightweight**<br>
No dependencies beyond what NeoForge already ships. Translation results are cached, so later launches re-check
memoised file hashes instead of translating again (NeoForge mods' nested jars are still read each launch). Fabricated
itself adds nothing to the game.

</td>
<td width="33%" valign="top">

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/card-shield.png" alt="" height="40">

**Robust**<br>
Broken Fabric mods are disabled and not allowed to crash your game, whenever that can be decided before their code
runs. Every decision is explained in `logs/fabric-bridge-report.txt`, with a suggested fix.

</td>
<td width="33%" valign="top">

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/card-lock.png" alt="" height="40">

**Safe**<br>
Mod jars are treated as untrusted input. Fabricated never runs mod code while translating, never modifies your mod
jars, never touches the network, and has no telemetry.

</td>
</tr>
</table>

### How it works

```mermaid
flowchart LR
    A["Fabric jars<br/>in mods/"] --> B["Safety checks<br/>zip limits, SHA-256"]
    B --> C["Dependencies and<br/>Fabric API plan"]
    C --> D["Translation, cached<br/>remap, mixin pre-flight,<br/>access wideners"]
    D --> E["Loaded by NeoForge<br/>next to your mods"]
    C -. "can't work" .-> R["Disabled, with the reason<br/>in the report"]
    D -. "can't work" .-> R
    classDef step fill:#1c1f26,stroke:#2c313c,color:#e6e9ef
    classDef good fill:#f08a68,stroke:#f08a68,color:#16181d
    classDef stop fill:#1c1f26,stroke:#f08a68,color:#f08a68,stroke-dasharray:4 3
    class A,B,C,D step
    class E good
    class R stop
```

Every step before NeoForge takes over reads the jars as bytes: no mod class is loaded or run until NeoForge loads the
game's mods. [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) has the full pipeline.

<br>

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/eyebrow-compatibility.png" alt="02 · Compatibility" height="20">

## Platforms

This README is about NeoForge. Builds for Minecraft Forge, for dedicated servers and clients, are on their own
branches and held to the same bar in CI.

| Loader | Minecraft | Branch | Jar |
|:--|:--|:--|:--|
| **NeoForge** | 1.21.1 · 1.21.11 · 26.1.2 · 26.2 · 26.3 · 26.4 <sup>beta</sup> | [`main`](https://github.com/cmdralph/Fabricated/tree/main) | `fabricated-neoforge-<version>+mc<minecraft>.jar` |
| **Forge** 52 and 61 to 67 | 1.21.1 · 1.21.11 · 26.1.2 · 26.2 · 26.3 · 26.4 <sup>beta</sup> | [`forge`](https://github.com/cmdralph/Fabricated/tree/forge) | `fabricated-forge-<version>+mc<minecraft>.jar` |
| **Forge** 43 and 47 | 1.19.2 <sup>beta</sup> · 1.20.1 | [`forge-legacy`](https://github.com/cmdralph/Fabricated/tree/forge-legacy) | `fabricated-forge-<version>+mc<minecraft>.jar` |

> [!NOTE]
> The [support matrix](docs/COMPATIBILITY.md#support-matrix) says what works on each loader and Minecraft version, and
> [*Unsupported on Forge*](docs/COMPATIBILITY.md#unsupported-on-forge) what Forge doesn't support yet.

<details>
<summary><b>How the branches fit together</b></summary>

<br>

`main` holds the shared engine and NeoForge; `forge` and `forge-legacy` hold the shared engine and their own platform.
The engine changes on `main` only, and reaches the other branches through a sync pull request
(`scripts/sync-platform-branch.sh`). Each branch's README says how to install its jars.

</details>

<br>

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/eyebrow-get-started.png" alt="03 · Get started" height="20">

## Installing

1. **Install NeoForge** for your Minecraft version with the official installer (client or server).
2. **Download Fabricated** for **your exact Minecraft version**, `fabricated-neoforge-<version>+mc<minecraft>.jar`,
   from the [releases](https://github.com/cmdralph/Fabricated/releases) or
   [CurseForge](https://www.curseforge.com/minecraft/mc-mods/fabricated-neoforge), and check it against the release's
   `SHA256SUMS.txt` (see below).
3. **Put it in the `mods` folder.**
4. **Add your Fabric mods** to the same `mods` folder. If they need Fabric API, add the **official Fabric API jar** for
   your Minecraft version.
5. **Start the game.** Open `logs/fabric-bridge-report.txt` to see what loaded and why anything didn't.

> [!NOTE]
> Fabricated doesn't include or download Fabric API, and only loads the parts of it that work on NeoForge. On
> **1.21.1 and 1.21.11**, Fabric mods use Fabric's Intermediary names, so Fabricated remaps them to Mojang's names on
> first load, using the mapping file the NeoForge installer already downloads. Nothing is fetched at runtime.

> [!TIP]
> If a mod exists for both loaders, Fabricated uses the NeoForge version: NeoForge cannot load two mods with the same
> id. Remove the NeoForge jar to use the Fabric one.

<details>
<summary><b>Checking the jar against <code>SHA256SUMS.txt</code></b></summary>

<br>

Download `SHA256SUMS.txt` from the same release, into the folder with the jar.

```sh
# Linux: checks every jar in the folder that the file lists
sha256sum --check --ignore-missing SHA256SUMS.txt

# macOS: prints the jar's hash, to compare with its line in SHA256SUMS.txt
shasum -a 256 fabricated-neoforge-*.jar
```

```powershell
# Windows (PowerShell): prints the jar's hash, to compare with its line in SHA256SUMS.txt
Get-FileHash .\fabricated-neoforge-*.jar -Algorithm SHA256
```

</details>

<br>

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/eyebrow-capabilities.png" alt="04 · Capabilities" height="20">

## What works today

Every version below is tested in CI with Fabric test mods. Tests cover Fabric entrypoints (main, server and client),
the Fabric Loader API, registering content, the native Fabric API modules, access wideners, mixins, and the isolation
of broken mods (for example a missing dependency or an impossible mixin).

| Minecraft | NeoForge | Java | Fabric mods use | Status |
|:--|:--|:--:|:--|:--|
| 1.21.1 | 21.1.265 | 21 | Intermediary names, remapped at load | ✅ test mods pass |
| 1.21.11 | 21.11.45 | 21 | Intermediary names, remapped at load | ✅ test mods pass |
| 26.1.2 | 26.1.2.116 | 25 | Mojang names, no remapping | ✅ test mods pass |
| 26.2 | 26.2.0.90 | 25 | Mojang names, no remapping | ✅ test mods pass |
| 26.3 | 26.3.0.95 | 25 | Mojang names, no remapping | ✅ test mods pass |
| 26.4 | 26.4.0.34-beta | 25 | Mojang names, no remapping | 🧪 beta, as NeoForge 26.4 is; test mods pass |

### Fabric API

Fabric API is the big caveat. Most Fabric mods need it, and many of its modules patch Minecraft code that NeoForge
has already changed. Fabricated handles this per module:

| Handling | What it means |
|:--|:--|
| **Native** | Fabricated ships the module itself (the list is below). |
| **Pass-through** | The module is loaded from the official Fabric API jar you install. Fabricated checks every mixin against NeoForge's code before loading it ("mixin pre-flight"). Modules whose mixins can't apply are disabled, along with every mod that requires them, with an explanation. |
| **Unsupported** | The development-only game test modules. Data generation passes through: mods' runtime code uses its classes, and it generates nothing unless the `fabric-api.datagen` property is set. |

<details>
<summary><b>The native modules</b></summary>

<br>

`fabric-api-base`, `fabric-lifecycle-events-v1`, `fabric-networking-api-v1` (login queries excepted),
`fabric-resource-loader-v1` (`fabric-resource-loader-v0` on 1.21.1), `fabric-registry-sync-v0`,
`fabric-entity-events-v1`, `fabric-object-builder-api-v1`, `fabric-item-api-v1`, `fabric-block-api-v1`,
`fabric-events-interaction-v0`, `fabric-loot-api-v3`, `fabric-content-registries-v0`, `fabric-transfer-api-v1`,
`fabric-api-lookup-api-v1`, `fabric-menu-api-v1` (`fabric-screen-handler-api-v1` on 1.21.1 and 1.21.11),
`fabric-biome-api-v1`, `fabric-crash-report-info-v1`, and on 1.21.1 `fabric-particles-v1` and
`fabric-key-binding-api-v1`.

</details>

Fabric API modules that can't work are disabled, and the rest load. So Fabric mods that only require the Fabric
Loader API, `fabric-api-base` or pass-through modules that survive pre-flight work today, including mods that add
reload listeners, built-in packs, their own registries, items and blocks using Fabric's item and block APIs, entities
with default attributes, block entity types, data attachments or Fabric's interaction events. Loot table events,
content registries and Fabric's transfer API work too. Per-module details are in
[docs/COMPATIBILITY.md](docs/COMPATIBILITY.md).

### Popular Fabric builds

The Fabric builds of **Sodium, Iris, Essential, malilib and Flashback** load on NeoForge and Forge, each checked in CI
on every version Modrinth has them for, with the gaps [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) lists. Sodium's
Fabric build meshes NeoForge's fluids and models the Fabric way, so prefer Sodium for NeoForge where it exists.

### Alongside other mods

| With | What happens |
|:--|:--|
| **Forgified Fabric API**, **Sodium for NeoForge** | They share the game with Fabricated. A Fabric API module another mod provides (Forgified Fabric API's modules, the ones Sodium bundles) is that mod's: Fabricated's own copy stands down, and Fabric mods use the provider's. The report says who provides what. |
| **Forgified Fabric Loader** | Fabric Loader's API is always Fabricated's: another jar's copy is left out as NeoForge reads it. |
| **JEI, REI, Jade, WTHIT, Simple Voice Chat** | A Fabric mod's plugins for them are found by those mods' NeoForge builds. EMI's are converted too, untested in CI. |
| **NeoForge's mod list** | A Fabric mod's config screen opens from it. |
| **Other NeoForge mods** | A Fabric mod's mixins into an installed NeoForge mod are checked before the game starts. |
| **Sinytra Connector** | ❌ Can't run beside Fabricated, since both load Fabric mods. With both installed, or two Fabricated jars, the launch stops with an error naming them. |

Details are under [*Mods that bring Fabric API or Fabric Loader*](docs/COMPATIBILITY.md#mods-that-bring-fabric-api-or-fabric-loader).

<br>

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/eyebrow-the-fine-print.png" alt="05 · The fine print" height="20">

## Limitations

### What it does not support

- **Fabric API modules that NeoForge conflicts with**, until Fabricated implements them natively (see
  [Fabric API](#fabric-api)).
- **A few Fabric builds Fabricated refuses**: WTHIT's (it refuses NeoForge itself) and the mixed renderer pairs (Iris's
  Fabric build with Sodium for NeoForge, and the reverse). `loadUnsupported` loads a refused build for testing.
- **Mods that use Fabric Loader internals** (`net.fabricmc.loader.impl.*`). Only the public Fabric Loader API is
  provided.
- **Fabric mods built for another Minecraft version.** A Fabric mod for 1.21.11 won't run on 26.x and vice versa, just
  as on Fabric.
- **Mixins into library classes** (DataFixerUpper, Brigadier, the JDK). NeoForge loads those without mixin support.
  Pre-flight detects this: a mixin nothing outside it calls into is left out and the mod loads without that feature;
  otherwise the mod is disabled instead of letting it misbehave.
- **Multiplayer client testing.** CI starts a client into a singleplayer world, which covers the client and the
  integrated server, but not a client joining a separate dedicated server.

### Known limitations

<details>
<summary><b>Fabric API coverage</b> is the main limit.</summary>

<br>

See [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md) for the per-module status on each Minecraft version. What is
planned is in [docs/roadmap.md](docs/roadmap.md).

</details>

<details>
<summary><b>Hooks into code NeoForge replaced</b> can be left out.</summary>

<br>

Where NeoForge replaced vanilla's code that a Fabric mod hooks, Fabricated puts vanilla's call back or points the hook
at NeoForge's code where it can prove the hook then does what it does on Fabric. The others are left out, and the
report says why. The known ones are listed, by mod, under
[*Mixins NeoForge's code can't take*](docs/COMPATIBILITY.md#mixins-neoforges-code-cant-take-leave-1), and Forge's
under [*Unsupported on Forge*](docs/COMPATIBILITY.md#unsupported-on-forge).

</details>

<details>
<summary><b>Mixin pre-flight is conservative.</b></summary>

<br>

It only reports what it can prove from bytecode. A mixin it can't evaluate (wildcard selectors, unusual injection
points, a target in another Fabric mod) loads normally. If that mixin later fails as Mixin applies it, Fabricated's
[diagnostics block](docs/COMPATIBILITY.md#troubleshooting-the-diagnostics-block), in the log and the crash report,
names the Fabric mod and the mixin, and the next launch leaves the mixin out. Mixins into Minecraft, Fabric API and
installed NeoForge mods (a Fabric addon of a mod's NeoForge build) are all checked.

</details>

<details>
<summary><b>No isolation after mod code runs.</b></summary>

<br>

Once a mod's code has run, Java can't unload it. Fabricated then explains failures instead of hiding them.

</details>

<details>
<summary><b>Fields NeoForge requires to stay private</b> are never widened.</summary>

<br>

For example `Biome.climateSettings`, even if a Fabric access widener asks. A Fabric mod's reads of them call the getter
NeoForge reads them through, as the game's own code does; code that writes them fails when it runs. The report lists
every such case.

</details>

<details>
<summary><b>JPMS packages</b> belong to exactly one mod.</summary>

<br>

NeoForge requires every Java package to belong to exactly one mod. Fabric allows sharing, so clashing Fabric mods are
de-duplicated (identical files) or one is disabled, and a package a NeoForge mod also has is that mod's.

</details>

<br>

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/eyebrow-diagnostics.png" alt="06 · Diagnostics" height="20">

## Troubleshooting

> [!TIP]
> **Look in `logs/fabric-bridge-report.txt` first.** It is rewritten on every launch and lists every Fabric mod with
> its status (loaded, disabled, rejected, provided natively, skipped), the reason, and a suggested fix. It also has the
> Fabric API plan, mixin pre-flight results, access-widener notes and timings.

### In-game commands

| Command | What it does |
|:--|:--|
| `/fabricated` | Prints a one-line summary. |
| `/fabricated disabled` | Lists the Fabric mods that didn't load, with why. |
| `/fabricated why <mod>` | Tells one mod's outcome and the suggested fix. |
| `/fabricated disable <mod>`<br>`/fabricated enable <mod>` | Switches a mod off (or on) in `config/fabricated.json` from the next launch, without editing the file by hand. Comments in the file aren't kept. |
| `/fabricated report` | Regenerates the report. |

On a server, all but the summary work from the console only.

### What the report says

| You see | Meaning | What to do |
|:--|:--|:--|
| "requires X, which is not installed" | A dependency is missing | Install X for the same Minecraft version. If X is a Fabric API module, check the "Disabled" section: it may have been disabled itself. |
| "Mixin pre-flight failures" | A mixin targets code NeoForge changed | Usually needs the mod (or Fabricated) to be updated. If the feature is optional, skip that mixin (see [Configuration](#configuration)). |
| "references code that does not exist at runtime" | The mod calls a Minecraft method NeoForge changed or removed | Fabric API modules with this problem are disabled, unless Fabricated loads the module without the one the code needs (the code then never runs). Other mods still load, with a warning, and may crash when that code runs (`strictLinkage: true` disables them too). The mod needs an update. |
| An error screen naming a Fabric entrypoint | A mod's initializer threw an exception | Update or remove the mod, or set `"onEntrypointFailure": "disable"` to keep loading without it. |
| "packages … clash" | Two mods ship the same Java package (not allowed on NeoForge) | Remove one. Identical duplicate libraries are de-duplicated automatically. |
| "Known limit: …" | A documented limit of this loader and Minecraft version, which Fabricated can't work around | The line says what doesn't work and, where there is a way, what to do. Every known limit is in [docs/COMPATIBILITY.md](docs/COMPATIBILITY.md). |

### The game stopped?

When a Fabric mod is involved, `logs/latest.log` and the crash report hold Fabricated's
[diagnostics block](docs/COMPATIBILITY.md#troubleshooting-the-diagnostics-block): it names the mod, its mixin or class,
and what Fabricated does about it.

> [!IMPORTANT]
> **Still stuck?** Open an issue with the [bug report form](https://github.com/cmdralph/Fabricated/issues/new?template=bug_report.yml).
> It asks for the loader and the versions, the mod list, `logs/fabric-bridge-report.txt` and `logs/latest.log` (or the
> crash report).

### Configuration

`config/fabricated.json` is created with defaults on first launch. Unknown or invalid values fall back to the defaults
with a warning in the report, so a bad config never crashes the game.

<details>
<summary><b>The defaults, with an example mod entry</b></summary>

<br>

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

</details>

<details>
<summary><b>Every setting</b></summary>

<br>

| Setting | Effect |
|:--|:--|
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

</details>

<br>

<img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/eyebrow-for-developers.png" alt="07 · For developers" height="20">

## For mod developers

NeoForge mods can see which Fabric mods are loaded and run code once their initializers have run. Fabric mods can
detect Fabricated with `FabricLoader.getInstance().isModLoaded("fabricated")`. See [docs/API.md](docs/API.md).

### Building

See [CONTRIBUTING.md](CONTRIBUTING.md). In short:

```bash
./gradlew -Pfabricated.coreOnly=true build          # unit tests, no Minecraft needed
./gradlew :mc:neoforge-26.2:fabricatedJar :mc:neoforge-26.2:testmods   # build/libs/fabricated-neoforge-0.6.0-beta.5+mc26.2.jar
```

### Documentation

Everything is on the [docs site](https://cmdralph.github.io/Fabricated-Wiki/), with search. Each page's source is in [`docs/`](docs).

| Page | What it holds |
|:--|:--|
| [Compatibility](https://cmdralph.github.io/Fabricated-Wiki/reference/compatibility/) | What works, per loader, Minecraft version and Fabric API module. |
| [Roadmap](https://cmdralph.github.io/Fabricated-Wiki/internals/roadmap/) | What comes next, the open findings and what is still unverified. |
| [Changelog](https://cmdralph.github.io/Fabricated-Wiki/reference/changelog/) | What changed, newest first, and how it was verified. |
| [Fixed findings](https://cmdralph.github.io/Fabricated-Wiki/internals/findings/) | Every fixed finding, with its cause and how its fix was verified. |
| [Architecture](https://cmdralph.github.io/Fabricated-Wiki/internals/architecture/) | How the pipeline, isolation, caching and security work. |
| [Mixin inventory](https://cmdralph.github.io/Fabricated-Wiki/internals/mixins/) | Every mixin Fabricated applies, with its target and injection point. |
| [Research](https://cmdralph.github.io/Fabricated-Wiki/internals/research/) | Verified facts about NeoForge, FML and Fabric that the design relies on. |
| [Developer API](https://cmdralph.github.io/Fabricated-Wiki/reference/api/) | Fabricated's API for NeoForge and Fabric mods. |

<br>

<p align="center">
  <img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/divider.png" alt="" width="100%">
</p>

<br>

<p align="center">
  <img src="https://raw.githubusercontent.com/cmdralph/Fabricated/main/.github/assets/spool.png" alt="Fabricated" height="60">
</p>

<p align="center">
  <b>Fabricated</b><br>
  <sub>Fabric mods, running on NeoForge &amp; Forge.</sub>
</p>

<p align="center">
  <sub>
    <a href="https://cmdralph.github.io/Fabricated-Wiki/">Docs</a>&nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://www.curseforge.com/minecraft/mc-mods/fabricated-neoforge">CurseForge</a>&nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://github.com/cmdralph/Fabricated/releases">Releases</a>&nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://cmdralph.github.io/Fabricated-Wiki/reference/compatibility/">Compatibility</a>&nbsp;&nbsp;·&nbsp;&nbsp;
    <a href="https://github.com/cmdralph/Fabricated/issues">Issues</a>
  </sub>
</p>

<p align="center">
  <sub>
    Licensed under <a href="LICENSE">GPL-3.0</a>. Third-party material (the Fabric Loader API and vendored Fabric API
    modules under Apache-2.0, which GPL-3.0 can include, and Intermediary mappings under CC0) is listed in
    <a href="NOTICE">NOTICE</a>.<br>
    Not affiliated with FabricMC, NeoForged or MinecraftForge.
  </sub>
</p>
