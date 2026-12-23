#!/bin/bash
# 가짜 '내 파일' 앱에서 CoachService.fileCleanup 을 실제 코드 그대로 돌려 본다 (폰·에뮬레이터 없이).
# 쓰는 법: bash run.sh <상황> <파일 수> <지울 수> [log]     예) bash run.sh mid 60 10 log
# 상황(붙여 쓸 수 있음): mid 길게 누른 메뉴가 0.75초 늦게 뜸(찰스님 폰, 1.32 기록) · every1/2/3/5 누를 때마다 메뉴 · nolate 메뉴 없음 · backends 메뉴를 닫으면 고른 것도 풀림
#   menuonly 길게 누르면 메뉴만 · finger 손가락 길게도 됨 · full 'N개 선택됨' · nocount 개수 글 없음 · extra 허락 안 한 파일이 같이 골라짐(지우면 안 됨)
#   kinds '중복된 apk파일 삭제'인데 PDF·동영상 복사본이 섞여 있음(1.33 기록 — 그대로 두어야 함)
# 식당 예약: bash run.sh book <상황> "<시킬 말>" ["이어서 할 말"…]   예) bash run.sh book slow-mapo "내일 1시에 4명으로 문정역 송도갈비 예약" "문정역에 있어"
#   상황(붙여 쓸 수 있음): plain · slow 가게가 4초 뒤 열림 · dead 눌러도 안 열림 · direct 이름으로 검색하면 바로 가게 · half 반쪽 창 · miss 첫 검색에 그 지점 없음 · none 아예 없음 · book 예약 단추 있음 · sep 이름·업종 따로 · mapo 캐치테이블 없음 · nav 네이버 앱도
# 준비물: URL_APP_TC(android.jar 이 있는 도구 폴더), JSON_JAR(json-20240303.jar)
set -e
here=$(cd "$(dirname "$0")" && pwd); shell=$here/../..; TC=${URL_APP_TC:-$(ls -d ~/.jarvis-url-app/toolchain/bt* | tail -1)}; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir -p $W/app $W/st $W/m $W/data
J="javac -nowarn -encoding UTF-8"
$J -cp "$JSON_JAR:$TC/android.jar:$TC/core-lambda-stubs.jar" -d $W/app $shell/*.java 2>&1 | grep -v "^Note:\|Picked up" || true
$J -cp "$TC/android.jar" -d $W/st $(find $here/android $here/sim/Phone.java $here/sim/FilesApp.java $here/sim/MapApp.java $here/sim/CatchApp.java -name '*.java') 2>&1 | grep -v "^Note:\|Picked up" || true
$J -cp "$W/st:$W/app:$TC/android.jar" -d $W/m $here/sim/Main.java $here/sim/BookMain.java 2>/dev/null || true
main=sim.Main; if [ "$1" = book ]; then main=sim.BookMain; shift; $J -cp "$W/app" -d $W/app $shell/test/CoachScreens.java 2>&1 | grep -v "^Note:\|Picked up" || true; fi
export LC_ALL=C.UTF-8 TZ=Asia/Seoul
java ${LOG:+-Dlog=1} -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dsimdir=$W/data -cp "$W/st:$W/m:$JSON_JAR:$W/app:$TC/android.jar" $main "$@" 2>&1 | grep -v "Picked up\|^WARNING"
