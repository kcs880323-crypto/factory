package app.jarvis.urlapp;

/**
 * 1.41 코치의 손짓과 코치의 단추 (기록 20:06:12: 승인받고 첫 약관을 누르는 순간 '■ 멈췄어요').
 * 코치의 말풍선은 앱 위에 떠 있어서, 그 뒤의 것을 누르려면 말풍선이 먼저 '손짓이 지나가게' 바뀌어야 한다. 그 바뀜은 바로 먹지 않고
 * 화면을 다음에 그릴 때 먹으므로, 말풍선에 가린 곳은 잠깐 기다렸다 누르고, 그래도 제 창에 닿으면 모른 척하고 다시 누른다.
 */
final class CoachHand {
    static final long APPLY_MS = 90; // 말풍선이 '지나가게'로 바뀌어 먹기까지 (화면 몇 번 그릴 시간)
    static final long APPLY_LONG_MS = 400; // 그래도 닿았을 때
    static final long BACK_MS = 200; // 손짓이 끝나고 다시 눌리게 하기까지
    static final long TWICE_MS = 700; // 승인하고 이 안에 같은 자리가 또 눌리면 두 번 누르신 것
    static final long SUDDEN_MS = 450; // 카드가 뜨고 이 안에 눌린 승인은 다른 것을 누르려던 것

    private CoachHand() {
    }

    /** 창(왼쪽·위·너비·높이)이 그 자리를 가리는지. 막 떠서 크기를 모르면 가리는 것으로 본다. 글이 바뀌며 조금 커질 수 있어 pad 만큼 넉넉히. */
    static boolean covers(int left, int top, int w, int h, float x, float y, int pad) {
        if (w <= 0 || h <= 0) return true;
        return x >= left - pad && x < left + w + pad && y >= top - pad && y < top + h + pad;
    }

    /** 제 창에 닿은 손가락이 코치의 손짓인지: 손짓을 하는 동안, 바로 그 자리. */
    static boolean mine(long now, long till, float hx, float hy, float x, float y, float slop) {
        return hx >= 0 && now <= till && Math.abs(hx - x) <= slop && Math.abs(hy - y) <= slop;
    }

    /** 승인 단추를 두 번 누르신 것인지 (둘째 누르기가 그 자리에 바로 생긴 ■ 멈추기에 닿는다). */
    static boolean twice(long now, long allowedAt) {
        return allowedAt > 0 && now >= allowedAt && now - allowedAt < TWICE_MS;
    }

    /** 카드가 뜨는 순간에 눌린 승인인지 (■ 멈추기를 누르려는데 그 자리에 승인 단추가 뜬 것 — 읽을 틈이 없었다). */
    static boolean sudden(long now, long shownAt) {
        return shownAt > 0 && now >= shownAt && now - shownAt < SUDDEN_MS;
    }
}
