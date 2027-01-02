#!/usr/bin/env bash
# Pass a compiled cos 8.3 / coss 7.3 source tree. No external services.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
tmp=$(mktemp -d)
trap 'rm -r "$tmp"' EXIT
compare_replays(){
    local cp="$tmp:$1/cos/build/classes:${ANDROID_JSON_JAR:?}:${ANDROID_HOME:?}/platforms/android-34/android.jar"
    javac -encoding UTF-8 -cp "$cp" -d "$tmp" "$here/ReplayEquivalence.java"
    java -Xmx256m -cp "$cp" com.cos.common.ReplayEquivalence "${SEEDS:-12}"
}
compare_replays "${1:?compiled baseline tree}" >"$tmp/before"
compare_replays "${2:-$here/../..}" >"$tmp/after"
diff -u "$tmp/before" "$tmp/after"
awk '{sum+=$3} END{print "PASS",NR,"replays,",sum,"fields compared"}' "$tmp/after"
