package org.levimc.launcher.util

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import org.json.JSONObject
import org.levimc.launcher.core.minecraft.LauncherApplication
import androidx.core.content.edit
import android.widget.Toast
import android.view.Gravity
import org.levimc.launcher.R
import androidx.annotation.Keep
import java.io.File

@Keep
object NativeBridgeHelper {
    private const val TAG = "NativeBridgeHelper"

    @Volatile
    private var gxcoreLoaded = false

    @Volatile
    private var gxcoreLoadError: String? = null


    @JvmStatic
    fun getAppContext(): Context {
        return LauncherApplication.context
    }

    /**
     * gxcore references __emutls_get_address but does not list libc++_shared.so
     * as a DT_NEEDED dependency. Load the C-only helper first; it opens the
     * packaged C++ runtime with RTLD_GLOBAL so Android can resolve gxcore's symbol.
     */
    @JvmStatic
    fun ensureGxCoreLoaded(): Boolean {
        if (gxcoreLoaded) return true

        return synchronized(this) {
            if (gxcoreLoaded) {
                true
            } else {
                val nativeLibraryDir = getAppContext().applicationContext.applicationInfo.nativeLibraryDir
                val cxxSharedFile = File(nativeLibraryDir, System.mapLibraryName("c++_shared"))
                val libraryFile = File(nativeLibraryDir, System.mapLibraryName("gxcore"))

                try {
                    if (!cxxSharedFile.isFile || cxxSharedFile.length() <= 0L) {
                        throw UnsatisfiedLinkError(
                            "Bundled libc++_shared.so is missing or empty: ${cxxSharedFile.absolutePath}"
                        )
                    }

                    // The C-only helper promotes an already-loaded local libc++
                    // into the global linker group, then verifies RTLD_DEFAULT.
                    System.loadLibrary("cxxglobal")
                    nativePromoteCxxRuntime(cxxSharedFile.absolutePath)?.let { error ->
                        throw UnsatisfiedLinkError("libc++ global visibility check failed: $error")
                    }
                    Log.i(TAG, "libc++_shared is visible globally; loading gxcore")

                    try {
                        System.loadLibrary("gxcore")
                    } catch (loadLibraryError: Throwable) {
                        if (!libraryFile.isFile || libraryFile.length() <= 0L) {
                            throw UnsatisfiedLinkError(
                                "${libraryFile.absolutePath} is missing or empty: ${loadLibraryError.message}"
                            ).also { it.addSuppressed(loadLibraryError) }
                        }
                        try {
                            System.load(libraryFile.absolutePath)
                        } catch (absoluteLoadError: Throwable) {
                            absoluteLoadError.addSuppressed(loadLibraryError)
                            throw absoluteLoadError
                        }
                    }

                    gxcoreLoaded = true
                    gxcoreLoadError = null
                    Log.i(TAG, "Loaded gxcore after libc++ global visibility check")
                    true
                } catch (error: Throwable) {
                    gxcoreLoadError = error.toString() +
                        (error.suppressed.firstOrNull()?.let { "; suppressed: $it" } ?: "")
                    Log.e(TAG, "Unable to prepare libc++_shared / gxcore", error)
                    false
                }
            }
        }
    }

    @JvmStatic
    fun getGxCoreLoadError(): String = gxcoreLoadError ?: "No additional gxcore loader details"

    @JvmStatic
    fun scanImage(inputPath: String): Boolean {
        if (!ensureGxCoreLoaded()) return false
        return nativeScanImage(inputPath)
    }

    @JvmStatic
    fun rewriteImage(inputPath: String, outputPath: String): Boolean {
        if (!ensureGxCoreLoaded()) return false
        return nativeRewriteImage(inputPath, outputPath)
    }

    @JvmStatic
    fun bootstrapGxCore(): Boolean {
        if (!ensureGxCoreLoaded()) return false
        return try {
            nativeBootstrapGxCore()
            true
        } catch (error: Throwable) {
            Log.e(TAG, "gxcore bootstrap failed", error)
            false
        }
    }

    @JvmStatic
    fun loadMinecraftRuntime(libraryPath: String, telemetryPath: String?) {
        if (!ensureGxCoreLoaded()) {
            throw UnsatisfiedLinkError("Failed to load gxcore for the Minecraft runtime: ${getGxCoreLoadError()}")
        }
        nativeLoadMinecraftRuntime(libraryPath, telemetryPath)?.let { error ->
            throw UnsatisfiedLinkError(error)
        }
    }

    @JvmStatic
    fun getPrefs(name: String): SharedPreferences {
        return getAppContext().getSharedPreferences(name, Context.MODE_PRIVATE)
    }

    @JvmStatic
    fun getBoolean(prefsName: String, key: String, defaultValue: Boolean = false): Boolean {
        return try {
            getPrefs(prefsName).getBoolean(key, defaultValue)
        } catch (t: Throwable) {
            defaultValue
        }
    }

    @JvmStatic
    fun putBoolean(prefsName: String, key: String, value: Boolean) {
        try {
            getPrefs(prefsName).edit { putBoolean(key, value) }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun getString(prefsName: String, key: String, defaultValue: String? = null): String? {
        return try {
            getPrefs(prefsName).getString(key, defaultValue)
        } catch (t: Throwable) {
            defaultValue
        }
    }

    @JvmStatic
    fun putString(prefsName: String, key: String, value: String) {
        try {
            getPrefs(prefsName).edit { putString(key, value) }
        } catch (_: Throwable) {
        }
    }

    @JvmStatic
    fun isLauncherManagedLoginEnabled(): Boolean {
        return try {
            val json = getString("feature_settings", "settings_json", null)
            if (!json.isNullOrEmpty()) {
                JSONObject(json).optBoolean("launcherManagedMcLoginEnabled", false)
            } else {
                false
            }
        } catch (t: Throwable) {
            false
        }
    }

    @JvmStatic
    fun showInvalidLicenseOverlay() {
        val ctx = getAppContext()
        try {
            val handler = Handler(Looper.getMainLooper())
            handler.post {
                Toast.makeText(
                    ctx,
                    ctx.getString(R.string.invalid_license_detected_toast),
                    Toast.LENGTH_LONG
                ).apply {
                    setGravity(Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, 100)
                    show()
                }
            }
        } catch (t: Throwable) {
            t.printStackTrace()
        }
    }

    @JvmStatic
    private external fun nativePromoteCxxRuntime(libraryPath: String): String?

    @JvmStatic
    private external fun nativeScanImage(inputPath: String): Boolean

    @JvmStatic
    private external fun nativeRewriteImage(inputPath: String, outputPath: String): Boolean

    @JvmStatic
    private external fun nativeBootstrapGxCore()

    @JvmStatic
    private external fun nativeLoadMinecraftRuntime(libraryPath: String, telemetryPath: String?): String?
}
