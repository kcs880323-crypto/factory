package app.jarvis.urlapp;

// 1.58 자비스 답 화면에서 다른 앱으로 나가는 길 (투명한 창 CoachJarvisActivity 와 떠 있는 창 CoachFloat 이 같이 쓴다).
//  - 어떤 주소를 열어도 되는지는 CoachJarvis.link 가 정한다. 폰 안의 파일·앱의 안쪽 창은 열지 않는다.

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import java.util.function.Predicate;

final class CoachJarvisGo {
    private final Context c;
    private final String origin;
    private final Predicate<Intent> go; // 그 창을 연다. 열 앱이 없으면 false

    CoachJarvisGo(Context c, String origin, Predicate<Intent> go) {
        this.c = c;
        this.origin = origin;
        this.go = go;
    }

    /** 자비스 앱에서 이어 보기. 자비스 앱이 없으면 코치 안의 자비스 화면에서. */
    boolean jarvis(String p) {
        Uri u = Uri.parse(origin + (CoachJarvis.inside(p) ? p.trim() : "/"));
        String main = CoachJarvis.mainApp(c.getPackageName());
        if (!main.isEmpty() && go.test(new Intent(Intent.ACTION_VIEW, u).setPackage(main).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true;
        if (go.test(new Intent(Intent.ACTION_VIEW, u).setClass(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true;
        toast("자비스 앱을 열지 못했어요");
        return false;
    }

    /** 화면이 보낸 url: 앱 주소(app)가 같이 왔으면 그 앱으로 먼저, 못 열면 url 을. */
    boolean url(CoachJarvis.Msg m) {
        if (CoachJarvis.app(origin, m)) {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(m.app)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (!m.pkg.isEmpty()) i.setPackage(m.pkg);
            if (go.test(i)) return true;
            if (m.value.trim().isEmpty()) return link(m.app); // 까닭을 알려 드린다
        }
        return link(m.value);
    }

    boolean link(String url) {
        switch (CoachJarvis.link(origin, url)) {
            case "jarvis":
                return jarvis(CoachJarvis.inner(origin, url));
            case "web":
            case "app":
                if (go.test(new Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true;
                toast(url.trim().startsWith("kakaomap") ? "카카오맵 앱이 없어요 — Play 스토어에서 '카카오맵'을 설치해 주세요." : "이 링크를 열 앱이 없어요.");
                return false;
            case "intent":
                try {
                    Intent i = Intent.parseUri(url.trim(), Intent.URI_INTENT_SCHEME);
                    i.addCategory(Intent.CATEGORY_BROWSABLE);
                    i.setComponent(null); // 웹 화면이 앱의 안쪽 창을 바로 부르지 못하게 (자비스 앱과 같다)
                    i.setSelector(null);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    i.setFlags(i.getFlags() & ~(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                            | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION));
                    if (go.test(i)) return true;
                    String back = i.getStringExtra("browser_fallback_url");
                    if (back != null && CoachJarvis.link(origin, back).equals("web") && go.test(new Intent(Intent.ACTION_VIEW, Uri.parse(back)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))) return true;
                    toast("이 링크를 열 앱이 없어요.");
                } catch (java.net.URISyntaxException e) {
                    toast("이 링크를 열 수 없어요.");
                }
                return false;
            default:
                toast("이 링크를 열 수 없어요.");
                return false;
        }
    }

    private void toast(String s) {
        Toast.makeText(c, s, Toast.LENGTH_SHORT).show();
    }
}
