#!/usr/bin/env python3
"""URL 하나를 안드로이드 앱(APK)으로 만든다 — Hermit 의 '라이트 앱'과 같은 방식.

  python url_app.py doctor              준비 상태 확인 (파이썬, 자바, 빌드 도구, 서명 키)
  python url_app.py setup               구글 공식 빌드 도구를 받아 해시를 확인하고 설치 (처음 한 번, 약 130MB 받음)
  python url_app.py build <URL> [옵션]   APK 만들기 (같은 URL 을 다시 만들면 버전이 올라가 '업데이트'로 설치된다)
  python url_app.py list                만든 앱 목록
  python url_app.py selftest            자체 시험 (빌드 도구가 있으면 실제 APK 까지 만들어 검사)

표준 라이브러리만 쓴다. 자바(JDK 17 이상)가 필요하다.
작업 폴더: ~/.jarvis-url-app (환경변수 JARVIS_URL_APP_HOME 으로 바꿀 수 있다)
  toolchain/  구글 빌드 도구 (aapt2, d8, apksigner, android.jar)
  signing/    서명 키 (urlapp.p12 + password.txt, 나만 읽게). 잃어버리면 같은 앱을 '업데이트'할 수 없다
  apps.json   만든 앱 목록과 버전
  apk/        만든 APK
"""
import argparse
import base64
import hashlib
import html.parser
import io
import json
import os
import re
import secrets
import shutil
import struct
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
SHELL_DIR = HERE / "shell"  # 안드로이드 껍데기 자바 코드 (MainActivity, WidgetProvider)
DOWNLOAD_JS = HERE / "shell" / "download.js"  # 페이지가 만든 파일(blob:) 받기 도우미. 앱마다 assets 로 들어간다
NOTIFY_JS = HERE / "shell" / "notify.js"  # --notify: 웹 알림(Notification)을 폰 알림으로 바꾸는 도우미
FEED_ROWS = 8  # --feed-widget: 위젯 줄 수 (서버 rows 의 앞 8줄)
FEED_SIZES_DEFAULT = [(4, 3), (4, 2), (2, 2), (4, 1)]  # --feed-sizes 기본 (1.51, 찰스님 "버스 위젯도 종류 다양하게")
LOCATION_JS = HERE / "shell" / "location.js"  # --location: window.urlappGetLocation (현재 위치 한 번)
SEAL_TOOL = HERE / "UrlAppSeal.java"  # --update-encrypt: 업데이트 파일 암호화 (AES-256-GCM)
HOTWORD_DIR = HERE / "hotword"  # --hotword: '하이 자비스' 호출어 엔진(VoskEngine)·채움말 (이 앱들에만 따로 들어간다)
MAVEN = "https://repo1.maven.org/maven2/"
HOTWORD_LIBS = (  # (Maven 경로, 크기, SHA-256): Vosk 안드로이드(Apache-2.0)와 그것이 쓰는 JNA(Apache-2.0/LGPL 이중)
    ("com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar", 13472638,
     "ab2f8b91ac8051561aa325546b35fed9a68b36b8121bac5c6fb927525c4adfad"),
    ("net/java/dev/jna/jna/5.18.1/jna-5.18.1.aar", 522677,
     "7f053e3ec99e14dd71259c82c1c8a02738d64a13c31226b2acc170f3060951e0"),
)
HOTWORD_ABIS = ("arm64-v8a", "armeabi-v7a")
# 폰이 '받기'를 누를 때 받는 음성 모델 (APK 에는 넣지 않는다). 받은 파일은 크기·SHA-256 이 맞을 때만 푼다.
HOTWORD_MODEL = {"model_url": "https://alphacephei.com/vosk/models/vosk-model-small-ko-0.22.zip",
                 "model_size": 86914329,
                 "model_sha256": "eea36124087fed26c59996a4761519458e3bd185e8ea9d9865ad8760c4a1d989",
                 "model_dir": "vosk-model-small-ko-0.22"}
# --watch: 워치(Wear OS) 앱 — 타일 + 음성 질문. 폰과 워치는 Google Play 서비스 Wearable(Data Layer)로만 주고받는다.
WATCH_DIR = HERE / "watch"          # 워치 앱 (WatchTile·WatchAskActivity·WatchListener …)
WATCHLINK_DIR = HERE / "watchlink"  # 폰 쪽 워치 연결 (GmsWatchLink·PhoneWatchService) — 이 앱들에만 따로
GMAVEN = "https://dl.google.com/dl/android/maven2/"
WATCH_MIN_SDK = 30                  # Wear OS 3 이상
GMS_LIBS = (  # (저장소, 경로, 크기, SHA-256) — Google Play 서비스 Wearable 과 그것이 쓰는 기본 묶음 (Android SDK 라이선스)
    (GMAVEN, "com/google/android/gms/play-services-wearable/20.0.1/play-services-wearable-20.0.1.aar", 588168,
     "41976c694586ef58b3e50fb858248fa7e39aa7dde70eaaa132fe75082eca39d4"),
    (GMAVEN, "com/google/android/gms/play-services-base/18.5.0/play-services-base-18.5.0.aar", 439602,
     "59a5c0c2da12311d75d965ce1f419498536b1a167fb28ff7dfc2dfd9cefa4157"),
    # basement 는 Wearable 20.0.1 의 POM 이 정한 18.9.0 (1.19 까지 18.4.0 이라 Feature(String,long,boolean) 이 없어 꺼졌다)
    (GMAVEN, "com/google/android/gms/play-services-basement/18.9.0/play-services-basement-18.9.0.aar", 439122,
     "c6ed7236b1b3ce0296b508a5c0a09108fd52d83559d35cad2639505cd04ab255"),
    (GMAVEN, "com/google/android/gms/play-services-tasks/18.2.0/play-services-tasks-18.2.0.aar", 80343,
     "7f2aaa8f502068eaf54356ca92aec04271d6e7c416c52c45c0d23440fcbd1654"),
    # Play 서비스가 실행 중에 쓰는 androidx 기본 부품. 처음(1.18)에 빠뜨려 연결하는 순간 앱이 꺼졌고
    # (GoogleApiManager 가 androidx.collection.ArraySet, Wearable 이 androidx.core.util.Preconditions — 2026-11-20 사용자 신고),
    # 1.19 는 core 1.0.0 이라 Play 서비스가 부르는 BuildCompat.isAtLeastU·V 가 없어 또 꺼졌다 (같은 날 사용자 신고: 폰 앱이 열자마자
    # 꺼지고 워치 타일이 검게만 보임). isAtLeastV 가 있는 첫 판 1.13.1 — 이 판은 Kotlin 으로 쓰여 kotlin-stdlib 도 같이 넣는다
    # (안드로이드 14 이상에서 isAtLeastV 가 kotlin.jvm.internal.Intrinsics 를 부른다)
    (GMAVEN, "androidx/core/core/1.13.1/core-1.13.1.aar", 1270406,
     "2c27de199535675005553066597a4b20fa1eea7c228ab4ef6b32b5fe39ca1f59"),
    (MAVEN, "org/jetbrains/kotlin/kotlin-stdlib/1.8.22/kotlin-stdlib-1.8.22.jar", 1670469,
     "03a5c3965cc37051128e64e46748e394b6bd4c97fa81c6de6fc72bfd44e3421b"),
    (GMAVEN, "androidx/collection/collection/1.0.0/collection-1.0.0.jar", 41692,
     "9c8d117b5c2bc120a1cdfeb857e05b495b16c36013570372a708f7827e3ac9f9"),
    (GMAVEN, "androidx/lifecycle/lifecycle-runtime/2.0.0/lifecycle-runtime-2.0.0.aar", 9164,
     "e4afc9e636183f6f3e0edf1cf46121a492ffd2c673075bb07f55c7a99dd43cfb"),
    (GMAVEN, "androidx/lifecycle/lifecycle-common/2.0.0/lifecycle-common-2.0.0.jar", 20306,
     "7bad7a188804adea6fa1f35d5ef99b705f20bd93ecadde484760ff86b535fefc"),
    (GMAVEN, "androidx/arch/core/core-common/2.0.0/core-common-2.0.0.jar", 11249,
     "4b80b337779b526e64b0ee0ca9e0df43b808344d145f8e9b1c42a134dac57ad8"),
    (GMAVEN, "androidx/versionedparcelable/versionedparcelable/1.1.1/versionedparcelable-1.1.1.aar", 31061,
     "57e8d93260d18d5b9007c9eed3c64ad159de90c8609ebfc74a347cbd514535a4"),
)
# 실행 중에 없어도 되는 클래스 (빠진 클래스 검사에서 봐준다): 활동(Activity)을 넘길 때만 쓰는 오류 대화상자(fragment·activity),
# 안드로이드 런타임 안에 있지만 SDK(android.jar)에는 없는 내부 클래스
# 표시(annotation)는 실행 중에 없으면 무시된다
ALLOWED_MISSING = ("androidx/fragment/", "androidx/activity/", "androidx/annotation/", "libcore/", "sun/misc/", "android/",
                   "dalvik/")
TILES_LIBS = (  # 워치 타일: Tiles 1.1 (Java 판, Apache-2.0) — 최신 Kotlin 판은 라이브러리가 30개가 넘어 이 빌드에 맞지 않는다
    (GMAVEN, "androidx/wear/tiles/tiles/1.1.0/tiles-1.1.0.aar", 213450,
     "d869b13f1b1cdccc1bb302fa965fbe7e4a609d018b7e4d08d75bdf490b440d6b"),
    (GMAVEN, "androidx/wear/tiles/tiles-proto/1.1.0/tiles-proto-1.1.0.jar", 1177293,
     "c4d24e70cb6e9c93ae6c54fb0ce038273ea4d6f8ee690a8fe2a5bf25908c52d0"),
    # 구글 저장소에서 2026-12 에 사라짐(404) → 같은 파일(해시 같음)을 Maven Central 에서
    (MAVEN, "com/google/guava/listenablefuture/1.0/listenablefuture-1.0.jar", 3149,
     "e4ad7607e5c0477c6f890ef26a49cb8d1bb4dffb650bab4502afee64644e3069"),
)
SPEECH_JS = HERE / "shell" / "speech.js"  # --mic: 웹 음성 기능을 폰의 음성 인식·읽어 주기로 대신하는 도우미
WIDGET_RUNNER = HERE / "shell" / "widget-runner.js"  # 위젯 스크립트를 감싸 페이지에서 돌리는 실행기
WIDGET_SLOT = "(/*__WIDGET_FN__*/ null)"
WIDGET_ROWS_SLOT = "/*__WIDGET_ROWS__*/4"
WIDGET_ROWS_RE = re.compile(r"^\s*//\s*urlapp:rows\s+(\d+)\s*$", re.M)
WIDGET_ALT_ROWS_RE = re.compile(r"^\s*//\s*urlapp:alt-rows\s+(\d+)\s*$", re.M)
WIDGET_ALT_ROWS_SLOT = "/*__WIDGET_ALT_ROWS__*/0"
# 두 번째 위젯을 넘겨 보는 목록으로 ("// urlapp:alt-scroll" — 줄이 많으면 손가락으로 스크롤, 최대 ALT_SCROLL_ROWS 줄)
# 과 크기별 ("// urlapp:alt-sizes 3x3,4x2" — 첫 크기가 기본, 나머지는 같은 내용의 다른 크기, 3개까지). 2026-11-28 '자비스 할 일'
WIDGET_ALT_SCROLL_RE = re.compile(r"^\s*//\s*urlapp:alt-scroll\s*$", re.M)
WIDGET_ALT_SIZES_RE = re.compile(r"^\s*//\s*urlapp:alt-sizes[ \t]+([^\n]+?)\s*$", re.M)
ALT_SCROLL_ROWS = 40  # 카드 목록: 할 일 30개 + 날짜 묶음 제목 줄
WIDGET_REFRESH_RE = re.compile(r"^\s*//\s*urlapp:refresh-min\s+(\d+)\s*$", re.M)
# 사이트를 열지 않는 새로고침 (뒤에 허락할 데이터 주소들, 빈칸으로) · 자동 새로고침 시간·요일 (2026-12-01 GA HUB 요금)
WIDGET_OFFLINE_RE = re.compile(r"^\s*//\s*urlapp:refresh-offline(?:[ \t]+([^\n]*?))?\s*$", re.M)
WIDGET_HOURS_RE = re.compile(r"^\s*//\s*urlapp:refresh-hours[ \t]+([^\n]+?)\s*$", re.M)
WIDGET_DAYS_RE = re.compile(r"^\s*//\s*urlapp:refresh-days[ \t]+([^\n]+?)\s*$", re.M)
DAY_NAMES = {"mon": 1, "tue": 2, "wed": 3, "thu": 4, "fri": 5, "sat": 6, "sun": 7,
             "월": 1, "화": 2, "수": 3, "목": 4, "금": 5, "토": 6, "일": 7}
WIDGET_LABEL_RE = re.compile(r"^\s*//\s*urlapp:(label|alt-label)[ \t]+(\S[^\n]*?)\s*$", re.M)
ICON_TOOL = HERE / "UrlAppIcon.java"
SHELL_CLASS = "app.jarvis.urlapp.MainActivity"
MIN_SDK = 24      # 안드로이드 7.0
TARGET_SDK = 36   # 안드로이드 16
MIN_JAVA = 17

# 구글 공식 SDK 저장소의 파일. 크기와 SHA-1 은 구글의 저장소 목록(repository2-3.xml)에 적힌 값,
# SHA-256 은 2026-11-16 에 직접 받아 계산한 값이다. 하나라도 다르면 설치하지 않는다.
REPO = "https://dl.google.com/android/repository/"
TOOLCHAIN_ID = "bt36.1.0-android36r02"
BUILD_TOOLS = {
    "linux": ("build-tools_r36.1_linux.zip", 64195204, "936a0d6bd5ae3e2118a7567dddbc95ff67ed46e9",
              "a7b5889e4a79fcf3b0976bef40d401f4240fb1eed891d9d91169da1111e11d78"),
    "windows": ("build-tools_r36.1_windows.zip", 59366211, "95f048ae758dad90617975fe3f787f038b03338c",
                "23189d2d52b40a070a05e9cf7e497c9563f67fee76902e8fd3135ef29ef4dbeb"),
    "macosx": ("build-tools_r36.1_macosx.zip", 80527175, "d365b05ca1810ca92b428b92717865ad4188b5e1",
               "cc56be1d4ea95041f32f4ebf3a4f5c6b990c7749d706852395006b5654eb82ff"),
}
PLATFORM = ("platform-36_r02.zip", 65878410, "2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576",
            "37607369a28c5b640b3a7998868d45898ebcb777565a0e85f9acf36f29631d2e")

USER_AGENT = ("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) "
              "Chrome/130.0 Mobile Safari/537.36 JarvisUrlApp/1.0")
LETTER_PALETTE = ["#1A73E8", "#188038", "#D93025", "#E37400", "#9334E6", "#007B83", "#C5221F", "#3949AB"]
APP_ID_RE = re.compile(r"^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$")
JAVA_KEYWORDS = set("""abstract assert boolean break byte case catch char class const continue default do double
else enum extends final finally float for goto if implements import instanceof int interface long native new
package private protected public return short static strictfp super switch synchronized this throw throws
transient try void volatile while true false null""".split())


class Fail(Exception):
    """사용자에게 그대로 보여 줄 실패."""


def say(msg=""):
    print(msg, flush=True)


# ---------------------------------------------------------------- 경로

def home_dir():
    return Path(os.environ.get("JARVIS_URL_APP_HOME") or (Path.home() / ".jarvis-url-app")).expanduser()


def toolchain_dir(home):
    override = os.environ.get("JARVIS_URL_APP_TOOLCHAIN")
    return Path(override).expanduser() if override else home / "toolchain" / TOOLCHAIN_ID


def host_os():
    if sys.platform.startswith("win"):
        return "windows"
    if sys.platform == "darwin":
        return "macosx"
    return "linux"


def tool_paths(tc):
    exe = ".exe" if host_os() == "windows" else ""
    return {
        "aapt2": tc / ("aapt2" + exe),
        "d8": tc / "d8.jar",
        "apksigner": tc / "apksigner.jar",
        "lambda_stubs": tc / "core-lambda-stubs.jar",
        "android_jar": tc / "android.jar",
    }


def toolchain_ready(tc):
    return (tc / "READY.json").is_file() and all(p.is_file() for p in tool_paths(tc).values())


# ---------------------------------------------------------------- 자바

def find_java():
    """(java, javac, keytool) 경로. JAVA_HOME 이 있으면 그것을 먼저 쓴다."""
    exe = ".exe" if host_os() == "windows" else ""
    jh = os.environ.get("JAVA_HOME")
    if jh:
        b = Path(jh) / "bin"
        if (b / ("javac" + exe)).is_file():
            return str(b / ("java" + exe)), str(b / ("javac" + exe)), str(b / ("keytool" + exe))
    java, javac = shutil.which("java"), shutil.which("javac")
    if not java or not javac:
        return None
    keytool = shutil.which("keytool") or str(Path(java).parent / ("keytool" + exe))
    return java, javac, keytool


def java_major(cmd):
    try:
        r = subprocess.run([cmd, "-version"], capture_output=True, text=True, timeout=60)
    except (OSError, subprocess.TimeoutExpired):
        return None
    m = re.search(r'(?:version "|javac )(\d+)(?:\.(\d+))?', r.stderr + r.stdout)
    if not m:
        return None
    major = int(m.group(1))
    return int(m.group(2) or 0) if major == 1 else major


def require_java():
    j = find_java()
    if not j:
        raise Fail("자바(JDK)를 찾지 못했습니다. JDK 17 이상을 설치하세요 "
                   "(윈도우: winget install Microsoft.OpenJDK.21 / 맥: brew install openjdk@21 / "
                   "리눅스: apt install openjdk-21-jdk-headless). JRE 만으로는 안 됩니다 (javac 필요).")
    for cmd in j[:2]:
        v = java_major(cmd)
        if v is None or v < MIN_JAVA:
            raise Fail(f"{cmd} 의 버전이 {v} 입니다. JDK {MIN_JAVA} 이상이 필요합니다.")
    return j


def run(cmd, cwd, what, timeout=600, merge=False):
    """외부 도구 실행. 항상 작업 폴더(cwd)에서 절대 경로로 부른다. merge=True 면 표준 오류 출력도 돌려준다."""
    r = subprocess.run([str(c) for c in cmd], cwd=str(cwd), capture_output=True, text=True,
                       encoding="utf-8", errors="replace", timeout=timeout)
    if r.returncode != 0:
        tail = "\n".join(l for l in (r.stdout + "\n" + r.stderr).splitlines()
                         if l.strip() and not l.startswith("Picked up JAVA_TOOL_OPTIONS"))[-3000:]
        raise Fail(f"{what} 실패 (종료 코드 {r.returncode}):\n{tail}")
    return r.stdout + r.stderr if merge else r.stdout


# ---------------------------------------------------------------- 내려받기

def http_get(url, max_bytes, timeout=20):
    """(최종 주소, content-type, 바이트). http/https 만, max_bytes 를 넘으면 실패."""
    if urllib.parse.urlsplit(url).scheme not in ("http", "https"):
        raise Fail(f"http/https 주소만 받습니다: {url}")
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT, "Accept": "*/*"})
    with urllib.request.urlopen(req, timeout=timeout) as resp:
        data = resp.read(max_bytes + 1)
        if len(data) > max_bytes:
            raise Fail(f"너무 큽니다 (>{max_bytes} 바이트): {url}")
        return resp.geturl(), resp.headers.get("Content-Type", ""), data


def download_verified(name, size, sha1, sha256, dest_dir):
    dest = dest_dir / name
    url = REPO + name
    if dest.is_file() and dest.stat().st_size == size and file_hashes(dest) == (sha1, sha256):
        say(f"  이미 받아 둠: {name}")
        return dest
    say(f"  받는 중: {url} ({size / 1e6:.0f}MB)")
    tmp = dest.with_suffix(".part")
    req = urllib.request.Request(url, headers={"User-Agent": "JarvisUrlApp/1.0"})
    got, next_mark = 0, 0.25
    with urllib.request.urlopen(req, timeout=60) as resp, open(tmp, "wb") as f:
        while True:
            chunk = resp.read(1 << 20)
            if not chunk:
                break
            got += len(chunk)
            if got > size:
                break
            f.write(chunk)
            if got / size >= next_mark:
                say(f"    {int(next_mark * 100)}%")
                next_mark += 0.25
    if got != size or file_hashes(tmp) != (sha1, sha256):
        tmp.unlink(missing_ok=True)
        raise Fail(f"{name} 의 크기나 해시가 고정해 둔 값과 다릅니다. 설치하지 않았습니다 "
                   f"(구글이 파일을 바꿨거나 받는 도중 바뀌었습니다).")
    tmp.replace(dest)
    return dest


def file_hashes(path):
    h1, h2 = hashlib.sha1(), hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h1.update(chunk)
            h2.update(chunk)
    return h1.hexdigest(), h2.hexdigest()


def extract_member(zf, suffix, dest, depth=None):
    names = [n for n in zf.namelist() if n.endswith("/" + suffix)]
    if depth is not None:
        names = [n for n in names if n.count("/") == depth]
    if len(names) != 1:
        raise Fail(f"압축 파일 안에서 {suffix} 를 하나로 찾지 못했습니다 ({len(names)}개).")
    with zf.open(names[0]) as src, open(dest, "wb") as out:
        shutil.copyfileobj(src, out)


# ---------------------------------------------------------------- setup / doctor

def cmd_setup(args):
    home = home_dir()
    java, _, keytool = require_java()
    tc = toolchain_dir(home)
    home.mkdir(parents=True, exist_ok=True)
    try:
        os.chmod(home, 0o700)
    except OSError:
        pass
    if toolchain_ready(tc):
        say(f"빌드 도구: 이미 설치됨 ({tc})")
    else:
        if os.environ.get("JARVIS_URL_APP_TOOLCHAIN"):
            raise Fail("JARVIS_URL_APP_TOOLCHAIN 이 가리키는 폴더에 빌드 도구가 없습니다.")
        say("빌드 도구 설치 (구글 공식 SDK 저장소, 해시 확인)")
        dl = home / "downloads"
        dl.mkdir(exist_ok=True)
        bt = download_verified(*BUILD_TOOLS[host_os()], dl)
        pf = download_verified(*PLATFORM, dl)
        staging = Path(tempfile.mkdtemp(prefix="toolchain-", dir=home))
        p = tool_paths(staging)
        with zipfile.ZipFile(bt) as z:
            extract_member(z, p["aapt2"].name, p["aapt2"], depth=1)
            extract_member(z, "lib/d8.jar", p["d8"])
            extract_member(z, "lib/apksigner.jar", p["apksigner"])
            extract_member(z, "core-lambda-stubs.jar", p["lambda_stubs"], depth=1)
        with zipfile.ZipFile(pf) as z:
            extract_member(z, "android.jar", p["android_jar"], depth=1)
        if host_os() != "windows":
            os.chmod(p["aapt2"], 0o755)
        version = run([p["aapt2"], "version"], staging, "aapt2 실행 시험", merge=True).strip()
        (staging / "READY.json").write_text(json.dumps({
            "toolchain": TOOLCHAIN_ID, "os": host_os(), "aapt2": version,
            "installed_at": time.strftime("%Y-%m-%d %H:%M:%S")}, ensure_ascii=False), encoding="utf-8")
        if tc.exists():
            shutil.rmtree(tc)
        tc.parent.mkdir(parents=True, exist_ok=True)
        staging.replace(tc)
        for f in (bt, pf):
            f.unlink(missing_ok=True)  # 압축 파일은 지운다 (필요한 5개 파일만 남김)
        say(f"빌드 도구 설치 완료: {tc} ({version})")
    ensure_keystore(home, keytool)
    say("준비 끝. 이제 build <URL> 로 앱을 만들 수 있습니다.")
    return 0


def ensure_keystore(home, keytool):
    sd = home / "signing"
    ks, pw = sd / "urlapp.p12", sd / "password.txt"
    if ks.is_file() and pw.is_file():
        return ks, pw
    if ks.exists() or pw.exists():
        raise Fail(f"서명 키 폴더({sd})에 파일이 하나만 있습니다. 새로 만들면 기존 앱을 업데이트할 수 없게 되므로 "
                   "멈췄습니다. 백업에서 두 파일(urlapp.p12, password.txt)을 함께 되돌려 놓으세요.")
    sd.mkdir(parents=True, exist_ok=True)
    try:
        os.chmod(sd, 0o700)
    except OSError:
        pass
    fd = os.open(pw, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "w") as f:
        f.write(secrets.token_urlsafe(24))
    run([keytool, "-genkeypair", "-keystore", ks, "-storetype", "PKCS12", "-storepass:file", pw,
         "-alias", "urlapp", "-keyalg", "RSA", "-keysize", "3072", "-validity", "10950",
         "-dname", "CN=Jarvis URL App"], sd, "서명 키 만들기")
    try:
        os.chmod(ks, 0o600)
    except OSError:
        pass
    say(f"서명 키를 만들었습니다: {ks} (이 폴더를 백업해 두세요. 잃어버리면 만든 앱을 업데이트할 수 없습니다)")
    return ks, pw


def cmd_doctor(args):
    home = home_dir()
    ok = True
    say(f"파이썬 {sys.version.split()[0]} ({'OK' if sys.version_info >= (3, 9) else '3.9 이상 필요'})")
    ok &= sys.version_info >= (3, 9)
    j = find_java()
    if not j:
        say("자바(JDK): 없음 — JDK 17 이상 필요 (윈도우: winget install Microsoft.OpenJDK.21)")
        ok = False
    else:
        for cmd in j[:2]:
            v = java_major(cmd)
            good = v is not None and v >= MIN_JAVA
            ok &= good
            say(f"{Path(cmd).name}: {v} ({'OK' if good else f'{MIN_JAVA} 이상 필요'}) — {cmd}")
    tc = toolchain_dir(home)
    if toolchain_ready(tc):
        info = json.loads((tc / "READY.json").read_text(encoding="utf-8"))
        say(f"빌드 도구: OK ({info.get('aapt2', '')}, {tc})")
    else:
        say("빌드 도구: 없음 — setup 을 실행하세요 (약 130MB 받음)")
        ok = False
    sd = home / "signing"
    say(f"서명 키: {'OK' if (sd / 'urlapp.p12').is_file() else '없음 (setup 이 만든다)'} ({sd})")
    if host_os() == "windows" and not str(home).isascii():
        say("주의: 작업 폴더 경로에 한글 등 영문이 아닌 글자가 있습니다. aapt2 가 실패할 수 있으니 "
            "JARVIS_URL_APP_HOME=C:\\jarvis-url-app 처럼 영문 경로를 지정하세요.")
    say("준비 끝" if ok else "준비 안 됨")
    return 0 if ok else 1


# ---------------------------------------------------------------- 웹 페이지 읽기

class MetaParser(html.parser.HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.title, self._in_title = "", False
        self.meta = {}           # name/property -> content (처음 것)
        self.theme = []          # (media, content)
        self.links = []          # dict(rel, href, sizes, type)

    def handle_starttag(self, tag, attrs):
        a = {k.lower(): (v or "") for k, v in attrs}
        if tag == "title":
            self._in_title = True
        elif tag == "meta":
            key = (a.get("name") or a.get("property") or "").strip().lower()
            if key == "theme-color":
                self.theme.append((a.get("media", "").lower(), a.get("content", "")))
            elif key and key not in self.meta:
                self.meta[key] = a.get("content", "")
        elif tag == "link":
            rel = a.get("rel", "").lower().split()
            if rel and a.get("href"):
                self.links.append({"rel": rel, "href": a["href"], "sizes": a.get("sizes", ""),
                                   "type": a.get("type", "").lower()})

    def handle_endtag(self, tag):
        if tag == "title":
            self._in_title = False

    def handle_data(self, data):
        if self._in_title and len(self.title) < 300:
            self.title += data


def parse_css_color(s):
    """'#abc', '#aabbcc', '#aabbccdd', 'rgb(1,2,3)', 'white' 등 -> '#RRGGBB' 또는 None."""
    if not s:
        return None
    s = s.strip().lower()
    named = {"white": "#FFFFFF", "black": "#000000", "red": "#FF0000", "blue": "#0000FF", "green": "#008000"}
    if s in named:
        return named[s]
    m = re.fullmatch(r"#([0-9a-f]{3,4})", s)
    if m:
        return "#" + "".join(c * 2 for c in m.group(1)[:3]).upper()
    m = re.fullmatch(r"#([0-9a-f]{6})(?:[0-9a-f]{2})?", s)
    if m:
        return "#" + m.group(1).upper()
    m = re.fullmatch(r"rgba?\(\s*(\d{1,3})[\s,]+(\d{1,3})[\s,]+(\d{1,3})(?:[\s,/]+[\d.%]+)?\s*\)", s)
    if m and all(int(x) <= 255 for x in m.groups()):
        return "#%02X%02X%02X" % tuple(int(x) for x in m.groups())
    return None


def size_hint(sizes):
    best = 0
    for part in (sizes or "").lower().split():
        m = re.fullmatch(r"(\d+)x(\d+)", part)
        if m:
            best = max(best, min(int(m.group(1)), int(m.group(2))))
        elif part == "any":
            best = max(best, 512)
    return best


def clean_text(s, limit=40):
    s = re.sub(r"[\x00-\x1f\x7f\u200b-\u200f\u202a-\u202e\u2066-\u2069]", "", s or "")
    s = re.sub(r"\s+", " ", s).strip()
    return s[:limit].strip()


def parse_feed_widget(value):
    """--feed-widget "이름=/경로" → (이름, 경로) 또는 None ('' 나 none 이면 끔). 경로는 같은 사이트 안의 /경로만."""
    if value is None:
        return None
    v = str(value).strip()
    if not v or v.lower() in ("none", "off", "no"):
        return None
    if "=" not in v:
        raise Fail('--feed-widget 은 "이름=/경로" 모양으로 씁니다 (예: "자비스 버스=/urlapp-bus.json").')
    label, path = (x.strip() for x in v.split("=", 1))
    if not label or len(label) > 30 or re.search(r"[<>&\"\x00-\x1f]", label):
        raise Fail("--feed-widget 의 이름은 1~30자, <>&\" 없이 씁니다.")
    if not re.fullmatch(r"/(?!/)[A-Za-z0-9._~/-]{0,120}(\?[A-Za-z0-9._~=&%-]{0,120})?", path):
        raise Fail("--feed-widget 의 경로는 같은 사이트 안의 /경로(영문·숫자·._~/-)만 씁니다 (예: /urlapp-bus.json).")
    return label, path


def parse_start_tab(value):
    """--start-tab: 앱을 열 때 눌러 줄 사이트의 탭(단추) 글자. '|' 로 여러 개 (폰·태블릿에서 글자가 다를 때). 없으면 []."""
    if not value or value == "none":
        return []
    out = []
    for part in str(value).split("|"):
        t = clean_text(part, 30)
        if t and t not in out:
            out.append(t)
    if not out or len(out) > 4:
        raise Fail("--start-tab 은 탭 글자 1~4개입니다 (예: '변동지출' 또는 '변동지출|변동지출 관리').")
    return out


CAR_BT_DEFAULT = "sportage|스포티지|kia|기아|hyundai|현대|genesis|제네시스|car|auto"  # shell/CarBt.java 의 DEFAULT_PATTERN 과 같게


def parse_car_bt(value):
    """--car-bt: 차로 볼 블루투스 기기 이름 패턴 ('a|b|c'). 'default' 면 기본, 없거나 'none' 이면 '' (기능 없음)."""
    if not value or value == "none":
        return ""
    if value == "default":
        value = CAR_BT_DEFAULT
    out = []
    for part in re.split(r"[|,]", str(value)):
        t = re.sub(r"\s+", " ", re.sub(r"[\x00-\x1f\x7f]+", " ", part)).strip().lower()
        if t and len(t) <= 30 and t not in out:
            out.append(t)
    if not out or len(out) > 20:
        raise Fail("--car-bt 는 기기 이름 낱말 1~20개입니다 (예: 'sportage|스포티지|kia' 또는 'default').")
    return "|".join(out)


def short_title(title):
    t = clean_text(title, 200)
    for sep in (" | ", " - ", " — ", " – ", " · ", " :: "):
        if sep in t:
            t = t.split(sep)[0]
    return clean_text(t)


def read_site(url):
    """페이지를 읽어 이름·색·아이콘 후보를 모은다. 실패해도 빈 값으로 계속한다 (사이트 내용은 정보일 뿐)."""
    info = {"name": None, "theme": None, "theme_dark": None, "bg": None, "icons": [], "notes": []}
    try:
        final, ctype, body = http_get(url, 3_000_000)
    except Exception as e:  # noqa: BLE001 — 어떤 오류든 '못 읽음'으로 처리
        info["notes"].append(f"페이지를 읽지 못함 ({type(e).__name__}: {str(e)[:120]}) — 기본값으로 만든다")
        return info
    m = re.search(r"charset=([\w-]+)", ctype or "", re.I) or \
        re.search(rb"<meta[^>]+charset=[\"']?([\w-]+)", body[:4096], re.I)
    charset = m.group(1) if m else "utf-8"
    charset = charset.decode("ascii", "replace") if isinstance(charset, bytes) else charset
    try:
        text = body.decode(charset, errors="replace")
    except LookupError:
        text = body.decode("utf-8", errors="replace")
    p = MetaParser()
    try:
        p.feed(text)
    except Exception:  # noqa: BLE001 — 망가진 HTML
        pass
    manifest = {}
    for l in p.links:
        if "manifest" in l["rel"]:
            try:
                _, _, mbody = http_get(urllib.parse.urljoin(final, l["href"]), 500_000)
                manifest = json.loads(mbody.decode("utf-8", "replace"))
                if not isinstance(manifest, dict):
                    manifest = {}
                manifest["_base"] = urllib.parse.urljoin(final, l["href"])
            except Exception:  # noqa: BLE001
                info["notes"].append("웹 앱 매니페스트를 읽지 못함")
            break
    names = [manifest.get("short_name"), manifest.get("name"), p.meta.get("apple-mobile-web-app-title"),
             p.meta.get("application-name"), p.meta.get("og:site_name")]
    for n in names:
        if isinstance(n, str) and clean_text(n):
            info["name"] = clean_text(n)
            break
    else:
        if short_title(p.title):
            info["name"] = short_title(p.title)
    for media, content in p.theme:
        c = parse_css_color(content)
        if c and "dark" in media:
            info["theme_dark"] = info["theme_dark"] or c
        elif c:
            info["theme"] = info["theme"] or c
    info["theme"] = info["theme"] or parse_css_color(str(manifest.get("theme_color", "")))
    info["bg"] = parse_css_color(str(manifest.get("background_color", "")))

    icons = []  # (우선순위, 크기, 주소, maskable)
    for ic in manifest.get("icons", []) if isinstance(manifest.get("icons"), list) else []:
        if not isinstance(ic, dict) or not isinstance(ic.get("src"), str):
            continue
        if "svg" in str(ic.get("type", "")).lower() or ic["src"].lower().endswith(".svg"):
            continue
        purpose = str(ic.get("purpose", "any")).lower().split()
        u = urllib.parse.urljoin(manifest["_base"], ic["src"])
        sz = size_hint(str(ic.get("sizes", "")))
        if "maskable" in purpose:
            icons.append((0, sz, u, True))
        if "any" in purpose or not purpose:
            icons.append((1, sz, u, False))
    for l in p.links:
        u = urllib.parse.urljoin(final, l["href"])
        if "svg" in l["type"] or u.lower().split("?")[0].endswith(".svg"):
            continue
        if "apple-touch-icon" in l["rel"] or "apple-touch-icon-precomposed" in l["rel"]:
            icons.append((1, size_hint(l["sizes"]) or 180, u, False))
        elif "icon" in l["rel"]:
            icons.append((2, size_hint(l["sizes"]), u, False))
    icons.append((3, 180, urllib.parse.urljoin(final, "/apple-touch-icon.png"), False))
    icons.append((4, 0, urllib.parse.urljoin(final, "/favicon.ico"), False))
    seen, ordered = set(), []
    for prio, sz, u, mask in sorted(icons, key=lambda x: (x[0], -x[1])):
        if (u, mask) not in seen:
            seen.add((u, mask))
            ordered.append((u, mask))
    info["icons"] = ordered[:8]
    return info


# ---------------------------------------------------------------- 이미지

def image_size(data):
    """PNG/GIF/JPEG/BMP 의 (가로, 세로). 모르는 형식이면 None."""
    if data[:8] == b"\x89PNG\r\n\x1a\n" and len(data) >= 24:
        return struct.unpack(">II", data[16:24])
    if data[:6] in (b"GIF87a", b"GIF89a") and len(data) >= 10:
        return struct.unpack("<HH", data[6:10])
    if data[:2] == b"BM" and len(data) >= 26:
        w, h = struct.unpack("<ii", data[18:26])
        return abs(w), abs(h)
    if data[:2] == b"\xff\xd8":
        i = 2
        while i + 9 < len(data):
            if data[i] != 0xFF:
                i += 1
                continue
            marker = data[i + 1]
            if marker in (0xD8, 0x01) or 0xD0 <= marker <= 0xD7:
                i += 2
                continue
            seglen = struct.unpack(">H", data[i + 2:i + 4])[0]
            if 0xC0 <= marker <= 0xCF and marker not in (0xC4, 0xC8, 0xCC):
                h, w = struct.unpack(">HH", data[i + 5:i + 9])
                return w, h
            i += 2 + seglen
    return None


def png_from_ico(data):
    """ICO 안에 PNG 로 들어 있는 가장 큰 그림 (BMP 형식 항목은 건너뛴다)."""
    if data[:4] != b"\x00\x00\x01\x00" or len(data) < 6:
        return None
    count = struct.unpack("<H", data[4:6])[0]
    best = None
    for k in range(min(count, 64)):
        off = 6 + 16 * k
        if off + 16 > len(data):
            break
        size, offset = struct.unpack("<II", data[off + 8:off + 16])
        chunk = data[offset:offset + size]
        if chunk[:8] == b"\x89PNG\r\n\x1a\n":
            dims = image_size(chunk)
            if dims and (best is None or min(dims) > best[0]):
                best = (min(dims), chunk)
    return best[1] if best else None


def pick_icon(candidates, workdir):
    """후보를 내려받아 64px 이상인 것 중 가장 좋은 것. (파일, maskable, 주소) 또는 None."""
    got = []
    for u, mask in candidates:
        try:
            _, _, data = http_get(u, 5_000_000, timeout=15)
        except Exception:  # noqa: BLE001
            continue
        if data[:4] == b"\x00\x00\x01\x00":
            data = png_from_ico(data) or b""
        dims = image_size(data)
        if not dims or min(dims) < 64:
            continue
        got.append((min(dims), mask, u, data))
        if mask and min(dims) >= 192:
            break  # 꽉 채운 아이콘용(maskable)으로 충분히 큰 것이 있으면 그것으로
    if not got:
        return None
    masks = [g for g in got if g[1] and g[0] >= 192]
    best = masks[0] if masks else max((g for g in got if not g[1]), key=lambda g: g[0], default=got[0])
    path = workdir / "icon-source.img"
    path.write_bytes(best[3])
    return path, best[1], best[2]


def letter_candidates(name, host):
    first = next((ch for ch in name if ch.isalnum()), "")
    ascii_first = next((ch for ch in host if ch.isalnum()), "A")
    return "|".join(x for x in (first.upper(), ascii_first.upper()) if x) or "A"


def is_near_white(hex_color):
    r, g, b = (int(hex_color[i:i + 2], 16) for i in (1, 3, 5))
    return min(r, g, b) > 225


def is_dark(hex_color):
    r, g, b = (int(hex_color[i:i + 2], 16) for i in (1, 3, 5))
    return 0.299 * r + 0.587 * g + 0.114 * b < 80


# ---------------------------------------------------------------- 앱 정보

def normalize_url(raw):
    raw = raw.strip()
    if not re.match(r"^[a-zA-Z][a-zA-Z0-9+.-]*://", raw):
        raw = "https://" + raw
    u = urllib.parse.urlsplit(raw)
    if u.scheme.lower() not in ("http", "https"):
        raise Fail(f"http 또는 https 주소만 앱으로 만들 수 있습니다: {raw}")
    if not u.hostname:
        raise Fail(f"주소에 사이트 이름(호스트)이 없습니다: {raw}")
    if u.username or u.password:
        raise Fail("주소에 아이디·비밀번호(user:pass@)가 들어 있습니다. 앱 파일 안에 그대로 남으므로 받지 않습니다.")
    path = u.path or "/"
    return urllib.parse.urlunsplit((u.scheme.lower(), u.netloc.lower(), path, u.query, u.fragment))


def derive_app_id(url):
    u = urllib.parse.urlsplit(url)
    host = u.hostname or "site"
    if u.port:
        host += f"_{u.port}"
    seg = re.sub(r"[^a-z0-9]+", "_", host.lower()).strip("_") or "site"
    if not seg[0].isalpha():
        seg = "h" + seg
    rest = u.path.rstrip("/") + ("?" + u.query if u.query else "")
    if rest:
        seg += "_" + hashlib.sha1(rest.encode()).hexdigest()[:6]
    if seg in JAVA_KEYWORDS:
        seg += "_app"
    return "app.jarvis.web." + seg[:120]


def check_app_id(app_id):
    if not APP_ID_RE.match(app_id) or any(part in JAVA_KEYWORDS for part in app_id.split(".")):
        raise Fail(f"앱 id 형식이 아닙니다: {app_id} (예: app.jarvis.web.mysite — 영문으로 시작, 점으로 나눈 두 마디 이상)")
    return app_id


def own_hosts(url, extra):
    host = urllib.parse.urlsplit(url).hostname.lower()
    hosts = [host]
    if host.startswith("www."):
        hosts.append(host[4:])
    for h in extra or []:
        h = h.strip().lower()
        if h and h not in hosts:
            hosts.append(h)
    return hosts


def android_string(s):
    """aapt2 문자열 리소스용 이스케이프."""
    s = s.replace("\\", "\\\\").replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    s = s.replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    if s[:1] in ("@", "?"):
        s = "\\" + s
    return s


# ---------------------------------------------------------------- 프로젝트 파일

def manifest_xml(app_id, cleartext, orientation, widget=False, cards=None, widget_label=False, widget_alt=False,
                 view_hosts=(), update=False, widget_extra_sizes=0, mic=False, notify=False, hotword=False,
                 voice_icon=False, watch=False, widget_alt_extra=0, widget_alt_scroll=False, alarms=False, car=False,
                 bt_mic=False, call_mode=False, location=False, feed=0, coach=False, hand=False):
    """cards: None(없음) | "intent"(MacroDroid 가 보내 줌) | "listener"(앱이 직접 알림 읽기).
    widget_label: 첫 위젯에 따로 이름(@string/widget_name)이 있는지. widget_alt: 두 번째 위젯(@string/widget_alt_name)."""
    orient = {"portrait": "portrait", "landscape": "sensorLandscape"}.get(orientation)
    orient_attr = f'\n            android:screenOrientation="{orient}"' if orient else ""
    # 안드로이드 16 은 큰 화면(태블릿)에서 방향 고정을 무시한다. 고정을 원하면 임시 예외 속성을 넣는다.
    prop = ('\n            <property android:name="android.window.PROPERTY_COMPAT_ALLOW_RESTRICTED_RESIZABILITY"'
            ' android:value="true" />') if orient else ""
    def widget_receiver(cls, label, info="urlapp_widget_info"):
        return f"""
        <receiver
            android:name="app.jarvis.urlapp.{cls}"
            android:exported="false"
            android:label="{label}">
            <intent-filter>
                <action android:name="android.appwidget.action.APPWIDGET_UPDATE" />
            </intent-filter>
            <meta-data android:name="android.appwidget.provider" android:resource="@xml/{info}" />
        </receiver>"""
    # 자기 사이트 주소로 앱을 여는 길 (크롬에서 Google 로그인을 마친 사이트가 "앱으로 돌아가기"로 부를 때).
    # autoVerify 를 쓰지 않으므로 다른 앱·브라우저의 일반 링크를 가로채지 않고, 패키지를 지정한 intent:// 링크로만 열린다.
    view_filter = "".join(f"""
            <intent-filter>
                <action android:name="android.intent.action.VIEW" />
                <category android:name="android.intent.category.DEFAULT" />
                <category android:name="android.intent.category.BROWSABLE" />
                <data android:scheme="https" android:host="{h}" />
            </intent-filter>""" for h in view_hosts if re.fullmatch(r"[a-z0-9.-]+", h or ""))
    receiver = ""
    if widget:
        receiver = widget_receiver("WidgetProvider", "@string/widget_name" if widget_label else "@string/app_name")
        if widget_alt:
            receiver += widget_receiver("WidgetProviderAlt", "@string/widget_alt_name", "urlapp_widget_alt_info")
            for i in range(2, 2 + min(widget_alt_extra, 2)):  # 두 번째 위젯의 다른 크기 (예: 4×2)
                receiver += widget_receiver(f"WidgetProviderAlt{i}", "@string/widget_alt_name", f"urlapp_widget_alt{i}_info")
        for i in range(min(int(feed or 0), 4)):  # 사이트 JSON 위젯 (--feed-widget, 예: '자비스 버스') — 크기마다 하나 (--feed-sizes)
            sfx = "" if i == 0 else str(i + 1)
            receiver += widget_receiver(f"WidgetProviderFeed{sfx}", "@string/widget_feed_name", f"urlapp_widget_feed{sfx}_info")
        if widget_alt and widget_alt_scroll:
            if True:
                # 넘겨 보는 목록의 줄을 런처에 주는 곳 (안드로이드 11 이하 — 12+ 는 위젯에 줄을 바로 넣는다). 시스템만 묶는다
                receiver += """
        <service
            android:name="app.jarvis.urlapp.WidgetListService"
            android:exported="false"
            android:permission="android.permission.BIND_REMOTEVIEWS" />"""
        for i in range(2, 2 + min(widget_extra_sizes, 3)):  # 같은 내용의 다른 크기 (위젯 목록에 크기별로)
            receiver += widget_receiver(f"WidgetProviderS{i}", "@string/widget_name" if widget_label else "@string/app_name",
                                        f"urlapp_widget_s{i}_info")
        receiver += """
        <activity
            android:name="app.jarvis.urlapp.WidgetSettingsActivity"
            android:exported="true"
            android:label="@string/widget_settings"
            android:excludeFromRecents="true"
            android:taskAffinity="">
            <intent-filter>
                <action android:name="android.appwidget.action.APPWIDGET_CONFIGURE" />
            </intent-filter>
        </activity>
        <service
            android:name="app.jarvis.urlapp.WidgetRefreshJob"
            android:exported="false"
            android:permission="android.permission.BIND_JOB_SERVICE" />"""
    # 카드 자동 등록: 알림 듣기(사용자가 '알림 접근'을 켜야 동작), 설정 화면, 되돌리기 단추, 다시 보내기 작업
    listener = """
        <service
            android:name="app.jarvis.urlapp.CardListenerService"
            android:exported="true"
            android:permission="android.permission.BIND_NOTIFICATION_LISTENER_SERVICE">
            <intent-filter>
                <action android:name="android.service.notification.NotificationListenerService" />
            </intent-filter>
        </service>""" if cards == "listener" else ""
    # MacroDroid 가 보내는 브로드캐스트를 받는 곳 (비밀 키를 확인한다). 민감한 권한이 없어 Play 프로텍트가 막지 않는다.
    intent_rx = """
        <receiver
            android:name="app.jarvis.urlapp.CardIntentReceiver"
            android:exported="true">
            <intent-filter>
                <action android:name="app.jarvis.urlapp.action.CARD_NOTIFICATION" />
            </intent-filter>
        </receiver>""" if cards == "intent" else ""
    card_parts = (listener + intent_rx + """
        <service
            android:name="app.jarvis.urlapp.CardRetryJob"
            android:exported="false"
            android:permission="android.permission.BIND_JOB_SERVICE" />
        <receiver
            android:name="app.jarvis.urlapp.CardUndoReceiver"
            android:exported="false" />
        <activity
            android:name="app.jarvis.urlapp.CardSettingsActivity"
            android:exported="false"
            android:label="@string/sc_cards" />""") if cards else ""
    if cards == "listener":
        # 사용 중지(일시중지) 화면: 앱 아이콘 길게 누르기 바로가기로 연다. 홈 화면 위에 작게 뜨고 최근 앱 목록에는 안 남는다
        card_parts += f"""
        <activity
            android:name="app.jarvis.urlapp.CardPauseActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.pause"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:label="@string/sc_pause" />"""
    card_perm = '\n    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />' if cards else ""
    # 앱 안 업데이트 (--update-url): 설치 요청 권한(사용자가 '이 출처 허용'을 한 번 켠다)과 설치 결과 받는 곳 (이 앱 안에서만)
    if update:
        card_perm += '\n    <uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES" />'
        # 1.58 자기 자신을 새 버전으로 바꿀 때 확인 창을 생략해 달라고 하는 권한 (묻지 않는 일반 권한, 안드로이드 12+. 안드로이드가 필요하다고 보면 그래도 묻는다)
        card_perm += '\n    <uses-permission android:name="android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION" />'
        card_parts += """
        <receiver
            android:name="app.jarvis.urlapp.UpdateReceiver"
            android:exported="false" />""" + f"""
        <activity
            android:name="app.jarvis.urlapp.UpdateActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.update"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|uiMode|density"
            android:label="@string/sc_update" />"""
    # --notify: 알림 권한(안드로이드 13+ 은 처음 열 때 묻는다), 폰을 다시 켜도 15분 확인을 잇는 권한, 확인 작업
    if notify or alarms:
        if "POST_NOTIFICATIONS" not in card_perm:
            card_perm += '\n    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />'
        card_perm += '\n    <uses-permission android:name="android.permission.RECEIVE_BOOT_COMPLETED" />'
        card_parts += """
        <service
            android:name="app.jarvis.urlapp.NotifyJob"
            android:exported="false"
            android:permission="android.permission.BIND_JOB_SERVICE" />"""
    # --alarms: 사이트의 /urlapp-alarms.json 알람을 정각에 (시계 앱처럼). 정확한 알람(안드로이드 13+ 은 USE_EXACT_ALARM 이 설치 때
    # 허락됨, 12 는 SCHEDULE_EXACT_ALARM), 울리는 동안의 전경 서비스(알람을 이어 가는 systemExempted, 안 되면 shortService),
    # 진동·화면 깨우기, 잠금 화면 위 전체 화면 창, 재부팅·시각 변경 뒤 다시 걸기
    if alarms:
        for perm in ("VIBRATE", "WAKE_LOCK", "USE_FULL_SCREEN_INTENT", "FOREGROUND_SERVICE",
                     "FOREGROUND_SERVICE_SYSTEM_EXEMPTED", "USE_EXACT_ALARM"):
            if f'"android.permission.{perm}"' not in card_perm:
                card_perm += f'\n    <uses-permission android:name="android.permission.{perm}" />'
        card_perm += ('\n    <uses-permission android:name="android.permission.SCHEDULE_EXACT_ALARM"'
                      ' android:maxSdkVersion="32" />')
        card_parts += f"""
        <service
            android:name="app.jarvis.urlapp.AlarmService"
            android:exported="false"
            android:foregroundServiceType="systemExempted|shortService" />
        <receiver
            android:name="app.jarvis.urlapp.AlarmReceiver"
            android:exported="false" />
        <receiver
            android:name="app.jarvis.urlapp.AlarmReceiver$Boot"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED" />
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
                <action android:name="android.intent.action.TIME_SET" />
                <action android:name="android.intent.action.TIMEZONE_CHANGED" />
                <action android:name="android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED" />
            </intent-filter>
        </receiver>
        <activity
            android:name="app.jarvis.urlapp.AlarmActivity"
            android:exported="false"
            android:theme="@android:style/Theme.DeviceDefault.NoActionBar"
            android:taskAffinity="{app_id}.alarm"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:showWhenLocked="true"
            android:turnScreenOn="true"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden" />"""
    # --car-bt: 차량 블루투스 → 운전 모드. 연결된 블루투스 기기 이름(안드로이드 12+ '근처 기기' 권한 — 처음 한 번 묻고, 없으면
    # 소리 장치 이름으로), 설정 창(바로가기 '차량 블루투스', 내보내지 않음)
    if car or bt_mic:
        card_perm += '\n    <uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />'
    if car:
        card_perm += '\n    <uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />'
    # --bt-mic: 블루투스 이어폰 통화 마이크 — 듣는 동안 통화 길(SCO·LE 헤드셋)로 바꾸는 권한 (일반 권한, 묻지 않음)
    if bt_mic:
        card_perm += '\n    <uses-permission android:name="android.permission.MODIFY_AUDIO_SETTINGS" />'
    # --call-mode: 이어폰 통화 모드 = 마이크 전경 서비스(화면이 꺼져도 녹음·'통화 종료' 알림), CPU 깨워 두기, 켜고 끄는 창(바로가기 '이어폰 통화')
    if call_mode:
        call_perms = ("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE", "WAKE_LOCK", "POST_NOTIFICATIONS")
        if location:  # 통화 중 위치 한 번 (화면이 꺼져도) — 위치 권한이 있을 때만 서비스가 이 종류를 쓴다 (늘 따라가지 않음)
            call_perms += ("FOREGROUND_SERVICE_LOCATION",)
        for perm in call_perms:
            if f'"android.permission.{perm}"' not in card_perm:
                card_perm += f'\n    <uses-permission android:name="android.permission.{perm}" />'
        call_type = "microphone|location" if location else "microphone"
        card_parts += f"""
        <service
            android:name="app.jarvis.urlapp.CallService"
            android:exported="false"
            android:foregroundServiceType="{call_type}" />
        <activity
            android:name="app.jarvis.urlapp.CallActivity"
            android:exported="false"
            android:theme="@android:style/Theme.Translucent.NoTitleBar"
            android:taskAffinity="{app_id}.call"
            android:noHistory="true"
            android:excludeFromRecents="true"
            android:label="@string/sc_call" />"""
    if car or bt_mic:  # 설정 창 (바로가기 '블루투스'·'차량 블루투스'·'이어폰 마이크')
        card_parts += f"""
        <activity
            android:name="app.jarvis.urlapp.CarSettingsActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.car"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:label="@string/sc_car" />"""
    # --location: 앱을 쓰는 동안의 위치만 (사이트가 물을 때·통화 질문에 '근처'·'길찾기' 같은 말이 있을 때 한 번). 뒤에서 늘 재는
    # ACCESS_BACKGROUND_LOCATION 은 넣지 않는다.
    if location:
        for perm in ("ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION"):
            card_perm += f'\n    <uses-permission android:name="android.permission.{perm}" />'
    # --hand (코치에만): 손동작 포인터의 카메라. 처음 켤 때 앱이 묻고, 작은 창이 떠 있는 동안만 쓴다. 카메라 없는 기기에도 깔리게.
    if hand:
        card_perm += '\n    <uses-permission android:name="android.permission.CAMERA" />'
        card_perm += "".join(f'\n    <uses-feature android:name="android.hardware.{x}" android:required="false" />' for x in ("camera", "camera.autofocus", "camera.front"))
        card_parts += f"""
        <activity
            android:name="app.jarvis.urlapp.CoachCamActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.float"
            android:excludeFromRecents="true"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|uiMode|density"
            android:label="@string/app_name" />"""
    # --mic: 마이크 권한(앱이 처음 쓸 때 묻는다)과 폰의 음성 인식·읽어 주기 서비스를 찾는 허락 (안드로이드 11+)
    queries = ""
    if mic:
        # 위젯 마이크의 대화 창: 앱 화면과 다른 작업(task)으로 홈 화면 위에 뜨고 최근 앱 목록에는 안 남는다
        card_parts += f"""
        <activity
            android:name="app.jarvis.urlapp.VoiceActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.voice"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden" />"""
        if voice_icon:
            # --voice-icon: 대화 창을 바로 여는 두 번째 앱 아이콘 (빅스비 '빠른 명령어'·'OO 열어줘'가 이 이름으로 연다).
            # 아이콘으로 여는 길만 열려 있다 (MAIN/LAUNCHER). 창 자체는 그대로 exported=false.
            card_parts += """
        <activity-alias
            android:name="app.jarvis.urlapp.VoiceLauncher"
            android:targetActivity="app.jarvis.urlapp.VoiceActivity"
            android:exported="true"
            android:label="@string/voice_icon_name"
            android:icon="@mipmap/ic_voice"
            android:roundIcon="@mipmap/ic_voice">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity-alias>"""
        card_perm += '\n    <uses-permission android:name="android.permission.RECORD_AUDIO" />'
        queries = """
    <queries>
        <intent>
            <action android:name="android.speech.RecognitionService" />
        </intent>
        <intent>
            <action android:name="android.intent.action.TTS_SERVICE" />
        </intent>
    </queries>"""
    # --hotword: '하이 자비스' 상시 듣기 = 마이크 전경 서비스(늘 '듣는 중' 알림), 부르면 창을 바로 띄우는 '다른 앱 위에 표시'
    # (사용자가 설정에서 켠다), 폰을 다시 켜거나 업데이트한 뒤 '다시 켜기' 알림, 짧은 진동
    if hotword:
        for perm in ("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE", "SYSTEM_ALERT_WINDOW", "POST_NOTIFICATIONS",
                     "RECEIVE_BOOT_COMPLETED", "VIBRATE", "USE_FULL_SCREEN_INTENT"):
            if f'"android.permission.{perm}"' not in card_perm:
                card_perm += f'\n    <uses-permission android:name="android.permission.{perm}" />'
        card_parts += """
        <service
            android:name="app.jarvis.urlapp.HotwordService"
            android:exported="false"
            android:foregroundServiceType="microphone" />
        <activity
            android:name="app.jarvis.urlapp.HotwordActivity"
            android:exported="false"
            android:label="@string/sc_hotword" />
        <receiver
            android:name="app.jarvis.urlapp.HotwordService$Boot"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.BOOT_COMPLETED" />
                <action android:name="android.intent.action.MY_PACKAGE_REPLACED" />
            </intent-filter>
        </receiver>"""
    # --watch: 워치가 보낸 질문·새로고침을 받는 곳(Google Play 서비스가 깨움, 같은 패키지·서명의 워치 앱 메시지만),
    # 질문을 사이트에 묻는 작업, Play 서비스 버전 표시와 오류 안내 화면(Play 서비스 묶음이 요구)
    if watch:
        card_parts += """
        <meta-data
            android:name="com.google.android.gms.version"
            android:value="@integer/google_play_services_version" />
        <activity
            android:name="com.google.android.gms.common.api.GoogleApiActivity"
            android:exported="false"
            android:theme="@android:style/Theme.Translucent.NoTitleBar" />
        <service
            android:name="app.jarvis.urlapp.PhoneWatchService"
            android:exported="true">
            <intent-filter>
                <action android:name="com.google.android.gms.wearable.MESSAGE_RECEIVED" />
                <data android:scheme="wear" android:host="*" android:pathPrefix="/urlapp/" />
            </intent-filter>
        </service>
        <service
            android:name="app.jarvis.urlapp.WatchAskJob"
            android:exported="false"
            android:permission="android.permission.BIND_JOB_SERVICE" />"""
    # --coach: 모바일 라이브 코치 ('자비스 코치' 앱). 접근성 서비스 하나가 화면을 읽고(민감 앱은 읽지 않음), 얼굴 버블을 접근성 오버레이로
    # 띄우고(SYSTEM_ALERT_WINDOW 없이), 시킨 일만 누른다. 시스템만 붙을 수 있게 BIND_ACCESSIBILITY_SERVICE 로 막는다 (exported 는 시스템 연결용).
    # open_app 이 홈 화면 앱 목록을 보려면 안드로이드 11+ 에서 LAUNCHER 앱 queries 가 필요하다 (QUERY_ALL_PACKAGES 는 쓰지 않는다).
    if coach:
        card_parts += f"""
        <service
            android:name="app.jarvis.urlapp.CoachService"
            android:exported="true"
            android:label="@string/coach_service_label"
            android:permission="android.permission.BIND_ACCESSIBILITY_SERVICE">
            <intent-filter>
                <action android:name="android.accessibilityservice.AccessibilityService" />
            </intent-filter>
            <meta-data android:name="android.accessibilityservice" android:resource="@xml/urlapp_coach_service" />
        </service>
        <activity
            android:name="app.jarvis.urlapp.CoachSettingsActivity"
            android:exported="true"
            android:theme="@style/VoiceTheme"
            android:launchMode="singleTask"
            android:clearTaskOnLaunch="true"
            android:label="@string/app_name">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
            <meta-data android:name="android.app.shortcuts" android:resource="@xml/shortcuts" />
        </activity>
        <activity
            android:name="app.jarvis.urlapp.CoachAskActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.coach"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:windowSoftInputMode="stateVisible|adjustResize"
            android:label="@string/coach_ask" />
        <activity
            android:name="app.jarvis.urlapp.CoachJarvisActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.jarvis"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:windowSoftInputMode="stateHidden|adjustResize"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|uiMode|density"
            android:label="@string/app_name" />
        <activity
            android:name="app.jarvis.urlapp.CoachFloatActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.float"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|uiMode|density"
            android:label="@string/app_name" />
        <activity
            android:name="app.jarvis.urlapp.PhotoCleanActivity"
            android:exported="false"
            android:theme="@style/VoiceTheme"
            android:taskAffinity="{app_id}.coach"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:label="@string/app_name" />"""
        launcher_q = """
        <intent>
            <action android:name="android.intent.action.MAIN" />
            <category android:name="android.intent.category.LAUNCHER" />
        </intent>"""
        # 1.6 (찰스님 "말로 시킬 때 구글 창 말고 아래 '듣는 중'만"): 🎙 시키기는 앱 안에서 직접 듣는다(SpeechRecognizer) —
        # 마이크 권한(처음 한 번 묻는다, 거절하면 예전처럼 폰의 음성 입력 창)과 안드로이드 11+ 의 음성 인식 서비스 queries.
        if "android.speech.RecognitionService" not in queries:
            launcher_q += """
        <intent>
            <action android:name="android.speech.RecognitionService" />
        </intent>"""
        if "RECORD_AUDIO" not in card_perm:
            card_perm += '\n    <uses-permission android:name="android.permission.RECORD_AUDIO" />'
        # 1.7 (찰스님 "사진첩에서 캡처한 사진이나 중복된 사진 다 지워 줘"): 사진 정리 창이 폰의 사진 목록만 읽는다(폰 밖으로 보내지 않음).
        # 지우기는 MediaStore 휴지통 요청 → 안드로이드 확인 창에서 허용해야 (쓰기 권한·모든 파일 권한은 쓰지 않는다).
        card_perm += ('\n    <uses-permission android:name="android.permission.READ_MEDIA_IMAGES" />'
                      '\n    <uses-permission android:name="android.permission.READ_MEDIA_VISUAL_USER_SELECTED" />'
                      '\n    <uses-permission android:name="android.permission.READ_EXTERNAL_STORAGE" android:maxSdkVersion="32" />')
        queries = (queries.replace("\n    </queries>", launcher_q + "\n    </queries>") if queries
                   else "\n    <queries>" + launcher_q + "\n    </queries>")
    # 1.71/1.52 (연락 창구 994f): 워치·이어폰 통화에서 시킨 앱 제어를 짝인 코치 앱(<앱 id>.coach)에 넘긴다. 코치 쪽 제공자는 이름과 서명이 맞는 짝만 받는다.
    if coach and app_id.endswith(".coach"):
        mate = app_id[:-len(".coach")]
        card_parts += f"""
        <provider
            android:name="app.jarvis.urlapp.CoachLink"
            android:authorities="{app_id}.link"
            android:exported="true" />"""
    else:
        mate = f"{app_id}.coach" if (watch or call_mode) and not coach else ""
    if mate:
        mate_q = f'\n        <package android:name="{mate}" />'
        queries = (queries.replace("\n    </queries>", mate_q + "\n    </queries>") if queries
                   else "\n    <queries>" + mate_q + "\n    </queries>")
    # 호출어 앱의 네이티브 라이브러리(Vosk·JNA)는 설치할 때 풀어 둔다 (APK 안에 압축해 넣으므로)
    native_attr = '\n        android:extractNativeLibs="true"' if hotword else ""
    # --coach (1.2, 찰스님 "자비스 코치 앱 여니까 자비스만 열리는데?"): 앱 아이콘은 코치 화면(CoachSettingsActivity)을 바로 연다.
    # 사이트 화면(로그인·대화)은 코치 화면의 [자비스 로그인 · 대화] 로. 아이콘이 둘 생기지 않게 사이트 화면에서는 LAUNCHER 를 뺀다.
    main_launcher = "" if coach else '\n                <category android:name="android.intent.category.LAUNCHER" />'
    main_shortcuts = "" if coach else '\n            <meta-data android:name="android.app.shortcuts" android:resource="@xml/shortcuts" />'
    return f"""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="{app_id}">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />{card_perm}{queries}
    <application
        android:label="@string/app_name"
        android:icon="@mipmap/ic_launcher"
        android:roundIcon="@mipmap/ic_launcher"
        android:theme="@style/AppTheme"
        android:allowBackup="false"
        android:supportsRtl="true"
        android:usesCleartextTraffic="{'true' if cleartext else 'false'}"{native_attr}
        android:enableOnBackInvokedCallback="true">
        <provider
            android:name="app.jarvis.urlapp.CrashLog$Init"
            android:authorities="{app_id}.urlapp_crashlog"
            android:exported="false"
            android:initOrder="1000" />
        <activity
            android:name="{SHELL_CLASS}"
            android:exported="true"
            android:launchMode="singleTask"{orient_attr}
            android:configChanges="orientation|screenSize|screenLayout|smallestScreenSize|keyboard|keyboardHidden|navigation"
            android:windowSoftInputMode="adjustResize">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />{main_launcher}
            </intent-filter>{view_filter}{main_shortcuts}{prop}
        </activity>{receiver}{card_parts}
    </application>
</manifest>
"""


COACH_DESC_KO = ("자비스 코치가 지금 보고 있는 앱 화면의 글자와 버튼 목록(보통 60개, 시키신 일은 많아야 90개)을 읽어 찰스님의 자비스 서버에 보내고, 도움이 될 때만 "
                 "작은 얼굴 말풍선으로 알려 줍니다. '시키기'로 직접 요청한 클릭·입력·스크롤만 합니다. "
                 "은행·증권·카드·간편결제·인증서·비밀번호 관리 앱은 읽지도 보내지도 않고, 카카오톡·텔레그램·문자는 평소에 읽지 않습니다. "
                 "비밀번호 칸의 글자는 보내지 않고 입력하지 않으며, 결제·전송·삭제 같은 버튼은 직접 승인해야만 누릅니다. "
                 "글자만으로 모자란 화면에서 직접 시키셨을 때만 화면 사진 한 장을 같이 보냅니다 (금융·대화·사진·파일 앱과 캡처가 막힌 화면은 찍지 않고, "
                 "사진은 폰에 저장하지 않으며, 코치 설정에서 끌 수 있습니다). "
                 "앱의 '코치 켜기'를 끄면 아무것도 읽지 않습니다.")
COACH_DESC_EN = ("Jarvis Coach reads the text and buttons (up to 60) of the app you are looking at, sends them to your own Jarvis "
                 "server and shows a quiet tip bubble. It only taps, types or scrolls when you ask with 'Ask'. Banking, brokerage, "
                 "card, payment, certificate and password apps are never read or sent; messengers are not read during coaching. "
                 "Password fields are never sent or filled, and pay/send/delete buttons are pressed only after you approve. "
                 "When you ask and the text is not enough, one picture of the screen is sent too (never in banking, messenger, "
                 "photo or file apps; never saved on the phone; you can turn it off in Coach settings).")


def write_coach_resources(w):
    """--coach: 접근성 서비스 설정(urlapp_coach_service.xml)과 이름·설명 글. 이벤트는 창 바뀜·내용 바뀜만, 화면 글자 읽기·손짓(탭)."""
    w("xml/urlapp_coach_service.xml", """<?xml version="1.0" encoding="utf-8"?>
<accessibility-service xmlns:android="http://schemas.android.com/apk/res/android"
    android:description="@string/coach_service_desc"
    android:accessibilityEventTypes="typeWindowStateChanged|typeWindowContentChanged"
    android:accessibilityFeedbackType="feedbackGeneric"
    android:accessibilityFlags="flagReportViewIds|flagRetrieveInteractiveWindows"
    android:canRetrieveWindowContent="true"
    android:canPerformGestures="true"
    android:canTakeScreenshot="true"
    android:notificationTimeout="0" />
""")
    w("values/coach_strings.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="sc_coach">코치 설정</string>
    <string name="sc_coach_long">자비스 코치 켜기 · 접근성 · 로그인</string>
    <string name="coach_service_label">자비스 코치</string>
    <string name="coach_ask">자비스 코치에게 시키기</string>
    <string name="coach_service_desc">{android_string(COACH_DESC_KO)}</string>
</resources>
""")
    w("values-en/coach_strings.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="sc_coach">Coach settings</string>
    <string name="sc_coach_long">Jarvis Coach · accessibility · sign-in</string>
    <string name="coach_service_label">Jarvis Coach</string>
    <string name="coach_ask">Ask Jarvis Coach</string>
    <string name="coach_service_desc">{android_string(COACH_DESC_EN)}</string>
</resources>
""")


def write_resources(res, app_id, name, theme, bg, icon_bg, cards=False, update=False, mic=False, hotword=None, car=False,
                    bt_mic=False, call_mode=False, coach=False):
    def w(rel, text):
        p = res / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8")

    # 블루투스 설정 창 바로가기 이름: 차량 블루투스(--car-bt)·이어폰 마이크(--bt-mic)·둘 다
    bt_ko = (("블루투스", "블루투스 · 운전 모드 · 이어폰 마이크") if car and bt_mic else
             ("이어폰 마이크", "이어폰 통화 마이크 (블루투스)") if bt_mic else ("차량 블루투스", "차량 블루투스 · 운전 모드 자동 전환"))
    bt_en = (("Bluetooth", "Bluetooth · driving mode · earphone mic") if car and bt_mic else
             ("Earphone mic", "Bluetooth earphone mic") if bt_mic else ("Car Bluetooth", "Car Bluetooth · driving mode"))

    w("values/strings.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">{android_string(name)}</string>
    <string name="sc_home">처음 화면</string>
    <string name="sc_browser">브라우저에서 열기</string>
    <string name="sc_cards">카드 자동 등록</string>
    <string name="sc_pause">사용 중지</string>
    <string name="sc_pause_long">카드 알림 읽기 사용 중지 (은행 앱용)</string>
    <string name="sc_update">업데이트</string>
    <string name="sc_update_long">새 버전으로 바로 업데이트</string>
    <string name="sc_mic">마이크 모드</string>
    <string name="sc_hotword">{android_string(hotword or "호출어")}</string>
    <string name="sc_car">{bt_ko[0]}</string>
    <string name="sc_car_long">{bt_ko[1]}</string>
    <string name="sc_call">이어폰 통화</string>
    <string name="sc_call_long">이어폰 통화 모드 (주머니에서도)</string>
</resources>
""")
    w("values-en/strings.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="sc_home">Home</string>
    <string name="sc_browser">Open in browser</string>
    <string name="sc_cards">Card auto-entry</string>
    <string name="sc_pause">Pause</string>
    <string name="sc_pause_long">Pause card reading (for bank apps)</string>
    <string name="sc_update">Update</string>
    <string name="sc_update_long">Update to the latest version now</string>
    <string name="sc_mic">Voice mode</string>
    <string name="sc_hotword">Wake word</string>
    <string name="sc_car">{bt_en[0]}</string>
    <string name="sc_car_long">{bt_en[1]}</string>
    <string name="sc_call">Earphone call</string>
    <string name="sc_call_long">Earphone call mode (screen off)</string>
</resources>
""")
    if coach:
        write_coach_resources(w)
    w("values/colors.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="app_theme">{theme}</color>
    <color name="app_bg">{bg}</color>
    <color name="icon_bg">{icon_bg}</color>
</resources>
""")
    items = """        <item name="android:windowBackground">@color/app_bg</item>
        <item name="android:statusBarColor">@color/app_theme</item>
        <item name="android:navigationBarColor">@color/app_bg</item>
"""
    # VoiceTheme: 위젯 마이크의 대화 창 (홈 화면 위에 투명하게 떠서 아래쪽에 대화 판만 — VoiceActivity, --mic 앱)
    w("values/styles.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="AppTheme" parent="@android:style/Theme.DeviceDefault.Light.NoActionBar">
{items}    </style>
    <style name="VoiceTheme" parent="@android:style/Theme.Translucent.NoTitleBar">
        <item name="android:windowBackground">@android:color/transparent</item>
        <item name="android:statusBarColor">@android:color/transparent</item>
        <item name="android:navigationBarColor">@android:color/transparent</item>
        <item name="android:windowIsTranslucent">true</item>
    </style>
</resources>
""")
    daynight = f"""    <style name="AppTheme" parent="@android:style/Theme.DeviceDefault.DayNight">
        <item name="android:windowActionBar">false</item>
        <item name="android:windowNoTitle">true</item>
{items}"""
    w("values-v29/styles.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
{daynight}    </style>
</resources>
""")
    w("values-v31/styles.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
{daynight}        <item name="android:windowSplashScreenBackground">@color/app_bg</item>
    </style>
</resources>
""")
    w("mipmap-anydpi-v26/ic_launcher.xml", """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/icon_bg" />
    <foreground android:drawable="@mipmap/ic_launcher_fg" />
</adaptive-icon>
""")
    shortcut = """    <shortcut android:shortcutId="{sid}" android:enabled="true" android:icon="@mipmap/ic_launcher"
        android:shortcutShortLabel="@string/{label}">
        <intent android:action="app.jarvis.urlapp.action.{action}"
            android:targetPackage="{pkg}" android:targetClass="{cls}" />
    </shortcut>
"""
    # '사용 중지' (카드 알림 읽기를 잠깐 끄기): 은행 앱이 '악성 앱'으로 막을 때. 앱 화면을 거치지 않고 바로 작은 창을 연다
    pause_shortcut = """    <shortcut android:shortcutId="pause" android:enabled="true" android:icon="@mipmap/ic_launcher"
        android:shortcutShortLabel="@string/sc_pause" android:shortcutLongLabel="@string/sc_pause_long">
        <intent android:action="app.jarvis.urlapp.action.CARD_PAUSE"
            android:targetPackage="{pkg}" android:targetClass="app.jarvis.urlapp.CardPauseActivity" />
    </shortcut>
"""
    # '차량 블루투스' (--car-bt)·'이어폰 마이크' (--bt-mic)·둘 다면 '블루투스': 설정 창 (자동 켜기·근처 기기 권한·차로 쓸 기기·이어폰 마이크 켜기)
    car_shortcut = """    <shortcut android:shortcutId="car" android:enabled="true" android:icon="@mipmap/ic_launcher"
        android:shortcutShortLabel="@string/sc_car" android:shortcutLongLabel="@string/sc_car_long">
        <intent android:action="app.jarvis.urlapp.action.CAR"
            android:targetPackage="{pkg}" android:targetClass="app.jarvis.urlapp.CarSettingsActivity" />
    </shortcut>
"""
    # '이어폰 통화' (--call-mode): 통화 모드를 켜고 끄는 창 (화면 없이 잠깐 떴다가 닫힌다)
    call_shortcut = """    <shortcut android:shortcutId="call" android:enabled="true" android:icon="@mipmap/ic_launcher"
        android:shortcutShortLabel="@string/sc_call" android:shortcutLongLabel="@string/sc_call_long">
        <intent android:action="app.jarvis.urlapp.action.CALL"
            android:targetPackage="{pkg}" android:targetClass="app.jarvis.urlapp.CallActivity" />
    </shortcut>
"""
    # '코치 설정' (--coach): 코치 켜기·접근성·로그인 상태 창
    coach_shortcut = """    <shortcut android:shortcutId="coach" android:enabled="true" android:icon="@mipmap/ic_launcher"
        android:shortcutShortLabel="@string/sc_coach" android:shortcutLongLabel="@string/sc_coach_long">
        <intent android:action="app.jarvis.urlapp.action.COACH"
            android:targetPackage="{pkg}" android:targetClass="app.jarvis.urlapp.CoachSettingsActivity" />
    </shortcut>
"""
    # '업데이트' (--update-url, 1.58): 앱 화면을 열지 않고 작은 창으로 확인·받기·설치까지 이어서
    update_shortcut = """    <shortcut android:shortcutId="update" android:enabled="true" android:icon="@mipmap/ic_launcher"
        android:shortcutShortLabel="@string/sc_update" android:shortcutLongLabel="@string/sc_update_long">
        <intent android:action="app.jarvis.urlapp.action.UPDATE"
            android:targetPackage="{pkg}" android:targetClass="app.jarvis.urlapp.UpdateActivity" />
    </shortcut>
"""
    # 런처는 바로가기를 4개까지 보여 준다 → 필요한 것부터 (호출어가 있으면 '브라우저에서 열기'가 빠진다)
    picks = [("coach", "sc_coach", "COACH", coach), ("mic", "sc_mic", "MIC", mic), ("call", "sc_call", "CALL", call_mode), ("hotword", "sc_hotword", "HOTWORD", bool(hotword)),
             ("pause", "sc_pause", "PAUSE", cards == "listener"), ("car", "sc_car", "CAR", car or bt_mic),
             ("cards", "sc_cards", "CARDS", cards), ("update", "sc_update", "UPDATE", update),
             ("home", "sc_home", "HOME", True), ("browser", "sc_browser", "BROWSER", True)]
    picks = [x for x in picks if x[3]][:4]
    order = ["coach", "pause", "mic", "call", "hotword", "car", "home", "browser", "cards", "update"]  # 보이는 순서는 예전과 같게 (사용 중지는 가장 먼저 — 급할 때 쓴다)
    picks.sort(key=lambda x: order.index(x[0]))
    w("xml/shortcuts.xml", '<?xml version="1.0" encoding="utf-8"?>\n'
      '<shortcuts xmlns:android="http://schemas.android.com/apk/res/android">\n'
      + "".join(pause_shortcut.format(pkg=app_id) if sid == "pause" else car_shortcut.format(pkg=app_id) if sid == "car"
                else call_shortcut.format(pkg=app_id) if sid == "call"
                else coach_shortcut.format(pkg=app_id) if sid == "coach"
                else update_shortcut.format(pkg=app_id) if sid == "update"
                else shortcut.format(sid=sid, label=label, action=action, pkg=app_id, cls=SHELL_CLASS)
                for sid, label, action, _ in picks)
      + "</shortcuts>\n")


# ---------------------------------------------------------------- 빌드

def watch_manifest_xml(app_id, alarms=False):
    """워치 앱 매니페스트: 폰 앱과 같은 패키지 이름 (Data Layer 는 같은 패키지·서명끼리만). 사이트 주소는 들어 있지 않다.
    alarms(폰이 --alarms): 폰 알람이 울릴 때 워치도 진동 — 진동·화면 깨우기·알림(워치 OS 4+ 는 워치 앱을 열 때 묻는다)·
    전체 화면 권한, 알림 단추 받는 곳·알람 창 (둘 다 내보내지 않음)."""
    perms = "".join(f'\n    <uses-permission android:name="android.permission.{x}" />'
                    for x in ("VIBRATE", "WAKE_LOCK", "POST_NOTIFICATIONS", "USE_FULL_SCREEN_INTENT")) if alarms else ""
    alarm_parts = f"""
        <receiver
            android:name="app.jarvis.urlapp.WatchAlarmReceiver"
            android:exported="false" />
        <activity
            android:name="app.jarvis.urlapp.WatchAlarmActivity"
            android:exported="false"
            android:taskAffinity="{app_id}.alarm"
            android:launchMode="singleTask"
            android:excludeFromRecents="true"
            android:showWhenLocked="true"
            android:turnScreenOn="true" />""" if alarms else ""
    return f"""<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="{app_id}">
    <uses-feature android:name="android.hardware.type.watch" />{perms}
    <queries>
        <intent>
            <action android:name="android.speech.action.RECOGNIZE_SPEECH" />
        </intent>
        <intent>
            <action android:name="android.intent.action.TTS_SERVICE" />
        </intent>
        <intent>
            <action android:name="androidx.wear.tiles.action.BIND_UPDATE_REQUESTER" />
        </intent>
    </queries>
    <application
        android:label="@string/app_name"
        android:icon="@mipmap/ic_launcher"
        android:allowBackup="false"
        android:supportsRtl="true"
        android:theme="@android:style/Theme.DeviceDefault.NoActionBar">
        <provider
            android:name="app.jarvis.urlapp.CrashLog$Init"
            android:authorities="{app_id}.urlapp_crashlog"
            android:exported="false"
            android:initOrder="1000" />
        <meta-data
            android:name="com.google.android.wearable.standalone"
            android:value="false" />
        <meta-data
            android:name="com.google.android.gms.version"
            android:value="@integer/google_play_services_version" />
        <activity
            android:name="app.jarvis.urlapp.WatchAskActivity"
            android:exported="true"
            android:launchMode="singleTask"
            android:label="@string/app_name">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <service
            android:name="app.jarvis.urlapp.WatchTile"
            android:exported="true"
            android:label="@string/app_name"
            android:icon="@mipmap/ic_launcher"
            android:permission="com.google.android.wearable.permission.BIND_TILE_PROVIDER">
            <intent-filter>
                <action android:name="androidx.wear.tiles.action.BIND_TILE_PROVIDER" />
            </intent-filter>
            <meta-data
                android:name="androidx.wear.tiles.PREVIEW"
                android:resource="@drawable/urlapp_tile_preview" />
        </service>
        <service
            android:name="app.jarvis.urlapp.WatchListener"
            android:exported="true">
            <intent-filter>
                <action android:name="com.google.android.gms.wearable.DATA_CHANGED" />
                <action android:name="com.google.android.gms.wearable.MESSAGE_RECEIVED" />
                <data android:scheme="wear" android:host="*" android:pathPrefix="/urlapp/" />
            </intent-filter>
        </service>
        <activity
            android:name="com.google.android.gms.common.api.GoogleApiActivity"
            android:exported="false"
            android:theme="@android:style/Theme.Translucent.NoTitleBar" />{alarm_parts}
    </application>
</manifest>
"""


def write_watch_resources(res, name, icon_bg, accent, phone_res):
    """워치 앱 리소스: 이름·색·폰 앱과 같은 아이콘·타일 미리보기·Data Layer 능력(urlapp_watch)."""
    def w(rel, text):
        f = res / rel
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(text, encoding="utf-8")
    w("values/strings.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="app_name">{android_string(name)}</string>
</resources>
""")
    w("values/colors.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="icon_bg">{icon_bg}</color>
    <color name="watch_accent">{accent}</color>
</resources>
""")
    w("values/wear.xml", """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string-array name="android_wear_capabilities" translatable="false">
        <item>urlapp_watch</item>
    </string-array>
</resources>
""")
    for d in phone_res.glob("mipmap-*"):
        for f in d.glob("ic_launcher*"):
            (res / d.name).mkdir(parents=True, exist_ok=True)
            shutil.copyfile(f, res / d.name / f.name)
    # 타일 고르는 화면의 미리보기 (검은 원 + 제목·줄 자리 + 강조색 '말하기' 단추)
    w("drawable/urlapp_tile_preview.xml", """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="192dp" android:height="192dp"
    android:viewportWidth="192" android:viewportHeight="192">
    <path android:fillColor="#FF000000" android:pathData="M96,0a96,96 0,1 1,0 192a96,96 0,1 1,0 -192z" />
    <path android:fillColor="#FFFFFFFF" android:pathData="M62,46h68a5,5 0,0 1,0 10h-68a5,5 0,0 1,0 -10z" />
    <path android:fillColor="#FF9AA0A6" android:pathData="M44,70h70a4,4 0,0 1,0 8h-70a4,4 0,0 1,0 -8z" />
    <path android:fillColor="@color/watch_accent" android:pathData="M124,70h24a4,4 0,0 1,0 8h-24a4,4 0,0 1,0 -8z" />
    <path android:fillColor="#FF9AA0A6" android:pathData="M44,86h60a4,4 0,0 1,0 8h-60a4,4 0,0 1,0 -8z" />
    <path android:fillColor="#FFFFFFFF" android:pathData="M116,86h32a4,4 0,0 1,0 8h-32a4,4 0,0 1,0 -8z" />
    <path android:fillColor="@color/watch_accent" android:pathData="M64,110h64a16,16 0,0 1,0 32h-64a16,16 0,0 1,0 -32z" />
    <path android:fillColor="#FF0B1220" android:pathData="M82,120h28a3,3 0,0 1,0 6h-28a3,3 0,0 1,0 -6z" />
    <path android:fillColor="#FF5F6368" android:pathData="M74,152h44a3,3 0,0 1,0 6h-44a3,3 0,0 1,0 -6z" />
</vector>
""")


def build_watch_apk(home, tc, java, javac, ks, pw, app_id, name, icon_bg, accent, phone_res, version_code, version_name,
                    out_dir, workdir, alarms=False):
    """--watch: 워치 앱 APK (같은 패키지·같은 서명). 타일 + 대화 화면 + 폰과의 Data Layer. 사이트 주소는 넣지 않는다."""
    p = tool_paths(tc)
    wd = workdir / "watch"
    res = wd / "res"
    res.mkdir(parents=True)
    write_watch_resources(res, name, icon_bg, accent, phone_res)
    libs = maven_libs(home, GMS_LIBS + TILES_LIBS)
    jars = [lib["jar"] for lib in libs]
    lib_zips, pkgs = lib_resources(p, wd, libs, "watch")
    run([p["aapt2"], "compile", "--dir", res, "-o", wd / "res.zip"], wd, "워치 리소스 컴파일(aapt2 compile)")
    (wd / "AndroidManifest.xml").write_text(watch_manifest_xml(app_id, alarms), encoding="utf-8")
    gen = wd / "gen"
    gen.mkdir()
    unsigned = wd / "unsigned.apk"
    run([p["aapt2"], "link", "-o", unsigned, "-I", p["android_jar"], "--manifest", wd / "AndroidManifest.xml",
         "--min-sdk-version", str(WATCH_MIN_SDK), "--target-sdk-version", str(TARGET_SDK),
         "--version-code", str(version_code), "--version-name", version_name, "--auto-add-overlay",
         "--java", gen, "--extra-packages", ":".join(pkgs), wd / "res.zip", *lib_zips], wd, "워치 앱 묶기(aapt2 link)")
    app = app_dex(tc, javac, java, wd, "워치 앱", sorted(WATCH_DIR.glob("*.java")) + [SHELL_DIR / "CrashLog.java", SHELL_DIR / "AlarmPlan.java"],
                  ["app/jarvis/urlapp/"], jars, gen, pkgs,
                  WATCH_MIN_SDK)
    lib_dex = dex_jars(home, tc, java, jars, WATCH_MIN_SDK, wd)
    with zipfile.ZipFile(unsigned, "a", compression=zipfile.ZIP_DEFLATED) as z:
        z.write(app, "classes.dex")
        for i, f in enumerate(lib_dex, start=2):
            z.write(f, f"classes{i}.dex")
    apk = out_dir / f"{app_id.split('.')[-1]}-watch-v{version_code}.apk"
    run([java, "-jar", p["apksigner"], "sign", "--ks", ks, "--ks-pass", f"file:{pw}", "--ks-key-alias", "urlapp",
         "--min-sdk-version", str(WATCH_MIN_SDK), "--v4-signing-enabled", "false", "--out", apk, unsigned],
        wd, "워치 앱 서명(apksigner)")
    run([java, "-jar", p["apksigner"], "verify", "--min-sdk-version", str(WATCH_MIN_SDK), apk], wd, "워치 앱 서명 검사")
    bad = check_alignment(apk)
    if bad:
        raise Fail(f"워치 APK 정렬 문제: {', '.join(bad[:5])}")
    b = badging(p["aapt2"], apk, wd)
    if b.get("package") != app_id or b.get("version_code") != version_code:
        raise Fail(f"만든 워치 APK 의 정보가 예상과 다릅니다: {b}")
    return apk


def write_voice_icon(res, label, bg, accent):
    """--voice-icon: 대화 창을 바로 여는 두 번째 앱 아이콘(이름 label). 바탕 bg 위 강조색 동그라미 + 마이크."""
    def w(rel, text):
        p = res / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(text, encoding="utf-8")
    w("values/voice_icon.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="voice_icon_name">{android_string(label)}</string>
    <color name="voice_icon_bg">{bg}</color>
    <color name="voice_icon_accent">{accent}</color>
</resources>
""")
    mic = ("M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 "
           "-5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z")
    # 108×108 캔버스(적응형 아이콘), 가운데 지름 52 동그라미 + 1.6배 마이크 (Material Icons "mic", Apache-2.0)
    w("drawable/urlapp_voice_fg.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp"
    android:viewportWidth="108" android:viewportHeight="108">
    <path android:fillColor="@color/voice_icon_accent" android:pathData="M54,28a26,26 0,1 1,0 52a26,26 0,1 1,0 -52z" />
    <group android:translateX="34.8" android:translateY="34.8" android:scaleX="1.6" android:scaleY="1.6">
        <path android:fillColor="@color/voice_icon_bg" android:pathData="{mic}" />
    </group>
</vector>
""")
    w("mipmap-anydpi-v26/ic_voice.xml", """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/voice_icon_bg" />
    <foreground android:drawable="@drawable/urlapp_voice_fg" />
</adaptive-icon>
""")
    w("mipmap/ic_voice.xml", """<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item><shape android:shape="oval"><solid android:color="@color/voice_icon_bg" /></shape></item>
    <item android:drawable="@drawable/urlapp_voice_fg" />
</layer-list>
""")


HOTWORD_ICON = """<?xml version="1.0" encoding="utf-8"?>
<!-- '하이 자비스' 듣는 중 알림의 작은 아이콘 (마이크, Material Icons "mic", Apache-2.0) -->
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11H5c0,3.41 2.72,6.23 6,6.72V21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z" />
</vector>
"""

CALL_ICON = """<?xml version="1.0" encoding="utf-8"?>
<!-- 이어폰 통화 모드 알림의 작은 아이콘 (헤드셋 마이크, Material Icons "headset_mic", Apache-2.0) -->
<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp"
    android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="M12,1c-4.97,0 -9,4.03 -9,9v7c0,1.66 1.34,3 3,3h3v-8H5v-2c0,-3.87 3.13,-7 7,-7s7,3.13 7,7v2h-4v8h4v1h-7v2h6c1.66,0 3,-1.34 3,-3V10c0,-4.97 -4.03,-9 -9,-9z" />
</vector>
"""

ALARM_ICON = """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="M22,5.72l-4.6,-3.86 -1.29,1.53 4.6,3.86L22,5.72zM7.88,3.39L6.6,1.86 2,5.71l1.29,1.53 4.59,-3.85zM12.5,8L11,8v6l4.75,2.85 0.75,-1.23 -4,-2.37L12.5,8zM12,4c-4.97,0 -9,4.03 -9,9s4.02,9 9,9c4.97,0 9,-4.03 9,-9s-4.03,-9 -9,-9zM12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z" />
</vector>
"""  # 알람 알림 아이콘 (Material Icons "alarm", Apache-2.0)
NOTIFY_ICON = """<?xml version="1.0" encoding="utf-8"?>
<!-- 앱 알림의 작은 아이콘 (종 모양, Material Icons "notifications", Apache-2.0) -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.89,2 2,2zM18,16v-5c0,-3.07 -1.64,-5.64 -4.5,-6.32V4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.63,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z" />
</vector>
"""

CARD_NOTIFY_ICON = """<?xml version="1.0" encoding="utf-8"?>
<!-- 카드 자동 등록 알림의 작은 아이콘 (영수증 모양, Material Icons "receipt", Apache-2.0) -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="#FFFFFFFF"
        android:pathData="M18,17H6v-2h12V17zM18,13H6v-2h12V13zM18,9H6V7h12V9zM3,22l1.5,-1.5L6,22l1.5,-1.5L9,22l1.5,-1.5L12,22l1.5,-1.5L15,22l1.5,-1.5L18,22l1.5,-1.5L21,22V2l-1.5,1.5L18,2l-1.5,1.5L15,2l-1.5,1.5L12,2l-1.5,1.5L9,2L7.5,3.5L6,2L4.5,3.5L3,2V22z" />
</vector>
"""


def load_cards_config(path):
    """카드 자동 등록 설정(사이트별 JSON)을 읽고 꼭 필요한 칸을 확인한다."""
    try:
        c = json.loads(Path(path).read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise Fail(f"카드 설정을 읽을 수 없습니다: {path} ({e})")
    owners = c.get("owners")
    if not (isinstance(owners, list) and owners and all(isinstance(o, str) and o.strip() for o in owners)):
        raise Fail("카드 설정의 owners(담당자 목록)가 비었거나 이상합니다.")
    for k in ("add", "history", "delete"):
        if not (isinstance(c.get(k), dict) and isinstance(c[k].get("path"), str) and c[k]["path"].startswith("/")):
            raise Fail(f"카드 설정의 {k}.path 가 없습니다 (/로 시작하는 사이트 안 주소).")
    if not isinstance(c["add"].get("body"), dict):
        raise Fail("카드 설정의 add.body 가 없습니다.")
    d = c.get("default_category")
    if not (isinstance(d, list) and len(d) == 2):
        raise Fail("카드 설정의 default_category 는 [대분류, 중분류] 두 칸이어야 합니다.")
    for r in c.get("rules", []):
        if not (isinstance(r, dict) and r.get("large") and isinstance(r.get("keywords"), list)):
            raise Fail(f"카드 설정의 규칙 모양이 이상합니다: {str(r)[:80]}")
    return c


def mix(hex_color, other, t):
    a = [int(hex_color[i:i + 2], 16) for i in (1, 3, 5)]
    b = [int(other[i:i + 2], 16) for i in (1, 3, 5)]
    return "#%02X%02X%02X" % tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def parse_widget_sizes(text):
    """--widget-sizes "4x2,3x2,2x2,4x1" → [(4, 2), (3, 2), (2, 2), (4, 1)] (가로 2~5칸, 세로 1~4칸, 1~4개, 겹치지 않게)."""
    if not text or text == "none":
        return []
    out = []
    for part in re.split(r"[,\s]+", str(text).strip().lower()):
        if not part:
            continue
        m = re.fullmatch(r"([2-5])[x×*]([1-4])", part)
        if not m:
            raise Fail(f"--widget-sizes 는 4x2,3x2,2x2 처럼 가로x세로 칸 수입니다 (가로 2~5, 세로 1~4): {part}")
        size = (int(m.group(1)), int(m.group(2)))
        if size in out:
            raise Fail(f"--widget-sizes 에 같은 크기가 두 번 있습니다: {part}")
        out.append(size)
    if not 1 <= len(out) <= 4:
        raise Fail("--widget-sizes 는 1~4개입니다.")
    return out


def widget_alt_options(script_text):
    """두 번째 위젯의 스크롤 여부와 크기들: (scroll, [(가로, 세로), …]) — 크기가 없으면 []."""
    scroll = bool(WIDGET_ALT_SCROLL_RE.search(script_text or ""))
    m = WIDGET_ALT_SIZES_RE.search(script_text or "")
    sizes = parse_widget_sizes(m.group(1)) if m else []
    if len(sizes) > 3:
        raise Fail("위젯 스크립트의 urlapp:alt-sizes 는 3개까지입니다.")
    return scroll, sizes


def size_rows(size, rows):
    """그 크기에 들어가는 줄 수: 세로 한 칸에 약 2줄, 가로 2칸이면 1줄 덜 (제목·아래 줄 자리).
    세로 1칸(4×1 등)은 가로 한 줄 모양이라 첫 줄 하나만."""
    w, h = size
    if h == 1:
        return 1
    fit = max(1, h * 2 - (1 if w <= 2 else 0))
    return max(1, min(rows, fit))


def widget_rows(script_text, alt=False):
    """위젯 스크립트가 "// urlapp:rows N" 으로 정한 줄 수 (기본 4, 1~8).
    alt=True: 두 번째 위젯의 줄 수 "// urlapp:alt-rows N" (없으면 첫 위젯과 같다)."""
    m = (WIDGET_ALT_ROWS_RE if alt else WIDGET_ROWS_RE).search(script_text or "")
    if not m:
        return widget_rows(script_text) if alt else 4
    n = int(m.group(1))
    if not 1 <= n <= 8:
        raise Fail(f"위젯 스크립트의 urlapp:{'alt-rows' if alt else 'rows'} 는 1~8 이어야 합니다: {n}")
    return n


def widget_refresh_min(script_text):
    """위젯 스크립트가 "// urlapp:refresh-min N" 으로 정한 자동 새로고침 간격(분). 없으면 0 (단추·자동 새로고침 없음).
    5~1440 분. 앱을 열지 않고 보이지 않는 웹 화면으로 사이트를 열어 새로 고치므로, 앱의 로그인 쿠키가 살아 있어야 한다."""
    m = WIDGET_REFRESH_RE.search(script_text or "")
    if not m:
        return 0
    n = int(m.group(1))
    if not 5 <= n <= 1440:
        raise Fail(f"위젯 스크립트의 urlapp:refresh-min 은 5~1440 분이어야 합니다: {n}")
    return n


def widget_refresh_plan(script_text):
    """위젯 자동 새로고침의 방식·때 (스크립트의 지시):
      // urlapp:refresh-offline [주소 …]  사이트를 열지 않고 앱 안 빈 페이지(같은 출처)에서 스크립트만 — 사이트 서버(Cloud Run 등)를
                                         깨우지 않는다. 주소를 적으면 그 주소들로만 요청이 나간다 (Gemini·사이트 서버는 늘 막힘)
      // urlapp:refresh-hours 8-20        08:00~19:59 에만 자동 (단추·앱 열기는 언제나)
      // urlapp:refresh-days mon-fri      그 요일에만 자동 (mon-fri, 1-5, 월,수,금 …)
    → (offline, 허락 주소 목록, [시작, 끝] 또는 None, 요일 목록 또는 None)"""
    text = script_text or ""
    m = WIDGET_OFFLINE_RE.search(text)
    offline = m is not None
    allow = []
    for h in (m.group(1) or "").split() if m else []:
        h = h.strip().lower()
        if not re.fullmatch(r"[a-z0-9](?:[a-z0-9-]*[a-z0-9])?(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+", h):
            raise Fail(f"urlapp:refresh-offline 의 주소가 이상합니다 (호스트 이름만, 예: firestore.googleapis.com): {h}")
        if h not in allow:
            allow.append(h)
    hours = None
    m = WIDGET_HOURS_RE.search(text)
    if m:
        hm = re.fullmatch(r"(\d{1,2})\s*-\s*(\d{1,2})", m.group(1))
        if not hm or not (0 <= int(hm.group(1)) <= 23 and 1 <= int(hm.group(2)) <= 24) or int(hm.group(1)) == int(hm.group(2)):
            raise Fail(f"urlapp:refresh-hours 는 '시작-끝' 시각입니다 (예: 8-20): {m.group(1)}")
        hours = [int(hm.group(1)), int(hm.group(2))]
    days = None
    m = WIDGET_DAYS_RE.search(text)
    if m:
        out = []
        for part in re.split(r"[,\s]+", m.group(1).strip().lower()):
            if not part:
                continue
            rng = part.split("-")
            try:
                nums = [int(x) if x.isdigit() else DAY_NAMES[x] for x in rng]
            except KeyError:
                raise Fail(f"urlapp:refresh-days 요일을 모르겠습니다: {part} (mon-fri, 1-5, 월,수,금 …)")
            if len(nums) == 1:
                rng_days = nums
            elif len(nums) == 2 and nums[0] <= nums[1]:
                rng_days = list(range(nums[0], nums[1] + 1))
            else:
                raise Fail(f"urlapp:refresh-days 범위가 이상합니다: {part}")
            for d in rng_days:
                if not 1 <= d <= 7:
                    raise Fail(f"urlapp:refresh-days 는 1(월)~7(일)입니다: {part}")
                if d not in out:
                    out.append(d)
        days = sorted(out) or None
    return offline, allow, hours, days


def widget_labels(script_text):
    """위젯 목록에 보일 이름: "// urlapp:label 이름"(첫 위젯), "// urlapp:alt-label 이름"(두 번째 위젯, 있으면 생김)."""
    out = {"label": None, "alt-label": None}
    for kind, value in WIDGET_LABEL_RE.findall(script_text or ""):
        if len(value) > 30:
            raise Fail(f"위젯 이름은 30자까지입니다: {value}")
        out[kind] = value
    return out["label"], out["alt-label"]


def write_widget_resources(res, accent, rows=4, label=None, alt_label=None, alt_rows=None, dark_bg=None,
                           sizes=(), mic=False, alt_scroll=False, alt_sizes=(), feed_label=None, feed_sizes=()):
    """홈 화면 위젯의 모양 (RemoteViews 로 그릴 수 있는 LinearLayout·TextView·ImageView 만 쓴다).
    dark_bg 가 있으면(--widget-style dark) 기기의 밝은/어두운 모드와 상관없이 그 바탕색의 어두운 위젯으로 만든다.
    rows: 줄 수. 4줄이 넘으면 처음 크기를 세 칸 높이로 한다 (이미 놓인 위젯은 사용자가 늘린다).
    alt_label 이 있으면 두 번째 위젯의 모양(urlapp_widget_alt, 줄 수 alt_rows)과 크기 정보도 따로 만든다.
    sizes 가 있으면 첫 크기는 첫 위젯, 두·세 번째 크기는 같은 내용의 위젯(urlapp_widget_s2·_s3)으로 크기별로 만든다.
    mic 이면 제목 줄에 마이크 단추(w_mic: 앱을 열고 음성 대화)를 둔다.
    feed_label 이 있으면(--feed-widget) 앱이 직접 읽는 JSON 위젯(urlapp_widget_feed: ⟳·정류장 단추, FEED_ROWS 줄)도 만든다."""
    def w(rel, text):
        f = res / rel
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(text, encoding="utf-8")

    def colors(vals):
        return ('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
                + "".join(f'    <color name="{k}">{v}</color>\n' for k, v in vals.items()) + "</resources>\n")

    night = {"widget_bg": "#1E293B", "widget_title": "#F1F5F9", "widget_label": "#94A3B8", "widget_value": "#F8FAFC",
             "widget_note": "#64748B", "widget_accent": mix(accent, "#FFFFFF", 0.35), "widget_negative": "#FB7185"}
    if dark_bg:
        night = dict(night, widget_bg=dark_bg, widget_label=mix(dark_bg, "#FFFFFF", 0.6),
                     widget_note=mix(dark_bg, "#FFFFFF", 0.42), widget_accent=accent)
        w("values/widget_colors.xml", colors(night))
    else:
        w("values/widget_colors.xml", colors({
            "widget_bg": "#FFFFFF", "widget_title": "#0F172A", "widget_label": "#64748B", "widget_value": "#0F172A",
            "widget_note": "#94A3B8", "widget_accent": accent, "widget_negative": "#E11D48"}))
    w("values-night/widget_colors.xml", colors(night))
    names = "".join(f'    <string name="{k}">{android_string(v)}</string>\n'
                    for k, v in (("widget_name", label), ("widget_alt_name", alt_label), ("widget_feed_name", feed_label)) if v)
    w("values/widget_strings.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="widget_desc">앱의 요약을 홈 화면에 보여 줍니다</string>
    <string name="widget_hint">앱을 열고 로그인하면 여기에 요약이 보여요</string>
    <string name="widget_refresh">새로 고침</string>
    <string name="widget_mic">마이크 모드</string>
    <string name="widget_settings">위젯 꾸미기</string>
{names}</resources>
""")
    w("values-en/widget_strings.xml", """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="widget_desc">Shows the app\\'s summary on the home screen</string>
    <string name="widget_hint">Open the app (and log in) to fill this widget</string>
    <string name="widget_refresh">Refresh</string>
    <string name="widget_mic">Voice mode</string>
    <string name="widget_settings">Widget style</string>
</resources>
""")
    w("drawable/urlapp_widget_refresh.xml", """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="20dp" android:height="20dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="@color/widget_label"
        android:pathData="M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z" />
</vector>
""")
    if mic:
        # 마이크 단추: 강조색 동그라미 + 마이크 (Material Icons "mic", Apache-2.0)
        w("drawable/urlapp_widget_mic_bg.xml", """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="@color/widget_accent" />
</shape>
""")
        w("drawable/urlapp_widget_mic.xml", """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="20dp" android:height="20dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="@color/widget_bg"
        android:pathData="M12,14c1.66,0 2.99,-1.34 2.99,-3L15,5c0,-1.66 -1.34,-3 -3,-3S9,3.34 9,5v6c0,1.66 1.34,3 3,3zM17.3,11c0,3 -2.54,5.1 -5.3,5.1S6.7,14 6.7,11L5,11c0,3.41 2.72,6.23 6,6.72L11,21h2v-3.28c3.28,-0.48 6,-3.3 6,-6.72h-1.7z" />
</vector>
""")
    w("drawable/urlapp_widget_bg.xml", """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/widget_bg" />
    <corners android:radius="22dp" />
</shape>
""")
    def layout(n, name, info, size=None, scroll=False):
        compact = bool(size and size[0] <= 2)  # 가로 2칸: 글자를 줄이고 앱 아이콘을 뺀다
        label_sp, value_sp, pad = (12, 14, 12) if compact else (13, 16, 16)
        # 넘겨 보는 목록 (두 번째 위젯의 alt-scroll): 줄 대신 ListView 하나 — 줄은 urlapp_widget_item 모양으로 그린다
        list_xml = """
    <FrameLayout
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:paddingStart="10dp"
        android:paddingEnd="10dp">
        <ListView
            android:id="@+id/w_list"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:divider="@null"
            android:dividerHeight="0dp"
            android:fadingEdgeLength="14dp"
            android:requiresFadingEdge="vertical"
            android:scrollbars="vertical" />
        <TextView
            android:id="@+id/w_empty"
            android:layout_width="match_parent"
            android:layout_height="match_parent"
            android:gravity="center"
            android:text="@string/widget_hint"
            android:textColor="@color/widget_list_sub"
            android:textSize="13sp" />
    </FrameLayout>"""
        rows_xml = list_xml if scroll else "".join(f"""
    <LinearLayout
        android:id="@+id/w_row{i}"
        android:layout_width="match_parent"
        android:layout_height="0dp"
        android:layout_weight="1"
        android:gravity="center_vertical"
        android:orientation="horizontal"
        android:visibility="gone">
        <TextView
            android:id="@+id/w_label{i}"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:ellipsize="end"
            android:maxLines="1"
            android:textColor="@color/widget_label"
            android:textSize="{label_sp}sp" />
        <TextView
            android:id="@+id/w_value{i}"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginStart="6dp"
            android:maxLines="1"
            android:textColor="@color/widget_value"
            android:textSize="{value_sp}sp"
            android:textStyle="bold" />
    </LinearLayout>""" for i in range(1, n + 1))
        icon_xml = "" if compact else """
        <ImageView
            android:layout_width="22dp"
            android:layout_height="22dp"
            android:importantForAccessibility="no"
            android:src="@mipmap/ic_launcher" />"""
        mic_xml = """
        <ImageView
            android:id="@+id/w_mic"
            android:layout_width="32dp"
            android:layout_height="32dp"
            android:layout_marginStart="4dp"
            android:background="@drawable/urlapp_widget_mic_bg"
            android:contentDescription="@string/widget_mic"
            android:padding="6dp"
            android:src="@drawable/urlapp_widget_mic"
            android:visibility="gone" />""" if mic else ""
        # 바탕은 따로 그린 그림(w_bg) — 위젯 설정의 투명도를 그 그림의 알파로 (RemoteViews 는 배경 알파를 못 바꾼다)
        if scroll:
            # 카드 목록 (2026-11-28 사용자: 네이버 캘린더 '목록' 위젯처럼) — 흰 머리 줄 [아이콘] 제목 날짜 [새로고침][마이크],
            # 아래는 옅은 회색 바탕에 날짜 묶음 제목 줄(urlapp_widget_group)과 왼쪽 색 막대가 있는 흰 카드(urlapp_widget_item).
            # 머리 줄 높이(52dp)는 바탕 그림(urlapp_widget_list_bg)의 흰 부분 높이와 같아야 한다.
            # 그리는 코드가 만지는 id(w_title·w_date·w_note·w_refresh·w_mic·w_list·w_empty)는 모두 있어야 한다 (없으면 위젯이 깨짐).
            w(f"layout/{name}.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/w_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent">
<ImageView
    android:id="@+id/w_bg"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:importantForAccessibility="no"
    android:scaleType="fitXY"
    android:src="@drawable/urlapp_widget_list_bg" />
<LinearLayout
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="52dp"
        android:gravity="center_vertical"
        android:orientation="horizontal"
        android:paddingStart="16dp"
        android:paddingEnd="{8 if mic else 10}dp">{icon_xml}
        <TextView
            android:id="@+id/w_title"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginStart="8dp"
            android:ellipsize="end"
            android:maxLines="1"
            android:text="@string/app_name"
            android:textColor="@color/widget_list_title"
            android:textSize="17sp"
            android:textStyle="bold" />
        <TextView
            android:id="@+id/w_date"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_marginStart="8dp"
            android:layout_weight="1"
            android:ellipsize="end"
            android:maxLines="1"
            android:textColor="@color/widget_list_title"
            android:textSize="16sp" />
        <ImageView
            android:id="@+id/w_refresh"
            android:layout_width="34dp"
            android:layout_height="34dp"
            android:padding="6dp"
            android:contentDescription="@string/widget_refresh"
            android:src="@drawable/urlapp_widget_refresh_list"
            android:visibility="gone" />{mic_xml}
    </LinearLayout>{list_xml}
    <TextView
        android:id="@+id/w_note"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:maxLines="1"
        android:paddingStart="16dp"
        android:paddingTop="2dp"
        android:paddingEnd="16dp"
        android:paddingBottom="8dp"
        android:text="@string/widget_hint"
        android:textColor="@color/widget_list_sub"
        android:textSize="10sp" />
</LinearLayout>
</FrameLayout>
""")
        elif size and size[1] == 1:
            # 세로 1칸 (예: 4×1, 2026-11-20 사용자 요청): 가로 한 줄 — [아이콘] 제목 / 첫 줄(또는 안내) [새로고침][마이크].
            # 그리는 코드가 만지는 id(w_title·w_row1·w_label1·w_value1·w_note·w_refresh·w_mic)는 모두 있어야 한다 (없으면 위젯이 깨짐).
            w(f"layout/{name}.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/w_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent">
<ImageView
    android:id="@+id/w_bg"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:importantForAccessibility="no"
    android:scaleType="fitXY"
    android:src="@drawable/urlapp_widget_bg" />
<LinearLayout
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:paddingStart="{pad}dp"
    android:paddingTop="4dp"
    android:paddingEnd="{pad - 4 if mic else pad}dp"
    android:paddingBottom="4dp">
{icon_xml}
    <LinearLayout
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_marginStart="{0 if compact else 10}dp"
        android:layout_weight="1"
        android:orientation="vertical">
        <TextView
            android:id="@+id/w_title"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="1"
            android:text="@string/app_name"
            android:textColor="@color/widget_title"
            android:textSize="14sp"
            android:textStyle="bold" />
        <LinearLayout
            android:id="@+id/w_row1"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:gravity="center_vertical"
            android:orientation="horizontal"
            android:visibility="gone">
            <TextView
                android:id="@+id/w_label1"
                android:layout_width="0dp"
                android:layout_height="wrap_content"
                android:layout_weight="1"
                android:ellipsize="end"
                android:maxLines="1"
                android:textColor="@color/widget_label"
                android:textSize="12sp" />
            <TextView
                android:id="@+id/w_value1"
                android:layout_width="wrap_content"
                android:layout_height="wrap_content"
                android:layout_marginStart="6dp"
                android:maxLines="1"
                android:textColor="@color/widget_value"
                android:textSize="13sp"
                android:textStyle="bold" />
        </LinearLayout>
        <TextView
            android:id="@+id/w_note"
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:ellipsize="end"
            android:maxLines="1"
            android:text="@string/widget_hint"
            android:textColor="@color/widget_note"
            android:textSize="10sp" />
    </LinearLayout>
    <ImageView
        android:id="@+id/w_refresh"
        android:layout_width="30dp"
        android:layout_height="30dp"
        android:padding="5dp"
        android:contentDescription="@string/widget_refresh"
        android:src="@drawable/urlapp_widget_refresh"
        android:visibility="gone" />{mic_xml}
</LinearLayout>
</FrameLayout>
""")
        else:
            w(f"layout/{name}.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/w_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent">
<ImageView
    android:id="@+id/w_bg"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:importantForAccessibility="no"
    android:scaleType="fitXY"
    android:src="@drawable/urlapp_widget_bg" />
<LinearLayout
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:paddingStart="{pad}dp"
    android:paddingTop="12dp"
    android:paddingEnd="{pad - 4 if mic else pad}dp"
    android:paddingBottom="10dp">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginBottom="4dp"
        android:gravity="center_vertical"
        android:orientation="horizontal">
{icon_xml}
        <TextView
            android:id="@+id/w_title"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_marginStart="{0 if compact else 8}dp"
            android:layout_weight="1"
            android:ellipsize="end"
            android:maxLines="1"
            android:text="@string/app_name"
            android:textColor="@color/widget_title"
            android:textSize="{13 if compact else 14}sp"
            android:textStyle="bold" />
        <ImageView
            android:id="@+id/w_refresh"
            android:layout_width="30dp"
            android:layout_height="30dp"
            android:padding="5dp"
            android:contentDescription="@string/widget_refresh"
            android:src="@drawable/urlapp_widget_refresh"
            android:visibility="gone" />{mic_xml}
    </LinearLayout>{rows_xml}
    <TextView
        android:id="@+id/w_note"
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:ellipsize="end"
        android:maxLines="1"
        android:text="@string/widget_hint"
        android:textColor="@color/widget_note"
        android:textSize="10sp" />
</LinearLayout>
</FrameLayout>
""")
        tall = n > 4 or scroll
        cw, ch = size or (3, 3 if tall else 2)
        # 기본 크기. 예전 계산(n칸 = 70n-30dp)은 칸이 좁던 시절 값이라, 칸이 넓은 요즘 런처(삼성 4·5열 등)에서는
        # 4칸 위젯이 3칸에 들어가 '3×2'로 보였다 (2026-11-20 사용자 "4X2 위젯도 만들어줘"). 4·5열 격자 모두에서
        # 원하는 칸 수가 되도록 고른 값 (안드로이드 12+ 는 targetCell 도 함께 본다).
        # 2칸 높이는 125dp: 삼성 런처는 targetCell 을 따르지 않고 최소 높이로 칸을 세는데, 폴드 펼친 화면은 칸이 낮아
        # 150dp 면 '4×2' 가 '4×3' 으로 보였다 (2026-11-28 사용자 위젯 목록 캡처 — '자비스'·'자비스 할 일' 모두 4X3).
        # 칸이 높은 화면(덮개 화면 4×5 등)에서 1칸으로 줄지 않을 만큼은 남긴 값 (실기기 칸 크기는 추정).
        min_w = {1: 40, 2: 130, 3: 210, 4: 300, 5: 380}[cw]
        min_h = {1: 50, 2: 125, 3: 270, 4: 400}[ch]
        w(f"xml/{info}.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<appwidget-provider xmlns:android="http://schemas.android.com/apk/res/android"
    android:description="@string/widget_desc"
    android:initialLayout="@layout/{name}"
    android:minWidth="{min_w}dp"
    android:minHeight="{min_h}dp"
    android:minResizeWidth="{min(110, min_w)}dp"
    android:minResizeHeight="{min(130 if tall else 90, min_h)}dp"
    android:previewLayout="@layout/{name}"
    android:resizeMode="horizontal|vertical"
    android:targetCellWidth="{cw}"
    android:targetCellHeight="{ch}"
    android:configure="app.jarvis.urlapp.WidgetSettingsActivity"
    android:widgetFeatures="reconfigurable|configuration_optional"
    android:updatePeriodMillis="0"
    android:widgetCategory="home_screen" />
""")

    main_rows = size_rows(sizes[0], rows) if sizes else rows
    layout(main_rows, "urlapp_widget", "urlapp_widget_info", sizes[0] if sizes else None)
    counts = f'    <integer name="urlapp_widget_rows">{main_rows}</integer>\n'
    if sizes and sizes[0][1] == 1:
        counts += '    <integer name="urlapp_widget_oneline">1</integer>\n'
    for i, size in enumerate(sizes[1:4], start=2):  # 같은 내용, 다른 크기
        n_i = size_rows(size, rows)
        layout(n_i, f"urlapp_widget_s{i}", f"urlapp_widget_s{i}_info", size)
        counts += f'    <integer name="urlapp_widget_s{i}_rows">{n_i}</integer>\n'
        if size[1] == 1:  # 가로 한 줄 모양: 줄이 없을 때만 아래 안내(w_note)를 보인다
            counts += f'    <integer name="urlapp_widget_s{i}_oneline">1</integer>\n'
    if alt_label:
        alt_n = alt_rows or rows
        layout(alt_n, "urlapp_widget_alt", "urlapp_widget_alt_info", alt_sizes[0] if alt_sizes else None, alt_scroll)
        # 목록 모양에는 고정 줄(w_row1…)이 없다 — 줄 수 0 (위젯이 모양에 없는 줄을 건드리면 홈 화면에서 깨진다)
        counts += f'    <integer name="urlapp_widget_alt_rows">{0 if alt_scroll else alt_n}</integer>\n'
        if alt_scroll:
            counts += '    <integer name="urlapp_widget_alt_list">1</integer>\n'
        for i, size in enumerate(alt_sizes[1:3], start=2):  # 두 번째 위젯의 다른 크기 (예: 4×2)
            n_i = alt_n if alt_scroll else size_rows(size, alt_n)
            layout(n_i, f"urlapp_widget_alt{i}", f"urlapp_widget_alt{i}_info", size, alt_scroll)
            counts += f'    <integer name="urlapp_widget_alt{i}_rows">{0 if alt_scroll else n_i}</integer>\n'
            if alt_scroll:
                counts += f'    <integer name="urlapp_widget_alt{i}_list">1</integer>\n'
        if alt_scroll:  # 카드 목록의 한 줄 (카드) · 묶음 제목 줄 · 색 · 그림
            list_colors = {
                "values": {"widget_list_head": "#FFFFFF", "widget_list_body": "#F1F2F5", "widget_list_card": "#FFFFFF",
                           "widget_list_line": "#E4E6EA", "widget_list_title": "#1F2329", "widget_list_sub": "#868C96",
                           "widget_list_neg": "#E5484D", "widget_list_pos": "#1E9E64", "widget_bar_neg": "#F2729B",
                           "widget_bar_pos": "#2DB87C", "widget_bar_up": "#5B8DEF", "widget_bar_dim": "#B6BDC8"},
                "values-night": {"widget_list_head": "#24272C", "widget_list_body": "#16181B", "widget_list_card": "#272A30",
                                 "widget_list_line": "#33373D", "widget_list_title": "#F1F3F5", "widget_list_sub": "#9AA1AB",
                                 "widget_list_neg": "#FF6B81", "widget_list_pos": "#4CD69A", "widget_bar_neg": "#F2729B",
                                 "widget_bar_pos": "#3CCB8C", "widget_bar_up": "#6E9BF2", "widget_bar_dim": "#6B7280"},
            }
            for folder, vals in list_colors.items():
                w(f"{folder}/widget_list_colors.xml", colors(vals))
            w("drawable/urlapp_widget_list_bg.xml", """<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item>
        <shape android:shape="rectangle">
            <solid android:color="@color/widget_list_body" />
            <corners android:radius="22dp" />
        </shape>
    </item>
    <item android:gravity="top" android:height="52dp">
        <shape android:shape="rectangle">
            <solid android:color="@color/widget_list_head" />
            <corners android:topLeftRadius="22dp" android:topRightRadius="22dp"
                android:bottomLeftRadius="0dp" android:bottomRightRadius="0dp" />
        </shape>
    </item>
    <item android:gravity="top" android:top="52dp" android:height="1dp">
        <shape android:shape="rectangle">
            <solid android:color="@color/widget_list_line" />
        </shape>
    </item>
</layer-list>
""")
            w("drawable/urlapp_widget_card.xml", """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/widget_list_card" />
    <corners android:radius="12dp" />
</shape>
""")
            w("drawable/urlapp_widget_bar.xml", """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="#FFFFFFFF" />
    <corners android:radius="2dp" />
</shape>
""")
            w("drawable/urlapp_widget_refresh_list.xml", """<?xml version="1.0" encoding="utf-8"?>
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="20dp" android:height="20dp" android:viewportWidth="24" android:viewportHeight="24">
    <path android:fillColor="@color/widget_list_sub"
        android:pathData="M17.65,6.35C16.2,4.9 14.21,4 12,4c-4.42,0 -7.99,3.58 -7.99,8s3.57,8 7.99,8c3.73,0 6.84,-2.55 7.73,-6h-2.08c-0.82,2.33 -3.04,4 -5.65,4 -3.31,0 -6,-2.69 -6,-6s2.69,-6 6,-6c1.66,0 3.14,0.69 4.22,1.78L13,11h7V4l-2.35,2.35z" />
</vector>
""")
            # 카드: 바깥 틀(w_item, 위아래 여백 — 목록은 줄의 margin 을 무시한다) 안에 흰 둥근 카드.
            # 왼쪽 막대(w_item_bar)는 흰 그림을 코드가 tone 색으로 칠한다 (setColorFilter).
            w("layout/urlapp_widget_item.xml", """<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/w_item"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:paddingTop="3dp"
    android:paddingBottom="3dp">
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:background="@drawable/urlapp_widget_card"
        android:gravity="center_vertical"
        android:minHeight="50dp"
        android:orientation="horizontal"
        android:paddingStart="12dp"
        android:paddingTop="11dp"
        android:paddingEnd="14dp"
        android:paddingBottom="11dp">
        <ImageView
            android:id="@+id/w_item_bar"
            android:layout_width="4dp"
            android:layout_height="match_parent"
            android:minHeight="26dp"
            android:importantForAccessibility="no"
            android:scaleType="fitXY"
            android:src="@drawable/urlapp_widget_bar" />
        <LinearLayout
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_marginStart="12dp"
            android:layout_weight="1"
            android:orientation="vertical">
            <TextView
                android:id="@+id/w_item_label"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:ellipsize="end"
                android:maxLines="2"
                android:textColor="@color/widget_list_title"
                android:textSize="15sp" />
            <TextView
                android:id="@+id/w_item_sub"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="2dp"
                android:ellipsize="end"
                android:maxLines="1"
                android:textColor="@color/widget_list_sub"
                android:textSize="12sp"
                android:visibility="gone" />
        </LinearLayout>
        <TextView
            android:id="@+id/w_item_value"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginStart="8dp"
            android:maxLines="1"
            android:textColor="@color/widget_list_sub"
            android:textSize="12sp"
            android:textStyle="bold" />
    </LinearLayout>
</FrameLayout>
""")
            # 묶음 제목 줄 (예: '28. 금  오늘', '지난 할 일  2개', '기한 없음')
            w("layout/urlapp_widget_group.xml", """<?xml version="1.0" encoding="utf-8"?>
<LinearLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/w_group"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:baselineAligned="true"
    android:orientation="horizontal"
    android:paddingStart="6dp"
    android:paddingTop="10dp"
    android:paddingEnd="6dp"
    android:paddingBottom="5dp">
    <TextView
        android:id="@+id/w_group_title"
        android:layout_width="wrap_content"
        android:layout_height="wrap_content"
        android:maxLines="1"
        android:textColor="@color/widget_list_title"
        android:textSize="15sp"
        android:textStyle="bold" />
    <TextView
        android:id="@+id/w_group_sub"
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_marginStart="8dp"
        android:layout_weight="1"
        android:ellipsize="end"
        android:maxLines="1"
        android:textColor="@color/widget_list_sub"
        android:textSize="12sp" />
</LinearLayout>
""")
    if feed_label:
        counts += write_feed_widget(w, feed_sizes or FEED_SIZES_DEFAULT)
    w("values/widget_rows.xml", '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' + counts + "</resources>\n")


def feed_rows(size):
    """버스 위젯 한 크기의 줄 수: 세로 1칸은 한 줄(가로 한 줄 모양), 세로 3칸 이상이면 FEED_ROWS(가로 2칸이면 덜), 그 밖은 size_rows."""
    w_, h_ = size
    if h_ == 1:
        return 1
    if h_ >= 3 and w_ >= 3:
        return FEED_ROWS
    return size_rows(size, FEED_ROWS)


def write_feed_widget(w, sizes):
    """--feed-widget 위젯 모양들 (WidgetProviderFeed[2|3|4] 가 그림). 크기마다 모양 urlapp_widget_feed[2|3|4]·정보 xml 을 만들고,
    widget_rows.xml 에 넣을 줄 수(_rows)·가로 한 줄 표시(_oneline)를 돌려준다.
      보통(가로 3칸 이상): [아이콘 제목 … 정류장⇄ ⟳] / 줄 / 아래 줄
      좁은 것(가로 2칸): [제목 … ⟳] / 줄 / [아래 줄 … 정류장⇄]  (글자를 줄이고 아이콘을 뺀다)
      가로 한 줄(세로 1칸): [아이콘] [제목 / 첫 줄(없으면 안내)] [정류장⇄] [⟳]
    그리는 코드가 만지는 id(w_root·w_bg·w_title·w_note·w_refresh·w_station·그 모양의 줄 w_row/label/value 1…)는 모든 모양에 있다.
    위젯 전체를 누르면 다음 정류장(앱은 열지 않음, 1.51)."""
    w("drawable/urlapp_widget_chip.xml", """<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <stroke android:width="1dp" android:color="@color/widget_note" />
    <corners android:radius="12dp" />
</shape>
""")
    w("values/widget_feed_strings.xml", """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="widget_feed_station">정류장 바꾸기</string>
</resources>
""")
    w("values-en/widget_feed_strings.xml", """<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string name="widget_feed_station">Switch stop</string>
</resources>
""")

    def chip(compact):
        return f"""
        <TextView
            android:id="@+id/w_station"
            android:layout_width="wrap_content"
            android:layout_height="{22 if compact else 26}dp"
            android:layout_marginStart="4dp"
            android:background="@drawable/urlapp_widget_chip"
            android:contentDescription="@string/widget_feed_station"
            android:gravity="center"
            android:maxLines="1"
            android:paddingStart="{7 if compact else 9}dp"
            android:paddingEnd="{7 if compact else 9}dp"
            android:textColor="@color/widget_label"
            android:textSize="{10 if compact else 11}sp"
            android:visibility="gone" />"""

    def refresh(px):
        return f"""
        <ImageView
            android:id="@+id/w_refresh"
            android:layout_width="{px}dp"
            android:layout_height="{px}dp"
            android:padding="{6 if px < 36 else 7}dp"
            android:contentDescription="@string/widget_refresh"
            android:src="@drawable/urlapp_widget_refresh" />"""

    icon = """
        <ImageView
            android:layout_width="22dp"
            android:layout_height="22dp"
            android:importantForAccessibility="no"
            android:src="@mipmap/ic_launcher" />"""

    def row(i, label_sp, value_sp, weight=True):
        return f"""
    <LinearLayout
        android:id="@+id/w_row{i}"
        android:layout_width="match_parent"
        android:layout_height="{'0dp' if weight else 'wrap_content'}"{'''
        android:layout_weight="1"''' if weight else ''}
        android:gravity="center_vertical"
        android:orientation="horizontal"
        android:visibility="gone">
        <TextView
            android:id="@+id/w_label{i}"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_weight="1"
            android:ellipsize="end"
            android:maxLines="1"
            android:textColor="@color/widget_label"
            android:textSize="{label_sp}sp" />
        <TextView
            android:id="@+id/w_value{i}"
            android:layout_width="wrap_content"
            android:layout_height="wrap_content"
            android:layout_marginStart="6dp"
            android:maxLines="1"
            android:textColor="@color/widget_value"
            android:textSize="{value_sp}sp"
            android:textStyle="bold" />
    </LinearLayout>"""

    note = """
    <TextView
        android:id="@+id/w_note"
        android:layout_width="{width}"
        android:layout_height="wrap_content"{weight}
        android:ellipsize="end"
        android:maxLines="1"
        android:text="@string/widget_hint"
        android:textColor="@color/widget_note"
        android:textSize="10sp" />"""

    def title(sp, margin):
        return f"""
        <TextView
            android:id="@+id/w_title"
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_marginStart="{margin}dp"
            android:layout_weight="1"
            android:ellipsize="end"
            android:maxLines="1"
            android:text="@string/widget_feed_name"
            android:textColor="@color/widget_title"
            android:textSize="{sp}sp"
            android:textStyle="bold" />"""

    frame_top = """<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:id="@+id/w_root"
    android:layout_width="match_parent"
    android:layout_height="match_parent">
<ImageView
    android:id="@+id/w_bg"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:importantForAccessibility="no"
    android:scaleType="fitXY"
    android:src="@drawable/urlapp_widget_bg" />"""

    counts = ""
    for idx, size in enumerate(sizes[:4]):
        suffix = "" if idx == 0 else str(idx + 1)
        name, info = f"urlapp_widget_feed{suffix}", f"urlapp_widget_feed{suffix}_info"
        n = feed_rows(size)
        cw, ch = size
        compact = cw <= 2
        if ch == 1:
            body = f"""{frame_top}
<LinearLayout
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:gravity="center_vertical"
    android:orientation="horizontal"
    android:paddingStart="{12 if compact else 14}dp"
    android:paddingTop="4dp"
    android:paddingEnd="6dp"
    android:paddingBottom="4dp">{'' if compact else icon}
    <LinearLayout
        android:layout_width="0dp"
        android:layout_height="wrap_content"
        android:layout_marginStart="{0 if compact else 10}dp"
        android:layout_weight="1"
        android:orientation="vertical">
        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="horizontal">{title(12, 0)}
        </LinearLayout>{row(1, 12, 14, weight=False)}{note.format(width="match_parent", weight="")}
    </LinearLayout>{chip(True)}{refresh(32)}
</LinearLayout>
</FrameLayout>
"""
            counts += f'    <integer name="{name}_oneline">1</integer>\n'
        else:
            label_sp, value_sp = (12, 13) if compact else (13, 14)
            rows_xml = "".join(row(i, label_sp, value_sp) for i in range(1, n + 1))
            if compact:
                head = f"""
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center_vertical"
        android:orientation="horizontal">{title(13, 0)}{refresh(32)}
    </LinearLayout>"""
                foot = f"""
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center_vertical"
        android:orientation="horizontal">{note.format(width="0dp", weight='''
        android:layout_weight="1"''')}{chip(True)}
    </LinearLayout>"""
            else:
                head = f"""
    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:layout_marginBottom="2dp"
        android:gravity="center_vertical"
        android:orientation="horizontal">{icon}{title(14, 8)}{chip(False)}{refresh(36)}
    </LinearLayout>"""
                foot = note.format(width="match_parent", weight="")
            body = f"""{frame_top}
<LinearLayout
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:orientation="vertical"
    android:paddingStart="{12 if compact else 16}dp"
    android:paddingTop="{8 if compact else 10}dp"
    android:paddingEnd="{6 if compact else 10}dp"
    android:paddingBottom="{8 if compact else 10}dp">{head}{rows_xml}{foot}
</LinearLayout>
</FrameLayout>
"""
        w(f"layout/{name}.xml", body)
        counts += f'    <integer name="{name}_rows">{n}</integer>\n'
        min_w = {1: 40, 2: 130, 3: 210, 4: 300, 5: 380}[cw]
        min_h = {1: 50, 2: 125, 3: 270, 4: 400}[ch]
        w(f"xml/{info}.xml", f"""<?xml version="1.0" encoding="utf-8"?>
<appwidget-provider xmlns:android="http://schemas.android.com/apk/res/android"
    android:description="@string/widget_desc"
    android:initialLayout="@layout/{name}"
    android:minWidth="{min_w}dp"
    android:minHeight="{min_h}dp"
    android:minResizeWidth="{min(110, min_w)}dp"
    android:minResizeHeight="{min(90 if ch > 1 else 40, min_h)}dp"
    android:previewLayout="@layout/{name}"
    android:resizeMode="horizontal|vertical"
    android:targetCellWidth="{cw}"
    android:targetCellHeight="{ch}"
    android:configure="app.jarvis.urlapp.WidgetSettingsActivity"
    android:widgetFeatures="reconfigurable|configuration_optional"
    android:updatePeriodMillis="0"
    android:widgetCategory="home_screen" />
""")
    return counts


PARAM_RE = re.compile(r"__PARAM_([A-Z0-9_]+)__")


def widget_asset(script_text, params=()):
    """사이트별 위젯 스크립트(함수 하나)를 실행기에 넣는다. __PARAM_이름__ 자리는 --widget-param 값으로 채운다."""
    values = {}
    for item in params or []:
        name, sep, value = str(item).partition("=")
        if not sep or not re.fullmatch(r"[A-Z0-9_]+", name):
            raise Fail(f"--widget-param 은 이름=값 모양이어야 합니다 (이름은 영문 대문자·숫자·_): {name}")
        values[name] = value
    body = PARAM_RE.sub(lambda m: json.dumps(values[m.group(1)], ensure_ascii=False)[1:-1]
                        if m.group(1) in values else m.group(0), script_text)
    missing = sorted(set(PARAM_RE.findall(body)))
    if missing:
        raise Fail("위젯 스크립트에 채워야 할 값이 있습니다: " + ", ".join(missing)
                   + " (--widget-param 이름=값 으로 준다)")
    body = body.strip().rstrip(";").strip()
    if not body:
        raise Fail("위젯 스크립트가 비어 있습니다.")
    runner = WIDGET_RUNNER.read_text(encoding="utf-8")
    if runner.count(WIDGET_SLOT) != 1 or runner.count(WIDGET_ROWS_SLOT) != 1 or runner.count(WIDGET_ALT_ROWS_SLOT) != 1:
        raise Fail("widget-runner.js 의 자리 표시가 없습니다.")
    runner = runner.replace(WIDGET_ROWS_SLOT, str(widget_rows(script_text)))
    alt_n = ALT_SCROLL_ROWS if widget_alt_options(script_text)[0] else widget_rows(script_text, alt=True)
    runner = runner.replace(WIDGET_ALT_ROWS_SLOT, str(alt_n))
    return runner.replace(WIDGET_SLOT, "(\n" + body + "\n)")


def shell_dex(home, tc, javac, java, workdir):
    """껍데기 코드는 모든 앱이 같으므로 한 번만 컴파일해 둔다 (소스·도구가 바뀌면 다시)."""
    p = tool_paths(tc)
    sources = sorted(SHELL_DIR.glob("*.java"))
    key = hashlib.sha256(b"".join(f.read_bytes() for f in sources) + TOOLCHAIN_ID.encode()).hexdigest()[:16]
    cache = home / "cache" / f"shell-{key}"
    dex = cache / "classes.dex"
    if dex.is_file():
        return dex
    classes = workdir / "classes"
    classes.mkdir()
    boot = os.pathsep.join([str(p["android_jar"]), str(p["lambda_stubs"])])
    run([javac, "-source", "8", "-target", "8", "-Xlint:-options", "-encoding", "UTF-8",
         "-bootclasspath", boot, "-d", classes, *sources], workdir, "껍데기 자바 컴파일(javac)")
    class_files = sorted(classes.rglob("*.class"))
    out = workdir / "dex"
    out.mkdir()
    run([java, "-cp", p["d8"], "com.android.tools.r8.D8", "--release", "--min-api", str(MIN_SDK),
         "--lib", p["android_jar"], "--output", out, *class_files], workdir, "dex 변환(d8)")
    cache.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(out / "classes.dex", dex)
    return dex


def fetch_verified(url, dest, size, sha256):
    """주소에서 받아 크기·SHA-256 을 확인한다 (이미 맞는 파일이 있으면 그대로)."""
    if dest.is_file() and dest.stat().st_size == size and file_hashes(dest)[1] == sha256:
        return dest
    say(f"  받는 중: {url} ({size / 1e6:.1f}MB)")
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(".part")
    req = urllib.request.Request(url, headers={"User-Agent": "JarvisUrlApp/1.0"})
    for wait in (5, 15, 40, 0):  # 받는 곳이 바쁘다고 하면(429·5xx) 쉬었다 다시
        got = 0
        try:
            with urllib.request.urlopen(req, timeout=60) as resp, open(tmp, "wb") as f:
                while True:
                    chunk = resp.read(1 << 20)
                    if not chunk:
                        break
                    got += len(chunk)
                    if got > size:
                        break
                    f.write(chunk)
            break
        except urllib.error.HTTPError as e:
            if not wait or e.code != 429 and e.code < 500:
                raise
            say(f"  받는 곳이 바쁨(HTTP {e.code}) → {wait}초 뒤 다시")
            time.sleep(wait)
    if got != size or file_hashes(tmp)[1] != sha256:
        tmp.unlink(missing_ok=True)
        raise Fail(f"받은 파일이 예상과 다릅니다 (크기·SHA-256): {url}")
    tmp.replace(dest)
    return dest


def hotword_libs(home):
    """--hotword: Vosk·JNA (Maven Central, 고정한 SHA-256) → 자바 묶음(jar)들과 ABI 별 네이티브 라이브러리(.so)."""
    deps = home / "deps"
    jars, libs = [], {abi: [] for abi in HOTWORD_ABIS}
    for path, size, sha in HOTWORD_LIBS:
        name = path.rsplit("/", 1)[-1]
        aar = fetch_verified(MAVEN + path, deps / name, size, sha)
        out = deps / (name[:-4] + "-" + sha[:12])
        if not (out / "classes.jar").is_file():
            tmp = deps / (out.name + ".tmp")
            shutil.rmtree(tmp, ignore_errors=True)
            tmp.mkdir(parents=True)
            with zipfile.ZipFile(aar) as z:
                for n in z.namelist():
                    if n == "classes.jar" or re.fullmatch(r"jni/[a-z0-9_-]+/lib[a-z0-9_]+\.so", n):
                        (tmp / n).parent.mkdir(parents=True, exist_ok=True)
                        (tmp / n).write_bytes(z.read(n))
            shutil.rmtree(out, ignore_errors=True)
            tmp.replace(out)
        jars.append(out / "classes.jar")
        for abi in HOTWORD_ABIS:
            libs[abi] += sorted((out / "jni" / abi).glob("*.so"))
    for abi, files in libs.items():
        names = {f.name for f in files}
        if not {"libvosk.so", "libjnidispatch.so"} <= names:
            raise Fail(f"호출어 라이브러리에 {abi} 용 파일이 없습니다: {sorted(names)}")
    return jars, libs


def hotword_dex(home, tc, javac, java, workdir, jars):
    """호출어 엔진(VoskEngine) + Vosk + JNA → classes2.dex (껍데기 classes.dex 와 따로, 이 앱들에만)."""
    p = tool_paths(tc)
    sources = sorted(HOTWORD_DIR.glob("*.java"))
    iface = SHELL_DIR / "HotwordEngine.java"
    key = hashlib.sha256(b"".join(f.read_bytes() for f in sources + [iface]) + TOOLCHAIN_ID.encode()
                         + "".join(sha for _, _, sha in HOTWORD_LIBS).encode()).hexdigest()[:16]
    cache = home / "cache" / f"hotword-{key}"
    dex = cache / "classes2.dex"
    if dex.is_file():
        return dex
    classes = workdir / "hw-classes"
    classes.mkdir()
    boot = os.pathsep.join([str(p["android_jar"]), str(p["lambda_stubs"])])
    run([javac, "-source", "8", "-target", "8", "-Xlint:-options", "-encoding", "UTF-8", "-bootclasspath", boot,
         "-cp", os.pathsep.join(str(j) for j in jars), "-d", classes, *sources, iface],
        workdir, "호출어 엔진 컴파일(javac)")
    engine = sorted(f for f in classes.rglob("*.class") if f.name.startswith("VoskEngine"))
    if not engine:
        raise Fail("호출어 엔진 클래스가 만들어지지 않았습니다.")
    out = workdir / "hw-dex"
    out.mkdir()
    run([java, "-cp", p["d8"], "com.android.tools.r8.D8", "--release", "--min-api", str(MIN_SDK),
         "--lib", p["android_jar"], "--classpath", classes, "--output", out, *engine, *jars],
        workdir, "호출어 dex 변환(d8)")
    made = sorted(out.glob("*.dex"))
    if [f.name for f in made] != ["classes.dex"]:
        raise Fail(f"호출어 dex 가 예상과 다릅니다: {[f.name for f in made]}")
    cache.mkdir(parents=True, exist_ok=True)
    shutil.copyfile(made[0], dex)
    return dex


def maven_lib(home, repo, path, size, sha):
    """Maven 묶음 하나 (SHA-256 고정): {jar, res(폴더 또는 None), package(AAR 매니페스트의 패키지)}."""
    name = path.rsplit("/", 1)[-1]
    f = fetch_verified(repo + path, home / "deps" / "maven" / name, size, sha)
    if name.endswith(".jar"):
        return {"name": name, "jar": f, "res": None, "package": None}
    out = home / "deps" / "maven" / (name[:-4] + "-" + sha[:12])
    if not (out / "classes.jar").is_file():
        tmp = out.with_name(out.name + ".tmp")
        shutil.rmtree(tmp, ignore_errors=True)
        tmp.mkdir(parents=True)
        with zipfile.ZipFile(f) as z:
            for n in z.namelist():
                if n.endswith("/") or ".." in n.split("/"):
                    continue
                if n in ("classes.jar", "AndroidManifest.xml", "R.txt") or n.startswith("res/"):
                    (tmp / n).parent.mkdir(parents=True, exist_ok=True)
                    (tmp / n).write_bytes(z.read(n))
        shutil.rmtree(out, ignore_errors=True)
        tmp.replace(out)
    m = re.search(r'package="([A-Za-z0-9_.]+)"', (out / "AndroidManifest.xml").read_text(encoding="utf-8"))
    res = out / "res"
    rtxt = out / "R.txt"
    return {"name": name, "jar": out / "classes.jar", "package": m.group(1) if m else None,
            "res": res if res.is_dir() and any(res.rglob("*.*")) else None,
            "has_r": rtxt.is_file() and rtxt.stat().st_size > 0}


def maven_libs(home, specs):
    return [maven_lib(home, *spec) for spec in specs]


def lib_resources(p, workdir, libs, tag):
    """묶음들의 리소스를 컴파일 → (aapt2 link 에 넣을 zip 들, R 을 만들 패키지들)."""
    zips, pkgs = [], []
    for i, lib in enumerate(libs):
        if lib["res"]:
            z = workdir / f"{tag}-lib{i}.zip"
            run([p["aapt2"], "compile", "--dir", lib["res"], "-o", z], workdir, f"묶음 리소스 컴파일({lib['name']})")
            zips.append(z)
        if lib.get("has_r") and lib["package"] and lib["package"] not in pkgs:
            pkgs.append(lib["package"])
    return zips, pkgs


def dex_jars(home, tc, java, jars, min_api, workdir):
    """묶음(jar)들 → dex 파일들 (같은 묶음·도구면 한 번만 변환해 둔다)."""
    p = tool_paths(tc)
    key = hashlib.sha256(("|".join(str(file_hashes(j)[1]) for j in jars) + TOOLCHAIN_ID + str(min_api)).encode()).hexdigest()[:16]
    cache = home / "cache" / f"libdex-{key}"
    if not (cache / "classes.dex").is_file():
        out = workdir / f"libdex-{key}"
        out.mkdir()
        run([java, "-cp", p["d8"], "com.android.tools.r8.D8", "--release", "--min-api", str(min_api),
             "--lib", p["android_jar"], "--output", out, *jars], workdir, "묶음 dex 변환(d8)", timeout=900)
        shutil.rmtree(cache, ignore_errors=True)
        shutil.copytree(out, cache)
    return sorted(cache.glob("classes*.dex"), key=lambda f: int(re.sub(r"\D", "", f.stem) or 1))


def parse_class(data):
    """클래스 파일 → {super, interfaces, members(선언한 메서드·필드 (이름, 형식)), refs(가리키는 클래스), calls((주인, 이름, 형식))}."""
    n = struct.unpack_from(">H", data, 8)[0]
    i, k, utf, cls, nat, mref, descs = 10, 1, {}, {}, {}, [], []
    while k < n:
        tag = data[i]
        if tag == 1:
            ln = struct.unpack_from(">H", data, i + 1)[0]
            utf[k] = data[i + 3:i + 3 + ln].decode("utf-8", "replace")
            i += 3 + ln
        elif tag in (3, 4):
            i += 5
        elif tag in (5, 6):
            i += 9
            k += 1
        elif tag == 7:
            cls[k] = struct.unpack_from(">H", data, i + 1)[0]
            i += 3
        elif tag in (9, 10, 11):
            mref.append(struct.unpack_from(">HH", data, i + 1))
            i += 5
        elif tag == 12:
            nat[k] = struct.unpack_from(">HH", data, i + 1)
            descs.append(nat[k][1])
            i += 5
        elif tag in (17, 18):
            i += 5
        elif tag == 16:
            descs.append(struct.unpack_from(">H", data, i + 1)[0])
            i += 3
        elif tag in (8, 19, 20):
            i += 3
        elif tag == 15:
            i += 4
        else:
            raise ValueError(f"알 수 없는 상수 {tag}")
        k += 1

    def cname(idx):
        return utf.get(cls.get(idx, 0), "")

    _, this, sup, nif = struct.unpack_from(">HHHH", data, i)
    i += 8
    interfaces = [cname(struct.unpack_from(">H", data, i + 2 * j)[0]) for j in range(nif)]
    i += 2 * nif
    members = set()
    for _part in range(2):  # 필드, 메서드
        cnt = struct.unpack_from(">H", data, i)[0]
        i += 2
        for _ in range(cnt):
            _, ni, di, ac = struct.unpack_from(">HHHH", data, i)
            i += 8
            members.add((utf.get(ni, ""), utf.get(di, "")))
            for _a in range(ac):
                ln = struct.unpack_from(">I", data, i + 2)[0]
                i += 6 + ln
    refs = set()
    for idx in cls:
        name = cname(idx)
        refs.update(re.findall(r"L([^;]+);", name) if name.startswith("[") else [name])
    for d in descs:
        refs.update(re.findall(r"L([^;<>]+);", utf.get(d, "")))
    calls = set()
    for ci, ni in mref:
        owner = cname(ci)
        if owner and not owner.startswith("[") and ni in nat:
            calls.add((owner, utf.get(nat[ni][0], ""), utf.get(nat[ni][1], "")))
    return {"super": cname(sup) if sup else "", "interfaces": interfaces, "members": members, "refs": refs, "calls": calls}


def missing_classes(android_jar, roots, sources):
    """roots(클래스 이름 앞부분들)에서 닿는 클래스들이 쓰는 클래스·메서드·필드 중, sources(jar·폴더)와 SDK 어디에도 없는 것
    (봐주는 것 제외). APK 를 실제로 돌리지 않고 '실행 중에 클래스·메서드를 못 찾아 앱이 꺼지는' 실수를 빌드에서 잡는다
    (1.18: 클래스가 빠짐, 1.19: androidx.core 판이 낮아 BuildCompat.isAtLeastU 가 없음)."""
    with zipfile.ZipFile(android_jar) as z:
        sdk = {n[:-6] for n in z.namelist() if n.endswith(".class")}
    where = {}
    sdk_where = {c: ("jar", Path(android_jar), c + ".class") for c in sdk}
    for src in sources:
        src = Path(src)
        if src.is_dir():
            for f in src.rglob("*.class"):
                where.setdefault(f.relative_to(src).as_posix()[:-6], ("dir", f))
        else:
            with zipfile.ZipFile(src) as z:
                for nm in z.namelist():
                    if nm.endswith(".class") and not nm.startswith("META-INF/"):
                        where.setdefault(nm[:-6], ("jar", src, nm))
    opened, parsed = {}, {}

    def info(c):
        if c not in parsed:
            w = where.get(c) or sdk_where[c]
            if w[0] == "dir":
                data = w[1].read_bytes()
            else:
                if w[1] not in opened:
                    opened[w[1]] = zipfile.ZipFile(w[1])
                data = opened[w[1]].read(w[2])
            parsed[c] = parse_class(data)
        return parsed[c]

    def has_member(owner, name, desc, seen_h=None):
        seen_h = seen_h if seen_h is not None else set()
        if owner in seen_h:
            return False
        seen_h.add(owner)
        if owner not in where and owner not in sdk:  # 봐주는 클래스(목록 밖): 여기서는 확인하지 않는다
            return True
        ci = info(owner)  # 라이브러리 클래스와 그 위(SDK 의 Object 등까지)를 따라 올라간다
        if (name, desc) in ci["members"]:
            return True
        return any(has_member(x, name, desc, seen_h) for x in [ci["super"], *ci["interfaces"]] if x)

    todo = [c for c in where if any(c.startswith(r) for r in roots)]
    seen, missing = set(), set()
    while todo:
        c = todo.pop()
        if c in seen:
            continue
        seen.add(c)
        ci = info(c)
        for r in ci["refs"]:
            if r in sdk or r.startswith(("java/", "javax/")):
                continue
            if r in where:
                todo.append(r)
            elif not r.startswith(ALLOWED_MISSING):
                missing.add(r)
        for owner, name, desc in ci["calls"]:
            if owner in where and not has_member(owner, name, desc):
                missing.add(f"{owner}.{name}{desc}" if desc.startswith("(") else f"{owner}.{name}:{desc}")
    for z in opened.values():
        z.close()
    return sorted(missing)


def app_dex(tc, javac, java, workdir, tag, sources, keep, jars, gen, pkgs, min_api):
    """sources 를 (gen 의 묶음 R 과 함께) 컴파일해 keep(클래스 이름 앞부분들)과 묶음 R 만 dex 로."""
    p = tool_paths(tc)
    classes = workdir / f"{tag}-classes"
    classes.mkdir()
    r_files = [f for pkg in pkgs for f in [gen / Path(*pkg.split(".")) / "R.java"] if f.is_file()]
    boot = os.pathsep.join([str(p["android_jar"]), str(p["lambda_stubs"])])
    run([javac, "-source", "8", "-target", "8", "-Xlint:-options", "-nowarn", "-encoding", "UTF-8", "-bootclasspath", boot,
         "-cp", os.pathsep.join(str(j) for j in jars), "-d", classes, *sources, *r_files], workdir, f"{tag} 컴파일(javac)")
    picked = []
    for f in sorted(classes.rglob("*.class")):
        rel = f.relative_to(classes).as_posix()
        if any(rel.startswith(k) for k in keep) or any(
                rel.startswith(pkg.replace(".", "/") + "/R.") or rel.startswith(pkg.replace(".", "/") + "/R$") for pkg in pkgs):
            picked.append(f)
    lost = missing_classes(p["android_jar"], keep, [classes, *jars])
    if lost:
        raise Fail(f"{tag}: 실행 중에 없을 클래스가 있습니다 (앱이 꺼짐) — {', '.join(lost[:8])}"
                   + (f" 외 {len(lost) - 8}개" if len(lost) > 8 else ""))
    out = workdir / f"{tag}-dex"
    out.mkdir()
    run([java, "-cp", p["d8"], "com.android.tools.r8.D8", "--release", "--min-api", str(min_api), "--lib", p["android_jar"],
         "--classpath", classes, *[x for j in jars for x in ("--classpath", j)], "--output", out, *picked],
        workdir, f"{tag} dex 변환(d8)")
    made = sorted(out.glob("*.dex"))
    if [f.name for f in made] != ["classes.dex"]:
        raise Fail(f"{tag} dex 가 예상과 다릅니다: {[f.name for f in made]}")
    return made[0]


def hotword_phrases(name, given):
    """호출어 문장: --hotword-phrase 로 준 것, 없으면 앱 이름이 한글 한 낱말일 때 '하이·헤이·안녕 <이름>'."""
    out = []
    for g in given or []:
        for part in str(g).split(","):
            t = re.sub(r"[\s.!?~]+", " ", part).strip()
            if t and t not in out:
                out.append(t)
    if not out:
        if not re.fullmatch(r"[가-힣]{2,6}", name or ""):
            raise Fail("호출어 문장을 정할 수 없습니다: 앱 이름이 한글 한 낱말이 아니면 --hotword-phrase \"하이 OO\" 를 주세요.")
        out = [f"하이 {name}", f"헤이 {name}", f"안녕 {name}"]
    for t in out:
        if not re.fullmatch(r"[가-힣]{1,6}( [가-힣]{1,6}){1,2}", t):
            raise Fail(f"호출어 문장은 한글 낱말 2~3개여야 합니다 (예: '하이 자비스'): {t}")
    if len(out) > 5:
        raise Fail("호출어 문장은 5개까지입니다.")
    return out


def check_alignment(apk):
    """압축하지 않은 항목이 4바이트 경계에 있는지 (안드로이드 11+ 설치 조건). 문제 있는 이름 목록."""
    bad = []
    with zipfile.ZipFile(apk) as z, open(apk, "rb") as f:
        for info in z.infolist():
            if info.filename == "resources.arsc" and info.compress_type != zipfile.ZIP_STORED:
                bad.append("resources.arsc(압축됨)")
            if info.compress_type != zipfile.ZIP_STORED:
                continue
            f.seek(info.header_offset)
            hdr = f.read(30)
            n, m = struct.unpack("<HH", hdr[26:30])
            if (info.header_offset + 30 + n + m) % 4:
                bad.append(info.filename)
    return bad


def badging(aapt2, apk, cwd):
    out = run([aapt2, "dump", "badging", apk], cwd, "aapt2 dump badging")
    info = {}
    m = re.search(r"package: name='([^']+)' versionCode='(\d+)' versionName='([^']*)'", out)
    if m:
        info.update(package=m.group(1), version_code=int(m.group(2)), version_name=m.group(3))
    for key, pat in (("min_sdk", r"^(?:min)?[sS]dkVersion:'(\d+)'"), ("target_sdk", r"^targetSdkVersion:'(\d+)'"),
                     ("label", r"^application-label:'(.*)'$")):
        m = re.search(pat, out, re.M)
        if m:
            info[key] = m.group(1)
    if "label" in info:
        info["label"] = info["label"].replace('\\"', '"')  # badging 은 큰따옴표를 \" 로 찍는다
    info["permissions"] = re.findall(r"uses-permission: name='([^']+)'", out)
    return info


def cert_digest(java, apksigner, apk, cwd):
    out = run([java, "-jar", apksigner, "verify", "--print-certs", apk], cwd, "인증서 읽기")
    m = re.search(r"certificate SHA-256 digest: ([0-9a-f]+)", out)
    return m.group(1) if m else None


def load_registry(home):
    p = home / "apps.json"
    if p.is_file():
        return json.loads(p.read_text(encoding="utf-8"))
    return {"apps": {}}


def save_registry(home, reg):
    p = home / "apps.json"
    tmp = p.with_suffix(".tmp")
    tmp.write_text(json.dumps(reg, ensure_ascii=False, indent=2), encoding="utf-8")
    tmp.replace(p)


EXPLICIT_KEYS = ("name", "icon", "icon_color", "accent", "widget", "widget_param", "cards", "cards_via", "color", "bg", "orientation", "external", "allow_host", "desktop",
                 "fullscreen", "keep_awake", "dark", "id", "update_url", "live", "widget_style", "mic", "widget_sizes", "notify",
                 "update_encrypt", "hotword", "hotword_phrase", "voice_icon", "voice_icon_name", "watch", "start_tab", "alarms", "car_bt", "bt_mic", "call_mode", "location", "feed_widget", "feed_sizes", "coach", "hand")
DEFAULTS = {"orientation": "auto", "external": "browser", "allow_host": [], "desktop": False,
            "fullscreen": False, "keep_awake": False, "dark": "auto", "live": False, "widget_style": "auto", "mic": False, "notify": False,
            "update_encrypt": False, "hotword": False, "hotword_phrase": [], "voice_icon": False, "voice_icon_name": None, "watch": False,
            "start_tab": None, "alarms": False, "car_bt": None, "bt_mic": False, "call_mode": False,
            "location": False, "feed_widget": None, "feed_sizes": None, "coach": False, "hand": False}


def cmd_build(args):
    home = home_dir()
    java, javac, keytool = require_java()
    tc = toolchain_dir(home)
    if not toolchain_ready(tc):
        raise Fail("빌드 도구가 없습니다. 먼저 setup 을 실행하세요.")
    p = tool_paths(tc)
    ks, pw = ensure_keystore(home, keytool)

    url = normalize_url(args.url)
    if args.icon and args.icon not in ("auto", "letter") and not re.match(r"^https?://", args.icon):
        args.icon = str(Path(args.icon).expanduser().resolve())  # 다시 만들 때도 찾을 수 있게 절대 경로로 기억
    if args.widget and args.widget != "none":
        args.widget = str(Path(args.widget).expanduser().resolve())
    if args.cards and args.cards != "none":
        args.cards = str(Path(args.cards).expanduser().resolve())
    reg = load_registry(home)
    prev_id = next((k for k, v in reg["apps"].items() if v.get("url") == url), None)
    app_id = check_app_id(args.id or prev_id or derive_app_id(url))
    prev = reg["apps"].get(app_id, {})
    if prev and prev.get("url") != url and not args.id:
        raise Fail(f"{app_id} 는 이미 다른 주소({prev.get('url')})의 앱입니다. --id 로 다른 id 를 주세요.")
    explicit = dict(prev.get("explicit", {}))
    for k in EXPLICIT_KEYS:
        v = getattr(args, k, None)
        if v is not None and v != []:
            explicit[k] = v
    opt = {k: explicit.get(k, DEFAULTS.get(k)) for k in EXPLICIT_KEYS}

    workdir = Path(tempfile.mkdtemp(prefix="urlapp-"))
    try:
        site = {"name": None, "theme": None, "theme_dark": None, "bg": None, "icons": [], "notes": []}
        if not args.no_fetch:
            say(f"페이지 읽는 중: {url}")
            site = read_site(url)
        for n in site["notes"]:
            say(f"  참고: {n}")
        host = urllib.parse.urlsplit(url).hostname
        plain_host = host[4:] if host.startswith("www.") else host
        name = clean_text(opt["name"] or site["name"] or plain_host) or plain_host
        theme = parse_css_color(opt["color"] or "") or site["theme"] or "#FFFFFF"
        bg = parse_css_color(opt["bg"] or "") or site["bg"] or "#FFFFFF"
        if opt["color"] and not parse_css_color(opt["color"]):
            raise Fail(f"--color 형식이 아닙니다: {opt['color']} (예: #1A73E8)")
        if opt["bg"] and not parse_css_color(opt["bg"]):
            raise Fail(f"--bg 형식이 아닙니다: {opt['bg']} (예: #FFFFFF)")
        icon_color = parse_css_color(opt["icon_color"] or "")
        if opt["icon_color"] and not icon_color:
            raise Fail(f"--icon-color 형식이 아닙니다: {opt['icon_color']} (예: #4F46E5)")
        accent = parse_css_color(opt["accent"] or "")
        if opt["accent"] and not accent:
            raise Fail(f"--accent 형식이 아닙니다: {opt['accent']} (예: #4F46E5)")

        # 위젯 (사이트별 위젯 스크립트가 있을 때만)
        widget_js = None
        widget_n = 4
        widget_label = widget_alt_label = None
        widget_text = ""
        widget_refresh = 0
        refresh_plan = (False, [], None, None)
        if opt["widget"] and opt["widget"] != "none":
            ws = Path(opt["widget"]).expanduser()
            if not ws.is_file():
                raise Fail(f"위젯 스크립트 파일이 없습니다: {ws}")
            keep_w = home / "widgets" / (app_id + ".js")
            if ws.resolve() != keep_w.resolve():
                keep_w.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(ws, keep_w)
            explicit["widget"] = str(keep_w)
            widget_text = keep_w.read_text(encoding="utf-8")
            widget_js = widget_asset(widget_text, opt["widget_param"] or [])
            widget_n = widget_rows(widget_text)
            widget_refresh = widget_refresh_min(widget_text)
            refresh_plan = widget_refresh_plan(widget_text)
            widget_label, widget_alt_label = widget_labels(widget_text)

        widget_sizes = parse_widget_sizes(opt["widget_sizes"]) if widget_js else []
        alt_scroll, alt_sizes = widget_alt_options(widget_text) if (widget_js and widget_alt_label) else (False, [])

        watch = bool(opt["watch"])  # 워치 앱 (타일 + 음성 질문)
        car_bt = parse_car_bt(opt["car_bt"])  # 차량 블루투스 → 운전 모드 (이름 패턴, '' 이면 없음)
        bt_mic = bool(opt["bt_mic"])  # 블루투스 이어폰 통화 마이크 (듣는 동안 SCO/LE 헤드셋)
        if bt_mic and not opt["mic"]:
            raise Fail("--bt-mic 는 --mic 와 같이 씁니다 (이어폰 마이크로 듣는 것은 앱의 음성 듣기다).")
        feed = parse_feed_widget(opt["feed_widget"])  # 사이트 JSON 위젯 (앱이 직접 읽음, 예: '자비스 버스')
        if feed and not widget_js:
            raise Fail("--feed-widget 은 --widget 과 같이 씁니다 (위젯 모양·색을 같이 쓴다).")
        feed_sizes = parse_widget_sizes(opt["feed_sizes"]) if feed else []  # 버스 위젯 크기들 (없으면 FEED_SIZES_DEFAULT)
        call_mode = bool(opt["call_mode"])  # 이어폰 통화 모드 (앱이 직접 이어폰 마이크로 녹음 → /api/stt → urlappAsk, 화면 꺼져도)
        if call_mode and not bt_mic:
            raise Fail("--call-mode 는 --bt-mic(그리고 --mic) 와 같이 씁니다 (통화 모드는 이어폰을 통화용으로 잡아 그 마이크로 녹음한다).")

        # 대화 창 아이콘 (--voice-icon): 빅스비 빠른 명령어로 부르는 길 (위젯 마이크와 같은 창이라 --mic 필요)
        voice_icon = None
        if opt["voice_icon"]:
            if not opt["mic"]:
                raise Fail("--voice-icon 은 --mic 와 같이 씁니다 (아이콘이 마이크 대화 창을 연다).")
            voice_icon = clean_text(opt["voice_icon_name"] or f"{name} 대화", 20)
            if len(voice_icon) < 2:
                raise Fail("--voice-icon-name 이 너무 짧습니다.")

        # '하이 자비스' 호출어 (--hotword): 위젯 마이크와 같은 대화 창을 쓰므로 --mic 가 필요하다
        hotword = None
        if opt["hotword"]:
            if not opt["mic"]:
                raise Fail("--hotword 는 --mic 와 같이 씁니다 (부르면 마이크 대화 창이 뜬다).")
            hotword = dict(HOTWORD_MODEL, phrases=hotword_phrases(name, opt["hotword_phrase"]))

        # 앱 안 업데이트: 새 버전 정보 파일 주소 (https). 'none' 이면 뺀다.
        update_url = opt["update_url"] if opt["update_url"] and opt["update_url"] != "none" else None
        if update_url and not re.fullmatch(r"https://[A-Za-z0-9.-]+/[^\s?#]+\.json", update_url):
            raise Fail("--update-url 은 https://…/<파일>.json 모양이어야 합니다 (url_app.py publish 가 만드는 정보 파일).")

        # 카드 결제 자동 등록 (사이트별 설정이 있을 때만)
        cards_cfg = None
        cards_via = opt["cards_via"] or "listener"  # 사용자가 고른 기본: 앱이 직접 알림을 읽는다
        if cards_via not in ("intent", "listener"):
            raise Fail("--cards-via 는 intent(MacroDroid) 또는 listener(앱이 직접 알림 읽기) 입니다.")
        if opt["cards"] and opt["cards"] != "none":
            cs = Path(opt["cards"]).expanduser()
            if not cs.is_file():
                raise Fail(f"카드 설정 파일이 없습니다: {cs}")
            keep_c = home / "cards" / (app_id + ".json")
            if cs.resolve() != keep_c.resolve():
                keep_c.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(cs, keep_c)
            explicit["cards"] = str(keep_c)
            cards_cfg = load_cards_config(keep_c)
            cards_cfg["via"] = cards_via
            if cards_via == "listener" and update_url:
                # 2026-11-23 실측: 알림 읽기 + 앱 설치 권한(앱 안 업데이트)을 같이 가진 직접 설치 앱은 은행 앱(NH pay)이
                # '원격 조정 기능이 있는 악성 앱'으로 막았다 (둘 중 하나만 있으면 통과, 앱 안 업데이트를 빼자 해결)
                say("  ⚠ 주의: 카드 알림 읽기와 앱 안 업데이트(--update-url)를 같이 넣으면 은행 앱이 '악성 앱'으로 막을 수 있어요"
                    " (NH pay 실측). 은행 앱을 쓰는 폰이면 --update-url none 으로 만드세요.")

        # 아이콘
        icon_choice = opt["icon"] or "auto"
        src, mode, icon_from = None, "letter", "글자 아이콘"
        if icon_choice not in ("auto", "letter"):
            if re.match(r"^https?://", icon_choice):
                _, _, data = http_get(icon_choice, 5_000_000)
                src = workdir / "icon-source.img"
                src.write_bytes(png_from_ico(data) or data)
            else:
                src = Path(icon_choice).expanduser()
                if not src.is_file():
                    raise Fail(f"아이콘 파일이 없습니다: {src}")
                # 다시 만들 때도 쓸 수 있게 작업 폴더에 사본을 두고 그 경로를 기억한다 (원본이 지워져도 되도록)
                keep = home / "icons" / (app_id + (src.suffix.lower() or ".img"))
                if src.resolve() != keep.resolve():
                    keep.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copyfile(src, keep)
                    src = keep
                explicit["icon"] = str(keep)
            mode, icon_from = "image", icon_choice
        elif icon_choice == "auto" and site["icons"]:
            picked = pick_icon(site["icons"], workdir)
            if picked:
                src, masked, icon_from = picked[0], picked[1], picked[2]
                mode = "maskable" if masked else "image"
        letter_bg = icon_color or (theme if not is_near_white(theme) else LETTER_PALETTE[
            int(hashlib.sha1(app_id.encode()).hexdigest(), 16) % len(LETTER_PALETTE)])
        res = workdir / "res"
        res.mkdir()
        # 글자 아이콘은 색 있는 바탕, 투명한 로고 그림은 테마색(흰색이면 흰 바탕) 위에 그린다.
        icon_cmd = [java, ICON_TOOL, res, letter_candidates(name, host),
                    letter_bg if mode == "letter" else (icon_color or theme), mode]
        if src:
            icon_cmd.append(src)
        icon_out = run(icon_cmd, workdir, "아이콘 만들기")
        icon_info = json.loads(icon_out.strip().splitlines()[-1])
        if icon_info["used"] == "letter":
            icon_from = "글자 아이콘" + (" (그림이 64px 보다 작거나 읽을 수 없는 형식이라)" if src else "")
        write_resources(res, app_id, name, theme, bg, icon_info["icon_bg"], cards=(cards_via or True) if cards_cfg else False,
                        update=bool(update_url),
                        mic=bool(opt["mic"]), hotword=hotword["phrases"][0] if hotword else None, car=bool(car_bt),
                        bt_mic=bt_mic, call_mode=call_mode, coach=bool(opt["coach"]))
        if call_mode:  # 통화 중 알림의 작은 아이콘 (헤드셋)
            (res / "drawable").mkdir(exist_ok=True)
            (res / "drawable" / "urlapp_call.xml").write_text(CALL_ICON, encoding="utf-8")
        if hotword:
            (res / "drawable").mkdir(exist_ok=True)
            (res / "drawable" / "urlapp_hotword.xml").write_text(HOTWORD_ICON, encoding="utf-8")
        if watch:  # 워치가 이 폰의 앱을 찾는 표시 (Data Layer 능력)
            (res / "values" / "urlapp_wear.xml").write_text("""<?xml version="1.0" encoding="utf-8"?>
<resources>
    <string-array name="android_wear_capabilities" translatable="false">
        <item>urlapp_phone</item>
    </string-array>
</resources>
""", encoding="utf-8")
        if voice_icon:
            write_voice_icon(res, voice_icon, icon_info["icon_bg"],
                             accent or icon_color or (theme if not is_near_white(theme) else "#1A73E8"))
        if cards_cfg:
            (res / "drawable").mkdir(exist_ok=True)
            (res / "drawable" / "urlapp_card_notify.xml").write_text(CARD_NOTIFY_ICON, encoding="utf-8")
        if opt["notify"]:
            (res / "drawable").mkdir(exist_ok=True)
            (res / "drawable" / "urlapp_notify.xml").write_text(NOTIFY_ICON, encoding="utf-8")
        if opt["alarms"]:
            (res / "drawable").mkdir(exist_ok=True)
            (res / "drawable" / "urlapp_alarm.xml").write_text(ALARM_ICON, encoding="utf-8")
        widget_accent = accent or icon_color or (theme if not is_near_white(theme) else "#1A73E8")
        if widget_js:
            dark_bg = None
            if opt["widget_style"] == "dark":  # 바탕색이 어두우면 그 색, 밝으면 기본 어두운 색
                dark_bg = bg if is_dark(bg) else "#0F172A"
            write_widget_resources(res, widget_accent, widget_n, widget_label, widget_alt_label,
                                   widget_rows(widget_text, alt=True), dark_bg, widget_sizes, bool(opt["mic"]),
                                   alt_scroll, alt_sizes, feed_label=feed[0] if feed else None, feed_sizes=feed_sizes)

        # 설정과 매니페스트
        version_code = int(prev.get("version_code", 0)) + 1
        version_name = f"1.{version_code}"
        cfg = {"url": url, "hosts": own_hosts(url, opt["allow_host"]), "external": opt["external"],
               "theme_color": theme, "background_color": bg,
               "theme_color_dark": None if opt["color"] else site["theme_dark"],
               "desktop": bool(opt["desktop"]),
               "fullscreen": bool(opt["fullscreen"]), "keep_awake": bool(opt["keep_awake"]), "dark": opt["dark"],
               "live": bool(opt["live"]), "mic": bool(opt["mic"]), "notify": bool(opt["notify"]), "accent": accent, "widget_refresh_min": widget_refresh if widget_js else 0,
               "alarms": bool(opt["alarms"]), "car_bt": car_bt, "bt_mic": bt_mic,
               "call_mode": call_mode, "location": bool(opt["location"])}
        if feed:
            cfg["feed_widget"] = {"label": feed[0], "path": feed[1], "rows": FEED_ROWS, "refresh_min": 1}
        if opt["coach"]:  # 모바일 라이브 코치: 서버 /api/mobile_coach/* (자동으로 볼 때 최소 간격 12초)
            cfg["coach"] = {"interval_sec": 12, "max_nodes": 60, "max_steps": 10}
            if opt["hand"]:  # 손동작 포인터 (/hand 화면이 있을 때만 단추가 보인다)
                cfg["coach"]["hand"] = True
        if widget_js and refresh_plan[0]:
            cfg["widget_offline"] = True
            cfg["widget_offline_hosts"] = refresh_plan[1]
        if widget_js and refresh_plan[2]:
            cfg["widget_refresh_hours"] = refresh_plan[2]
        if widget_js and refresh_plan[3]:
            cfg["widget_refresh_days"] = refresh_plan[3]
        if hotword:
            cfg["hotword"] = hotword
        if watch:
            cfg["watch"] = True
        start_tab = parse_start_tab(opt["start_tab"])
        if start_tab:
            cfg["start_click"] = start_tab
        if update_url:
            cfg["update_url"] = update_url
            if opt["update_encrypt"]:  # 업데이트 파일을 푸는 열쇠 (이 컴퓨터와 앱 안에만)
                cfg["update_key"] = update_key(home, app_id, create=True)
        elif opt["update_encrypt"]:
            raise Fail("--update-encrypt 는 --update-url 과 같이 씁니다.")
        assets = workdir / "assets"
        assets.mkdir()
        (assets / "urlapp.json").write_text(json.dumps(cfg, ensure_ascii=False, indent=1), encoding="utf-8")
        shutil.copyfile(DOWNLOAD_JS, assets / "urlapp-download.js")
        if widget_js:
            (assets / "urlapp-widget.js").write_text(widget_js, encoding="utf-8")
        if opt["mic"]:
            shutil.copyfile(SPEECH_JS, assets / "urlapp-speech.js")
        if opt["notify"]:
            shutil.copyfile(NOTIFY_JS, assets / "urlapp-notify.js")
        if opt["location"]:
            shutil.copyfile(LOCATION_JS, assets / "urlapp-location.js")
        if hotword:
            shutil.copyfile(HOTWORD_DIR / "fillers-ko.txt", assets / "hotword-fillers.txt")
        if cards_cfg:
            (assets / "urlapp-cards.json").write_text(json.dumps(cards_cfg, ensure_ascii=False, indent=1),
                                                      encoding="utf-8")
        cleartext = urllib.parse.urlsplit(url).scheme == "http"
        (workdir / "AndroidManifest.xml").write_text(manifest_xml(app_id, cleartext, opt["orientation"], bool(widget_js),
                                                                  cards_via if cards_cfg else None,
                                                                  widget_label=bool(widget_js and widget_label),
                                                                  widget_alt=bool(widget_js and widget_alt_label),
                                                                  view_hosts=cfg["hosts"], update=bool(update_url),
                                                                  widget_extra_sizes=max(0, len(widget_sizes) - 1),
                                                                  mic=bool(opt["mic"]), notify=bool(opt["notify"]),
                                                                  hotword=bool(hotword), voice_icon=bool(voice_icon),
                                                                  watch=watch,
                                                                  widget_alt_extra=max(0, len(alt_sizes) - 1),
                                                                  widget_alt_scroll=alt_scroll, alarms=bool(opt["alarms"]),
                                                                  car=bool(car_bt), bt_mic=bt_mic, call_mode=call_mode,
                                                                  location=bool(opt["location"]),
                                                                  feed=len(feed_sizes or FEED_SIZES_DEFAULT) if widget_js and feed else 0,
                                                                  coach=bool(opt["coach"]), hand=bool(opt["coach"] and opt["hand"])),
                                                     encoding="utf-8")

        say("APK 만드는 중")
        run([p["aapt2"], "compile", "--dir", res, "-o", workdir / "res.zip"], workdir, "리소스 컴파일(aapt2 compile)")
        unsigned = workdir / "unsigned.apk"
        link_extra, gms, gen, pkgs = [], [], workdir / "gen", []
        if watch:  # Play 서비스 묶음의 리소스와 그 R (묶음 코드가 쓴다)
            gms = maven_libs(home, GMS_LIBS)
            zips, pkgs = lib_resources(p, workdir, gms, "phone")
            gen.mkdir()
            link_extra = ["--auto-add-overlay", "--java", gen, "--extra-packages", ":".join(pkgs), *zips]
        run([p["aapt2"], "link", "-o", unsigned, "-I", p["android_jar"], "--manifest", workdir / "AndroidManifest.xml",
             "-A", assets, "--min-sdk-version", str(MIN_SDK), "--target-sdk-version", str(TARGET_SDK),
             "--version-code", str(version_code), "--version-name", version_name, workdir / "res.zip", *link_extra],
            workdir, "앱 묶기(aapt2 link)")
        dex = shell_dex(home, tc, javac, java, workdir)
        extra, dexes = [], []  # (APK 안 이름, 파일), classes2.dex 부터 붙일 dex
        if hotword:
            jars, libs = hotword_libs(home)
            dexes.append(hotword_dex(home, tc, javac, java, workdir, jars))
            for abi, files in libs.items():
                extra += [(f"lib/{abi}/{f.name}", f) for f in files]
        if watch:  # 폰 쪽 워치 연결(GmsWatchLink·PhoneWatchService)과 Play 서비스 묶음
            gjars = [lib["jar"] for lib in gms]
            dexes.append(app_dex(tc, javac, java, workdir, "워치 연결", sorted(WATCHLINK_DIR.glob("*.java")) + sorted(SHELL_DIR.glob("*.java")),
                                 ["app/jarvis/urlapp/GmsWatchLink", "app/jarvis/urlapp/PhoneWatchService"], gjars, gen, pkgs, MIN_SDK))
            dexes += dex_jars(home, tc, java, gjars, MIN_SDK, workdir)
        extra += [(f"classes{i}.dex", f) for i, f in enumerate(dexes, start=2)]
        with zipfile.ZipFile(unsigned, "a", compression=zipfile.ZIP_DEFLATED) as z:
            z.write(dex, "classes.dex")
            for arc, f in extra:
                z.write(f, arc)

        out_dir = Path(args.out).expanduser() if args.out else home / "apk"
        out_dir.mkdir(parents=True, exist_ok=True)
        apk = out_dir / f"{app_id.split('.')[-1]}-v{version_code}.apk"
        run([java, "-jar", p["apksigner"], "sign", "--ks", ks, "--ks-pass", f"file:{pw}", "--ks-key-alias", "urlapp",
             "--min-sdk-version", str(MIN_SDK), "--v4-signing-enabled", "false", "--out", apk, unsigned],
            workdir, "서명(apksigner)")

        # 검사
        run([java, "-jar", p["apksigner"], "verify", "--min-sdk-version", str(MIN_SDK), apk], workdir, "서명 검사")
        bad = check_alignment(apk)
        if bad:
            raise Fail(f"APK 정렬 문제: {', '.join(bad[:5])}")
        b = badging(p["aapt2"], apk, workdir)
        if b.get("package") != app_id or b.get("version_code") != version_code:
            raise Fail(f"만든 APK 의 정보가 예상과 다릅니다: {b}")
        digest = cert_digest(java, p["apksigner"], apk, workdir)
        if prev.get("cert_sha256") and prev["cert_sha256"] != digest:
            say("주의: 이전 버전과 서명 키가 다릅니다. 이미 설치된 앱 위에 업데이트되지 않으니, "
                "기존 앱을 지우고 설치해야 합니다 (앱 안의 로그인 정보도 지워집니다).")
        watch_apk = None
        if watch:
            say("워치 앱 만드는 중")
            watch_apk = build_watch_apk(home, tc, java, javac, ks, pw, app_id, name, icon_info["icon_bg"],
                                        accent or icon_color or (theme if not is_near_white(theme) else "#2DD4DA"),
                                        res, version_code, version_name, out_dir, workdir, alarms=bool(opt["alarms"]))
            if cert_digest(java, p["apksigner"], watch_apk, workdir) != digest:
                raise Fail("워치 앱의 서명이 폰 앱과 다릅니다 (Data Layer 가 연결되지 않음).")

        reg["apps"][app_id] = {
            "url": url, "name": name, "version_code": version_code, "version_name": version_name,
            "theme_color": theme, "background_color": bg, "icon_from": icon_from, "explicit": explicit,
            "apk": str(apk), "apk_sha256": file_hashes(apk)[1], "cert_sha256": digest, "widget": bool(widget_js),
            "cards": bool(cards_cfg), "watch_apk": str(watch_apk) if watch_apk else None,
            "built_at": time.strftime("%Y-%m-%d %H:%M:%S")}
        save_registry(home, reg)
    finally:
        shutil.rmtree(workdir, ignore_errors=True)

    say("")
    say(f"완성: {apk} ({apk.stat().st_size / 1024:.0f}KB)")
    say(f"  이름 {name} | id {app_id} | 버전 {version_name} (코드 {version_code}) | 안드로이드 7.0 이상")
    say(f"  색 {theme} / 배경 {bg} | 아이콘: {icon_from}")
    if cards_cfg:
        how = ("MacroDroid 가 카드 알림을 넘겨준다 (설정 화면에 키·넣을 값)" if cards_via == "intent"
               else "앱이 직접 알림을 읽는다 (알림 접근 권한. 직접 설치는 Play 프로텍트가 막을 수 있음)")
        say(f"  카드 결제 자동 등록: 있음 (담당자 {', '.join(cards_cfg['owners'])}; {how}). 앱이 처음 열릴 때 설정을 묻는다")
    if widget_js:
        kinds = (f" 2종: '{widget_label or name}', '{widget_alt_label}'" if widget_alt_label else "")
        if widget_sizes:
            kinds += " 크기별: " + ", ".join(f"{w}×{h}" for w, h in widget_sizes)
        if alt_scroll or alt_sizes:
            kinds += f" ('{widget_alt_label}'" + (": 넘겨 보는 목록" if alt_scroll else "") + (
                (", 크기별: " if alt_scroll else ": 크기별: ") + ", ".join(f"{w}×{h}" for w, h in alt_sizes) if alt_sizes else "") + ")"
        if widget_refresh:
            when = ""
            if refresh_plan[3]:
                when += "".join("월화수목금토일"[d - 1] for d in refresh_plan[3]) + "요일 "
            if refresh_plan[2]:
                when += f"{refresh_plan[2][0]:02d}~{refresh_plan[2][1]:02d}시 "
            kinds += f", 새로고침 단추 + 화면이 켜져 있을 때 {when}{widget_refresh}분마다 자동 새로고침"
            if refresh_plan[0]:
                kinds += (" (사이트를 열지 않음 — 앱 안 빈 페이지에서 스크립트만, 사이트 서버·Gemini 요청 차단"
                          + (f", 허락한 주소만: {' '.join(refresh_plan[1])}" if refresh_plan[1] else "") + ")")
        if opt["mic"]:
            kinds += ", 마이크 단추(음성 대화)"
        say(f"  홈 화면 위젯: 있음{kinds} (설치 후 홈 화면을 길게 눌러 '위젯'에서 이 앱을 고른다. 앱을 열 때마다 새로 읽는다)")
        if feed:
            say(f"  '{feed[0]}' 위젯: 있음, 크기별: " + ", ".join(f"{a}×{b}" for a, b in (feed_sizes or FEED_SIZES_DEFAULT))
                + f" (앱이 로그인 쿠키로 {feed[1]} 를 직접 읽음 — ⟳ 바로 새로고침, 위젯을 누르면 다음 정류장(2곳 이상일 때, "
                "전체→1번→2번, 아니면 새로고침 — 앱은 열지 않음), 화면이 켜져 있을 때 1분마다)")
    if opt["notify"]:
        say("  앱 알림: 있음 (사이트의 /urlapp-notify.json 을 15분마다, 웹 알림 → 폰 알림. 안드로이드 13+ 은 처음 열 때 권한을 묻는다)")
    if car_bt:
        say(f"  차량 블루투스 → 운전 모드: 있음 (이름 패턴 '{car_bt}' 또는 설정 창에서 고른 기기에 연결되면 사이트의 "
            "window.setCarMode(true, false), 끊어지면 false — 앱을 열어 둘 때·열 때. 바로가기 "
            + ("'블루투스'" if bt_mic else "'차량 블루투스'") + ", "
            "안드로이드 12+ 는 '근처 기기' 권한을 처음 한 번 묻는다)")
    if bt_mic:
        say("  이어폰 통화 마이크: 있음 — 일반 대화 자동 사용은 기본 꺼짐 (바로가기 " + ("'블루투스'" if car_bt else "'이어폰 마이크'")
            + " 설정 창에서 켜면 블루투스 이어폰·차 핸즈프리가 연결돼 있을 때 대화 창·사이트의 한 마디 듣기를 그 마이크로 — "
            "듣는 동안만 통화 길(SCO), 끝나면 음악 길로. 사이트는 window.urlappBluetoothMic(true|false) 로 잡고 놓는다)")
    if call_mode:
        say("  이어폰 통화 모드: 있음 (바로가기 '이어폰 통화'·설정 창·사이트의 window.urlappCallMode(true|false) 로 켜고 끈다 — "
            "앱이 직접 이어폰 마이크로 녹음(AudioRecord + setPreferredDevice) → 사이트의 POST /api/stt(시작할 때 /api/stt/warm) → POST /api/urlapp/ask(옛 사이트면 숨은 화면의 urlappAsk) → 이어폰으로 읽기를 "
            "화면이 꺼져도 되풀이. 마이크 전경 서비스 + '통화 종료' 알림, '그만'·전화가 오면 끝. 자비스가 말하는 중에 말하면(말로 끼어들기 — "
            "에코 제거, 설정 창에서 끔)·이어폰 단추 한 번·사이트의 window.urlappStopSpeak() 이면 통화는 그대로 두고 읽던 말만 끊고 바로 듣는다. "
            "통화 목소리는 폰 고음질 읽어 주기가 기본, 설정 창에서 'PC 무료 Edge 뉴럴'을 고르면 문장마다 POST /api/tts {text, engine:\"edge\"} 의 MP3 — 5초 안에 안 오면 폰 목소리로. "
            "주머니 속 지지직 줄이기: 녹음 스레드 소리 우선순위·버퍼 넉넉히·폰 기본 잡음 억제·자동 음량(기본 끔 — 설정 창에서 켬, 에코 제거는 끼어들기 켬일 때만)·단추용 무음은 처음 한 번, 끼어들기를 끄면 말하는 동안 녹음을 쉰다. "
            "말하는 중 실시간 글자: 안드로이드 13+ 에 한국어 기기 안 인식이 있고 통화 시작 점검(넣어 준 소리를 읽나·마이크를 따로 열지 않나)을 통과하면 이어폰 소리를 폰 안에서 바로 글자로(인터넷 없이), "
            "안 되면 1.3초마다 POST /api/stt/partial → 상태의 partial(urlappcallmode)·partialSrc — 설정 창에서 방식 고르기·끄기. "
            "말이 끝나면 폰 인식 글이 3글자 이상이면 그대로 자비스에(아니면 POST /api/stt 에 phone_text 와 함께 — low_confidence·garbled 면 폰 글, 없으면 다시 묻기), "
            "최종 인식 글이 깨졌으면(�) 자비스에 보내지 않고 다시 묻는다. 말 끝은 3초 조용할 때(설정 창 1.5~5초) — 그 사이 이어 말하면 한 말로 "
            "이어 붙이고(폰 인식 엔진도 같은 말 안에서 다시 켜 조각 글을 잇고, 쉼 뒤 엔진이 중간 글을 새로 써도 앞 글을 먼저 모은다), "
            "말 끝 '보내'·'전송'이나 사이트의 window.urlappCallSendNow() 면 바로 보낸다)")
    if opt["coach"]:
        say("  모바일 라이브 코치: 있음 (접근성 서비스 '자비스 코치' — 폰 설정의 접근성을 켜면 코치도 켜진다(앱의 '코치 켜기'로 끄고 켬). 🎙 시키기는 아래 '듣는 중' 막대(마이크 권한), '사진첩 캡처·중복 사진 지워 줘'는 사진 정리 창(사진 보기 권한, 안드로이드 확인 창에서 허용해야 휴지통으로). "
            "작은 얼굴 버블(접근성 오버레이, 다른 앱 위 표시 권한 없음)·글자 말풍선만 조용히 [🔊 듣기][✨ 지금 봐줘][🎙 시키기][😴 30분][✕], "
            "자동 코칭 POST /api/mobile_coach/analyze (화면이 바뀌면 12초 간격), 시키기 /command → /plan 최대 10번. "
            "금융·결제·인증서·비밀번호 앱은 읽지도 보내지도 시키지도 않음(0바이트), 카톡·텔레그램·문자는 평소 보지 않고 직접 시킨 카톡 보내기만, "
            "비밀번호 칸은 비워 보내고 입력 안 함, 결제·전송·삭제 같은 버튼은 확인 카드 승인 뒤에만. 사이트의 window.urlappMobileControl(command)")
    if opt["coach"] and opt["hand"]:
        say("  손동작 포인터: 있음 (CAMERA 권한이 늘어난다 — 처음 켤 때 폰이 묻는다. 말풍선의 [🖐 손동작 켜기]나 '손동작 켜 줘'로 켜고, "
            "사이트의 /hand?float=1 을 작은 창에 띄운 동안만 카메라가 켜진다. 금융·인증 앱과 비밀번호 칸에서는 카메라를 멈추고 누르지 않으며, "
            "보내기·삭제·결제 같은 단추는 확인 카드를 손가락으로 승인해야 누른다. 손바닥을 펴고 잠깐 멈췄다가 위로=홈, 왼쪽=뒤로, 오른쪽=최근 앱. 엄지·검지를 붙인 채 옆으로 밀면 옆 화면)")
    if opt["location"]:
        say("  현재 위치: 있음 (앱을 쓰는 동안만 — 사이트가 처음 물을 때 폰이 위치 권한을 한 번 묻는다. 자기 사이트의 "
            "navigator.geolocation·window.urlappGetLocation(timeoutMs) → {lat, lon, accuracy} 또는 {error}, 한 번 재고 끝"
            + (". 통화 모드에서 질문에 '얼마나 걸려'·'어떻게 가'·'길찾기'·'근처'·'여기'·'날씨' 같은 말이 있으면 90초 안의 위치(없으면 "
               "한 번 새로 재서)를 POST /api/urlapp/ask 의 geo 로 붙인다" if call_mode else "")
            + ". 뒤에서 늘 재는 권한(ACCESS_BACKGROUND_LOCATION)은 넣지 않는다)")
    if opt["alarms"]:
        say("  알람: 있음 (사이트의 /urlapp-alarms.json 을 앱을 열 때·15분마다·재부팅 뒤·사이트의 urlappSyncAlarms() 때 읽어 정각에 — "
            "화면이 꺼져 있어도 강한 반복 진동 + 알림(끄기 / 5분 뒤) + 잠금 화면 창, 끄기·미루기는 POST /api/alarms 로 사이트에도)")
    if update_url:
        say(f"  앱 안 업데이트: {update_url}" + (" (암호화: 열쇠는 ~/.jarvis-url-app/update-keys/ 와 앱 안에만)"
                                              if opt["update_encrypt"] else ""))
    if watch_apk:
        say(f"  워치 앱: {watch_apk} ({watch_apk.stat().st_size / 1024:.0f}KB, Wear OS 3+, 같은 서명) — 타일(위젯 요약 + '말하기') + "
            "대화 화면(워치에서 말하면 폰이 사이트에 묻고 답을 워치에). 워치에는 직접 설치(adb)한다. 사이트 주소는 워치 앱에 없다")
        if not widget_js:
            say("  주의: 위젯 스크립트(--widget)가 없어 워치 타일에 보일 요약이 없다 (말하기는 된다)")
    if voice_icon:
        say(f"  대화 창 아이콘: '{voice_icon}' (누르면 바로 듣는 대화 창. 빅스비 빠른 명령어에서 이 앱을 열게 하면 "
            f"'하이 빅스비, …' 로 부를 수 있다)")
    if hotword:
        say(f"  호출어: ‘{hotword['phrases'][0]}’ 등 {len(hotword['phrases'])}개 (앱 아이콘 길게 누르기 → 설정에서 켠다. "
            f"음성 모델 약 {hotword['model_size'] // 1_000_000}MB 는 폰이 그때 받는다. 소리는 폰 안에서만, 화면이 켜져 있을 때 듣는 것이 기본)")
    if opt["mic"]:
        say("  마이크·음성 대화: 있음 (마이크 권한은 처음 쓸 때 묻는다. 웹 음성 기능 → 폰의 음성 인식·읽어 주기, "
            "마이크 모드 = 사이트의 urlappMic 또는 urlappAsk. 말하기 볼륨 기본 70% — 사이트의 urlappTtsVolume, 시스템 볼륨은 그대로. "
            "읽어 주기는 삼성·구글의 고음질 한국어 목소리(여성 — 남성 목소리는 스스로 고르지 않음)를 골라 쓰고 설정 창에서 엔진·들어 보기, 사이트의 window.urlappOpenTtsSettings() 는 폰의 읽어 주기 설정을 연다)")
    if parse_start_tab(opt["start_tab"]):
        say(f"  시작 탭: {' / '.join(parse_start_tab(opt['start_tab']))} (앱을 열 때·10분 넘게 나가 있다 돌아올 때 그 탭을 눌러 준다)")
    say(f"  다른 사이트 링크: {'브라우저로' if opt['external'] == 'browser' else '앱 안에서'} | 앱 안에서 여는 사이트: "
        + ", ".join(cfg["hosts"]))
    say("설치: 이 APK 를 태블릿·폰으로 옮겨 파일을 누르고 '출처를 알 수 없는 앱 설치'를 그 앱(파일 관리자 등)에만 허용한다."
        + (" 같은 키로 서명했으므로 기존 앱 위에 업데이트된다 (로그인 유지)." if version_code > 1 else ""))
    return 0


def link_file_json(cards_cfg):
    """사이트에 둘 연동 약속 파일(/urlapp.json)의 내용 — 카드 등록이 쓰는 주소와 칸 이름."""
    keep = {k: cards_cfg[k] for k in ("add", "history", "delete", "default_category") if k in cards_cfg}
    return {
        "_comment": "우리집 가계부 앱(안드로이드)과의 연동 약속. 지출 추가·월별 내역·삭제 API 의 주소나 칸 이름을 바꾸면 "
                    "이 파일도 같이 바꿔 주세요. 앱은 이 파일을 읽어 따라갑니다.",
        "version": 1,
        "cards": keep,
    }


def update_key(home, app_id, create=False):
    """앱마다 하나인 업데이트 열쇠 (32바이트, base64). ~/.jarvis-url-app/update-keys/<앱 id>.key (나만 읽게).
    서명 키처럼 잃어버리면 그 앱은 앱 안 업데이트를 받지 못한다 (파일로 다시 설치하면 새 열쇠로)."""
    d = home / "update-keys"
    f = d / (app_id + ".key")
    if f.is_file():
        return f.read_text(encoding="utf-8").strip()
    if not create:
        raise Fail(f"업데이트 열쇠가 없습니다: {f}")
    d.mkdir(parents=True, exist_ok=True)
    try:
        os.chmod(d, 0o700)
    except OSError:
        pass
    key = base64.b64encode(os.urandom(32)).decode("ascii")
    fd = os.open(f, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(fd, "w", encoding="utf-8") as out:
        out.write(key + "\n")
    return key


def seal_file(home, app_id, src, dst, mode="seal"):
    java, _, _ = require_java()
    keyfile = home / "update-keys" / (app_id + ".key")
    if not keyfile.is_file():
        raise Fail(f"업데이트 열쇠가 없습니다: {keyfile}")
    r = subprocess.run([java, str(SEAL_TOOL), mode, str(keyfile), app_id, str(src), str(dst)],
                       capture_output=True, text=True)
    if r.returncode != 0:
        raise Fail("업데이트 파일 암호화 실패: " + (r.stderr or r.stdout).strip()[-300:])


def cmd_publish(args):
    """최신 APK 를 out_dir/<앱 id>-v<버전>.apk 로 두고(그 앱의 옛 APK 는 지움) out_dir/<앱 id>.json 을 쓴다.
    정보 파일의 apk 주소는 앱에 넣은 update_url 과 같은 곳(폴더)이다. 올리기(git push 등)는 사람이·자비스가 한다."""
    reg = load_registry(home_dir())
    t = args.target.strip()
    found = [(k, v) for k, v in reg["apps"].items() if k == t or v.get("url", "").rstrip("/") == t.rstrip("/")]
    if not found:
        raise Fail(f"만든 앱 중에 없습니다: {t} (url_app.py list 로 확인)")
    app_id, rec = found[0]
    update_url = (rec.get("explicit") or {}).get("update_url")
    if not update_url or update_url == "none":
        raise Fail("이 앱은 --update-url 없이 만들었습니다. --update-url 을 주고 다시 build 한 뒤 publish 하세요.")
    if not update_url.rsplit("/", 1)[1] == app_id + ".json":
        raise Fail(f"--update-url 의 파일 이름은 {app_id}.json 이어야 합니다: {update_url}")
    apk = Path(rec["apk"])
    if not apk.is_file():
        raise Fail(f"APK 가 없습니다: {apk} (다시 build 하세요)")
    out = Path(args.out_dir).expanduser()
    out.mkdir(parents=True, exist_ok=True)
    encrypt = bool((rec.get("explicit") or {}).get("update_encrypt"))
    # 암호화한 업데이트는 .bin (내용·주소를 볼 수 없다), 아니면 .apk
    name = f"{app_id}-v{rec['version_code']}." + ("bin" if encrypt else "apk")
    for old in list(out.glob(f"{app_id}-v*.apk")) + list(out.glob(f"{app_id}-v*.bin")):
        if old.name != name:
            old.unlink()
    if encrypt:
        seal_file(home_dir(), app_id, apk, out / name)
    else:
        shutil.copyfile(apk, out / name)
    notes = args.notes.strip()
    if len(notes) > 300:
        raise Fail("--notes 는 300자까지입니다.")
    info = {"package": app_id, "version_code": rec["version_code"], "version_name": rec["version_name"],
            "apk": update_url.rsplit("/", 1)[0] + "/" + name, "sha256": file_hashes(out / name)[1],
            "size": (out / name).stat().st_size, "notes": notes,
            "published_at": time.strftime("%Y-%m-%d %H:%M")}
    if encrypt:
        info.update({"encrypted": "aes-256-gcm", "apk_sha256": file_hashes(apk)[1]})
    (out / (app_id + ".json")).write_text(json.dumps(info, ensure_ascii=False, indent=1) + "\n", encoding="utf-8")
    say(f"올릴 파일: {out / name} , {out / (app_id + '.json')}")
    say(f"  {rec['name']} {rec['version_name']} (코드 {rec['version_code']}) — 이 두 파일을 올리면 앱이 6시간 안에(또는 '업데이트 확인') 묻는다")
    return 0


def cmd_link_file(args):
    print(json.dumps(link_file_json(load_cards_config(Path(args.cards).expanduser())), ensure_ascii=False, indent=2))
    return 0


def static_part(path):
    return path.split("{")[0].split("?")[0]


def cmd_link_check(args):
    """재배포 뒤 연동 점검: 사이트의 /urlapp.json 과 사이트 코드(자바스크립트)만 본다. 가계 데이터는 받지 않는다."""
    url = normalize_url(args.url)
    origin = "{0.scheme}://{0.netloc}".format(urllib.parse.urlsplit(url))
    problems, notes = [], []
    link = None
    try:
        _, _, body = http_get(origin + "/urlapp.json", 200_000)
        if body.lstrip()[:1] == b"<":
            raise ValueError("아직 없음 (사이트가 화면 페이지를 돌려줌)")
        link = json.loads(body.decode("utf-8"))
        if not isinstance(link, dict) or not isinstance(link.get("cards"), dict):
            problems.append("/urlapp.json 에 cards 가 없습니다")
            link = None
        else:
            notes.append("/urlapp.json 있음")
    except Exception as e:  # noqa: BLE001
        why = str(e) if isinstance(e, ValueError) and "아직 없음" in str(e) else type(e).__name__
        problems.append(f"/urlapp.json 을 읽지 못함 ({why}) — 앱은 앱 기본 설정을 쓴다")
    cards = (link or {}).get("cards") or {}
    if args.cards:
        base_cfg = load_cards_config(Path(args.cards).expanduser())
        for k in ("add", "history", "delete"):
            cards.setdefault(k, base_cfg[k])
    for k in ("add", "history", "delete"):
        v = cards.get(k)
        if not (isinstance(v, dict) and isinstance(v.get("path"), str) and v["path"].startswith("/")
                and not v["path"].startswith("//")):
            problems.append(f"cards.{k}.path 가 없거나 같은 사이트 주소가 아님")
    # 사이트 코드에 그 주소·칸 이름이 아직 있는지 (화면이 같은 API 를 쓰는지)
    js_text = ""
    try:
        _, _, page = http_get(url, 3_000_000)
        for src in re.findall(r'<script[^>]+src="([^"]+\.js)"', page.decode("utf-8", "replace")):
            if src.startswith("http") and urllib.parse.urlsplit(src).netloc != urllib.parse.urlsplit(origin).netloc:
                continue
            _, _, js = http_get(urllib.parse.urljoin(url, src), 8_000_000)
            js_text += js.decode("utf-8", "replace")
    except Exception as e:  # noqa: BLE001
        problems.append(f"사이트 코드를 읽지 못함 ({type(e).__name__})")
    if js_text:
        for k in ("add", "history", "delete"):
            v = cards.get(k)
            if isinstance(v, dict) and isinstance(v.get("path"), str):
                sp = static_part(v["path"])
                (notes if sp in js_text else problems).append(
                    f"{k}: 사이트 코드에 {sp} " + ("있음" if sp in js_text else "없음 — API 가 바뀌었을 수 있음"))
        body = (cards.get("add") or {}).get("body") or {}
        for field in body:
            if field not in js_text:
                problems.append(f"add: 칸 이름 {field} 가 사이트 코드에 없음 — 칸 이름이 바뀌었을 수 있음")
    # 폰 상태 받는 곳 (있을 때만): 주소 모양, 그리고 GET 으로 그 주소가 서버에 있는지 (로그인 없이 401·403·405 면 있음, 404 면 없음)
    st = cards.get("status")
    if st is not None:
        if not (isinstance(st, dict) and isinstance(st.get("path"), str) and st["path"].startswith("/")
                and not st["path"].startswith("//")):
            problems.append("cards.status.path 가 없거나 같은 사이트 주소가 아님")
        else:
            try:
                http_get(urllib.parse.urljoin(origin, st["path"]), 200_000)
                notes.append(f"status: {st['path']} 있음 (로그인 없이 열림 — 서버가 앱 연동 키를 확인하는지 봐 주세요)")
            except urllib.error.HTTPError as e:
                if e.code in (401, 403, 405):
                    notes.append(f"status: {st['path']} 있음 (로그인·키 없이는 {e.code})")
                else:
                    problems.append(f"status: {st['path']} 가 서버에 없음 (HTTP {e.code}) — 폰 상태를 받지 못함")
            except Exception as e:  # noqa: BLE001
                problems.append(f"status: {st['path']} 확인 못 함 ({type(e).__name__})")
    for n in notes:
        say(f"  ✔ {n}")
    for p_ in problems:
        say(f"  ✖ {p_}")
    say("연동 점검: " + ("문제 없음" if not problems else f"확인할 것 {len(problems)}개"))
    return 0 if not problems else 1


def cmd_list(args):
    reg = load_registry(home_dir())
    if not reg["apps"]:
        say("아직 만든 앱이 없습니다.")
        return 0
    for app_id, a in sorted(reg["apps"].items(), key=lambda kv: kv[1].get("built_at", "")):
        say(f"- {a['name']}  ({a['url']})")
        say(f"    id {app_id} | 버전 {a['version_name']} | {a['built_at']} | {a['apk']}")
    return 0


# ---------------------------------------------------------------- 자체 시험

def _png(size, rgba_fn):
    import zlib
    raw = b"".join(b"\x00" + b"".join(bytes(rgba_fn(x, y, size)) for x in range(size)) for y in range(size))
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def _png_rect(w, h, rgba):
    import zlib
    raw = b"".join(b"\x00" + bytes(rgba) * w for _ in range(h))
    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def cmd_selftest(args):
    import http.server
    import threading

    results = []

    def check(label, cond, detail=""):
        results.append(bool(cond))
        say(f"  [{'통과' if cond else '실패'}] {label}" + (f" — {detail}" if detail and not cond else ""))

    def raises(fn):
        try:
            fn()
        except Fail:
            return True
        return False

    say("1) 단위 시험")
    check("id: 호스트", derive_app_id("https://my-site.vercel.app/") == "app.jarvis.web.my_site_vercel_app")
    check("id: 경로가 다르면 다른 id", derive_app_id("https://a.com/x") != derive_app_id("https://a.com/y"))
    check("id: 숫자로 시작하는 호스트", derive_app_id("http://192.168.0.5:8080/").startswith("app.jarvis.web.h192_168_0_5_8080"))
    check("id: 잘못된 --id 거부", raises(lambda: check_app_id("1bad.id")) and raises(lambda: check_app_id("app.new.x")))
    check("주소: 스킴 없으면 https", normalize_url("example.com") == "https://example.com/")
    check("주소: ftp 거부", raises(lambda: normalize_url("ftp://example.com")))
    check("주소: 아이디·비밀번호 거부", raises(lambda: normalize_url("https://u:p@example.com/")))
    check("색: #abc", parse_css_color("#abc") == "#AABBCC")
    check("색: rgb()", parse_css_color("rgb(26, 115, 232)") == "#1A73E8")
    check("색: 이상한 값", parse_css_color("var(--x)") is None)
    check("문자열 이스케이프", android_string("@Tom's \"app\" & <b>") == "\\@Tom\\'s \\\"app\\\" &amp; &lt;b&gt;")
    check("제목 줄이기", short_title("찰스 노트 | 오늘의 지식") == "찰스 노트")
    check("제어 문자 제거", clean_text("A\u202eB\x00C") == "ABC")
    png = _png(96, lambda x, y, s: (200, 40, 40, 255))
    check("PNG 크기 읽기", image_size(png) == (96, 96))
    ico = struct.pack("<HHH", 0, 1, 1) + struct.pack("<BBBBHHII", 96, 96, 0, 0, 1, 32, len(png), 22) + png
    check("ICO 안의 PNG 꺼내기", png_from_ico(ico) == png)
    mx = manifest_xml("app.jarvis.web.x", True, "landscape")
    check("매니페스트: 평문 http 허용·방향", 'usesCleartextTraffic="true"' in mx and "sensorLandscape" in mx)
    check("매니페스트: 방향 자동이면 예외 속성 없음", "PROPERTY_COMPAT" not in manifest_xml("a.b", False, "auto"))

    home = home_dir()
    tc = toolchain_dir(home)
    if not toolchain_ready(tc) or not find_java():
        say("2) 실제 빌드 시험: 건너뜀 (setup 을 먼저 실행해야 함)")
    else:
        say("2) 실제 빌드 시험 (임시 폴더, 로컬 시험 서버)")
        tmp_home = Path(tempfile.mkdtemp(prefix="urlapp-selftest-"))
        for f in (home / "deps").glob("*.aar"):  # 이미 받은 호출어 묶음 (SHA-256 은 fetch_verified 가 다시 확인) — 점검마다 새로 받다 429 로 끊기던 것
            (tmp_home / "deps").mkdir(exist_ok=True)
            shutil.copyfile(f, tmp_home / "deps" / f.name)
        site = Path(tempfile.mkdtemp(prefix="urlapp-site-"))
        (site / "app").mkdir()
        (site / "app" / "index.html").write_text(
            "<!doctype html><html><head><title>Charles Notes | daily</title>"
            '<meta name="theme-color" content="#1a73e8">'
            '<meta name="theme-color" media="(prefers-color-scheme: dark)" content="#202124">'
            '<link rel="apple-touch-icon" href="/icon.png"><link rel="manifest" href="/m.json">'
            "</head><body>hi</body></html>", encoding="utf-8")
        (site / "m.json").write_text(json.dumps({
            "short_name": "찰스 노트", "background_color": "#ffffff",
            "icons": [{"src": "/mask.png", "sizes": "256x256", "type": "image/png", "purpose": "maskable"}]}),
            encoding="utf-8")
        (site / "icon.png").write_bytes(_png(180, lambda x, y, s: (255, 200, 0, 255)))
        (site / "mask.png").write_bytes(_png(256, lambda x, y, s: (
            (20, 120, 60, 255) if (x - s / 2) ** 2 + (y - s / 2) ** 2 > (s / 4) ** 2 else (255, 255, 255, 255))))

        class Quiet(http.server.SimpleHTTPRequestHandler):
            def __init__(self, *a, **k):
                super().__init__(*a, directory=str(site), **k)

            def log_message(self, *a):
                pass

        srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Quiet)
        threading.Thread(target=srv.serve_forever, daemon=True).start()
        base = f"http://127.0.0.1:{srv.server_address[1]}"
        old_env = {k: os.environ.get(k) for k in ("JARVIS_URL_APP_HOME", "JARVIS_URL_APP_TOOLCHAIN")}
        os.environ["JARVIS_URL_APP_HOME"] = str(tmp_home)
        os.environ["JARVIS_URL_APP_TOOLCHAIN"] = str(tc)
        java, javac, _ = find_java()
        tp = tool_paths(tc)
        parser = build_parser()
        try:
            def build(*argv):
                return cmd_build(parser.parse_args(["build", *argv]))

            build(base + "/app/")
            reg = load_registry(tmp_home)
            app_id, rec = next(iter(reg["apps"].items()))
            apk = Path(rec["apk"])
            b = badging(tp["aapt2"], apk, tmp_home)
            check("빌드 1: 이름은 매니페스트 short_name", b.get("label") == "찰스 노트", str(b))
            check("빌드 1: 버전 코드 1, SDK 24/36", (b.get("version_code"), b.get("min_sdk"), b.get("target_sdk"))
                  == (1, "24", "36"), str(b))
            check("빌드 1: 인터넷 권한만 (+ 설치 때 자동 허용되는 네트워크 상태 확인)", b.get("permissions") == [
                "android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE"], str(b))
            check("빌드 1: 색은 페이지의 theme-color", rec["theme_color"] == "#1A73E8", rec["theme_color"])
            check("빌드 1: maskable 아이콘 사용", rec["icon_from"].endswith("/mask.png"), rec["icon_from"])
            with zipfile.ZipFile(apk) as z:
                names = set(z.namelist())
                cfg = json.loads(z.read("assets/urlapp.json"))
            check("빌드 1: dex·설정·다운로드 도우미·아이콘 포함", {"classes.dex", "assets/urlapp.json",
                                                    "assets/urlapp-download.js", "resources.arsc",
                                            "AndroidManifest.xml"} <= names and any("ic_launcher_fg" in n for n in names))
            check("빌드 1: 설정의 주소·호스트", cfg["url"] == base + "/app/" and cfg["hosts"] == ["127.0.0.1"], str(cfg))
            check("빌드 1: 정렬", not check_alignment(apk))
            mf1 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", str(apk)], tmp_home, "xmltree")
            check("빌드 1: 자기 사이트 주소로 앱을 여는 길 (BROWSABLE, 자동 확인 없음 → 다른 링크를 가로채지 않음)",
                  "android.intent.action.VIEW" in mf1 and "android.intent.category.BROWSABLE" in mf1
                  and '"127.0.0.1"' in mf1 and "autoVerify" not in mf1, mf1[-500:])
            check("빌드 1: 서명 v2 이상 검증", "Verified using v2 scheme (APK Signature Scheme v2): true" in run(
                [java, "-jar", tp["apksigner"], "verify", "-v", apk], tmp_home, "verify"))

            build(base + "/app/", "--orientation", "portrait")
            rec2 = load_registry(tmp_home)["apps"][app_id]
            b2 = badging(tp["aapt2"], Path(rec2["apk"]), tmp_home)
            check("빌드 2: 같은 주소는 같은 id, 버전 2", b2.get("package") == app_id and b2.get("version_code") == 2)
            check("빌드 2: 같은 서명 키 (업데이트 설치 가능)", rec2["cert_sha256"] == rec["cert_sha256"])
            check("빌드 2: 지정한 옵션은 기억", rec2["explicit"].get("orientation") == "portrait")

            build(base + "/other", "--no-fetch", "--name", "@Tom's \"앱\" & <b>", "--icon", "letter",
                  "--external", "app", "--fullscreen", "--icon-color", "#4f46e5")
            reg3 = load_registry(tmp_home)
            id3 = next(k for k in reg3["apps"] if k != app_id)
            b3 = badging(tp["aapt2"], Path(reg3["apps"][id3]["apk"]), tmp_home)
            check("빌드 3: 특수문자 이름이 그대로", b3.get("label") == "@Tom's \"앱\" & <b>", str(b3.get("label")))
            check("빌드 3: 글자 아이콘", reg3["apps"][id3]["icon_from"].startswith("글자"))
            res3 = run([tp["aapt2"], "dump", "resources", reg3["apps"][id3]["apk"]], tmp_home, "dump resources")
            check("빌드 3: --icon-color 가 아이콘 바탕색", re.search(r"color/icon_bg\n\s+\(\) #ff4f46e5", res3) is not None)
            check("빌드 3: 다른 경로는 다른 id", id3 != app_id)
            check("잘못된 색 거부", raises(lambda: build(base + "/x", "--no-fetch", "--color", "blue-ish")))

            wide = site / "wide.png"  # 가로로 긴 꽉 찬 그림 (사용자가 준 사진·일러스트 같은)
            wide.write_bytes(_png_rect(300, 160, (40, 140, 200, 255)))
            build(base + "/wide", "--no-fetch", "--icon", str(wide))
            reg4 = load_registry(tmp_home)
            id4, rec4 = next((k, v) for k, v in reg4["apps"].items() if v["url"].endswith("/wide"))
            kept = Path(rec4["explicit"]["icon"])
            check("빌드 4: 아이콘 파일은 작업 폴더에 사본으로 기억",
                  kept.parent == tmp_home / "icons" and kept.read_bytes() == wide.read_bytes(), str(kept))
            check("빌드 4: 가로 그림도 글자 대신 그림으로", not rec4["icon_from"].startswith("글자"), rec4["icon_from"])
            wide.unlink()
            build(base + "/wide", "--no-fetch")
            check("빌드 4: 원본을 지워도 다시 만들기 됨",
                  load_registry(tmp_home)["apps"][id4]["version_code"] == 2)

            wjs = site / "w.js"
            wjs.write_text("// 시험용 위젯\nasync function () { return {title: 'T', rows: [{label: 'a', value: '1'}]}; };",
                           encoding="utf-8")
            build(base + "/widget", "--no-fetch", "--widget", str(wjs), "--accent", "#4f46e5")
            id5, rec5 = next((k, v) for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/widget"))
            mf = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec5["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(rec5["apk"]) as z:
                names5 = set(z.namelist())
                wasset = z.read("assets/urlapp-widget.js").decode("utf-8")
            res5 = run([tp["aapt2"], "dump", "resources", rec5["apk"]], tmp_home, "dump resources")
            check("빌드 5: 위젯 receiver 와 provider 정보", "app.jarvis.urlapp.WidgetProvider" in mf
                  and "android.appwidget.action.APPWIDGET_UPDATE" in mf and "android.appwidget.provider" in mf)
            check("빌드 5: 위젯 스크립트가 실행기 안에", WIDGET_SLOT not in wasset and "async function ()" in wasset
                  and '"__URLAPP_TOKEN__"' in wasset)
            check("빌드 5: 위젯 화면·밤 색", "layout/urlapp_widget" in res5 and "xml/urlapp_widget_info" in res5
                  and re.search(r"color/widget_accent\n\s+\(\) #ff4f46e5", res5) is not None
                  and "(night)" in res5)
            check("빌드 5: 설정에 강조색", json.loads(zipfile.ZipFile(rec5["apk"]).read("assets/urlapp.json"))["accent"]
                  == "#4F46E5")
            check("빌드 5: 기본 위젯은 4줄·두 칸 높이·한 종류", "id/w_row4" in res5 and "id/w_row5" not in res5
                  and "var MAX_ROWS = 4;" in wasset and "WidgetProviderAlt" not in mf
                  and "layout/urlapp_widget_alt" not in res5)
            w6 = site / "w6.js"
            w6.write_text("// urlapp:rows 6\n// urlapp:label 전체 & '요약'\n// urlapp:alt-label 카드 사용\n// urlapp:alt-rows 4\n"
                          "// urlapp:refresh-min 10\n// urlapp:refresh-offline firestore.googleapis.com securetoken.googleapis.com\n"
                          "// urlapp:refresh-hours 8-20\n// urlapp:refresh-days mon-fri\n"
                          "async function (site) { return null; }", encoding="utf-8")
            build(base + "/widget6", "--no-fetch", "--widget", str(w6))
            rec56 = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/widget6"))
            res56 = run([tp["aapt2"], "dump", "resources", rec56["apk"]], tmp_home, "dump resources")
            with zipfile.ZipFile(rec56["apk"]) as z:
                a56 = z.read("assets/urlapp-widget.js").decode("utf-8")
                info56 = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/urlapp_widget_info.xml", rec56["apk"]],
                             tmp_home, "xmltree")
            check("빌드 5-6: urlapp:rows 6 이면 6줄·세 칸 높이", "id/w_row6" in res56 and "id/w_row7" not in res56
                  and "var MAX_ROWS = 6;" in a56 and re.search(r"targetCellHeight.*=3", info56) is not None, info56[-400:])
            mf56 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec56["apk"]], tmp_home, "xmltree")
            check("빌드 5-6: alt-label 이면 위젯 2종 (각자 이름)", "app.jarvis.urlapp.WidgetProviderAlt" in mf56
                  and "app.jarvis.urlapp.WidgetProvider\"" in mf56 and "string/widget_name" in res56
                  and "string/widget_alt_name" in res56 and "전체 & 'x'".replace("x", "요약") in res56
                  and "카드 사용" in res56, res56[-600:])
            with zipfile.ZipFile(rec56["apk"]) as z:
                alt_info = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/urlapp_widget_alt_info.xml", rec56["apk"]],
                               tmp_home, "xmltree")
            check("빌드 5-6: 두 번째 위젯은 자기 모양·4줄·3×2 (첫 위젯은 6줄·3×3)",
                  "layout/urlapp_widget_alt" in res56 and re.search(r"targetCellHeight.*=2", alt_info) is not None
                  and re.search(r"WidgetProviderAlt[\s\S]*?android:resource\(0x01010025\)=@" + re.escape(
                      (re.search(r"resource (0x[0-9a-f]+) xml/urlapp_widget_alt_info", res56) or [None, "?"])[1]), mf56)
                  is not None
                  and re.search(r"integer/urlapp_widget_alt_rows\n\s+\(\) 4", res56) is not None
                  and re.search(r"integer/urlapp_widget_rows\n\s+\(\) 6", res56) is not None
                  and "var ALT_ROWS = 4 ||" in a56, alt_info[-300:])
            # 넘겨 보는 목록 + 크기별 두 번째 위젯 (2026-11-28 '자비스 할 일': 3×3·4×2, 많으면 스크롤)
            w7 = site / "widget7.js"
            w7.write_text("// urlapp:alt-label 할 일\n// urlapp:alt-scroll\n// urlapp:alt-sizes 3x3,4x2\n"
                          "async function () { return null; }", encoding="utf-8")
            build(base + "/widget7", "--no-fetch", "--widget", str(w7))
            rec57 = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/widget7"))
            res57 = run([tp["aapt2"], "dump", "resources", rec57["apk"]], tmp_home, "dump resources")
            mf57 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec57["apk"]], tmp_home, "xmltree")
            lay57 = run([tp["aapt2"], "dump", "xmltree", "--file", "res/layout/urlapp_widget_alt.xml", rec57["apk"]], tmp_home, "xmltree")
            i57 = {k: run([tp["aapt2"], "dump", "xmltree", "--file", f"res/xml/{k}.xml", rec57["apk"]], tmp_home, "xmltree")
                   for k in ("urlapp_widget_alt_info", "urlapp_widget_alt2_info")}
            cells57 = {k: re.findall(r"targetCell(?:Width|Height)\(0x[0-9a-f]+\)=(?:\(type 0x10\)0x)?(\d+)", v) for k, v in i57.items()}
            with zipfile.ZipFile(rec57["apk"]) as z:
                a57 = z.read("assets/urlapp-widget.js").decode("utf-8")
                dex57 = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
            si57 = mf57.rfind("E: service", 0, max(mf57.find("app.jarvis.urlapp.WidgetListService"), 0))
            se57 = mf57.find(" E: ", si57 + 12)
            svc = mf57[si57:se57 if se57 > 0 else len(mf57)] if si57 >= 0 else ""
            # 목록 모양에도 그리는 코드가 만지는 id 가 모두 있고, 고정 줄(w_row1)은 없다 (줄 수 0)
            idhex57 = dict((n, h) for h, n in re.findall(r"resource (0x[0-9a-f]+) id/(w_[a-z0-9_]+)", res57))
            # w_refresh·w_mic 는 그 기능이 있는 앱에만 id 가 생긴다 (id 가 없으면 그리는 코드가 건너뜀) — 있으면 목록 모양에도 있어야 한다
            miss57 = [n for n in ("w_root", "w_bg", "w_title", "w_date", "w_note", "w_refresh", "w_mic", "w_list", "w_empty")
                      if (n in idhex57 or n not in ("w_refresh", "w_mic")) and (n not in idhex57 or f"=@{idhex57[n]}" not in lay57)]
            check("빌드 5-7: alt-scroll·alt-sizes → 두 번째 위젯이 넘겨 보는 카드 목록(ListView·카드·묶음 제목 줄·40줄) + 3×3·4×2 두 크기",
                  "ListView" in lay57 and "id/w_list" in res57 and "id/w_item" in res57 and "layout/urlapp_widget_item" in res57
                  and re.search(r"integer/urlapp_widget_alt_list\n\s+\(\) 1", res57) is not None
                  and re.search(r"integer/urlapp_widget_alt2_list\n\s+\(\) 1", res57) is not None
                  and re.search(r"integer/urlapp_widget_alt_rows\n\s+\(\) 0", res57) is not None
                  and re.search(r"integer/urlapp_widget_alt2_rows\n\s+\(\) 0", res57) is not None
                  and not miss57 and f"=@{idhex57.get('w_row1', 'x')}" not in lay57
                  and "app.jarvis.urlapp.WidgetProviderAlt2" in mf57 and "var ALT_ROWS = 40 ||" in a57
                  and "layout/urlapp_widget_group" in res57 and "drawable/urlapp_widget_list_bg" in res57
                  and "id/w_item_bar" in res57 and "id/w_item_sub" in res57 and "color/widget_bar_neg" in res57
                  and cells57 == {"urlapp_widget_alt_info": ["3", "3"], "urlapp_widget_alt2_info": ["4", "2"]}
                  and b"Lapp/jarvis/urlapp/WidgetListService;" in dex57, (cells57, miss57, lay57[:300]))
            check("빌드 5-7: 목록 줄을 주는 서비스는 시스템만 묶음 (BIND_REMOTEVIEWS, 내보내지 않음), 목록 없는 앱에는 없음",
                  "android.permission.BIND_REMOTEVIEWS" in svc and re.search(r"exported\(0x01010010\)=(false|\(type 0x12\)0x0\b)", svc)
                  and "WidgetListService" not in mf56 and "WidgetProviderAlt2" not in mf56, svc)
            cfg56 = json.loads(zipfile.ZipFile(rec56["apk"]).read("assets/urlapp.json"))
            cfg5 = json.loads(zipfile.ZipFile(rec5["apk"]).read("assets/urlapp.json"))
            check("빌드 5-6: urlapp:refresh-min 10 → 새로고침 단추·10분 자동 (기본 위젯은 0)",
                  cfg56.get("widget_refresh_min") == 10 and cfg5.get("widget_refresh_min") == 0
                  and "app.jarvis.urlapp.WidgetRefreshJob" in mf56 and "id/w_refresh" in res56
                  and "drawable/urlapp_widget_refresh" in res56, (cfg56.get("widget_refresh_min"), cfg5.get("widget_refresh_min")))
            check("빌드 5-6: refresh-offline·hours·days → 사이트를 열지 않는 새로고침(허락 주소), 평일 8~20시만 (기본 위젯은 없음)",
                  cfg56.get("widget_offline") is True
                  and cfg56.get("widget_offline_hosts") == ["firestore.googleapis.com", "securetoken.googleapis.com"]
                  and cfg56.get("widget_refresh_hours") == [8, 20] and cfg56.get("widget_refresh_days") == [1, 2, 3, 4, 5]
                  and "widget_offline" not in cfg5 and "widget_refresh_hours" not in cfg5
                  and widget_refresh_plan("// urlapp:refresh-days 월,수,금\n// urlapp:refresh-hours 22-6")[2:] == ([22, 6], [1, 3, 5])
                  and raises(lambda: widget_refresh_plan("// urlapp:refresh-hours 8-8"))
                  and raises(lambda: widget_refresh_plan("// urlapp:refresh-days fri-mon"))
                  and raises(lambda: widget_refresh_plan("// urlapp:refresh-offline https://x.com/a")),
                  {k: cfg56.get(k) for k in ("widget_offline", "widget_offline_hosts", "widget_refresh_hours", "widget_refresh_days")})
            wr = site / "wr.js"
            wr.write_text("// urlapp:refresh-min 2\nasync function () { return null; }", encoding="utf-8")
            check("새로고침 간격이 5~1440 분 밖이면 거부", raises(lambda: build(base + "/widgetr", "--no-fetch", "--widget", str(wr))))
            wl = site / "wl.js"
            wl.write_text("// urlapp:alt-label " + "가" * 31 + "\nasync function () { return null; }", encoding="utf-8")
            check("위젯 이름이 30자를 넘으면 거부", raises(lambda: build(base + "/widgetl", "--no-fetch", "--widget", str(wl))))
            # --widget-style dark: 늘 어두운 위젯 (앱 바탕색이 어두우면 그 색)
            build(base + "/wdark", "--no-fetch", "--widget", str(wjs), "--bg", "#021A20", "--widget-style", "dark")
            recd = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/wdark"))
            resd = run([tp["aapt2"], "dump", "resources", recd["apk"]], tmp_home, "resources")
            bgs = re.findall(r"color/widget_bg\n((?:\s+\(.*\) #[0-9a-f]+\n)+)", resd)
            vals = re.findall(r"#[0-9a-f]+", bgs[0]) if bgs else []  # 같은 값이면 aapt2 가 하나로 합친다
            check("--widget-style dark: 밝은/어두운 모드 모두 앱 바탕색 위젯", vals and set(vals) == {"#ff021a20"}, bgs[:1])
            # --mic + --widget-sizes: 크기별 위젯 3종(같은 내용)·마이크 단추·마이크 권한·음성 도우미·'마이크 모드' 바로가기
            check("위젯 크기 형식이 틀리면 거부", raises(lambda: parse_widget_sizes("4x2,9x9"))
                  and raises(lambda: parse_widget_sizes("4x2,4x2")) and raises(lambda: parse_widget_sizes("4x2,3x2,2x2,4x1,2x1"))
                  and parse_widget_sizes("4x2,3x2,2x2,4x1") == [(4, 2), (3, 2), (2, 2), (4, 1)]
                  and parse_widget_sizes("4x2, 3×2 2x2") == [(4, 2), (3, 2), (2, 2)])
            check("크기별 줄 수 (2칸 높이: 4줄, 가로 2칸이면 3줄)", size_rows((4, 2), 4) == 4 and size_rows((2, 2), 4) == 3
                  and size_rows((3, 1), 4) == 1 and size_rows((4, 1), 4) == 1 and size_rows((4, 4), 6) == 6)
            build(base + "/micw", "--no-fetch", "--widget", str(wjs), "--mic", "--widget-sizes", "4x2,3x2,2x2,4x1")
            recm = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/micw"))
            mfm = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recm["apk"]], tmp_home, "xmltree")
            resm = run([tp["aapt2"], "dump", "resources", recm["apk"]], tmp_home, "resources")
            with zipfile.ZipFile(recm["apk"]) as z:
                names_m = z.namelist()
                cfgm = json.loads(z.read("assets/urlapp.json"))
                scm = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", recm["apk"]], tmp_home, "xmltree")
                infos = {}
                for k in ("urlapp_widget_info", "urlapp_widget_s2_info", "urlapp_widget_s3_info", "urlapp_widget_s4_info"):
                    f = next((n for n in names_m if n.startswith("res/") and n.endswith(".xml")
                              and re.search(r"/" + k + r"\.xml$", n)), None)
                    infos[k] = run([tp["aapt2"], "dump", "xmltree", "--file", f, recm["apk"]], tmp_home, "xmltree") if f else ""
            cells = {k: re.findall(r"targetCell(?:Width|Height)\(0x[0-9a-f]+\)=(\d+)", v) for k, v in infos.items()}
            check("크기별 위젯: 4×2·3×2·2×2 세 가지가 위젯 목록에 따로", "app.jarvis.urlapp.WidgetProviderS2" in mfm
                  and "app.jarvis.urlapp.WidgetProviderS3" in mfm
                  and "app.jarvis.urlapp.WidgetProviderS4" in mfm
                  and cells == {"urlapp_widget_info": ["4", "2"], "urlapp_widget_s2_info": ["3", "2"],
                                "urlapp_widget_s3_info": ["2", "2"], "urlapp_widget_s4_info": ["4", "1"]}, cells)
            dps = {k: [int(float(x)) for x in re.findall(r"min(?:Width|Height)\(0x[0-9a-f]+\)=([0-9.]+)dp", v)]
                   for k, v in infos.items()}
            check("크기별 위젯: 넓은 칸 런처에서도 4×2 가 3칸으로 줄지 않고 낮은 칸(폴드 펼친 화면)에서 3칸으로 늘지 않게 (너비 300·210·130·300dp, 높이 125·125·125·50dp)",
                  dps == {"urlapp_widget_info": [300, 125], "urlapp_widget_s2_info": [210, 125],
                          "urlapp_widget_s3_info": [130, 125], "urlapp_widget_s4_info": [300, 50]}, dps)
            with zipfile.ZipFile(recm["apk"]) as z:
                f41 = next((n for n in z.namelist() if re.search(r"layout/urlapp_widget_s4\.xml$", n)), None)
            lay41 = run([tp["aapt2"], "dump", "xmltree", "--file", f41, recm["apk"]], tmp_home, "xmltree") if f41 else ""
            need41 = ["w_root", "w_bg", "w_title", "w_row1", "w_label1", "w_value1", "w_note", "w_refresh", "w_mic"]
            idhex = dict((n, h) for h, n in re.findall(r"resource (0x[0-9a-f]+) id/(w_[a-z0-9]+)", resm))
            missing41 = [n for n in need41 if n not in idhex or f"=@{idhex[n]}" not in lay41]
            check("4×1 위젯: 가로 한 줄 모양 (첫 줄만, 줄이 없을 때 안내), 그리는 코드가 만지는 id 가 모두 있음",
                  f41 is not None and not missing41 and f"=@{idhex.get('w_row2', 'x')}" not in lay41
                  and re.search(r"integer/urlapp_widget_s4_rows\n\s+\(\) 1", resm) is not None
                  and re.search(r"integer/urlapp_widget_s4_oneline\n\s+\(\) 1", resm) is not None, missing41)
            check("위젯 꾸미기: 길게 눌러 '설정'(다시 설정 가능·놓을 때 안 물음)·투명도용 바탕 그림·설정 화면",
                  all("app.jarvis.urlapp.WidgetSettingsActivity" in v and re.search(r"widgetFeatures\(0x[0-9a-f]+\)=(\(type 0x11\))?0x0*5\b", v)
                      for v in infos.values())
                  and "android.appwidget.action.APPWIDGET_CONFIGURE" in mfm and "id/w_bg" in resm, infos["urlapp_widget_info"][-600:])
            check("크기별 위젯: 줄 수 4·4·3", re.search(r"integer/urlapp_widget_rows\n\s+\(\) 4", resm) is not None
                  and re.search(r"integer/urlapp_widget_s2_rows\n\s+\(\) 4", resm) is not None
                  and re.search(r"integer/urlapp_widget_s3_rows\n\s+\(\) 3", resm) is not None)
            va = mfm[mfm.find("app.jarvis.urlapp.VoiceActivity"):]
            va = va[:min([i for i in (va.find("E: activity"), va.find("E: receiver"), va.find("E: service"), len(va)) if i > 0])]
            check("마이크: 위젯 대화 창(VoiceActivity)은 앱 안에서만 열리고 따로 떠서 최근 앱에 안 남음",
                  "app.jarvis.urlapp.VoiceActivity" in mfm and "style/VoiceTheme" in resm
                  and re.search(r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0)", va) is not None
                  and re.search(r"excludeFromRecents\(0x[0-9a-f]+\)=(true|\(type 0x12\)0xffffffff)", va) is not None, va[:900])
            check("마이크: 권한·음성 서비스 찾기·도우미·설정·위젯 단추·바로가기", "android.permission.RECORD_AUDIO" in mfm
                  and "android.speech.RecognitionService" in mfm and "android.intent.action.TTS_SERVICE" in mfm
                  and "assets/urlapp-speech.js" in names_m and cfgm.get("mic") is True and "id/w_mic" in resm
                  and "drawable/urlapp_widget_mic" in resm and "action.MIC" in scm)
            sp_js = zipfile.ZipFile(recm["apk"]).read("assets/urlapp-speech.js").decode("utf-8")
            check("마이크: 음성 도우미에 토큰 자리", sp_js.count('"__URLAPP_TOKEN__"') == 1 and "UrlAppSpeech" in sp_js)
            dexm = b"".join(zipfile.ZipFile(recm["apk"]).read(n) for n in zipfile.ZipFile(recm["apk"]).namelist() if re.fullmatch(r"classes\d*\.dex", n))
            check("마이크: 고음질 목소리 고르기(TtsPick)·읽어 주기 설정 열기(urlappOpenTtsSettings)",
                  b"Lapp/jarvis/urlapp/TtsPick;" in dexm and "urlappOpenTtsSettings" in sp_js and "openTtsSettings" in sp_js)
            mf_nomic = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recd["apk"]], tmp_home, "xmltree")
            check("--mic 없는 앱에는 마이크 권한·도우미·크기별 위젯 없음", "RECORD_AUDIO" not in mf_nomic
                  and "urlapp-speech.js" not in str(zipfile.ZipFile(recd["apk"]).namelist())
                  and "WidgetProviderS2" not in mf_nomic and json.loads(zipfile.ZipFile(recd["apk"]).read("assets/urlapp.json")).get("mic") is False)
            # 안드로이드 14+: 인터넷 조건을 건 작업 예약에는 ACCESS_NETWORK_STATE 가 꼭 있어야 한다 (없으면 앱이 꺼진다)
            raw = [f.name for f in SHELL_DIR.glob("*.java") if f.name != "Jobs.java" and "js.schedule(" in f.read_text(encoding="utf-8")]
            check("작업 예약: 네트워크 상태 권한이 늘 있고, 예약은 모두 Jobs.safe 로 (앱이 꺼지지 않게)",
                  'android.permission.ACCESS_NETWORK_STATE' in mf_nomic and "android.permission.ACCESS_NETWORK_STATE" in mfm
                  and not raw, raw)
            # --hotword: '하이 자비스' 호출어 — 엔진은 classes2.dex 로 따로, Vosk·JNA 네이티브 라이브러리, 마이크 전경 서비스
            check("호출어 문장: 기본은 앱 이름으로, 쉼표·여러 번, 형식이 틀리면 거부",
                  hotword_phrases("자비스", []) == ["하이 자비스", "헤이 자비스", "안녕 자비스"]
                  and hotword_phrases("x", ["헤이 찰스, 안녕 찰스!", "헤이 찰스"]) == ["헤이 찰스", "안녕 찰스"]
                  and raises(lambda: hotword_phrases("Jarvis", [])) and raises(lambda: hotword_phrases("자비스", ["자비스"]))
                  and raises(lambda: hotword_phrases("자비스", ["hey jarvis"])))
            check("--hotword 는 --mic 없이 거부", raises(lambda: build(base + "/hw0", "--no-fetch", "--name", "자비스", "--hotword")))
            for f in (home / "deps").glob("*.aar"):  # 이미 받아 둔 라이브러리는 다시 받지 않는다 (SHA-256 은 다시 확인)
                (tmp_home / "deps").mkdir(exist_ok=True)
                shutil.copyfile(f, tmp_home / "deps" / f.name)
            build(base + "/hw", "--no-fetch", "--name", "자비스", "--mic", "--hotword",
                  "--update-url", "https://raw.githubusercontent.com/o/r/app-releases/x.json")
            rech = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/hw"))
            mfh = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rech["apk"]], tmp_home, "xmltree")
            resh = run([tp["aapt2"], "dump", "resources", rech["apk"]], tmp_home, "resources")
            bh = badging(tp["aapt2"], rech["apk"], tmp_home)
            bh_raw = run([tp["aapt2"], "dump", "badging", rech["apk"]], tmp_home, "badging")
            with zipfile.ZipFile(rech["apk"]) as z:
                names_h = z.namelist()
                cfgh = json.loads(z.read("assets/urlapp.json"))
                dex1, dex2 = z.read("classes.dex"), z.read("classes2.dex") if "classes2.dex" in names_h else b""
                fill_h = z.read("assets/hotword-fillers.txt").decode("utf-8") if "assets/hotword-fillers.txt" in names_h else ""
            sch = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", rech["apk"]], tmp_home, "xmltree")
            check("호출어: 엔진·Vosk·JNA 는 classes2.dex 에만, 껍데기(classes.dex)에는 서비스만",
                  b"Lorg/vosk/Model;" in dex2 and b"Lapp/jarvis/urlapp/VoskEngine;" in dex2 and b"Lcom/sun/jna/Native;" in dex2
                  and b"Lorg/vosk/Model;" not in dex1 and b"Lapp/jarvis/urlapp/HotwordService;" in dex1
                  and b"Lapp/jarvis/urlapp/HotwordService;" not in dex2.replace(b"Lapp/jarvis/urlapp/HotwordEngine;", b""))
            libs_h = sorted(n for n in names_h if n.startswith("lib/"))
            check("호출어: 64·32비트 ARM 의 libvosk·libjnidispatch 만 (x86 은 뺌), 설치 때 풀기",
                  libs_h == ["lib/arm64-v8a/libjnidispatch.so", "lib/arm64-v8a/libvosk.so",
                             "lib/armeabi-v7a/libjnidispatch.so", "lib/armeabi-v7a/libvosk.so"]
                  and re.search(r"extractNativeLibs\(0x[0-9a-f]+\)=(true|\(type 0x12\)0xffffffff)", mfh) is not None
                  and "native-code: 'arm64-v8a' 'armeabi-v7a'" in bh_raw, libs_h)
            hs = mfh[mfh.rfind("E: service", 0, mfh.find("app.jarvis.urlapp.HotwordService\"")):]
            hs = hs[:hs.find("E: ", 5) if hs.find("E: ", 5) > 0 else len(hs)]  # 그 서비스 요소의 속성들만
            check("호출어: 마이크 전경 서비스(앱 안에서만)·설정 화면·재부팅/업데이트 알림 받기",
                  re.search(r"foregroundServiceType\(0x[0-9a-f]+\)=(\(type 0x11\))?0x0*80\b", hs) is not None
                  and re.search(r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0)", hs) is not None
                  and "app.jarvis.urlapp.HotwordActivity" in mfh and "app.jarvis.urlapp.HotwordService$Boot" in mfh
                  and "android.intent.action.BOOT_COMPLETED" in mfh and "android.intent.action.MY_PACKAGE_REPLACED" in mfh, hs[:600])
            perms_h = bh["permissions"]
            check("호출어: 권한 (전경 서비스·마이크 유형·다른 앱 위에 표시·알림 한 번·진동·재부팅)",
                  all(f"android.permission.{x}" in perms_h for x in ("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE",
                      "SYSTEM_ALERT_WINDOW", "POST_NOTIFICATIONS", "VIBRATE", "RECEIVE_BOOT_COMPLETED", "RECORD_AUDIO"))
                  and perms_h.count("android.permission.POST_NOTIFICATIONS") == 1, perms_h)
            hw_cfg = cfgh.get("hotword") or {}
            check("호출어: 설정(모델 주소·크기·SHA-256·문장)·채움말·알림 아이콘·바로가기 이름",
                  hw_cfg.get("phrases") == ["하이 자비스", "헤이 자비스", "안녕 자비스"]
                  and hw_cfg.get("model_sha256") == HOTWORD_MODEL["model_sha256"] and hw_cfg.get("model_url", "").startswith("https://")
                  and len([l for l in fill_h.splitlines() if l and not l.startswith("#")]) > 4000
                  and "drawable/urlapp_hotword" in resh and re.search(r"string/sc_hotword\n\s+\(\) \"?하이 자비스", resh) is not None,
                  hw_cfg)
            acts = re.findall(r"action\.([A-Z]+)\" \(Raw", sch)
            check("호출어: 바로가기 4개 (마이크·호출어·처음 화면·업데이트 — 브라우저는 빠짐)",
                  acts == ["MIC", "HOTWORD", "HOME", "UPDATE"], acts)
            with zipfile.ZipFile(recm["apk"]) as z:
                names_nh = z.namelist()
            check("--hotword 없는 앱에는 엔진·라이브러리·서비스·권한 없음", "classes2.dex" not in names_nh
                  and not any(n.startswith("lib/") for n in names_nh) and "HotwordService" not in mfm
                  and "FOREGROUND_SERVICE" not in mfm and "SYSTEM_ALERT_WINDOW" not in mfm)
            build(base + "/hw", "--no-fetch", "--no-hotword")  # 다시 빼면 (사용자가 빅스비 빠른 명령어로 바꿈, 2026-11-20)
            rech2 = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/hw"))
            mfh2 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rech2["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(rech2["apk"]) as z:
                names_h2 = z.namelist()
                cfgh2 = json.loads(z.read("assets/urlapp.json"))
            check("호출어를 다시 빼면 엔진·라이브러리·서비스·권한·설정이 빠지고 마이크는 남음",
                  "classes2.dex" not in names_h2 and not any(n.startswith("lib/") for n in names_h2)
                  and "HotwordService" not in mfh2 and "FOREGROUND_SERVICE" not in mfh2 and "SYSTEM_ALERT_WINDOW" not in mfh2
                  and "hotword" not in cfgh2 and cfgh2.get("mic") is True and "android.permission.RECORD_AUDIO" in mfh2)
            # --voice-icon: 대화 창을 바로 여는 두 번째 아이콘 (빅스비 빠른 명령어가 연다)
            check("--voice-icon 은 --mic 없이 거부", raises(lambda: build(base + "/vi0", "--no-fetch", "--voice-icon")))
            build(base + "/vi", "--no-fetch", "--name", "자비스", "--mic", "--voice-icon")
            recv = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/vi"))
            mfv = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recv["apk"]], tmp_home, "xmltree")
            resv = run([tp["aapt2"], "dump", "resources", recv["apk"]], tmp_home, "resources")
            al = mfv[mfv.rfind("E: activity-alias", 0, mfv.find("app.jarvis.urlapp.VoiceLauncher")):]
            al = al[:al.find("E: activity", 5) if al.find("E: activity", 5) > 0 else len(al)]
            va2 = mfv[mfv.rfind("E: activity", 0, mfv.find("app.jarvis.urlapp.VoiceActivity\"")):]
            va2 = va2[:va2.find("E: ", 5)]
            check("대화 창 아이콘: 앱 목록에 '자비스 대화'(MAIN/LAUNCHER) → 대화 창, 창 자체는 그대로 앱 안에서만",
                  "E: activity-alias" in mfv and "app.jarvis.urlapp.VoiceActivity" in al
                  and "android.intent.action.MAIN" in al and "android.intent.category.LAUNCHER" in al
                  and re.search(r"exported\(0x[0-9a-f]+\)=(true|\(type 0x12\)0xffffffff)", al) is not None
                  and re.search(r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0)", va2) is not None
                  and re.search(r"string/voice_icon_name\n\s+\(\) \"?자비스 대화", resv) is not None
                  and "mipmap/ic_voice" in resv and "drawable/urlapp_voice_fg" in resv, al[:700])
            build(base + "/vi", "--no-fetch", "--voice-icon-name", "자비스 음성")
            recv2 = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/vi"))
            resv2 = run([tp["aapt2"], "dump", "resources", recv2["apk"]], tmp_home, "resources")
            check("대화 창 아이콘 이름 바꾸기 (옵션은 기억)", re.search(r"string/voice_icon_name\n\s+\(\) \"?자비스 음성", resv2) is not None)
            check("--voice-icon 없는 앱에는 두 번째 아이콘 없음", "VoiceLauncher" not in mfm and "activity-alias" not in mfm)
            # --watch: 워치 앱(타일 + 음성 질문) — 같은 패키지·같은 서명, 폰은 Data Layer 로 질문을 받는다
            (tmp_home / "deps" / "maven").mkdir(parents=True, exist_ok=True)
            for f in list((home / "deps" / "maven").glob("*.aar")) + list((home / "deps" / "maven").glob("*.jar")):
                shutil.copyfile(f, tmp_home / "deps" / "maven" / f.name)  # 이미 받은 묶음 (SHA-256 은 다시 확인)
            build(base + "/watch", "--no-fetch", "--name", "자비스", "--mic", "--widget", str(wjs), "--watch", "--alarms")
            recw = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/watch"))
            mfw = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recw["apk"]], tmp_home, "xmltree")
            resw = run([tp["aapt2"], "dump", "resources", recw["apk"]], tmp_home, "resources")
            with zipfile.ZipFile(recw["apk"]) as z:
                dexw = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
                cfgw = json.loads(z.read("assets/urlapp.json"))
            pws = mfw[mfw.rfind("E: service", 0, mfw.find("app.jarvis.urlapp.PhoneWatchService")):]
            pws = pws[:pws.find("E: service", 5) if pws.find("E: service", 5) > 0 else len(pws)]
            check("워치(폰 쪽): 워치 메시지 받는 곳(/urlapp/ 만)·질문 작업·Play 서비스 버전·능력 urlapp_phone·연결 코드",
                  "com.google.android.gms.wearable.MESSAGE_RECEIVED" in pws and '"/urlapp/"' in pws and '"wear"' in pws
                  and "app.jarvis.urlapp.WatchAskJob" in mfw and "com.google.android.gms.version" in mfw
                  and '"urlapp_phone"' in resw and "integer/google_play_services_version" in resw
                  and b"Lapp/jarvis/urlapp/GmsWatchLink;" in dexw and b"Lcom/google/android/gms/common/R$string;" in dexw
                  and b"Lcom/google/android/gms/wearable/Wearable;" in dexw and cfgw.get("watch") is True, pws[:600])
            wapk = Path(recw.get("watch_apk") or "")
            check("워치 앱 APK 가 만들어지고 기록됨", wapk.is_file() and wapk.name.endswith(f"-watch-v{recw['version_code']}.apk"), recw.get("watch_apk"))
            if wapk.is_file():
                bw = badging(tp["aapt2"], wapk, tmp_home)
                bw_raw = run([tp["aapt2"], "dump", "badging", wapk], tmp_home, "badging")
                mfww = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", wapk], tmp_home, "xmltree")
                resww = run([tp["aapt2"], "dump", "resources", wapk], tmp_home, "resources")
                with zipfile.ZipFile(wapk) as z:
                    allw = b"".join(z.read(n) for n in z.namelist())
                    dexww = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
                    own_dex = z.read("classes.dex")  # 워치 앱 자체 코드 (묶음은 classes2.dex 부터)
                idw = next(k for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/watch"))
                check("워치 앱: 같은 패키지·같은 서명·Wear OS 3+(최소 30)·워치 전용·폰 필요(standalone=false)",
                      bw.get("package") == idw and cert_digest(java, tp["apksigner"], wapk, tmp_home) == recw["cert_sha256"]
                      and bw.get("min_sdk") == "30" and "android.hardware.type.watch" in bw_raw
                      and "com.google.android.wearable.standalone" in mfww, bw)
                tl = mfww[mfww.rfind("E: service", 0, mfww.find("app.jarvis.urlapp.WatchTile")):]
                tl = tl[:tl.find("E: service", 5) if tl.find("E: service", 5) > 0 else len(tl)]
                check("워치 앱: 타일(시스템만 묶음·미리보기)·폰 소식 받는 곳·대화 화면(아이콘)·능력 urlapp_watch",
                      "com.google.android.wearable.permission.BIND_TILE_PROVIDER" in tl
                      and "androidx.wear.tiles.action.BIND_TILE_PROVIDER" in tl and "androidx.wear.tiles.PREVIEW" in tl
                      and "com.google.android.gms.wearable.DATA_CHANGED" in mfww and "app.jarvis.urlapp.WatchListener" in mfww
                      and "launchable-activity: name='app.jarvis.urlapp.WatchAskActivity'" in bw_raw and '"urlapp_watch"' in resww
                      and b"Lapp/jarvis/urlapp/WatchTile;" in dexww and b"Landroidx/wear/tiles/TileService;" in dexww, tl[:600])
                host_w = urllib.parse.urlsplit(recw["url"]).hostname.encode()
                ci = mfww.find("app.jarvis.urlapp.CrashLog$Init")
                crash_entry = mfww[ci:mfww.find("E: ", ci)] if ci >= 0 else ""
                check("꺼진 이유 기록(CrashLog): 폰·워치 모두 프로세스 시작 때 거는 곳(밖에 안 내줌)·워치 코드에 포함 (1.19 의 교훈)",
                      "app.jarvis.urlapp.CrashLog$Init" in mfw and "app.jarvis.urlapp.CrashLog$Init" in mfww
                      and re.search(r"android:exported\(0x01010010\)=(false|\(type 0x12\)0x0\b)", crash_entry)
                      and b"Lapp/jarvis/urlapp/CrashLog;" in dexww and b"Lapp/jarvis/urlapp/CrashLog;" in dexw, crash_entry)
                wperms = re.findall(r'android:name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfww)
                war = mfww[mfww.rfind("E: ", 0, mfww.find("app.jarvis.urlapp.WatchAlarmReceiver")):]
                war = war[:war.find("E: activity") if war.find("E: activity") > 0 else len(war)]
                waa = mfww[mfww.rfind("E: ", 0, mfww.find("app.jarvis.urlapp.WatchAlarmActivity")):]
                check("워치 알람(--alarms): 폰 알람 때 워치도 진동 — 진동·화면 깨우기·알림·전체 화면 권한, 단추 받는 곳·알람 창(내보내지 않음), "
                      "폰은 /urlapp/alarm 보내고 /urlapp/alarm-action 받음",
                      all(f"android.permission.{x}" in wperms for x in ("VIBRATE", "WAKE_LOCK", "POST_NOTIFICATIONS", "USE_FULL_SCREEN_INTENT"))
                      and re.search(r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0\b)", war) is not None
                      and re.search(r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0\b)", waa) is not None
                      and b"Lapp/jarvis/urlapp/WatchAlarm;" in dexww and b"Lapp/jarvis/urlapp/AlarmPlan;" in dexww
                      and b"/urlapp/alarm-action" in dexww and b"/urlapp/alarm-action" in dexw and b"/urlapp/alarm" in dexw
                      and "app.jarvis.urlapp.AlarmService" in mfw, (wperms, war[:300]))
                check("워치 앱에는 사이트 주소·웹 화면 코드가 없음 (폰을 거쳐서만)", host_w not in allw
                      and b"Landroid/webkit/WebView;" not in own_dex and b"assets/urlapp.json" not in allw, "")
            gms_only = [lib["jar"] for lib in maven_libs(tmp_home, GMS_LIBS[:4])]
            all_libs = [lib["jar"] for lib in maven_libs(tmp_home, GMS_LIBS)]
            lost_before = missing_classes(tp["android_jar"], ["com/google/android/gms/wearable/Wearable"], gms_only)
            lost_after = missing_classes(tp["android_jar"], ["com/google/android/gms/wearable/Wearable"], all_libs)
            check("빠진 클래스 검사: Play 서비스만 넣으면 androidx 가 빠졌다고 잡고(1.18 의 실수), 기본 부품을 넣으면 R 만 남음",
                  "androidx/core/util/Preconditions" in lost_before and "androidx/collection/ArraySet" in lost_before
                  and all(r.split("/")[-1].startswith("R") or r.split("/")[-1].startswith("R$") for r in lost_after),
                  (lost_before[:5], lost_after[:5]))
            # 함수(메서드·필드)까지: 1.19 는 클래스는 있었지만 판이 낮아 BuildCompat.isAtLeastV 가 없어 꺼졌다
            mt = tmp_home / "member-test"
            for v, body in (("old", "public static boolean bar() { return true; }"),
                            ("new", "public static boolean bar() { return true; } public static boolean foo() { return false; }"
                                    " public int x;")):
                (mt / v / "src" / "t").mkdir(parents=True, exist_ok=True)
                (mt / v / "src" / "t" / "B.java").write_text("package t; public class B { " + body + " }", encoding="utf-8")
                run([javac, "-source", "8", "-target", "8", "-nowarn", "-Xlint:-options", "-d", mt / v / "out",
                     mt / v / "src" / "t" / "B.java"], tmp_home, "함수 검사 시험 컴파일")
            (mt / "c" / "t").mkdir(parents=True, exist_ok=True)
            (mt / "c" / "t" / "D.java").write_text("package t; public class D extends B { }", encoding="utf-8")
            (mt / "c" / "t" / "C.java").write_text(
                "package t; public class C { static boolean go() { return B.foo() || D.bar() || new D().x > 0"
                " || new D().toString() != null; } }", encoding="utf-8")
            run([javac, "-source", "8", "-target", "8", "-nowarn", "-Xlint:-options", "-cp", mt / "new" / "out",
                 "-d", mt / "c" / "out", mt / "c" / "t" / "C.java", mt / "c" / "t" / "D.java"], tmp_home, "함수 검사 시험 컴파일")
            m_old = missing_classes(tp["android_jar"], ["t/C"], [mt / "c" / "out", mt / "old" / "out"])
            m_new = missing_classes(tp["android_jar"], ["t/C"], [mt / "c" / "out", mt / "new" / "out"])
            check("빠진 함수 검사: 낮은 판의 라이브러리(함수·필드 없음)는 잡고, 위 클래스·Object 에서 물려받은 것은 통과 (1.19 의 실수)",
                  m_old == ["t/B.foo()Z", "t/D.x:I"] and not m_new, (m_old, m_new))
            check("--watch 없는 앱에는 Play 서비스·워치 연결 없음", "PhoneWatchService" not in mfm
                  and "com.google.android.gms" not in mfm)
            # --notify + --update-encrypt: 앱 알림, 암호화한 앱 안 업데이트
            check("--update-encrypt 는 --update-url 없이 거부",
                  raises(lambda: build(base + "/enc0", "--no-fetch", "--update-encrypt")))
            build(base + "/enc", "--no-fetch")
            ide = next(k for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/enc"))
            uenc = "https://raw.githubusercontent.com/o/r/app-releases/" + ide + ".json"
            build(base + "/enc", "--no-fetch", "--update-url", uenc, "--update-encrypt", "--notify")
            rece = load_registry(tmp_home)["apps"][ide]
            mfe = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rece["apk"]], tmp_home, "xmltree")
            rese = run([tp["aapt2"], "dump", "resources", rece["apk"]], tmp_home, "resources")
            with zipfile.ZipFile(rece["apk"]) as z:
                cfge = json.loads(z.read("assets/urlapp.json"))
                names_e = z.namelist()
            check("알림: 권한·재부팅 뒤 이어 하기·확인 작업·도우미·아이콘·설정", mfe.count('="android.permission.POST_NOTIFICATIONS"') == 1
                  and "android.permission.RECEIVE_BOOT_COMPLETED" in mfe and "app.jarvis.urlapp.NotifyJob" in mfe
                  and "assets/urlapp-notify.js" in names_e and "drawable/urlapp_notify" in rese and cfge.get("notify") is True)
            check("알림만 있는 앱에는 알람 부품·정확한 알람 권한이 없음", "AlarmService" not in mfe and "USE_EXACT_ALARM" not in mfe
                  and cfge.get("alarms") is False, cfge.get("alarms"))
            # --alarms: 사이트의 알람을 정각에 (시계 앱처럼 진동·끄기/5분 뒤)
            build(base + "/alarm", "--no-fetch", "--alarms", "--car-bt", "default")
            reca = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/alarm"))
            mfa = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", reca["apk"]], tmp_home, "xmltree")
            resa = run([tp["aapt2"], "dump", "resources", reca["apk"]], tmp_home, "resources")
            with zipfile.ZipFile(reca["apk"]) as z:
                cfga = json.loads(z.read("assets/urlapp.json"))
                dexa = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))

            def block(mf, name):
                i = mf.find(f'"{name}"')
                j = mf.rfind("E: ", 0, i)
                k = re.search(r"\n\s+E: (?:receiver|service|activity|provider|meta-data|activity-alias)", mf[i:])
                return mf[j:i + k.start()] if i >= 0 and k else mf[j:] if i >= 0 else ""
            svc_a, rx_a, boot_a, act_a = (block(mfa, "app.jarvis.urlapp." + n) for n in
                                          ("AlarmService", "AlarmReceiver", "AlarmReceiver$Boot", "AlarmActivity"))
            no_exp = r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0\b)"
            perms_a = re.findall(r'android:name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfa)
            check("알람: 정확한 알람(13+ USE_EXACT_ALARM, 12 SCHEDULE_EXACT_ALARM 은 maxSdk 32)·전경 서비스(systemExempted)·진동·"
                  "화면 깨우기·전체 화면·알림·재부팅 권한",
                  all(f"android.permission.{x}" in perms_a for x in ("USE_EXACT_ALARM", "SCHEDULE_EXACT_ALARM", "FOREGROUND_SERVICE",
                      "FOREGROUND_SERVICE_SYSTEM_EXEMPTED", "VIBRATE", "WAKE_LOCK", "USE_FULL_SCREEN_INTENT", "POST_NOTIFICATIONS",
                      "RECEIVE_BOOT_COMPLETED")) and perms_a.count("android.permission.POST_NOTIFICATIONS") == 1
                  and re.search(r'SCHEDULE_EXACT_ALARM"[^\n]*\n\s+A: [^\n]*maxSdkVersion\(0x[0-9a-f]+\)=(?:\(type 0x10\)0x20|32)', mfa)
                  is not None, perms_a)
            check("알람: 울리는 서비스(내보내지 않음, systemExempted|shortService)·받는 곳(내보내지 않음)·재부팅 받는 곳(시스템 방송만)·"
                  "잠금 화면 창(내보내지 않음)·15분 확인 작업·아이콘·설정",
                  re.search(no_exp, svc_a) is not None and "foregroundServiceType" in svc_a
                  and re.search(no_exp, rx_a) is not None and "intent-filter" not in rx_a
                  and all(x in boot_a for x in ("android.intent.action.BOOT_COMPLETED", "android.intent.action.TIME_SET",
                                                "android.intent.action.TIMEZONE_CHANGED", "android.intent.action.MY_PACKAGE_REPLACED"))
                  and re.search(no_exp, act_a) is not None and "app.jarvis.urlapp.NotifyJob" in mfa
                  and "drawable/urlapp_alarm" in resa and cfga.get("alarms") is True and cfga.get("notify") is False
                  and all(f"Lapp/jarvis/urlapp/{c};".encode() in dexa for c in ("AlarmService", "AlarmSync", "AlarmPlan",
                                                                              "AlarmActivity", "AlarmReceiver$Boot")),
                  [svc_a[:300], rx_a[:200], act_a[:200]])
            car_a = block(mfa, "app.jarvis.urlapp.CarSettingsActivity")
            sca = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", reca["apk"]], tmp_home, "xmltree")
            check("차량 블루투스(--car-bt default): 근처 기기 권한(12+)·옛 블루투스 권한(maxSdk 30)·설정 창(내보내지 않음)·"
                  "바로가기 '차량 블루투스'·패턴 설정, 없는 앱엔 블루투스 권한 없음",
                  "android.permission.BLUETOOTH_CONNECT" in perms_a and "android.permission.BLUETOOTH" in perms_a
                  and re.search(r'permission\.BLUETOOTH"[^\n]*\n\s+A: [^\n]*maxSdkVersion\(0x[0-9a-f]+\)=(?:\(type 0x10\)0x1e|30)', mfa)
                  is not None and re.search(no_exp, car_a) is not None
                  and "app.jarvis.urlapp.CarSettingsActivity" in sca and '"car"' in sca
                  and cfga.get("car_bt") == CAR_BT_DEFAULT and b"Lapp/jarvis/urlapp/CarBt;" in dexa
                  and "BLUETOOTH_CONNECT" not in mfe and cfge.get("car_bt") == "", (car_a[:300], cfga.get("car_bt")))
            # --bt-mic: 블루투스 이어폰 통화 마이크 (--mic 필요). 차량 블루투스만 있는 앱(/alarm)과 섞이지 않게
            build(base + "/btmic", "--no-fetch", "--mic", "--bt-mic")
            recb = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/btmic"))
            mfb = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recb["apk"]], tmp_home, "xmltree")
            resb = run([tp["aapt2"], "dump", "resources", recb["apk"]], tmp_home, "resources")
            scb = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", recb["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(recb["apk"]) as z:
                cfgb = json.loads(z.read("assets/urlapp.json"))
                dexb = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
                speechb = z.read("assets/urlapp-speech.js").decode("utf-8")
            perms_b = re.findall(r'android:name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfb)
            check("이어폰 통화 마이크(--bt-mic): 소리 설정 권한·옛 블루투스 권한(maxSdk 30)만(근처 기기 권한은 묻지 않음)·설정 창·"
                  "바로가기 '이어폰 마이크'·설정·BtMic·urlappBluetoothMic, 차만 있는 앱엔 소리 설정 권한 없음·이름 '차량 블루투스'",
                  "android.permission.MODIFY_AUDIO_SETTINGS" in perms_b and "android.permission.BLUETOOTH" in perms_b
                  and "android.permission.BLUETOOTH_CONNECT" not in perms_b and "android.permission.RECORD_AUDIO" in perms_b
                  and perms_b.count("android.permission.BLUETOOTH") == 1
                  and re.search(no_exp, block(mfb, "app.jarvis.urlapp.CarSettingsActivity")) is not None
                  and '"car"' in scb and re.search(r"string/sc_car\n\s+\(\) \"?이어폰 마이크", resb) is not None
                  and cfgb.get("bt_mic") is True and cfgb.get("car_bt") == "" and b"Lapp/jarvis/urlapp/BtMic;" in dexb
                  and "urlappBluetoothMic" in speechb
                  and "android.permission.MODIFY_AUDIO_SETTINGS" not in perms_a and cfga.get("bt_mic") is False
                  and perms_a.count("android.permission.BLUETOOTH") == 1
                  and re.search(r"string/sc_car\n\s+\(\) \"?차량 블루투스", resa) is not None,
                  (perms_b, cfgb.get("bt_mic"), re.findall(r"string/sc_car\n[^\n]*", resb)))
            check("--bt-mic 는 --mic 없이 거부", raises(lambda: build(base + "/btmic2", "--no-fetch", "--bt-mic")))
            # --call-mode: 이어폰 통화 모드 (--bt-mic 필요) — 마이크 전경 서비스·CPU 깨우기·켜고 끄는 창·바로가기 '이어폰 통화'
            build(base + "/callmode", "--no-fetch", "--mic", "--bt-mic", "--call-mode")
            recc = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/callmode"))
            mfc = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recc["apk"]], tmp_home, "xmltree")
            resc = run([tp["aapt2"], "dump", "resources", recc["apk"]], tmp_home, "resources")
            scc = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", recc["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(recc["apk"]) as z:
                cfgc = json.loads(z.read("assets/urlapp.json"))
                dexc = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
                speechc = z.read("assets/urlapp-speech.js").decode("utf-8")
            perms_c = re.findall(r'android:name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfc)
            svc_c, act_c = block(mfc, "app.jarvis.urlapp.CallService"), block(mfc, "app.jarvis.urlapp.CallActivity")
            check("이어폰 통화 모드(--call-mode): 마이크 전경 서비스(내보내지 않음)·켜고 끄는 창(내보내지 않음)·권한(전경 서비스·마이크 유형·"
                  "CPU 깨우기·알림 한 번·소리 설정·마이크)·바로가기 '이어폰 통화'(4개 이하)·알림 아이콘·설정·urlappCallMode",
                  re.search(r"foregroundServiceType\(0x[0-9a-f]+\)=(\(type 0x11\))?0x0*80\b", svc_c) is not None
                  and re.search(no_exp, svc_c) is not None and re.search(no_exp, act_c) is not None
                  and all(f"android.permission.{x}" in perms_c for x in ("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_MICROPHONE",
                      "WAKE_LOCK", "POST_NOTIFICATIONS", "MODIFY_AUDIO_SETTINGS", "RECORD_AUDIO"))
                  and perms_c.count("android.permission.POST_NOTIFICATIONS") == 1 and perms_c.count("android.permission.FOREGROUND_SERVICE") == 1
                  and '"call"' in scc and "app.jarvis.urlapp.CallActivity" in scc and scc.count("E: shortcut (") <= 4
                  and re.search(r"string/sc_call\n\s+\(\) \"?이어폰 통화", resc) is not None and "drawable/urlapp_call" in resc
                  and cfgc.get("call_mode") is True and cfgc.get("bt_mic") is True
                  and all(f"Lapp/jarvis/urlapp/{c};".encode() in dexc for c in ("CallService", "CallAudio", "CallAsker", "CallActivity", "TtsVolume",
                                                                                   "CallAudio$Barge", "CallService$EdgeRun", "LivePreview",
                                                                                   "LivePreview$Pipe"))
                  and b"Landroid/speech/RecognitionSupportCallback;" in dexc
                  and b"Landroid/media/session/MediaSession;" in dexc and b"Landroid/media/audiofx/AcousticEchoCanceler;" in dexc
                  and b"Landroid/media/MediaPlayer;" in dexc and b"Landroid/media/MediaDataSource;" in dexc
                  and b"Landroid/media/audiofx/NoiseSuppressor;" in dexc and b"Landroid/media/audiofx/AutomaticGainControl;" in dexc
                  and b"Lapp/jarvis/urlapp/CallAudio$DropMeter;" in dexc and b"noise_fx" in dexc and b"btDropsTotal" in dexc
                  and b"routedMic" in dexc and b"wakeLock" in dexc and "btDrops" in speechc and "routedMic" in speechc
                  and b"Lapp/jarvis/urlapp/CallAudio$ListenMerge;" in dexc and b"Lapp/jarvis/urlapp/CallAudio$RmsPause;" in dexc
                  and b"Lapp/jarvis/urlapp/DocStart;" in dexc and b"DOCUMENT_START_SCRIPT:1" in dexc
                  and b"addDocumentStartJavaScript" in dexc and "urlappSpeechInfo" in speechc
                  and b"v148_reset" in dexc and b"preview_np" in dexc and b"previewErrs" in dexc and b"blocked:" in dexc and "previewErrs" in speechc
                  and b"/api/stt/partial" in dexc and "partialOn" in speechc and "partialSrc" in speechc and "sttGarbled" in speechc
                  and b"sttGarbled" in dexc and b"phone_primary" in dexc and b"phone_text" in dexc and "finalReason" in speechc
                  and b"end_silence_ms" in dexc and b"countdownSec" in dexc and b"mergedSegments" in dexc and b"callSendNow" in dexc
                  and b"Lapp/jarvis/urlapp/LivePreview$Chan;" in dexc and "urlappCallSendNow" in speechc and "countdownSec" in speechc
                  and b"Lapp/jarvis/urlapp/CallAudio$Merge;" in dexc and b"mergedLengths" in dexc and "mergedLengths" in speechc
                  and "urlappCallMode" in speechc and "urlappStopSpeak" in speechc,
                  (svc_c[:300], perms_c, cfgc.get("call_mode"), scc[:400]))
            check("통화 모드가 없는 앱(--bt-mic 만)엔 통화 서비스·마이크 전경 권한·바로가기 없음",
                  "app.jarvis.urlapp.CallService" not in mfb and "FOREGROUND_SERVICE_MICROPHONE" not in mfb and '"call"' not in scb
                  and cfgb.get("call_mode") is False and "drawable/urlapp_call" not in resb, cfgb.get("call_mode"))
            check("--call-mode 는 --bt-mic 없이 거부", raises(lambda: build(base + "/callmode2", "--no-fetch", "--mic", "--call-mode")))
            # --location (1.49): 앱을 쓰는 동안의 위치 한 번 — 통화 모드와 같이면 통화 서비스 종류에 location 이 더해진다
            build(base + "/callloc", "--no-fetch", "--mic", "--bt-mic", "--call-mode", "--location")
            recl = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/callloc"))
            mfl = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recl["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(recl["apk"]) as z:
                cfgl = json.loads(z.read("assets/urlapp.json"))
                dexl = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
                locl = z.read("assets/urlapp-location.js").decode("utf-8") if "assets/urlapp-location.js" in z.namelist() else ""
            perms_l = re.findall(r'android:name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfl)
            svc_l = block(mfl, "app.jarvis.urlapp.CallService")
            check("현재 위치(--location): 앱을 쓰는 동안 위치 권한 2개(뒤에서 재는 권한 없음)·통화 서비스 종류 마이크+위치·"
                  "urlapp-location.js(urlappGetLocation)·LocationOnce·통화 질문 geo",
                  all(f"android.permission.{x}" in perms_l for x in ("ACCESS_COARSE_LOCATION", "ACCESS_FINE_LOCATION",
                                                                      "FOREGROUND_SERVICE_LOCATION", "FOREGROUND_SERVICE_MICROPHONE"))
                  and "android.permission.ACCESS_BACKGROUND_LOCATION" not in perms_l
                  and perms_l.count("android.permission.ACCESS_FINE_LOCATION") == 1
                  and re.search(r"foregroundServiceType\(0x[0-9a-f]+\)=(\(type 0x11\))?0x0*88\b", svc_l) is not None
                  and cfgl.get("location") is True and "urlappGetLocation" in locl and "__URLAPP_TOKEN__" in locl
                  and b"Lapp/jarvis/urlapp/LocationOnce;" in dexl and b"UrlAppLocation" in dexl and b"__urlappLocationDone" in dexl
                  and b"setGeolocationEnabled" in dexl and b"onGeolocationPermissionsShowPrompt" in dexl
                  and b"\x03geo\x00" in dexl,
                  (perms_l, svc_l[:300], cfgl.get("location")))
            check("위치가 없는 앱엔 위치 권한·위치 도우미 없음 (통화 서비스는 마이크만)",
                  not any("LOCATION" in x for x in perms_c) and cfgc.get("location") is False
                  and "assets/urlapp-location.js" not in zipfile.ZipFile(recc["apk"]).namelist(), perms_c)
            # --feed-widget (1.50 '자비스 버스'): 앱이 직접 읽는 JSON 위젯 — ⟳·정류장 단추.
            # 1.51: 크기별 위젯 4종(기본 4×3·4×2·2×2·4×1, --feed-sizes), 위젯을 누르면 다음 정류장(앱을 열지 않음)
            build(base + "/feed", "--no-fetch", "--widget", str(wjs), "--feed-widget", "자비스 버스=/urlapp-bus.json")
            recf = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/feed"))
            mff = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recf["apk"]], tmp_home, "xmltree")
            resf = run([tp["aapt2"], "dump", "resources", recf["apk"]], tmp_home, "dump resources")
            with zipfile.ZipFile(recf["apk"]) as z:
                cfgf = json.loads(z.read("assets/urlapp.json"))
                dexf = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
            idhexf = dict((n, h) for h, n in re.findall(r"resource (0x[0-9a-f]+) id/(w_[a-z0-9_]+)", resf))

            def rx_of(cls):  # receiver 부터 다음 구성 요소 앞까지 (block 은 안쪽 meta-data 에서 끊으므로 provider 정보까지 보려고 따로)
                _i = mff.find(f'"app.jarvis.urlapp.{cls}"')
                _k = re.search(r"\n\s+E: (?:receiver|service|activity|provider|activity-alias)\b", mff[_i:]) if _i >= 0 else None
                return "" if _i < 0 else mff[mff.rfind("E: ", 0, _i):_i + (_k.start() if _k else len(mff))]
            missf, badrx = {}, []
            for sfx, n_rows, (cw_, ch_) in (("", 8, (4, 3)), ("2", 4, (4, 2)), ("3", 3, (2, 2)), ("4", 1, (4, 1))):
                lay = run([tp["aapt2"], "dump", "xmltree", "--file", f"res/layout/urlapp_widget_feed{sfx}.xml", recf["apk"]],
                          tmp_home, "xmltree")
                info = run([tp["aapt2"], "dump", "xmltree", "--file", f"res/xml/urlapp_widget_feed{sfx}_info.xml", recf["apk"]],
                           tmp_home, "xmltree")
                miss = [n for n in ["w_root", "w_bg", "w_title", "w_note", "w_refresh", "w_station"]
                        + [f"w_{k}{i}" for k in ("row", "label", "value") for i in range(1, n_rows + 1)]
                        if n not in idhexf or f"=@{idhexf[n]}" not in lay]
                if f"w_row{n_rows + 1}" in idhexf and f"=@{idhexf[f'w_row{n_rows + 1}']}" in lay:
                    miss.append(f"w_row{n_rows + 1} 더 있음")
                if not re.search(rf"integer/urlapp_widget_feed{sfx}_rows\n\s+\(\) {n_rows}\b", resf):
                    miss.append("rows")
                if (ch_ == 1) != bool(re.search(rf"integer/urlapp_widget_feed{sfx}_oneline\n\s+\(\) 1", resf)):
                    miss.append("oneline")
                if not (re.search(rf"targetCellWidth\(0x[0-9a-f]+\)=(?:\(type 0x1[01]\))?(?:0x0*)?{cw_}\b", info)
                        and re.search(rf"targetCellHeight\(0x[0-9a-f]+\)=(?:\(type 0x1[01]\))?(?:0x0*)?{ch_}\b", info)):
                    miss.append(f"크기 {cw_}x{ch_}")
                if miss:
                    missf[sfx or "1"] = miss
                rx = rx_of("WidgetProviderFeed" + sfx)
                if not ("android.appwidget.provider" in rx and f"urlapp_widget_feed{sfx}_info" in resf
                        and re.search(r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0\b)", rx)):
                    badrx.append(sfx or "1")
            perms_f = re.findall(r'android:name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mff)
            check("버스 위젯(--feed-widget): 크기별 4종(4×3 8줄·4×2 4줄·2×2 3줄·4×1 한 줄) receiver(내보내지 않음)·모양(⟳·정류장 단추·"
                  "그 크기의 줄 id 모두)·이름·설정 feed_widget·FeedWidget/WidgetProviderFeed2~4·새 권한 없음",
                  not missf and not badrx and "WidgetProviderFeed5" not in mff
                  and re.search(r"string/widget_feed_name\n\s+\(\) \"?자비스 버스", resf) is not None
                  and cfgf.get("feed_widget") == {"label": "자비스 버스", "path": "/urlapp-bus.json", "rows": 8, "refresh_min": 1}
                  and b"Lapp/jarvis/urlapp/WidgetProviderFeed;" in dexf and b"Lapp/jarvis/urlapp/FeedWidget;" in dexf
                  and all(f"Lapp/jarvis/urlapp/WidgetProviderFeed{i};".encode() in dexf for i in (2, 3, 4))
                  and b"app.jarvis.urlapp.action.FEED_REFRESH" in dexf and b"app.jarvis.urlapp.action.FEED_STATION" in dexf
                  and b"station=" in dexf and b"failed_sel" in dexf and "app.jarvis.urlapp.WidgetProvider" in mff
                  and not any(x in perms_f for x in ("android.permission.ACCESS_FINE_LOCATION", "android.permission.SYSTEM_ALERT_WINDOW",
                                                     "android.permission.BIND_ACCESSIBILITY_SERVICE")),
                  (missf, badrx, cfgf.get("feed_widget")))
            build(base + "/feed", "--no-fetch", "--feed-sizes", "3x2")
            recf2 = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/feed"))
            mff2 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recf2["apk"]], tmp_home, "xmltree")
            resf2 = run([tp["aapt2"], "dump", "resources", recf2["apk"]], tmp_home, "dump resources")
            check("--feed-sizes 3x2: 버스 위젯 한 종류(3×2, 4줄)만 — 다른 크기 receiver·모양 없음 (옵션 기억)",
                  "app.jarvis.urlapp.WidgetProviderFeed" in mff2 and "WidgetProviderFeed2" not in mff2
                  and "layout/urlapp_widget_feed2" not in resf2
                  and re.search(r"integer/urlapp_widget_feed_rows\n\s+\(\) 4\b", resf2) is not None,
                  (re.findall(r"WidgetProviderFeed\d?", mff2)))
            check("버스 위젯이 없는 앱엔 그 위젯 없음 (통화·위치 앱)", "WidgetProviderFeed" not in mfl and "feed_widget" not in cfgl, "")
            check("--feed-widget: --widget 없이·모양이 틀리면 거부, none 이면 끔",
                  raises(lambda: build(base + "/feed2", "--no-fetch", "--feed-widget", "버스=/urlapp-bus.json"))
                  and all(raises(lambda v=v: parse_feed_widget(v)) for v in
                          ("버스", "버스=//evil.example/x", "버스=https://evil.example/x", "=/x", "버스=/a b", '버"스=/x'))
                  and parse_feed_widget("none") is None and parse_feed_widget("") is None
                  and parse_feed_widget(" 자비스 버스 = /urlapp-bus.json?x=1 ") == ("자비스 버스", "/urlapp-bus.json?x=1"))
            # --coach (자비스 코치, 2026-12-22): 접근성 서비스 하나 + 얼굴 버블(접근성 오버레이) + 시키기·설정 창. 주 앱에는 없어야 한다
            build(base + "/coach", "--no-fetch", "--coach")
            recc = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/coach"))
            mfco = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recc["apk"]], tmp_home, "xmltree")
            resco = run([tp["aapt2"], "dump", "resources", recc["apk"]], tmp_home, "dump resources")
            accx = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/urlapp_coach_service.xml", recc["apk"]], tmp_home, "xmltree")
            scco = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", recc["apk"]], tmp_home, "xmltree")
            strco = run([tp["aapt2"], "dump", "strings", recc["apk"]], tmp_home, "dump strings")
            with zipfile.ZipFile(recc["apk"]) as z:
                cfgco = json.loads(z.read("assets/urlapp.json"))
                dexco = b"".join(z.read(n) for n in z.namelist() if re.fullmatch(r"classes\d*\.dex", n))
            _i = mfco.find('"app.jarvis.urlapp.CoachService"')
            _k = re.search(r"\n\s+E: (?:receiver|service|activity|provider|activity-alias)\b", mfco[_i:]) if _i >= 0 else None
            svc_co = "" if _i < 0 else mfco[mfco.rfind("E: ", 0, _i):_i + (_k.start() if _k else len(mfco))]
            perms_co = re.findall(r'E: uses-permission[^\n]*\n\s+A: [^\n]*name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfco)
            no_exp_co = r"exported\(0x[0-9a-f]+\)=(false|\(type 0x12\)0x0\b)"
            check("코치(--coach): 접근성 서비스(시스템만 연결 — BIND_ACCESSIBILITY_SERVICE·action·설정 xml)·앱 아이콘 = 코치 화면"
                  "(사이트 화면엔 LAUNCHER 없음 — 아이콘 하나)·시키기 창(내보내지 않음)·"
                  "LAUNCHER queries·바로가기 '코치 설정'·설정 coach·Coach 클래스·urlappMobileControl",
                  'permission(0x01010006)="android.permission.BIND_ACCESSIBILITY_SERVICE"' in svc_co
                  and "android.intent.category.LAUNCHER" in block(mfco, "app.jarvis.urlapp.CoachSettingsActivity")
                  and "android.intent.category.LAUNCHER" not in block(mfco, SHELL_CLASS)
                  and "android.intent.category.LAUNCHER" in block(mff, SHELL_CLASS)
                  and "android.accessibilityservice.AccessibilityService" in svc_co and "urlapp_coach_service" in resco
                  and re.search(no_exp_co, block(mfco, "app.jarvis.urlapp.CoachAskActivity")) is not None
                  and re.search(no_exp_co, block(mfco, "app.jarvis.urlapp.CoachJarvisActivity")) is not None
                  and ".jarvis\"" in block(mfco, "app.jarvis.urlapp.CoachJarvisActivity")
                  and re.search(no_exp_co, block(mfco, "app.jarvis.urlapp.PhotoCleanActivity")) is not None
                  and re.search(r"E: queries[\s\S]*android.intent.category.LAUNCHER", mfco) is not None
                  and "app.jarvis.urlapp.CoachSettingsActivity" in scco and '"coach"' in scco
                  and cfgco.get("coach", {}).get("interval_sec") == 12
                  and all(f"Lapp/jarvis/urlapp/{c};".encode() in dexco for c in ("CoachService", "CoachPolicy", "CoachApi",
                                                                                   "CoachAskActivity", "CoachSettingsActivity",
                                                                                   "PhotoCleanActivity", "CoachLog", "CoachMemo", "CoachIdea", "CoachCancel",
                                                                                   "CoachEye", "CoachCam", "CoachPrivate", "CoachTurn", "CoachHand", "CoachBox", "CoachFind", "CoachRead",
                                                                                   "CoachJarvis", "CoachJarvisWeb", "CoachJarvisActivity", "CoachJarvisGo",
                                                                                   "CoachFloat", "CoachFloatActivity", "CoachEar", "CoachHush", "CoachLink", "LivePreview"))
                  and re.search(no_exp_co, block(mfco, "app.jarvis.urlapp.CoachFloatActivity")) is not None
                  and ".float\"" in block(mfco, "app.jarvis.urlapp.CoachFloatActivity")
                  and b"jarvis_bubble_float" in dexco and b"coachFloat" in dexco
                  and b"urlappMobileControl" in dexco and b"/api/mobile_coach/plan" in dexco and b"/api/mobile_coach/analyze" in dexco
                  and b"long_click" in dexco and b"learn_recipes" in dexco and b"need_actions" in dexco and "넘어가지 않아".encode() in dexco and b"coach_log.txt" in dexco and "훑기 한도".encode() in dexco and b"faceAside" in dexco and "손가락 길게 1.2초".encode() in dexco and b"folder_learned" in dexco and b"folder_cache" in dexco and b"kakao_alert" in dexco and "막힘 카드에서".encode() in dexco and b"nmap://search" in dexco and b"tap_apps" in dexco and b"/api/agent/answer" in dexco and "찰스님이 한 말 그대로".encode() in dexco and "어느 지점으로 예약할까요?".encode() in dexco and "파일 메뉴가 목록을 덮어".encode() in dexco and "폰이 직접 — ".encode() in dexco and "화면을 덮은 창 닫기".encode() in dexco and "취소하고 다시 고름".encode() in dexco and "이름이 비슷한 곳이 ".encode() in dexco and "이 파일들을 지울까요?".encode() in dexco and "왜 막혔는지 화면을 보고 생각하는 중".encode() in dexco and b"Lapp/jarvis/urlapp/CoachTalk;" in dexco and "고쳐 말하기".encode() in dexco and "하던 일에 더하는 말".encode() in dexco and "앞에 찾던 말이 남아 있음".encode() in dexco and "예약 창이 뜨는 중".encode() in dexco and "고르는 중: ".encode() in dexco and "열려 있는 예약 창에서 이어서".encode() in dexco and "고른 시간으로 다음 창이 뜨기를 기다림".encode() in dexco and "시간 단추가 켜지기를 기다림".encode() in dexco and "마지막 예약 단추 찾아 내려 보기".encode() in dexco and "고른 날의 시간표로 바뀌기를 기다림".encode() in dexco and "고를 수 있는 것이 하나".encode() in dexco and "덮은 메뉴 닫음".encode() in dexco and "누른 가게가 열리기를 기다림".encode() in dexco and "파일만 골랐어요. 다른 종류의".encode() in dexco and all(x.encode() in dexco for x in ("신청서 아래쪽 확인", "몇 시로 할까요?", "이 가게를 기억했어요", "전에 한 대로 바로 했어요", "지난번처럼 해 드릴까요?", "하던 일이 끝나면 바로 열어", "이미 그렇게 되어 있", "지울 만한 파일이 보여요", "카톡을 열고 닫으신 것으로", "검색 주소로 바로 — ", "가게 줄이 가려져 있어 화면 가운데로 옮김",
                                                                 # 1.36 예약 취소를 끝까지 · 안 먹는 단추 · PC 가 답을 못 함 · 웹 앱에서 보여 주기
                                                                 "취소됐는지 목록에서 확인", "상세 화면에서 [취소]를 찾아 아래로", " 예약 취소 확인",
                                                                 "이(가) 어떤 방법으로도 안 눌림", "이 일로 지금까지 한 것(순서대로): ", "모델이 답을 못 함", "인터넷 페이지")) and "지우기 전 확인".encode() in dexco and b"bottomSheetHeightType=FULL_LIST" in dexco,
                  (svc_co[:300], cfgco.get("coach")))
            check("코치: 화면 글자 읽기·손짓·창/내용 바뀜만, 권한은 인터넷·마이크(🎙 시키기 막대, 1.6)·사진 보기(사진 정리, 1.7 — "
                  "옛 저장소 권한은 안드로이드 12까지만)뿐 (다른 앱 위 표시·모든 앱 보기·모든 파일·쓰기·위치·SMS 없음)·음성 인식 서비스 queries",
                  re.search(r"canRetrieveWindowContent\(0x[0-9a-f]+\)=(true|\(type 0x12\)0xffffffff)", accx) is not None
                  and re.search(r"canPerformGestures\(0x[0-9a-f]+\)=(true|\(type 0x12\)0xffffffff)", accx) is not None
                  and re.search(r"canTakeScreenshot\(0x[0-9a-f]+\)=(true|\(type 0x12\)0xffffffff)", accx) is not None
                  and re.search(r"accessibilityEventTypes\(0x[0-9a-f]+\)=0x0*820\b", accx) is not None
                  and re.search(r"notificationTimeout\(0x[0-9a-f]+\)=(?:0\b|\(type 0x10\)0x0\b)", accx) is not None
                  and set(perms_co) <= {"android.permission.INTERNET", "android.permission.ACCESS_NETWORK_STATE",
                                        "android.permission.RECORD_AUDIO", "android.permission.READ_MEDIA_IMAGES",
                                        "android.permission.READ_MEDIA_VISUAL_USER_SELECTED",
                                        "android.permission.READ_EXTERNAL_STORAGE"}
                  and "android.permission.READ_MEDIA_IMAGES" in perms_co
                  and re.search(r'READ_EXTERNAL_STORAGE"[^\n]*\n\s+A: [^\n]*maxSdkVersion\(0x[0-9a-f]+\)=(?:\(type 0x10\)0x20|32)', mfco) is not None
                  and "android.permission.RECORD_AUDIO" in perms_co
                  and re.search(r"E: queries[\s\S]*android.speech.RecognitionService", mfco) is not None,
                  (perms_co, accx[-400:]))
            # 1.58 떠 있는 답 창의 위치 물음(fc02): 정확·대략 위치만 늘고 백그라운드 위치·상시 추적은 없다. 업데이트는 꾹 눌러 한 번에
            build(base + "/coachloc", "--no-fetch", "--coach", "--location",
                  "--update-url", "https://raw.githubusercontent.com/o/r/app-releases/c.json")
            reccl = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/coachloc"))
            mfcl = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", reccl["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(reccl["apk"]) as z:
                namescl = set(z.namelist())
                cfgcl = json.loads(z.read("assets/urlapp.json"))
            perms_cl = re.findall(r'E: uses-permission[^\n]*\n\s+A: [^\n]*name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfcl)
            check("코치 + 위치 + 업데이트: 늘어난 권한은 정확·대략 위치와 업데이트 두 가지뿐 (백그라운드 위치·위치 서비스 없음), 위치 함수 파일",
                  set(perms_cl) - set(perms_co) == {"android.permission.ACCESS_FINE_LOCATION", "android.permission.ACCESS_COARSE_LOCATION",
                                                    "android.permission.REQUEST_INSTALL_PACKAGES",
                                                    "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION"}
                  and "FOREGROUND_SERVICE_LOCATION" not in mfcl and "assets/urlapp-location.js" in namescl
                  and cfgcl.get("location") is True and re.search(no_exp_co, block(mfcl, "app.jarvis.urlapp.UpdateActivity")) is not None,
                  sorted(set(perms_cl) ^ set(perms_co)))
            # --hand (손동작 포인터): 켠 앱에만 카메라 권한·허락 창이 있고, 켜지 않은 코치는 그대로
            build(base + "/coachhand", "--no-fetch", "--coach", "--hand")
            recch = next(v for v in load_registry(tmp_home)["apps"].values() if v["url"].endswith("/coachhand"))
            mfch = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recch["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(recch["apk"]) as z:
                cfgch = json.loads(z.read("assets/urlapp.json"))
            perms_ch = re.findall(r'E: uses-permission[^\n]*\n\s+A: [^\n]*name\(0x01010003\)="(android\.permission\.[A-Z_]+)"', mfch)
            check("코치 + 손동작: 늘어난 권한은 카메라 하나뿐(카메라 서비스 없음)·허락 창·카메라 없는 기기도 됨. 켜지 않은 코치엔 카메라 없음",
                  set(perms_ch) - set(perms_co) == {"android.permission.CAMERA"} and set(perms_co) <= set(perms_ch)
                  and "FOREGROUND_SERVICE_CAMERA" not in mfch and 'android.hardware.camera"' in mfch
                  and re.search(no_exp_co, block(mfch, "app.jarvis.urlapp.CoachCamActivity")) is not None
                  and cfgch["coach"].get("hand") is True
                  and "android.permission.CAMERA" not in mfco and "CoachCamActivity" not in mfco and "hand" not in cfgco["coach"]
                  and "android.permission.CAMERA" not in mfcl,
                  sorted(set(perms_ch) ^ set(perms_co)))
            check("코치: 접근성 설명에 막는 앱·비밀번호·승인 안내 (설정 화면에서 찰스님이 읽는 글)",
                  all(w in strco for w in ("은행", "비밀번호", "카카오톡", "승인")), "")
            check("코치가 없는 앱(자비스 버스·통화·위치 앱)엔 접근성 서비스·코치 없음",
                  all("CoachService" not in m and "BIND_ACCESSIBILITY_SERVICE" not in m for m in (mff, mfl))
                  and "coach" not in cfgf and "coach" not in cfgl, "")
            keyfile = tmp_home / "update-keys" / (ide + ".key")
            check("암호화 업데이트: 열쇠 파일(나만 읽기)과 앱 안 열쇠가 같음", keyfile.is_file()
                  and (os.name == "nt" or (keyfile.stat().st_mode & 0o077) == 0)
                  and cfge.get("update_key") == keyfile.read_text().strip()
                  and len(base64.b64decode(cfge["update_key"])) == 32)
            rel_e = tmp_home / "rel_e"
            cmd_publish(argparse.Namespace(target=ide, out_dir=str(rel_e), notes="고침"))
            info_e = json.loads((rel_e / (ide + ".json")).read_text(encoding="utf-8"))
            sealed = rel_e / f"{ide}-v{rece['version_code']}.bin"
            opened = tmp_home / "opened.apk"
            seal_file(tmp_home, ide, sealed, opened, mode="open")
            check("암호화 업데이트: .bin 만 올리고(APK 없음) 풀면 원래 APK, 정보 파일에 방식·APK 검사값",
                  sealed.is_file() and not list(rel_e.glob("*.apk")) and info_e.get("encrypted") == "aes-256-gcm"
                  and info_e["apk"].endswith(".bin") and info_e["sha256"] == file_hashes(sealed)[1]
                  and info_e.get("apk_sha256") == file_hashes(Path(rece["apk"]))[1]
                  and opened.read_bytes() == Path(rece["apk"]).read_bytes()
                  and b"PK\x03\x04" not in sealed.read_bytes()[:64], info_e)
            # --live: 캐시 없이 늘 새로 받기 (기억되고, --no-live 로 끈다)
            build(base + "/live", "--no-fetch", "--live")
            build(base + "/live", "--no-fetch")
            idl = next(k for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/live"))
            cfgl = json.loads(zipfile.ZipFile(load_registry(tmp_home)["apps"][idl]["apk"]).read("assets/urlapp.json"))
            build(base + "/live", "--no-fetch", "--no-live")
            cfgl0 = json.loads(zipfile.ZipFile(load_registry(tmp_home)["apps"][idl]["apk"]).read("assets/urlapp.json"))
            check("--live 는 기억되고 --no-live 로 끔 (기본 앱은 꺼짐)", cfgl.get("live") is True and cfgl0.get("live") is False
                  and json.loads(zipfile.ZipFile(rec5["apk"]).read("assets/urlapp.json")).get("live") is False, (cfgl, cfgl0))
            # 앱 안 업데이트 (--update-url, publish)
            check("업데이트 주소가 https://…/x.json 이 아니면 거부",
                  raises(lambda: build(base + "/upd", "--no-fetch", "--update-url", "http://example.com/a.json")))
            check("--update-url 없이 만든 앱은 publish 거부", raises(lambda: cmd_publish(
                argparse.Namespace(target=base + "/app/", out_dir=str(tmp_home / "rel0"), notes=""))))
            build(base + "/upd", "--no-fetch")
            idu = next(k for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/upd"))
            uurl = "https://raw.githubusercontent.com/o/r/app-releases/" + idu + ".json"
            build(base + "/upd", "--no-fetch", "--update-url", uurl)
            recu = load_registry(tmp_home)["apps"][idu]
            mfu = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", recu["apk"]], tmp_home, "xmltree")
            with zipfile.ZipFile(recu["apk"]) as z:
                cfgu = json.loads(z.read("assets/urlapp.json"))
                scu = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", recu["apk"]], tmp_home, "xmltree")
            check("업데이트: 설치 요청 권한·결과 receiver·꾹 눌러 '업데이트' 바로가기(받기·설치까지 하는 창, 내보내지 않음)·주소",
                  "REQUEST_INSTALL_PACKAGES" in mfu and "UPDATE_PACKAGES_WITHOUT_USER_ACTION" in mfu
                  and "app.jarvis.urlapp.UpdateActivity" in scu
                  and re.search(no_exp_co, block(mfu, "app.jarvis.urlapp.UpdateActivity")) is not None
                  and "app.jarvis.urlapp.UpdateReceiver" in mfu and "action.UPDATE" in scu and cfgu.get("update_url") == uurl,
                  cfgu.get("update_url"))
            mf0 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", str(apk)], tmp_home, "xmltree")
            check("업데이트 주소가 없는 앱에는 설치 권한 없음", "REQUEST_INSTALL_PACKAGES" not in mf0 and "UpdateReceiver" not in mf0
                  and "UPDATE_PACKAGES_WITHOUT_USER_ACTION" not in mf0 and "UpdateActivity" not in mf0)
            rel = tmp_home / "rel"
            (rel).mkdir()
            (rel / (idu + "-v1.apk")).write_bytes(b"old")
            cmd_publish(argparse.Namespace(target=base + "/upd", out_dir=str(rel), notes="새 기능"))
            info = json.loads((rel / (idu + ".json")).read_text(encoding="utf-8"))
            pub = rel / (idu + "-v" + str(recu["version_code"]) + ".apk")
            check("publish: 같은 폴더 주소·크기·SHA-256·바뀐 점, 옛 APK 정리", pub.is_file()
                  and info["apk"] == uurl.rsplit("/", 1)[0] + "/" + pub.name and info["sha256"] == file_hashes(pub)[1]
                  and info["size"] == pub.stat().st_size and info["version_code"] == recu["version_code"]
                  and info["notes"] == "새 기능" and info["package"] == idu and not (rel / (idu + "-v1.apk")).exists(), info)
            w9 = site / "w9.js"
            w9.write_text("// urlapp:rows 9\nasync function () { return null; }", encoding="utf-8")
            check("위젯 줄 수가 1~8 밖이면 거부", raises(lambda: build(base + "/widget9", "--no-fetch", "--widget", str(w9))))
            build(base + "/widget", "--no-fetch", "--widget", "none")
            rec6 = load_registry(tmp_home)["apps"][id5]
            mf6 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec6["apk"]], tmp_home, "xmltree")
            check("빌드 6: --widget none 이면 위젯이 빠짐", "WidgetProvider" not in mf6 and
                  "assets/urlapp-widget.js" not in zipfile.ZipFile(rec6["apk"]).namelist())
            pjs = site / "p.js"
            pjs.write_text("async function () { return {title: '__PARAM_T__', rows: []}; }", encoding="utf-8")
            check("위젯 값 자리를 안 채우면 거부", raises(lambda: build(base + "/param", "--no-fetch", "--widget", str(pjs))))
            build(base + "/param", "--no-fetch", "--widget", str(pjs), "--widget-param", 'T=a"b')
            id7, rec7 = next((k, v) for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/param"))
            a7 = zipfile.ZipFile(rec7["apk"]).read("assets/urlapp-widget.js").decode("utf-8")
            check("위젯 값 자리 채움 (따옴표 이스케이프)", "title: 'a\\\"b'" in a7 and "__PARAM_" not in a7, a7[-120:])
            check("잘못된 --widget-param 거부", raises(lambda: build(base + "/param", "--no-fetch", "--widget-param", "bad")))
            cards_json = HERE.parent / "cards" / "smart-ledger.json"
            build(base + "/cards", "--no-fetch", "--cards", str(cards_json), "--cards-via", "intent")
            id8, rec8 = next((k, v) for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/cards"))
            mf8 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec8["apk"]], tmp_home, "xmltree")
            sc8 = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", rec8["apk"]], tmp_home, "xmltree")
            z8 = zipfile.ZipFile(rec8["apk"])
            check("카드(intent, MacroDroid): 키를 확인하는 받는 곳, 알림 읽기 권한 없음",
                  "app.jarvis.urlapp.CardIntentReceiver" in mf8 and "app.jarvis.urlapp.action.CARD_NOTIFICATION" in mf8
                  and "CardListenerService" not in mf8 and "BIND_NOTIFICATION_LISTENER_SERVICE" not in mf8
                  and json.loads(z8.read("assets/urlapp-cards.json"))["via"] == "intent")
            build(base + "/cards-l", "--no-fetch", "--cards", str(cards_json), "--start-tab", "변동지출|변동지출 관리")  # 기본 = listener
            id9, rec9 = next((k, v) for k, v in load_registry(tmp_home)["apps"].items() if v["url"].endswith("/cards-l"))
            mf9 = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec9["apk"]], tmp_home, "xmltree")
            check("카드(기본 listener): 알림 듣기 서비스는 시스템만 묶을 수 있게", "app.jarvis.urlapp.CardListenerService" in mf9
                  and "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE" in mf9
                  and "android.service.notification.NotificationListenerService" in mf9 and "CardIntentReceiver" not in mf9)
            # 사용 중지(일시중지): 은행 앱(NH pay 등)이 알림 읽는 앱을 '악성 앱'으로 막을 때 (2026-11-23)
            sc9 = run([tp["aapt2"], "dump", "xmltree", "--file", "res/xml/shortcuts.xml", rec9["apk"]], tmp_home, "xmltree")
            pi9 = mf9.find("app.jarvis.urlapp.CardPauseActivity")
            pause_blk = mf9[mf9.rfind("E: activity", 0, pi9):mf9.find("E: ", pi9)] if pi9 >= 0 else ""
            with zipfile.ZipFile(rec9["apk"]) as z9:
                dex9 = b"".join(z9.read(n) for n in z9.namelist() if re.fullmatch(r"classes\d*\.dex", n))
            check("카드(listener): 사용 중지 화면 = 내보내지 않음·따로 뜨는 작업·최근 앱에 안 남음",
                  pi9 >= 0 and re.search(r"android:exported\(0x01010010\)=(false|\(type 0x12\)0x0\b)", pause_blk)
                  and "taskAffinity" in pause_blk and ".pause" in pause_blk and "excludeFromRecents" in pause_blk, pause_blk[:500])
            check("카드(listener): 앱 아이콘 길게 누르기에 '사용 중지'가 앱 화면을 거치지 않고 바로 (바로가기 4개 이하, 카드 설정·업데이트도 그대로)",
                  "app.jarvis.urlapp.CardPauseActivity" in sc9 and "app.jarvis.urlapp.action.CARD_PAUSE" in sc9
                  and "app.jarvis.urlapp.action.CARDS" in sc9 and sc9.count("E: shortcut (") <= 4
                  and b"Lapp/jarvis/urlapp/CardPauseActivity;" in dex9 and b"Lapp/jarvis/urlapp/CardPause;" in dex9, sc9[:600])
            with zipfile.ZipFile(rec9["apk"]) as z9:
                cfg9 = json.loads(z9.read("assets/urlapp.json"))
            with zipfile.ZipFile(rec["apk"]) as zp:
                cfg_plain = json.loads(zp.read("assets/urlapp.json"))
            check("시작 탭(--start-tab): 설정에 글자 목록, 앱 코드에 누르는 스크립트, 안 준 앱에는 없음",
                  cfg9.get("start_click") == ["변동지출", "변동지출 관리"] and b"__urlappStartTab" in dex9
                  and "start_click" not in cfg_plain and raises(lambda: parse_start_tab("a|b|c|d|e")) and parse_start_tab("none") == [],
                  (cfg9.get("start_click"), "start_click" in cfg_plain))
            check("카드(intent·MacroDroid): 듣기 서비스가 없어서 사용 중지 화면·바로가기도 없음",
                  "CardPauseActivity" not in mf8 and "CARD_PAUSE" not in sc8)
            lf = link_file_json(load_cards_config(cards_json))
            (site / "urlapp.json").write_text(json.dumps(lf, ensure_ascii=False), encoding="utf-8")
            (site / "lc").mkdir()
            (site / "lc" / "index.html").write_text('<script type="module" src="/lc/app.js"></script>', encoding="utf-8")
            (site / "lc" / "app.js").write_text('fetch("/api/monthly-details/add-single");fetch(`/api/monthly-details?month=${m}`);'
                                                'fetch("/api/monthly-details/delete-single");const f={date:1,type:1,category_large:1,'
                                                'category_medium:1,details:1,amount:1,earner_name:1,memo:1};', encoding="utf-8")
            check("연동 점검: 맞는 사이트는 문제 없음", cmd_link_check(parser.parse_args(["link-check", base + "/lc/"])) == 0)
            (site / "lc" / "app.js").write_text('fetch("/api/v2/expenses");', encoding="utf-8")
            check("연동 점검: API 가 바뀐 사이트는 알려 줌", cmd_link_check(parser.parse_args(["link-check", base + "/lc/"])) == 1)
            check("카드: 되돌리기·다시 보내기·설정 화면, 알림 권한", "CardUndoReceiver" in mf8 and "CardRetryJob" in mf8
                  and "android.permission.BIND_JOB_SERVICE" in mf8 and "CardSettingsActivity" in mf8
                  and "android.permission.POST_NOTIFICATIONS" in mf8)
            check("카드: 설정·바로가기·알림 아이콘", json.loads(z8.read("assets/urlapp-cards.json"))["owners"] == ["창수", "지현"]
                  and "app.jarvis.urlapp.action.CARDS" in sc8 and any("urlapp_card_notify" in n for n in z8.namelist()))
            mf_plain = run([tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec["apk"]], tmp_home, "xmltree")
            check("카드 기능 없는 앱에는 알림 듣기·알림 권한 없음", "CardListenerService" not in mf_plain
                  and "POST_NOTIFICATIONS" not in mf_plain)
            bad_cards = site / "bad-cards.json"
            bad_cards.write_text(json.dumps({"owners": []}), encoding="utf-8")
            check("카드: 설정이 이상하면 빌드 거부", raises(lambda: build(base + "/cards2", "--no-fetch", "--cards", str(bad_cards))))
            check("위젯 없는 앱에는 위젯 receiver 없음", "WidgetProvider" not in run(
                [tp["aapt2"], "dump", "xmltree", "--file", "AndroidManifest.xml", rec["apk"]], tmp_home, "xmltree"))
        finally:
            srv.shutdown()
            for k, v in old_env.items():
                if v is None:
                    os.environ.pop(k, None)
                else:
                    os.environ[k] = v
            shutil.rmtree(tmp_home, ignore_errors=True)
            shutil.rmtree(site, ignore_errors=True)

    ok, fail = sum(results), len(results) - sum(results)
    say(f"selftest: {ok}개 통과, {fail}개 실패")
    return 0 if fail == 0 else 1


# ---------------------------------------------------------------- 명령줄

def build_parser():
    ap = argparse.ArgumentParser(prog="url_app.py", description="URL 을 안드로이드 앱(APK)으로 만든다.")
    sub = ap.add_subparsers(dest="cmd", required=True)
    sub.add_parser("doctor", help="준비 상태 확인")
    sub.add_parser("setup", help="빌드 도구 설치와 서명 키 만들기")
    b = sub.add_parser("build", help="APK 만들기")
    b.add_argument("url")
    b.add_argument("--name", help="앱 이름 (기본: 사이트의 이름·제목)")
    b.add_argument("--icon", help="auto(기본, 사이트 아이콘) | letter(글자 아이콘) | 이미지 파일 경로 | 이미지 주소")
    b.add_argument("--accent", help="강조색 #RRGGBB (진행 막대, 위젯의 수입 같은 강조 숫자). 기본: 아이콘 바탕색 → 테마색")
    b.add_argument("--cards", help="카드 결제 알림 자동 등록을 넣는다: 사이트별 설정(.json) 경로. 'none' 이면 뺀다 (cards/ 의 예시 참고)")
    b.add_argument("--cards-via", dest="cards_via", choices=["intent", "listener"],
                   help="카드 알림을 받는 방법: listener(기본, 앱이 직접 알림 읽기 — 직접 설치를 Play 프로텍트가 막을 수 있어 "
                        "설치할 때 앱 검사를 잠깐 끈다) | intent(MacroDroid 가 넘겨줌 — 설치가 막히지 않음)")
    b.add_argument("--widget", help="홈 화면 위젯을 넣는다: 위젯 스크립트(.js) 경로. 'none' 이면 뺀다 (widgets/ 의 예시 참고)")
    b.add_argument("--update-url", dest="update_url",
                   help="앱 안 업데이트: 새 버전 정보 파일 주소 (https://…/<앱 id>.json, url_app.py publish 로 만든다). "
                        "앱이 열릴 때 6시간에 한 번 확인하고 새 버전이면 묻는다. 'none' 이면 뺀다")
    b.add_argument("--widget-param", dest="widget_param", action="append", default=[],
                   help="위젯 스크립트의 __PARAM_이름__ 자리에 넣을 값: 이름=값 (여러 번). 값은 출력하지 않고 이 컴퓨터에만 기억")
    b.add_argument("--icon-color", dest="icon_color",
                   help="아이콘 바탕색 #RRGGBB (글자 아이콘·투명한 로고에 적용. 기본: 상태 표시줄 색, 흰색이면 자동 색)")
    b.add_argument("--color", help="상태 표시줄 색 #RRGGBB (기본: 사이트의 theme-color, 없으면 흰색)")
    b.add_argument("--bg", help="배경색 #RRGGBB (기본: 흰색)")
    b.add_argument("--orientation", choices=["auto", "portrait", "landscape"])
    b.add_argument("--external", choices=["browser", "app"],
                   help="다른 사이트 링크를 누르면: browser(기본, 브라우저로) | app(앱 안에서)")
    b.add_argument("--allow-host", dest="allow_host", action="append", default=[],
                   help="앱 안에서 열 다른 사이트 (여러 번 줄 수 있음)")
    b.add_argument("--desktop", action=argparse.BooleanOptionalAction, default=None, help="PC 화면으로 보기")
    b.add_argument("--fullscreen", action=argparse.BooleanOptionalAction, default=None, help="상태 표시줄 숨기기")
    b.add_argument("--keep-awake", dest="keep_awake", action=argparse.BooleanOptionalAction, default=None,
                   help="앱을 보는 동안 화면 꺼짐 방지")
    b.add_argument("--widget-style", dest="widget_style", choices=["auto", "dark"],
                   help="위젯 색: auto(기본, 기기의 밝은/어두운 모드를 따름) | dark(늘 어둡게, 앱 바탕색이 어두우면 그 색)")
    b.add_argument("--notify", action=argparse.BooleanOptionalAction, default=None,
                   help="앱 알림: 사이트의 /urlapp-notify.json 을 15분마다 읽어 폰 알림, 웹 알림(new Notification)도 폰 알림으로")
    b.add_argument("--update-encrypt", dest="update_encrypt", action=argparse.BooleanOptionalAction, default=None,
                   help="업데이트 파일을 암호화해서 올린다 (주소를 숨겨야 하는 앱. 열쇠는 이 컴퓨터와 앱 안에만)")
    b.add_argument("--mic", action=argparse.BooleanOptionalAction, default=None,
                   help="마이크·음성 대화: 마이크 권한, 웹 음성 기능을 폰의 음성 인식·읽어 주기로 대신, 위젯·바로가기의 '마이크 모드'")
    b.add_argument("--watch", action=argparse.BooleanOptionalAction, default=None,
                   help="워치(Wear OS) 앱도 만든다: 타일(위젯 요약) + 음성 질문(폰이 사이트의 urlappAsk 로 묻고 답을 워치로). "
                        "폰 앱에 Google Play 서비스 Wearable 이 들어간다. 워치 APK 는 직접 설치(adb)")
    b.add_argument("--start-tab", dest="start_tab",
                   help="앱을 열 때 사이트의 이 탭(단추 글자)을 한 번 눌러 준다 — 주소로 탭을 고를 수 없는 사이트용 "
                        "(예: '변동지출', 폰·태블릿에서 글자가 다르면 '변동지출|변동지출 관리'). 앱을 처음 열 때와 10분 넘게 나가 있다 "
                        "돌아올 때. 'none' 이면 끈다")
    b.add_argument("--car-bt", dest="car_bt",
                   help="차량 블루투스에 연결되면 사이트의 window.setCarMode(true, false)(운전 모드), 끊어지면 false 를 부른다. "
                        "값은 차로 볼 기기 이름 패턴 ('default' = " + "sportage|스포티지|kia|기아|hyundai|현대|genesis|제네시스|car|auto"
                        + ", 또는 'a|b|c' — 4자 이하 영문은 낱말 단위, 대소문자 무시), 'none' 이면 끈다")
    b.add_argument("--bt-mic", dest="bt_mic", action=argparse.BooleanOptionalAction, default=None,
                   help="블루투스 이어폰 통화 마이크 (--mic 필요): 이어폰(버즈·에어팟)·차 핸즈프리가 있으면 듣는 동안 통화용(SCO/LE)으로 "
                        "바꿔 그 마이크로 듣고 끝나면 음악 길로 되돌린다. 사이트는 window.urlappBluetoothMic(true|false). 설정 창에서 끌 수 있음")
    b.add_argument("--call-mode", dest="call_mode", action=argparse.BooleanOptionalAction, default=None,
                   help="이어폰 통화 모드 (--bt-mic 필요): 전화처럼 이어폰으로 계속 대화 — 화면이 꺼져도·주머니에서도. 앱이 직접 이어폰 마이크로 "
                        "녹음해 사이트의 POST /api/stt({audio: base64 WAV, mime}) 로 글로 바꾸고 urlappAsk 로 물어 이어폰으로 읽는다. "
                        "바로가기 '이어폰 통화', 사이트는 window.urlappCallMode(true|false)")
    b.add_argument("--coach", action=argparse.BooleanOptionalAction, default=None,
                   help="모바일 라이브 코치 (따로 만드는 '코치 앱'용 — 접근성 서비스): 화면 위 작은 얼굴 버블, 보고 있는 앱 화면을 "
                        "자기 사이트의 /api/mobile_coach/analyze 로 보내 팁(글자 말풍선), 🎙 시키기 → /command·/plan 으로 앱 열기·누르기·입력. "
                        "금융·결제·인증·비밀번호 앱은 폰에서 먼저 막고(0바이트), 위험 버튼은 확인 카드 승인 뒤에만. 주 앱(자비스)에는 넣지 않는다")
    b.add_argument("--hand", action=argparse.BooleanOptionalAction, default=None,
                   help="손동작 포인터 (--coach 에만, 기본 끔): CAMERA 권한을 넣고 사이트의 /hand?float=1 을 코치의 작은 창에 띄워 손으로 점을 "
                        "움직이고 누른다. 카메라 그림·손 좌표는 적지도 보내지도 않는다. 은행 앱이 카메라 권한이 늘어난 접근성 앱을 "
                        "의심할 수 있어 따로 켜는 옵션으로 둔다")
    b.add_argument("--location", action=argparse.BooleanOptionalAction, default=None,
                   help="현재 위치 한 번 (앱을 쓰는 동안만, 처음 쓸 때 위치 권한을 묻는다): 사이트의 navigator.geolocation·"
                        "window.urlappGetLocation(timeoutMs) → {lat, lon, accuracy}. --call-mode 와 같이 쓰면 통화 질문에 "
                        "'근처'·'길찾기'·'날씨' 같은 말이 있을 때 POST /api/urlapp/ask 에 geo 를 붙인다. 뒤에서 늘 재지 않는다")
    b.add_argument("--feed-widget", default=None, metavar='"이름=/경로"',
                   help="앱이 직접 읽는 위젯 하나 더 (예: \"자비스 버스=/urlapp-bus.json\"): 앱의 로그인 쿠키로 그 경로의 "
                        "JSON {title, rows:[{label, value, tone}], note, open, stations} 를 읽어 그린다. ⟳ 를 누르면 바로 다시 읽고, "
                        "stations 가 2곳 이상이면 정류장 단추(전체→1번→2번, ?station=), 누르면 앱이 open 경로를 연다. "
                        "--widget 과 같이 쓴다. 끄려면 --feed-widget none")
    b.add_argument("--feed-sizes", dest="feed_sizes",
                   help="--feed-widget 위젯의 크기들 (예: 4x3,4x2,2x2,4x1 — 기본값). 크기마다 위젯 목록에 따로 보인다 (1~4개)")
    b.add_argument("--alarms", action=argparse.BooleanOptionalAction, default=None,
                   help="사이트의 알람(/urlapp-alarms.json: {alarms:[{id, label, fire_ms}]})을 폰의 정각 알람으로 — 앱이 꺼져 있거나 "
                        "화면이 꺼져 있어도 시계 앱처럼 강한 반복 진동 + 알림(끄기 / 5분 뒤). 끄기·미루기는 POST /api/alarms 로 사이트에도 알린다")
    b.add_argument("--voice-icon", dest="voice_icon", action=argparse.BooleanOptionalAction, default=None,
                   help="대화 창을 바로 여는 두 번째 앱 아이콘 (--mic 필요). 빅스비 빠른 명령어·'OO 열어줘'로 부를 때 쓴다")
    b.add_argument("--voice-icon-name", dest="voice_icon_name",
                   help="그 아이콘의 이름 (기본: '<앱 이름> 대화', 20자까지)")
    b.add_argument("--hotword", action=argparse.BooleanOptionalAction, default=None,
                   help="'하이 자비스'처럼 부르면 대화 창이 뜨는 호출어 (--mic 필요). 폰 안에서만 듣는 오프라인 모델(Vosk 한국어, "
                        "약 87MB)은 폰이 설정 화면에서 받는다. 늘 '듣는 중' 알림이 보인다")
    b.add_argument("--hotword-phrase", dest="hotword_phrase", action="append", default=[],
                   help="호출어 문장 (여러 번 또는 쉼표로, 한글 낱말 2~3개. 기본: 앱 이름으로 '하이·헤이·안녕 <이름>')")
    b.add_argument("--widget-sizes", dest="widget_sizes",
                   help="위젯을 크기별로 따로 (예: 4x2,3x2,2x2,4x1 — 최대 4개, 첫 크기가 기본 위젯. 세로 1칸은 가로 한 줄 모양) | none")
    b.add_argument("--live", action=argparse.BooleanOptionalAction, default=None,
                   help="사이트를 자주 고치는 앱: 저장(캐시) 없이 늘 서버에서 새로 받고, 30분 넘게 나가 있다 돌아오면 새로 고침")
    b.add_argument("--dark", choices=["auto", "darken"],
                   help="auto(기본, 사이트가 정함) | darken(기기가 다크 모드면 사이트를 자동으로 어둡게)")
    b.add_argument("--id", help="앱 id (기본: 주소로 자동). 같은 사이트로 앱을 두 개 만들 때만")
    b.add_argument("--out", help="APK 를 둘 폴더 (기본: ~/.jarvis-url-app/apk)")
    b.add_argument("--no-fetch", dest="no_fetch", action="store_true", help="사이트를 읽지 않고 만든다")
    sub.add_parser("list", help="만든 앱 목록")
    lf = sub.add_parser("link-file", help="사이트에 둘 연동 약속 파일(/urlapp.json) 내용 출력")
    lf.add_argument("--cards", required=True, help="카드 설정(.json)")
    lc = sub.add_parser("link-check", help="재배포 뒤 연동 점검 (사이트의 /urlapp.json 과 코드만 본다)")
    lc.add_argument("url")
    lc.add_argument("--cards", help="앱에 넣은 카드 설정(.json) — 사이트에 연동 파일이 없을 때 이것으로 점검")
    pb = sub.add_parser("publish", help="앱 안 업데이트용으로 최신 APK 와 정보 파일(<앱 id>.json)을 폴더에 만든다")
    pb.add_argument("target", help="앱의 URL 또는 id")
    pb.add_argument("out_dir", help="올릴 폴더 (예: app-releases 브랜치를 꺼낸 곳)")
    pb.add_argument("--notes", default="", help="바뀐 점 (앱의 업데이트 창에 보인다, 300자까지)")
    sub.add_parser("selftest", help="자체 시험")
    return ap


def main(argv=None):
    if hasattr(sys.stdout, "reconfigure"):
        try:
            sys.stdout.reconfigure(encoding="utf-8")
            sys.stderr.reconfigure(encoding="utf-8")
        except (OSError, ValueError):
            pass
    args = build_parser().parse_args(argv)
    handler = {"doctor": cmd_doctor, "setup": cmd_setup, "build": cmd_build, "list": cmd_list,
               "link-file": cmd_link_file, "link-check": cmd_link_check, "publish": cmd_publish,
               "selftest": cmd_selftest}[args.cmd]
    try:
        return handler(args)
    except Fail as e:
        print(f"실패: {e}", file=sys.stderr)
        return 1
    except urllib.error.URLError as e:
        print(f"실패: 네트워크 오류 — {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
