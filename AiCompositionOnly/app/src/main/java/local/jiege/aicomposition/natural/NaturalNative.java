package local.jiege.aicomposition.natural;

/** JNI bridge to libmuse_natural.so (sunset classifier patch for photo natural mode). */
public final class NaturalNative {
    private NaturalNative() {}

    public static native void applySunsetOff();
}
