package app.jarvis.urlapp;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * 1.30 긴 파일 목록에서 허락받은 파일 고르기. 어디로 넘길지·언제 포기할지는 여기서 정하고, 화면을 읽고 누르는 일(Hands)만 서비스가 한다 (안드로이드 없이 시험).
 * 찰스님 기록(파일 542개): 고르기를 시작하자마자 위로 넘기기가 한 번 안 됐는데 '맨 위'로 알고 포기해 14개 중 1개만 골랐다
 * → 훑을 때 본 차례로 지금 어디인지 알고, 찾는 파일 쪽으로 넘어갈 때까지 여러 방법으로 다시 한다. 고르는 화면이 풀리면 처음부터 다시 고른다.
 * 1.33 (기록 07:59, 파일 544개): 세 번째를 누르자 파일 메뉴가 목록을 덮었는데 '고르는 화면이 아님'으로 보고 다시 길게 누르려다 30개 중 2개로 끝냈다
 * → 고르던 중에는 길게 누르지 않고 메뉴를 닫은 뒤 화면을 새로 읽는다.
 */
final class CoachPick {
    private CoachPick() {
    }

    static final String STOP = "stop", OTHER = "other", NOSELECT = "noselect", LOST = "lost";
    static final int MOVES = 700, STUCK = 6;

    interface Hands {
        /** 지금 보이는 파일 이름 (위에서 아래로). */
        List<String> visible();

        /** 한 쪽 넘기기. far = 아직 멀어서 멈추길 기다리지 않아도 됨. 움직였으면 true. */
        boolean scroll(boolean down, boolean far);

        /** 1.40 폴더를 나갔다 다시 열어 맨 위부터 (고른 것이 없을 때만). 되면 true. */
        default boolean top() {
            return false;
        }

        /** 손가락으로 조금만 밀기 (가려진 줄이 드러나게). */
        void nudge(boolean down);

        /** 길게 눌러 고르는 화면 시작: 2 = 그 파일까지 골라짐, 1 = 고르는 화면만, 0 = 못 함, -1 멈춤, -2 다른 화면이 열림. */
        int start(String name);

        boolean selecting();

        /** 그 줄의 체크 (모르면 null). */
        Boolean checked(String name);

        /** 고르는 화면에서 그 줄을 눌러 체크. 켜졌으면 true. */
        boolean tap(String name);

        /** 뜬 메뉴를 닫고 화면이 잠잠해지길 기다림. */
        void calm();

        boolean stopped();

        void log(String s);

        void progress(int picked, int total);
    }

    static final class Result {
        final LinkedHashSet<String> picked = new LinkedHashSet<>();
        final List<String> missed = new ArrayList<>();
        String end = "", at = "";
    }

    static Result run(List<String> order, Collection<String> del, Hands h) {
        Map<String, Integer> at = new HashMap<>();
        for (String n : order) at.putIfAbsent(n, at.size());
        Result r = new Result();
        LinkedHashSet<String> left = new LinkedHashSet<>(del);
        Map<String, Integer> bad = new HashMap<>();
        int stuck = 0, lost = 0, hunt = 0, blank = 0, flips = 0, hidden = 0;
        boolean ever = false, topped = false; // 한 번이라도 골라 봤음 · 폴더를 다시 열어 봤음
        String hunted = "", aim = "";
        boolean lastDown = false;
        for (int moves = 0; !left.isEmpty() && moves < MOVES; moves++) {
            if (h.stopped()) return end(r, left, STOP, "");
            List<String> vis = h.visible();
            if (vis.isEmpty()) { // 메뉴·창이 목록을 덮었거나 다시 그리는 중
                if (++blank > 5) break;
                h.calm();
                continue;
            }
            blank = 0;
            if (!r.picked.isEmpty() && !h.selecting()) {
                h.calm();
                if (!h.selecting()) { // 누르면 파일이 열린다 → 절대 그냥 누르지 않고 처음부터 다시 고른다
                    if (++lost > 2) { // 골랐던 것도 이제 골라져 있지 않다
                        left.addAll(r.picked);
                        r.picked.clear();
                        return end(r, left, LOST, "");
                    }
                    h.log("고르는 화면이 풀림 (" + r.picked.size() + "개 골랐던 것) → 다시 고름");
                    left.addAll(r.picked);
                    r.picked.clear();
                    continue;
                }
            }
            boolean did = false;
            for (String n : vis) {
                if (!left.contains(n)) continue;
                if (h.stopped()) return end(r, left, STOP, "");
                did = true;
                boolean ok = false, sel = h.selecting();
                if (!sel && !r.picked.isEmpty()) { // 고르던 중인데 고르는 화면이 안 읽힘 = 대개 메뉴가 덮음
                    if (++hidden > 60) return end(r, left, LOST, n);
                    h.calm();
                    break;
                }
                if (sel && Boolean.TRUE.equals(h.checked(n))) ok = true;
                else if (!sel) {
                    int st = h.start(n);
                    if (st == 0 && ever) { // 앞에서는 됐던 화면 → 메뉴를 닫고 한 번 더
                        ever = false;
                        h.calm();
                        break;
                    }
                    if (st == -1) return end(r, left, STOP, n);
                    if (st == -2) return end(r, left, OTHER, n);
                    if (st == 0) return end(r, left, NOSELECT, n);
                    ok = st == 2;
                } else ok = h.tap(n);
                if (ok) {
                    ever = true;
                    left.remove(n);
                    r.picked.add(n);
                    h.progress(r.picked.size(), r.picked.size() + left.size() + r.missed.size());
                } else if (bad.merge(n, 1, Integer::sum) >= 3) {
                    left.remove(n);
                    r.missed.add(n);
                    h.log("'" + n + "' 세 번 눌러도 체크가 안 켜짐 — 건너뜀");
                }
                if (!sel || !ok) break; // 고르는 화면이 막 떴거나 눌렀는데 확인이 안 됨 → 화면을 새로 읽고
            }
            if (left.isEmpty()) break;
            if (did) continue; // 같은 화면을 한 번 더 보고 (줄이 다시 그려진다)

            int lo = Integer.MAX_VALUE, hi = -1;
            for (String n : vis) {
                Integer i = at.get(n);
                if (i == null) continue;
                lo = Math.min(lo, i);
                hi = Math.max(hi, i);
            }
            boolean down = lastDown, far = false;
            String next = "";
            int gap = Integer.MAX_VALUE;
            if (hi >= 0) for (String n : left) {
                Integer i = at.get(n);
                int d = i == null ? Integer.MAX_VALUE - 1 : i < lo ? lo - i : i > hi ? i - hi : 0;
                if (d < gap) {
                    gap = d;
                    next = n;
                    down = i != null && i > hi;
                    far = i != null && d > vis.size() * 3;
                }
            }
            if (hi >= 0 && gap == 0) { // 이 범위 안인데 줄이 안 읽힘 (단추에 가려졌거나 이름이 바뀜)
                if (!next.equals(hunted)) hunt = 0;
                hunted = next;
                if (++hunt > 4) {
                    left.remove(next);
                    r.missed.add(next);
                    h.log("'" + next + "' 있어야 할 자리에 안 보임 — 건너뜀");
                    continue;
                }
                h.nudge(hunt % 2 == 1);
                continue;
            }
            flips = next.equals(aim) ? flips + (down != lastDown ? 1 : 0) : 0; // 화면 끝에 걸려 안 읽히는 줄 앞뒤로 왔다 갔다 하지 않게
            aim = next;
            if (flips >= 2 && !next.isEmpty()) {
                if (flips >= 8) {
                    left.remove(next);
                    r.missed.add(next);
                    h.log("'" + next + "' 앞뒤로 넘겨도 안 보임 — 건너뜀");
                    continue;
                }
                lastDown = down;
                h.nudge(down);
                continue;
            }
            lastDown = down;
            if (h.scroll(down, far)) {
                stuck = 0;
                continue;
            }
            stuck++;
            h.log("안 넘어감 " + stuck + " (" + (down ? "아래" : "위") + "로 · 보이는 곳 " + (hi < 0 ? "?" : (lo + 1) + "~" + (hi + 1)) + "/" + at.size()
                    + (next.isEmpty() || at.get(next) == null ? "" : " · 찾는 것 " + (at.get(next) + 1) + "번째") + ") → 다른 방법으로 다시");
            if (stuck >= 4 && !down && !topped && r.picked.isEmpty() && !h.selecting()) { // 1.40 위로 못 가면 다시 열어 맨 위부터 내려온다
                topped = true;
                if (h.top()) {
                    stuck = 0;
                    continue;
                }
            }
            if (stuck >= STUCK) { // 그쪽은 포기, 반대쪽 것은 계속
                List<String> gone = new ArrayList<>();
                for (String n : left) {
                    Integer i = at.get(n);
                    if (hi < 0 || i == null || down == (i > hi)) gone.add(n);
                }
                left.removeAll(gone);
                r.missed.addAll(gone);
                stuck = 0;
            } else if (stuck % 2 == 0) h.nudge(!down); // 반대로 조금 갔다가
            else h.calm();
        }
        r.missed.addAll(left);
        return r;
    }

    private static Result end(Result r, Collection<String> left, String why, String name) {
        r.end = why;
        r.at = name;
        r.missed.addAll(left);
        return r;
    }
}
