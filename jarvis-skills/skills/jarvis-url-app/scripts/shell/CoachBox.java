package app.jarvis.urlapp;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * 1.42 화면 그림에서 네모 칸(체크 칸)을 찾고 켜졌는지 보기. 폰 안에서만 쓰고 아무 데도 보내지 않는다.
 * (기록 2026-12-23 20:32: 캐치테이블 신청서의 네모 칸은 이름도, 켜졌는지도 글로는 안 읽힌다. 그래서 베이비체어 '[필수]' 칸이 빈 것을 모르고 예약하기만 두 번 눌렀다.)
 * 안드로이드 그림 클래스를 쓰지 않는다 — 점들(ARGB)만 받아서 시험할 수 있게.
 */
final class CoachBox {
    private CoachBox() {
    }

    /** 그림에서 본 네모 칸. on: 1 켜짐 · -1 비어 있음 · 0 모름. ink: 안쪽이 바탕과 얼마나 다른지 (누르기 앞뒤를 견준다). */
    static final class Seen {
        int l, t, r, b, on;
        double ink;

        int cx() {
            return (l + r) / 2;
        }

        int cy() {
            return (t + b) / 2;
        }
    }

    private static int lum(int p) {
        return ((p >> 16 & 255) * 30 + (p >> 8 & 255) * 59 + (p & 255) * 11) / 100;
    }

    /** 빛깔이 얼마나 있는지 (회색·흰색·검정은 0). */
    private static int hue(int p) {
        int a = p >> 16 & 255, b = p >> 8 & 255, c = p & 255;
        return Math.max(a, Math.max(b, c)) - Math.min(a, Math.min(b, c));
    }

    private static boolean differs(int p, int bg) {
        return Math.abs(lum(p) - lum(bg)) >= 12 || Math.abs(hue(p) - hue(bg)) >= 26;
    }

    private static boolean strong(int p, int bg) {
        return Math.abs(lum(p) - lum(bg)) >= 110 || Math.abs(hue(p) - hue(bg)) >= 80;
    }

    /** 1.43 나란한 칸들 가운데 혼자 진한 빛깔로 칠해진 칸의 차례 (골라진 것). 없거나 둘 이상이면 -1. boxes = 그림 속 {왼쪽, 위, 오른쪽, 아래}. */
    static int filled(int[] px, int w, int h, List<int[]> boxes) {
        int got = -1;
        for (int i = 0; i < boxes.size(); i++) {
            int[] b = boxes.get(i);
            int n = 0, on = 0;
            for (int y = b[1] + (b[3] - b[1]) / 8; y < b[3] - (b[3] - b[1]) / 8; y++) for (int x = b[0] + (b[2] - b[0]) / 5; x < b[2] - (b[2] - b[0]) / 5; x++) {
                if (x < 0 || y < 0 || x >= w || y >= h) continue;
                n++;
                if (hue(px[y * w + x]) >= 110) on++;
            }
            if (n < 9 || on < n * 0.55) continue;
            if (got >= 0) return -1;
            got = i;
        }
        return got;
    }

    /** 가장 넓은 바탕색부터 (넓이가 8% 넘는 것만, 셋까지). */
    static int[] grounds(int[] px) {
        java.util.HashMap<Integer, int[]> n = new java.util.HashMap<>();
        int step = Math.max(1, px.length / 40_000);
        int all = 0;
        for (int i = 0; i < px.length; i += step, all++) {
            int k = px[i] >> 3 & 0x1f1f1f;
            int[] v = n.get(k);
            if (v == null) n.put(k, v = new int[]{0, px[i]});
            v[0]++;
        }
        List<int[]> l = new ArrayList<>(n.values());
        l.sort((a, b) -> b[0] - a[0]);
        int m = 0;
        while (m < l.size() && m < 3 && (m == 0 || l.get(m)[0] >= all * 0.08)) m++;
        int[] out = new int[m];
        for (int i = 0; i < m; i++) out[i] = l.get(i)[1];
        return out;
    }

    /** 네모난(둥근 것도) 테두리를 찾는다. 네 쪽이 다 막혀 있어야 한다. min·max = 한 변의 길이. */
    static List<Seen> find(int[] px, int w, int h, int min, int max) {
        List<Seen> out = new ArrayList<>();
        if (w <= 0 || h <= 0 || px.length < w * h) return out;
        for (int bg : grounds(px)) {
            boolean[] on = new boolean[w * h], done = new boolean[w * h];
            for (int i = 0; i < on.length; i++) on[i] = differs(px[i], bg);
            ArrayDeque<Integer> q = new ArrayDeque<>();
            for (int s = 0; s < on.length; s++) {
                if (!on[s] || done[s]) continue;
                int l = w, t = h, r = -1, b = -1;
                done[s] = true;
                q.add(s);
                while (!q.isEmpty()) {
                    int i = q.poll(), x = i % w, y = i / w;
                    l = Math.min(l, x);
                    r = Math.max(r, x);
                    t = Math.min(t, y);
                    b = Math.max(b, y);
                    for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
                        int k = ny * w + nx;
                        if (on[k] && !done[k]) {
                            done[k] = true;
                            q.add(k);
                        }
                    }
                }
                int bw = r - l + 1, bh = b - t + 1;
                if (bw < min || bh < min || bw > max || bh > max || bw * 100 < bh * 84 || bh * 100 < bw * 84 || !framed(on, w, l, t, r, b)) continue;
                Seen z = read(px, w, h, l, t, r + 1, b + 1);
                boolean twice = false;
                for (Seen o : out) twice |= Math.abs(o.cx() - z.cx()) < min / 2 && Math.abs(o.cy() - z.cy()) < min / 2;
                if (!twice) out.add(z);
            }
        }
        out.sort((a, b) -> a.t != b.t ? a.t - b.t : a.l - b.l);
        return out;
    }

    /** 네 쪽이 모두 막혀 있는지 (모서리는 빼고 본다) — 글자 'ㅁ'이 든 말·아이콘은 네 변이 다 차 있지 않다. */
    private static boolean framed(boolean[] on, int w, int l, int t, int r, int b) {
        int bw = r - l + 1, bh = b - t + 1, cx = Math.max(2, bw / 4), cy = Math.max(2, bh / 4), in = Math.max(1, bw / 8);
        int[] hit = new int[4], all = new int[4];
        for (int x = l + cx; x <= r - cx; x++) {
            all[0]++;
            all[1]++;
            boolean a = false, c = false;
            for (int k = 0; k < in; k++) {
                a |= on[(t + k) * w + x];
                c |= on[(b - k) * w + x];
            }
            hit[0] += a ? 1 : 0;
            hit[1] += c ? 1 : 0;
        }
        for (int y = t + cy; y <= b - cy; y++) {
            all[2]++;
            all[3]++;
            boolean a = false, c = false;
            for (int k = 0; k < in; k++) {
                a |= on[y * w + l + k];
                c |= on[y * w + r - k];
            }
            hit[2] += a ? 1 : 0;
            hit[3] += c ? 1 : 0;
        }
        for (int i = 0; i < 4; i++) if (all[i] == 0 || hit[i] * 100 < all[i] * 92) return false;
        return true;
    }

    /** 그 자리의 칸이 켜졌는지: 안쪽에 진한 색·빛깔이 있으면 켜짐, 옅은 테두리뿐이면 비어 있음, 아무것도 안 그려져 있으면 모름. */
    static Seen read(int[] px, int w, int h, int l, int t, int r, int b) {
        Seen z = new Seen();
        z.l = Math.max(0, l);
        z.t = Math.max(0, t);
        z.r = Math.min(w, r);
        z.b = Math.min(h, b);
        int bw = z.r - z.l, bh = z.b - z.t;
        if (bw < 6 || bh < 6 || px.length < w * h) return z;
        int bg = ring(px, w, h, z), ix = bw / 5, iy = bh / 5, in = 0, hard = 0, any = 0;
        double sum = 0;
        for (int y = z.t; y < z.b; y++) for (int x = z.l; x < z.r; x++) {
            int p = px[y * w + x];
            if (differs(p, bg)) any++;
            if (x < z.l + ix || x >= z.r - ix || y < z.t + iy || y >= z.b - iy) continue;
            in++;
            if (strong(p, bg)) hard++;
            sum += Math.max(Math.abs(lum(p) - lum(bg)), Math.abs(hue(p) - hue(bg))) / 255.0;
        }
        z.ink = in == 0 ? 0 : sum / in;
        z.on = hard * 100 >= in * 9 ? 1 : any * 100 >= bw * bh * 3 ? -1 : 0;
        return z;
    }

    /** 칸 바로 바깥의 색 (둘레의 점들 가운데 가장 많은 색). */
    private static int ring(int[] px, int w, int h, Seen z) {
        List<Integer> l = new ArrayList<>();
        int g = Math.max(2, (z.r - z.l) / 10);
        for (int x = z.l; x < z.r; x++) {
            if (z.t - g >= 0) l.add(px[(z.t - g) * w + x]);
            if (z.b + g - 1 < h) l.add(px[(z.b + g - 1) * w + x]);
        }
        for (int y = z.t; y < z.b; y++) {
            if (z.l - g >= 0) l.add(px[y * w + z.l - g]);
            if (z.r + g - 1 < w) l.add(px[y * w + z.r + g - 1]);
        }
        if (l.isEmpty()) return px[z.t * w + z.l];
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return grounds(a)[0];
    }

    /** 그 자리 안에 그려진 네모 칸 하나 (누를 수 있는 자리가 그림보다 넓을 때도). 테두리를 못 찾으면 그 자리를 그대로 본다. */
    static Seen at(int[] px, int w, int h, int l, int t, int r, int b, int min, int max) {
        Seen best = null;
        for (Seen x : find(px, w, h, min, max)) {
            if (x.cx() < l || x.cx() >= r || x.cy() < t || x.cy() >= b) continue;
            if (best == null || Math.abs(x.cx() - (l + r) / 2) + Math.abs(x.cy() - (t + b) / 2) < Math.abs(best.cx() - (l + r) / 2) + Math.abs(best.cy() - (t + b) / 2)) best = x;
        }
        return best != null ? best : read(px, w, h, l, t, r, b);
    }
}
