package org.levimc.launcher.core.mods.inbuilt.nativemod;

public class InbuiltModsNative {
    private static boolean libraryLoaded = false;
    public static volatile String loadError = "none";
    // Set before the first load: older Minecraft versions need the older native library.
    public static volatile boolean legacy = false;

    public static synchronized boolean loadLibrary() {
        if (libraryLoaded) return true;
        try {
            System.loadLibrary(legacy ? "inbuiltmods_legacy" : "inbuiltmods");
            libraryLoaded = true;
            return true;
        } catch (UnsatisfiedLinkError error) {
            loadError = String.valueOf(error.getMessage());
            android.util.Log.e("PojavDiag", "loadLibrary(inbuiltmods) failed", error);
            return false;
        }
    }

    public static boolean isLoaded() {
        return libraryLoaded;
    }
}
