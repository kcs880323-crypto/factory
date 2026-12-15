// speech.js(음성 도우미)·notify.js(알림 도우미)와 MainActivity 의 urlappAsk 호출 시험 (개발용, 크로미움/Playwright).
// 안드로이드 쪽(UrlAppSpeech)은 가짜로 두고, 앱이 보내는 결과(__urlappSpeechEvent)를 흉내 낸다.
//   node speech.test.js
"use strict";
const fs = require("fs");
const path = require("path");
const { chromium } = require("playwright");

const SHIM = fs.readFileSync(path.join(__dirname, "speech.js"), "utf8");
const NOTIFY = fs.readFileSync(path.join(__dirname, "notify.js"), "utf8");
const LOCATION = fs.readFileSync(path.join(__dirname, "location.js"), "utf8");
const MAIN = fs.readFileSync(path.join(__dirname, "MainActivity.java"), "utf8");
const VOICE = fs.readFileSync(path.join(__dirname, "VoiceActivity.java"), "utf8");
const WATCHJOB = fs.readFileSync(path.join(__dirname, "WatchAskJob.java"), "utf8");
const DOCSTART = fs.readFileSync(path.join(__dirname, "DocStart.java"), "utf8");
const TOKEN = "t0k3n";

// MainActivity.askSite 의 자바 문자열 조각을 이어 붙여 같은 스크립트를 만든다
function askScript(question, id) {
  const seg = /void askSite\([\s\S]*?String js = ([\s\S]*?)\+ JSONObject\.quote\(question\)/.exec(MAIN)[1];
  const lits = [...seg.matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((m) => m[1].replace(/\\"/g, '"').replace(/\\\\/g, "\\"));
  return lits.join("") + JSON.stringify(question) + "," + JSON.stringify(id) + "," + JSON.stringify(TOKEN) + ")";
}

// VoiceActivity.askJs (대화 창): 답이 객체면 card·open 도 넘긴다
function voiceAskScript(question, id, session) {
  const seg = /static String askJs\([\s\S]*?return ([\s\S]*?)\+ JSONObject\.quote\(question\)/.exec(VOICE)[1];
  const lits = [...seg.matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((m) => m[1].replace(/\\"/g, '"').replace(/\\\\/g, "\\"));
  return lits.join("") + JSON.stringify(question) + "," + JSON.stringify(id) + "," + JSON.stringify(TOKEN) + "," + JSON.stringify(session || "") + ")";
}

// WatchAskJob.askJs (워치 질문): 같은 방식으로 스크립트를 만든다 (인자: 질문, 토큰, session)
function watchAskScript(question, session) {
  const seg = /static String askJs\([\s\S]*?return ([\s\S]*?)\+ JSONObject\.quote\(question\)/.exec(WATCHJOB)[1];
  const lits = [...seg.matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((m) => m[1].replace(/\\"/g, '"').replace(/\\\\/g, "\\"));
  return lits.join("") + JSON.stringify(question) + "," + JSON.stringify(TOKEN) + "," + JSON.stringify(session || "") + ")";
}

// DocStart.wrap (1.47): 문서 시작 스크립트 — 자바 문자열 조각을 같은 순서로 이어 붙인다
function docStartScript(hosts, scripts) {
  const seg = /static String wrap\([\s\S]*?return b\.toString\(\);/.exec(DOCSTART)[0];
  const lits = [...seg.matchAll(/append\("((?:[^"\\]|\\.)*)"\)/g)].map((m) => m[1].replace(/\\n/g, "\n").replace(/\\"/g, '"').replace(/\\\\/g, "\\"));
  // [0] 맨 위 화면 확인, [1] own=, [2] ,ok=false;, [3] 주소 비교, [4] https 확인, [5] via, [6] try{, [7] \n}catch, [8] 끝
  if (lits.length !== 9) throw new Error("DocStart.wrap 조각 수 " + lits.length);
  return lits[0] + lits[1] + JSON.stringify(hosts) + lits[2] + lits[3] + lits[4] + lits[5]
    + scripts.map((x) => lits[6] + x + lits[7]).join("") + lits[8];
}

// MainActivity.startTabJs (--start-tab): 앱을 열 때 사이트의 그 탭을 한 번 눌러 준다
function startTabScript(labels, again) {
  const seg = /static String startTabJs\([\s\S]*?return ([\s\S]*?)\+ labels\.toString\(\)/.exec(MAIN)[1];
  const lits = [...seg.matchAll(/"((?:[^"\\]|\\.)*)"/g)].map((m) => m[1].replace(/\\"/g, '"').replace(/\\\\/g, "\\"));
  return lits.join("") + JSON.stringify(labels) + "," + again + ")";
}

const results = [];
function check(label, cond, detail) {
  results.push(!!cond);
  console.log(`  [${cond ? "통과" : "실패"}] ${label}${!cond && detail ? " — " + JSON.stringify(detail) : ""}`);
}

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();
  await page.setContent("<!doctype html><html lang='ko-KR'><body>jarvis</body></html>");
  await page.evaluate((tok) => {
    window.__calls = [];
    const rec = (name) => function () {
      const args = [...arguments];
      window.__calls.push({ name, args: args.slice(1), tokenOk: args[0] === tok });
    };
    window.UrlAppSpeech = { listen: rec("listen"), stop: rec("stop"), abort: rec("abort"), speak: rec("speak"),
      cancelSpeak: rec("cancelSpeak"), answer: rec("answer"), answer2: rec("answer2"), btMic: rec("btMic"),
      btMicBuilt: (t) => t === tok, // 이어폰 마이크(--bt-mic) 가 있는 앱
      callMode: rec("callMode"), callModeBuilt: (t) => t === tok, // 이어폰 통화 모드(--call-mode) 가 있는 앱
      ttsVolume: function (t, v) { // 말하기 볼륨 (1.33): 앱이 저장한 값을 돌려준다
        window.__calls.push({ name: "ttsVolume", args: [v], tokenOk: t === tok });
        if (t !== tok) return -1;
        if (v > 0) window.__vol = v > 1 ? v / 100 : v;
        return window.__vol || 0.7;
      },
      openTtsSettings: function (t) { // 폰 읽어주기 설정 (1.37): 열었으면 true
        window.__calls.push({ name: "openTtsSettings", args: [], tokenOk: t === tok });
        if (window.__ttsThrow) throw new Error("x");
        return t === tok;
      },
      stopSpeak: function (t) { // 말 끊기 (1.36): 앱이 JSON 글로 바로 답한다
        window.__calls.push({ name: "stopSpeak", args: [], tokenOk: t === tok });
        if (t !== tok) return "";
        return window.__stopAnswer === undefined ? '{"ok":true,"stopped":true,"call":true,"phase":"listening"}' : window.__stopAnswer;
      },
      callSendNow: function (t) { // 바로 보내기 (1.43): 앱이 JSON 글로 바로 답한다
        window.__calls.push({ name: "callSendNow", args: [], tokenOk: t === tok });
        if (t !== tok) return "";
        return window.__sendAnswer === undefined ? '{"ok":true,"sent":true,"call":true,"phase":"thinking"}' : window.__sendAnswer;
      } };
  }, TOKEN);
  await page.evaluate(SHIM.replace('"__URLAPP_TOKEN__"', JSON.stringify(TOKEN)));
  await page.evaluate(SHIM.replace('"__URLAPP_TOKEN__"', JSON.stringify("other"))); // 두 번 넣어도 한 번만
  console.log("speech 시험 (크로미움)");

  const kinds = await page.evaluate(() => [typeof window.SpeechRecognition, typeof window.webkitSpeechRecognition,
    window.SpeechRecognition === window.webkitSpeechRecognition, typeof window.speechSynthesis.speak,
    typeof window.webkitSpeechGrammarList]);
  check("웹 음성 기능이 도우미로 바뀜", JSON.stringify(kinds) === JSON.stringify(["function", "function", true, "function", "function"]), kinds);

  // 한 번 듣기: 중간 결과 → 최종 결과 → end
  const one = await page.evaluate(() => {
    window.__calls.length = 0;
    const log = [];
    const r = new webkitSpeechRecognition();
    r.interimResults = true;
    r.onstart = () => log.push("start");
    r.onresult = (e) => log.push(["result", e.resultIndex, e.results.length, e.results[e.resultIndex][0].transcript,
      e.results[e.resultIndex].isFinal]);
    r.addEventListener("result", () => log.push("listener"));
    r.onend = () => log.push("end");
    r.start();
    let threw = "";
    try { r.start(); } catch (e) { threw = e.name; }
    const ev = window.__urlappSpeechEvent;
    ev({ type: "start" });
    ev({ type: "result", final: false, alts: [{ t: "오늘" }] });
    ev({ type: "result", final: true, alts: [{ t: "오늘 일정 알려줘", c: 0.8 }, { t: "오늘 일정" }] });
    ev({ type: "end" });
    return { log, calls: window.__calls, threw };
  });
  check("듣기: 토큰과 페이지 언어로 폰에 요청, 중간 결과 요청, 한 마디 듣기(continuous=false — 이어폰 마이크 대상)",
    one.calls.length === 1 && one.calls[0].name === "listen"
    && one.calls[0].tokenOk && one.calls[0].args[0] === "ko-KR" && one.calls[0].args[1] === true && one.calls[0].args[2] === false, one.calls);
  check("듣기: 이미 듣는 중에 start 는 InvalidStateError", one.threw === "InvalidStateError", one.threw);
  check("듣기: start → 중간 결과 → 같은 자리에 최종 결과 → end", JSON.stringify(one.log) === JSON.stringify([
    "start", ["result", 0, 1, "오늘", false], "listener", ["result", 0, 1, "오늘 일정 알려줘", true], "listener", "end"]), one.log);

  // 말이 없으면 no-speech 오류 → end
  const quiet = await page.evaluate(() => {
    const log = [];
    const r = new SpeechRecognition();
    r.onerror = (e) => log.push("error:" + e.error);
    r.onend = () => log.push("end");
    r.start();
    window.__urlappSpeechEvent({ type: "start" });
    window.__urlappSpeechEvent({ type: "error", error: "no-speech" });
    window.__urlappSpeechEvent({ type: "end" });
    return log;
  });
  check("듣기: 말이 없으면 error(no-speech) → end", JSON.stringify(quiet) === JSON.stringify(["error:no-speech", "end"]), quiet);

  // continuous: 한 문장 끝나도 다시 듣고, stop() 하면 끝
  const cont = await page.evaluate(() => {
    window.__calls.length = 0;
    const log = [];
    const r = new SpeechRecognition();
    r.continuous = true;
    r.onresult = (e) => log.push(e.results.length + ":" + e.results[e.resultIndex][0].transcript);
    r.onend = () => log.push("end");
    r.start();
    const ev = window.__urlappSpeechEvent;
    ev({ type: "start" });
    ev({ type: "result", final: true, alts: [{ t: "하나" }] });
    ev({ type: "end" });
    ev({ type: "start" });
    ev({ type: "error", error: "no-speech" }); // 잠깐 조용함: 오류로 알리지 않고 다시 듣기
    ev({ type: "end" });
    ev({ type: "result", final: true, alts: [{ t: "둘" }] });
    r.stop();
    ev({ type: "end" });
    return { log, calls: window.__calls.map((c) => c.name), cont: window.__calls.filter((c) => c.name === "listen").map((c) => c.args[2]) };
  });
  check("continuous: 문장마다 다시 듣고 결과가 쌓임, stop 하면 end", JSON.stringify(cont.log) === JSON.stringify(["1:하나", "2:둘", "end"])
    && JSON.stringify(cont.calls) === JSON.stringify(["listen", "listen", "listen", "stop"]), cont);
  check("continuous: 처음·다시 듣기 모두 continuous=true 로 (호출어처럼 늘 켜 두는 듣기는 이어폰을 통화용으로 안 바꿈)",
    JSON.stringify(cont.cont) === JSON.stringify([true, true, true]), cont.cont);

  // 1.35: 앱이 계속 듣기를 스스로 이어 감 — 문장마다 결과만 오고 end 없이 다음 문장, 사이트는 다시 요청하지 않음
  const cont2 = await page.evaluate(() => {
    window.__calls.length = 0;
    const log = [];
    const r = new SpeechRecognition();
    r.continuous = true;
    r.interimResults = true;
    r.onresult = (e) => log.push(e.results.length + ":" + e.results[e.resultIndex][0].transcript + (e.results[e.resultIndex].isFinal ? "!" : ""));
    r.onerror = (e) => log.push("error:" + e.error);
    r.onend = () => log.push("end");
    r.start();
    const ev = window.__urlappSpeechEvent;
    ev({ type: "start", mic: "bluetooth" });
    ev({ type: "result", final: false, alts: [{ t: "오늘" }] });
    ev({ type: "result", final: true, alts: [{ t: "오늘 날씨" }] });
    ev({ type: "start", mic: "bluetooth" }); // 앱이 같은 인식기로 다시 들음 (end 없음)
    ev({ type: "result", final: false, alts: [{ t: "알려" }] });
    ev({ type: "result", final: true, alts: [{ t: "알려 줘" }] });
    const mic = r.urlappMic;
    r.abort();
    ev({ type: "end" });
    return { log, mic, calls: window.__calls.map((c) => c.name) };
  });
  check("1.35 계속 듣기: 앱이 이어 들으면 결과가 쌓이고 사이트는 다시 요청하지 않음, abort 하면 end 한 번",
    JSON.stringify(cont2.log) === JSON.stringify(["1:오늘", "1:오늘 날씨!", "2:알려", "2:알려 줘!", "end"])
    && JSON.stringify(cont2.calls) === JSON.stringify(["listen", "abort"]) && cont2.mic === "bluetooth", cont2);

  // 이어폰 통화 마이크 (--bt-mic): window.urlappBluetoothMic
  const bt = await page.evaluate(async () => {
    window.__calls.length = 0;
    const out = { kind: typeof window.urlappBluetoothMic };
    const ev = window.__urlappSpeechEvent;
    const p1 = window.urlappBluetoothMic(true);
    const c1 = window.__calls[0];
    ev({ type: "bt-mic", id: c1.args[0], on: true, starting: false, device: "Galaxy Buds2 Pro", reason: "", message: "",
      enabled: true, built: true, held: true });
    out.on = await p1;
    const p2 = window.urlappBluetoothMic(false);
    const c2 = window.__calls[1];
    ev({ type: "bt-mic", id: c2.args[0], on: false, device: "", reason: "", enabled: true, held: false });
    out.off = await p2;
    const p3 = window.urlappBluetoothMic();
    const c3 = window.__calls[2];
    ev({ type: "bt-mic", id: c3.args[0], on: false, reason: "none", message: "통화용으로 쓸 블루투스 이어폰이 연결돼 있지 않아요", enabled: true });
    out.state = await p3;
    out.modes = window.__calls.map((c) => [c.name, c.tokenOk, c.args[1]]);
    out.ids = [c1.args[0], c2.args[0], c3.args[0]];
    // 앱이 먼저 알리는 변화 (끊김·뒤로 감) → window 이벤트
    out.events = [];
    window.addEventListener("urlappbluetoothmic", (e) => out.events.push(e.detail));
    ev({ type: "bt-mic", id: "", on: false, reason: "background", message: "앱이 뒤에 있어 이어폰 마이크를 놓았어요", enabled: true });
    ev({ type: "bt-mic", id: "b999", on: true, device: "x" }); // 모르는 id 도 이벤트로 (기다리던 것 없음)
    // 듣기 시작 알림의 mic → recognition.urlappMic
    const r = new SpeechRecognition();
    r.start();
    ev({ type: "start", mic: "bluetooth" });
    out.mic = r.urlappMic;
    r.abort();
    ev({ type: "end" });
    return out;
  });
  check("이어폰 마이크: urlappBluetoothMic 이 있고 true/false/없음 → 토큰과 on/off/state 로 앱에 요청, 요청마다 다른 id",
    bt.kind === "function" && JSON.stringify(bt.modes) === JSON.stringify([["btMic", true, "on"], ["btMic", true, "off"], ["btMic", true, "state"]])
    && new Set(bt.ids).size === 3, bt);
  check("이어폰 마이크: 앱 답이 Promise 로 (on·device·held, 꺼짐, 이유·문구)",
    bt.on.on === true && bt.on.device === "Galaxy Buds2 Pro" && bt.on.held === true && bt.on.enabled === true
    && bt.off.on === false && bt.off.held === false
    && bt.state.on === false && bt.state.reason === "none" && /이어폰/.test(bt.state.message), bt);
  check("이어폰 마이크: 앱이 먼저 알린 변화는 window 의 urlappbluetoothmic 이벤트, 시작 알림의 mic 는 recognition.urlappMic",
    bt.events.length === 2 && bt.events[0].reason === "background" && bt.events[1].on === true && bt.mic === "bluetooth", bt);

  // 이어폰 통화 모드 (--call-mode): window.urlappCallMode
  const cm = await page.evaluate(async () => {
    window.__calls.length = 0;
    const out = { kind: typeof window.urlappCallMode };
    const ev = window.__urlappSpeechEvent;
    const p1 = window.urlappCallMode(true);
    const c1 = window.__calls[0];
    ev({ type: "call-mode", id: c1.args[0], on: true, phase: "starting", mic: "", micType: "", since: 1765236000000,
      heard: "", answer: "", reason: "", message: "", built: true });
    out.on = await p1;
    const p2 = window.urlappCallMode();
    const c2 = window.__calls[1];
    ev({ type: "call-mode", id: c2.args[0], on: true, phase: "listening", mic: "Galaxy Buds3 Pro (블루투스 이어폰)", micType: "bluetooth" });
    out.state = await p2;
    const p3 = window.urlappCallMode(false);
    const c3 = window.__calls[2];
    ev({ type: "call-mode", id: c3.args[0], on: false, phase: "off", reason: "user", message: "통화 종료를 눌렀어요." });
    out.off = await p3;
    out.modes = window.__calls.map((c) => [c.name, c.tokenOk, c.args[1]]);
    out.ids = [c1.args[0], c2.args[0], c3.args[0]];
    out.events = [];
    window.addEventListener("urlappcallmode", (e) => out.events.push(e.detail));
    ev({ type: "call-mode", id: "", on: true, phase: "thinking", heard: "오늘 일정 알려줘", mic: "x", micType: "bluetooth" });
    ev({ type: "call-mode", id: "", on: false, phase: "off", reason: "phone-call", message: "전화가 와서 끝냈어요." });
    out.btEvents = 0;
    window.addEventListener("urlappbluetoothmic", () => out.btEvents++);
    ev({ type: "call-mode", id: "c999", on: true }); // 모르는 id 도 통화 모드 이벤트로 (이어폰 마이크 이벤트와 섞이지 않음)
    return out;
  });
  check("통화 모드: urlappCallMode 가 있고 true/없음/false → 토큰과 on/state/off 로 앱에 요청, 요청마다 다른 id",
    cm.kind === "function" && JSON.stringify(cm.modes) === JSON.stringify([["callMode", true, "on"], ["callMode", true, "state"], ["callMode", true, "off"]])
    && new Set(cm.ids).size === 3, cm);
  check("통화 모드: 앱 답이 Promise 로 (켜짐·단계·마이크, 끝난 이유)",
    cm.on.on === true && cm.on.phase === "starting" && cm.on.since === 1765236000000
    && cm.state.phase === "listening" && cm.state.micType === "bluetooth" && /Buds3/.test(cm.state.mic)
    && cm.off.on === false && cm.off.reason === "user" && cm.off.phase === "off", cm);
  check("통화 모드: 앱이 먼저 알린 변화(생각 중·전화가 와서 끝남)는 window 의 urlappcallmode 이벤트",
    cm.events.length === 3 && cm.events[0].heard === "오늘 일정 알려줘" && cm.events[1].reason === "phone-call"
    && cm.btEvents === 0, cm);

  // 말하기 볼륨 (1.33): window.urlappTtsVolume
  const vol = await page.evaluate(() => {
    const before = window.__calls.length;
    const out = { kind: typeof window.urlappTtsVolume };
    out.read = window.urlappTtsVolume();
    out.set = window.urlappTtsVolume(0.65);
    out.read2 = window.urlappTtsVolume();
    out.pct = window.urlappTtsVolume(80);
    out.bad = window.urlappTtsVolume("abc");
    out.calls = window.__calls.slice(before).map((c) => [c.name, c.tokenOk, c.args[0]]);
    return out;
  });
  check("말하기 볼륨: urlappTtsVolume 이 있고 바로 숫자를 돌려줌 (없음=지금 값 0.7, 0.65 저장, 80=퍼센트)",
    vol.kind === "function" && vol.read === 0.7 && vol.set === 0.65 && vol.read2 === 0.65 && vol.pct === 0.8 && vol.bad === 0.8, vol);
  check("말하기 볼륨: 토큰과 함께 앱에 요청, 인자 없음·숫자 아님은 -1(읽기만)",
    JSON.stringify(vol.calls) === JSON.stringify([["ttsVolume", true, -1], ["ttsVolume", true, 0.65], ["ttsVolume", true, -1],
      ["ttsVolume", true, 80], ["ttsVolume", true, -1]]), vol.calls);

  // 말 끊기 (1.36): window.urlappStopSpeak — 통화 모드면 통화는 그대로, 읽던 말만
  const stp = await page.evaluate(() => {
    const before = window.__calls.length;
    const out = { kind: typeof window.urlappStopSpeak };
    out.call = window.urlappStopSpeak();
    window.__stopAnswer = '{"ok":true,"stopped":false,"call":false,"phase":"idle"}';
    out.page = window.urlappStopSpeak();
    window.__stopAnswer = "고장";
    out.bad = window.urlappStopSpeak();
    window.__stopAnswer = "";
    out.empty = window.urlappStopSpeak();
    delete window.__stopAnswer;
    out.calls = window.__calls.slice(before).map((c) => [c.name, c.tokenOk]);
    out.cm = window.__urlappSpeechEvent && (() => {
      let got = null;
      const h = (e) => { got = e.detail; };
      window.addEventListener("urlappcallmode", h);
      window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "listening", interrupt: "voice", interruptedAt: 123,
        bargeIn: true, aec: "on" });
      window.removeEventListener("urlappcallmode", h);
      return got;
    })();
    return out;
  });
  check("말 끊기: urlappStopSpeak 이 있고 바로 객체로 답함 (통화 모드면 phase listening)",
    stp.kind === "function" && stp.call.ok && stp.call.stopped && stp.call.call && stp.call.phase === "listening"
    && stp.page.ok && !stp.page.stopped && !stp.page.call && stp.page.phase === "idle", stp);
  check("말 끊기: 이상한 답이면 ok:false (예외 없이)", stp.bad.ok === false && stp.empty.ok === false && stp.bad.phase === "", stp);
  check("말 끊기: 토큰과 함께 앱에 요청 (부를 때마다 한 번)", JSON.stringify(stp.calls) === JSON.stringify(
    [["stopSpeak", true], ["stopSpeak", true], ["stopSpeak", true], ["stopSpeak", true]]), stp.calls);
  check("통화 모드 상태에 끼어들기·에코 제거·마지막으로 끊은 방법이 온다", stp.cm && stp.cm.interrupt === "voice"
    && stp.cm.interruptedAt === 123 && stp.cm.bargeIn === true && stp.cm.aec === "on", stp.cm);

  // 폰 읽어주기 설정 (1.37): window.urlappOpenTtsSettings
  const ots = await page.evaluate(() => {
    const before = window.__calls.length;
    const out = { kind: typeof window.urlappOpenTtsSettings, r: window.urlappOpenTtsSettings() };
    window.__ttsThrow = true;
    out.thrown = window.urlappOpenTtsSettings();
    delete window.__ttsThrow;
    out.calls = window.__calls.slice(before).map((c) => [c.name, c.tokenOk]);
    let got = null;
    const h = (e) => { got = e.detail; };
    window.addEventListener("urlappcallmode", h);
    window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "speaking", voice: "edge", voiceUsed: "phone" });
    out.first = got;
    window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "listening" });
    out.last = got;
    window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "speaking", micPaused: true });
    out.paused = got;
    window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "hearing", partial: "오늘 주식", partialOn: true });
    out.part = got;
    window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "hearing", partial: "오늘", partialOn: true,
      partialSrc: "phone", partialFirstMs: 420, partialMs: 0, previewNote: "", sttGarbled: 2, finalSrc: "phone",
      finalReason: "phone_primary" });
    out.phone = got;
    window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "hearing", endSilenceMs: 3000, mergedSegments: 2,
      countdownSec: 2, endBy: "word", mergedLengths: "11,5,6" });
    out.wait = got;
    window.__urlappSpeechEvent({ type: "call-mode", on: true, phase: "hearing", noiseFx: "both", ns: true, agc: true,
      fxAvail: "ns,agc,aec", wakeLock: true, routedMic: "bluetooth:Galaxy Buds4 Pro", micFallback: false, micSwitches: 1,
      btDrops: 3, btGaps: 1, btClicks: 2, btDropsTotal: 7 });
    out.noise = got;
    window.removeEventListener("urlappcallmode", h);
    return out;
  });
  check("읽어주기 설정: urlappOpenTtsSettings 가 토큰과 함께 앱에 요청하고 true/false 로 답함 (앱 오류면 false)",
    ots.kind === "function" && ots.r === true && ots.thrown === false
    && JSON.stringify(ots.calls) === JSON.stringify([["openTtsSettings", true], ["openTtsSettings", true]]), ots);
  check("통화 모드 상태에 목소리 설정(voice)·마지막으로 읽은 목소리(voiceUsed), 없으면 phone·빈 값", ots.last && ots.last.voice === "phone"
    && ots.last.voiceUsed === "", ots.last);
  check("통화 모드 상태의 micPaused (1.38 — 녹음을 쉬는 중), 없으면 false", ots.paused && ots.paused.micPaused === true
    && ots.last.micPaused === false && ots.first.micPaused === false, [ots.paused, ots.last]);
  check("통화 모드 상태의 partial (1.39 — 말하는 중 중간 글자)·partialOn, 없으면 빈 글·켬", ots.part && ots.part.partial === "오늘 주식"
    && ots.part.partialOn === true && ots.last.partial === "" && ots.last.partialOn === true, [ots.part, ots.last]);
  check("통화 모드 상태의 partialSrc·partialFirstMs·partialMs·previewNote (1.40 — 폰 안 인식)·sttGarbled (1.41)·finalSrc·finalReason (1.42), 없으면 빈 글·0",
    ots.phone && ots.phone.partialSrc === "phone" && ots.phone.partialFirstMs === 420 && ots.phone.partialMs === 0
    && ots.last.partialSrc === "" && ots.last.partialFirstMs === 0 && ots.last.previewNote === ""
    && ots.phone.sttGarbled === 2 && ots.last.sttGarbled === 0 && ots.phone.finalSrc === "phone"
    && ots.phone.finalReason === "phone_primary" && ots.last.finalSrc === "" && ots.last.finalReason === "", [ots.phone, ots.last]);
  check("통화 모드 상태의 endSilenceMs·mergedSegments·countdownSec·endBy (1.43 — 말끝 3초 기다리기), 없으면 0·빈 글",
    ots.wait && ots.wait.endSilenceMs === 3000 && ots.wait.mergedSegments === 2 && ots.wait.countdownSec === 2 && ots.wait.endBy === "word"
    && ots.last.endSilenceMs === 0 && ots.last.mergedSegments === 0 && ots.last.countdownSec === 0 && ots.last.endBy === "", [ots.wait, ots.last]);
  check("통화 모드 상태의 mergedLengths (1.44 — 폰 인식 조각별 글자 수, 글은 없이), 없으면 빈 글",
    ots.wait && ots.wait.mergedLengths === "11,5,6" && ots.last.mergedLengths === "", [ots.wait, ots.last]);
  check("통화 모드 상태의 noiseFx·ns·agc·fxAvail·wakeLock·routedMic·micFallback·micSwitches·btDrops·btGaps·btClicks·btDropsTotal (1.45 — 주머니 속 잡음), 없으면 빈 글·false·0",
    ots.noise && ots.noise.noiseFx === "both" && ots.noise.ns === true && ots.noise.agc === true && ots.noise.fxAvail === "ns,agc,aec"
    && ots.noise.wakeLock === true && ots.noise.routedMic === "bluetooth:Galaxy Buds4 Pro" && ots.noise.micFallback === false
    && ots.noise.micSwitches === 1 && ots.noise.btDrops === 3 && ots.noise.btGaps === 1 && ots.noise.btClicks === 2
    && ots.noise.btDropsTotal === 7 && ots.last.noiseFx === "" && ots.last.ns === false && ots.last.agc === false
    && ots.last.wakeLock === false && ots.last.routedMic === "" && ots.last.btDrops === 0 && ots.last.btDropsTotal === 0,
    [ots.noise, ots.last]);

  // 바로 보내기 (1.43): window.urlappCallSendNow — 듣는 중인 말을 3초 기다리지 않고
  const snd = await page.evaluate(() => {
    const before = window.__calls.length;
    const out = { kind: typeof window.urlappCallSendNow };
    out.sent = window.urlappCallSendNow();
    window.__sendAnswer = '{"ok":true,"sent":false,"call":true,"phase":"listening"}';
    out.idle = window.urlappCallSendNow();
    window.__sendAnswer = "고장";
    out.bad = window.urlappCallSendNow();
    delete window.__sendAnswer;
    out.calls = window.__calls.slice(before).map((c) => [c.name, c.tokenOk]);
    return out;
  });
  check("바로 보내기: urlappCallSendNow 가 토큰과 함께 앱에 요청하고 바로 객체로 답함 (듣는 중이 아니면 sent:false, 이상한 답이면 ok:false)",
    snd.kind === "function" && snd.sent.ok && snd.sent.sent && snd.sent.call && snd.sent.phase === "thinking"
    && snd.idle.ok && !snd.idle.sent && snd.idle.phase === "listening" && snd.bad.ok === false && snd.bad.sent === false
    && JSON.stringify(snd.calls) === JSON.stringify([["callSendNow", true], ["callSendNow", true], ["callSendNow", true]]), snd);

  // 이어폰 마이크 기능이 없는 앱(btMicBuilt=false)·옛 앱(btMic 없음)에는 urlappBluetoothMic 을 만들지 않는다
  const nob = await browser.newPage();
  await nob.setContent("<!doctype html><html lang='ko-KR'><body>x</body></html>");
  const noKinds = [];
  for (const bridge of [{ btMic: () => {}, btMicBuilt: () => false }, {}]) {
    await nob.evaluate((b) => {
      delete window.__urlappSpeech; delete window.urlappBluetoothMic; delete window.urlappCallMode; delete window.urlappStopSpeak;
      delete window.urlappOpenTtsSettings; delete window.urlappCallSendNow;
      window.UrlAppSpeech = Object.assign({ listen() {}, stop() {}, abort() {}, speak() {}, cancelSpeak() {} },
        b.btMic ? { btMic() {}, btMicBuilt() { return false; }, callMode() {}, callModeBuilt() { return false; } } : {});
    }, { btMic: !!bridge.btMic });
    await nob.evaluate(SHIM.replace('"__URLAPP_TOKEN__"', JSON.stringify(TOKEN)));
    noKinds.push(await nob.evaluate(() => typeof window.urlappBluetoothMic + "/" + typeof window.urlappCallMode + "/" + typeof window.urlappTtsVolume
      + "/" + typeof window.urlappStopSpeak + "/" + typeof window.urlappOpenTtsSettings + "/" + typeof window.urlappCallSendNow));
  }
  await nob.close();
  check("이어폰 마이크·통화 모드: 기능이 없는 앱·옛 앱에는 urlappBluetoothMic·urlappCallMode 가 없음 (옛 앱엔 urlappTtsVolume 도 없음)",
    JSON.stringify(noKinds) === JSON.stringify(["undefined/undefined/undefined/undefined/undefined/undefined",
      "undefined/undefined/undefined/undefined/undefined/undefined"]), noKinds);
  const sig = /@JavascriptInterface\s+public void listen\(String token, String lang, boolean partial, boolean continuous\)/.test(MAIN)
    && /voice\(\)\.listen\(lang, partial, !continuous, continuous,/.test(MAIN)
    && /public boolean btMicBuilt\(String token\)/.test(MAIN) && /public void btMic\(String token, String id, String mode\)/.test(MAIN)
    && /public boolean callModeBuilt\(String token\)/.test(MAIN) && /public void callMode\(String token, String id, String mode\)/.test(MAIN)
    && /st\.put\("type", "call-mode"\)/.test(MAIN)
    && /public double ttsVolume\(String token, double v\)/.test(MAIN)
    && /public String stopSpeak\(String token\)/.test(MAIN) && /CallService\.cutSpeech\("web"\)/.test(MAIN)
    && /public boolean openTtsSettings\(String token\)/.test(MAIN) && /Voice\.openTtsSettings\(MainActivity\.this\)/.test(MAIN)
    && /public String callSendNow\(String token\)/.test(MAIN) && /CallService\.sendNow\(\)/.test(MAIN);
  check("앱 쪽(MainActivity) 통로가 같은 모양: listen(토큰, 언어, 중간 결과, continuous) — 한 마디 듣기만 이어폰, btMic·btMicBuilt, callMode·callModeBuilt", sig, "");

  // 읽어 주기
  const tts = await page.evaluate(() => {
    window.__calls.length = 0;
    const log = [];
    const u = new SpeechSynthesisUtterance("회의는 두 시예요");
    u.lang = "ko-KR";
    u.rate = 1.2;
    u.onstart = () => log.push("start:" + speechSynthesis.speaking);
    u.onend = (e) => log.push("end:" + speechSynthesis.speaking + ":" + (e.utterance === u));
    speechSynthesis.speak(u);
    const c = window.__calls[0];
    window.__urlappSpeechEvent({ type: "tts-start", id: c.args[0] });
    window.__urlappSpeechEvent({ type: "tts-end", id: c.args[0] });
    const u2 = new SpeechSynthesisUtterance("긴 답");
    u2.onerror = (e) => log.push("error:" + e.error);
    speechSynthesis.speak(u2);
    speechSynthesis.cancel();
    window.__urlappSpeechEvent({ type: "tts-error", id: window.__calls[1].args[0], error: "interrupted" });
    return { log, calls: window.__calls.map((x) => [x.name, x.tokenOk].concat(x.args.slice(1)
      .map((v) => (typeof v === "number" ? Math.round(v * 100) / 100 : v)))), voices: speechSynthesis.getVoices().length };
  });
  check("읽어 주기: 글·언어·속도를 폰에 넘김", JSON.stringify(tts.calls[0]) === JSON.stringify(["speak", true, "회의는 두 시예요", "ko-KR", 1.2, 1]), tts.calls);
  check("읽어 주기: start(말하는 중) → end(끝) 처리기", JSON.stringify(tts.log.slice(0, 2)) === JSON.stringify(["start:true", "end:false:true"]), tts.log);
  check("읽어 주기: cancel 은 폰에 멈춤 요청, 읽던 것은 error(interrupted)", tts.calls[2] && tts.calls[2][0] === "cancelSpeak"
    && tts.log[2] === "error:interrupted" && tts.voices === 1, tts);

  // MainActivity.askSite: 사이트의 urlappAsk 를 불러 답을 통로로 돌려준다
  const asks = await page.evaluate(async (scripts) => {
    window.__calls.length = 0;
    let n = 0;
    window.urlappAsk = async (q) => {
      n++;
      if (q === "글") return "오늘 일정은 두 개예요";
      if (q === "객체") return { text: "할 일 3개" };
      throw new Error("x");
    };
    for (const s of scripts) eval(s);
    await new Promise((r) => setTimeout(r, 50));
    return { n, calls: window.__calls.map((c) => [c.name, c.tokenOk].concat(c.args)) };
  }, [askScript("글", "q1"), askScript("객체", "q2"), askScript("오류", "q3")]);
  check("urlappAsk: 글·{text} 답은 그대로, 오류면 ok=false", asks.n === 3 && JSON.stringify(asks.calls) === JSON.stringify([
    ["answer", true, "q1", "오늘 일정은 두 개예요", true], ["answer", true, "q2", "할 일 3개", true], ["answer", true, "q3", "", false]]), asks);

  // VoiceActivity.askJs: 대화 창 — 객체 답의 card·open 을 덧붙여 넘긴다 (빅스비처럼 카드)
  const vasks = await page.evaluate(async (scripts) => {
    window.__calls.length = 0;
    window.urlappAsk = async (q) => {
      if (q === "글") return "그냥 글";
      if (q === "날씨") return { text: "맑아요", card: { path: "/urlapp-card/weather", height: 300 } };
      if (q === "원격") return { text: "", open: "/remote2" };
      if (q === "이상") return { text: "x", card: { path: "/a", toJSON() { throw new Error("no"); } } };
      throw new Error("x");
    };
    for (const s of scripts) eval(s);
    await new Promise((r) => setTimeout(r, 50));
    return window.__calls.map((c) => [c.name, c.tokenOk].concat(c.args));
  }, [voiceAskScript("글", "v1"), voiceAskScript("날씨", "v2"), voiceAskScript("원격", "v3"),
    voiceAskScript("이상", "v4"), voiceAskScript("오류", "v5")]);
  check("대화 창 urlappAsk: 글이면 덧붙임 없음, card·open 은 JSON 으로, 직렬화 실패·오류도 안전",
    JSON.stringify(vasks) === JSON.stringify([
      ["answer2", true, "v1", "그냥 글", true, ""],
      ["answer2", true, "v2", "맑아요", true, JSON.stringify({ card: { path: "/urlapp-card/weather", height: 300 }, open: null })],
      ["answer2", true, "v3", "", true, JSON.stringify({ card: null, open: "/remote2" })],
      ["answer2", true, "v4", "x", true, ""],
      ["answer2", true, "v5", "", false, ""]]), vasks);

  // 같은 대화 표시: 대화 창·워치 질문 모두 urlappAsk(질문, {session}) 으로 넘기고, 표시가 없으면 두 번째 인자가 없음 (옛 사이트는 무시해도 그대로)
  const sess = await page.evaluate(async (scripts) => {
    window.__calls.length = 0;
    window.__args = [];
    window.urlappAsk = async function () { window.__args.push([...arguments]); return "ok"; };
    for (const s of scripts) eval(s);
    await new Promise((r) => setTimeout(r, 50));
    return window.__args;
  }, [voiceAskScript("창", "s1", "abcd1234abcd1234"), voiceAskScript("창2", "s2", ""),
    watchAskScript("워치", "abcd1234abcd1234"), watchAskScript("워치2", "")]);
  check("같은 대화 표시: 대화 창·워치가 urlappAsk(질문, {session}) 으로 넘기고, 표시가 비면 질문만",
    JSON.stringify(sess) === JSON.stringify([["창", { session: "abcd1234abcd1234" }], ["창2", undefined],
      ["워치", { session: "abcd1234abcd1234" }], ["워치2", undefined]]), sess); // undefined 는 JSON 으로 null — 표시가 없으면 두 번째 인자가 undefined
  const wcalls = await page.evaluate(() => window.__calls.map((c) => [c.name, c.tokenOk].concat(c.args)));
  check("워치 질문의 답은 그대로 UrlAppAsk 로 (워치 스크립트가 깨지지 않음)", Array.isArray(wcalls), wcalls);

  // 시작 탭 (--start-tab): 글자가 정확히 같은 '보이는' 단추만, 늦게 나타나도(로그인 뒤 등) 기다렸다 한 번, 같은 화면에선 다시 안 누름
  const tp = await browser.newPage();
  await tp.setContent("<!doctype html><html><body><span>변동지출</span><button style='display:none' onclick='window.__c.push(\"hidden\")'>변동지출</button>"
    + "<button onclick='window.__c.push(\"side\")'>변동지출 관리</button><div id='nav'></div></body></html>");
  const tabs = await tp.evaluate(async (scripts) => {
    window.__c = [];
    setTimeout(() => { document.getElementById("nav").innerHTML =
      "<button onclick='window.__c.push(\"nav\")'><svg width='4' height='4'></svg><span>변동 지출</span></button>"; }, 700);
    eval(scripts[0]);
    await new Promise((r) => setTimeout(r, 1600));
    const first = window.__c.slice();
    eval(scripts[1]); // 같은 화면에서 또 불려도 (again=false) 누르지 않음
    await new Promise((r) => setTimeout(r, 600));
    const second = window.__c.slice();
    eval(scripts[2]); // 오래 나가 있다 돌아옴 (again=true) → 다시 누름
    await new Promise((r) => setTimeout(r, 600));
    window.__c2 = window.__c.slice();
    window.__c = [];
    eval(scripts[3]); // 폰 글자가 없고 태블릿 글자만 있을 때는 그것
    await new Promise((r) => setTimeout(r, 600));
    return { first, second, third: window.__c2, alt: window.__c.slice() };
  }, [startTabScript(["변동지출"], false), startTabScript(["변동지출"], false), startTabScript(["변동지출"], true),
    startTabScript(["없는탭", "변동지출 관리"], true)]);
  check("시작 탭: 늦게 나타난 보이는 단추를 한 번만 누름 (숨은 단추·글자만 있는 곳·'변동지출 관리'는 안 누름)",
    JSON.stringify(tabs.first) === JSON.stringify(["nav"]) && JSON.stringify(tabs.second) === JSON.stringify(["nav"]), tabs);
  check("시작 탭: 오래 나가 있다 돌아오면 다시 누르고, 여러 글자 중 있는 것을 누름",
    JSON.stringify(tabs.third) === JSON.stringify(["nav", "nav"]) && JSON.stringify(tabs.alt) === JSON.stringify(["side"]), tabs);
  await tp.close();

  // 알림 도우미 (notify.js): 웹 알림 → 폰 알림
  const np = await browser.newPage();
  await np.route("https://jarvis.test/**", (r) => r.fulfill({ status: 200, contentType: "text/html",
    body: "<!doctype html><html><body>jarvis</body></html>" }));
  await np.goto("https://jarvis.test/");
  await np.evaluate((tok) => {
    window.__n = [];
    window.__perm = "default";
    window.UrlAppNotify = {
      permission: (t) => (t === tok ? window.__perm : "denied"),
      request: (t) => window.__n.push(["request", t === tok]),
      show: (t, title, body, tag, p) => { window.__n.push(["show", t === tok, title, body, tag, p]); return "w:" + (tag || "x"); },
      close: (t, key) => window.__n.push(["close", t === tok, key]),
    };
  }, TOKEN);
  await np.evaluate(NOTIFY.replace('"__URLAPP_TOKEN__"', JSON.stringify(TOKEN)));
  const n1 = await np.evaluate(async () => {
    const before = Notification.permission;
    const p = Notification.requestPermission();
    window.__perm = "granted";
    window.__urlappNotifyPermission("granted");
    const got = await p;
    return { before, got, calls: window.__n.slice() };
  });
  check("알림: 권한 묻기는 폰에 요청하고 결과를 돌려줌", n1.before === "default" && n1.got === "granted"
    && JSON.stringify(n1.calls) === JSON.stringify([["request", true]]), n1);
  const n2 = await np.evaluate(async () => {
    window.__n.length = 0;
    const ev = [];
    const a = new Notification("작업 끝", { body: "블로그 글 작성 완료", tag: "t1", data: { url: location.origin + "/tasks/1?x=1" } });
    a.onshow = () => ev.push("show");
    const b = new Notification("다른 곳", { data: { url: "https://evil.example/x" } });
    await new Promise((r) => setTimeout(r, 20));
    a.close();
    window.__perm = "denied";
    const c = new Notification("막힘");
    c.onerror = () => ev.push("error");
    await new Promise((r) => setTimeout(r, 20));
    return { ev, calls: window.__n.slice(), perm: Notification.permission };
  });
  check("알림: 제목·내용·태그·같은 사이트 경로로 폰 알림, 다른 사이트 주소는 경로 없음, close, 권한 없으면 error",
    JSON.stringify(n2.calls) === JSON.stringify([["show", true, "작업 끝", "블로그 글 작성 완료", "t1", "/tasks/1?x=1"],
      ["show", true, "다른 곳", "", "", ""], ["close", true, "w:t1"]]) && JSON.stringify(n2.ev) === JSON.stringify(["show", "error"])
      && n2.perm === "denied", n2);

  // 1.47 문서 시작 스크립트: 사이트가 페이지를 읽을 때 한 번만 음성 기능을 확인해도(자비스) 도우미가 먼저 들어가 있다
  {
    const fake = (tok) => {
      window.__dsCalls = [];
      window.UrlAppSpeech = { listen: (t) => window.__dsCalls.push(["listen", t === tok]), stop() {}, abort() {}, speak() {}, cancelSpeak() {},
        answer() {}, answer2() {}, btMic() {}, btMicBuilt: () => false, callMode() {}, callModeBuilt: () => false };
    };
    const wrapped = docStartScript(["jarvis.test"], [SHIM.replace('"__URLAPP_TOKEN__"', JSON.stringify(TOKEN))]);
    const siteHtml = "<!doctype html><html><head><script>window.__cap={sr:typeof (window.SpeechRecognition||window.webkitSpeechRecognition),"
      + "tts:('speechSynthesis' in window)&&typeof speechSynthesis.speak,info:window.urlappSpeechInfo&&window.urlappSpeechInfo()};"
      + "window.__ready=0;addEventListener('urlappspeechready',function(){window.__ready++;});</script></head>"
      + "<body><iframe src='/frame'></iframe></body></html>";
    const ds = await browser.newPage();
    await ds.route("https://jarvis.test/**", (r) => r.fulfill({ status: 200, contentType: "text/html",
      body: r.request().url().endsWith("/frame") ? "<!doctype html><html><body>frame</body></html>" : siteHtml }));
    await ds.addInitScript(fake, TOKEN);
    await ds.addInitScript(wrapped);
    await ds.goto("https://jarvis.test/");
    await ds.waitForTimeout(100);
    const cap = await ds.evaluate(() => ({ cap: window.__cap, ready: window.__ready,
      frame: !!(document.querySelector("iframe").contentWindow.__urlappSpeech) }));
    check("문서 시작 스크립트: 사이트 첫 스크립트가 이미 음성 인식·읽어 주기를 본다 (via start, early), iframe 에는 안 넣음",
      cap.cap.sr === "function" && cap.cap.tts === "function" && cap.cap.info && cap.cap.info.via === "start"
        && cap.cap.info.early === true && cap.cap.info.readyState === "loading" && cap.ready === 0 && cap.frame === false, cap);
    const late = await ds.evaluate(() => { const r = new window.webkitSpeechRecognition(); r.start(); return window.__dsCalls.slice(); });
    check("문서 시작 스크립트의 도우미도 토큰으로 앱을 부른다", JSON.stringify(late) === JSON.stringify([["listen", true]]), late);
    await ds.close();
    const other = await browser.newPage();
    await other.route("https://evil.test/**", (r) => r.fulfill({ status: 200, contentType: "text/html", body: siteHtml }));
    await other.addInitScript(fake, TOKEN);
    await other.addInitScript(wrapped);
    await other.goto("https://evil.test/");
    const o = await other.evaluate(() => ({ cap: window.__cap, has: !!window.__urlappSpeech }));
    check("문서 시작 스크립트: 다른 사이트에는 넣지 않음", o.has === false && !o.cap.info, o); // (크로미움은 자체 음성 기능이 있어 sr 은 그대로)
    await other.close();
    // 나중에 들어가면(예전 방식) 사이트는 이미 '없음'으로 봤다 — 그때는 urlappspeechready 이벤트로 알린다
    const lp = await browser.newPage();
    await lp.route("https://jarvis.test/**", (r) => r.fulfill({ status: 200, contentType: "text/html", body: siteHtml }));
    await lp.addInitScript(fake, TOKEN);
    await lp.goto("https://jarvis.test/");
    await lp.evaluate(SHIM.replace('"__URLAPP_TOKEN__"', JSON.stringify(TOKEN)));
    const l = await lp.evaluate(() => ({ cap: window.__cap, ready: window.__ready, info: window.urlappSpeechInfo() }));
    check("나중에 들어가면 via page·early false 이고 urlappspeechready 를 한 번 보냄",
      !l.cap.info && l.ready === 1 && l.info.via === "page" && l.info.early === false, l);
    await lp.close();
  }

  // 1.49 위치 도우미 (urlapp-location.js): 가짜 UrlAppLocation 이 앱처럼 __urlappLocationDone 으로 답한다
  {
    const lc = await browser.newPage();
    await lc.setContent("<!doctype html><html lang='ko-KR'><body>loc</body></html>");
    const before = await lc.evaluate(() => typeof window.urlappGetLocation);
    await lc.evaluate(LOCATION.replace('"__URLAPP_TOKEN__"', JSON.stringify(TOKEN)));
    const noBridge = await lc.evaluate(() => typeof window.urlappGetLocation);
    const r = await lc.evaluate(async (args) => {
      const [code, TOKEN] = args;
      window.__lcalls = [];
      window.UrlAppLocation = {
        state(t) { return t === TOKEN ? JSON.stringify({ permission: "granted", enabled: true }) : "{}"; },
        get(t, id, ms) {
          window.__lcalls.push([t === TOKEN, id, ms]);
          if (ms === 2000) return; // 앱이 답하지 않음 → JS 시간 제한
          if (ms === 3000) throw new Error("bridge gone");
          setTimeout(() => window.__urlappLocationDone(id, ms === 8000
            ? { lat: 37.497951, lon: 127.02762, accuracy: 25, age: 1200, provider: "fused" } : { error: "permission" }), 10);
        },
      };
      delete window.__urlappLocation;
      (0, eval)(code);
      const out = {};
      out.kind = typeof window.urlappGetLocation + "/" + typeof window.urlappLocationState;
      out.state = window.urlappLocationState();
      out.fix = await window.urlappGetLocation();
      out.denied = await window.urlappGetLocation(5000);
      out.thrown = await window.urlappGetLocation(3000);
      const t0 = Date.now();
      const realTimeout = window.setTimeout;
      window.setTimeout = (fn, ms) => realTimeout(fn, ms > 20000 ? 30 : ms); // 기다림 줄이기
      out.timeout = await window.urlappGetLocation(2000);
      window.setTimeout = realTimeout;
      out.waitMs = Date.now() - t0;
      window.__urlappLocationDone("l999", { lat: 1, lon: 2 }); // 모르는 번호는 무시
      out.calls = window.__lcalls;
      return out;
    }, [LOCATION.replace('"__URLAPP_TOKEN__"', JSON.stringify(TOKEN)), TOKEN]);
    await lc.close();
    check("위치 도우미: 앱 다리가 없으면 아무것도 안 만듦, 있으면 urlappGetLocation·urlappLocationState",
      before === "undefined" && noBridge === "undefined" && r.kind === "function/function"
      && r.state.permission === "granted" && r.state.enabled === true, { before, noBridge, r });
    check("위치 도우미: 한 번 재기 {lat, lon, accuracy} (기본 8초), 거절은 {error:permission}, 다리 오류는 unavailable, 답 없으면 timeout",
      r.fix.lat === 37.497951 && r.fix.lon === 127.02762 && r.fix.accuracy === 25 && r.denied.error === "permission"
      && r.thrown.error === "unavailable" && r.timeout.error === "timeout"
      && r.calls.length === 4 && r.calls.every((c) => c[0] === true && /^l\d+$/.test(c[1]))
      && JSON.stringify(r.calls.map((c) => c[2])) === "[8000,5000,3000,2000]", r);
    const javaOk = /addJavascriptInterface\(new LocationBridge\(\), "UrlAppLocation"\)/.test(MAIN)
      && /public void get\(String token, String id, int timeoutMs\)/.test(MAIN) && /public String state\(String token\)/.test(MAIN)
      && /window\.__urlappLocationDone\(/.test(MAIN) && /setGeolocationEnabled\(locationOn\)/.test(MAIN)
      && /onGeolocationPermissionsShowPrompt/.test(MAIN) && /isOwnHost\(o\.getHost\(\)\)/.test(MAIN)
      && /cb\.invoke\(origin, false, false\)/.test(MAIN) && !/ACCESS_BACKGROUND_LOCATION/.test(MAIN);
    check("위치: 앱 쪽 이름·자기 사이트만 허락·기억하지 않음(retain false)·뒤에서 재는 권한 없음", javaOk, "");
  }

  await browser.close();
  const ok = results.filter(Boolean).length;
  console.log(`speech 시험: ${ok}개 통과, ${results.length - ok}개 실패`);
  process.exit(results.length === ok ? 0 : 1);
})().catch((e) => { console.error(e); process.exit(1); });
