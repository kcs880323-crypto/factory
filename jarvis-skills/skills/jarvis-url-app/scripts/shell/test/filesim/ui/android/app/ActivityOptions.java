package android.app;
/** 1.36 안드로이드 14 이상에서 알림을 열 때 쓰는 것 (가짜 폰의 버전을 36 으로 올리면서 필요해짐). */
public final class ActivityOptions {
    public static final int MODE_BACKGROUND_ACTIVITY_START_ALLOWED = 1;
    public static ActivityOptions makeBasic() { return new ActivityOptions(); }
    public ActivityOptions setPendingIntentBackgroundActivityStartMode(int m) { return this; }
    public android.os.Bundle toBundle() { return new android.os.Bundle(); }
}
