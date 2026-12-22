"""Tests of ci/smoke-lib.sh's helpers, sourced as the harness sources them: python3 -B -m unittest discover -s ci -p 'test_*.py'."""
import json
import os
import shlex
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from pathlib import Path

HERE = Path(__file__).resolve().parent

# A curl that leaves part of the file behind and fails, as one does when the connection drops after its retries.
PARTIAL_CURL = """#!/usr/bin/env bash
while [ "$#" -gt 0 ]; do
	if [ "$1" = -o ]; then printf 'part of a jar' > "$2"; shift; fi
	shift
done
exit 18
"""

# A curl whose connection is reset twice, part of the answer already written, before a whole answer comes: it counts
# its calls in a file beside itself.
RESET_CURL = """#!/usr/bin/env bash
count="$(dirname "$0")/calls"
calls=$(( $(cat "$count" 2>/dev/null || echo 0) + 1 ))
echo "$calls" > "$count"
out=/dev/stdout
while [ "$#" -gt 0 ]; do
	if [ "$1" = -o ]; then out="$2"; shift; fi
	shift
done
if [ "$calls" -le 2 ]; then printf 'part' > "$out"; exit 56; fi
printf 'the whole answer' > "$out"
"""


# A branch has its own platforms' scripts only: main NeoForge's, the platform branches Forge's.
PLATFORM, GAME, LOADER = next(row for row in (("neoforge", "1.21.1", "21.1.265"), ("forge", "1.21.1", "52.1.0"),
                                              ("forge-legacy", "1.20.1", "47.4.0"))
                              if (HERE / row[0] / "platform.sh").exists())


def source_lib(script, cache, path_dir):
    """Runs a script after sourcing smoke-lib.sh as smoke.sh does (no errexit); its status and output."""
    env = dict(os.environ, SMOKE_CACHE=str(cache), SMOKE_RETRY_WAIT="0", PATH=f"{path_dir}{os.pathsep}{os.environ['PATH']}")
    prelude = (f"platform={PLATFORM} mc={GAME} loader={LOADER} work={cache} side=\n"
               f"source {HERE / 'smoke-lib.sh'}\n")
    result = subprocess.run(["bash", "-uc", prelude + script], capture_output=True, text=True, env=env, cwd=cache)
    return result.returncode, result.stdout + result.stderr


class DownloadTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.bin = self.dir / "bin"
        self.bin.mkdir()
        curl = self.bin / "curl"
        curl.write_text(PARTIAL_CURL)
        curl.chmod(0o755)
        self.cache = self.dir / "cache"
        self.cache.mkdir()

    def test_a_failed_download_fails_and_is_not_cached(self):
        _, output = source_lib('download https://example.invalid/a.jar a.jar; echo "status $?"', self.cache, self.bin)
        self.assertIn("status 18", output)
        cached = self.cache / "downloads"
        self.assertEqual([p.name for p in cached.iterdir()] if cached.is_dir() else [], [])


class RetryTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.bin = self.dir / "bin"
        self.bin.mkdir()
        self.cache = self.dir / "cache"
        self.cache.mkdir()

    def curl(self, script):
        curl = self.bin / "curl"
        curl.write_text(script)
        curl.chmod(0o755)

    def test_a_reset_connection_is_tried_again_into_the_file(self):
        self.curl(RESET_CURL)
        _, output = source_lib('retrying_curl -o a.jar https://example.invalid/a.jar; echo "status $?"',
                               self.cache, self.bin)
        self.assertIn("status 0", output)
        self.assertEqual((self.cache / "a.jar").read_text(), "the whole answer")
        self.assertEqual((self.bin / "calls").read_text().strip(), "3")

    def test_what_reads_the_answer_gets_only_a_whole_one(self):
        self.curl(RESET_CURL)
        _, output = source_lib('answer=$(retrying_curl https://example.invalid/list); echo "status $? [$answer]"',
                               self.cache, self.bin)
        self.assertIn("status 0 [the whole answer]", output)

    def test_a_connection_that_stays_down_fails_after_five_tries(self):
        self.curl(PARTIAL_CURL)
        _, output = source_lib('retrying_curl -o a.jar https://example.invalid/a.jar; echo "status $?"',
                               self.cache, self.bin)
        self.assertIn("status 18", output)

    def test_an_http_error_is_not_tried_again(self):
        self.curl(RESET_CURL.replace("exit 56", "exit 22"))
        _, output = source_lib('retrying_curl -o a.jar https://example.invalid/a.jar; echo "status $?"',
                               self.cache, self.bin)
        self.assertIn("status 22", output)
        self.assertEqual((self.bin / "calls").read_text().strip(), "1")


# A curl that records the URLs it was asked for, in a file beside itself, and answers with a jar (or, with FAIL, an HTTP error).
RECORDING_CURL = """#!/usr/bin/env bash
out=/dev/stdout
while [ "$#" -gt 0 ]; do
	if [ "$1" = -o ]; then out="$2"; shift; else url="$1"; fi
	shift
done
echo "$url" >> "$(dirname "$0")/urls"
if [ -n "${FAIL:-}" ]; then exit 22; fi
printf 'upstream jar' > "$out"
"""


class RuntimeTestTest(unittest.TestCase):
    """install_runtime_test: the build's stand-in for mc-runtime-test where the build made one, else upstream's download."""

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.bin = self.dir / "bin"
        self.bin.mkdir()
        curl = self.bin / "curl"
        curl.write_text(RECORDING_CURL)
        curl.chmod(0o755)
        self.cache = self.dir / "cache"
        self.cache.mkdir()
        self.testmods = self.dir / "testmods"
        self.testmods.mkdir()
        self.mods = self.dir / "mods"
        self.mods.mkdir()

    def install(self, mc, fail=False):
        # The adapter's variables are set here, so that the test doesn't depend on which platform's adapter the branch has;
        # smoke-lib.sh's cache is left empty, so a download always asks curl.
        prelude = f"mc={mc}; mcrt_loader=neoforge; testmods_dir={self.testmods}; "
        if fail:
            prelude += "export FAIL=1; "
        return source_lib(prelude + f'install_runtime_test {self.mods} 4.5.2; echo "status $?"', self.cache, self.bin)

    def urls(self):
        recorded = self.bin / "urls"
        return recorded.read_text().split() if recorded.is_file() else []

    def test_the_stand_in_is_used_where_the_build_made_one(self):
        (self.testmods / "mc-runtime-test.jar").write_text("stand-in")
        _, output = self.install("26.4")
        self.assertIn("status 0", output)
        self.assertEqual({p.name: p.read_text() for p in self.mods.iterdir()}, {"mc-runtime-test.jar": "stand-in"})
        self.assertEqual(self.urls(), [])

    def test_a_version_the_build_made_none_for_downloads_upstreams(self):
        _, output = self.install("1.21.1")
        self.assertIn("status 0", output)
        name = "mc-runtime-test-1.21.1-4.5.2-neoforge-release.jar"
        self.assertEqual(self.urls(), [f"https://github.com/headlesshq/mc-runtime-test/releases/download/4.5.2/{name}"])
        self.assertEqual({p.name: p.read_text() for p in self.mods.iterdir()}, {name: "upstream jar"})

    def test_no_stand_in_and_no_download_fails_clearly(self):
        _, output = self.install("26.4", fail=True)
        self.assertIn("status 1", output)
        self.assertIn("::error::mc-runtime-test-26.4-4.5.2-neoforge-release.jar couldn't be downloaded, and the build made no stand-in for Minecraft 26.4", output)
        self.assertEqual(list(self.mods.iterdir()), [])


# The harness's client script runs with these in place of the platform's adapter, its installer and the game: the
# "launcher" records its arguments and writes the game log a world with Origins' screen gives.
CLIENT_ADAPTER = """
jar_globs=(fabricated-*.jar)
testmods_dir="$root/testmods"
mcrt_loader=neoforge
client_launch_id=fake
install_client() { mkdir -p "$1/versions"; }
config_defaults() { :; }
client_keys() { :; }
"""

# Of a game in its world: the screen it names each tick until mc-runtime-test closes it, which it does where told to.
FAKE_XVFB_RUN = """#!/usr/bin/env bash
printf '%s\\n' "$@" > "$(dirname "$0")/launch"
mkdir -p run/logs
{
	echo '[Render thread/INFO] [minecraft/Minecraft]: Screen not yet null: net.minecraft.client.gui.screens.worldselection.CreateWorldScreen@1a'
	echo '[Render thread/INFO] [minecraft/Minecraft]: Closing screen'
	echo '[Render thread/INFO] [minecraft/Minecraft]: Screen not yet null: io.github.apace100.origins.screen.ChooseOriginScreen@6f3a'
	case "$*" in
		*-DMcRuntimeGameTestCloseAnyScreen=true*)
			echo '[Render thread/INFO] [minecraft/Minecraft]: Closing screen'
			echo '[Render thread/INFO] [minecraft/Minecraft]: Successfully finished.' ;;
	esac
} > run/logs/latest.log
"""

CLOSED = "was closed for the run to go on: "


class ScreenTest(unittest.TestCase):
    """SMOKE_CLOSE_SCREENS (CORPUS-66): mc-runtime-test closes a screen open in the world, and the harness names it."""

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.bin = self.dir / "bin"
        self.bin.mkdir()

    def args(self, settings):
        """The options the game gets: HeadlessMC joins its arguments with spaces and splits that at its double quotes."""
        _, output = source_lib(settings + 'printf "%s " launch forge -regex --jvm "$(client_jvm_args)"', self.dir, self.bin)
        command = shlex.split(output)
        self.assertEqual(command[-2], "--jvm", "HeadlessMC drops what follows the option's one value")
        return command[-1].split()

    def test_nothing_is_closed_unless_asked(self):
        expected = ["-Djava.awt.headless=true", "-DMcRuntimeGameTest=false"]
        self.assertEqual(self.args(""), expected)
        self.assertEqual(self.args("SMOKE_CLOSE_SCREENS=\n"), expected)

    def test_the_setting_is_one_the_stand_in_reads(self):
        args = self.args("SMOKE_CLOSE_SCREENS=1\n")
        self.assertEqual(args[2:], ["-DMcRuntimeGameTestCloseAnyScreen=true"])
        standin = HERE.parent / "mc/shared/26.4+/src/testmodruntime/java/me/earth/mc_runtime_test/McRuntimeTest.java"
        self.assertIn('getProperty("McRuntimeGameTestCloseAnyScreen"', standin.read_text())

    def report(self, *lines):
        (self.dir / "latest.log").write_text("".join(line + "\n" for line in lines))
        status, output = source_lib("set -eo pipefail\nreport_closed_screens latest.log", self.dir, self.bin)
        self.assertEqual(status, 0, output)
        return [line.split(CLOSED)[1] for line in output.splitlines() if line.startswith("::warning::")]

    def test_each_closed_screens_class_is_named_once(self):
        named = self.report("[INFO]: Screen not yet null: a.mod.ChooseScreen@1f", "[INFO]: Closing screen",
                            "[INFO]: Screen not yet null: a.mod.ChooseScreen@2e\r", "[Server thread/INFO]: a line of another thread",
                            "[INFO]: Closing screen\r", "[INFO]: Screen not yet null: a.mod.Named{title}", "[INFO]: Closing screen")
        self.assertEqual(named, ["a.mod.ChooseScreen", "a.mod.Named{title}"])

    def test_a_screen_left_open_and_the_one_every_run_closes_are_not_named(self):
        self.assertEqual(self.report("[INFO]: Screen not yet null: a.mod.ChooseScreen@1f", "[INFO]: Closing screen of another"), [])
        self.assertEqual(self.report("[INFO]: Screen not yet null: net.minecraft.client.gui.screens.worldselection.CreateWorldScreen@1a",
                                     "[INFO]: Closing screen"), [])

    def test_no_log_names_nothing(self):
        status, output = source_lib("set -eo pipefail\nreport_closed_screens none.log", self.dir, self.bin)
        self.assertEqual((status, output), (0, ""))

    def client(self, settings):
        """ci/smoke-client.sh in a repository of its own, its game a script; the launch's arguments and its output."""
        repo = Path(tempfile.mkdtemp(dir=self.dir))
        (repo / "ci" / "neoforge").mkdir(parents=True)
        for name in ("smoke-client.sh", "smoke-lib.sh", "plan.py", "check-log.py", "log-digest.py"):
            (repo / "ci" / name).write_text((HERE / name).read_text())
        (repo / "ci" / "smoke-client.sh").chmod(0o755)
        (repo / "ci" / "neoforge" / "platform.sh").write_text(CLIENT_ADAPTER)
        (repo / "ci" / "runs.tsv").write_text(SmokeShTest.RUNS.replace("plain\tserver\tserver", "client\tclient\tclient"))
        (repo / "ci" / "checks.tsv").write_text(SmokeShTest.CHECKS.replace(
            "started\tserver\tplain server-oldest server-newest\tyes\t*\t\t\tstatus\t^started$",
            "world-joined\tclient\tclient\tyes\t*\t\t\tlog\tSuccessfully finished\\."))
        folder = repo / "mc" / "neoforge" / "1.21.1"
        folder.mkdir(parents=True)
        (folder / "gradle.properties").write_text("neoforge_version=21.1.265\njava_version=21\nneoforge_version_range=[21.1,21.2)\n")
        (repo / "testmods").mkdir()
        (repo / "testmods" / "mc-runtime-test.jar").write_text("stand-in")
        (repo / "build" / "libs").mkdir(parents=True)
        (repo / "build" / "libs" / "fabricated-test.jar").write_text("jar")
        for name, script in (("curl", RECORDING_CURL), ("xvfb-run", FAKE_XVFB_RUN), ("timeout", '#!/bin/sh\nshift\nexec "$@"\n')):
            (self.bin / name).write_text(script)
            (self.bin / name).chmod(0o755)
        env = dict(os.environ, PATH=f"{self.bin}{os.pathsep}{os.environ['PATH']}", JAVA_HOME=str(self.dir), SMOKE_CACHE="",
                   SMOKE_TESTMODS="none", SMOKE_RETRY_WAIT="0", **settings)
        env.pop("RUNNER_TEMP", None)
        result = subprocess.run(["bash", str(repo / "ci" / "smoke-client.sh"), "neoforge", "1.21.1", "21.1.265", str(repo / "work")],
                                capture_output=True, text=True, env=env, cwd=repo)
        return result.returncode, (self.bin / "launch").read_text(), result.stdout + result.stderr

    def test_the_client_harness_has_the_screen_closed_and_names_it(self):
        status, launch, output = self.client({"SMOKE_CLOSE_SCREENS": "1"})
        self.assertIn("-DMcRuntimeGameTestCloseAnyScreen=true", launch)
        self.assertIn(CLOSED + "io.github.apace100.origins.screen.ChooseOriginScreen\n", output)
        self.assertEqual(status, 0, output)

    def test_without_the_setting_a_screen_that_stays_open_still_fails_the_run(self):
        status, launch, output = self.client({"SMOKE_CLOSE_SCREENS": ""})
        self.assertNotIn("CloseAnyScreen", launch)
        self.assertNotIn(CLOSED, output)
        self.assertNotEqual(status, 0, output)


class ConfigFileTest(unittest.TestCase):
    """config_file, which smoke.sh's config: token names a file by: ci/config's files only, named from the repository's root."""

    def setUp(self):
        # A repository of its own: smoke-lib.sh finds its root from where it is, and the links below stay out of the real one.
        self.dir = Path(tempfile.mkdtemp())
        self.repo = self.dir / "repo"
        config = self.repo / "ci" / "config"
        (self.repo / "ci" / "neoforge").mkdir(parents=True)
        (self.repo / "ci" / "smoke-lib.sh").write_text((HERE / "smoke-lib.sh").read_text())
        (self.repo / "ci" / "neoforge" / "platform.sh").write_text("")
        (self.repo / "ci" / "runs.tsv").write_text("run\n")
        (self.repo / ".git").mkdir()
        (self.repo / ".git" / "config").write_text("[core]\n")
        (config / "sub").mkdir(parents=True)
        (config / "a.json").write_text("{}\n")
        (config / "sub" / "b.json").write_text("{}\n")
        (self.dir / "outside.json").write_text("{}\n")
        (config / "out.json").symlink_to(self.dir / "outside.json")
        (config / "runs.json").symlink_to(self.repo / "ci" / "runs.tsv")
        (config / "in.json").symlink_to(config / "a.json")
        self.cwd = self.dir / "elsewhere"
        self.cwd.mkdir()

    def config_file(self, path):
        script = f"platform=neoforge mc=1.21.1 loader=21.1.265 work=. side=\nsource {self.repo / 'ci' / 'smoke-lib.sh'}\nconfig_file \"$1\""
        result = subprocess.run(["bash", "-uc", script, "bash", path], capture_output=True, text=True, cwd=self.cwd)
        return result.returncode, result.stdout.strip(), result.stderr

    def test_a_file_of_ci_config_named_from_the_root(self):
        real = str((self.repo / "ci" / "config" / "a.json").resolve())
        self.assertEqual(self.config_file("ci/config/a.json")[:2], (0, real), "wherever the harness runs")
        self.assertEqual(self.config_file("ci/config/../config/a.json")[:2], (0, real))
        self.assertEqual(self.config_file("ci/config/in.json")[:2], (0, real), "a link within ci/config")
        self.assertEqual(self.config_file("ci/config/sub/b.json")[:2], (0, str((self.repo / "ci" / "config" / "sub" / "b.json").resolve())))

    def test_nothing_else(self):
        for path, why in [(str(self.dir / "outside.json"), "not a path relative"), ("/etc/hostname", "not a path relative"), ("", "not a path relative"),
                          (".git/config", "not in ci/config"), ("ci/runs.tsv", "not in ci/config"), ("ci/config/../runs.tsv", "not in ci/config"),
                          ("ci/config/runs.json", "not in ci/config"), ("ci/config/out.json", "not in ci/config"),
                          ("../outside.json", "not in ci/config"), ("ci/config", "not in ci/config"), ("ci/config/sub", "not a file"),
                          ("ci/config/none.json", "no such file")]:
            status, out, err = self.config_file(path)
            self.assertNotEqual(status, 0, path)
            self.assertEqual(out, "", path)
            self.assertIn(why, err, path)

class BridgeGuardTest(unittest.TestCase):
    """bridge_guard on a game with no Mojang mappings beside its vanilla jar (every 26.x server, and 1.21.1's): the empty list
    of mappings arguments must not stop a bash older than 4.4 under set -u, which is the bash macOS has."""

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.repo = self.dir / "repo"
        (self.repo / "ci" / "neoforge").mkdir(parents=True)
        (self.repo / "ci" / "smoke-lib.sh").write_text((HERE / "smoke-lib.sh").read_text())
        (self.repo / "ci" / "neoforge" / "platform.sh").write_text('jar_globs=("fabricated-neoforge-[0-9]*+mc$mc.jar")\n')
        (self.repo / "build" / "libs").mkdir(parents=True)
        (self.repo / "build" / "libs" / "fabricated-neoforge-0.1.0+mc26.4.jar").write_text("jar")
        self.game = self.dir / "game"
        self.bin = self.dir / "bin"
        self.bin.mkdir()
        java = self.bin / "java"
        java.write_text('#!/usr/bin/env bash\nprintf "%s\\n" "$@" > "$(dirname "$0")/java-args"\necho "guard ran"\n')
        java.chmod(0o755)

    def libraries(self, vanilla, mappings=False):
        lib = self.game / "libraries"
        for path in ("net/neoforged/minecraft-server-patched/26.4/minecraft-server-patched-26.4.jar",
                     "net/neoforged/neoforge/26.4.0.1/neoforge-26.4.0.1-universal.jar", f"net/minecraft/server/26.4/{vanilla}",
                     *(f"org/ow2/asm/{m}/9.7/{m}-9.7.jar" for m in ("asm", "asm-tree", "asm-commons"))):
            (lib / path).parent.mkdir(parents=True, exist_ok=True)
            (lib / path).write_text("jar")
        if mappings:
            (lib / "net/minecraft/server/26.4/server-26.4-mappings.txt").write_text("mappings")

    patched = "libraries/net/neoforged/minecraft-server-patched/26.4/minecraft-server-patched-26.4.jar"
    universal = "libraries/net/neoforged/neoforge/26.4.0.1/neoforge-26.4.0.1-universal.jar"

    @staticmethod
    def vanilla(name):
        return f"libraries/net/minecraft/server/26.4/{name}"

    @staticmethod
    def guard_args(args):
        """The guard's own arguments, after the loader's name."""
        return args[args.index("NeoForge") + 1:-1]

    def guard(self):
        script = (f"platform=neoforge mc=26.4 loader=26.4.0.1 side=server work=. root={self.repo}\n"
                  f"source {self.repo / 'ci' / 'smoke-lib.sh'}\nset -euo pipefail\nbridge_guard")
        env = dict(os.environ, PATH=f"{self.bin}{os.pathsep}{os.environ['PATH']}")
        result = subprocess.run(["bash", "-c", script], capture_output=True, text=True, env=env, cwd=self.game)
        args = self.bin / "java-args"
        return result.returncode, result.stdout + result.stderr, args.read_text().split("\n") if args.is_file() else []

    def test_no_mappings_is_no_argument_and_does_not_stop_the_guard(self):
        self.libraries("server-26.4-unpacked.jar")
        status, output, args = self.guard()
        self.assertNotIn("unbound variable", output)
        self.assertEqual(status, 0, output)
        self.assertIn("guard ran", output)
        self.assertEqual(self.guard_args(args), [f"{self.vanilla('server-26.4-unpacked.jar')}", self.patched, self.universal, self.vanilla("server-26.4-unpacked.jar")])

    def test_a_mappings_file_beside_mojangs_bundler_is_still_passed(self):
        self.libraries("server-26.4.jar", mappings=True)
        status, output, args = self.guard()
        self.assertEqual(status, 0, output)
        self.assertEqual(self.guard_args(args), [self.vanilla("server-26.4.jar"), "--mappings", self.vanilla("server-26.4-mappings.txt"),
                                                 self.patched, self.universal])


# A curl for smoke.sh's tests: the platform's maven metadata is the file METADATA names (an HTTP error where FAIL is set),
# any other download a jar.
METADATA_CURL = """#!/usr/bin/env bash
out=/dev/stdout
while [ "$#" -gt 0 ]; do
	if [ "$1" = -o ]; then out="$2"; shift; else url="$1"; fi
	shift
done
case "$url" in
	*maven-metadata.xml) [ -n "${FAIL:-}" ] && exit 22; cat "$METADATA" > "$out" ;;
	*) printf 'a jar' > "$out" ;;
esac
"""

# A harness that records what smoke.sh gave it (the loader, the run, the mods folder) and checks the run as the real one does.
FAKE_HARNESS = """#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/.." && pwd)"
mkdir -p "$4"
printf '%s|%s|%s\n' "${SMOKE_RUN:-}" "$3" "${SMOKE_LOADER:-}" >> "$root/launches.txt"
echo started > "$4/status.txt"
touch "$4/server.out"
python3 -I "$root/ci/check-log.py" "$1" "$2" "${SMOKE_RUN:-server}" "$4" --loader "$3" --summary "$SMOKE_SUMMARY"
"""


# NeoForge's adapter, which finds its newest build: the platform branches have their own platform's alone.
NEOFORGE = HERE / "neoforge" / "platform.sh"
needs_neoforge = unittest.skipUnless(NEOFORGE.is_file(), "NeoForge's adapter, which this checks, isn't on this branch")


class SmokeShTest(unittest.TestCase):
    """ci/smoke.sh itself, in a repository of its own with a harness that only records its launches: the runs' environment and
    mods columns may be empty, and server-oldest's loader is the oldest build the jar accepts."""

    RUNS = ("run\tside\tpart\textended\tgates\tneoforge\tforge\tforge-legacy\tneeds\tmods\tenv\tdescription\twhy_not\n"
            "plain\tserver\tserver\tno\tall\t*\t\t\t\t\t\tNothing added\n"
            "server-oldest\tserver\tserver\tyes\tnone\t*\t\t\t\t\tSMOKE_LOADER=oldest\tThe oldest build\n"
            "server-newest\tserver\tserver\tyes\tnone\t*\t\t\t\t\tSMOKE_LOADER=newest\tThe newest build\n")
    CHECKS = ("id\tside\truns\tgate\tneoforge\tforge\tforge-legacy\tfile\tpattern\twhen\tsame\tdescription\twhy_not\n"
              "started\tserver\tplain server-oldest server-newest\tyes\t*\t\t\tstatus\t^started$\t\t\tserver started\t\n")

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.repo = self.dir / "repo"
        (self.repo / "ci" / "neoforge").mkdir(parents=True)
        for name in ("smoke.sh", "smoke-lib.sh", "plan.py", "check-log.py", "corpus-summary.sh", "corpus-causes.sh", "corpus-lib.sh", "log-digest.py"):
            (self.repo / "ci" / name).write_text((HERE / name).read_text())
            (self.repo / "ci" / name).chmod(0o755)
        (self.repo / "ci" / "neoforge" / "platform.sh").write_text(NEOFORGE.read_text() if NEOFORGE.is_file() else "")
        (self.repo / "ci" / "runs.tsv").write_text(self.RUNS)
        (self.repo / "ci" / "checks.tsv").write_text(self.CHECKS)
        harness = self.repo / "ci" / "smoke-server.sh"
        harness.write_text(FAKE_HARNESS)
        harness.chmod(0o755)
        folder = self.repo / "mc" / "neoforge" / "1.21.1"
        folder.mkdir(parents=True)
        (folder / "gradle.properties").write_text("neoforge_version=21.1.265\njava_version=21\nneoforge_version_range=[21.1,21.2)\n")
        self.bin = self.dir / "bin"
        self.bin.mkdir()
        curl = self.bin / "curl"
        curl.write_text(METADATA_CURL)
        curl.chmod(0o755)
        self.metadata = self.dir / "metadata.xml"
        self.work = self.dir / "work"

    def smoke(self, *args, builds=("21.1.265", "21.1.9", "21.1.250", "21.2.0"), extended=True, fail=False):
        listed = "".join(f"<version>{b}</version>" for b in builds)
        self.metadata.write_text(f"<metadata><versioning><versions>{listed}</versions></versioning></metadata>")
        env = dict(os.environ, PATH=f"{self.bin}{os.pathsep}{os.environ['PATH']}", METADATA=str(self.metadata), SMOKE_WORK=str(self.work),
                   SMOKE_CACHE="", SMOKE_RETRY_WAIT="0", EXTENDED="true" if extended else "false")
        env.pop("RUNNER_TEMP", None)
        if fail:
            env["FAIL"] = "1"
        result = subprocess.run(["bash", str(self.repo / "ci" / "smoke.sh"), "neoforge", "1.21.1", "server", *args], capture_output=True,
                                text=True, env=env, cwd=self.dir)
        launches = self.repo / "launches.txt"
        summary = self.work / "checks-neoforge-1.21.1-server.json"
        return (result.returncode, result.stdout + result.stderr, launches.read_text().split() if launches.is_file() else [],
                json.loads(summary.read_text()) if summary.is_file() else [])

    def test_a_run_with_no_settings_and_no_extended_runs_starts_on_the_bash_macos_has(self):
        status, output, launches, summary = self.smoke("plain", extended=False)
        self.assertNotIn("unbound variable", output)
        self.assertEqual((status, launches), (0, ["plain|21.1.265|"]), output)
        self.assertEqual([(e["run"], e["result"]) for e in summary], [("plain", "pass")])

    def test_the_oldest_run_launches_the_oldest_build_the_range_accepts(self):
        status, output, launches, summary = self.smoke("server-oldest")
        self.assertEqual((status, launches), (0, ["server-oldest|21.1.9|oldest"]), output)
        self.assertIn("The oldest neoforge build for 1.21.1: 21.1.9 (pinned: 21.1.265)", output)
        self.assertEqual([(e["run"], e["result"]) for e in summary], [("server-oldest", "pass")])

    def test_the_pinned_build_being_the_oldest_leaves_nothing_to_run(self):
        status, output, launches, summary = self.smoke("server-oldest", builds=("21.1.265", "21.2.0", "21.1.300"))
        self.assertEqual((status, launches), (0, []), output)
        self.assertEqual([(e["run"], e["result"], e["detail"]) for e in summary],
                         [("server-oldest", "skipped", "the pinned build is the oldest: nothing to run without it")])

    def test_no_build_in_the_range_fails_the_run_and_says_why(self):
        status, output, launches, summary = self.smoke("server-oldest", builds=("21.2.0", "21.0.9"))
        self.assertEqual(launches, [], output)
        self.assertEqual([(e["run"], e["result"]) for e in summary], [("server-oldest", "error")])
        self.assertIn("accepts none of the 2 builds", summary[0]["detail"])
        self.assertIn("no oldest neoforge build of 1.21.1 to run", summary[0]["detail"])
        self.assertIn("::error::server-oldest: no oldest neoforge build of 1.21.1 to run", output)
        self.assertEqual(status, 0, "an informational run's failure is reported, and gates nothing")

    def test_metadata_that_cant_be_fetched_fails_the_run_and_says_why(self):
        status, output, launches, summary = self.smoke("server-oldest", fail=True)
        self.assertEqual(launches, [], output)
        self.assertEqual([(e["run"], e["result"]) for e in summary], [("server-oldest", "error")])
        self.assertIn("couldn't be fetched", summary[0]["detail"])

    @needs_neoforge
    def test_the_newest_run_launches_the_newest_build_of_the_pinned_ones_line(self):
        status, output, launches, summary = self.smoke("server-newest", builds=("21.1.265", "21.1.299", "21.1.300", "21.2.0"))
        self.assertEqual((status, launches), (0, ["server-newest|21.1.300|newest"]), output)
        self.assertEqual([(e["run"], e["result"]) for e in summary], [("server-newest", "pass")])

    @needs_neoforge
    def test_a_newest_build_that_is_the_pinned_one_leaves_nothing_to_run(self):
        status, output, launches, summary = self.smoke("server-newest", builds=("21.1.200", "21.1.265"))
        self.assertEqual((status, launches), (0, []), output)
        self.assertEqual([(e["run"], e["result"], e["detail"]) for e in summary],
                         [("server-newest", "skipped", "the pinned build is the newest: nothing to run without it")])

    @needs_neoforge
    def test_no_newest_build_fails_the_run_and_says_so_instead_of_calling_the_pinned_one_the_newest(self):
        for kwargs in ({"builds": ("21.2.0",)}, {"fail": True}):
            status, output, launches, summary = self.smoke("server-newest", **kwargs)
            self.assertEqual(launches, [], output)
            self.assertEqual([(e["run"], e["result"]) for e in summary], [("server-newest", "error")], output)
            self.assertIn("no newest neoforge build of 1.21.1 to run", summary[0]["detail"])

    def test_a_run_that_gates_stops_the_job_when_it_has_no_oldest_build(self):
        runs = (self.repo / "ci" / "runs.tsv").read_text().replace("server-oldest\tserver\tserver\tyes\tnone", "server-oldest\tserver\tserver\tyes\tall")
        (self.repo / "ci" / "runs.tsv").write_text(runs)
        status, output, launches, summary = self.smoke("server-oldest", builds=("21.2.0",))
        self.assertEqual((status, launches), (1, []), output)


# A pgrep -P that reads a process's children from a file of the test's.
FAKE_PGREP = """#!/usr/bin/env bash
cat "$(dirname "$0")/../children/$2" 2>/dev/null
"""

# A sudo that asks for no password, as CI's runner has, and one that would ask for one.
FREE_SUDO = """#!/usr/bin/env bash
[ "$1" = -n ] || exit 2
shift
[ "$1" = true ] || echo "$*" >> "$(dirname "$0")/sudo-calls"
exec "$@"
"""
NO_SUDO = """#!/usr/bin/env bash
exit 1
"""

# A jhsdb that records its arguments and prints a thread as each form of jstack does.
FAKE_JHSDB = """#!/usr/bin/env bash
echo "$*" >> "$(dirname "$0")/calls"
if [ "$2" = --mixed ]; then echo "----------------- 12 -----------------"; fi
echo '"main" #1 native frames of the game'
"""

# kill -QUIT as a JVM takes it: one the test lets answer appends its dump to the console, any other stays silent.
FAKE_KILL = """kill() {
	[ "$1" = -QUIT ] || { command kill "$@"; return; }
	echo "$2" >> signalled
	if [ -f "answers/$2" ]; then
		printf 'Full thread dump of %s\\n\\n"Render thread" #1 of %s\\n\\n' "$2" "$2" >> client.out
	fi
}
"""

LAUNCHER, GAME = 100, 101


class ThreadDumpTest(unittest.TestCase):
    """dump_java_threads: each JVM's own dump, and a look from outside at one that prints none, on a /proc of the test's."""

    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())
        self.bin = self.dir / "bin"
        for folder in (self.bin, self.dir / "answers", self.dir / "children", self.dir / "proc", self.dir / "jdk" / "bin"):
            folder.mkdir(parents=True)
        self.command("pgrep", FAKE_PGREP)
        self.command("sudo", FREE_SUDO)
        (self.dir / "jdk" / "bin" / "java").write_text("")
        self.jhsdb(FAKE_JHSDB)
        # What an earlier dump left in the console is no answer to this one.
        (self.dir / "client.out").write_text("the game's log\nFull thread dump of long ago\n")

    def command(self, name, script, folder=None):
        path = (folder or self.bin) / name
        path.write_text(script)
        path.chmod(0o755)

    def jhsdb(self, script):
        self.command("jhsdb", script, self.dir / "jdk" / "bin")

    def process(self, pid, parent, comm="java", cmdline=("java",), answers=False):
        with open(self.dir / "children" / str(parent), "a") as children:
            children.write(f"{pid}\n")
        folder = self.dir / "proc" / str(pid)
        task = folder / "task" / str(pid + 1000)
        task.mkdir(parents=True)
        (folder / "comm").write_text(comm + "\n")
        (folder / "cmdline").write_bytes(b"".join(a.encode() + b"\0" for a in cmdline))
        (folder / "status").write_text("Name:\tjava\nState:\tS (sleeping)\nThreads:\t1\nSigBlk:\t0000000000000000\n"
                                       "SigIgn:\t0000000000000004\nSigCgt:\t2000000181005ccf\nVmRSS:\t1 kB\n")
        (folder / "exe").symlink_to(self.dir / "jdk" / "bin" / "java")
        (task / "comm").write_text("VM Thread\n")
        (task / "status").write_text("Name:\tVM Thread\nState:\tD (disk sleep)\n")
        (task / "wchan").write_text("futex_wait_queue")
        (task / "syscall").write_text("202 0x7f00 0x80\n")
        if answers:
            (self.dir / "answers" / str(pid)).touch()
        return task

    def client(self, launcher_answers=True, game_answers=False):
        """HeadlessMC's process tree: xvfb-run's Xvfb and launcher under timeout (1), the game under the launcher."""
        self.process(99, 1, comm="Xvfb")
        self.process(LAUNCHER, 1, cmdline=("java", "-jar", "hmc.jar", "--command"), answers=launcher_answers)
        return self.process(GAME, LAUNCHER, cmdline=("java", "-Xss1M", "net.minecraft.client.main.Main"), answers=game_answers)

    def dump(self, settings=""):
        script = (f"PROC_ROOT={self.dir / 'proc'} DUMP_ANSWER_SECONDS=1\n{settings}\n{FAKE_KILL}set -euo pipefail\n"
                  "dump_java_threads 1 client.out thread-dump.txt thread-dump-outside.txt\necho dumped")
        started = time.monotonic()
        status, output = source_lib(script, self.dir, self.bin)
        self.assertEqual(status, 0, output)
        self.assertIn("dumped", output)
        self.seconds = time.monotonic() - started
        return output

    def read(self, name):
        path = self.dir / name
        return path.read_text() if path.is_file() else ""

    def test_a_process_that_answers_is_reported_by_its_own_dump_and_not_looked_at_from_outside(self):
        self.client(game_answers=True)
        output = self.dump()
        self.assertEqual(self.read("signalled").split(), [str(GAME), str(LAUNCHER)], "the game's first")
        self.assertIn(f"Full thread dump of {GAME}", self.read("thread-dump.txt"))
        self.assertIn(f"Full thread dump of {LAUNCHER}", self.read("thread-dump.txt"))
        self.assertEqual(self.read("thread-dump-outside.txt"), "", output)
        self.assertEqual(self.read("jdk/bin/calls"), "")

    def test_a_silent_process_is_looked_at_from_outside(self):
        self.client()
        output = self.dump()
        outside = self.read("thread-dump-outside.txt")
        self.assertIn(f"Java process {GAME} printed no thread dump of its own", output)
        self.assertNotIn(f"Java process {LAUNCHER} printed no", output)
        for line in ("State:\tS (sleeping)", "Threads:\t1", "SigBlk:", "SigIgn:\t0000000000000004", "SigCgt:",
                     f"{GAME + 1000} VM Thread | D (disk sleep) | futex_wait_queue | 202 0x7f00 0x80",
                     '"main" #1 native frames of the game'):
            self.assertIn(line, outside)
        self.assertNotIn("VmRSS", outside)
        self.assertLess(outside.index("SigCgt"), outside.index("native frames"), "what the kernel says comes first")
        self.assertEqual(self.read("jdk/bin/calls").splitlines(), [f"jstack --pid {GAME}", f"jstack --mixed --pid {GAME}"],
                         "--mixed loses Java frames, so it only adds to the plain stacks")
        # As root, with a limit of its own.
        self.assertIn(f"timeout -s KILL 15 {self.dir / 'jdk' / 'bin' / 'jhsdb'} jstack --pid", self.read("bin/sudo-calls"))

    def test_without_a_sudo_that_asks_for_no_password_the_tools_run_as_they_are(self):
        self.command("sudo", NO_SUDO)
        self.client()
        self.dump()
        outside = self.read("thread-dump-outside.txt")
        self.assertIn("futex_wait_queue", outside)
        self.assertIn("native frames of the game", outside)

    def test_what_proc_refuses_is_marked_and_the_rest_is_read(self):
        (self.client() / "syscall").unlink()
        self.dump()
        self.assertIn("VM Thread | D (disk sleep) | futex_wait_queue | ?", self.read("thread-dump-outside.txt"))

    def test_the_native_frames_are_read_even_where_the_java_ones_fail(self):
        self.client()
        self.jhsdb('#!/usr/bin/env bash\nif [ "$2" != --mixed ]; then exit 1; fi\necho "native frames of the game"\n')
        self.dump()
        outside = self.read("thread-dump-outside.txt")
        self.assertRegex(outside, rf"jhsdb jstack --pid {GAME}: failed or stopped")
        self.assertIn("native frames of the game", outside)

    def test_a_tool_that_hangs_is_cut_off(self):
        self.client()
        self.jhsdb('#!/usr/bin/env bash\necho "$*" >> "$(dirname "$0")/calls"\nexec sleep 60\n')
        self.dump("DUMP_SECONDS=5")
        self.assertLess(self.seconds, 20)
        outside = self.read("thread-dump-outside.txt")
        self.assertRegex(outside, rf"jhsdb jstack --pid {GAME}: failed or stopped after at most \d s")
        self.assertIn(f"jhsdb jstack --mixed --pid {GAME}: not run, no time left", outside)

    def test_a_proc_file_that_never_answers_leaves_time_for_the_stacks(self):
        task = self.client()
        (task / "wchan").unlink()
        os.mkfifo(task / "wchan")
        self.dump()
        self.assertLess(self.seconds, 20)
        outside = self.read("thread-dump-outside.txt")
        self.assertRegex(outside, r"system call: failed or stopped after at most 5 s")
        self.assertIn("SigCgt:", outside)
        self.assertIn("native frames of the game", outside)

    def test_no_java_process_at_all_is_said_in_one_line(self):
        self.process(99, 1, comm="Xvfb")
        output = self.dump()
        self.assertIn("No Java process is running under the client", output)
        self.assertIn("No Java process is running under the client", self.read("thread-dump-outside.txt"))
        self.assertEqual(len(self.read("thread-dump-outside.txt").splitlines()), 1)
        self.assertEqual(self.read("signalled"), "")

    def test_a_game_that_is_gone_is_said_in_one_line(self):
        self.process(LAUNCHER, 1, cmdline=("java", "-jar", "hmc.jar"), answers=True)
        output = self.dump()
        self.assertIn("No Java process but the launcher's is running", output)
        self.assertEqual(len(self.read("thread-dump-outside.txt").splitlines()), 1)

    def test_the_log_shows_the_launching_threads_and_every_thread_of_a_silent_process(self):
        names = ["main", "modloading-worker-0", "pool-4-thread-1", "Render thread", "C2 CompilerThread0"]
        (self.dir / "dump").write_text("".join(f'"{name}" #1\n   at frame\n\n' for name in names))
        outside = ["-- first part", '"GC Thread#0" os_prio=0'] + [f"a{n}" for n in range(700)] + ["-- second part", "kept"]
        (self.dir / "outside").write_text("\n".join(outside) + "\n")
        _, output = source_lib("set -euo pipefail\nshow_thread_dumps dump outside", self.dir, self.bin)
        for name in names[:4]:
            self.assertIn(f'"{name}"', output)
        self.assertNotIn("C2 CompilerThread0", output)
        self.assertIn('"GC Thread#0"', output)
        self.assertIn("a597\n", output)
        self.assertNotIn("a598\n", output)
        self.assertIn("-- second part\nkept", output)


# A game that answers no SIGQUIT: started with the signal ignored and -Xrs, so its JVM installs no handler of its own.
SILENT_JAVA = """class Silent {
	public static void main(String[] args) throws Exception {
		System.out.println("ready");
		Thread.sleep(120_000);
	}
}
"""


def real_tools():
    """Whether this machine can look at a JVM as CI's runner does: Linux's /proc, a JDK and a sudo that asks nothing."""
    return (sys.platform == "linux" and shutil.which("java") is not None and shutil.which("sudo") is not None
            and subprocess.run(["sudo", "-n", "true"], capture_output=True).returncode == 0)


class RealThreadDumpTest(unittest.TestCase):
    @unittest.skipUnless(real_tools(), "needs Linux, java and a sudo that asks for no password")
    def test_a_real_jvm_that_answers_no_sigquit_is_read_from_outside(self):
        work = Path(tempfile.mkdtemp())
        (work / "Silent.java").write_text(SILENT_JAVA)
        console = work / "client.out"
        with open(console, "w") as out:
            game = subprocess.Popen(["java", "-Xrs", "Silent.java"], cwd=work, stdout=out, stderr=out,
                                    preexec_fn=lambda: signal.signal(signal.SIGQUIT, signal.SIG_IGN))
        try:
            deadline = time.monotonic() + 60
            while "ready" not in console.read_text():
                self.assertIsNone(game.poll(), console.read_text())
                self.assertLess(time.monotonic(), deadline, "the JVM did not start")
                time.sleep(0.2)
            status, output = source_lib(f"set -euo pipefail\ndump_java_threads {os.getpid()} client.out thread-dump.txt "
                                        "thread-dump-outside.txt", work, work)
            self.assertEqual(status, 0, output)
            self.assertIn(f"Java process {game.pid} printed no thread dump of its own", output)
            outside = (work / "thread-dump-outside.txt").read_text()
            self.assertRegex(outside, r"SigIgn:\s+[0-9a-f]*[4-7c-f]\n")
            # The kernel's view of the threads, root's to read, and the JVM's stacks, native frames and Java ones.
            self.assertRegex(outside, rf"{game.pid} java \| S \(sleeping\) \| \S+ \| \d+ 0x")
            self.assertRegex(outside, r"-{10,} \d+ -{10,}")
            self.assertIn("Silent.main", outside)
            self.assertIsNone(game.poll(), "the look left the JVM running")
        finally:
            game.kill()
            game.wait()


if __name__ == "__main__":
    unittest.main()
