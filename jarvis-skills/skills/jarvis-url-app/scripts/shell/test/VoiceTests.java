package app.jarvis.urlapp;

// 음성(Voice) 계속 듣기 판단 시험 (PC 자바, 안드로이드 없이 — 순수 함수만): 1.35 '말하는 중 마이크가 꺼졌다 켜짐' 고침.
//   javac -cp json.jar:android.jar -d out shell/*.java shell/test/VoiceTests.java
//   java -cp json.jar:out:android.jar app.jarvis.urlapp.VoiceTests

import android.speech.SpeechRecognizer;

public class VoiceTests {
    static int ok = 0, fail = 0;

    static void check(String label, boolean cond, Object detail) {
        if (cond) ok++;
        else fail++;
        System.out.println("  [" + (cond ? "통과" : "실패") + "] " + label + (cond ? "" : " — " + detail));
    }

    public static void main(String[] args) {
        final int NO_MATCH = SpeechRecognizer.ERROR_NO_MATCH, TIMEOUT = SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                BUSY = SpeechRecognizer.ERROR_RECOGNIZER_BUSY, CLIENT = SpeechRecognizer.ERROR_CLIENT,
                NETWORK = SpeechRecognizer.ERROR_NETWORK, AUDIO = SpeechRecognizer.ERROR_AUDIO,
                PERM = SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS;
        final int FIN = Voice.NEXT_FINISH, RE = Voice.NEXT_RESTART, NEW = Voice.NEXT_RECREATE;

        System.out.println("무음 허용 (1.35)");
        check("계속 듣기 무음 허용 5초·4초·최소 15초", Voice.SILENCE_MS == 5000 && Voice.POSSIBLY_SILENCE_MS == 4000 && Voice.MIN_LENGTH_MS == 15000, "");
        check("늘리는 때: 계속 듣기 + 중간 결과를 받을 때만", Voice.longSilence(true, true) && !Voice.longSilence(true, false)
                && !Voice.longSilence(false, true) && !Voice.longSilence(false, false), "");

        System.out.println("계속 듣기 — 다음에 할 일");
        check("한 마디 듣기(continuous=false)는 늘 끝", Voice.next(false, false, NO_MATCH, 0, 0) == FIN
                && Voice.next(false, false, BUSY, 0, 0) == FIN, "");
        check("stop 을 불렀으면 끝", Voice.next(true, true, NO_MATCH, 0, 0) == FIN && Voice.next(true, true, BUSY, 0, 0) == FIN, "");
        check("말이 없음(NO_MATCH·SPEECH_TIMEOUT)이면 알리지 않고 그 자리에서 다시", Voice.next(true, false, NO_MATCH, 0, 0) == RE
                && Voice.next(true, false, TIMEOUT, 3, 0) == RE, "");
        check("말 없이 " + Voice.QUIET_MAX + "번 다시 들었으면 끝 (사이트가 정함)", Voice.next(true, false, NO_MATCH, Voice.QUIET_MAX - 1, 0) == RE
                && Voice.next(true, false, NO_MATCH, Voice.QUIET_MAX, 0) == FIN, "");
        check("인식기 바쁨·클라이언트 오류는 새로 만들어 다시 (2번까지)", Voice.next(true, false, BUSY, 0, 0) == NEW
                && Voice.next(true, false, CLIENT, 0, 1) == NEW && Voice.next(true, false, BUSY, 0, Voice.BUSY_MAX) == FIN, "");
        check("네트워크·마이크·권한 오류는 끝 (사이트에 알림)", Voice.next(true, false, NETWORK, 0, 0) == FIN
                && Voice.next(true, false, AUDIO, 0, 0) == FIN && Voice.next(true, false, PERM, 0, 0) == FIN, "");
        check("오류 이름: 말 없음 → no-speech, 바쁨 → aborted", "no-speech".equals(Voice.errorName(NO_MATCH))
                && "no-speech".equals(Voice.errorName(TIMEOUT)) && "aborted".equals(Voice.errorName(BUSY)), "");

        System.out.println("목소리 고르기 (1.37, TtsPick)");
        java.util.List<TtsPick.Cand> sam = java.util.Arrays.asList(
                new TtsPick.Cand("ko-KR-SMTm00", "ko-KR", 400, false, false),
                new TtsPick.Cand("ko-KR-SMTf00", "ko-KR", 400, false, false),
                new TtsPick.Cand("en-US-SMTf00", "en-US", 500, false, false),
                new TtsPick.Cand("ko-KR-SMTl01", "ko-KR", 300, false, false));
        TtsPick.Cand b = TtsPick.best(sam, "ko-KR", true);
        check("삼성: 한국어 고음질 여성(SMTf00)을 고른다 (남성·보통 음질·다른 말 제외)", b != null && "ko-KR-SMTf00".equals(b.name), b == null ? null : b.name);
        java.util.List<TtsPick.Cand> goo = java.util.Arrays.asList(
                new TtsPick.Cand("ko-kr-x-koc-local", "ko-KR", 400, false, false),
                new TtsPick.Cand("ko-kr-x-kob-local", "ko-KR", 400, false, false),
                new TtsPick.Cand("ko-kr-x-ism-network", "ko-KR", 500, true, false),
                new TtsPick.Cand("ko-kr-x-kod-network", "ko-KR", 500, true, false),
                new TtsPick.Cand("ko-kr-x-ism-local", "ko-KR", 400, false, true));
        b = TtsPick.best(goo, "ko-KR", true);
        check("구글 + 인터넷: 최고음질 여성(ism-network)", b != null && "ko-kr-x-ism-network".equals(b.name), b == null ? null : b.name);
        b = TtsPick.best(goo, "ko-KR", false);
        check("구글 + 인터넷 없음: 폰 안 여성(kob-local) — 안 받은 목소리(notInstalled)는 빼고", b != null && "ko-kr-x-kob-local".equals(b.name),
                b == null ? null : b.name);
        java.util.List<TtsPick.Cand> mix = java.util.Arrays.asList(
                new TtsPick.Cand("ko-kr-x-kod-local", "ko-KR", 500, false, false),
                new TtsPick.Cand("ko-kr-x-kob-local", "ko-KR", 400, false, false));
        b = TtsPick.best(mix, "ko-KR", true);
        check("여성 톤 우선: 고음질 여성이 최고음질 남성보다 먼저", b != null && "ko-kr-x-kob-local".equals(b.name), b == null ? null : b.name);
        java.util.List<TtsPick.Cand> same = java.util.Arrays.asList(
                new TtsPick.Cand("voice-b", "ko-KR", 400, true, false),
                new TtsPick.Cand("voice-a", "ko-KR", 400, false, false),
                new TtsPick.Cand("voice-c", "ko", 400, false, false));
        b = TtsPick.best(same, "ko-KR", true);
        check("성별을 모르고 음질이 같으면 폰 안 목소리 → 나라까지 같은 말", b != null && "voice-a".equals(b.name), b == null ? null : b.name);
        check("고음질이 없으면 null (엔진 기본 그대로)", TtsPick.best(java.util.Arrays.asList(
                new TtsPick.Cand("ko-KR-low", "ko-KR", 300, false, false)), "ko-KR", true) == null
                && TtsPick.best(null, "ko-KR", true) == null && TtsPick.best(new java.util.ArrayList<>(), "ko-KR", true) == null, "");
        check("다른 말 목소리는 고르지 않는다", TtsPick.best(java.util.Arrays.asList(
                new TtsPick.Cand("en-us-x-tpf-local", "en-US", 500, false, false)), "ko-KR", true) == null, "");
        check("말 맞추기: ko-KR = ko_KR = kor-KOR, ko 만 같으면 1", TtsPick.langMatch("ko_KR", "ko-KR") == 2
                && TtsPick.langMatch("kor-KOR", "ko-KR") == 2 && TtsPick.langMatch("ko", "ko-KR") == 1
                && TtsPick.langMatch("en-US", "ko-KR") == 0 && TtsPick.langMatch("", "ko-KR") == 0, "");
        check("성별 짐작: 삼성 f/m, 구글 ism·kob/koc·kod, female/male, 모름", TtsPick.gender("ko-KR-SMTf01") == 1
                && TtsPick.gender("ko-KR-SMTm00") == -1 && TtsPick.gender("ko-kr-x-ism-local") == 1 && TtsPick.gender("ko-kr-x-kob-network") == 1
                && TtsPick.gender("ko-kr-x-koc-local") == -1 && TtsPick.gender("ko-kr-x-kod-network") == -1
                && TtsPick.gender("Korean Female") == 1 && TtsPick.gender("korean_male_2") == -1 && TtsPick.gender("ko-kr-x-abc") == 0
                && TtsPick.gender(null) == 0, "");
        check("음질 이름", "최고음질".equals(TtsPick.qualityText(500)) && "고음질".equals(TtsPick.qualityText(400))
                && "보통".equals(TtsPick.qualityText(300)), "");
        check("엔진 이름: 폰 기본·삼성·구글·그 밖은 폰이 준 이름", "폰 기본 엔진".equals(TtsPick.engineName("", ""))
                && "삼성 TTS".equals(TtsPick.engineName(TtsPick.SAMSUNG, "x")) && "Google 음성 서비스".equals(TtsPick.engineName(TtsPick.GOOGLE, ""))
                && "Acme TTS".equals(TtsPick.engineName("com.acme.tts", " Acme TTS ")) && "com.acme.tts".equals(TtsPick.engineName("com.acme.tts", "")), "");
        java.util.List<String[]> ord = TtsPick.order(java.util.Arrays.asList(new String[] {"com.acme.tts", "Acme"},
                new String[] {TtsPick.GOOGLE, "Google"}, new String[] {TtsPick.SAMSUNG, "Samsung"}, new String[] {TtsPick.GOOGLE, "dup"}));
        check("엔진 순서: 삼성 → 구글 → 그 밖 (겹치면 하나)", ord.size() == 3 && TtsPick.SAMSUNG.equals(ord.get(0)[0])
                && TtsPick.GOOGLE.equals(ord.get(1)[0]) && "com.acme.tts".equals(ord.get(2)[0]), ord.size());

        System.out.println("\n앞말 지키기 — 사이트 계속 듣기 (1.46, 찰스님: 안녕 자비스 뒤 이어 말하면 말이 끊기고 채팅방이 다시 써짐)");
        {
            // 소리 크기: 조용함 -2dB, 말 6dB. 0.6초 쉬었다 다시 말하면 쉼 한 번
            CallAudio.ListenMerge h = new CallAudio.ListenMerge();
            h.begin();
            long t = 0;
            for (; t < 300; t += 50) h.level(-2f, t);
            for (; t < 1500; t += 50) h.level(6f, t);
            String a = h.partial("안녕 자비스 오늘", 900);
            String b2 = h.partial("안녕 자비스 오늘 날씨", 1400);
            for (; t < 2100; t += 50) h.level(-2f, t);   // 0.6초 쉼
            String late = h.partial("안녕 자비스 오늘 날씨", 2150); // 엔진이 쉼 뒤에 늦게 준 같은 글
            for (; t < 3000; t += 50) h.level(6f, t);
            String c = h.partial("어때", 2400);           // 엔진이 결과 없이 중간 글을 처음부터 새로 씀 (1.45 까지는 여기서 앞말이 사라짐)
            check("쉼 전 중간 글은 그대로", "안녕 자비스 오늘".equals(a) && "안녕 자비스 오늘 날씨".equals(b2) && "안녕 자비스 오늘 날씨".equals(late), b2);
            check("쉼 뒤 엔진이 처음부터 새로 쓰면 앞 글을 모아 이어 보인다", "안녕 자비스 오늘 날씨 어때".equals(c), c);
            String d = h.partial("어때 우산 챙길까", 2900);
            check("새 조각을 이어 쓰면 앞 글 + 새 조각", "안녕 자비스 오늘 날씨 어때 우산 챙길까".equals(d), d);
            String fin = h.end("어때 우산 챙길까");
            check("회차가 끝나면 최종 글도 앞 조각 + 마지막 글 (엔진의 마지막 글이 마지막 조각뿐이어도)", "안녕 자비스 오늘 날씨 어때 우산 챙길까".equals(fin), fin);
            check("다음 회차는 새로 (앞 회차 글은 사이트가 이미 받음)", "".equals(h.partial("", 3100)) && h.pieces() == 0, h.pieces());
        }
        {
            CallAudio.ListenMerge h = new CallAudio.ListenMerge();
            h.begin();
            h.partial("회의 자료", 100);
            check("빈 최종 결과로 끝나도 마지막 중간 글을 최종 글로 (1.45 까지는 버림)", "회의 자료".equals(h.end("")), "");
            h.partial("내일 일정", 2000);
            check("'말 없음' 오류로 다시 들을 때 남은 중간 글", "내일 일정".equals(h.pending()), "");
            check("남은 글이 없으면 빈 글", "".equals(h.pending()), "");
        }
        {
            CallAudio.ListenMerge h = new CallAudio.ListenMerge();
            h.begin();
            for (long t = 0; t < 1000; t += 50) h.level(6f, t);
            h.partial("지난", 200);
            String r = h.partial("지금 내가", 400);
            check("쉼 없이 말하는 중의 고침 (앞 글자가 바뀌어도) 은 그대로 바꾼다", "지금 내가".equals(r), r);
            String g = h.partial("가방 챙겨", 1900); // 소리 크기를 못 받아도 중간 글이 1.2초 넘게 안 바뀌다 새로 시작하면 모은다
            check("소리 크기 없이도 1.2초 넘게 중간 글이 안 바뀌다 새로 시작하면 앞 글을 모은다", "지금 내가 가방 챙겨".equals(g), g);
            CallAudio.ListenMerge k = new CallAudio.ListenMerge();
            k.begin();
            k.partial("오늘 회의", 100);
            k.partial("오늘 회의", 700);
            k.partial("오늘 회의", 1300);
            String s2 = k.partial("몇 시야", 1500); // 같은 글이 계속 와도 바뀐 때(0.1초)부터 잰다
            check("같은 중간 글이 되풀이돼도 글이 바뀐 때부터 잰다", "오늘 회의 몇 시야".equals(s2), s2);
        }
        {
            CallAudio.RmsPause p = new CallAudio.RmsPause();
            long t = 0;
            for (; t < 500; t += 50) p.offer(-2f, t);
            for (; t < 1500; t += 50) p.offer(7f, t);
            check("말하기 전 조용함은 쉼이 아님", p.pauses() == 0, p.pauses());
            for (; t < 1800; t += 50) p.offer(-2f, t);   // 0.3초 — 짧은 숨
            for (; t < 2500; t += 50) p.offer(7f, t);
            check("0.4초 미만 숨은 쉼이 아님", p.pauses() == 0, p.pauses());
            for (; t < 3000; t += 50) p.offer(-1f, t);   // 0.5초
            for (; t < 3500; t += 50) p.offer(7f, t);
            check("0.4초 넘게 조용했다 다시 말하면 쉼 한 번", p.pauses() == 1, p.pauses());
            for (; t < 13500; t += 50) p.offer(t % 1000 < 150 ? 4.5f : 8f, t); // 10초 내리 말함 (음절 사이 조금 작아짐)
            check("10초 내리 말하면 (바닥이 천천히 올라와도) 쉼으로 세지 않음", p.pauses() == 1, p.pauses());
            CallAudio.RmsPause q = new CallAudio.RmsPause();
            for (long u = 0; u < 5000; u += 50) q.offer(0f, u);
            q.offer(Float.NaN, 5100);
            check("소리 크기가 늘 같거나 이상한 값이면 쉼 0", q.pauses() == 0, q.pauses());
        }
        {
            Voice.Ev r = Voice.ev("result").put2("final", false).put2("alts", new org.json.JSONArray()
                    .put(new org.json.JSONObject().put("t", "어때").put("c", 0.8)).put(new org.json.JSONObject().put("t", "어 때")));
            check("결과의 첫 글", "어때".equals(Voice.best(r)) && "".equals(Voice.best(Voice.ev("result"))), Voice.best(r));
            org.json.JSONObject sameR = Voice.withText(r, "어때");
            check("같은 글이면 그대로 (다른 후보도)", sameR.optJSONArray("alts").length() == 2, sameR);
            org.json.JSONObject w = Voice.withText(Voice.ev("result").put2("final", false).put2("alts", new org.json.JSONArray()
                    .put(new org.json.JSONObject().put("t", "어때").put("c", 0.8)).put(new org.json.JSONObject().put("t", "어 때"))), "오늘 날씨 어때");
            org.json.JSONArray wa = w.optJSONArray("alts");
            check("모은 글이면 그 글 하나만 (확신도는 첫 후보 것)", wa.length() == 1 && "오늘 날씨 어때".equals(wa.optJSONObject(0).optString("t"))
                    && wa.optJSONObject(0).optDouble("c") == 0.8 && !w.optBoolean("final"), w);
            org.json.JSONObject f = Voice.finalText("내일 일정");
            check("남은 글을 최종 결과로", "result".equals(f.optString("type")) && f.optBoolean("final") && "내일 일정".equals(Voice.best(f)), f);
        }

        System.out.println("\n음성 도우미 먼저 넣기·여성 목소리 고정·듣기 전 실패 다시 (1.47)");
        {
            check("문서 시작 기능 이름: DOCUMENT_START_SCRIPT:1 (옛 이름도), 개발판·없음은 아님",
                    DocStart.supported(new String[] {"X", "DOCUMENT_START_SCRIPT:1"}) && DocStart.supported(new String[] {"DOCUMENT_START_SCRIPT"})
                            && !DocStart.supported(new String[] {"DOCUMENT_START_SCRIPT:dev"}) && !DocStart.supported(null)
                            && !DocStart.supported(new String[0]), "");
            String[] r1 = DocStart.originRules(DocStart.list("Jarvis.Example.net"), "https://jarvis.example.net/app");
            check("출처 규칙: https 의 그 주소와 하위 주소 (소문자)", java.util.Arrays.equals(r1,
                    new String[] {"https://jarvis.example.net", "https://*.jarvis.example.net"}), java.util.Arrays.toString(r1));
            String[] r2 = DocStart.originRules(DocStart.list("a.test", "b.test"), "https://a.test:8443/");
            check("출처 규칙: 시작 주소의 포트는 그 주소에만 더함", java.util.Arrays.equals(r2, new String[] {"https://a.test",
                    "https://*.a.test", "https://a.test:8443", "https://*.a.test:8443", "https://b.test", "https://*.b.test"}),
                    java.util.Arrays.toString(r2));
            String[] r3 = DocStart.originRules(DocStart.list("10.0.0.5", "bad host", "", "x..y", "*.evil"), "http://10.0.0.5/");
            check("출처 규칙: IP 는 하위 주소 없이, 이상한 이름은 뺌, http 시작 주소의 포트는 안 씀",
                    java.util.Arrays.equals(r3, new String[] {"https://10.0.0.5"}), java.util.Arrays.toString(r3));
            String w = DocStart.wrap(DocStart.list("jarvis.test", "evil\"]"), DocStart.list("A();", null, ""));
            check("감싼 스크립트: 맨 위 화면·자기 주소·https 일 때만, via start, 스크립트마다 try",
                    w.startsWith("(function(){try{if(window.top!==window)return;}") && w.contains("own=[\"jarvis.test\"]")
                            && w.contains("location.protocol!=='https:'") && w.contains("window.__urlappSpeechVia='start';")
                            && w.contains("try{A();\n}catch(e){}") && w.indexOf("try{", w.indexOf("A();")) < 0 && w.endsWith("})();"), w);
        }
        {
            java.util.List<TtsPick.Cand> maleOnly = java.util.Arrays.asList(
                    new TtsPick.Cand("ko-kr-x-kod-local", "ko-KR", 500, false, false),
                    new TtsPick.Cand("ko-KR-SMTm00", "ko-KR", 400, false, false));
            check("남성 목소리만 있으면 고르지 않음 (null — 엔진 기본)", TtsPick.best(maleOnly, "ko-KR", true) == null, "");
            java.util.List<TtsPick.Cand> lowFemale = java.util.Arrays.asList(
                    new TtsPick.Cand("ko-kr-x-koc-local", "ko-KR", 400, false, false),
                    new TtsPick.Cand("ko-kr-x-ism-local", "ko-KR", 300, false, false),
                    new TtsPick.Cand("ko-kr-x-zzz-local", "ko-KR", 400, false, false));
            TtsPick.Cand b2 = TtsPick.best(lowFemale, "ko-KR", true);
            check("고음질 여성이 없으면 보통 음질 여성 (고음질 남성·성별 모름보다)", b2 != null && "ko-kr-x-ism-local".equals(b2.name),
                    b2 == null ? null : b2.name);
            java.util.List<TtsPick.Cand> offline = java.util.Arrays.asList(
                    new TtsPick.Cand("ko-kr-x-ism-network", "ko-KR", 500, true, false),
                    new TtsPick.Cand("ko-kr-x-kod-local", "ko-KR", 400, false, false),
                    new TtsPick.Cand("ko-kr-x-zzz-local", "ko-KR", 400, false, false));
            TtsPick.Cand b3 = TtsPick.best(offline, "ko-KR", false);
            check("인터넷 없음 + 여성은 네트워크 목소리뿐: 남성 대신 성별 모름 고음질", b3 != null && "ko-kr-x-zzz-local".equals(b3.name),
                    b3 == null ? null : b3.name);
            check("성별 모름 보통 음질은 고르지 않음", TtsPick.best(java.util.Arrays.asList(
                    new TtsPick.Cand("ko-kr-x-zzz-local", "ko-KR", 300, false, false)), "ko-KR", true) == null, "");
        }
        {
            check("듣기 전 마이크 바쁨(오디오·바쁨·클라이언트·서버 끊김)은 3번까지 다시",
                    Voice.retryStart(false, AUDIO, 0) && Voice.retryStart(false, BUSY, 1) && Voice.retryStart(false, CLIENT, 2)
                            && Voice.retryStart(false, 11, 0) && !Voice.retryStart(false, AUDIO, 3), "");
            check("듣기 시작한 뒤의 오류·말 없음·권한·네트워크는 다시 하지 않음 (예전대로)",
                    !Voice.retryStart(true, AUDIO, 0) && !Voice.retryStart(false, NO_MATCH, 0) && !Voice.retryStart(false, PERM, 0)
                            && !Voice.retryStart(false, SpeechRecognizer.ERROR_NETWORK, 0), "");
            check("권한이 있는데 '권한 없음'이면 audio-capture (호출어를 끄지 않게), 정말 없으면 not-allowed",
                    "audio-capture".equals(Voice.errorName(PERM, true)) && "not-allowed".equals(Voice.errorName(PERM, false))
                            && "audio-capture".equals(Voice.errorName(AUDIO, true)) && "no-speech".equals(Voice.errorName(NO_MATCH, false)), "");
        }

        System.out.println("\nvoice 시험: " + ok + "개 통과, " + fail + "개 실패");
        if (fail > 0) System.exit(1);
    }
}
