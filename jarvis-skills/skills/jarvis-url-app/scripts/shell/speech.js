// URL 앱의 음성 도우미 (--mic 로 만든 앱만). 앱의 웹 화면(WebView)에는 웹 음성 기능이 없거나 동작하지 않아서,
// SpeechRecognition·webkitSpeechRecognition·speechSynthesis·SpeechSynthesisUtterance 를 안드로이드의 음성 인식·읽어 주기로
// 바꿔 넣는다 → 크롬용으로 만든 사이트의 음성 기능이 앱에서도 그대로 돈다. 앱이 자기 사이트의 맨 위 화면에만 넣고,
// 앱과의 통신(window.UrlAppSpeech)은 실행할 때마다 새로 만드는 토큰이 있어야 한다.
// 사이트는 음성 기능을 쓸 때(누를 때) window.SpeechRecognition || window.webkitSpeechRecognition 을 확인해야 한다
// (페이지를 처음 읽을 때 한 번만 확인하면, 이 도우미가 들어가기 전이라 '지원 안 함'으로 볼 수 있다).
// 이어폰 통화 마이크(--bt-mic 앱): 설정 창에서 켰을 때만(1.34 부터 기본 끔) continuous=false 인 듣기(대화 한 마디)를 블루투스 이어폰 마이크로 듣는다
// (continuous=true 는 이어폰을 통화용으로 바꾸지 않는다 — 사이트가 urlappBluetoothMic 으로 잡아 두면 그 동안 그대로). 계속 듣기(1.35)는
// 앱이 한 문장이 끝나도 같은 인식기로 바로 다시 듣고(결과만 이어서, end 없음) 중간 결과를 받으면 말 사이 무음 5초까지 기다린다.
// 사이트가 직접 잡고 놓으려면
// window.urlappBluetoothMic(true|false) → Promise<{on, starting, device, reason, message, enabled, held}> (인자 없이 부르면 지금 상태),
// 붙거나 끊기면 window 에 "urlappbluetoothmic" 이벤트(detail = 같은 모양). 서버 녹음(getUserMedia) 전에 await 하고, 끝나면 false.
// 이어폰 통화 모드(--call-mode 앱): 앱이 직접 이어폰 마이크로 녹음해 사이트의 /api/stt 로 글로 바꾸고 /api/urlapp/ask 로 묻고 이어폰으로 읽어 준다
// (화면이 꺼져도·주머니에서도). window.urlappCallMode(true|false) → Promise<{on, phase, mic, micType, since, heard, answer, reason, message}>
// (인자 없이 부르면 지금 상태), 바뀔 때마다 window 에 "urlappcallmode" 이벤트(detail = 같은 모양). 켜져 있는 동안 사이트는 마이크를 열지 않는다.
// 말하기 볼륨(1.33): window.urlappTtsVolume(0.1~1.0) → 저장한 값(숫자, 바로 돌려줌), 인자 없이 부르면 지금 값. 앱의 읽어 주기
// (speechSynthesis·대화 창·이어폰 통화) 크기만 바꾸고 폰의 시스템 볼륨은 그대로 둔다. 기본 0.7. 1~100 을 주면 퍼센트로 본다.
// 말 끊기(1.36): window.urlappStopSpeak() → {ok, stopped, call, phase} (바로 돌려줌). 이어폰 통화 모드면 통화·이어폰 길은 그대로 두고
// 읽던 말만 끊고 바로 듣기로(phase "listening"), 아니면 speechSynthesis 읽기만 멈춘다. 통화 모드 상태에는 bargeIn(말로 끼어들기 켬)·
// aec(에코 제거 on|off|none)·interrupt(마지막으로 끊은 방법 voice|button|web|sco)·interruptedAt 도 온다.
// 목소리(1.37): 앱의 읽어 주기는 삼성·구글 고음질 한국어 목소리(여성 톤 우선)를 먼저 고른다. window.urlappOpenTtsSettings() → true|false
// (폰의 글자 읽어주기 설정 화면 — 고음질 목소리 데이터 받기). 통화 모드 상태의 voice(설정: phone|edge)·voiceUsed(마지막으로 읽은 목소리).
// 1.38: 통화 모드 상태의 micPaused — 끼어들 수 없는 말을 읽는 동안 녹음을 쉬는 중이면 true.
// 1.39: partial — 말하는 중(hearing) 중간 인식 글자(/api/stt/partial, 1.3초마다), 말이 끝나면 "". partialOn — 설정 스위치.
// 1.40: partial 을 폰 안 인식이 만들 수 있다 (거의 바로·자주 바뀜 — 안 되면 1.39 의 PC 중간 인식). partialSrc — 이번 통화의
//       글자 출처 "phone"·"pc", partialFirstMs — 마지막 말의 '말 시작 → 첫 글자'(ms), partialMs — PC 중간 인식 왕복(ms, 폰이면 0),
//       previewNote — 폰 인식을 못 쓴 이유 코드(sdk·unavailable·no-korean·mic-taken·not-reading·no-partials·off, 없으면 "").
// 1.41: sttGarbled — 이번 통화에서 최종 인식 글이 깨져(�)·폰 인식과 마이크가 겹쳐 자비스에 보내지 않고 다시 물은 횟수.
// 1.42: finalSrc — 마지막 말을 자비스에 보낸 글의 출처 "phone"(폰 인식 글)·"server"(PC /api/stt), 보내지 않았으면 "".
//       finalReason — phone_primary(폰 글 3글자 이상)·server_ok·server_low_confidence·server_garbled·server_empty_phone·
//       server_failed_phone(폰 글로 대신)·server_low_confidence_stop·server_low_confidence_used·reask_garbled·reask_low_confidence
//       (다시 물음)·server_empty(소음 — 조용히 다시 들음).
// 1.43: 말 끝으로 보는 조용한 시간 endSilenceMs(기본 3000 — 앱 설정 창 1.5~5초). 그 사이 쉬었다 이어 말하면 한 말로 이어 붙인다
//       (mergedSegments — 이번(마지막) 말의 조각 수, 쉬지 않았으면 1). countdownSec — 듣는 중 말 뒤 0.5초 넘게 조용하면 보내기까지
//       남은 초 3·2·1 (아니면 0). endBy — 마지막 말이 끝난 방법 silence(조용해서)·word(말 끝 '보내'·'전송')·button(보내기)·max(30초).
//       window.urlappCallSendNow() → {ok, sent, call, phase} (바로 돌려줌): 듣는 중인 말을 기다리지 않고 바로 보낸다
//       (듣는 중이 아니면 sent=false). 말 끝 '보내'·'전송'(앞 낱말이 보낼 것·받을 사람·이어진 일이면 제외)도 그 낱말을 떼고 바로 보낸다.
// 1.44: mergedLengths — 폰 인식 조각별 글자 수 "12,18,24" (글은 없이, 폰 인식을 안 쓴 말이면 ""). 쉼 뒤 엔진이 중간 글을 새로 써도
//       partial·보내는 글은 늘 앞 조각 + 지금 조각.
// 1.45: 주머니 속 잡음 — noiseFx(앱 설정 both·ns·off)·ns·agc(잡음 억제·자동 음량이 실제로 붙었나)·fxAvail("ns,agc,aec" 폰이 가진 것)·
//       wakeLock(CPU 깨우기를 잡고 있나)·routedMic(OS 가 실제로 녹음에 배정한 장치 "bluetooth:제품명"·"phone")·micFallback(이어폰으로 듣기로
//       했는데 폰 마이크로 떨어짐)·micSwitches(통화 중 바뀐 횟수)·btDrops(이 말 또는 마지막 말의 소리 끊김·튐 — 짐작한 수)·btGaps·btClicks·
//       btDropsTotal(통화 전체).
// 1.47: 이 도우미는 이제 문서가 만들어지자마자(사이트 스크립트보다 먼저) 들어간다 (안 되는 옛 WebView 는 예전처럼 나중에).
//       window.urlappSpeechInfo() → {early, via, readyState}: via "start"(문서 시작에 들어감)·"page"(나중에), early — 사이트의 첫 스크립트보다
//       먼저였을 가능성이 높은지. 나중에 들어갔으면(early=false) 그때 window 에 "urlappspeechready" 이벤트 — 사이트는 그때 음성 기능을 다시 확인.
//       앱이 뒤에 있다가 돌아오면 window 에 "urlappresume" 이벤트 (화면이 다시 보인 뒤 약 1.5초).
// 1.48: 통화 모드를 1.44 기준점으로 (잡음 억제 기본 끔 — noiseFx "off"). previewNote 에 진단이 붙는다: "no-partials[busy8x3;silent=0;rec=2]"
//       (폰 인식 오류 이름·번호·횟수, 글 없던 2초 넘는 말 수, 폰 전체 녹음 수), 지난 통화 때문에 쉬는 중이면 "blocked:" 를 앞에.
//       previewErrs — 이번 통화의 폰 인식 오류 수 "busy8x2,no-match7x1" (그만두기 전에도). 통화 모드 동안은 앱이 이 도우미의 듣기를
//       받지 않는다 (audio-capture + 통화 상태를 같이 보냄 — 호출어 듣기는 통화가 끝난 뒤에), 돌아올 때 urlappresume 도 보내지 않는다.
// 1.49 (--location 앱): 통화 질문에 '얼마나 걸'·'어떻게 가'·'길찾'·'경로'·'주변'·'근처'·'여기'·'있는 곳'·'날씨' 가 있고 위치 권한이 있으면
//       POST /api/urlapp/ask 에 geo {lat, lon, accuracy} 를 붙인다 (90초 안의 위치, 없으면 4초 동안 한 번). 상태의 geo 는 마지막 질문의
//       결과 "sent:25m"·"stale:120m"·"permission"·"timeout"…(안 붙였으면 ""). 사이트의 한 번 재기는 window.urlappGetLocation (urlapp-location.js).
(function (token) {
  "use strict";
  var B = window.UrlAppSpeech;
  if (!B || window.__urlappSpeech) return;
  window.__urlappSpeech = true;
  var installedAt = String(document.readyState || ""); // 1.47: "loading" 이면 문서를 읽는 중에 들어갔다
  var via = window.__urlappSpeechVia === "start" ? "start" : "page";

  var active = null; // 지금 듣는 SpeechRecognition
  var utter = {};    // 읽는 중·기다리는 것: id → utterance
  var queue = 0;
  var seq = 0;

  function fire(target, type, props) {
    var ev = new Event(type);
    if (props) {
      Object.keys(props).forEach(function (k) {
        try { Object.defineProperty(ev, k, { value: props[k], enumerable: true }); } catch (e) { /* 이미 있는 이름 */ }
      });
    }
    target.dispatchEvent(ev);
  }
  // 우리가 만든 객체의 onxxx 처리기: addEventListener 로 이어 둔다 (dispatchEvent 한 번으로 둘 다 불린다)
  function handlers(obj, types) {
    types.forEach(function (t) {
      obj["on" + t] = null;
      obj.addEventListener(t, function (e) {
        var h = obj["on" + t];
        if (typeof h === "function") h.call(obj, e);
      });
    });
  }
  function arrayLike(items, extra) {
    var o = items.slice();
    o.item = function (i) { return this[i] || null; };
    if (extra) Object.keys(extra).forEach(function (k) { o[k] = extra[k]; });
    return o;
  }
  function pageLang() {
    return document.documentElement.lang || navigator.language || "ko-KR";
  }

  // ---------- 듣기 ----------
  class SpeechRecognitionShim extends EventTarget {
    constructor() {
      super();
      this.lang = "";
      this.continuous = false;
      this.interimResults = false;
      this.maxAlternatives = 1;
      this.grammars = null;
      handlers(this, ["start", "audiostart", "soundstart", "speechstart", "speechend", "soundend", "audioend",
        "result", "nomatch", "error", "end"]);
      this._on = false;
    }
    start() {
      if (this._on) throw new DOMException("recognition has already started", "InvalidStateError");
      if (active && active !== this) active.abort();
      active = this;
      this._on = true;
      this._started = false;
      this._stopping = false;
      this._results = [];
      this._interim = false; // 마지막 자리가 아직 중간 결과인지
      this._quiet = 0;       // continuous 에서 말이 없어 다시 들은 횟수
      this._error = null;
      B.listen(token, this.lang || pageLang(), !!this.interimResults, !!this.continuous);
    }
    stop() {
      if (!this._on) return;
      this._stopping = true;
      B.stop(token);
    }
    abort() {
      if (!this._on) return;
      this._stopping = true;
      B.abort(token);
    }
  }

  function onRecognition(ev) {
    var r = active;
    if (!r) return;
    switch (ev.type) {
      case "start":
        if (ev.mic) r.urlappMic = ev.mic; // "bluetooth" | "phone" (이번에 들은 마이크)
        if (!r._started) { r._started = true; fire(r, "start"); fire(r, "audiostart"); }
        break;
      case "speechstart":
        fire(r, "soundstart"); fire(r, "speechstart");
        break;
      case "speechend":
        fire(r, "speechend"); fire(r, "soundend");
        break;
      case "result": {
        var n = Math.max(1, r.maxAlternatives | 0);
        var alts = (ev.alts || []).filter(function (a) { return a && a.t; }).slice(0, n).map(function (a) {
          return { transcript: String(a.t), confidence: typeof a.c === "number" ? a.c : 0.9 };
        });
        if (!alts.length) {
          if (ev.final && r._interim) { r._results.pop(); r._interim = false; }
          if (ev.final) fire(r, "nomatch", { results: arrayLike(r._results), resultIndex: r._results.length });
          break;
        }
        if (!ev.final && !r.interimResults) break;
        var res = arrayLike(alts, { isFinal: !!ev.final });
        var idx;
        if (r._interim) { idx = r._results.length - 1; r._results[idx] = res; } else { idx = r._results.length; r._results.push(res); }
        r._interim = !ev.final;
        if (ev.final) r._quiet = 0;
        fire(r, "result", { results: arrayLike(r._results), resultIndex: idx });
        break;
      }
      case "error":
        r._error = ev.error || "aborted";
        // continuous 에서 잠깐 말이 없는 것은 오류로 알리지 않고 다시 듣는다 (안드로이드 음성 인식은 한 문장씩)
        if (r.continuous && !r._stopping && r._error === "no-speech" && r._quiet < 3) break;
        fire(r, "error", { error: r._error, message: ev.message || "" });
        break;
      case "end":
        if (r.continuous && !r._stopping && (!r._error || (r._error === "no-speech" && r._quiet < 3))) {
          if (r._error === "no-speech") r._quiet++;
          r._error = null;
          r._interim = false;
          B.listen(token, r.lang || pageLang(), !!r.interimResults, !!r.continuous);
          return;
        }
        r._on = false;
        if (active === r) active = null;
        if (r._started) fire(r, "audioend");
        fire(r, "end");
        break;
    }
  }

  function GrammarList() { this.length = 0; }
  GrammarList.prototype.addFromString = function () { this.length++; };
  GrammarList.prototype.addFromURI = function () { this.length++; };
  GrammarList.prototype.item = function () { return null; };

  function define(name, value) {
    try { Object.defineProperty(window, name, { value: value, configurable: true, writable: true }); } catch (e) { /* 막힘 */ }
  }
  define("SpeechRecognition", SpeechRecognitionShim);
  define("webkitSpeechRecognition", SpeechRecognitionShim);
  if (typeof window.SpeechGrammarList !== "function") define("SpeechGrammarList", GrammarList);
  if (typeof window.webkitSpeechGrammarList !== "function") define("webkitSpeechGrammarList", window.SpeechGrammarList);

  // ---------- 읽어 주기 ----------
  var Utter = window.SpeechSynthesisUtterance;
  if (typeof Utter !== "function") {
    Utter = class SpeechSynthesisUtteranceShim extends EventTarget {
      constructor(text) {
        super();
        this.text = text == null ? "" : String(text);
        this.lang = "";
        this.voice = null;
        this.volume = 1;
        this.rate = 1;
        this.pitch = 1;
        handlers(this, ["start", "end", "error", "pause", "resume", "mark", "boundary"]);
      }
    };
    define("SpeechSynthesisUtterance", Utter);
  }
  var VOICE = { name: "Android", lang: navigator.language || "ko-KR", localService: true, default: true, voiceURI: "android-tts" };
  var synth = new EventTarget();
  handlers(synth, ["voiceschanged"]);
  synth.speaking = false;
  synth.pending = false;
  synth.paused = false;
  synth.speak = function (u) {
    if (!u) return;
    var id = "u" + (++seq);
    utter[id] = u;
    queue++;
    synth.pending = queue > 1;
    var lang = u.lang || (u.voice && u.voice.lang) || pageLang();
    B.speak(token, id, String(u.text == null ? "" : u.text), String(lang), Number(u.rate) || 1, Number(u.pitch) || 1);
  };
  synth.cancel = function () { B.cancelSpeak(token); };
  if (typeof B.ttsVolume === "function") {
    define("urlappTtsVolume", function (v) {
      var n = v === undefined || v === null || v === "" ? -1 : Number(v);
      if (!(n > 0)) n = -1; // 숫자가 아니거나 0 이하면 읽기만
      var r = Number(B.ttsVolume(token, n));
      return r > 0 ? r : null;
    });
  }
  if (typeof B.stopSpeak === "function") {
    // 1.36: 자비스가 읽던 말만 바로 끊는다 (이어폰 통화 모드면 통화·이어폰 길은 그대로 두고 바로 듣기로)
    define("urlappStopSpeak", function () {
      var r = null;
      try { r = JSON.parse(String(B.stopSpeak(token) || "")); } catch (e) { r = null; }
      if (!r || typeof r !== "object") return { ok: false, stopped: false, call: false, phase: "" };
      return { ok: !!r.ok, stopped: !!r.stopped, call: !!r.call, phase: String(r.phase || "") };
    });
  }
  if (typeof B.openTtsSettings === "function") {
    // 1.37: 폰의 '글자 읽어주기(TTS) 설정' 화면을 연다 (삼성·구글 고음질 목소리 데이터 받기) — 열었으면 true
    define("urlappOpenTtsSettings", function () {
      try { return !!B.openTtsSettings(token); } catch (e) { return false; }
    });
  }
  synth.pause = function () { synth.paused = true; };
  synth.resume = function () { synth.paused = false; };
  synth.getVoices = function () { return [VOICE]; };
  define("speechSynthesis", synth);

  function onSynthesis(ev) {
    var u = utter[ev.id];
    if (!u) return;
    var base = { utterance: u, charIndex: 0, charLength: 0, elapsedTime: 0, name: "" };
    if (ev.type === "tts-start") {
      synth.speaking = true;
      fire(u, "start", base);
      return;
    }
    delete utter[ev.id];
    queue = Math.max(0, queue - 1);
    synth.pending = queue > 1;
    if (!queue) synth.speaking = false;
    if (ev.type === "tts-error") fire(u, "error", Object.assign({ error: ev.error || "synthesis-failed" }, base));
    else fire(u, "end", base);
  }

  // ---------- 이어폰 통화 마이크 (--bt-mic) ----------
  var btWait = {};
  var btSeq = 0;
  function btState(ev) {
    return { on: !!ev.on, starting: !!ev.starting, device: String(ev.device || ""), reason: String(ev.reason || ""),
      message: String(ev.message || ""), enabled: !!ev.enabled, held: !!ev.held };
  }
  function onBtMic(ev) {
    var st = btState(ev);
    var done = ev.id && btWait[ev.id];
    if (done) { delete btWait[ev.id]; done(st); return; }
    try { window.dispatchEvent(new CustomEvent("urlappbluetoothmic", { detail: st })); } catch (e) { /* 옛 브라우저 */ }
  }
  var btBuilt = false;
  try { btBuilt = typeof B.btMic === "function" && !!B.btMicBuilt(token); } catch (e) { btBuilt = false; }
  if (btBuilt) {
    define("urlappBluetoothMic", function (on) {
      var id = "b" + (++btSeq);
      var mode = on === undefined || on === null ? "state" : (on ? "on" : "off");
      return new Promise(function (resolve) {
        btWait[id] = resolve;
        setTimeout(function () { // 앱이 답하지 않으면 (붙기를 1.5초까지 기다리므로 넉넉히)
          if (btWait[id]) { delete btWait[id]; resolve({ on: false, starting: false, device: "", reason: "timeout", message: "", enabled: true, held: false }); }
        }, 5000);
        try { B.btMic(token, id, mode); } catch (e) {
          delete btWait[id];
          resolve({ on: false, starting: false, device: "", reason: "error", message: "", enabled: false, held: false });
        }
      });
    });
  }

  // ---------- 이어폰 통화 모드 (--call-mode) ----------
  var callWait = {};
  var callSeq = 0;
  function callState(ev) {
    return { on: !!ev.on, phase: String(ev.phase || "off"), mic: String(ev.mic || ""), micType: String(ev.micType || ""),
      since: Number(ev.since) || 0, heard: String(ev.heard || ""), answer: String(ev.answer || ""),
      reason: String(ev.reason || ""), message: String(ev.message || ""),
      bargeIn: ev.bargeIn !== false, aec: String(ev.aec || ""), interrupt: String(ev.interrupt || ""),
      interruptedAt: Number(ev.interruptedAt) || 0, voice: String(ev.voice || "phone"), voiceUsed: String(ev.voiceUsed || ""),
      micPaused: !!ev.micPaused, partial: String(ev.partial || ""), partialOn: ev.partialOn !== false,
      partialSrc: String(ev.partialSrc || ""), partialFirstMs: Number(ev.partialFirstMs) || 0,
      partialMs: Number(ev.partialMs) || 0, previewNote: String(ev.previewNote || ""),
      sttGarbled: Number(ev.sttGarbled) || 0, finalSrc: String(ev.finalSrc || ""), finalReason: String(ev.finalReason || ""),
      endSilenceMs: Number(ev.endSilenceMs) || 0, mergedSegments: Number(ev.mergedSegments) || 0,
      countdownSec: Number(ev.countdownSec) || 0, endBy: String(ev.endBy || ""), mergedLengths: String(ev.mergedLengths || ""),
      noiseFx: String(ev.noiseFx || ""), ns: !!ev.ns, agc: !!ev.agc, fxAvail: String(ev.fxAvail || ""), wakeLock: !!ev.wakeLock,
      routedMic: String(ev.routedMic || ""), micFallback: !!ev.micFallback, micSwitches: Number(ev.micSwitches) || 0,
      btDrops: Number(ev.btDrops) || 0, btGaps: Number(ev.btGaps) || 0, btClicks: Number(ev.btClicks) || 0,
      btDropsTotal: Number(ev.btDropsTotal) || 0, previewErrs: String(ev.previewErrs || ""), geo: String(ev.geo || "") };
  }
  function onCallMode(ev) {
    var st = callState(ev);
    var done = ev.id && callWait[ev.id];
    if (done) { delete callWait[ev.id]; done(st); return; }
    try { window.dispatchEvent(new CustomEvent("urlappcallmode", { detail: st })); } catch (e) { /* 옛 브라우저 */ }
  }
  var callBuilt = false;
  try { callBuilt = typeof B.callMode === "function" && !!B.callModeBuilt(token); } catch (e) { callBuilt = false; }
  if (callBuilt) {
    define("urlappCallMode", function (on) {
      var id = "c" + (++callSeq);
      var mode = on === undefined || on === null ? "state" : (on ? "on" : "off");
      return new Promise(function (resolve) {
        callWait[id] = resolve;
        setTimeout(function () { // 앱이 답하지 않으면 (마이크 권한을 묻는 동안은 답이 늦을 수 있다)
          if (callWait[id]) { delete callWait[id]; resolve(callState({ reason: "timeout" })); }
        }, 15000);
        try { B.callMode(token, id, mode); } catch (e) {
          delete callWait[id];
          resolve(callState({ reason: "error" }));
        }
      });
    });
  }

  if (callBuilt && typeof B.callSendNow === "function") {
    // 1.43: 이어폰 통화 모드에서 듣는 중인 말을 3초 기다리지 않고 바로 자비스에 보낸다
    define("urlappCallSendNow", function () {
      var r = null;
      try { r = JSON.parse(String(B.callSendNow(token) || "")); } catch (e) { r = null; }
      if (!r || typeof r !== "object") return { ok: false, sent: false, call: false, phase: "" };
      return { ok: !!r.ok, sent: !!r.sent, call: !!r.call, phase: String(r.phase || "") };
    });
  }

  // 1.47: 언제 들어갔는지 (사이트·PC 진단용)
  define("urlappSpeechInfo", function () {
    return { early: via === "start" || installedAt === "loading", via: via, readyState: installedAt };
  });
  if (via !== "start" && installedAt !== "loading") {
    try { window.dispatchEvent(new Event("urlappspeechready")); } catch (e) { /* 알림일 뿐 */ }
  }

  // 앱이 부른다 (안드로이드 쪽 결과)
  window.__urlappSpeechEvent = function (ev) {
    if (!ev || typeof ev.type !== "string") return;
    if (ev.type === "bt-mic") onBtMic(ev);
    else if (ev.type === "call-mode") onCallMode(ev);
    else if (ev.type.indexOf("tts-") === 0) onSynthesis(ev);
    else onRecognition(ev);
  };
})("__URLAPP_TOKEN__");
