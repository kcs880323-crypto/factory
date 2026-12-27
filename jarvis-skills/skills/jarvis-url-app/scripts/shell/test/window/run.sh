#!/bin/bash
# 1.56 자비스에게 묻기 창 시험 (Robolectric, 안드로이드 14 실행 환경). 폰 없이 창의 순서를 본다.
#   LIB = robolectric 4.14.1 + junit 4.13.2 의 jar 폴더, SDK_DIR = android-all-instrumented-14·15 jar 폴더
#   CLASSES = 앱 코드(*.java)를 컴파일한 폴더, ANDROID_JAR = android.jar, AAPT2 = aapt2
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
OUT=$(mktemp -d)
CP=$(ls "$LIB"/*.jar | tr '\n' ':')
javac -nowarn -encoding UTF-8 -cp "$CLASSES:$CP$ANDROID_JAR" -d "$OUT" "$HERE/WindowTest.java"
mkdir -p "$OUT/com/android/tools"
"$AAPT2" link --manifest "$HERE/AndroidManifest.xml" -I "$ANDROID_JAR" -o "$OUT/res.apk"
printf 'android_merged_manifest=%s\nandroid_resource_apk=%s\n' "$HERE/AndroidManifest.xml" "$OUT/res.apk" > "$OUT/com/android/tools/test_config.properties"
cd "$HERE"
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Drobolectric.offline=true -Drobolectric.dependency.dir="$SDK_DIR" \
  --add-opens=java.base/java.lang=ALL-UNNAMED --add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.io=ALL-UNNAMED --add-opens=java.base/java.net=ALL-UNNAMED \
  -cp "$OUT:$CLASSES:$CP$ANDROID_JAR" org.junit.runner.JUnitCore app.jarvis.urlapp.WindowTest
