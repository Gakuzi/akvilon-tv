#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
long=0
case "${1:-}" in "") ;; --long) long=1 ;; *) echo 'Usage: test-preview.sh [--long]' >&2; exit 2 ;; esac
: "${ZXING_JAR:?Укажите путь к ZXing Core 3.5.3 для синтетического теста QR}"
test -f "$ZXING_JAR"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/classes"
src=app/src/main/java/ru/gosha/akvilontv
sources=("$src/CameraCatalog.java" "$src/CleverProfile.java" "$src/DirectCameraClient.java" "$src/SpsDimensions.java" "$src/StreamPresentation.java" tests/java/ru/gosha/akvilontv/*.java tests/Manual076SyntheticTest.java)
if [[ -n "${ECJ_JAR:-}" ]]; then
 java -jar "$ECJ_JAR" -17 -proc:none -cp "$ZXING_JAR" -d "$tmp/classes" "${sources[@]}"
else
 javac --release 17 -cp "$ZXING_JAR" -d "$tmp/classes" "${sources[@]}"
fi
cp="$tmp/classes:$ZXING_JAR"
node tests/state.test.js
for test in CleverProfileTest CryptoPairTest RecoveryGateTest StreamPresentationTest OfflinePreviewTest; do
 java -cp "$cp" "ru.gosha.akvilontv.$test"
done
make_fixture(){ ffmpeg -v error -f lavfi -i testsrc2=size=160x96:rate=5 -frames:v "$1" -c:v libx264 -preset ultrafast -tune zerolatency -x264-params keyint=5:min-keyint=5:scenecut=0:repeat-headers=1:aud=1 -f h264 "$2"; }
check_frames(){ n="$(ffprobe -v error -select_streams v:0 -count_frames -show_entries stream=nb_read_frames -of csv=p=0 "$1")"; test "$n" = "$2"; echo "DECODED_FRAMES_PASS $n"; }
make_fixture 10 "$tmp/fixture10.h264"
java -cp "$cp" ru.gosha.akvilontv.SpsDimensionsTest "$tmp/fixture10.h264"
java -cp "$cp" ru.gosha.akvilontv.DirectCameraClientSyntheticTest "$tmp/fixture10.h264" "$tmp/assembled10.h264"
check_frames "$tmp/assembled10.h264" 10
if ((long)); then
 make_fixture 325 "$tmp/fixture325.h264"
 java -cp "$cp" ru.gosha.akvilontv.Manual076SyntheticTest "$tmp/fixture325.h264" "$tmp/assembled325.h264"
 check_frames "$tmp/assembled325.h264" 325
else java -cp "$cp" ru.gosha.akvilontv.Manual076SyntheticTest; fi
