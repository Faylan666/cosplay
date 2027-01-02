#!/usr/bin/env bash
# Run the same driver against two already compiled sets of application classes.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
repo=${1:-"$here/../.."}
deps=${ROBOLECTRIC_DIR:?Run tests/dependencies.sh first}
work=$(mktemp -d)
trap 'rm -r "$work"' EXIT
cp="$work:$repo/cos/build/classes:$repo/coss/build/classes:$deps/sdk/android-all-instrumented-14-robolectric-10818077-i7.jar:$deps/*"
javac -proc:none -encoding UTF-8 -cp "$cp" -d "$work" "$here"/Performance.java
java -Xmx1536m -Dcos.bench.rows="${ROWS:-100000}" -Dcos.bench.runs="${RUNS:-5}" \
    -Dcos.bench.frequent="${FREQUENT:-false}" -Dcos.bench.parts="${PARTS:-all}" -Drobolectric.offline=true -Drobolectric.dependency.dir="$deps/sdk" \
    -cp "$cp" org.junit.runner.JUnitCore com.cos.common.Performance
