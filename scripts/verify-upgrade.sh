#!/usr/bin/env bash
# Compare both Android packages with the actual published 8.0 / 7.0 APKs.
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
2862386bfa2e9d9b87a69e7458912e351dfaf7e43c9774d28880fb75d30a12f3  cos.apk
c00833f23e90c5f12e222ba97af1e5d6f6298cebf5a6a6eae3e961d318d17710  coss.apk
SUMS
)
check "$old/cos.apk" com.cos.chat 8.0 66
check "$old/coss.apk" com.coss.group 7.0 64
check "$new/cos.apk" com.cos.chat 8.1 68
check "$new/coss.apk" com.coss.group 7.1 66
sha256sum "$new/cos.apk" "$new/coss.apk"
