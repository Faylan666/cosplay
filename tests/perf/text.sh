#!/usr/bin/env bash
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=${1:-"$here/../.."}
tmp=$(mktemp -d)
trap 'rm -r "$tmp"' EXIT
cp="$tmp:$repo/cos/build/classes:${ANDROID_JSON_JAR:?}:${ANDROID_HOME:?}/platforms/android-34/android.jar"
javac -encoding UTF-8 -cp "$cp" -d "$tmp" "$here/TextPerformance.java"
java -Xmx192m -cp "$cp" com.cos.common.TextPerformance "${RUNS:-7}"
