package android.os;
/** 가짜 폰의 안드로이드 버전. 전에는 android.jar 의 빈 값(0 = 아주 옛 폰)이라 자판의 검색 같은 새 기능이 시험에서 빠졌다. 옛 폰으로 보려면 -Dsdk=26. */
public class Build {
    public static final String MODEL = "FAKE", MANUFACTURER = "samsung", BRAND = "samsung", DEVICE = "fake", PRODUCT = "fake", HARDWARE = "fake", ID = "", DISPLAY = "", FINGERPRINT = "";
    public static class VERSION {
        public static final int SDK_INT = Integer.getInteger("sdk", 36);
        public static final String RELEASE = "16", CODENAME = "REL", INCREMENTAL = "";
    }
}
