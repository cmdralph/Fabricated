# Sourced by the harness (ci/smoke-server.sh, ci/smoke-client.sh) once it set platform, mc, loader, work and side: the
# platform's adapter (ci/<platform>/platform.sh, which installs and launches that loader) and what both sides share.
# shellcheck shell=bash disable=SC2154 # platform, mc, loader, work and side are the sourcing script's
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# shellcheck source=ci/neoforge/platform.sh
source "$root/ci/$platform/platform.sh"

# A job starts the game several times on one version. Each side's install (before any mod is added) is kept in
# $SMOKE_CACHE/<side>, and every run after the first copies it; CI restores and saves that folder between jobs (ci.yml).
# In GitHub Actions SMOKE_CACHE defaults to the job's temporary folder; elsewhere, or set empty, every run installs.
SMOKE_CACHE="${SMOKE_CACHE-${RUNNER_TEMP:+$RUNNER_TEMP/smoke-cache}}"

# cached_install <dir> <command...>: <command> installs into <dir> (relative to the current folder), once per loader
# version, and once more if it fails: a loader's installer downloads its libraries itself, past curl's retries, and a
# second run reuses what the first downloaded. With SMOKE_INSTALL_ONLY it only fills the cache.
cached_install() {
	local dir="$1" cache="$SMOKE_CACHE/$side/$platform-$loader"
	shift
	if [ -n "$SMOKE_CACHE" ] && [ -f "$cache.complete" ]; then
		[ -n "${SMOKE_INSTALL_ONLY:-}" ] && return
		mkdir -p "$dir"
		cp -a "$cache/." "$dir/"
		echo "Copied the $side install of $platform $loader from the cache"
		return
	fi
	"$@" || { echo "The $side install of $platform $loader failed; trying it once more"; "$@"; } || return 1
	if [ -n "$SMOKE_CACHE" ]; then
		rm -rf "$cache"
		mkdir -p "$cache"
		cp -a "$dir/." "$cache/"
		touch "$cache.complete"
	fi
}

# retrying_curl <curl arguments...>: how the harness and the adapters download: failing on an HTTP error. curl tries a
# timeout or a server's error again itself, for up to five minutes; a connection that is refused, reset or dropped
# part way, which curl doesn't, is tried up to four more times here, from the start. Without -o the answer is kept
# back until a whole one came, so what reads it never gets part of one and then all of it.
retrying_curl() {
	local arg out='' attempt status=0
	for arg in "$@"; do
		if [ "$arg" = -o ]; then out=given; fi
	done
	if [ -z "$out" ]; then out=$(mktemp); fi
	for attempt in 1 2 3 4 5; do
		if [ "$out" = given ]; then
			curl -fsSL --retry 8 --retry-max-time 300 "$@"
		else
			curl -fsSL --retry 8 --retry-max-time 300 -o "$out" "$@"
		fi
		status=$?
		case $status in
			# No connection, a TLS handshake cut short, part of a file, an empty answer, a send or a receive that failed,
			# an HTTP/2 stream reset.
			7|18|35|52|55|56|92) [ "$attempt" = 5 ] || sleep "${SMOKE_RETRY_WAIT:-$((attempt * 10))}" ;;
			*) break ;;
		esac
	done
	if [ "$out" != given ]; then
		if [ "$status" = 0 ]; then cat "$out"; fi
		rm -f "$out"
	fi
	return "$status"
}

# download <url> <file>: a pinned download, kept in the cache's downloads folder by its URL. A failed one, which may
# have left part of the file, fails and is not cached: smoke.sh, which runs without errexit, reads the status.
download() {
	local cached
	cached="$SMOKE_CACHE/downloads/$(printf '%s' "$1" | sha256sum | cut -c1-32)"
	if [ -n "$SMOKE_CACHE" ] && [ -s "$cached" ]; then
		cp "$cached" "$2"
		return
	fi
	retrying_curl -o "$2" "$1" || return
	if [ -n "$SMOKE_CACHE" ]; then
		mkdir -p "$SMOKE_CACHE/downloads"
		cp "$2" "$cached"
	fi
}

# install_runtime_test <mods dir> <version>: mc-runtime-test, which creates a singleplayer world and quits the game (the
# client runs' driver): upstream's <version> build for the game, from its release. Upstream has no build for 26.4, so there
# the build's own stand-in is used, the mc-runtime-test.jar the build left beside the test mods (mc/mc.gradle's
# testmodRuntimeJar), wherever the build made one. Drop the stand-in and the build of it once upstream has a build for 26.4
# and later.
install_runtime_test() {
	local standin="$testmods_dir/mc-runtime-test.jar" name="mc-runtime-test-$mc-$2-$mcrt_loader-release.jar"
	if [ -f "$standin" ]; then
		cp "$standin" "$1/"
		echo "mc-runtime-test: the build's stand-in, $standin"
		return
	fi
	download "https://github.com/headlesshq/mc-runtime-test/releases/download/$2/$name" "$1/$name" || {
		echo "::error::$name couldn't be downloaded, and the build made no stand-in for Minecraft $mc ($standin): a version upstream has no build for needs it, which the testmods task builds"
		return 1
	}
}

# client_jvm_args: the game's own options on a client, for HeadlessMC's --jvm. The double quotes are part of the argument:
# HeadlessMC joins its arguments with spaces and splits the result itself, so without them only the first option reached the
# game. SMOKE_CLOSE_SCREENS=1 (ci/runs.tsv's corpus clients) has mc-runtime-test close whatever screen is open once the
# player is in the world, where it otherwise waits until none is: a mod's screen asking the player to choose (Origins'
# ChooseOriginScreen) never closes, and the run ended at its time limit saying nothing of what loaded (CORPUS-66). It still
# waits for the player's chunk and ticks. A client that never has a player in a world, as a disconnected one, has nothing
# closed, and vanilla's error screen still stops the game.
client_jvm_args() {
	echo "\"-Djava.awt.headless=true -DMcRuntimeGameTest=false${SMOKE_CLOSE_SCREENS:+ -DMcRuntimeGameTestCloseAnyScreen=true}\""
}

# report_closed_screens <game log>: a warning per class of screen mc-runtime-test closed (its "Screen not yet null:
# <screen>", then "Closing screen"), once each, so a run that SMOKE_CLOSE_SCREENS let finish says which screen it passed
# over. Vanilla's CreateWorldScreen, which mc-runtime-test closes in every run, isn't named.
report_closed_screens() {
	[ -f "$1" ] || return 0
	awk '
		/Screen not yet null: / { screen = $0; sub(/.*Screen not yet null: /, "", screen); sub(/(@[0-9a-f]+)?[ \t\r]*$/, "", screen); next }
		/Closing screen[ \t\r]*$/ {
			if (screen != "" && screen !~ /\.worldselection\.CreateWorldScreen$/ && !seen[screen]++)
				print "::warning::A screen was open with the player in the world and was closed for the run to go on: " screen
			screen = ""
		}
	' "$1"
}

# The Fabricated jar the build left for this version (the newest, should a local build have left several).
fabricated_jar() {
	local name found
	for name in "${jar_globs[@]}"; do
		# shellcheck disable=SC2086,SC2012 # the glob is meant to expand; the names are the build's
		found=$(ls -t "$root"/build/libs/$name 2>/dev/null | head -n 1)
		if [ -n "$found" ]; then echo "$found"; return; fi
	done
	echo "No Fabricated jar for Minecraft $mc in build/libs (${jar_globs[*]})" >&2
	return 1
}

# config_file <path>: the real path of a config file the repository holds for the runs, in ci/config, named relative to
# the repository's root. An absolute path, or one that leads out of ci/config (through .. or a symbolic link), fails.
config_file() {
	local dir real
	case "$1" in
		'' | /*) echo "$1: not a path relative to the repository" >&2; return 1 ;;
	esac
	dir=$(realpath -e -- "$root/ci/config") || return 1
	if ! real=$(realpath -e -- "$root/$1" 2>/dev/null); then
		echo "$1: no such file in the repository" >&2
		return 1
	fi
	case "$real" in
		"$dir"/*) ;;
		*) echo "$1: not in ci/config" >&2; return 1 ;;
	esac
	if [ ! -f "$real" ]; then
		echo "$1: not a file" >&2
		return 1
	fi
	echo "$real"
}

# add_mods <mods dir>: Fabricated, the side's test mods (SMOKE_TESTMODS=none leaves them out) and the extra mods; the
# folder's listing goes to mods.txt, and what the run had to flags.txt, which a run in the same folder reads again.
add_mods() {
	mkdir -p "$1"
	cp "$(fabricated_jar)" "$1/"
	testmods="${SMOKE_TESTMODS:-all}"
	if [ "$testmods" != none ]; then
		"${side}_testmods" "$1"
		if [ "$side" = server ]; then
			# Two Fabric mods that depend on each other, as Fabric allows: the loader's sorter refuses a cycle of load
			# orderings, so Fabricated leaves one of theirs out (ORDER-1), and the server must still start.
			mkdir -p cycle
			for self in a b; do
				other=$([ "$self" = a ] && echo b || echo a)
				printf '{"schemaVersion": 1, "id": "fabricated_cycle_%s", "version": "1.0.0", "depends": {"fabricated_cycle_%s": "*"}}\n' "$self" "$other" > cycle/fabric.mod.json
				jar --create --file "$1/fabricated-cycle-$self.jar" -C cycle fabric.mod.json
			done
		fi
	fi
	has_extra=
	if [ -n "$extra" ] && ls "$extra"/*.jar > /dev/null 2>&1; then
		cp "$extra"/*.jar "$1/"
		has_extra=1
	fi
	# shellcheck disable=SC2012 # a listing for the log and the checks
	ls -1 "$1" | tee mods.txt
	printf 'testmods=%s\nhas_extra=%s\n' "$testmods" "$has_extra" > flags.txt
}

# write_config <config dir>: Fabricated's config from SMOKE_ON_ENTRYPOINT_FAILURE, SMOKE_LOG_LEVEL and FABRICATED_MODS
# (its "mods" object), each left out when empty, the adapter's defaults filled in first (config_defaults).
write_config() {
	config_defaults
	local fields=()
	[ -n "${SMOKE_ON_ENTRYPOINT_FAILURE:-}" ] && fields+=("\"onEntrypointFailure\": \"$SMOKE_ON_ENTRYPOINT_FAILURE\"")
	[ -n "${SMOKE_LOG_LEVEL:-}" ] && fields+=("\"logLevel\": \"$SMOKE_LOG_LEVEL\"")
	[ -n "${FABRICATED_MODS:-}" ] && fields+=("\"mods\": $FABRICATED_MODS")
	[ ${#fields[@]} -eq 0 ] && return
	mkdir -p "$1"
	(IFS=,; echo "{ \"schema\": 1, ${fields[*]} }") | tee "$1/fabricated.json"
}

# descendants <pid>, kill_tree <pid>: a process's children, theirs and so on; the process with them all, given five
# seconds to stop (run.sh starts Java as its child, HeadlessMC the game).
descendants() {
	local child
	for child in $(pgrep -P "$1" || true); do
		echo "$child"
		descendants "$child"
	done
}
kill_tree() {
	local pids pid alive
	pids="$(descendants "$1") $1"
	# shellcheck disable=SC2086 # one pid per word
	kill $pids 2>/dev/null || true
	for _ in 1 2 3 4 5; do
		sleep 1
		alive=
		for pid in $pids; do kill -0 "$pid" 2>/dev/null && alive=1; done
		[ -z "$alive" ] && return 0
	done
	# shellcheck disable=SC2086
	kill -9 $pids 2>/dev/null || true
}

# oldest_loader: the oldest build of the platform's loader that the jars accept (the range in the version's gradle.properties,
# read off the platform's maven metadata: ci/plan.py oldest), for the run server-oldest. Printed; where there is none, or
# the metadata can't be fetched or read, nothing is, and the reason goes to stderr: no build is ever guessed.
oldest_loader() {
	local url metadata
	case "$platform" in
		neoforge) url=https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml ;;
		*) echo "$platform: no maven metadata is known to name its oldest build in" >&2; return 1 ;;
	esac
	metadata=$(retrying_curl "$url") || { echo "the maven metadata at $url couldn't be fetched" >&2; return 1; }
	printf '%s' "$metadata" | (cd "$root" && python3 -I ci/plan.py oldest "$platform" "$mc")
}

# diagnose <game log> <console>: the first errors and Mixin's failures, for the log.
diagnose() {
	echo "::group::First errors in the game log"
	# Mixin's notice for each config without minVersion is an ERROR line that changes nothing.
	grep -n -E "/(ERROR|FATAL)\]|Exception|Caused by" "$1" 2>/dev/null | grep -v 'does not specify "minVersion"' | head -n 80 || true
	echo "::endgroup::"
	echo "::group::Mixin failures in the logs"
	grep -h -m 20 -E "InjectionError|Invalid[A-Za-z]*Exception|MixinApplyError|MixinInitialisationError|Mixin apply for mod .* failed" \
		"$2" "$1" 2>/dev/null | cut -c1-600 || true
	echo "::endgroup::"
}

# bridge_guard: core's InvokerBridgeGuard on the installed server's game (LEAVE-6): the overrides, in the game's and the
# platform's classes, of what an invoker bridge's fixed parameter reaches ignore it, as the game doesn't check them. Read
# from the libraries as the game runs them: the patched game first (one jar of the whole game on NeoForge 21.11 and
# later, of the patched classes on NeoForge 21.1 and Forge), the platform's own classes, then vanilla's in the names the
# game runs with (as Forge's installer leaves it, -official.jar, or -srg.jar on NeoForge 21.1 and Forge 43 and 47, or
# -unpacked.jar on 26.x; on NeoForge 21.11 and later Mojang's bundler, read through the mappings beside it where they
# are). Its line, and how long the whole run took, go to invoker-bridges.txt (the checks' "bridges").
bridge_guard() {
	local lib=libraries loader_name=Forge jar module patched='' platform_jar='' vanilla='' mappings=() game=() asm=() started
	[ "$platform" = neoforge ] && loader_name=NeoForge
	for jar in "$lib"/net/neoforged/minecraft-server-patched/*/minecraft-server-patched-*.jar "$lib"/net/neoforged/neoforge/*/neoforge-*-server.jar \
		"$lib"/net/minecraftforge/forge/*/forge-*-server.jar; do
		if [ -f "$jar" ]; then patched="$jar"; break; fi
	done
	for jar in "$lib"/net/neoforged/neoforge/*/neoforge-*-universal.jar "$lib"/net/minecraftforge/forge/*/forge-*-universal.jar; do
		if [ -f "$jar" ]; then platform_jar="$jar"; break; fi
	done
	for jar in "$lib/net/minecraft/server/$mc/server-$mc-official.jar" "$lib"/net/minecraft/server/"$mc"-*/server-"$mc"-*-srg.jar \
		"$lib/net/minecraft/server/$mc/server-$mc-unpacked.jar" "$lib/net/minecraft/server/$mc/server-$mc.jar"; do
		if [ -f "$jar" ]; then vanilla="$jar"; break; fi
	done
	if [ -z "$patched" ] || [ -z "$platform_jar" ] || [ -z "$vanilla" ]; then
		echo "FABRICATED-GUARD invoker bridge overrides ERROR: no game jars among the libraries (patched: ${patched:-none}, platform: ${platform_jar:-none}, vanilla: ${vanilla:-none})" | tee invoker-bridges.txt
		return
	fi
	game=("$patched" "$platform_jar")
	if [ "$vanilla" = "$lib/net/minecraft/server/$mc/server-$mc.jar" ]; then
		[ -f "$lib/net/minecraft/server/$mc/server-$mc-mappings.txt" ] && mappings=(--mappings "$lib/net/minecraft/server/$mc/server-$mc-mappings.txt")
	else
		game+=("$vanilla")
	fi
	for module in asm asm-tree asm-commons; do
		# shellcheck disable=SC2012 # the installer's names, newest version last
		asm+=("$(ls "$lib"/org/ow2/asm/$module/*/$module-[0-9]*.jar 2>/dev/null | sort -V | tail -n 1)")
	done
	started=$(date +%s%N)
	java -cp "$(fabricated_jar):$(IFS=:; echo "${asm[*]}")" io.github.cmdralph.fabricated.core.mixin.InvokerBridgeGuard "$loader_name" "$vanilla" \
		${mappings[@]+"${mappings[@]}"} "${game[@]}" > invoker-bridges.txt 2>&1 || true
	echo "Invoker bridge guard, the whole run: $(( ($(date +%s%N) - started) / 1000000 )) ms" >> invoker-bridges.txt
	cat invoker-bridges.txt
}

# evaluate: the run's checks (ci/check-log.py), whose exit status is the harness's.
evaluate() {
	local args=("$platform" "$mc" "${SMOKE_RUN:-$side}" "$work" --loader "$loader")
	# shellcheck disable=SC1091
	source "$work/flags.txt"
	[ -n "$has_extra" ] && args+=(--extra)
	[ "$testmods" = none ] && args+=(--no-testmods)
	[ -n "${SMOKE_SUMMARY:-}" ] && args+=(--summary "$SMOKE_SUMMARY")
	echo "Checks of ${SMOKE_RUN:-$side}:"
	python3 -I "$root/ci/check-log.py" "${args[@]}"
}

# dump_java_threads <pid> <console> <dump> <outside>: what the Java processes under <pid> are doing, so a hang can be
# diagnosed from the log. SIGQUIT makes a JVM print every thread's stack to its output (<console>, which they share) and
# carry on, and jstack can't attach to the game here. What is appended to the console tells whose dump it is, so one
# process is signalled at a time, the deepest (the game's) first: a late dump is then never taken for the game's. <dump>
# gets the console from the first dump on. A process that printed none, as a JVM that reaches no safepoint prints none, is
# looked at from outside (outside_view), into <outside>. A dump takes about DUMP_SECONDS (35) at most, of the 45 the
# harness leaves before its timeout. PROC_ROOT stands in for /proc in the tests.
dump_java_threads() {
	local console="$2" dump="$3" outside="$4" proc="${PROC_ROOT:-/proc}" pid pids='' silent='' has_game='' size waited
	local dump_deadline=$((SECONDS + ${DUMP_SECONDS:-35}))
	: > "$outside"
	for pid in $(descendants "$1"); do
		[ "$(cat "$proc/$pid/comm" 2>/dev/null)" = java ] || continue
		pids="$pid $pids"
		# HeadlessMC's own JVM runs smoke-client.sh's hmc.jar; any other is the game's.
		case " $(cat "$proc/$pid/cmdline" 2>/dev/null | tr '\0' ' ') " in
			*' hmc.jar '*) ;;
			*) has_game=1 ;;
		esac
	done
	if [ -z "$pids" ]; then
		echo "No Java process is running under the client, neither the launcher's nor the game's: no threads to dump" | tee -a "$outside"
	elif [ -z "$has_game" ]; then
		echo "No Java process but the launcher's is running: there are no game threads to dump" | tee -a "$outside"
	fi
	for pid in $pids; do
		size=$(wc -c < "$console")
		kill -QUIT "$pid" 2>/dev/null || continue
		waited=0
		# grep -c reads to the end: one that stops at its match would break the pipe, which pipefail takes for no match.
		until tail -c "+$((size + 1))" "$console" | grep -c '^Full thread dump' > /dev/null; do
			if [ "$waited" -ge $((${DUMP_ANSWER_SECONDS:-5} * 5)) ]; then
				silent="$silent $pid"
				break
			fi
			sleep 0.2
			waited=$((waited + 1))
		done
		# The rest of this dump, before the next one starts.
		sleep 1
	done
	for pid in $silent; do
		outside_view "$pid" "$outside"
	done
	# Last, so that a dump which came late is in it too.
	awk '/^Full thread dump/ { dump = 1 } dump' "$console" > "$dump" || true
}

# outside_view <pid> <file>: what can be seen of a Java process without its JVM's help, added to <file>: its state, its
# signal masks and each thread's from /proc, then the stacks jhsdb reads out of its memory, native frames included (plain
# jstack where that fails), with the jhsdb of the JDK it runs on. Each step is bounded, all by dump_java_threads's
# dump_deadline. As root where sudo asks for no password: Yama lets only an ancestor trace a process or read its threads'
# system calls.
outside_view() {
	local pid="$1" file="$2" proc="${PROC_ROOT:-/proc}" sudo_ok='' jhsdb seen
	echo "Java process $pid printed no thread dump of its own after SIGQUIT; it is looked at from outside" | tee -a "$file"
	if timeout -s KILL 2 sudo -n true > /dev/null 2>&1; then sudo_ok=1; fi
	look "$file" "/proc/$pid: its state and signals, then each thread's id, name, state, wchan and system call" 5 \
		bash -c "$(declare -f proc_view); proc_view \"\$1\"" _ "$proc/$pid" || true
	jhsdb=$(readlink "$proc/$pid/exe" 2>/dev/null || true)
	jhsdb="${jhsdb%/*}/jhsdb"
	if [ ! -x "$jhsdb" ]; then
		echo "-- no jhsdb beside the java process $pid runs ($jhsdb)" >> "$file"
		return
	fi
	# --mixed marks each thread it prints with a line of dashes, and can end well having printed none.
	seen=$(grep -c '^--------' "$file" || true)
	if ! look "$file" "jhsdb jstack --mixed --pid $pid" 15 "$jhsdb" jstack --mixed --pid "$pid" ||
		[ "$(grep -c '^--------' "$file" || true)" = "$seen" ]; then
		look "$file" "jhsdb jstack --pid $pid" 8 "$jhsdb" jstack --pid "$pid" || true
	fi
}

# look <file> <title> <seconds> <command...>: the command's output under its title, added to <file>; stopped after that
# long, or at dump_deadline. It fails when the command does, is stopped, or isn't started for want of time.
look() {
	local file="$1" title="$2" limit="$3" left=$((dump_deadline - SECONDS)) status=0
	shift 3
	if [ "$left" -lt "$limit" ]; then limit=$left; fi
	if [ "$limit" -le 0 ]; then
		echo "-- $title: not run, no time left" >> "$file"
		return 1
	fi
	echo "-- $title" >> "$file"
	# A command run by sudo is root's, out of the outer timeout's reach, so it has its own; the outer one bounds sudo.
	# The output goes to a file, so nothing left behind holds the harness up on a pipe.
	if [ -n "$sudo_ok" ]; then
		timeout -s KILL $((limit + 1)) sudo -n timeout -s KILL "$limit" "$@" < /dev/null >> "$file" 2>&1 || status=$?
	else
		timeout -s KILL "$limit" "$@" < /dev/null >> "$file" 2>&1 || status=$?
	fi
	if [ "$status" -ne 0 ]; then echo "-- $title: failed or stopped after at most $limit s (status $status)" >> "$file"; fi
	return "$status"
}

# proc_view <process's /proc folder>: outside_view's part from /proc; "?" for what can't be read.
proc_view() {
	local task
	grep -E '^(State|Threads|SigBlk|SigIgn|SigCgt):' "$1/status"
	for task in "$1"/task/*; do
		printf '%s %s | %s | %s | %s\n' "${task##*/}" "$(cat "$task/comm" 2>/dev/null || echo '?')" \
			"$(sed -n 's/^State:[[:space:]]*//p' "$task/status" 2>/dev/null)" \
			"$(cat "$task/wchan" 2>/dev/null || echo '?')" "$(cat "$task/syscall" 2>/dev/null || echo '?')"
	done
}

# show_thread_dumps <dump> <outside>: dump_java_threads's files, for the log: of the dumps, the game's own threads and
# those that launch it ("main" until it is named "Render thread", mod loading's and the pools'); of a process looked at
# from outside, every thread, each part cut at 600 lines (the file itself is uploaded with the logs).
show_thread_dumps() {
	awk 'BEGIN { RS = ""; ORS = "\n\n" } /^"(main"|Render thread|Server thread|Netty|Local|IO-Worker|Worker-Main|modloading-worker|pool-)/' "$1" || true
	awk '/^-- / { lines = 0 } lines++ < 600' "$2" || true
}
