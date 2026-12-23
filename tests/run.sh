#!/usr/bin/env bash
# Run after building both apps. Uses local dependencies, never contacts a model provider.
set -euo pipefail
cd "$(dirname "$0")/.."
mode=${1:-all}
case "$mode" in
    jvm|ui|all) ;;
    *) echo 'Usage: bash tests/run.sh [jvm|ui|all]' >&2; exit 2 ;;
esac
classes="$PWD/cos/build/classes:$PWD/coss/build/classes"
for app in cos coss; do
    if [[ ! -d "$app/build/classes" ]]; then
        echo "Build first with bash build.sh $app" >&2
        exit 1
    fi
done
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
test_classes() {
    for source in "$@"; do
        local package
        package=$(sed -n 's/^package \(.*\);/\1./p' "$source")
        echo "$package$(basename "$source" .java)"
    done
}
if [[ "$mode" != ui ]]; then
    sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
    android=${ANDROID_JAR:-$sdk/platforms/android-34/android.jar}
    cp="${ANDROID_JSON_JAR:?Set ANDROID_JSON_JAR to the android-json jar}:$android:$classes"
    mkdir "$work/jvm"
    javac -encoding UTF-8 -cp "$cp" -d "$work/jvm" tests/*.java
    for test in $(test_classes tests/*Test.java tests/PromptBudgetStress.java); do
        echo "$test"
        java -Xmx192m -cp "$work/jvm:$cp" "$test"
    done
fi
if [[ "$mode" != jvm ]]; then
    deps=${ROBOLECTRIC_DIR:?Set ROBOLECTRIC_DIR to the Robolectric and JUnit jar directory}
    cp="$work/ui:$classes:$deps/sdk/android-all-instrumented-14-robolectric-10818077-i7.jar:$deps/*"
    mkdir "$work/ui"
    javac -encoding UTF-8 -proc:none -cp "$cp" -d "$work/ui" tests/ui/*.java
    mapfile -t tests < <(test_classes tests/ui/*Test.java)
    java -Xmx1900m -Dcos.stress="${COS_STRESS:-false}" -cp "$cp" -Drobolectric.offline=true -Drobolectric.dependency.dir="$deps/sdk" \
        org.junit.runner.JUnitCore "${tests[@]}"
fi
