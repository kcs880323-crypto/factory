# 자비스 코치 (모바일 라이브 코치) 직접 만들기

안드로이드 폰 화면 위에 작은 얼굴 버블을 띄우는 앱입니다. 이 앱은 보고 있는 앱에 맞는 팁을 주고, 말이나 글로 시킨 일(앱 열기·누르기·입력)을 대신 합니다.
이 문서만 따라 하면 **내 웹사이트(서버)와 내 폰**으로 같은 코치를 만들 수 있습니다.
APK는 이 저장소의 `jarvis-url-app` 스킬(`scripts/url_app.py`)이 Gradle 없이 만듭니다.

> 이 문서의 기준은 코치 1.22입니다. 기능이 바뀌면 이 문서와 `SKILL.md`의 `--coach` 항목을 같이 고칩니다.

---

## 1. 무엇을 하나

| 기능 | 어디서 처리 | 설명 |
|---|---|---|
| 얼굴 버블 | 폰 | 접근성 오버레이로 띄웁니다. '다른 앱 위에 표시' 권한은 쓰지 않습니다. 끌어서 옮기고, 누르면 말풍선이 열리고, 길게 누르면 코치가 꺼집니다. |
| 자동 팁 | 서버 | 화면이 바뀌고 잠잠해지면(최소 12초 간격) 앱 이름·제목·화면 글자(최대 60개)를 보냅니다. 서버가 팁을 돌려주면 글자 말풍선으로 보여 줍니다. 자동 음성은 없고 🔊 듣기를 누를 때만 읽습니다. |
| ✨ 지금 봐줘 | 서버 | 자동 팁과 같은 일을 지금 바로 합니다. |
| 🎙 시키기 | 서버 + 폰 | 말이나 글로 시킨 일을 서버가 동작 목록으로 바꾸고, 폰이 차례로 실행합니다. 최대 10번 주고받습니다. |
| ▶ 이대로 해 줘 | 서버 + 폰 | 팁에 할 일이 적혀 있으면 그대로 실행합니다. |
| 카톡 보내기·채팅방 요약 | 서버 + 폰 | 말로 직접 시킨 카톡만 합니다. 보내기 전에는 반드시 확인 카드를 띄웁니다. 채팅방 별명도 지정할 수 있습니다(예: '와이프'). |
| 사진 정리 | **폰만** | 캡처 사진과 중복 사진을 고릅니다. 지우는 건 안드로이드 휴지통 확인 창에서 사용자가 허용할 때만 합니다. |
| 파일 정리 | **폰만** | 내 파일에서 옛 버전 APK와 복사본을 골라 휴지통으로 옮깁니다. '사진 제외'라고 말할 수도 있습니다. |
| 홈 화면 앱 폴더 정리 | **폰만** | '○○ 앱 업무 폴더에 넣어 줘', '알아서 넣어 줘', '홈 화면 앱 폴더별로 정리해 줘'를 처리합니다. 전체 정리는 확인 카드를 먼저 보여 줍니다. 읽은 폴더 안 앱 이름은 7일 동안 기억합니다. |
| 📘 학습시키기 | **폰만** | 사용자가 직접 하는 걸 한 번 보여 주면 그 방법을 기억했다가 다음에 씁니다. 입력한 글자와 비밀번호 칸은 기록하지 않습니다. |
| 🧾 기록 보기 | **폰만** | 어디서 왜 막혔는지 보여 줍니다(`coach_log.txt`, 600줄). 입력한 글자는 글자 수만 남깁니다. |
| 🔁 이어서 대화 | 폰 | 일이 끝나면 아래 '듣는 중' 막대로 다시 듣습니다. |

## 2. 구조

```
┌──────────── 폰: '내 코치' 앱 (url_app.py build --coach) ────────────┐
│ 접근성 서비스(CoachService) ─ 얼굴 버블·말풍선·확인 카드                 │
│   ├ CoachPolicy: 안전선 (금융 앱 차단·비밀번호 칸·위험 버튼)               │
│   ├ 폰 안에서만: 사진·파일·앱 폴더 정리, 학습, 기록                         │
│   └ CoachApi ─ 로그인 쿠키 + Origin 머리글로 POST ───────────────┐      │
│ 코치 설정 화면(CoachSettingsActivity) · 시키기 창(CoachAskActivity)  │      │
└───────────────────────────────────────────────────────┼──────┘
                                                        ▼
                         내 사이트(서버): /api/mobile_coach/analyze · /command · /plan
                         (LLM을 부르는 곳. 로그인한 사용자만 받습니다)
```

- 앱 안의 웹뷰는 내 사이트를 엽니다. 그 사이트에 한 번 로그인하면 코치도 같은 쿠키로 서버를 부릅니다.
- 서버는 직접 만듭니다(3번의 약속만 지키면 어떤 언어든 됩니다). 서버가 없으면 폰 안에서만 하는 기능(사진·파일·폴더 정리, 학습, 기록)만 됩니다.

## 3. 서버 API 약속 (내 사이트에 만들 것)

공통 규칙:
- 모두 `POST`, `Content-Type: application/json`입니다.
- 앱은 사이트 로그인 쿠키와 `Origin: <사이트 주소>`를 붙여 보냅니다.
- **로그인이 안 됐으면 401**을 돌려줍니다. 그러면 폰이 "🔑 로그인이 필요해요"를 띄웁니다.
- 다른 출처에서 온 요청은 403으로 막습니다(CSRF 방어).
- 폰이 이미 금융 앱과 비밀번호를 거른 뒤 보내지만, **서버도 한 번 더 거르세요.** 민감한 화면이면 `state: "private"`를 돌려줍니다.

### 3-1. `/api/mobile_coach/analyze`: 자동 팁·✨ 지금 봐줘

요청:
```json
{
  "package": "com.coupang.mobile", "app_name": "쿠팡", "screen_title": "장바구니",
  "nodes": [
    {"id": "n3", "text": "구매하기", "desc": "", "cls": "Button",
     "clickable": true, "editable": false, "is_password": false, "bounds": [40, 1800, 1040, 1920]}
  ],
  "manual": false, "question": "", "cooldown_sec": 60
}
```
- `nodes`는 최대 60개입니다. 누르거나 쓸 수 있는 칸이 먼저 오고, 화면 순서를 따릅니다.
- 글자는 80자까지 보냅니다. 비밀번호 칸은 빈 글자로 보내고, 12자리가 넘는 숫자(카드·계좌 번호)는 `[숫자]`로 바꿉니다.

답:
```json
{"state": "tip", "tip": {"title": "쿠폰 먼저", "tip": "장바구니 위 '쿠폰 받기'를 먼저 누르면 할인돼요.", "action": "쿠폰 받기 누르기"}}
```
- `state`는 `tip` · `no_tip` · `private`(보호 화면) · `disabled`(서버에서 코치 꺼 둠) 중 하나입니다.
- 길이 제한은 title 40자, tip 300자, action 80자입니다. action이 있으면 [▶ 이대로 해 줘] 단추가 뜹니다.

### 3-2. `/api/mobile_coach/command`: 시킨 말 읽기

요청: `{"text": "쿠팡 열어서 장바구니 보여 줘", "history": [...], "learned": [...]}`

답:
```json
{"matched": true, "command": {
  "kind": "open_app", "package": "com.coupang.mobile", "app_name": "쿠팡",
  "goal": "쿠팡 장바구니 화면 열기", "say": "쿠팡을 열게요",
  "explicit_command": true, "confirm_required": false, "blocked": false,
  "initial_actions": [{"type": "open_app", "package": "com.coupang.mobile"}]
}}
```
- 카톡을 보낼 때는 `"kind": "kakao_send"`에 `recipient`(채팅방)와 `message`를 넣고, 확인 카드에 보일 `confirm_summary`도 줍니다.
- 못 읽었으면 `{"matched": false}`를 돌려줍니다. 그러면 폰이 지금 화면을 목표로 3-3으로 넘어갑니다.

### 3-3. `/api/mobile_coach/plan`: 화면을 보고 다음 동작

요청:
```json
{"goal": "쿠팡 장바구니 화면 열기", "package": "...", "app_name": "...", "screen_title": "...",
 "nodes": [...], "step": 2, "explicit_command": true, "history": [...], "learned": ["(이 앱에서 배운 방법)"]}
```
- 이렇게 최대 10번 부릅니다.
- 같은 동작이 되풀이되면 `goal` 끝에 "다른 방법으로" 꼬리말이 붙어서 옵니다.
- 동작이 비어 있으면 `need_actions: true`로 한 번 더 부릅니다.

답:
```json
{"actions": [
   {"type": "click", "target_text": "장바구니", "target_id": "n12", "bounds": [900, 2200, 1040, 2330]},
   {"type": "wait", "ms": 1000}
 ],
 "say": "장바구니를 열었어요", "done": false}
```
- 동작 `type`(이 밖의 것은 버립니다): `click` · `long_click` · `scroll`(`direction` up/down/left/right) · `type_text`(`text`) · `back` · `home` · `open_app`(`package`·`app_name`) · `wait`(`ms`, 최대 5000) · `ask_user` · `done`
- 결제·송금·삭제·전송처럼 위험한 동작에는 `"confirm_required": true, "confirm_reason": "…"`를 붙입니다. 서버가 빠뜨려도 버튼 글자가 위험해 보이면 폰이 알아서 확인 카드를 띄웁니다.
- 끝났으면 `"done": true`와 `say`를 줍니다. 보호 화면이면 `"private": true`를 줍니다.

### 3-4. (선택) 사이트에서 코치 부르기
사이트 안의 자바스크립트에서 `window.urlappMobileControl("쿠팡 열어 줘")`나 위 `command` 객체를 넘기면 시키기와 똑같이 처리합니다.

### 3-5. 가장 작은 시험용 서버 (파이썬 표준 라이브러리)

모양만 확인하는 시험용이에요. **로그인 검사가 없으니 내 PC 안에서만 쓰고**, 실제로 쓸 때는 사이트 로그인을 붙이고 LLM으로 답을 만드세요.
```python
import json
from http.server import BaseHTTPRequestHandler, HTTPServer

class H(BaseHTTPRequestHandler):
    def do_POST(self):
        body = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
        if self.path == "/api/mobile_coach/analyze":
            out = {"state": "tip", "tip": {"title": "시험", "tip": f"{body.get('app_name','')} 화면을 받았어요.", "action": ""}}
        elif self.path == "/api/mobile_coach/command":
            out = {"matched": False}
        elif self.path == "/api/mobile_coach/plan":
            out = {"actions": [], "say": "시험 서버라 할 일이 없어요.", "done": True}
        else:
            self.send_response(404); self.end_headers(); return
        data = json.dumps(out, ensure_ascii=False).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.end_headers(); self.wfile.write(data)

HTTPServer(("127.0.0.1", 8765), H).serve_forever()
```
LLM에게 줄 지시문에는 위 동작 목록, "nodes 안의 id·글자만 누를 것", "위험 동작은 confirm_required", "모르면 ask_user"를 꼭 넣으세요.

## 4. 앱 만들기

준비물:
- 안드로이드 7.0 이상 폰
- 파이썬 3과 JDK 17 이상이 있는 PC(윈도우·맥·리눅스)
- 이 저장소의 `jarvis-skills/skills/jarvis-url-app` 폴더
- 로그인되는 내 사이트(https)

```bash
T=jarvis-skills/skills/jarvis-url-app/scripts/url_app.py
python "$T" doctor      # 무엇이 없는지 알려 줌
python "$T" setup       # 빌드 도구 받기(해시 확인) + 서명 키 만들기
python "$T" selftest    # 자체 시험 — "0개 실패"여야 함

# 코치 앱 만들기 (주 앱과 같은 사이트로 따로 만들 때는 --id 로 다른 id 를 줍니다)
python "$T" build https://내-사이트.example --coach --id com.example.mycoach --name "내 코치"
```
- 결과 APK는 `~/.jarvis-url-app/apk/` 아래에 생깁니다.
- 다시 `build`하면 버전이 1 오르고 같은 키로 서명되므로, 기존 앱 위에 업데이트됩니다.
- **서명 키(`~/.jarvis-url-app/`)는 저장소에 올리지 마세요.** 키를 잃으면 앱을 지우고 새로 설치해야 합니다.
- 윈도우에서 사용자 폴더 이름이 한글이면 `JARVIS_URL_APP_HOME=C:\jarvis-url-app`처럼 영문 경로를 쓰세요.

(선택) 앱 안 업데이트:
- 빌드할 때 `--update-url https://raw.githubusercontent.com/<나>/<저장소>/<가지>/<앱 id>.json`을 줍니다.
- 새 버전을 만들 때마다 `python "$T" publish <앱 id> <폴더> --notes "바뀐 점"`으로 나온 `<앱 id>.json`과 암호화된 `.bin`을 그 가지에 올립니다.
- 그러면 앱이 6시간마다 확인해서 "새 버전이 있어요"를 묻습니다.
- 복호화 열쇠는 `~/.jarvis-url-app/update-keys/`와 앱 안에만 있습니다. **열쇠는 올리지 마세요.**

## 5. 폰에 설치하고 켜기

1. **설치:** APK를 폰으로 옮겨(퀵 셰어·드라이브·메신저 '나와의 채팅') 누른 뒤, '출처를 알 수 없는 앱 설치'를 그 앱에만 허용하고 설치합니다. adb 같은 자동 설치는 쓰지 않습니다.
2. **로그인:** 앱을 열면 코치 설정 화면이 나옵니다. [🔑 로그인]을 눌러 내 사이트에 한 번 로그인합니다.
3. **접근성 켜기:** [접근성 켜기] → 설치된 앱 → '내 코치' → 사용을 켭니다.
   - '제한된 설정' 창이 뜨면 [앱 정보] → 오른쪽 위 ⋮ → '제한된 설정 허용'을 누른 뒤 다시 켭니다. 파일로 설치한 앱이라 안드로이드가 한 번 더 묻는 거예요.
4. 얼굴 버블이 뜨면 끝입니다. 마이크(🎙 시키기)와 사진 보기(사진 정리) 권한은 처음 쓸 때 묻습니다.

권한은 인터넷, 마이크, 사진 보기(안드로이드 12까지는 옛 저장소 읽기)뿐입니다. '다른 앱 위에 표시', 모든 앱 보기, 모든 파일, 위치, SMS 권한은 쓰지 않습니다.

## 6. 안전선 (폰이 먼저 지킵니다 — 고치지 마세요)

- **금융·은행·증권·간편결제·인증서·비밀번호 앱:** 자동 코칭과 말·채팅 제어를 모두 폰에서 100% 먼저 막습니다. 서버로는 0바이트를 보냅니다(`CoachPolicy.sensitive`).
- **비밀번호 칸(isPassword):** 글자를 비워서 보내고, 자동으로 입력하지 않습니다.
- **위험 버튼**(결제·구매·송금·이체·전송·보내기·삭제·탈퇴·결재·승인 등): 사용자가 확인 카드에서 [실행 허용]이나 [보내기 승인]을 직접 누를 때만 누릅니다. 90초 동안 안 누르면 취소합니다.
- **메신저(카톡·텔레그램·문자 등):** 평소 자동 보기에서는 읽지도 보내지도 않습니다. 말로 앱 이름이나 채팅방 별명을 넣어 직접 시킨 일만 합니다.
- **폰 안에서만 하는 일:** 사진·파일·폴더 정리, 학습, 기록은 서버로 보내지 않습니다. 파일 이름과 앱 이름은 서버에 보내는 대화 기록에도 넣지 않습니다.
- **사진 지우기:** 안드로이드 휴지통 확인 창을 거칩니다(30일 안에 되살릴 수 있음).

## 7. 말로 써 보기

- "쿠팡 열어서 장바구니 보여 줘"
- "와이프한테 카톡으로 '곧 도착' 보내 줘" — 확인 카드가 뜨고, 승인해야 보냅니다.
- "카톡 와이프 채팅방 요약해서 답장 초안 써 줘"
- "사진첩에서 캡처한 사진이랑 중복 사진 지워 줘"
- "내 파일에서 옛날 APK랑 복사본 지워 줘, 사진 제외"
- "BluegateV 업무 폴더에 넣어 줘" / "○○ 앱 알아서 폴더에 넣어 줘" / "홈 화면 앱 폴더별로 정리해 줘"
- 처음 하는 일이 막히면 [👀 보여 줄게요]나 📘 학습시키기로 한 번 보여 주세요. 다음부터는 그대로 따라 합니다.

## 8. 문제 해결

| 증상 | 확인할 것 |
|---|---|
| 얼굴이 안 떠요 | 접근성에서 '내 코치'가 켜져 있는지, 코치 설정의 '코치 켜기'가 켜져 있는지 보세요. '제한된 설정'에 막혔으면 5번의 3을 따라 하세요. |
| "🔑 로그인이 필요해요" | 서버가 401을 돌려준 거예요. 앱을 열어 사이트에 다시 로그인하세요. |
| "연결 안 됨 (403)" | 서버가 `Origin` 머리글을 받는지 보세요. 사이트 주소와 똑같아야 합니다. |
| 시키기가 같은 곳만 눌러요 | 🧾 기록 보기로 `[PC]`·`[길]` 줄을 보세요. 서버가 같은 동작을 되풀이해서 주는지 확인하고 LLM 지시문을 고칩니다. |
| 폴더 정리가 느려요 | 닫힌 폴더 안은 접근성으로 안 보여서, 처음 한 번은 하나씩 엽니다. 다음부터는 기억한 걸로 바로 합니다. 폴더를 크게 바꿨으면 "폴더 다시 살펴보고 …"라고 말하세요. |
| 은행 앱이 코치 때문에 안 열려요 | 일부 은행 앱은 켜져 있는 접근성 앱을 보고 막습니다. 은행 앱을 쓸 때만 코치 설정에서 잠깐 끄세요. |

## 9. 손볼 곳 (코드 지도)

| 파일 (`scripts/shell/`) | 내용 |
|---|---|
| `CoachPolicy.java` | 안전선, 서버 답 읽기, 명령 판별(사진·파일·폴더), 폴더 고르기 (안드로이드 없이 시험 가능) |
| `CoachService.java` | 접근성 서비스: 화면 읽기, 동작 실행, 말풍선, 폰 안 정리 기능 |
| `CoachAskActivity.java` | 🎙 시키기 창(아래 '듣는 중' 막대, 글로 쓰기) |
| `CoachSettingsActivity.java` | 코치 설정 화면(켜기, 접근성, 로그인, 카톡 별명, 배운 것) |
| `CoachApi.java` | 서버 호출(쿠키·Origin) |
| `CoachLog.java` | 🧾 기록(폰에만) |
| `test/CoachTests.java` | JVM 시험(약 316개) — 고치면 꼭 돌리세요 |

시험 돌리기(`scripts/shell`에서, `$TC`는 `url_app.py setup`이 받은 빌드 도구 폴더, `$JSON`은 org.json jar):
```bash
javac -encoding UTF-8 -cp "$JSON:$TC/android.jar:$TC/core-lambda-stubs.jar" -d out *.java test/CoachTests.java
java -cp "$JSON:out:$TC/android.jar" app.jarvis.urlapp.CoachTests
```
그다음 `python url_app.py selftest`로 실제 APK를 만들어 검사합니다(137개).

## 10. 아직 확인 못 한 것 (기기마다 다름)

- 홈 화면 앱(One UI 등)마다 폴더·[+ 앱 추가] 단추의 모양이 다릅니다. 폴더 안이 여러 쪽일 때 접근성 '앞으로 넘기기'가 되는지도 기기마다 달라요.
- 앱마다 화면 구조가 달라서, 처음 하는 일은 막힐 수 있습니다. 그럴 땐 📘 학습시키기로 한 번 보여 주세요.
- 일부 은행·보안 앱은 접근성 앱이 켜져 있으면 실행을 막습니다.
