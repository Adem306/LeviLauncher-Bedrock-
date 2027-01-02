// Raises the maximum of Minecraft's brightness option (gfx_gamma) from 1.0 to 10.0.
// The address and bytes belong to Minecraft 1.26.31.1 arm64; any other build is left untouched.
#include <errno.h>
#include <jni.h>
#include <link.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define CONTEXT_ADDRESS 0xB624BE0UL
#define PATCH_ADDRESS 0xB624BF0UL

// Four instructions followed by "fmov s2, #1.0".
static const uint8_t EXPECTED[20] = {
    0xe8, 0x4d, 0x82, 0x52, 0x01, 0xe4, 0x00, 0x2f, 0x00, 0x10,
    0x2c, 0x1e, 0x68, 0x50, 0xa7, 0x72, 0x02, 0x10, 0x2e, 0x1e};
// fmov s2, #10.0
static const uint8_t PATCHED[4] = {0x02, 0x90, 0x24, 0x1e};

static int find_game(struct dl_phdr_info *info, size_t size, void *out) {
    (void) size;
    if (info->dlpi_name && strstr(info->dlpi_name, "libminecraftpe.so")) {
        *(uintptr_t *) out = (uintptr_t) info->dlpi_addr;
        return 1;
    }
    return 0;
}

// 0 = on, -1 = game library not found, -2 = other game version, >0 = errno from mprotect.
JNIEXPORT jint JNICALL
Java_org_levimc_launcher_core_minecraft_FullbrightPatch_nativeApply(JNIEnv *env, jclass clazz) {
    (void) env;
    (void) clazz;
    uintptr_t base = 0;
    dl_iterate_phdr(find_game, &base);
    if (!base) return -1;

    uint8_t *context = (uint8_t *) (base + CONTEXT_ADDRESS);
    uint8_t *target = (uint8_t *) (base + PATCH_ADDRESS);
    if (memcmp(target, PATCHED, sizeof(PATCHED)) == 0) return 0;
    if (memcmp(context, EXPECTED, sizeof(EXPECTED)) != 0) return -2;

    uintptr_t page_size = (uintptr_t) sysconf(_SC_PAGESIZE);
    void *page = (void *) ((uintptr_t) target & ~(page_size - 1));
    if (mprotect(page, page_size, PROT_READ | PROT_WRITE | PROT_EXEC) != 0) return errno;
    memcpy(target, PATCHED, sizeof(PATCHED));
    __builtin___clear_cache((char *) target, (char *) target + sizeof(PATCHED));
    mprotect(page, page_size, PROT_READ | PROT_EXEC);
    return 0;
}
