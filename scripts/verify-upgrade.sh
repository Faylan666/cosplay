#!/usr/bin/env bash
# Compare both Android packages with the actual published 8.2 / 7.2 APKs.
set -euo pipefail
if [[ $# -lt 1 || $# -gt 2 ]]; then
    echo "用法: bash scripts/verify-upgrade.sh 旧版目录 [新版目录]" >&2
    exit 2
fi
if [[ -n "${ANDROID_HOME:-}" ]]; then
    export PATH="$ANDROID_HOME/build-tools/34.0.0:$PATH"
fi
old=$1
new=${2:-.}
cert=f9ac39fd70c853f4775dd853c634c5772124eb598b05ee95c450e9d916da2ea6
check() {
    local file=$1 package=$2 version=$3 code=$4 badging signers report scheme
    badging=$(aapt dump badging "$file" | sed -n '1p')
    [[ "$badging" == "package: name='$package' versionCode='$code' versionName='$version'"* ]] ||
        { echo "$file 包名或版本不符" >&2; return 1; }
    zipalign -c 4 "$file"
    report=$(apksigner verify --min-sdk-version 23 --verbose --print-certs "$file")
    signers=$(sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p' <<<"$report")
    [[ "$signers" == "$cert" ]] ||
        { echo "$file 证书与线上版本不一致，禁止发布" >&2; return 1; }
    for scheme in v1 v2 v3; do
        grep -q "^Verified using $scheme scheme .*: true$" <<<"$report" ||
            { echo "$file 缺少 $scheme 签名" >&2; return 1; }
    done
    echo "$file $package $version ($code) 签名通过"
}
(
    cd "$old"
    sha256sum -c <<'SUMS'
51697d4dc1cb959f9bfba20fc554fdfe990a8da0b9ac21b9c7340943abf5ae61  cos.apk
e45176756b0f15fda8db22e91ea69b0c26fb38c88bd32975a00c533ce9a5f7c9  coss.apk
SUMS
)
check "$old/cos.apk" com.cos.chat 8.2 70
check "$old/coss.apk" com.coss.group 7.2 68
check "$new/cos.apk" com.cos.chat 8.3 72
check "$new/coss.apk" com.coss.group 7.3 70
sha256sum "$new/cos.apk" "$new/coss.apk"
