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

    // If libc++ was loaded earlier as a local dependency, RTLD_GLOBAL alone
    // may return the existing handle without promoting it. RTLD_NOLOAD asks
    // bionic to promote that already-loaded object into the global lookup group.
    void *handle = dlopen(path, RTLD_NOW | RTLD_NOLOAD | RTLD_GLOBAL);
    const char *promotion_error = handle == NULL ? dlerror() : NULL;

    // If it was not loaded yet, load it now and request global visibility.
    if (handle == NULL) {
        handle = dlopen(path, RTLD_NOW | RTLD_GLOBAL);
    }

    const char *error = handle == NULL ? dlerror() : NULL;
    if (handle != NULL) {
        (void) dlerror();
        void *symbol_in_library = dlsym(handle, "__emutls_get_address");
        const char *library_symbol_error = dlerror();
        if (symbol_in_library == NULL || library_symbol_error != NULL) {
            error = library_symbol_error != NULL
                    ? library_symbol_error
                    : "__emutls_get_address is not exported by libc++_shared.so";
        } else {
            // Verify the symbol is visible to subsequently loaded libraries,
            // not merely visible through this library's private handle.
            (void) dlerror();
            void *global_symbol = dlsym(RTLD_DEFAULT, "__emutls_get_address");
            const char *global_symbol_error = dlerror();
            if (global_symbol != NULL && global_symbol_error == NULL) {
                __android_log_print(ANDROID_LOG_INFO, TAG,
                                    "libc++ global symbol ready: %p (promote=%s)",
                                    global_symbol,
                                    promotion_error == NULL ? "existing" : "loaded");
                (*env)->ReleaseStringUTFChars(env, library_path, path);
                return NULL;
            }
            error = global_symbol_error != NULL
                    ? global_symbol_error
                    : "libc++_shared loaded, but __emutls_get_address is not visible via RTLD_DEFAULT";
        }
    }

    if (error == NULL) error = "dlopen failed without an error message";
    __android_log_print(ANDROID_LOG_ERROR, TAG,
                        "Unable to expose libc++_shared globally from %s: %s (RTLD_NOLOAD: %s)",
                        path, error, promotion_error == NULL ? "not needed" : promotion_error);
    jstring result = (*env)->NewStringUTF(env, error);
    (*env)->ReleaseStringUTFChars(env, library_path, path);
    return result;
}
