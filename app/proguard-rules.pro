# Release builds keep no debug/info logging.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# Shizuku instantiates ShizukuUserService by class name in its privileged process.
-keep class app.fonte.install.ShizukuUserService {
    public <init>(...);
    public void destroy();
}
