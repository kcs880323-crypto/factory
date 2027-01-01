package app.jarvis.urlapp;

// 1.47 문서 시작 스크립트 — 음성·알림 도우미를 사이트의 스크립트보다 먼저 넣는다.
// 그동안은 페이지가 보이기 시작할 때(onPageCommitVisible)·다 읽혔을 때(onPageFinished) evaluateJavascript 로 넣었는데,
// 저장해 둔 화면으로 빨리 다시 읽히면(앱이 뒤에 있는 동안 웹 화면 프로세스가 정리돼 다시 열림 등) 사이트의 스크립트가 먼저 돌아
// "음성 인식·읽어 주기 없음"으로 판단했다 (2026-12-10 찰스님: 호출어 무응답·인사 목소리 없음·가끔 남자 목소리 = PC 서버 목소리).
// 웹 화면(Android System WebView)에는 문서를 만들자마자 스크립트를 넣는 기능(androidx.webkit 의
// WebViewCompat.addDocumentStartJavaScript)이 있지만 그 라이브러리 없이 빌드하므로, androidx 가 쓰는 것과 같은 길
// (WebView 의 클래스 로더 → org.chromium.support_lib_glue.SupportLibReflectionUtil.createWebViewProviderFactory →
// 경계 인터페이스의 메서드 이름으로 부르기)로 부른다. 안 되면(안드로이드 9 미만·옛 WebView·이름 바뀜) null 이 아닌 이유를
// 돌려주고, 앱은 예전처럼 evaluateJavascript 로 넣는다 (두 번 넣어도 도우미가 한 번만 돈다).
// 순수 계산(기능 이름 확인·허용 출처 규칙·감싼 스크립트)은 안드로이드 없이 시험한다 (VoiceTests).

import android.os.Build;
import android.webkit.WebView;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.json.JSONArray;

final class DocStart {
    /** 경계 인터페이스의 기능 이름 (chromium support_lib_boundary/util/Features.DOCUMENT_START_SCRIPT). */
    static final String FEATURE = "DOCUMENT_START_SCRIPT:1";
    private static final String GLUE = "org.chromium.support_lib_glue.SupportLibReflectionUtil";
    private static final String BOUNDARY = "org.chromium.support_lib_boundary.";

    private static InvocationHandler factory; // 프로세스에 하나 (androidx 도 한 번만 만든다)

    private DocStart() {
    }

    /** WebView 가 문서 시작 스크립트를 지원하는지 (기능 목록에서). 개발판(":dev")은 쓰지 않는다. */
    static boolean supported(String[] features) {
        if (features == null) return false;
        for (String f : features) {
            if (FEATURE.equals(f) || "DOCUMENT_START_SCRIPT".equals(f)) return true;
        }
        return false;
    }

    /**
     * 스크립트를 넣을 출처 규칙: 자기 사이트(그 하위 주소 포함)의 https 만. 시작 주소에 포트가 있으면 그 포트도.
     * 규칙 모양은 WebViewCompat.addDocumentStartJavaScript 의 allowedOriginRules ("https://example.com", "https://*.example.com:8443").
     */
    static String[] originRules(List<String> hosts, String startUrl) {
        Set<String> out = new LinkedHashSet<>();
        int port = -1;
        String startHost = "";
        try {
            java.net.URI u = new java.net.URI(startUrl == null ? "" : startUrl.trim());
            if ("https".equalsIgnoreCase(u.getScheme())) {
                port = u.getPort();
                startHost = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            }
        } catch (Exception ignored) {
            // 시작 주소를 못 읽음 — 기본 포트만
        }
        for (String raw : hosts) {
            String h = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
            if (!validHost(h)) continue;
            out.add("https://" + h);
            if (!isIp(h)) out.add("https://*." + h);
            if (port > 0 && port != 443 && (h.equals(startHost) || startHost.endsWith("." + h))) {
                out.add("https://" + h + ":" + port);
                if (!isIp(h)) out.add("https://*." + h + ":" + port);
            }
        }
        return out.toArray(new String[0]);
    }

    private static boolean validHost(String h) {
        return !h.isEmpty() && h.length() <= 253 && h.matches("[a-z0-9.-]+") && !h.startsWith(".") && !h.endsWith(".")
                && !h.contains("..");
    }

    private static boolean isIp(String h) {
        return h.matches("\\d+\\.\\d+\\.\\d+\\.\\d+");
    }

    /**
     * 문서 시작 때 돌릴 스크립트: 맨 위 화면(iframe 이 아님)이고 자기 사이트 주소일 때만 도우미들을 넣는다
     * (출처 규칙이 이미 거르지만 한 번 더). __urlappSpeechVia = "start" 로 '사이트보다 먼저 들어갔다'를 남긴다.
     */
    static String wrap(List<String> hosts, List<String> scripts) {
        JSONArray hs = new JSONArray();
        for (String h : hosts) {
            String x = h == null ? "" : h.trim().toLowerCase(Locale.ROOT);
            if (validHost(x)) hs.put(x);
        }
        StringBuilder b = new StringBuilder();
        b.append("(function(){try{if(window.top!==window)return;}catch(e){return;}");
        b.append("var h=String(location.hostname||'').toLowerCase(),own=").append(hs.toString()).append(",ok=false;");
        b.append("for(var i=0;i<own.length;i++){if(h===own[i]||h.slice(-own[i].length-1)==='.'+own[i]){ok=true;break;}}");
        b.append("if(!ok||location.protocol!=='https:')return;");
        b.append("window.__urlappSpeechVia='start';");
        for (String s : scripts) {
            if (s == null || s.isEmpty()) continue;
            b.append("try{").append(s).append("\n}catch(e){}");
        }
        b.append("})();");
        return b.toString();
    }

    /** 문서 시작 스크립트를 건다. 되면 null, 안 되면 이유 (짧은 영문 — 진단용). 화면 스레드에서. */
    static String add(WebView web, String script, String[] rules) {
        if (web == null || script == null || rules == null || rules.length == 0) return "args";
        if (Build.VERSION.SDK_INT < 28) return "sdk"; // WebView.getWebViewClassLoader() 는 안드로이드 9+
        try {
            ClassLoader cl = WebView.getWebViewClassLoader();
            InvocationHandler f = providerFactory(cl);
            Class<?> factoryIf = Class.forName(BOUNDARY + "WebViewProviderFactoryBoundaryInterface", false, cl);
            Object features = f.invoke(null, factoryIf.getMethod("getSupportedFeatures"), null);
            if (!(features instanceof String[]) || !supported((String[]) features)) return "feature";
            Method create = factoryIf.getMethod("createWebView", WebView.class);
            InvocationHandler provider = (InvocationHandler) f.invoke(null, create, new Object[] {web});
            if (provider == null) return "provider";
            Class<?> providerIf = Class.forName(BOUNDARY + "WebViewProviderBoundaryInterface", false, cl);
            Method addStart = providerIf.getMethod("addDocumentStartJavaScript", String.class, String[].class);
            Object handle = provider.invoke(null, addStart, new Object[] {script, rules});
            return handle == null ? "null" : null;
        } catch (Throwable t) {
            return t.getClass().getSimpleName();
        }
    }

    private static synchronized InvocationHandler providerFactory(ClassLoader cl) throws Exception {
        if (factory == null) {
            Class<?> glue = Class.forName(GLUE, false, cl);
            Method m = glue.getDeclaredMethod("createWebViewProviderFactory");
            factory = (InvocationHandler) m.invoke(null);
        }
        return factory;
    }

    /** 시험용: hosts 목록을 그대로. */
    static List<String> list(String... xs) {
        List<String> l = new ArrayList<>();
        for (String x : xs) l.add(x);
        return l;
    }
}
