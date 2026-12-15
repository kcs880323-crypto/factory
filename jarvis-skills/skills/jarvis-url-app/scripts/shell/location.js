// URL 앱의 위치 도우미 (--location 으로 만든 앱만, 1.49). 사이트가 필요할 때 한 번만 위치를 잰다 (늘 따라다니지 않음).
//   window.urlappGetLocation(timeoutMs) → Promise {lat, lon, accuracy(미터), age(ms), provider[, stale]} 또는 {error}
//     error: permission(권한 없음·거절)·off(폰 위치가 꺼짐)·timeout(시간 안에 못 잼)·background(앱이 뒤에 있음)·unavailable.
//     90초 안의 마지막 위치가 있으면 바로, 없으면 폰이 한 번 잰다 (timeoutMs 1~30초, 기본 8초). 처음이면 위치 권한을 묻는다.
//     stale: 시간 안에 못 재서 10분 안의 마지막 위치를 대신 준 것.
//   window.urlappLocationState() → {permission: "granted"|"prompt", enabled} (묻지 않고 지금 상태만).
// 표준 navigator.geolocation 도 자기 사이트(https)에서는 그대로 된다 (물을 때 OS 권한을 한 번). 앱과의 통신(window.UrlAppLocation)은
// 실행마다 새 토큰.
(function (token) {
  "use strict";
  var B = window.UrlAppLocation;
  if (!B || window.__urlappLocation) return;
  window.__urlappLocation = true;
  var seq = 0, waiting = {};

  window.__urlappLocationDone = function (id, r) {
    var w = waiting[id];
    if (!w) return;
    delete waiting[id];
    clearTimeout(w.timer);
    w.resolve(r && typeof r === "object" ? r : { error: "unavailable" });
  };

  function getLocation(timeoutMs) {
    var ms = Number(timeoutMs);
    if (!(ms > 0)) ms = 8000;
    ms = Math.max(1000, Math.min(30000, Math.round(ms)));
    return new Promise(function (resolve) {
      var id = "l" + (++seq);
      // 앱이 답을 못 주면(권한 창에서 오래 고민 등) 시간 + 여유 뒤에 timeout — 권한 창이 떠 있는 동안은 기다린다
      waiting[id] = {
        resolve: resolve,
        timer: setTimeout(function () {
          if (!waiting[id]) return;
          delete waiting[id];
          resolve({ error: "timeout" });
        }, ms + 20000)
      };
      try {
        B.get(token, id, ms);
      } catch (e) {
        delete waiting[id];
        resolve({ error: "unavailable" });
      }
    });
  }

  function locationState() {
    try {
      return JSON.parse(B.state(token) || "{}");
    } catch (e) {
      return {};
    }
  }

  try {
    Object.defineProperty(window, "urlappGetLocation", { value: getLocation, configurable: true, writable: true });
    Object.defineProperty(window, "urlappLocationState", { value: locationState, configurable: true, writable: true });
  } catch (e) {
    window.urlappGetLocation = getLocation;
    window.urlappLocationState = locationState;
  }
})("__URLAPP_TOKEN__");
