#!/usr/bin/env bash
# Run once with JDK 21, Maven, curl and unzip. No provider credentials required.
set -euo pipefail
deps=$(realpath -m "${ROBOLECTRIC_DIR:?Choose a local dependency directory}")
mkdir -p "$deps/sdk"
mvn -B -f "$(dirname "$0")/pom.xml" org.apache.maven.plugins:maven-dependency-plugin:3.8.1:copy-dependencies \
    -DoutputDirectory="$deps"
for aar in "$deps"/*.aar; do
    unzip -p "$aar" classes.jar >"${aar%.aar}.jar"
done
for version in 6.0.1_r3-robolectric-r1 14-robolectric-10818077 15-robolectric-12650502; do
    name="android-all-instrumented-$version-i7.jar"
    if [[ ! -s "$deps/sdk/$name" ]]; then
        curl -fsSL --retry 3 "${MAVEN_CENTRAL:-https://repo.maven.apache.org/maven2}/org/robolectric/android-all-instrumented/$version-i7/$name" \
            -o "$deps/sdk/$name.part"
        mv "$deps/sdk/$name.part" "$deps/sdk/$name"
    fi
done
