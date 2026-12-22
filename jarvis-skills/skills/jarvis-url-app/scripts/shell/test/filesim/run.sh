#!/bin/bash
# 가짜 '내 파일' 앱에서 CoachService.fileCleanup 을 실제 코드 그대로 돌려 본다 (폰·에뮬레이터 없이).
# 쓰는 법: bash run.sh <상황> <파일 수> <지울 수> [log]     예) bash run.sh mid 60 10 log
# 상황(붙여 쓸 수 있음): mid 길게 누른 메뉴가 0.75초 늦게 뜸(찰스님 폰, 1.32 기록) · every1/2/3/5 누를 때마다 메뉴 · nolate 메뉴 없음 · backends 메뉴를 닫으면 고른 것도 풀림
#   menuonly 길게 누르면 메뉴만 · finger 손가락 길게도 됨 · full 'N개 선택됨' · nocount 개수 글 없음 · extra 허락 안 한 파일이 같이 골라짐(지우면 안 됨)
# 준비물: URL_APP_TC(android.jar 이 있는 도구 폴더), JSON_JAR(json-20240303.jar)
set -e
here=$(cd "$(dirname "$0")" && pwd); shell=$here/../..; TC=${URL_APP_TC:-$(ls -d ~/.jarvis-url-app/toolchain/bt* | tail -1)}; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir -p $W/app $W/st $W/m $W/data
J="javac -nowarn -encoding UTF-8"
$J -cp "$JSON_JAR:$TC/android.jar:$TC/core-lambda-stubs.jar" -d $W/app $shell/*.java 2>&1 | grep -v "^Note:\|Picked up" || true
$J -cp "$TC/android.jar" -d $W/st $(find $here/android $here/sim/FilesApp.java -name '*.java') 2>&1 | grep -v "^Note:\|Picked up" || true
$J -cp "$W/st:$W/app:$TC/android.jar" -d $W/m $here/sim/Main.java 2>/dev/null || true
java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dsimdir=$W/data -cp "$W/st:$W/m:$JSON_JAR:$W/app:$TC/android.jar" sim.Main "$@" 2>&1 | grep -v "Picked up\|^WARNING"
