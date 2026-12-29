#include <jni.h>
#include <android/log.h>
#include <dlfcn.h>

#define TAG "CxxGlobalLoader"

JNIEXPORT jstring JNICALL
Java_org_levimc_launcher_util_NativeBridgeHelper_nativePromoteCxxRuntime(
        JNIEnv *env, jclass clazz, jstring library_path) {
    (void) clazz;

    if (library_path == NULL) {
        return (*env)->NewStringUTF(env, "libc++_shared path is null");
    }

    const char *path = (*env)->GetStringUTFChars(env, library_path, NULL);
    if (path == NULL) {
        return (*env)->NewStringUTF(env, "Unable to read libc++_shared path");
    }

    // RTLD_GLOBAL is essential: gxcore has an unresolved reference to
    // __emutls_get_address but does not declare libc++_shared as DT_NEEDED.
    // A Java System.load() preload is local to its linker group on Android.
    void *handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    const char *error = handle == NULL ? dlerror() : NULL;

    if (handle != NULL) {
        void *symbol = dlsym(handle, "__emutls_get_address");
        if (symbol == NULL) {
            error = dlerror();
            if (error == NULL) error = "__emutls_get_address is not exported";
            __android_log_print(ANDROID_LOG_ERROR, TAG,
                                "C++ runtime loaded but required symbol is missing: %s", error);
        } else {
            __android_log_print(ANDROID_LOG_INFO, TAG,
                                "Loaded libc++_shared globally; __emutls_get_address=%p", symbol);
            (*env)->ReleaseStringUTFChars(env, library_path, path);
            return NULL;
        }
    }

    if (error == NULL) error = "dlopen failed without an error message";
    __android_log_print(ANDROID_LOG_ERROR, TAG,
                        "Unable to load libc++_shared globally from %s: %s", path, error);
    jstring result = (*env)->NewStringUTF(env, error);
    (*env)->ReleaseStringUTFChars(env, library_path, path);
    return result;
}
