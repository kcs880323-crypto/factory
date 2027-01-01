#!/bin/bash
# 가짜 '내 파일' 앱에서 CoachService.fileCleanup 을 실제 코드 그대로 돌려 본다 (폰·에뮬레이터 없이).
# 쓰는 법: bash run.sh <상황> <파일 수> <지울 수> [log]     예) bash run.sh mid 60 10 log
# 상황(붙여 쓸 수 있음): mid 길게 누른 메뉴가 0.75초 늦게 뜸(찰스님 폰, 1.32 기록) · every1/2/3/5 누를 때마다 메뉴 · nolate 메뉴 없음 · backends 메뉴를 닫으면 고른 것도 풀림
#   menuonly 길게 누르면 메뉴만 · finger 손가락 길게도 됨 · full 'N개 선택됨' · nocount 개수 글 없음 · extra 허락 안 한 파일이 같이 골라짐(지우면 안 됨)
#   kinds '중복된 apk파일 삭제'인데 PDF·동영상 복사본이 섞여 있음(1.33 기록 — 그대로 두어야 함)
#   head 큰 제목 줄이 접히고 펴지는 폴더(1.40, 기록 17:18 — 1.39 는 여기서 파일을 건너뛰고 0개를 고른다) · upper 지울 것이 위쪽에 · frozen 위로는 안 넘어감 → 폴더를 다시 연다
# 식당 예약: bash run.sh book <상황> "<시킬 말>" ["이어서 할 말"…]   예) bash run.sh book slow-mapo "내일 1시에 4명으로 문정역 송도갈비 예약" "문정역에 있어"
#   상황(붙여 쓸 수 있음): plain · slow 가게가 4초 뒤 열림 · dead 눌러도 안 열림 · direct 이름으로 검색하면 바로 가게 · half 반쪽 창 · miss 첫 검색에 그 지점 없음 · none 아예 없음 · book 예약 단추 있음 · sep 이름·업종 따로 · mapo 캐치테이블 없음 · nav 네이버 앱도
#   ct 를 붙이면 실제 신청서까지 흉내 낸 캐치테이블(예: "ct yes sure"): yes 카드 승인 · agree/sure/ask/pay 신청서 모양 · full 그 시간 자리 없음 · late/lag/dim/nolink/nochk/nostate · mute/race/race2/race3/shy/lostdtpk 1.36 영상의 확인 창 · '+'로 시작하는 말은 새로 시킨 두 번째 예약(기억한 것으로)
#   row 화면보다 긴 인원·시간 줄(화면 끝에서 밀면 뒤로 가기, 1.43) · frozen 줄이 손가락으로 안 넘어감 · slip 옆 인원이 눌림
#   추천해서 예약(1.44, 말에 가게 이름이 없을 때): row 와 함께 noslot 그 시간 자리 없음 · nodate 목록에 시간이 안 나옴 · liar 목록엔 있다는데 들어가면 없음 · empty 결과 없음 · applywin 시간을 고르면 '예약 신청' 창이 먼저
#   네이버 예약 창(1.44, mapo-book-yes- 뒤에): bkok · bkstale 옛 화면이 읽힘 · bkveil '안 보임' 표시 · bknever 끝내 안 읽힘(사진을 보는 가짜 PC, -offby 다른 시간을 고르려 함) · -onestep 시간 다음이 바로 마지막 단추
#     1.47: bkinner·bkwrap 감싼 칸만 '안 보임' · bkblink 읽혔다 안 읽혔다 함 · 뒤에 -tab 가게의 '예약' 탭이 먼저 나옴 + upfront 선결제뿐 · both 선결제와 아닌 것 · few 2~4인만 · offday 그 날은 이용불가 · stuck 상품이 안 열림 · lots 고를 것이 여럿
#     (book 에 bk 를 안 붙이면 예약 단추가 아무 반응이 없는 네이버라 30초를 쓴다. 캐치테이블만 볼 때는 "ct-yes-…")
#   카톡 보내기(1.49, GoalMain): kt-yes 승인 · kt-no 취소 + other 다른 방이 열린 채 · alert 재난문자가 6초 덮음 · stay 안 닫힘 · lost '나와의 채팅'이 없음 · prof 친구를 누르면 프로필 · nosend 전송이 안 먹음 · late 화면이 늦음 · private PC AI 가 답 못 함 · safe PC 가 바깥 AI 를 안 씀. mail-clip PC 답이 잘림. 1.50: chatonly 내 프로필의 단추가 '채팅' · banner 첫 줄이 광고 · nude 접근성 누르기가 안 먹음 · noroom 검색에도 없음 · help 찰스님이 방을 여심 · pane 오른쪽에 남의 방
#   1.52: news 친구 탭이 '친구 | 소식' · newson '소식'이 열린 채 시작 · veil 방을 감싼 칸이 '안 보임' · halt 16초 뒤 찰스님이 멈추심
#   1.53: mail-taught 예약 이야기 뒤 '편지 보기 자동'을 가르침 · mail-taughtig '팔로우 자동'을 배운 적 있음 · (ct 에) promo 예약하기 때 / promo2 가게를 누를 때 광고 화면으로 빠짐
#   1.54: mail-taughtigway 가짜 인스타그램에서 팔로워 목록까지 가는 길을 배운 뒤 (수가 바뀌어 있음) · gone 그 계정이 목록에 없음
#   1.55: read 긴 리뷰를 끝까지 읽기 (-full 단추 뒤 · -long 열 번에서 답함 · -dense 한 화면에 다섯 · -head 조금만 바뀜 · -lazy·-lazylater 늦게 옴 · -moving 움직이는 광고 · -tick 바뀌는 글 · -bin 손짓만 · -note 답에 '어려워요' · -old·-broken PC가 못 읽음), '#' = 맨 위로 올려 두심
#   1.56: 자비스에게 묻기는 ui/sim/UiMain.jarvis (얼굴 한 번·두 번 누르기, 새 단추, 금융 앱) 와 ../window/run.sh (창)
#   1.57: read-epic 900자 리뷰의 맨 뒤에 불만 · read-goods 리뷰 수(35)를 누르고 '$' 로 다음 상품(35 = 찜 수) · read-lack 못 찾았다는 답 (-mark·-markyes 서버가 found 로 알려 줌)
#   1.58: 떠 있는 답 창·위치·꾹 눌러 업데이트는 창 시험(../window)에서 본다
#   1.59: kia-yes · kia-no "*com.kia.oneapp.kr*Kia App*기아 앱에서 '가상공원' … 내 차로 전송해 줘" 말풍선이 부탁한 일 (kia-no 는 확인 카드에서 취소)
#   1.64: sw 스위치 상태(checked)를 보고 판단하는 PC "다크 모드 켜 줘" (-aim 손으로 가리키며 말씀하심 · -aimother 가리키신 앱이 아닌 화면)
#   길안내(1.48, GoalMain): nofrom 출발지가 비어 있음 · nostart 단추가 없음 · oddstart 단추 이름이 다름 · deafmap 접근성 누르기가 안 먹음 · perm 위치 권한 창 · nomap 카카오맵 없음 · many PC 가 후보를 줌 · off PC 꺼짐
#     BookMain 에서 '=말' 은 앱에서처럼 말의 갈래부터 (예약 뒤 '=거기로 길안내해줘')
#   wing 펼친 폰처럼 가운데 좁은 창(1.45, 창 밖 단추도 읽히지만 안 눌림): 붙여 쓰기 flat 줄이 미는 칸이라고 안 나옴 · memo 시간표가 새로 읽어야 나옴 · unlisted 사진으로만 보임
#   behind 실제 신청서 모양(이름 없는 체크 칸 위에 뒤 화면의 링크가 겹쳐 읽히고, 빠진 칸이 있으면 말없이 화면만 올라감) · nobox 칸이 글로 안 읽힘 · unsaid '[필수]' 글이 없음 · skip/skip2 체크 누르기가 사라짐
#   1.39 poster@shop|sheet|form 글이 안 읽히는 그림 광고가 덮음 · seeing 사진을 보는 PC 를 켬 (press 를 붙이면 광고의 X 를 '예약하기'라고 답함 → 확인 카드가 떠야 함)
# 예약 취소 (1.36, PC 꺼짐): bash run.sh undo <상황> "취소해줘" ["이어서 할 말"…]   예) bash run.sh undo log-cover "취소해줘"
#   상황: log 코치로 한 예약 · old 어제 것 · app 직접 하신 예약 · gone 기록만 있음 · two/same/both 예약이 둘 · start/detail/ct 그 화면을 보고 있음 · no 카드에 '하지 않기' · nav 네이버 (자세한 것은 sim/UndoMain.java 와 CatchMine·NaverMine 위쪽)
#   1.44: slide 사유 창이 올라오는 중 · dot 그려진 동그라미만 눌림
#   앱의 모양: on cover stuck nolist dead far split fee loss fail logout ring noring stale late nodock · nfee nlogin nempty nwhy nfail
# 아무 일이나: bash run.sh goal <상황> "말" "!말" "@1" …   (! 홈으로 간 뒤 시킴 · @N 사용자가 화면의 N번째 것을 누름 · 가짜 PC 는 한 번 묻는 데 4초)  상황: plain · renamed 메뉴 이름이 바뀜 · video · deaf 손가락이 안 먹음 · dark · off PC 꺼짐
#   1.36: multi 한 답에 여러 동작 · pc26 답마다 2.6초 · blank/blank2/okfalse 모델이 답을 못 함 · noime · slowopen · 처음 보는 날씨 앱의 안 먹는 단추 xslow/xleft/xouter/xbar/xhand/xcover/xlate/xtiny(-banner) (자세한 것은 sim/GoalMain.java 위쪽)
#   1.38 그림으로만 된 지도 앱: bash run.sh goal "pix-pc26" "그림지도에서 리뷰 보여 줘"   pix 뒤에 two icon move dead live keys secure black phone red(-pay·-del) · noname · byid 칸 번호도 옴 · wrong 자리 값이 틀림 · blindpc · noeyes 설정에서 끔
#   1.44 편지함이 든 포털 앱: mail · mailstale 넘어가도 옛 화면 글 · maildead 끝까지 옛 화면 글   예) goal mailstale "편지함 들어가서 최근 편지 요약해줘"
# 말풍선·중요 카톡 카드·제안: bash run.sh ui   (화면 부품까지 흉내 — 일하는 중에 온 카톡, 잠금 화면, 닫으면 뜸하게)
# 준비물: URL_APP_TC(android.jar 이 있는 도구 폴더), JSON_JAR(json-20240303.jar)
set -e
here=$(cd "$(dirname "$0")" && pwd); shell=$here/../..; TC=${URL_APP_TC:-$(ls -d ~/.jarvis-url-app/toolchain/bt* | tail -1)}; W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
mkdir -p $W/app $W/st $W/m $W/data
export LC_ALL=C.UTF-8 TZ=Asia/Seoul
J="javac -nowarn -encoding UTF-8"
$J -cp "$JSON_JAR:$TC/android.jar:$TC/core-lambda-stubs.jar" -d $W/app $shell/*.java 2>&1 | grep -v "^Note:\|Picked up" || true
if [ "$1" = ui ]; then
  $J -cp "$JSON_JAR:$W/app:$TC/android.jar" -d $W/st $(find $here/ui $here/android $here/sim/Phone.java $here/sim/FilesApp.java -name '*.java' | grep -v "$here/android/os/Handler.java\|$here/android/os/Bundle.java") 2>&1 | grep -v "^Note:\|Picked up" || true
  java -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dsimdir=$W/data -cp "$W/st:$JSON_JAR:$W/app:$TC/android.jar" sim.UiMain 2>&1 | grep -v "Picked up\|^WARNING"
  exit ${PIPESTATUS[0]}
fi
$J -cp "$TC/android.jar" -d $W/st $(find $here/android $here/sim/Phone.java $here/sim/FilesApp.java $here/sim/MapApp.java $here/sim/CatchApp.java $here/sim/CatchMine.java $here/sim/NaverMine.java $here/sim/AppsApp.java -name '*.java') 2>&1 | grep -v "^Note:\|Picked up" || true
$J -cp "$W/st:$W/app:$JSON_JAR:$TC/android.jar" -d $W/m $here/sim/Main.java $here/sim/BookMain.java $here/sim/GoalMain.java $here/sim/UndoMain.java 2>/dev/null || true
main=sim.Main; if [ "$1" = goal ]; then main=sim.GoalMain; shift; elif [ "$1" = undo ]; then main=sim.UndoMain; shift; elif [ "$1" = book ]; then main=sim.BookMain; shift; $J -cp "$W/app" -d $W/app $shell/test/CoachScreens.java 2>&1 | grep -v "^Note:\|Picked up" || true; fi
java ${LOG:+-Dlog=1} -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dsimdir=$W/data -cp "$W/st:$W/m:$JSON_JAR:$W/app:$TC/android.jar" $main "$@" 2>&1 | grep -v "Picked up\|^WARNING"
