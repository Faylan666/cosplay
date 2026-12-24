#!/usr/bin/env bash
# Compare both Android packages with the actual published 7.7 / 6.7 APKs.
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
    local file=$1 package=$2 version=$3 code=$4 badging signers
    badging=$(aapt dump badging "$file" | sed -n '1p')
    [[ "$badging" == "package: name='$package' versionCode='$code' versionName='$version'"* ]] ||
        { echo "$file 包名或版本不符" >&2; return 1; }
    signers=$(apksigner verify --min-sdk-version 23 --print-certs "$file" |
        sed -n 's/^Signer #[0-9]* certificate SHA-256 digest: //p')
    [[ "$signers" == "$cert" ]] ||
        { echo "$file 证书与线上版本不一致，禁止发布" >&2; return 1; }
    echo "$file $package $version ($code) 签名通过"
}
(
    cd "$old"
    sha256sum -c <<'SUMS'
7abe98b4a9c89e456a65b9bbf3bae95b4682d97ff75f1170530fa8a5970640cc  cos.apk
74a66b405c5e4e932470dd3d0cfd64fd9d14db1a8b9a9297c00b0d9c038444f5  coss.apk
SUMS
)
check "$old/cos.apk" com.cos.chat 7.7 62
check "$old/coss.apk" com.coss.group 6.7 60
check "$new/cos.apk" com.cos.chat 7.9 64
check "$new/coss.apk" com.coss.group 6.9 62
sha256sum "$new/cos.apk" "$new/coss.apk"
