#!/usr/bin/env bash
set -euo pipefail
# Path to the existing common v2 contract source directory (not credentials).
contract=${1:?pass common v2 source directory}
base=$(cd "$(dirname "$0")/.." && pwd -P)
t=$(mktemp -d); trap 'rm -rf "$t"' EXIT; chmod 700 "$t"; mkdir "$t/classes"
if command -v javac >/dev/null; then compiler=(javac); else compiler=(java --module jdk.compiler/com.sun.tools.javac.Main); fi
# Android app copies may add @TargetApi; a compile-only annotation stub is sufficient for host Java.
mkdir -p "$t/android/annotation"
printf 'package android.annotation; public @interface TargetApi { int value(); }\n' > "$t/android/annotation/TargetApi.java"
"${compiler[@]}" -d "$t/classes" "$t/android/annotation/TargetApi.java" "$contract/ReleaseContract.java" "$contract/DeviceGrantProvider.java" "$base/src/ru/gosha/update/AuthorizedFeed.java" "$base/src/ru/gosha/update/NoticePolicy.java" "$base/tests/NoticePolicyTest.java" "$base/tests/NoticeMetadataGuardTest.java"
# Disposable synthetic TLS key only, not a production signer. This password is deliberately public fixture data.
keytool -genkeypair -alias fixture -keyalg RSA -keysize 2048 -dname CN=localhost -ext SAN=dns:localhost -validity 1 -storetype PKCS12 -keystore "$t/rsa.p12" -storepass fixture-only-123 -keypass fixture-only-123 >/dev/null 2>&1
java -cp "$t/classes" ru.gosha.update.NoticePolicyTest
java -cp "$t/classes" ru.gosha.update.NoticeMetadataGuardTest "$t"
