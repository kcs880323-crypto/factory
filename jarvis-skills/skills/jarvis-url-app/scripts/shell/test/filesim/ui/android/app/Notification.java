package android.app;
public class Notification implements android.os.Parcelable {
    public static final int FLAG_GROUP_SUMMARY = 0x200;
    public int flags; public android.os.Bundle extras = new android.os.Bundle(); public PendingIntent contentIntent;
    public int describeContents() { return 0; } public void writeToParcel(android.os.Parcel p, int f) { }
}
