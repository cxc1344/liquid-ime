# LiquidIME Release R8 Rules
-keep public class io.liquidime.android.ime.LiquidImeService
-keep public class io.liquidime.android.ui.MainActivity

# Strip debug logs in Release builds for zero runtime overhead
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
