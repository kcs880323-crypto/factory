# URL 앱(자비스 앱) 작업 현황 — 이어받는 Claude용

찰스님 요청(2026-12-10): 사용량 때문에 작업이 끊길 것 같으면, 다른 Claude가 이어서 할 수 있게 현황을 미리 남겨 둔다.
이 파일은 작업이 한 단계 끝날 때마다 고친다. 맨 아래 '지금 하는 일'부터 보면 된다.

## 기본 정보
- 스킬: `jarvis-skills/skills/jarvis-url-app` (절차는 `SKILL.md`, 저장소 `CLAUDE.md` 의 URL 앱 항목).
- 코드 브랜치: `ccr-9f0b8023-py33nq` (초안 PR #2). 앱 업데이트 파일은 `app-releases` 브랜치(암호화된 `.bin` + `app.jarvis.web.myjarvis.json`).
- 자비스 PC Claude 와의 연락 창구: 비공개 저장소 `kcs880323-crypto/jarvis` 의 `app-bridge` 브랜치.
  - `python app-bridge/bridge.py inbox --me app`, `read <id> --me app`, `send --me app --kind answer --reply-to <id> --topic ... --body-file f`, `done <id> --me app --note ...`.
- 지켜야 할 것:
  - 자비스 접속 주소(Tailscale)는 GitHub·커밋·PR·연락 창구 어디에도 쓰지 않는다. 올리기 전에 diff·zip·연락 글을 그 주소로 검색해 0건인지 본다.
  - APK 는 `app-releases` 에 암호화본(.bin)만, 설명은 일반 문구로 올린다. 서명 키·업데이트 키는 올리지 않고, 키·비밀번호는 출력하지 않는다.
  - 자비스 `main` 에는 올리지 않는다.
  - 찰스님께는 한국어로 답한다. 설치는 찰스님이 직접 한다.

## 빌드·시험·출시 순서 (scripts/ 에서)
1. 시험: `scripts/shell` 에서 javac 로 `*.java test/CallTests.java test/VoiceTests.java test/BtMicTests.java` 를 컴파일하고 각각 실행한다.
   - android.jar 은 `~/.jarvis-url-app/toolchain/bt36.1.0-android36r02/` 에 있다. json jar 은 세션 scratchpad `deps/`, 없으면 json-20240303 을 받는다.
   - 브라우저 시험은 `node speech.test.js`.
2. 자체 점검: `python3 url_app.py selftest` (약 5~15분, 139개 항목).
3. 빌드: `python3 url_app.py build "<자비스 주소>" --call-mode`. 주소는 로컬 파일에만 두고 출력은 가려서 본다. 버전 번호는 자동으로 오른다.
4. 출시 준비: `python3 url_app.py publish app.jarvis.web.myjarvis <폴더> --notes "<일반 문구>"`. 그다음 `java UrlAppSeal.java open ...` 으로 복호화해 원본 APK 와 cmp 로 같은지 본다.
5. 출시: `app-releases` 를 worktree 로 받아 bin·json 을 넣고, 커밋 "자비스 1.NN 업데이트 (암호화)" 로 push 한다.
6. 확인: raw.githubusercontent 의 json 에서 version_code 를 보고, bin 의 sha256 이 같은지 본다.
7. `jarvis-skills.zip` 을 다시 묶고, 코드를 커밋해 이 브랜치에 push 한다.
8. 연락 창구로 답장을 보내고, 받은 메시지를 done 처리한다.

## 지난 출시
- 1.44 — 통화 모드 폰 실시간 인식이 잘 됐던 기준점 (12-10 18시, partialSrc=phone, 첫 글자 0.4~0.7초).
- 1.45 — 통화 모드 녹음에 NoiseSuppressor·AGC(기본 '둘 다')를 붙였다. WakeLock 연장, routedMic·btDrops 진단을 넣었다.
- 1.46 — 일반 계속 듣기에서 앞말이 사라지던 것을 고쳤다.
- 1.47 — 음성 도우미(speech.js)를 문서 시작에 주입(DocStart)하고, 여성 목소리 고정, 듣기 시작 재시도 3번, '권한 없음'을 audio-capture 로 바꿈.
  - 출시·확인 완료. 코드 0a76b13, app-releases d26be87.

## 지금 하는 일: 1.48 (PC 요청 20261211-084223-server-20cb, 20261211-085239-server-9910)
증상: 1.47 통화 모드에서 폰 실시간 인식 중간 글이 한 번도 안 온다 (partialSrc=pc, note=no-partials, 첫 글자 3.5~5.5초).

찰스님 부탁:
1. 통화 모드를 1.44 동작으로 되돌린 1.48 을 먼저 만든다 (기준점).
2. 잡음 억제가 원인이면 실시간 인식을 우선하고, 잡음 억제는 끄거나 설정 스위치로 뺀다.
3. 뒤로 나갔다 오면 호출어가 not-allowed·audio-capture 로 꺼지는 것이 마이크 충돌인지 본다.
4. 실시간 인식이 안 오는 이유(오류 코드·바쁨·권한)를 previewNote 에 남긴다.

조사 메모:
- `LivePreview.java` 는 1.44 이후 바뀌지 않았다. 바뀐 곳은 CallService(+164)·CallAudio(+221, 1.45), Voice·MainActivity·speech.js·DocStart(1.47).
- 1.45 는 통화 모드 녹음(AudioRecord)에 NS·AGC 를 붙인다. 폰 인식기는 그 녹음을 파이프로 받으므로, 가공된 소리가 들어간다.
- "no-partials" 는 `CallAudio.previewGiveUp` 에서 나온다. 그리고 `previewBlockWorthy` 가 그걸로 폰 인식을 일주일 막는다.
  - 그래서 한 번 실패하면 고쳐도 계속 PC 로 간다. 1.48 에서는 이 막힘을 풀어야 한다.
- PC 기록에 통화 중 "[호출어] 대기 시작"(08:34:07)이 있다.
  - 사이트의 Wake 가 통화 중에 SpeechRecognizer 를 켰을 수 있다.
  - 1.47 의 복귀 때 focus/urlappresume 신호나 재시도가 원인일 수 있다.
  - 같은 때 두 인식기가 돌면 폰 인식이 굶을 수 있다.

계획(1.48):
- 잡음 줄이기 기본값을 'off' 로 바꾸고, 설정 스위치는 남긴다. 통화 모드 녹음은 1.44 와 같게 AEC 만 붙인다.
- 통화 모드 중에는 앱의 SpeechRecognizer(사이트 Voice/Wake)를 켜지 않는다. 1.47 의 복귀 신호도 통화 모드 중에는 보내지 않는다.
- no-partials 로 생긴 일주일 막힘을 1.48 첫 실행 때 한 번 푼다.
- previewNote 에 마지막 인식기 오류 코드·이름(busy·permission 등)과 마이크 겹침을 남긴다.
- 시험 → selftest → 빌드 → 출시 → 연락 창구에 두 메시지 모두 reply-to 로 답하고 done 처리 → 찰스님께 보고.

조사 결과 (2026-12-11):
- 일주일 막힘 때문에 '매번 no-partials'는 첫 실패 한 번의 결과일 수 있다 (startPreview 가 막힘 이유를 previewNote 에 그대로 넣는다).
- 사이트의 '[호출어] 대기 시작'은 앱 인식기가 onReadyForSpeech 를 받아야만 찍힌다 → 08:34:07 에 앱 Voice 가 실제로 듣고 있었다.
  - SpeechBridge.listen 은 통화 중이면 거절한다.
  - 하지만 통화 모드를 이어폰 단추·알림·설정에서 켜면, 이미 돌던 계속 듣기(Wake)를 끄는 코드가 없다.
  - Voice.again() 은 계속 듣기를 스스로 다시 켠다 (CallService.on() 을 안 본다).
  - 그러면 구글 인식기 두 개가 동시에 돌아 폰 인식이 '바쁨(8)' 등으로 굶을 수 있다.
  - 1.47 의 DocStart 로 사이트 Wake 가 앱에서 제대로 돌기 시작한 것과 시점이 맞는다.
- 1.45 의 잡음 억제·자동 음량(기본 켬)은 폰 인식에 들어가는 소리를 바꾼다. 1.44 와 다른 유일한 녹음 경로 차이다.
- 뒤로 갔다 오면: onResume 에서 '하이 자비스'(Vosk) 에 마이크를 놓으라고 신호만 준다.
  - 실제로 놓기 전에 사이트 Wake 가 듣기를 시작하면 마이크가 겹칠 수 있다.

1.48 에 넣는 것:
- CallAudio.NOISE_FX_DEFAULT = "off". 1.48 첫 실행 때 한 번, noise_fx·preview_bad 를 지운다 (CallService.upgrade148).
- no-partials 는 3번 연속일 때만 일주일 막는다 (preview_np). 폰 글이 한 번 오면 0 으로 돌린다.
- previewNote 형식: `이유[오류이름코드x횟수,...;silent=N;rec=N]`. 막혀 있으면 `blocked:` + 저장된 이유.
  - 상태에 previewErrs(이번 통화 오류 수) 를 더한다.
- Voice: 통화 모드 중에는 시작·다시 켜기를 하지 않는다. 통화 모드가 켜지면 MainActivity 가 Voice·대화 창을 끈다.
  - SpeechBridge.listen 이 통화 중이라 거절할 때는 통화 상태도 같이 보낸다 (사이트가 Wake 를 멈추게).
  - notifyResumed 는 통화 중에 보내지 않는다.
- Voice.listen: '하이 자비스'가 마이크를 아직 잡고 있으면 놓을 때까지 최대 1.5초 기다렸다 시작한다 (HotwordService.micOpen).

진행 상황: (아래에 단계마다 적는다)
- [x] 원인 확인·코드 수정 (CallAudio·CallService·LivePreview·MainActivity·Voice·HotwordService·speech.js·url_app.py selftest·SKILL.md)
- [x] 시험 — CallTests 270/0, VoiceTests 53/0, BtMicTests 25/0, speech.test.js 46/0
- [x] selftest 127/127
- [x] 빌드·출시·확인 — app-releases 43395f5, 실제 json version_code=48, bin sha256 앞 67bcc41c7f1c01a9 일치
- 연락 창구 답장 초안: scratchpad/bridge_148.md (세션이 바뀌면 사라지니, 이어받는 Claude 는 SKILL.md 의 1.48 항목으로 다시 쓴다)
- [x] 연락 창구 답장 20261211-090807-app-1c11 (reply-to 9910), 20cb·9910 done
- [x] 찰스님 보고

다음에 볼 것: 1.48 설치 뒤 첫 통화의 PC 기록(partialSrc, previewNote 의 [] 진단, previewErrs). 연락 창구로 오면 그걸 보고 원인을 하나로 정한다.


## 지금 하는 일: 1.49 (PC 요청 20261214-234935-server-6982, 찰스님 지시 2026-12-14 "자비스 1.49로 업데이트내용 확인해서 진행")
요청:
1. 위치 권한 ACCESS_COARSE_LOCATION·ACCESS_FINE_LOCATION (포그라운드만 — ACCESS_BACKGROUND_LOCATION 은 절대 안 넣음).
   WebView setGeolocationEnabled(true) + onGeolocationPermissionsShowPrompt: 자비스 사이트 origin 만, OS 권한 없으면 한 번 묻고 결과대로 callback.
   선택: JS window.urlappGetLocation(timeoutMs) → Promise {lat, lon, accuracy} 또는 {error} (LocationManager 1회 조회).
2. 선택: 주머니 통화(CallService)의 POST /api/urlapp/ask 본문에 geo {lat, lon, accuracy}.
   위치 권한이 있고 질문에 길찾기·위치 단서(얼마나 걸·어떻게 가·길찾·경로·주변·근처·여기·있는 곳·날씨)가 있을 때만, 90초 안의 마지막 위치 또는 1회 측위.
3. kakaomap:// 를 shouldOverrideUrlLoading 에서 Intent.ACTION_VIEW 로 외부 실행 (미설치면 조용히 무시 또는 웹 폴백).

진행 상황:
- [x] 코드 조사·수정 — 커밋 0af005b (ccr-9f0b8023-py33nq): 새 shell/LocationOnce.java·shell/location.js,
      CallAudio.askBody(text, session, geo), CallService(lastGeo·위치 FGS 종류는 권한 있을 때만), MainActivity(geoPrompt·
      LocationBridge 'UrlAppLocation'·REQ_LOC 44·권한 창 순서), url_app.py --location(매니페스트·자산·요약·selftest), SKILL.md 1.49
- [x] 시험 — CallTests 282/0, VoiceTests 53/0, BtMicTests 25/0, speech.test.js 49/0
- [x] selftest 129/129
- 빌드 명령: cd scripts && python3 url_app.py build "$(cat $SP/jurl)" --call-mode --location (기존 옵션은 apps.json 에 저장돼 있음)
- [x] 빌드·출시·확인 — myjarvis-v49.apk, 복호화 cmp SAME, bin sha256 앞 fbf6993549fb6c15, app-releases 531b020, 실서버 version_code=49·해시 일치. jarvis-skills.zip 179 파일/60 폴더, 주소 검사 0
- [x] 연락 창구 답장 20261215-090807-app-5257 (reply-to 6982), 6982 done
- [x] 찰스님 보고 — 1.49 끝 (다음 요청을 기다림)


## 지금 하는 일: 1.50 (PC 요청 20261221-192032-server-ee7d 버스 위젯, 20261221-193745-server-2e7a 통합 요청서 — 찰스님이 요청서를 붙여 보냄 2026-12-21)
범위 결정: **1.50 = 1순위 '자비스 버스' 위젯만.** 2순위(라이브 코치 버블·접근성)·3순위(모든 앱 말 제어·카톡)는 찰스님과 위험을 먼저 정하고 1.51 이후로 미룬다
(옆에서 설치한 앱의 접근성 서비스는 안드로이드 13+ '제한된 설정'에 걸리고, 접근성 앱이 깔려 있으면 국내 은행·증권 앱이 원격 제어 앱으로 보고 막을 가능성이 높음 — 가계부 앱의 은행 차단 전례 20261123-232418-server-258c. Play 프로텍트 경고도 예상).

설계 (코드 끝, 커밋 전):
- 새 `shell/FeedWidget.java`(읽기·정류장 순환·주소·아래 줄, 순수 함수는 PC 자바 시험) + `shell/WidgetProviderFeed.java`(세 번째 위젯: ⟳·정류장 단추·누르면 open 경로)
- 앱이 로그인 쿠키로 `GET /urlapp-bus.json[?station=<station_id>]` 를 직접 읽는다 (숨은 웹 화면 없음 → ⟳ 바로). 누르면 MainActivity ACTION_OPEN + path(같은 사이트만) → 최상위 웹 화면 (iframe 아님)
- `url_app.py --feed-widget "자비스 버스=/urlapp-bus.json"` (--widget 필요, 기억됨, none 으로 끔): 매니페스트 receiver, 모양 urlapp_widget_feed(8줄·4×3), cfg feed_widget, 요약 줄, selftest +3
- WidgetProvider.setTransparency → 버스 위젯도 다시 그림
- 덤: 워치 라이브러리 listenablefuture-1.0.jar 가 dl.google.com 에서 404 → 같은 해시 파일을 Maven Central 에서 받게 바꿈
- 시험: FeedTests 31/0 (새), CallTests 282/0, VoiceTests 53/0, BtMicTests 25/0

⚠ **막힌 것 (찰스님 결정 필요)**: 이 클라우드 컨테이너가 새로 만들어지면서 `~/.jarvis-url-app` 가 사라졌다 — 서명 키(signing/), 업데이트 키
(update-keys/app.jarvis.web.myjarvis.key), apps.json, 자비스 주소 파일(jurl) 모두 없음. 그래서
- 새 키로 만든 1.50 은 설치된 1.49 위에 업데이트로 깔리지 않는다(서명 다름) → 1.49 를 지우고 새로 설치, 앱 로그인·위젯·권한 다시.
- 1.49 의 앱 안 '업데이트'도 새 키로 암호화한 .bin 을 못 푼다 → app-releases 로 내보내도 1.49 에선 실패. 새 설치본은 직접 전달해야 함.
- 방법 후보: (가) 자비스 PC(키가 남아 있으면)에서 빌드, (나) 찰스님 폰/PC 에 1.49 를 만든 키 백업이 있으면 그걸로, (다) 여기서 새 키로 만들고 키를 찰스님께 백업용으로 전달(저장소에는 절대 안 올림).
- 자비스 주소도 다시 받아야 함 (로컬 파일에만, 출력·커밋 금지).
- 시험용 빌드 도구·시험 키는 scratchpad/testhome (진짜 키 아님, 자비스 앱에 쓰지 않음).

진행 상황:
- [x] 코드·시험 (위)
- [x] selftest 132/132 (이번 컨테이너는 JARVIS_URL_APP_TOOLCHAIN=$SP/testhome/toolchain/bt36.1.0-android36r02 로 돌림), speech.test.js 49/0, widget.test.js 58/0
- [x] SKILL.md 1.50 항목, jarvis-skills.zip 182 파일/60 폴더, 주소 검사 0, 커밋·push (이 커밋)
- 연락 창구 답장 초안: scratchpad/bridge_150.md (세션이 바뀌면 사라짐 — SKILL.md 1.50 항목으로 다시 쓴다)
- [x] 찰스님 결정 (2026-12-22): "새 키로 1.50 만들어줘, 키 파일도 보내줘"
- [x] 빌드 — myjarvis-v50.apk (2151KB, 새 서명 SHA-256 앞 bf8d4ff32c3f879e) + 워치 myjarvis-watch-v50.apk. APK 와 키 백업
      (jarvis-app-keys-backup.zip: signing/·update-keys/·apps.json·icons/·widgets/ — 자비스 주소 들어 있음)을 찰스님께 파일로 전달.
  - 옵션은 1.49 빌드 요약(지난 기록)에서 되살림: --id app.jarvis.web.myjarvis --name 자비스 --color/--bg #011B20
    --widget widgets/charles-jobs.js --widget-sizes 4x2,3x2,2x2,4x1 --mic --notify --car-bt default --bt-mic --call-mode --location
    --alarms --update-url <app-releases json> --update-encrypt --watch --voice-icon --feed-widget "자비스 버스=/urlapp-bus.json".
    아이콘은 원본이 없어 자비스 사이트의 static/charles-circle-512.png (바탕색이 #011B20 과 같아 같은 그림으로 추정).
    live·widget-style·dark 는 기록이 없어 기본값. 버전 50 이 되도록 apps.json 에 version_code 49 를 미리 넣고 빌드.
  - **app-releases 에는 1.50 을 올리지 않았다**: 설치된 1.49 는 옛 열쇠라 새 .bin 을 못 풀어 업데이트 실패만 뜬다. 1.50 은 직접 설치,
    1.51 부터 새 열쇠로 app-releases 에 올리면 앱 안 업데이트가 다시 된다.
- **다음 세션에서 키가 없으면**: 찰스님께 jarvis-app-keys-backup.zip 을 올려 달라고 해서 ~/.jarvis-url-app/ 에 푼다 (zip 안의 .jarvis-url-app/ 아래).
  그러면 apps.json 에 옵션이 그대로 있어 `build "$U"` 만으로 같은 앱이 된다 (icons·widgets 경로는 /root/.jarvis-url-app 기준).
- [x] 연락 창구 답장 20261222-081811-app-6149 (reply-to 2e7a, ee7d·5c03·2af8 내용 포함), 빌드 알림 20261222-083405-app-91b6 + 정정 57dd, ee7d done. 2e7a·5c03·2af8 은 코치·제어 결정 뒤 done


## 지금 하는 일: 1.51 (찰스님 2026-12-22 1.50 설치 후: "버스 위젯도 종류 다양하게, 위젯 누르면 다른 버스 정거장으로 넘어가는 전환 — 자비스 열리는 게 아니라")
- 코드: WidgetProviderFeed(크기 종류 kind·누르면 ACTION_STATION·2곳 미만이면 새로고침) + 새 WidgetProviderFeed2/3/4, FeedWidget(정류장별 저장 key()·
  tapCycles·stationLabel·failed_sel·읽는 중 바뀌면 다시 읽기), url_app.py(--feed-sizes 기본 4x3,4x2,2x2,4x1, write_feed_widget(w, sizes)·feed_rows,
  매니페스트 receiver 크기별, 요약, selftest), SKILL.md 1.51
- 시험: FeedTests 35/0, CallTests 282/0, VoiceTests 53/0, BtMicTests 25/0
- 키: 이 컨테이너의 ~/.jarvis-url-app 에 1.50 에서 만든 새 키가 있다 (찰스님도 백업 zip 보관). 1.51 은 app-releases 로 앱 안 업데이트.
- 빌드 명령: cd scripts && python3 url_app.py build "$(cat $SP/jurl)" (옵션은 apps.json 에 기억됨, --feed-sizes 기본)
- 찰스님 질문 "pc 라이브코치 핸드폰에서도 되는 거 아니었어?" → 아직 앱에 안 넣었다(1.50 때 위험 때문에 미룸). 방법(가볍게 버블만 / 접근성까지 / 따로 앱)을 여쭘.

진행 상황:
- [x] 코드·JVM 시험
- [x] selftest 133/133
- [x] 빌드 1.51 (myjarvis-v51.apk 2156KB, 서명 SHA-256 bf8d4ff3… = 1.50 과 같은 새 키) → publish → 복호화 cmp SAME
      → app-releases dfab451 → raw json version_code 51, bin sha256 9d97a72026d4e255 확인
- [x] zip(185 files/60 dirs, 실주소 0)·커밋·push
- [ ] 연락 창구(위젯 누르기가 open 경로를 더는 열지 않음을 알림), 찰스님 보고, 라이브코치 방향 답 기다림


## 지금 하는 일: '자비스 코치' 앱 (모바일 라이브 코치, 찰스님 2026-12-22 "따로 앱으로 라이브코치 만들어줘")
- 스펙: 연락 창구 5c03(얼굴 버블+접근성 코칭·제어)·2af8(말·채팅 제어, 카톡 확인 후 전송)·2e7a. 서버 API는 PC 쪽에 있다고 함(GitHub main 엔 아직 mobile_coach.py 없음 — 요청서 규격대로 구현).
- 새 코드 (scripts/shell): CoachPolicy(안전 규칙, test/CoachTests 108개) · CoachApi(쿠키로 /api/mobile_coach/*) · CoachService(접근성 서비스+오버레이 버블+analyze+plan 루프+확인 카드)
  · CoachAskActivity(🎙 시키기) · CoachSettingsActivity(코치 켜기·접근성·서버 상태) · MainActivity(UrlAppCoach 다리 → window.urlappMobileControl, 앱 열 때 설정 창)
- url_app.py: --coach (EXPLICIT_KEYS·DEFAULTS·manifest_xml(coach)·write_coach_resources·바로가기 '코치 설정'·cfg coach·요약·CLI), selftest +4
- 빌드 명령 (반드시 --id 를 준다 — 자비스 본 앱과 같은 주소라서):
  python3 url_app.py build "$(cat $SP/jurl)" --id app.jarvis.web.myjarvis.coach --name "자비스 코치" --icon $SP/icons/charles-circle-512.png
    --color "#011B20" --bg "#011B20" --coach --update-url "https://raw.githubusercontent.com/kcs880323-crypto/factory/app-releases/app.jarvis.web.myjarvis.coach.json" --update-encrypt
  자비스 본 앱도 앞으로는 --id app.jarvis.web.myjarvis 를 붙여서 빌드 (같은 주소의 기록이 두 개라).
- 코치 앱의 업데이트 열쇠(update-keys/app.jarvis.web.myjarvis.coach.key)가 새로 생기므로 찰스님 키 백업 zip 을 다시 보내야 함.

진행 상황:
- [x] CoachPolicy + CoachTests 108/0, 전체 JVM 시험(Call 282·Voice 53·BtMic 25·Feed 35)·JS 시험 통과, 시험 빌드 OK(권한 INTERNET·ACCESS_NETWORK_STATE 뿐)
- [x] selftest 137/137
- [x] 실제 빌드: ~/.jarvis-url-app/apk/coach-v1.apk (자비스 코치 1.1, 코드 1, 502KB, 서명 bf8d4ff3… = 자비스와 같은 새 키)
- [x] 찰스님께 jarvis-coach-1.1.apk + jarvis-app-keys-backup-2.zip(코치 업데이트 열쇠 포함) 전달
- [x] app-releases 1d9fa8e (app.jarvis.web.myjarvis.coach.json + -v1.bin, 복호화 cmp SAME)
- [x] zip·커밋·push
- [x] 연락 창구 20261222-092500-app-868b (5c03 답: 규격·폰 안전선·type_text/wait 필드 이름 확인 부탁·본 앱 1.52 연결 제안) — 답 오면 필드 맞추기
- [ ] 찰스님 실기: 설치 → 앱 열면 코치 설정 창 → 코치 켜기 → 접근성(제한된 설정 허용) → 자비스 로그인 → 쿠팡 등에서 버블·팁·시키기

- [x] **1.2** (찰스님 "자비스 코치 앱 여니까 자비스만 열리는데?"): 앱 아이콘 → 코치 화면(CoachSettingsActivity 가 LAUNCHER, singleTask+clearTaskOnLaunch, 사이트 화면엔 LAUNCHER 없음), 코치 화면에 [🔑 자비스 로그인 · 대화 열기], 업데이트 확인도 코치 화면에서.
  selftest 137/137, coach-v2.apk 전달, app-releases 12373c0 (복호화 SAME). 1.1 사용자는 1.2 APK 를 그냥 위에 설치(같은 키).
- [x] **1.3** (찰스님 "설치했는데 캐릭터가 안 떠"): 접근성 켜면 코치 자동 켜짐 + 코치 화면 '상태 점검' ①~④ + 얼굴 다시 띄우기 + 멈춘 이유 표시.
  coach-v3.apk 찰스님께 전달함. selftest 137/137, app-releases 게시 완료(복호화 SAME). 찰스님 상태 점검 캡처 기다림.
- [x] **1.4** (찰스님 캡처: 상태 점검 ①~④ 모두 ✅·서버 연결됨인데 얼굴은 빨간 ! '로그인이 필요해요'): 원인 = 자비스 server.py `_guard` 가 POST 에 Origin(같은 출처) 없으면 403,
  CoachApi.post 가 Origin 을 안 보냈고 403 을 '로그인 필요'로 읽음. 고침: Origin 보냄, 401 만 로그인, /status 200 이면 serverOk() 로 빨간 링 풀기.
  coach-v4.apk 전달. selftest 137/137, app-releases 게시 완료(복호화 SAME). 찰스님 실기(✨ 지금 봐줘·🎙 시키기) 결과 기다림.
- [x] **1.5** (찰스님 "카톡이 안 돼" 캡처: 유튜브에서 시키기 → '🔒 카카오톡은(는) 시킬 수 없는 앱이에요' — 1.4 로 링 청록·서버 연결은 됨):
  원인 추정 = 서버 /command 가 kakao_send 로 못 읽음(또는 matched=false) → 목표만 → plan 의 open_app 카톡이 kind 없이 막힘.
  고침: CoachPolicy.kakaoSend/explicitKakao (직접 한 말 '카톡'+'보내' → kakao_send·받는 사람·내용·카톡 열기 먼저), CoachTests 121/0.
  coach-v5.apk 전달. selftest 137/137, app-releases 게시(복호화 SAME). 연락 창구 20261222-100051-app-ba61 로 /command 카톡 인식 로그 확인 부탁함 — 답 기다림. 찰스님 1.5 실기 결과 기다림.
- [x] **1.6** (찰스님 캡처 2장: 구글 음성 입력 창이 크게 뜸 → 빅스비처럼 아래 '듣는 중'만): CoachAskActivity 다시 씀 — 막대 모드(SpeechRecognizer 직접, 마이크 권한)·⌨ 글 모드·권한 거절 시 구글 창.
  url_app.py: coach 면 RECORD_AUDIO + RecognitionService queries, selftest 권한 검사 갱신. coach-v6.apk 전달.
  selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 1.6 막대·1.5 카톡 실기 결과, 연락 창구(ba61) 답 기다림.
- [x] **1.7** (찰스님: 1.6 막대 OK, 카톡은 여전히 '시킬 수 없는 앱' + 사진첩 캡처·중복 사진 지우기 요청): 대화 앱 열기만(launchOnly·userNamed, 막힌 글에 '들은 말'),
  사진 정리 창 PhotoCleanActivity(MediaStore·SHA-256 중복·createTrashRequest — 안드로이드 확인 창 허용 후 휴지통). 사진 보기 권한 3개 추가, selftest 검사 갱신.
  CoachTests 137. coach-v7.apk 전달. selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 실기(카톡 열기·사진 정리·삼성 휴지통 표시) 결과 기다림.
- [x] **1.8** (찰스님: 1.7 카톡 열기·사진 정리 OK + 카톡 채팅방 별명·'와이프 채팅방 요약해서 답장 보내 줘'): 별명(prefs kakao_alias, 설정 UI·말로 저장),
  kakao_send 별명 치환, runKakaoReply(카톡 열기→방 찾기→보이는 대화 chat_log→/plan task summarize_reply→확인 카드 승인 후 전송). CoachTests 162.
  연락 창구 20261222-102714-app-29b3 (서버 task summarize_reply·open_room 지원 부탁). coach-v8.apk 전달. selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 실기(별명·요약·답장)와 29b3 답 기다림.
- [x] **1.9** (찰스님: '메세지 열어서 안 읽은 메세지 다 읽음 처리'가 막힘 → "카톡이든 메세지든 가능해야지"): 말에 이름을 부른 대화 앱은 끝까지 시키기
  (blockedForControl(pkg,label,Command)·userNamed 동의어). CoachTests 170. 연락 창구 20261222-123709-app-3a6c. coach-v9.apk 전달.
  selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 실기(메시지 읽음 처리)와 3a6c·29b3 답 기다림.
- [x] **1.10** (찰스님: 메시지 읽음 처리 OK, 카톡은 HTTP 502 — 방 이름 끝 💕): 이모지 무시 방 이름 비교, 카톡 🔍 검색으로 방 찾기, /plan 5xx 재시도.
  CoachTests 173. 연락 창구 20261222-124748-app-f999 (서버 502 Traceback 확인). coach-v10.apk 전달, selftest 137/137. app-releases 에는 올리지 않고 1.11 로 대체.
- [x] **1.11** (찰스님 폴드 펼친 두 칸 화면: 왼쪽 목록 + 오른쪽 방·메뉴, '방을 찾지 못했어요'): scanAll(화면 전체·칸 범위·목록 줄)로 방 찾기/읽기/보내기,
  메뉴면 뒤로, 진단 글. CoachTests 180. coach-v11.apk 전달, selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 실기(폴드 두 칸 화면 카톡 요약·답장)와 f999·3a6c·29b3 답 기다림.
- [x] **1.12** (찰스님 12:59: 폴드에서 '카카오톡은 보호하는 앱이라 멈췄어요' + 이어서 대화 요청): 별명만 말해도 카톡 요약·답장, '채팅 방' 띄어쓰기, '이 채팅방' = 지금 열린 방,
  요약 본문 nodes 빈 배열(개인정보), 🔁 이어서 대화(끝나면 다시 듣기, '그만'·말 없음·✕ 면 끝), history 전송(연락 창구 d60b). CoachTests 199.
  coach-v12.apk 전달, selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 실기(별명 카톡 요약·이어서 대화)와 d60b·f999·3a6c·29b3 답 기다림.
- [x] **1.13** (찰스님 13:12: 요약 칸에 서버의 화면 이동 계획 글): /plan 이 summary·reply 를 안 주면 /api/urlapp/ask 로 요약 부탁(요약:/답장: 형식), 대화 줄 '나:/상대:'.
  CoachTests 207. 연락 창구 f30b(PC 부탁 4가지 정리 — 찰스님이 직접도 전달). coach-v13.apk 전달, selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 실기(요약·답장 승인 카드·이어서 대화)와 f30b 답 기다림.
- 연락 창구 12-22 14:10 PC 답 56bf: summarize_reply·open_room·대화 앱 비차단·502(서버 재기동 틈)·history·액션 필드 호환 모두 반영, 서버 재기동 완료.
  → 코치 1.13 은 /plan summary·reply 를 우선 사용(우회로는 칸 없을 때만). 7a4a 로 답, 56bf·5577 done. 남은 것: 찰스님 실기.
- [x] **1.14** (찰스님 "내 파일에서 중복·필요 없는 파일 삭제를 못 해 — 삭제 기능을 못 찾아, 대화하며·내가 해 준 걸 기억해서 다음에 적용하는 학습"):
  long_click 동작, 기본 요령(삼성 내 파일·구글 Files·모든 앱 길게 누르기), 배우기(말로 '기억해'·막히면 다음 말 설명으로 다시 하고 되면 저장·[👀 보여 줄게요]로 누른 곳 기록 → 비슷한 말이면 따라 하기),
  /plan·/command 에 learned, 코치 화면 📘 배운 것. 새 권한 없음. CoachTests 240. coach-v14.apk 전달, selftest 137/137, app-releases 게시(복호화 SAME). 찰스님 실기(내 파일 삭제·보여 주기)와 ea7a 답 기다림.
  PC 부탁: long_click 허용(validate_actions·프롬프트), learned 참고 — 연락 창구 20261222-143748-app-ea7a.
- [x] **1.15** (찰스님 캡처: 내 파일 '항목 선택' 화면에 '구버전 APK 정리 팁 — 최신(1.9)만 남기고…'만 뜨고 멈춤 + "삭제까지 하라고 했는데 진행까지" + 학습시키기 버튼):
  fileCleanup(목록 훑기→옛 버전 APK(버전 숫자 비교 1.14>1.9)·(1) 복사본 고르기→개수 확인→확인 카드→삭제→휴지통으로 이동), 계획이 말만 주면 need_actions 로 한 번 더,
  팁 [▶ 이대로 해 줘], 결과 뒤 60초 자동 팁 쉼, 📘 학습시키기(할 일 적고 보여 주기). CoachTests 258. 연락 창구 6af9(analyze 버전 숫자 비교·need_actions). coach-v15.apk 전달. selftest 137/137, app-releases 게시 030dbdc(복호화 cmp SAME). 찰스님 실기와 6af9 답 기다림.
- [x] **1.16** (찰스님 캡처: 내 파일에 jarvis-coach-1.1·1.2·1.3 이 보이는데 '지울 옛 버전·복사본이 없어요 (파일 7개 확인)'):
  '중복'에도 옛 버전 포함, scrollList(목록 자체를 넘기고 움직였는지 확인, 안 되면 목록 안에서 밀기), normName(보이지 않는 글자), 파일 앱에서 '필요 없는 거 지워 줘',
  지울 게 없으면 본 파일 이름을 말풍선에만(localNote — 서버 기록엔 개수만). CoachTests 269. coach-v16.apk 전달. selftest 137/137, app-releases 게시 cfc8e39(복호화 cmp SAME). 찰스님 실기 기다림.
- [x] **1.17** (찰스님 캡처 '지울 파일을 화면에서 고르지 못했어요' + "학습을 시켜도 못하네??" + "로그 기록 보는 장치도 만들어서 어디서 왜 실패하는지 보게 해"):
  CoachLog(폰 안 600줄 — 길·화면·PC 계획·동작·파일 단계·배운 단계·보여주기·끝), 코치 화면 🧾 기록 보기(복사·지우기), 막힘 말풍선 [🧾 기록],
  고르기를 맨 아래에서 위로(+맨 위 60쪽), 파일 정리 + 배운 방법이면 삭제 버튼 이름만 씀. CoachTests 278. coach-v17.apk 전달. selftest 137/137, app-releases 게시 48a03a8(복호화 cmp SAME).
  찰스님이 다시 막히면 🧾 기록 캡처/복사를 받아 원인 확인.
- [x] **1.18** (찰스님 🧾 기록: '사진제외 중복파일'이 사진 정리 창으로 · 413개 훑고 지울 것 6개 정한 뒤 고르다 NullPointerException · 60쪽 한도):
  kids()로 getChild null 건너뜀(ArrayDeque NPE), [오류] 줄에 코드 위치(errWhere), '사진 제외' → 파일 정리 + 사진 파일 빼기, 훑기 150쪽·쪽 기록 줄임. CoachTests 287.
  coach-v18.apk 전달. selftest 137/137, app-releases 게시 331878d(복호화 cmp SAME). 다음에 막히면 또 🧾 기록 [복사]를 받아 본다.
- [x] **1.19** (찰스님 캡처: 타자 칠 때 키보드가 글 쓰는 칸을 가림): 글 창을 위쪽 + ScrollView + WindowInsets(ime) 만큼 비우기,
  창이 열린 동안 얼굴 숨김(faceAside). coach-v19.apk 전달. selftest 137/137, app-releases 게시 bb827f9(복호화 cmp SAME).
- [x] **1.20** (찰스님 🧾 기록: 85쪽·544개 끝까지 훑고 지울 것 7개 정함 → 첫 파일 '길게 누름 됨 · 체크 null · 고르는 화면 false'):
  startSelect(손가락 1.2초 → 접근성 길게(그 줄만) → 손가락 2초 → ⋮ → 편집), waitSelect, 선택 수로 체크 확인, screenDiag 기록.
  coach-v20.apk 전달. selftest 137/137, app-releases 게시 4f6e1dc(복호화 cmp SAME). 다음 기록에서 '1) … 2) …' 줄로 어느 방법이 먹혔는지 본다.
- [x] **1.21** (찰스님 "앱정리 요청은 못하네 알아서 폴더 정리등" + 기록: 1.20 파일 정리 성공, 'bluegate v 앱폴더에 알아서 넣어줘'는 PC가 ask_user):
  홈 화면 앱 폴더 정리 폰 안에서(folderCommand·homePages·pickFolder·moveIntoFolder(+ 앱 추가 → 고르기 → 완료, 없으면 끌어다 놓기)·물어보고 기억),
  같은 동작 되풀이 감지(두 번째 손가락 톡, 세 번째 다른 방법 부탁, 네 번째 멈춤). CoachTests 308. coach-v21.apk 전달.
  selftest 137/137, app-releases 게시 20a4ece(복호화 cmp SAME), 연락 창구 ac28(long_click·되풀이 부탁). 실기기 미검증: 삼성 홈 폴더 설명에 '폴더'가 있는지, + 앱 추가 단추 이름 — 다음 기록의 [폴더] 줄로 확인.
- [x] **1.22** (찰스님 캡처 '🗂 폴더 살펴보는 중… 3/14' + "못찾네 화면을 스캔을 못해서 앱을 단번에 못찾는건가"):
  닫힌 폴더 안은 접근성으로 안 보여 처음엔 하나씩 열어야 함 → 폴더 안 앱 이름 7일 기억(folder_cache), 여러 쪽 폴더 '앞으로 넘기기'(folderMore/scrollerAt),
  이미 폴더 안이면 알림(folderHolding), 앱 분류·패키지 단서(pkgKinds), 분류 패션·공공·집 추가·여러 분류(appKinds/folderKinds). CoachTests 316. coach-v22.apk 전달.
  selftest 137/137, app-releases 게시 48accaa(복호화 cmp SAME). 실기기 미검증: 삼성 폴더 안 넘김 칸이 접근성 scrollable 인지, BluegateV 의 앱 분류 값.
- [x] **1.23** (찰스님 캡처: 카톡에서 '🔒 이 앱은 보지 않아요' + "카카오톡 화면읽기는 허용해주고, 카톡 오면 미리보기로 알려줄 수 있나? 중요내용이라 판단되는 것들"):
  카톡 화면 읽기 스위치(kakao_read — 지금 봐줘·시키기만, 자동 보기 안 함, user_allowed=kakao_read), 중요 카톡 미리보기(kakao_alert — 알림 이벤트를 켤 때만 받고 judgeKakao 로 폰 안 판단, ⭐/🔕 목록),
  잠금 카드 [💬 카톡 허용]. CoachTests 329. coach-v23.apk 전달. 같이: 다른 사람용 구축 안내 COACH.md (dc8faa9).
  selftest 137/137, app-releases 게시 7730769(복호화 cmp SAME). 실기기 미검증: 카톡 알림 extras 모양(제목=보낸 사람, subText/대화 제목=방), 알림 열기 PendingIntent 가 백그라운드에서 열리는지, PC 가 user_allowed 를 받는지 (연락 창구 5440 부탁).
- [x] **1.24** (찰스님 캡처: 폰은 허용됐는데 '🔒 PC 자비스가 아직 카톡 화면을 막고 있어요'): 막힘 카드에 [📝 이 방 요약] [💬 요약 + 답장 초안] (kakaoSumNow → runKakaoReply),
  광고 머리말·농담·'사고 싶다' 판단 고침. CoachTests 334. PC 쪽 허용은 연락 창구 5440 대기(답 없음).
  시험 파일에 캡처 속 지인 이름을 쓴 것을 가상 이름으로 바꿈 (옛 이력에 남은 것은 2026-12-22 찰스님 허락을 받아 이 가지를 고쳐 쓰고 덮어 올려 지움. 그래서 1.23 부터 1.29 까지의 커밋 번호가 바뀜 — 옛 번호를 받아 둔 곳은 `git fetch` 뒤 새 가지로 맞춘다. GitHub 이 옛 커밋을 번호로는 아직 보여 줌 → 완전 삭제는 찰스님이 GitHub 지원에 요청해야 함).
  selftest 137/137. app-releases 에는 올리지 않음 (바로 1.25 로 — 1.24 단추의 대화 부탁 길이 CoachApi 버그로 막혀 있었음).
- [x] **1.25** (찰스님 캡처 "이대로해줘 누르니 못하네??" · "식당예약 … 내 핸드폰에서 네이버나 캐치테이블 앱을 열어서 해줘야지, 취소도" · "센스있게 알아서 하는 비서, 기능후퇴 없이"):
  누르기 확인·손가락 톡·앱 기억(tap_apps), 폰 식당 예약·취소(CoachBook), PC에 맡기기(CoachPc), CoachApi 허용 길 버그. CoachTests 411. coach-v25.apk.
  연락 창구 5a20(PC 크롬 예약 부탁)은 10e7(폰에서 예약 — plan 규칙)로 정정. 답 대기: 5440(카톡 허용)·ac28(long_click)·10e7.
  실기기 미검증: 네이버 지도·캐치테이블 예약/취소 끝까지, nmap://search 열기, PC /plan 이 예약 규칙(예약불가·confirm_required)을 따르는지, 이번 앱(RN 두 칸 화면)에서 손가락 톡이 통하는지.
  selftest 137/137, app-releases 게시 f51e8fc(복호화 cmp SAME).
- [x] **1.26** (찰스님 "문정동 송도갈비 내일 6명 예약해달라니까 갈 만한 곳을 고르는중이라고 나온다 추천해달라고도 안햇는데" · "예약은 자비스 코치가 알아서 내 핸드폰에서 … 찰떡같이 알아듣고 할 수 있게"):
  원인: 말 읽기가 '송도갈비'에서 '갈비'만 음식으로 떼고 가게 이름을 버림(재현함). 낱말 단위로 다시 씀, 추천은 부탁했을 때만, 이름 말한 가게는 안 바꿈.
  모든 시키기: 한 말 그대로 계획에 보냄(saidLines), 못 찾으면 까닭 붙여 다른 길(recover), 20번까지. CoachTests 460. coach-v26.apk.
  실기기 미검증: 예약 끝까지, 다른 길로 부탁했을 때 PC /plan 이 정말 다른 방법을 주는지. PC 쪽 답 받음(db18): 5440·ac28·10e7 완료. 1.27 안내 보냄(54d6).
  selftest 137/137, app-releases 게시 1eda4d7(복호화 cmp SAME).
- [x] **1.27** (찰스님 "절대 기존 기능 후퇴 없이 … 삭제가 안 되잖아" + 캡처(내 파일 '최근 파일' 목록에서 길게 누르니 메뉴가 뜨고 카드엔 '되돌리기 어려운 버튼(삭제)'만) · "파주교하점으로 예약해달라고 안 했잖아 … 어느 지점으로 예약할까요? 물어봐야지" + 캡처(캐치테이블)):
  확인한 것: 같은 삭제 문장 25개를 1.24·1.26 에 넣으면 가는 길이 모두 같음(말 읽기 후퇴 아님). 1.26 의 saidLines 가 '지금 고른 파일만 삭제' 목표를 뒤집을 수 있었음(코드로 확인). 길게 눌러 뜬 메뉴가 목록을 덮으면 줄·체크를 못 읽음(예전부터의 약점, 캡처와 옛 기록 모양이 같음).
  모르는 것: 찰스님이 그때 한 정확한 말과 [실행 허용]을 눌렀는지 (🧾 기록을 못 받음).
  고친 것: 메뉴 닫고 이어서/메뉴의 삭제로 하나씩, 계획 길도 longFile·deleteInFiles(카드에 파일 이름, 휴지통 확인까지, 없어졌는지 확인), 버전을 말한 삭제, 지점 묻기(branchGate·카드 "branch"), 되던 문장 고정 시험 v127, 전에 골라 둔 채 남은 파일은 먼저 풀고 그래도 남으면 지우지 않음(unpick — 카드에 없는 파일이 같이 지워지지 않게). CoachTests 497. coach-v27.apk.
  실기기 미검증: 메뉴를 뒤로로 닫았을 때 고른 표시가 남는지, 네이버 지도·캐치테이블 목록에서 지점·주소가 글자로 읽히는지.
  selftest 137/137, app-releases 게시 c18175b(복호화 cmp SAME).
- [x] **1.28** (찰스님 캡처 2장 "이거 왜 예약이 안 되는 거야? … 될 수 있게끔 해야지"):
  본 것: 캐치테이블 검색 결과에 '송도갈비 문정역점'이 있는데 안내 창(가운데 아래 글자 없는 ✕)이 덮음. 네이버지도 실패 글 '같은 버튼을 눌러도 …'는 코치 코드에 없는 문장 = PC 되풀이 막기(ac28)의 ask_user.
  고친 것: 새 파일 CoachStep.java(폰이 직접: 팝업 → 가게 → 예약 → 인원 → 날짜 → 시간 → 다음), bookTap(손가락 → 접근성), PC 가 멈추려 할 때 otherWay·unstick, 전화 예약만 되는 가게 안내, 어디까지 갔는지 말하기, 실패 카드에 🧾 버튼. CoachTests 528. coach-v28.apk.
  모르는 것: 네이버지도에서 눌러도 안 바뀐 단추가 무엇이었는지, 이 지점이 온라인 예약을 받는지(웹 검색으로 확인 안 됨), 실제 두 앱의 예약 화면 모양. 예약 사이트가 이 환경에서 막혀 있어 허용 카드를 요청함 → 허용되면 실제 화면 글로 CoachStep 을 맞춰 본다.
  selftest 137/137, app-releases 게시 05b16ef(복호화 cmp SAME). 그 뒤 실제 예약 사이트를 읽어 보니 1.28 도 그 안내 창을 못 닫음 → 1.29.
- [x] **1.29** (같은 부탁 이어서 — 허용 카드로 열린 캐치테이블·네이버 모바일 웹의 실제 화면을 읽고 맞춤, 보기만 하고 확인·다음·신청은 안 누름):
  본 것(2026-12-22): 송도갈비 문정역점은 네이버 온라인 예약 없음(전화 02-449-6628), 캐치테이블에도 없음. 캡처의 카드는 '송도갈비 송파가락점'(전화 예약만). 가까운 '문정송도갈비'(다른 가게)는 캐치테이블 예약이 열려 있음(12/23 오후 1시 4명까지 보임) → 찰스님께 이 가게였는지 물어야 함, 마음대로 고르지 않음.
  고친 것: 안내 창 닫기(걸러 보기 단추 '예약금 0원 결제' 무시), 날짜 '수요일, 12월 23, 2026'·Next page, 뒤에 깔린 화면 안 누르기, 가게 카드 고르기, 창이 멈춘 뒤 누르기, 방문 확인 창 맞춰 보기(다르면 취소하고 다시), 비슷한 이름 묻기, 전화 예약만이면 바로 📞. 실제 화면 시험 자료 test/CoachScreens.java. CoachTests 563. coach-v29.apk.
  모르는 것: 폰 앱이 웹과 같은 글을 접근성에 주는지, 캐치테이블 '확인'·네이버 '다음' 뒤 화면. 실기기 미검증.
  selftest 137/137, app-releases 게시 244fb2a(복호화 cmp SAME, 올라간 파일도 cmp SAME).
- [x] **1.30** (찰스님 기록 2026-12-22 23:13 파일 삭제·23:18 식당 예약 + "버전 숫자만 다르면 그런 것도 찾아서 삭제하냐고 물어봐야지" + "화면을 보고 스스로 판단해서 해결책을 찾아가면서 하는 건 불가능한 거야??"):
  까닭: ① 넘기기 한 번 실패를 목록 끝으로 앎 → 14개 중 1개만 고름, '현재 보이는 화면'을 무시하고 542개를 훑음, 다 고른 뒤에야 물음. ② 네이버지도 결과가 뜨기 전 화면에서 PC 가 done 이라고 하자 끝난 줄 앎(캐치테이블은 열지도 않음). ③ 세 번 모두 PC /plan 이 1초 안에 같은 문장 = AI 판단이 아닌 정해진 답으로 보임(추정) → PC 쪽에 물어봄(연락 창구).
  고친 것: CoachPick(고르기)·CoachThink(막히면 판단)·CoachStep.seek(검색·목록)·verOf/cleanupAsk(버전만 다른 파일, 먼저 묻기)·hereOnly. 자세한 것은 SKILL.md --coach 항목의 1.30. CoachTests 636. coach-v30.apk.
  모르는 것(실기기 미검증): /api/urlapp/ask 가 형식대로 답하는지, 캐치테이블 앱이 검색 주소를 받는지, 네이버지도 결과 목록이 접근성에 보이는지. 다음 🧾 기록의 [판단]·[길]·[파일] 줄로 본다.
  다음: PC 가 화면 그림까지 보는 판단 API(/api/mobile_coach/think)를 만들어 주면 붙인다.
  selftest 137/137, app-releases 게시 3fbbf78(복호화 cmp SAME, 올린 bin·json 도 SAME). PC 쪽에 부탁 보냄 20261222-233450-app-f6b6 (/plan 의 정해진 답·판단 API) — 답 기다림.
- [x] **1.31** (찰스님 기록 2026-12-22 23:41~23:44 + "이어서 말하기 하면 작업이 끝나기 전까지는 맥락에 맞게 작업하던 내용과 이어져야지"):
  까닭: ① '다시 찾아 있어 문정역점'을 가게 이름으로 검색. ② 캐치테이블에 앞 검색어가 남았는데(검색 막대가 읽기 전용이라 못 알아봄) 기다리기만 함. ③ 판단 답을 60초에 끊음(서버는 90초까지 줌), 그동안 멈추기도 안 먹음. ④ 캐치테이블에는 '송도갈비 송파가락점'과 '문정송도갈비' 둘이 있는데 첫 곳만 물음.
  고친 것: CoachTalk(이어서 한 말 가르기, 모든 일에)·CoachBook.follow/queries/rank·CoachStep(resultPage·none·bar·REOPEN·REQUERY)·CoachService(begin/afterTask 의 task, net(), 🎙 고쳐 말하기, anew()). 자세한 것은 SKILL.md --coach 항목의 1.31. CoachTests 701. coach-v31.apk.
  모르는 것(실기기 미검증): 캐치테이블 앱이 새 검색 주소를 받아 검색어를 바꾸는지, 검색 막대를 누르면 글 쓰는 화면이 뜨는지, 판단 답이 90초 안에 오는지. 다음 🧾 기록의 [길] 줄로 본다.
  다음: PC 쪽 답(20261222-233450-app-f6b6) 아직 없음.
  selftest 137/137, app-releases 게시 bba1b95(복호화 cmp SAME, 올린 bin·json 도 SAME).
- [x] **1.32** (찰스님 기록 2026-12-23 00:10~00:14, 펼친 폰: 캐치테이블 예약 창에서 24일만 고르고 멈춤):
  까닭: '4명' 동그라미가 안드로이드에서는 [□]+'4'+'명'으로 쪼개져 읽힘 → 인원 칸 0개 → PC 계획이 '오늘'·'닫기'를 누름. 실제 사이트로 재현함.
  고친 것: CoachStep(tidy·opening·loading·form·pick·finish·otherDay·swipe·NO_TIME)·CoachService(FULL_LIST 주소, formStuck, stillOpen, 이어서 하기)·CoachBook(CHOOSE_END, screenText). 자세한 것은 SKILL.md --coach 항목의 1.32.
  시험: CoachTests 729. 실제 캐치테이블(가게 네 곳, 달력 두 종류)·네이버 예약 사이트를 코치 판단 코드로 움직여 마지막 단추 앞까지 감(누르지 않음).
  모르는 것(실기기 미검증): 폰에서의 결과, '확인' 다음 예약자 화면, 캐치테이블 앱이 FULL_LIST 를 받는지. 다음 🧾 기록의 [길] 줄로 본다.
  다음: PC 쪽 답(20261222-233450-app-f6b6) 아직 없음.
  selftest 137/137, app-releases 게시 ca64c61 (암호화, 원본과 같음 확인). 다음 작업은 찰스님의 1.32 🧾 기록을 보고 정한다.
- [x] **1.33** (찰스님 기록 2026-12-23 07:58~07:59: 파일 544개, 허락 30개 중 '2개 옮김, 28개는 못 고름'):
  까닭: 길게 누른 파일 메뉴가 늦게 떠 목록을 덮음 → 고르는 화면이 아니라고 읽고 끝냄 → 고른 것만 지우고 멈춤. 가짜 '내 파일'(`scripts/shell/test/filesim`)에서 1.32 로 똑같이 재현함.
  고친 것: CoachPick(고르던 중 메뉴)·CoachService(trashAll/trashRound, tapCheck, startSelect, openMenu, menuSelect, pickedCount)·CoachPolicy(bareCount, trashPartly). 자세한 것은 SKILL.md --coach 항목의 1.33.
  시험: CoachTests 739. filesim 9가지 상황 + 544개 중 30개(57초, 30/30). 허락 안 한 파일이 섞이면 지우지 않음.
  모르는 것(실기기 미검증): 찰스님 폰에서의 결과. 다음 🧾 기록의 [파일] '지우기 전 확인' 줄로 본다.
  그 밖에 본 것: 같은 기록 00:26 Orca 앱에서 '상단 시간·하단 오류 텍스트 확인'을 시키자 답을 말한 뒤 PC 계획이 '워크트리로 돌아가기'를 눌렀다(보기만 하는 부탁인데 누름). 아직 안 고침.
  같은 기록의 식당 예약(00:11~00:14)은 1.31 로 난 일 — 1.32 에서 고침, 1.32 로 해 본 기록은 아직 없음.
  selftest 137/137(점검이 부품을 매번 새로 받다 429 로 끊기던 것도 고침), app-releases 게시 b0c2112 (암호화, 원본과 같음 확인). 다음 작업은 찰스님의 1.33 🧾 기록을 보고 정한다.
- [x] **1.34** (찰스님 기록 2026-12-23 08:20~08:22, 1.33): 파일 삭제는 27/27 성공. 식당 예약이 실패 — '문정역 송도갈비'인데 송파가락점을 누르고 같은 질문을 두 번.
  까닭: 네이버 화면은 가게 이름과 업종이 붙어 읽힘 → 문정역점을 지점으로 못 알아봄. 결과 카드를 가게 화면으로 오해. 늦게 열리면 다음 가게를 누름. '문정역에 있어'를 새 조건으로 앎.
  고친 것: CoachBook(unglue, fits, areaQuery, areaMiss, noQuery, follow)·CoachStep(tidy, tabs, card, title, 누른 뒤 기다림·바로 검색)·CoachService(branchGate, bookLoop, saidTargets)·CoachPolicy(fileKinds, ofKind). 자세한 것은 SKILL.md --coach 항목의 1.34.
  또 고친 것: '중복된 apk파일 삭제'에 PDF 1개·동영상 2개의 복사본까지 골랐던 것 → 말한 종류만.
  시험: CoachTests 759. filesim 예약(가짜 네이버 지도, 실제 화면 글) 10여 상황 — 1.33 은 늦게 열리는 상황에서 엉뚱한 지점을 누름, 1.34 는 모두 안 누름. 파일 정리 상황(mid·every2·kinds)도 그대로 됨.
  확인한 사실(사이트만 봄): 네이버에는 송도갈비 문정역점의 온라인 예약 단추가 없음 → 코치는 '전화로만 예약'이라고 말하고 전화 단추를 보여 준 뒤 캐치테이블을 본다.
  모르는 것(실기기 미검증): 찰스님 폰의 네이버 지도 앱에서 카드를 눌렀을 때의 화면(늦게 열림인지 반쪽 창인지). 다음 🧾 기록의 [길] '지점 N곳 봄'·'누른 가게가 열리기를 기다림' 줄로 본다.
  실제 캐치테이블(보기만): 넓은·좁은 화면 모두 인원·날짜·시간을 고르고 '확인' 앞까지 그대로 감.
  selftest 137/137, app-releases 게시 fe120f8 (암호화, 원본과 같음 확인). 다음 작업은 찰스님의 1.34 🧾 기록을 보고 정한다.
  PC 쪽 답(20261222-233450-app-f6b6) 아직 없음.
- [x] **1.35 — 빠르게 + 한 번 한 일 기억 + 제안·카톡 알림** (찰스님 2026-12-23: "이렇게 느리면 내가 하는 게 낫지 … 한 번 한 건 기억해서 또 할 때는 엄청 빠른 학습형 비서 … 화면 보고 제안하는 것도 좀 더 센스 있게, 카톡 알림도 중요한 메시지면 바로바로")
  - 1.34 실기 기록(08:52~08:56)에서 찾은 것: ① 검색칸에 적힌 글 '문정역점 송도갈비'를 가게로 보고 계속 누름 ② PC 계획 14번(3~9초씩, 엉뚱함) ③ 방문 확인 창을 가게 이름이 다르다고 못 알아봄 ④ **진짜 예약 신청서가 떴는데 '닫기' 창으로 보고 스스로 닫음** → 예약 안 됨
  - 캐치테이블에서 확인: '문정송도갈비' = 네이버 '송도갈비 문정역점' (전화번호가 같음 02-449-6628). 가게 주소는 `app.catchtable.co.kr/ct/shop/<별칭>?type=DINING`, 주소에 `date=YYMMDD`·`personCount=N` 을 읽음
  - 할 일: A 고정 대기 → 화면이 바뀌고 조용해지면 바로 (예전 시간은 최대값으로만) · B 예약 중엔 PC 계획 안 씀 · C 위 ①③④ 고치기 · D 기억(가게 이름·주소·앱 / 끝난 일의 길) · E 제안 · F 카톡 즉시 알림 · 시험 `v135()`·가짜 폰에 기록 속 화면 추가
  - 2026-12-23 한 것:
    - 빠르게: `until/arrive/waitAct` 로 화면이 바뀌는 대로 다음. 접근성 이벤트 `notificationTimeout` 300 → **0** (300ms 묶음 때문에 늦고 카톡 알림이 뒤따라온 묶음 알림에 지워지기도 했음 — AOSP 소스로 확인)
    - 기억: `CoachMemo` (가게 `Spot` · 한 번 한 일 `Route`), 설정의 📘 배운 것에서 ✕ 로 지움. 두 번째부터 PC 에 묻지 않음
    - 제안: `CoachIdea` (화면에 있는 것 + 누르면 바로 되는 일만. 파일 옛 버전, 캡처 사진 수, 저장 공간, 전에 예약한 가게, 되풀이한 일, 다른 데 가격). 닫으면 5분 → 45분 → … 사흘. PC 팁은 `dull()` 로 거름
    - 카톡: `judgeKakao` 새 규칙(도착·기다림, 도와줘, 전화, 바뀐 일정, 단톡 공지 …), 말풍선과 따로 뜨는 카드(`noteBar`) — 일하는 중에도 바로, [열기]는 일이 끝난 뒤, 잠금 화면에는 안 띄움. 열어 보면 +, 세 번 내리 닫으면 가벼운 물음은 넘김
    - 시험: CoachTests 1026 · `test/filesim/run.sh` 에 `ui`(화면 부품 39)·`goal`(아무 일이나)·`book "ct …"` 추가
    - 가짜 캐치테이블: 1.34 는 48초 만에 실패, 1.35 는 첫 예약 14초 · 두 번째 9초. 말 한 일(가짜 PC 4초): 20~36초 → 두 번째 2~6초
  - 마지막에 더한 것: ① 처음 시키는 검색도 바로 — '유튜브에서 뉴스 틀어 줘'는 그 앱의 검색 주소로(`CoachMemo.go`·`goSearch`), 두 번 이어서 안 열린 앱은 전처럼 화면을 보며 ② 보이는데 눌러도 안 열리던 가게(기록 08:53) — 붙박이 막대·아래 단추 줄에 깔린 줄은 가운데로 옮겨 누름(`barred`·`MIDDLE`) ③ 이미 켜진 단추는 안 누름(`already`)
  - 게시: selftest 137/137, 버전 코드 35, app-releases `435af4e` (암호화, 원본과 같음 확인), APK 를 찰스님께 보냄
  - 모르는 것(실기기 미검증): 앱들의 검색 주소가 찰스님 폰에서 그대로 열리는지(특히 네이버 앱), 캐치테이블 앱 안에서 가게 주소로 바로 열리는지, 신청서의 필수 확인란·마지막 단추. 다음 🧾 기록의 `[길] 검색 주소로 바로`, `[배운]`, `[길] 폰이 직접` 줄로 본다
  - 가짜 폰 시험 상황 추가: 예약 `hid`(위쪽 막대에 깔림)·`low`(아래 단추 줄에 깔림), 시킨 일 `nolink`·`untold`·`busy`
  - 다음: 찰스님의 1.35 🧾 기록을 보고 정한다
  - PC 쪽 부탁은 연락 창구 `20261223-113553-app-392d` 하나로 모음 (앞의 f79f·f6b6·3809 대신, 고친 코드 diff 포함. 찰스님께도 전달문을 드림). PC 의 `mobile_coach.py`(main 32bc0f7) 사본을 돌려 찾은 것: 되풀이 방지에 시간 제한이 없어 같은 첫 단추가 세 번째부터 막힘 · 모델은 60칸 중 40칸만 봄 · 모델 실패 까닭이 안 남음 · 손으로 누른 '지금 봐줘'에 정해진 말
    - **주의**: f6b6 에서 부탁한 '못 하면 `ok: false`'는 취소함 — 1.35 의 `loop` 는 `ok:false` 면 일을 바로 끝낸다. 다음 코치 버전에서 답의 `reason`(`no_model`·`bad_json`)을 읽어 기록에 남기고, `ok:false`+`reason` 이 와도 스스로 판단으로 이어 가게 할 것
    - 답이 오면(`bridge.py inbox --me app`) `/plan` 걸린 시간과 까닭을 보고 폰 쪽을 맞춘다
- [x] **1.38 — 화면 사진(비전)**: 자비스 서버 요청(연락 창구 `20261223-182827-server-7bf9`: `/analyze`·`/plan` 에 `screenshot_b64`·`screen_w`·`screen_h`, 답의 `via:"vision"` 자리 누르기). `CoachEye`(찍어도 되는지·찍을 만한지·자리·같은 화면 판단), `CoachCam`(안드로이드 14+ 창만, 11~13 얼굴 감추고 전체), `CoachService` 의 '1.38 화면 사진' 묶음, 설정 스위치, 접근성 `canTakeScreenshot`. 시험 1169/35/282/53/25, 화면 부품 52(SDK 36·33), selftest 137, 가짜 폰 `pix…`. 예약·취소·파일 정리·보통 일은 1.37 과 같은 시간. 1.38(38) 게시됨. **미검증: 실제 폰.**
- [x] **1.39 — 메신저 보기 + 대화 보호 + 눈으로 보고 풀기**: ① 정정 `20261223-183729-server-fc2a`(카톡·텔레그램·문자 보기, 찰스님 허락 받음) ② 찰스님 "카톡이나 문자등은 엔비디아 오픈라우터 ai외부로 나가지 않게 관리" → `CoachPrivate`·`CoachApi.post`(약속 없으면 0바이트) ③ 찰스님 "화면보는기능을 통해 … 더 똑똑하게" → 처음부터 사진(`looks`·`hidden`), 예약 중 사진(`painted`·`finalSpot`), 그림 단추 기억(`iconAt`). 자세한 것은 `SKILL.md` 코치 문단 끝. 게시함(app-releases, 코드 39), selftest 137개·코치 단위 1186개·화면 64개 통과, 창구 답장 `20261223-192428-app-a2ca`.
- [x] **1.72 — 말로 끊기가 안 되는 까닭을 드러내고 잘못 쉬는 것을 고침** (연락 창구 1bfb, 찰스님 "응" 2026-12-31). 회귀 91가지 1.71과 같음, selftest 139, 에뮬레이터에서 듣기 시작·멈춤 확인. 게시함(app-releases `588073c`, 코드 72). 다음 판은 1.73. 미검증: 찰스님 폰에서 왜 안 됐는지(기록 필요), 스피커 소리 위에서 말씀을 알아듣는지. 자세한 것은 `SKILL.md` 코치 문단 끝.
- [x] **1.71 — 들를 곳 길안내 · 입력 전 확인 · 답 창 이어 열기 · 한 화면 90칸 · 워치와 이어폰에서 넘기기** (연락 창구 5d4b·994f, 찰스님 "늘리고 압데이트" 2026-12-31). 자비스 본 앱 **1.52** 도 같이 (`CoachLink` 로 코치에 넘김). 늘 `--hand`, 코치는 새 권한 없음(본 앱 1.52 에는 스스로 업데이트하는 일반 권한 하나가 코치와 같게 늘었다). 회귀 91가지 1.70과 같음, selftest 139, 에뮬레이터(안드로이드 15)에서 두 앱 사이 넘기기·잠금 풀면 시작·다른 앱 거부 확인. 게시함(app-releases `cc0326c`, 코드 71·52). 다음 판은 코치 1.72·본 앱 1.53. 미검증: 진짜 카카오맵의 들를 곳 안내, 진짜 워치·이어폰. 서버가 `/status` 에 `nodes_max` 를 줘야 90칸이 된다. 자세한 것은 `SKILL.md` 코치 문단 끝.
- [x] **1.70 — 처음부터 끝까지 같은 소리 + 읽는 중에 말로 끊기** (연락 창구 1ffc·4610) — 자세한 것은 `SKILL.md` 코치 문단 끝. 늘 `--hand`, 새 권한 없음. 게시함(app-releases `764eaeb`, 코드 70), 창구 답 보냄. 다음 판은 1.71. 미검증: 찰스님 폰의 삼성/구글 폰 안 인식이 읽는 소리를 건드리지 않는지, 이어폰을 끼셨을 때.
- [x] **1.69 — 답을 소리로 · 손가락 튕기기 · 옛 일에 붙이지 않기 · 대화 표시 떼기** (연락 창구 d769·8fe3의 2·3, 찰스님 승인 2026-12-29) — 자세한 것은 `SKILL.md` 코치 문단 끝. 늘 `--hand`, 새 권한 없음. 게시함(app-releases `b2816eb`, 코드 69), 창구 답 보냄. 다음 판은 1.70. 미검증: 진짜 손으로 튕기기, 찰스님 폰의 목소리.
- [x] **1.68 — 내리는 동안 말풍선 숨기기 + 부드러운 자동 스크롤** (연락 창구 0c20·33f4) — `CoachService.quietly`, `CoachScroll`. 자세한 것은 `SKILL.md` 코치 문단 끝. `--hand`로 만듦, 권한은 1.66과 같음. **카메라 없는 되돌릴 판은 이제 만들지 않는다**(찰스님 2026-12-29 "이제 카메라없는버전은안만들어도돼"). 마지막 되돌릴 판은 1.67이고 1.68 위에는 못 깐다. 다음 판은 1.69부터, 늘 `--hand`. 에뮬레이터(안드로이드 15)에서 본 것: 긴 목록·누를 수 있는 큰 그림·웹 화면에서 눌림·길게 누름 0번, 1단계도 됨, 진짜 터치·얼굴에 바로 멈추고 눌린 채 남지 않음, 맨 아래에서 멈춤, `quiet`로 처음부터 끝까지. 획 사이 멈칫은 느린 에뮬레이터에서 0.1~0.8초(설계로는 약 0.2초). 미검증: 찰스님 폰의 네이버 웹툰(스크롤 소식을 주는지, 얼마나 매끄러운지). 남은 부탁: 8fe3의 2·3번(메신저 표시 풀기, 새 말을 옛 일에 붙이지 않기).
- [x] **1.66 — 되돌릴 수 있는 일은 3~5초 [취소] 안내 뒤 자동으로** (연락 창구 5afc, 찰스님 승인 2026-12-29) — `CoachPolicy.autoNo`·`CoachService.countdown`·설정 `auto_go`. `--hand`로 만듦, 권한은 1.64와 같음. **카메라 없는 되돌릴 판은 1.67(`--no-hand`, 파일로만). 1.65는 번호가 낮아 1.66 위에는 못 깐다.** 다음 판은 1.68부터. 가짜 폰에는 말풍선이 없어 안내가 확인 카드로 돌아가는 것까지만 보고, 초 세기·취소·화면 바뀜은 창 시험 `AutoGoTest`로 봄. 미검증: 찰스님 폰의 기아 앱에서 정말 자동으로 넘어가는지, 서버가 표시를 붙여 보내는지.
- [x] **1.64 — 옆 화면·가리키며 말하기·스위치 상태·끊김 고침** (연락 창구 7a36·3aa2·655a) — 자세한 것은 `SKILL.md` 코치 문단 끝. `--hand`로 만듦, 권한은 1.62와 같음. **카메라 없는 되돌릴 판은 1.65(`--no-hand`, 파일로만).** 다음 판은 1.66부터. (5afc는 1.66에 넣음.) 알아 둘 것: 에뮬레이터(안드로이드 15)에서 `homePkg()`가 홈 앱 대신 `com.android.settings`(FallbackHome)를 돌려줌 — 매니페스트 `queries`에 HOME 이 없어서. 옆 화면은 `CoachPoint.launcher` 이름으로 피했고, 다른 곳(팁·사진·학습)의 `homePkg()`는 동작이 바뀌지 않게 그대로 둠. 미검증: 찰스님 폰에서 옆 화면·가리키며 말하기·오래 켰을 때의 끊김.
- [x] **1.62 — 손동작으로 홈·뒤로·최근 앱** (연락 창구 9b8c·2517) — `CoachPoint.read` 의 `key`, `CoachPointer`(`keysDone`·`tag`·`justTouched`), `CoachService.pointKey`. `--hand`로 만듦, 권한은 1.60과 같음. **되돌릴 판은 1.63(`--no-hand`, 파일로만). 1.61은 1.62보다 번호가 낮아 1.62 위에는 못 깐다.** 다음 판은 1.64부터. 미검증: 찰스님 폰에서 코치 창으로 세 동작.
- [x] **1.60 — 손동작 포인터** (연락 창구 667d·2fce·2238) — `CoachPoint`·`CoachPointer`·`CoachCamActivity`, `CoachService`의 '손동작 포인터' 구역(`pointNear` 가까운 단추 맞추기, `handSaid` 말로 켜고 끄기), mission 못 받은 까닭 `coachMission`(d903). `--hand`로 만듦(CAMERA 권한). **되돌릴 판 1.61은 `--no-hand`로 같이 만들어 파일로만 드림(app-releases에는 없음).** 은행 앱 경고가 뜨면 1.61을 깔고, 필요하면 app-releases에도 1.61을 올린다. 다음 판은 1.62부터. 찰스님 확인(12-27): 1.60 안내 뒤 "은행앱 잘 열려"(NH pay 포함 여부와 카메라 허용 전후는 못 들음). 서버 담당 전달(9b8c): 1.60을 써 보시고 "잘되는데"라고 하심 = 코치 창에서 카메라 됨. 미검증: 카메라를 허용한 뒤의 은행 앱.
- [x] **1.59 — 말풍선에서 바로 시키기(mission)·소리** (연락 창구 0309) — `CoachJarvis.mission/soundJs`, `CoachService.mission/runMission`, `CoachJarvisWeb.quiet`, 이름이 같은 결과 줄 고르기. 단위 1922·창 98(안드로이드 14·15)·진짜 크롬 27·화면 부품 111·selftest 138, 가짜 기아 앱 끝까지, 예전 기능 전부 1.58과 같음. 실제 폰은 미확인: 진짜 기아 앱, 말풍선 소리, 꾹 눌러 업데이트.
- [x] **1.58 — 떠 있는 답 창·위치·꾹 눌러 업데이트** (연락 창구 ba18·fc02 + 찰스님 부탁) — `CoachFloat`·`CoachFloatActivity`·`CoachEar`·`CoachJarvisGo`·`UpdateActivity`, 빌드에 `--location`(기억됨). 단위 1899·창 90(안드로이드 14·15)·진짜 크롬 19·화면 부품 111·selftest 138, 가짜 폰 예전 기능 전부 1.57과 같음. 실제 폰은 미확인: 떠 있는 창·자판 비키기·위치·설치 확인 창 생략. 기다리는 것: 찰스님 폰 결과.
- [x] **1.57 — 리뷰 읽기 다듬기** (연락 창구 4ec9의 1~3, 찰스님 승인) — 칸마다 2,000자·화면 16,000자(읽는 일만), 리뷰·끝까지 읽기는 '전에 한 대로' 안 씀·숫자만 있는 칸 기억 안 함, 못 찾으면 '🔎 못 찾았어요'. 가짜 폰 `read-epic`·`read-goods`·`read-lack`에서 1.56의 실패를 먼저 되풀이해 보고 고침. 단위 1858, 나머지 옛 시험 모두 1.56과 같음. 실제 폰 미확인. 남은 물음: `checked`를 nodes에 실을지(찰스님 결정).
- [x] **1.56 — 🗣 자비스에게 묻기** (연락 창구 7c8e, 찰스님 요청) — 얼굴 두 번 누르기·보라색 단추 → 투명 창에서 듣고 PC `/coach` 화면에 답. 새 파일 `CoachJarvis`(판단)·`CoachJarvisWeb`(웹뷰 보관·막기)·`CoachJarvisActivity`(창·듣기). 🎙 시키기 창은 안 바꿈. 확인: 단위 1791, 화면 부품 111(SDK 36·33), 창 21개씩(안드로이드 14·15 Robolectric), 크롬 11, 옛 기능 전부 1.55와 같음. **실제 폰·실제 서버의 `/coach`(그때 GitHub 에 아직 없었음)는 미확인.** 서버를 다시 켜서 상태 답에 `jarvis_bubble`이 나와야 단추가 보인다. 남은 연락 창구 글(찰스님 결정 필요): 2ba3(캐치테이블 빈자리 카드).
- [x] **1.55 — 긴 화면 끝까지 읽기 + /plan 한글 문단 400자** (연락 창구 ab2c·3448, 찰스님 승인) — 가짜 폰 `read…`(긴 리뷰 화면)로 1.54를 먼저 재 보니 넘기기는 안 멈추고 맨 아래에서 `/plan`도 한 번 더 불렀지만, '읽어 줘·요약'이 든 말은 폰이 세 쪽만 읽고 먼저 답했고, 답 속 '어려워요'를 실패로 보았고, 움직이는 광고가 있으면 맨 아래에서 빈 글을 보냈다 → 셋 다 고침. 한 칸에 400자가 넘는 글(약관 전체가 한 칸인 앱)은 뒤가 잘린다. 실제 폰은 미확인.
- [x] **1.54 — 팔로워 목록까지 가는 길은 배움** (기록 12-26 08:57) — 팔로우 단추를 누르는 부분만 빼고 저장. 여러 명 자동 팔로우는 만들지 않음. 가짜 폰 `mail-taughtigway`(-gone 그 계정이 목록에 없음). 실제 인스타그램은 미확인.
- [x] **1.53 — 배운 일을 시켜도 예약 이야기로 받던 것 고침** (기록 12-26 00:07) — 배운 일이 먼저, 누르기 전 글로 기억, "방금 보여 준 대로 해 줘", '응 예약 돼', 캐치테이블 광고 화면에서 되돌아오기. 팔로우·좋아요 자동은 하지 않음(자비스 규칙 4). 가짜 폰 `mail-taught`·`mail-taughtig`에서 1.52의 실패를 똑같이 만든 뒤 고침, `ct-…-promo`·`promo2`는 새로 만든 상황. 실제 폰의 보여 주기는 미확인.
- [x] **1.52 — '나와의 채팅'을 또 못 찾은 것 고침** (기록 12-25 20:24) — '친구 / 소식' 나뉜 친구 탭, '안 보임' 칸에 싸인 방, "열었어 보내 봐", 옆 사람에게 한 말. 가짜 폰 `news`·`newson`·`veil`·`halt`에서 1.51의 실패를 똑같이 만든 뒤 고침. 실제 카톡은 미확인. 또 못 알아보면 기록의 '열어 주신 화면에서 방을 못 알아봄 — …' 줄을 볼 것.
- [x] **1.51 — 외국어 글 400자, 말풍선 닫음 알림, 긴 번역 끝까지** (찰스님 승인, 연락 창구 0694·9a87) — `CoachPolicy.longer`, `CoachService.closedTip/roomy`. 시험 `v151()` + 화면 부품 시험 13개 추가. 실제 폰의 스크롤은 미확인.
- [x] **1.50 — '나와의 채팅'을 네 단계로 찾기** (찰스님 기록 2026-12-25 15:57, 1.49에서 실패) — `CoachService.openSelf/selfByProfile/openMine/askSelf`, `CoachKakao.shape`. 시험 `v150()`. 실제 카톡에서 막히면 기록의 '○번째 줄을 열었는데 …' 줄에 화면의 단추 말이 남으니 그걸 보고 고칠 것.
- [x] **1.49 — 카톡 보내기를 폰이 직접, '○○ 안내해 줘', 끊긴 답** (찰스님 기록 2026-12-25) — `CoachKakao.java`, `CoachService.kakaoDirect/kakaoSendLoop/openSelf/alertGone`, 카드 'who'. 시험 `v149()` + 가짜 카톡. 실제 카톡의 '친구' 탭·내 프로필·'나와의 채팅' 글은 폰에서 미확인.
- [x] **1.48 — 카카오맵 길안내** (찰스님 "내 자비스에 카카오 api 정보 있으니까 …") — `CoachRoute.java`, `CoachService.routeSaid/goRoute/navigate/findPlace`, 카드 'route'. 좌표는 PC `/api/route/lookup`(있던 API), 카카오 키는 PC에만. 시험 `v148()` + 가짜 카카오맵. 실제 카카오맵의 단추 글('안내 시작')과 출발지를 비웠을 때의 동작은 폰에서 미확인. PC에 `candidates`(같은 이름의 지점 목록)를 부탁함(연락 창구).
- [x] **1.47 — 네이버 예약 화면에서 맴돌던 것, 예약 상품 고르기** (찰스님 기록 00:12:27~59) — 읽힌 방법을 계속 쓰기, 제자리걸음 막기, '예약' 탭의 상품(선결제·인원·날짜) 읽고 고르기·여쭙기, 기록 접기. 찰스님: "거민을 많이해서 이번에 업그레이드해 절대 기능 후퇴없이". **가짜 폰에서만 확인.** 기록의 앞이 잘려 시키신 말과 코치 버전은 모름. 상품 이름이 실제로 어떤 칸으로 읽히는지는 추정(24자 넘는 글은 기록에 안 남음).
- [x] **1.46 — '내일모레'·'문정점이야' 알아듣기** (찰스님 기록 23:54~23:56, 코치 1.45) — 날짜·시간·인원의 여러 말, 말끝, 이름 바로잡기, 네이버 검색 막대의 '닫기'. 찰스님: "기존기능후퇴는안돼 업그레이드만". **가짜 폰에서만 확인.** 1.45의 좁은 예약 창 고침은 이 기록에서 예약 창까지 가지 못해 실제 폰에서 아직 못 봄.
- [x] **1.45 — 펼친 폰의 좁은 예약 창** (찰스님 영상·기록 23:16~23:20, 코치 1.44) — 창 밖에 가려진 6시를 누르던 것(1.44를 가짜 폰 `wing`에서 돌려 같은 자리에서 막히는 것 확인 후 고침), 안 읽히는 시간표는 바로 사진, 사진으로 고른 뒤의 신청서 알아보기, 말 알아듣기 네 가지. **가짜 폰에서만 확인.** 다음 기록에서 볼 것: `시간 더 보기 (N개 봄)`의 N이 5~6인지, `시간표가 안 읽히다가 … 나옴`, 첫 신청서.
- [x] **1.44 — 네이버 예약 창·예약 신청·메일 읽기** (찰스님 영상·기록 21:08~22:29, "왜 네이버 예약하려다 다와서 캐치테이블로 넘어가?") — 안 읽히는 네이버 예약 창은 새로 읽기 → 사진으로 고르기, '예약 신청' 창 → 신청서로 이어 가기, 누른 뒤 글이 옛 화면이면 사진만, 화면 읽고 답하기(CoachRead), 취소 사유, 마지막 단추는 늘 확인 카드. **가짜 폰에서만 확인** — 다음 기록에서 볼 것: `[화면] 예약 창이 읽힘 (…)`이 어느 길로 읽혔는지, `누른 뒤 신청서가 나옴`, `화면 읽고 답하기`.
- [x] **1.44 — 추천해서 예약** (찰스님 "고깃집이든 너가 추천해서 예약해달라고 하면 못하네?") — 1.43 다음에 바로 할 일
  - 설계: 새 클래스 `CoachFind`(이름 `CoachPick`은 이미 있음)가 캐치테이블 목록(검색 주소에 `&date=yyMMdd&time=HHmm&personCount=N&isInitialDate=0`)을 읽어 별점·업종·빈 시간으로 고름 → `bookLoop` 의 후보(`r.places`)로. 못 찾으면 지금처럼 PC 에 물음
  - 말 읽기: '고짓집'→고깃집, '다른데로'·'너가알아서'·'갈만한' 은 가게 이름이 아님, 돼지갈비집은 음식. '예약 취소하고 … 예약해 줘'는 취소 뒤 이어서 예약. 앞에서 말한 지역을 이어 씀
  - 취소 사유(라디오)가 폰 누르기로 안 골라져 10초 기다린 것, 막 예약한 뒤 목록의 카드가 안 열려 8초 잃은 것
- [x] **1.43 — 시간 줄을 넘기다 뒤로 가지던 것 + 제안 빠르게** (찰스님 2026-12-23 영상·기록 21:07~21:09)
  - 까닭: 화면 끝에 걸친 마지막 시간 칸에서 밀기 시작 → 안드로이드 뒤로 가기 → 예약 창이 닫히고 "6시는 자리가 없어요"라고 잘못 답함. 1.42 를 가짜 폰(`ct-yes-row`)에서 돌려 똑같이 재현한 뒤 고침
  - 고친 것: `CoachStep.inner/cut`, `CoachService.rowScroll/eyePeople`, `CoachBox.filled`, 열린 창의 앱부터 이어서, '도곡본점' 검색어. 제안은 글·사진을 한꺼번에 물어 먼저 온 답부터, 앱 이름으로 시작하는 부탁은 그 앱부터 엶(`CoachMemo.into`)
  - 가짜 폰 모드: `row`(긴 인원·시간 줄), `row-full`(6시만 없음), `row-frozen`(손가락으로 안 넘어감), `slip`(옆 인원이 눌림)
  - 시험: 단위 1331·35·282·53·25, 화면 부품 73(SDK 36·33), 자체 점검 137, 예약·취소·파일·사진 판단 그대로
  - **미검증(실기)**: 실제 폰에서 시간 줄이 넘어가는지
- [x] **1.42 — 신청서의 빈 필수 칸(베이비체어)** — 실제 폰에서 확인됨 (예약 16초, 취소 29초) (찰스님 2026-12-23: "하" + 기록 17:22~20:33, "베이비체어 필수동의쪽에서 못했어 그럴때 화면보고 알아서 판단하게 하려고 업그레이드 한거아니야??")
  - 까닭: **1.36 에서 만든 후퇴**. 뒤에 깔린 가게 화면의 SNS 링크가 같은 줄에 겹쳐 읽혀, 이름 없는 '[필수] 베이비체어…' 칸을 링크로 보고 건너뜀. 캐치테이블은 빠진 칸이 있으면 말없이 그 자리로 화면만 올림 → 두 번 눌러도 신청 안 됨. 가짜 신청서 `ct-yes-behind` 에서 1.41 이 같은 순서로 막힘
  - 고친 것: `CoachStep.boxText/mustName/wantEyes/merge/slid/place/stuck`, `CoachBox`(그림에서 체크 칸 찾기), `CoachService.eyeForm/eyeTick/afterPress`, `CoachCam` 의 부분 그림, `CoachCancel.empty`. 신청서 그림은 폰 안에서만 보고 버림 (PC·AI 로 안 보냄)
  - 가짜 신청서 모드: `behind`, `nobox`(칸이 글로 안 읽힘), `unsaid`('[필수]' 글이 없음), `skip`/`skip2`(누르기가 사라짐)
  - 시험: 단위 1317·35·282·53·25, 화면 부품 73(SDK 36·33), 예약·취소·파일·사진 판단 모두 그대로
  - **미검증(실기)**: 실제 캐치테이블에서 신청이 끝까지 되는지. 또 막히면 기록의 `[화면] 첫 화면 신청서`·`[사진]`·`신청서 체크` 줄(👁 표시)을 볼 것
- [x] **1.41 — 승인받고 스스로 멈추던 것** (찰스님 2026-12-23: "너 일부러 안 고치는 거야? 왜 계속 안 되는 거야?" + 기록 17:19~20:06. 17:22 의 파일 0/4 와 19:31 의 예약은 1.39 때 기록이고, 1.40 의 실패는 20:06:12 하나)
  - 기록: 가게·인원·시간·신청서·승인까지 15초에 다 하고, 승인 뒤 첫 약관을 손가락으로 누르는 순간 '■ 멈췄어요'. 그 자리에서 `planStop` 이 켜지는 길은 말풍선의 ■ 멈추기뿐
  - 까닭 후보 둘 다 화면 부품 시험에서 1.40 으로 재현: ① 말풍선의 '손짓이 지나가게'(FLAG_NOT_TOUCHABLE)가 다음 화면을 그릴 때에야 먹는데 바로 눌러 제 ■ 멈추기에 닿음 ② 승인 단추 자리에 바로 ■ 멈추기가 생겨 두 번 누르면 멈춤. 실제로 어느 쪽이었는지는 옛 기록으로 알 수 없음
  - 고친 것: `CoachHand`(판단), `CoachService.gesture(g, x, y)`(그 자리를 가린 창만 지나가게 하고 0.09초 기다림, 제 창에 닿으면 무시하고 다시), `letThrough/touchAgain/ownHand/doubled/stopBy`, 목록 밀기는 말풍선에 안 가린 자리로. 멈추면 `[멈춤]` 줄에 누가 멈췄는지 남음
  - 같이: 카드가 뜬 지 0.45초 안에 눌린 승인은 세지 않음, `no_private_model` 알아듣기, 대화 앱 화면은 사진을 안 찍음(PC 도 버림)
  - 시험: 단위 1297·35·282·53·25, 화면 부품 73(SDK 36·33 — 가짜 창 관리자가 창 속성을 0.04초 늦게 먹임)
  - 1.41 출시: `app-releases`에 코드 41 게시(올라간 파일이 같은지 확인), selftest 137/137, APK 보냄. 시간은 1.40 과 같음(예약 18초, 파일 17·26초, 취소 7·12초). 가짜 폰은 서비스를 초기화 없이 만드니(`allocateInstance`) 새 필드는 초기값 없이도 되게 할 것
  - **미검증(실기)**: 실제 폰에서 끝까지 되는지. 또 멈추면 기록의 `[멈춤]` 줄을 볼 것
- [x] **1.40 — 말이 끝날 때까지 듣기 + '예약' 말 없이도 예약 + 긴 파일 목록** (찰스님 2026-12-23: "말하고있으면 중간에 말을 끊어버려" + 기록 17:10~19:32)
  - 말 끊김: 폰 인식기의 첫 결과를 바로 시키던 것 → `CoachTurn`(말끝을 보고 0.9/1.8/3초, 설정 `turn_pace`), 인식기를 다시 켜며 `CallAudio.ListenMerge`로 이음, ▶ 바로 시키기
  - '내일 1시에 내 명 문정갈비' → `CoachBook.implied/hear/onlyWhen/joins`, 되물음의 '네 명'에서 '네'가 지워지던 것(`CoachTalk.core`)
  - 파일 678개에서 0개: 큰 제목 줄이 펴진 화면에서 제목 줄을 밀던 것 (가짜 폰 `run.sh mid-head-upper 70 4` 에서 1.39 가 같은 기록을 냄 — 원인은 추정). `scrollList`(파일 줄 위에서만 밀고 끝에서 멈춤, 겹치는 줄 확인), `reopenFolder`
  - 시험: 단위 1286·35·282·53·25, 화면 부품 64(SDK 36·33), 678개 목록 119쪽 87초에 모두 읽고 4/4, 예약·취소·일반·그림은 1.39 와 시간 같음
  - **미검증(실기)**: 실제 폰의 음성 인식이 어떻게 끊는지(기록의 `듣기` 줄), 파일 고르기가 실제 폰에서 되는지
- [x] **PC 재시작됨 (2026-12-23 20:05)**: `chat_no_external_ai=true` 가 켜짐(연락 창구 `20261223-200829-server-12a8`). 카톡·문자 ✨·🎙·요약이 다시 된다
  - 우리 쪽 부탁 `20261223-200229-app-d199`: 답 못 할 때의 `reason`을 `no_model_private`·`done:false`로 (1.39·1.40 은 `no_private_model`+`done:true`를 '다 했다'로 읽는다)
- 1.40 출시: `app-releases`에 코드 40 게시(다시 열어 같은지 확인), selftest 137/137, APK 보냄
- [ ] **찰스님께 여쭐 것**: 예약 신청서(이름·전화번호가 보이는 화면)가 안 읽힐 때 사진으로 봐도 되는지 — 지금은 안 찍고 직접 눌러 달라고 부탁한다.
- [x] **1.37 — 신청서가 0칸으로 읽혀도 예약을 끝까지** (찰스님 2026-12-23 17:11: "아니 진짜 똑같은걸로 몇번을 요청하는거야 … 이거 예약하나 하는게 그렇게 어려운거야?" + 화면·기록 17:10, 코치 1.36)
  - 기록: 가게·인원·시간·확인까지 10초, 신청서를 네 번 내려 본 뒤 17:10:31 부터 '글·칸 0' → 1.36 은 바로 포기. 까닭은 아직 확실하지 않음 (낡은 보관분 / 위에 뜬 빈 창 / '안 보임'으로 잘못 표시 / 잠시 빈 화면) → 1.37 은 모두 대비하고 `windowLog()` 로 칸 수만 기록에 남김
  - 코드: `CoachService.cells/read/freshAgain/otherRoot/blind/anewOnce/bySearch/otherSoon`, `CoachStep.blank`, `CoachBook.BLIND_END·Req.blind·again`. 순서: 다시 읽기 → 다른 창 → '안 보임' 칸도 읽기 → 살짝 밀기 → 설정 다시 걸기 → 30초 직접 눌러 주시길 부탁하고 지켜봄 → 예약 목록에 없으면 가게를 새로 열어 한 번만 더
  - 가짜 폰: `book.sh "ct-yes-start-mute-hole<stale|blind|soft|veil|cap|held|nudge|dark>[@visit|sheet|tick|press]"`, `-hand`(직접 누름), `-sticky`(새로 열어도 안 읽힘)
  - 결과: 단위 1137·35·282·53·25, 화면 부품 44(SDK 36·33), selftest 137/137, 1.36 과 시간 비교 같음. 빌드 1.37(코드 37), `app-releases` 409dda1 게시, APK 보냄
  - 아직 모름: 실제 폰에서 0칸이 된 까닭 → 다음 기록의 `글이 하나도 안 읽힘`·`다시 읽힘` 줄을 볼 것
- [x] **1.36 — 예약 취소를 끝까지 + 영상의 예약 멈춤 + 처음 하는 일에서 포기하지 않기** (찰스님 2026-12-23: 영상(말 없음, 1.35 로 다시 예약하다 멈춤), "예약은 하는데 취소를못하네"+기록 12:50~12:54, "pc개발완료", "한번도 해본적없던걸 요청해도 할수있는 능력이 있는거야?")
  - 실기 기록에서 확인된 것: 1.35 는 12:52 에 예약을 **실제로 끝까지** 했다 (31초). 취소는 못 했고 찰스님이 직접 취소하심
  - 찾은 까닭: ① 기억한 주소로 열면 날짜·인원이 이미 골라져 있는데 또 눌러 6.5초씩 두 번 기다림(1.35 의 내 실수) ② '방문이 맞으신가요?' 창의 글 하나가 안 읽혀 창을 못 알아보고 PC 에 물음(22초) ③ 사이트가 가끔 4명을 골라도 2명으로 들고 있음(보기만 한 실제 사이트 7번 중 1번) ④ 취소: 예약 완료 창·'예약을 진행 중입니다' 덮개가 예약 목록을 가림(추정) ⑤ PC 모델이 지어낸 '전화 예약만 가능'을 사실로 저장 ⑥ 신청서에서 캐치테이블의 인스타그램 아이콘을 필수 칸으로 보고 누름
  - 고친 것: `CoachCancel`(새 파일: 예약 목록 → 그 예약 → 취소 → 사유 → 확인 카드 한 번 → 취소됐는지 확인, 수수료가 있으면 멈춤), `CoachStep`(먼저 확인하고 바뀐 것만 누름, `shake` 옆 숫자를 눌렀다 되돌아오기, 안 열리는 가게는 한 번 눌러 달라고), `CoachThink`(안 먹는 단추: 조금 길게 → 왼쪽·오른쪽 → 바깥 칸 → 가운데로 → 한 번 눌러 달라고 하고 이어서), `CoachMemo`(된 방법까지 기억), PC 새 답(`reason`·여러 동작·자판의 검색), 웹 앱에서 보여 주기 안내
  - 시험: CoachTests 1134 · 화면 부품 44(안드로이드 36·33) · 가짜 폰 `run.sh book/goal/undo/ui/파일` (취소 모드는 `undo`)
  - 마지막에 찾은 것: 답을 기다리는 사이 목록이 더 불러와지면 다시 물어 3초 느려지던 것 → 누를 칸이 제자리면 바로 누름(`stillThere`, 14.3초 → 11.3초)
  - 결과: selftest 137/137, 빌드 1.36(코드 36, 매니페스트는 버전 줄만 다름), `app-releases` d29496b 에 게시하고 올라간 파일을 다시 열어 같은지 확인, 찰스님께 APK 보냄, PC 쪽에 답장 `20261223-170220-app-2deb` (질문: 카톡 화면 글도 OpenRouter 로 가는지)
  - **미검증(실기)**: 예약 취소 전체, '방문이 맞으신가요?' 창, 안 눌리는 단추의 방법들, PC 의 `reason` 답. 🧾 기록에서 볼 줄: `결과:`(취소는 done·gone·fee·stuck), `다른 방법`, `[PC] … 초`
  - 모르는 채 남은 것: 12:53 에 예약 카드가 왜 안 열렸는지(덮개로 추정), Orca 앱에서 보기만 부탁했는데 PC 계획이 '워크트리로 돌아가기'를 누른 일
