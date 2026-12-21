#!/usr/bin/env python3
"""What CI runs (.github/workflows/ci.yml), and where the runs and checks of the manifests apply (ci/runs.tsv,
ci/checks.tsv).

A branch holds one platform's version folders, mc/<platform>/<version> with a gradle.properties (main NeoForge's, forge
and forge-legacy theirs). A path belongs to a platform when it is in mc/<platform>/, loader/<platform>/ or ci/<platform>/,
or is mc/platform-<platform>.gradle; mc/forge-shared, loader/forge-shared, ci/forge-shared and mc/forge-mixinextras.gradle
belong to both Forge platforms. Documentation, release.yml and the CurseForge upload touch no version. Anything else is
shared and touches every version the tree holds.

The versions a change touches: per touched platform, the versions whose own folders changed when nothing else of the
platform did, else every version. The fast job boots one: the version whose folder alone changed, else the newest.

A manifest row says where it applies in one column per platform: empty (not on that platform), * (every version),
versions, and !<version> to leave one out of *. Its why_not column gives the reasons, "; "-separated, each
"<platform>[ <version>]: <reason>", or "when: <reason>" for a row whose precondition doesn't hold.

Usage:
  plan.py ci                                  the workflow's plan from its environment (EVENT, REF, BEFORE,
                                              EXTENDED, PULL_REQUESTS: the branch's open pull requests with their
                                              files, as gh lists them, CALLED_REF: called by another workflow), to
                                              $GITHUB_OUTPUT
  plan.py target <platform> <minecraft>       a version's pins, as shell assignments
  plan.py oldest <platform> <minecraft>       the oldest build of the platform's maven metadata (from its input) that the
                                              version's accepted range takes, as the run server-oldest launches it
  plan.py runs <platform> <minecraft> <part> [--extended] [<run>...]
                                              the part's runs (all, or the named ones), one per line: run, side,
                                              gates, needs, mods, env and why it is skipped without what it needs,
                                              separated by the unit separator (0x1f: a shell's read keeps empty
                                              fields), the version's pins filled in, comma-separated
"""
import functools
import hashlib
import json
import os
import re
import subprocess
import sys
from pathlib import Path

PLATFORMS = ("neoforge", "forge", "forge-legacy")
BASE = {"neoforge": "main", "forge": "forge", "forge-legacy": "forge-legacy"}
BASE_REFS = tuple(f"refs/heads/{branch}" for branch in BASE.values())
LOADER_PROPERTY = {"neoforge": "neoforge_version", "forge": "forge_version", "forge-legacy": "forge_version"}
# The property holding the loader builds a version's jar accepts (the range its mods.toml names), where a platform has one.
LOADER_RANGE_PROPERTY = {"neoforge": "neoforge_version_range"}
FORGE_SHARED = ("mc/forge-shared/", "loader/forge-shared/", "ci/forge-shared/", "mc/forge-mixinextras.gradle")
NO_TARGET = re.compile(r"^(docs/|.*\.md$|\.github/workflows/release\.yml$|ci/curseforge)")
FABRIC_API_PLAN = "src/fabricated/resources/META-INF/fabricated/fabric-api-plan.json"
# Values a plan hands to a shell or a cache key: a branch's files decide them, so they are checked.
SAFE = {"minecraft": r"\d+(\.\d+)+", "loader": r"[0-9A-Za-z.+-]+", "java": r"\d+", "fabric_api": r"[0-9A-Za-z.+-]*",
        "plugin_hosts": r"[0-9A-Za-z@ ._-]*", "renderers": r"[0-9A-Za-z@ ._-]*", "fabric_renderers": r"[0-9A-Za-z@ ._-]*",
        "sodium_addons": r"[0-9A-Za-z@ ._-]*"}
HERE = Path(__file__).resolve().parent


def properties(path):
    result = {}
    for line in path.read_text(encoding="utf-8").splitlines():
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            key, value = line.split("=", 1)
            result[key.strip()] = value.strip()
    return result


def versions(root, platform):
    """The platform's Minecraft versions in the tree, oldest first."""
    found = [p.parent.name for p in (root / "mc" / platform).glob("*/gradle.properties")]
    for version in found:
        if not re.fullmatch(SAFE["minecraft"], version):
            raise SystemExit(f"mc/{platform}/{version}: not a Minecraft version")
    return sorted(found, key=lambda v: tuple(int(n) for n in v.split(".")))


def held(root):
    return [platform for platform in PLATFORMS if versions(root, platform)]


def platforms_of(path):
    """The platforms a path belongs to alone, () for a path that touches no version, None for shared code."""
    if NO_TARGET.match(path):
        return ()
    if path.startswith(FORGE_SHARED):
        return ("forge", "forge-legacy")
    for platform in PLATFORMS:
        if path.startswith((f"mc/{platform}/", f"loader/{platform}/", f"ci/{platform}/")) or path == f"mc/platform-{platform}.gradle":
            return (platform,)
    return None


def touched(root, paths):
    """platform -> the version folders changed under mc/<platform>/ (None: some other file of the platform)."""
    holds = held(root)
    result = {}
    for path in paths:
        owners = platforms_of(path)
        parts = path.split("/")
        for platform in holds if owners is None else owners:
            if platform not in holds:
                continue
            own = len(parts) > 3 and parts[0] == "mc" and parts[1] == platform and parts[2] in versions(root, platform)
            result.setdefault(platform, set()).add(parts[2] if own else None)
    return result


def target(root, platform, version):
    folder = root / "mc" / platform / version
    if platform not in PLATFORMS or not (folder / "gradle.properties").is_file():
        raise SystemExit(f"mc/{platform}/{version}: no such version in this tree")
    props = properties(folder / "gradle.properties")
    plan = folder / FABRIC_API_PLAN
    fabric_api = json.loads(plan.read_text(encoding="utf-8")).get("fabricApiVersion", "") if plan.is_file() else ""
    result = {"platform": platform, "minecraft": version, "loader": props[LOADER_PROPERTY[platform]],
              "java": props["java_version"], "fabric_api": fabric_api, "plugin_hosts": props.get("ci_plugin_hosts", ""),
              "renderers": props.get("ci_renderers", "sodium iris"),
              "fabric_renderers": props.get("ci_fabric_renderers", "sodium iris"),
              "sodium_addons": props.get("ci_sodium_addons", "")}
    for key, pattern in SAFE.items():
        if not re.fullmatch(pattern, result[key]):
            raise SystemExit(f"mc/{platform}/{version}: {key} {result[key]!r} is not {pattern}")
    # What the downloads cache holds for the version: the pinned builds, so a new pin makes a new entry.
    pins = "|".join(result[k] for k in ("fabric_api", "plugin_hosts", "renderers", "fabric_renderers"))
    result["pins"] = hashlib.sha256(pins.encode()).hexdigest()[:16]
    return result


@functools.total_ordering
class Version:
    """A version as Maven orders it, which is how FML reads a mod's loader range (ComparableVersion of maven-artifact 3.9):
    its numbers one by one with trailing zeros of no weight (26.2 is 26.2.0), a qualifier before the release it follows
    (26.4.0.32-beta is older than 26.4.0.32 and than 26.4.1), a build number or a longer version after it."""

    QUALIFIERS = ("alpha", "beta", "milestone", "rc", "snapshot", "", "sp")
    ALIASES = {"ga": "", "final": "", "release": "", "cr": "rc"}
    SHORT = {"a": "alpha", "b": "beta", "m": "milestone"}

    def __init__(self, text):
        self.text = text
        self.items = self.parse(text.lower())

    @classmethod
    def item(cls, digits, token, before_digit=False):
        """One number (an int) or qualifier (a str, in its canonical spelling)."""
        if digits:
            return int(token)
        if before_digit and token in cls.SHORT:
            token = cls.SHORT[token]
        return cls.ALIASES.get(token, token)

    @classmethod
    def parse(cls, text):
        """The version as nested lists: a "-" (or a switch between digits and letters) starts a list of its own."""
        root = current = []
        stack = [root]
        digits, start = False, 0

        def sublist():
            nonlocal current
            fresh = []
            current.append(fresh)
            current = fresh
            stack.append(current)

        for i, c in enumerate(text):
            if c in ".-":
                current.append(0 if i == start else cls.item(digits, text[start:i]))
                start = i + 1
                if c == "-":
                    sublist()
            elif c.isdigit():
                if not digits and i > start:
                    # 1.0.0.X1 < 1.0.0-X2: a qualifier before a number is one after a "-".
                    if current:
                        sublist()
                    current.append(cls.item(False, text[start:i], True))
                    start = i
                    sublist()
                digits = True
            else:
                if digits and i > start:
                    current.append(cls.item(True, text[start:i]))
                    start = i
                    sublist()
                digits = False
        if len(text) > start:
            if not digits and current:
                sublist()
            current.append(cls.item(digits, text[start:]))
        for done in reversed(stack):
            cls.normalize(done)
        return root

    @staticmethod
    def normalize(items):
        """Drops the zeros and the release qualifiers a list ends with, which weigh nothing."""
        while items:
            last = items[-1]
            if last == 0 or last == "":
                items.pop()
            elif isinstance(last, list) and not last:
                items.pop()
            else:
                break

    @classmethod
    def qualifier(cls, name):
        """A qualifier's rank among the known ones, else after them by name."""
        return str(cls.QUALIFIERS.index(name)) if name in cls.QUALIFIERS else f"{len(cls.QUALIFIERS)}-{name}"

    @classmethod
    def compare_items(cls, a, b):
        """-1, 0 or 1 for two items, either of which may be missing (None)."""
        if a is None and b is None:
            return 0
        if a is None:
            return -cls.compare_items(b, None)
        if b is None:
            if isinstance(a, int):
                return 0 if a == 0 else 1
            if isinstance(a, str):
                return (cls.qualifier(a) > cls.qualifier("")) - (cls.qualifier(a) < cls.qualifier(""))
            return next((result for result in (cls.compare_items(item, None) for item in a) if result), 0)
        if isinstance(a, int):
            return ((a > b) - (a < b)) if isinstance(b, int) else 1
        if isinstance(a, str):
            if isinstance(b, int):
                return -1
            if isinstance(b, str):
                return (cls.qualifier(a) > cls.qualifier(b)) - (cls.qualifier(a) < cls.qualifier(b))
            return -1
        if isinstance(b, int):
            return -1
        if isinstance(b, str):
            return 1
        for i in range(max(len(a), len(b))):
            result = cls.compare_items(a[i] if i < len(a) else None, b[i] if i < len(b) else None)
            if result:
                return result
        return 0

    def __eq__(self, other):
        return self.compare_items(self.items, other.items) == 0

    def __lt__(self, other):
        return self.compare_items(self.items, other.items) < 0

    def __hash__(self):
        return hash(self.text)

    def __repr__(self):
        return f"Version({self.text!r})"


INTERVAL = re.compile(r"([\[(])([^\[\]()]*)([\])])")


def intervals(spec):
    """A version range's intervals as (lower, lower inclusive, upper, upper inclusive), a missing bound None: "[a,b)",
    "(a,]", "[a]" and unions of them ("[a,b),[c,)"). Anything else, a plain version included, gives no intervals."""
    found, rest = [], spec.strip()
    while rest:
        m = INTERVAL.match(rest)
        if not m:
            return []
        opening, body, closing = m.groups()
        if "," in body:
            low, _, high = body.partition(",")
            if "," in high:
                return []
        elif (opening, closing) == ("[", "]") and body.strip():
            low = high = body
        else:
            return []
        low, high = low.strip(), high.strip()
        found.append((Version(low) if low else None, opening == "[", Version(high) if high else None, closing == "]"))
        rest = rest[m.end():].lstrip()
        if rest.startswith(","):
            rest = rest[1:].lstrip()
            if not rest:
                return []
        elif rest:
            return []
    return found


def accepts(spec, version):
    """Whether the range takes the version (a Version), as FML's does."""
    for low, low_in, high, high_in in intervals(spec):
        if low is not None and (version < low or (version == low and not low_in)):
            continue
        if high is not None and (high < version or (version == high and not high_in)):
            continue
        return True
    return False


def oldest(root, platform, version, metadata):
    """The oldest build in the maven metadata's text that the version's accepted loader range takes (the run
    server-oldest). Nothing is guessed: a range that can't be read, or that takes no listed build, stops with the reason."""
    folder = root / "mc" / platform / version
    prop = LOADER_RANGE_PROPERTY.get(platform)
    if prop is None:
        raise SystemExit(f"{platform}: no version range the jars accept is known, so no oldest build")
    path = folder / "gradle.properties"
    if not path.is_file():
        raise SystemExit(f"mc/{platform}/{version}: no such version in this tree")
    spec = properties(path).get(prop)
    if spec is None:
        raise SystemExit(f"mc/{platform}/{version}/gradle.properties has no {prop}")
    found = intervals(spec)
    if not found or any(low is not None and high is not None and (high < low or (high == low and not (lo_in and hi_in)))
                        for low, lo_in, high, hi_in in found):
        raise SystemExit(f"mc/{platform}/{version}/gradle.properties: {prop} {spec!r} is not a version range with a build in it")
    builds = re.findall(r"<version>\s*([^<\s]+)\s*</version>", metadata)
    if not builds:
        raise SystemExit(f"the maven metadata lists no builds, so no oldest build of {spec} can be named")
    taken = [b for b in builds if accepts(spec, Version(b))]
    if not taken:
        raise SystemExit(f"mc/{platform}/{version}: {prop} {spec} accepts none of the {len(builds)} builds the maven metadata lists")
    return min(taken, key=Version)


def targets(root, paths, quick=False):
    """The versions the paths touch (every version for paths=None), or with quick the one the fast job boots."""
    changed = {p: {None} for p in held(root)} if paths is None else touched(root, paths)
    result = []
    for platform in PLATFORMS:
        if platform not in changed:
            continue
        known, folders = versions(root, platform), changed[platform]
        if quick:
            picked = [next(iter(folders))] if len(folders) == 1 and None not in folders else [known[-1]]
        else:
            picked = known if None in folders else [v for v in known if v in folders]
        result.extend(target(root, platform, version) for version in picked)
    return result[:1] if quick else result


def read_table(path):
    """A manifest's rows as dicts by its header, empty trailing cells left out or not; blank lines and lines starting
    with # are left out."""
    lines = [line for line in Path(path).read_text(encoding="utf-8").splitlines() if line.strip() and not line.startswith("#")]
    header = lines[0].split("\t")
    rows = []
    for number, line in enumerate(lines[1:], 2):
        cells = line.split("\t")
        if len(cells) > len(header):
            raise SystemExit(f"{path}: row {number} ({cells[0]}) has {len(cells)} cells, more than its {len(header)} columns")
        rows.append(dict(zip(header, cells + [""] * (len(header) - len(cells)))))
    return rows


def applies(row, platform, version):
    words = row[platform].split()
    return ("*" in words or version in words) and f"!{version}" not in words


def why_not(row, platform, version=None):
    """The row's reason for not applying to the platform (and version), or for its precondition (platform "when")."""
    reasons = {}
    for entry in filter(None, (e.strip() for e in row.get("why_not", "").split("; "))):
        key, _, text = entry.partition(": ")
        reasons[key] = text
    found = reasons.get(f"{platform} {version}") or reasons.get(platform)
    if found:
        return found
    if platform == "when":
        return "its precondition doesn't hold"
    return f"not on {version}" if row[platform].strip() else f"{platform}'s test mods have no such check"


PIN = re.compile(r"\{(\w+)(?:\.([\w-]+))?\}")


def runs(root, platform, version, part, extended, names=()):
    """The part's runs for the version, in the manifest's order, with the version's pins filled into their mods."""
    pins = target(root, platform, version)

    def fill(match):
        words = pins[match.group(1)].split()
        if match.group(2):
            words = [w for w in words if w.split("@")[0] == match.group(2)]
        return ",".join(words)

    result = []
    for row in read_table(HERE / "runs.tsv"):
        if row["part"] != part or not applies(row, platform, version) or (row["extended"] == "yes" and not extended):
            continue
        if names and row["run"] not in names:
            continue
        filled = [fill(m) for m in PIN.finditer(row["mods"])]
        # A run of pinned builds the version pins none of has nothing to run (an empty list would fetch the corpus).
        if not all(filled):
            continue
        row["mods"] = PIN.sub(fill, row["mods"])
        result.append(row)
    return result


def skip_reason(row):
    """Why a run is skipped when what it needs isn't there: its why_not's "when:" reason."""
    return why_not(row, "when") if "when: " in row.get("why_not", "") else "nothing to run without it"


def parts(root, platform, version, extended):
    """The parts the version's runs make up, each with the sides it starts ("server", "client" or both)."""
    found = {}
    for row in read_table(HERE / "runs.tsv"):
        if applies(row, platform, version) and (row["extended"] != "yes" or extended):
            found.setdefault(row["part"], set())
    for part, sides in found.items():
        sides.update(row["side"] for row in runs(root, platform, version, part, extended))
    return {part: " ".join(sorted(sides, reverse=True)) for part, sides in found.items() if sides}


def git(*args):
    return subprocess.run(["git", *args], capture_output=True, text=True).returncode == 0


def changed_paths(root, event, ref, before):
    """The paths the event changed, or None for every version (a tag, a run by hand, a diff that can't be made)."""
    if event == "pull_request":
        base = "HEAD^1"
    elif event == "push" and ref.startswith("refs/heads/"):
        if before and set(before) != {"0"} and git("fetch", "-q", "--depth=1", "origin", before):
            base = before
        else:
            # A new branch: against the base branch of the platform the tree holds.
            platforms = held(root)
            branch = BASE[platforms[0]] if len(platforms) == 1 else "main"
            if not git("fetch", "-q", "--depth=1", "origin", branch):
                return None
            base = "FETCH_HEAD"
    else:
        return None
    diff = subprocess.run(["git", "diff", "--name-only", base, "HEAD"], capture_output=True, text=True)
    return diff.stdout.split() if diff.returncode == 0 else None


# The pull_request trigger's paths-ignore in ci.yml, which test_plan checks this agrees with: a pull request changing
# only these runs no matrix.
PULL_REQUEST_IGNORES = ("docs/**", "**.md")


def ignored_by_pull_requests(path):
    """Whether the pull_request trigger ignores a change of path: one under docs/, or a .md file anywhere."""
    return path.startswith("docs/") or path.endswith(".md")


def covers(pull_requests):
    """Whether one of the branch's open pull requests (gh's JSON: baseRefName, files) runs the full matrix on this push:
    one into a base branch changing a file its trigger doesn't ignore. One changing documentation alone runs nothing, so
    the push's own jobs must; a list gh cut short errs the same way, toward running them."""
    return any(pr.get("baseRefName") in BASE.values()
               and any(not ignored_by_pull_requests(f.get("path", "")) for f in pr.get("files") or [])
               for pr in pull_requests or [])


def plan(root, event, ref, paths, extended=False, covered=False, called=False):
    """The jobs' inputs: fast (the fast job, booting boot's version), core, targets (each built in a job of its own),
    tests (each target's parts, a job each, game when there are any) and save (caches written: a push to a base
    branch). A call from another workflow (the release) runs every version, whatever event started its caller."""
    result = {"fast": False, "boot": {}, "core": False, "targets": [], "tests": [], "game": False, "save": False}
    branch_push = event == "push" and ref.startswith("refs/heads/") and not called
    if branch_push and ref not in BASE_REFS:
        # A working branch: the unit tests, and one touched version booted, unless an open pull request into a base
        # branch runs its full matrix on this push anyway.
        if not covered:
            boot = targets(root, paths, quick=True)
            result.update(core=True, fast=bool(boot), boot=boot[0] if boot else {})
        return result
    if branch_push:
        # A merge into a base branch, whose pull request passed the full matrix: what it changed is built, so the base
        # branch's caches, which pull requests read, stay current.
        result.update(core=paths is None or any(platforms_of(p) != () for p in paths), targets=targets(root, paths), save=True)
        return result
    found = targets(root, paths if event == "pull_request" and not called else None)
    tests = [dict(t, part=part, sides=sides) for t in found
             for part, sides in sorted(parts(root, t["platform"], t["minecraft"], extended).items())]
    result.update(core=True, targets=found, tests=tests, game=bool(found))
    return result


def main(args):
    root = Path.cwd()
    if args[:1] == ["ci"]:
        env = os.environ
        event, ref = env["EVENT"], env["REF"]
        extended, called = env.get("EXTENDED") == "true", bool(env.get("CALLED_REF"))
        paths = None if called else changed_paths(root, event, ref, env.get("BEFORE", ""))
        try:
            pull_requests = json.loads(env.get("PULL_REQUESTS") or "[]")
        except json.JSONDecodeError:
            pull_requests = []
        result = plan(root, event, ref, paths, extended, covers(pull_requests), called)
        boot = result["boot"]
        result["boot_key"] = f"{boot['platform']}-{boot['minecraft']}" if boot else "core"
        result["extended"] = extended
        # For names that must differ between the release's calls, one per branch.
        result["platforms"] = "-".join(held(root))
        with open(env["GITHUB_OUTPUT"], "a", encoding="utf-8") as out:
            for key, value in result.items():
                out.write(f"{key}={json.dumps(value) if isinstance(value, (dict, list, bool)) else value}\n")
        names = " ".join(f"{t['platform']} {t['minecraft']}" for t in result["targets"]) or "none"
        print(f"Event {event}, paths {'all' if paths is None else len(paths)}: built {names}; "
              f"{len(result['tests'])} other part(s); fast job: {result['fast']} ({result['boot_key']})")
    elif args[:1] == ["target"] and len(args) == 3:
        for key, value in target(root, args[1], args[2]).items():
            print(f"{key}='{value}'")
    elif args[:1] == ["oldest"] and len(args) == 3:
        print(oldest(root, args[1], args[2], sys.stdin.read()))
    elif args[:1] == ["runs"] and len(args) >= 4:
        extended = "--extended" in args
        names = [a for a in args[4:] if a != "--extended"]
        for row in runs(root, args[1], args[2], args[3], extended, names):
            print("\x1f".join([*(row[k] for k in ("run", "side", "gates", "needs", "mods", "env")), skip_reason(row)]))
    else:
        raise SystemExit(__doc__)


if __name__ == "__main__":
    main(sys.argv[1:])
