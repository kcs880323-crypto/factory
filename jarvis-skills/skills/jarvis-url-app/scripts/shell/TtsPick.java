package app.jarvis.urlapp;

// 읽어 주기 목소리 고르기 (1.37, 찰스님: 폴드에서 삼성·구글 고음질 한국어 목소리를 먼저, 자비스 여성 톤 그대로) —
// 안드로이드 없이 시험되는 순수 계산 (VoiceTests). 실제 목소리 목록은 Voice 가 TextToSpeech.getVoices() 로 읽어 넘긴다.
//  - 고음질(QUALITY_HIGH 400 이상, VERY_HIGH 500)만 고른다. 없으면 null → 엔진의 기본 목소리 그대로 (예전과 같음).
//  - 여성 톤을 먼저 (엔진이 성별을 알려 주지 않아 이름 규칙으로 짐작: 삼성 "SMTf00"=여성·"SMTm00"=남성,
//    구글 한국어 "ko-kr-x-ism·kob"=여성·"koc·kod"=남성, 이름에 female/male). 그다음 음질(500 > 400), 폰 안 목소리, 나라까지 같은 말.
//  - 인터넷이 없으면 네트워크가 필요한 목소리는 빼고, 아직 내려받지 않은 목소리(notInstalled)도 뺀다.
//  - 1.47 (찰스님: 가끔 남자 목소리 — 고르지 않은 이상 기존 자비스 여성 목소리로 고정): 남성으로 보이는 목소리는 스스로 고르지 않는다.
//    고음질 여성이 없으면 보통 음질이라도 여성(이름으로 알 수 있는 것)을 고르고, 그것도 없으면 null → 엔진 기본 그대로.
//  - 엔진 고르기(설정 창): "" = 폰의 기본 엔진, com.samsung.SMT = 삼성 TTS, com.google.android.tts = Google 음성 서비스 (설치된 것만 보인다).

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

final class TtsPick {
    static final int QUALITY_NORMAL = 300, QUALITY_HIGH = 400, QUALITY_VERY_HIGH = 500;
    static final String PREFS = "urlapp_voice", KEY_ENGINE = "tts_engine", KEY_HQ = "tts_hq";
    static final String SAMSUNG = "com.samsung.SMT", GOOGLE = "com.google.android.tts";

    private TtsPick() {
    }

    /** 고를 수 있는 목소리 하나 (TextToSpeech 의 Voice 에서 필요한 것만). */
    static final class Cand {
        final String name, lang;
        final int quality;
        final boolean network, notInstalled;

        Cand(String name, String lang, int quality, boolean network, boolean notInstalled) {
            this.name = name == null ? "" : name;
            this.lang = lang == null ? "" : lang;
            this.quality = quality;
            this.network = network;
            this.notInstalled = notInstalled;
        }
    }

    /** 이름으로 짐작한 성별: 1 여성, -1 남성, 0 모름. */
    static int gender(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.ROOT);
        if (n.contains("female") || n.contains("woman")) return 1;
        if (n.matches(".*(^|[^a-z])(male|man)([^a-z]|$).*")) return -1;
        if (n.matches(".*smtf\\d.*")) return 1;           // 삼성 ko-KR-SMTf00
        if (n.matches(".*smtm\\d.*")) return -1;          // 삼성 ko-KR-SMTm00
        if (n.matches(".*-x-(ism|kob)(-|$).*")) return 1; // 구글 한국어 여성
        if (n.matches(".*-x-(koc|kod)(-|$).*")) return -1; // 구글 한국어 남성
        return 0;
    }

    /** 목소리 말(예: ko-KR, ko_KR)이 원하는 말에 맞는지: 2 = 나라까지 같음, 1 = 언어만 같음, 0 = 다름. */
    static int langMatch(String voiceLang, String want) {
        String[] v = split(voiceLang), w = split(want);
        if (v[0].isEmpty() || !v[0].equals(w[0])) return 0;
        return !w[1].isEmpty() && w[1].equals(v[1]) ? 2 : 1;
    }

    private static String[] split(String tag) {
        String t = tag == null ? "" : tag.trim().replace('_', '-').toLowerCase(Locale.ROOT);
        int i = t.indexOf('-');
        String lang = i < 0 ? t : t.substring(0, i);
        String rest = i < 0 ? "" : t.substring(i + 1);
        int j = rest.indexOf('-');
        String country = j < 0 ? rest : rest.substring(0, j);
        if (lang.equals("kor")) lang = "ko"; // 옛 엔진의 세 글자 말 이름
        if (country.equals("kor")) country = "kr";
        return new String[] {lang, country};
    }

    /** 고를 목소리: 여성 고음질 > 여성 보통 음질 > 성별 모름 고음질 (남성은 고르지 않음). 없으면 null (엔진 기본 그대로).
     *  online=false 면 네트워크가 필요한 목소리는 뺀다. */
    static Cand best(List<Cand> list, String want, boolean online) {
        Cand best = null;
        if (list == null) return null;
        for (Cand c : list) {
            if (c == null || c.notInstalled || (c.network && !online)) continue;
            if (langMatch(c.lang, want) == 0) continue;
            int g = gender(c.name);
            if (g < 0) continue; // 1.47: 남성 목소리는 스스로 고르지 않는다
            if (c.quality < QUALITY_HIGH && g <= 0) continue; // 보통 음질은 여성으로 알 수 있는 것만 (고음질 여성이 없을 때)
            if (best == null || better(c, best, want)) best = c;
        }
        return best;
    }

    /** 1.70 한 답을 처음부터 끝까지 같은 목소리로: 폰 안에 또렷한(고음질) 목소리가 있으면 그것을 먼저 — 인터넷 목소리는 읽다가 다른 목소리로 바뀔 수 있다. 없으면 best 그대로. */
    static Cand steady(List<Cand> list, String want) {
        Cand in = best(list, want, false), any = best(list, want, true);
        return in != null && in.quality >= QUALITY_HIGH && (any == null || gender(in.name) >= gender(any.name)) ? in : any;
    }

    /** 1.69 폰 안에서만 소리를 만드는 목소리 (대화·메일 글이 바깥으로 나가지 않게). 여성 먼저, 없으면 있는 것 중 가장 나은 것. 하나도 없으면 null. */
    static Cand inside(List<Cand> list, String want) {
        Cand b = best(list, want, false);
        if (b != null || list == null) return b;
        for (Cand c : list) if (c != null && !c.notInstalled && !c.network && langMatch(c.lang, want) > 0 && (b == null || better(c, b, want))) b = c;
        return b;
    }

    /** a 가 b 보다 나은지: 여성 톤 > 음질 > 폰 안 목소리 > 나라까지 같은 말 > 이름순 (같으면 늘 같은 것을 고르게). */
    static boolean better(Cand a, Cand b, String want) {
        int ga = gender(a.name), gb = gender(b.name);
        if (ga != gb) return ga > gb;
        int qa = Math.min(a.quality, QUALITY_VERY_HIGH), qb = Math.min(b.quality, QUALITY_VERY_HIGH);
        if (qa != qb) return qa > qb;
        if (a.network != b.network) return !a.network;
        int la = langMatch(a.lang, want), lb = langMatch(b.lang, want);
        if (la != lb) return la > lb;
        return a.name.compareTo(b.name) < 0;
    }

    /** 사람이 읽을 음질 이름. */
    static String qualityText(int q) {
        if (q >= QUALITY_VERY_HIGH) return "최고음질";
        if (q >= QUALITY_HIGH) return "고음질";
        if (q >= QUALITY_NORMAL) return "보통";
        return "낮음";
    }

    /** 엔진 꾸러미 이름 → 설정 창에 보일 이름 (모르면 폰이 알려 준 이름). */
    static String engineName(String pkg, String label) {
        if (pkg == null || pkg.isEmpty()) return "폰 기본 엔진";
        if (pkg.equals(SAMSUNG)) return "삼성 TTS";
        if (pkg.equals(GOOGLE)) return "Google 음성 서비스";
        return label == null || label.trim().isEmpty() ? pkg : label.trim();
    }

    /** 설정 창에 보일 엔진 순서: 삼성 → 구글 → 그 밖 (폰 기본은 따로 맨 앞). */
    static List<String[]> order(List<String[]> engines) {
        List<String[]> out = new ArrayList<>();
        if (engines == null) return out;
        for (String want : new String[] {SAMSUNG, GOOGLE}) {
            for (String[] e : engines) {
                if (e != null && want.equals(e[0]) && !contains(out, want)) out.add(e);
            }
        }
        for (String[] e : engines) {
            if (e == null || e[0] == null || e[0].isEmpty()) continue;
            if (!e[0].equals(SAMSUNG) && !e[0].equals(GOOGLE) && !contains(out, e[0])) out.add(e);
        }
        return out;
    }

    private static boolean contains(List<String[]> l, String pkg) {
        for (String[] e : l) if (pkg.equals(e[0])) return true;
        return false;
    }
}
