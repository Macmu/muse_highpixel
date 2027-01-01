// Natural photo mode, sunset tuning off for X8 Ultra.
//
//  * TmcSunsetDetection::CheckSunset in libOPAlgoCamHybridRaw.so ends with
//    "isSunset = netScore > 0.6" (mov / movk of 0x3f19999a, fmov, fcmp, cset wN, gt). The cset is
//    rewritten to "mov wN, wzr", so the AI sunset classifier never reports a sunset.
//  * The module boot scripts set persist.camera.hybridraw.SunsetEnhance=1 while natural mode is on,
//    which skips the orange saturation boost.
//
// The instruction is located inside the exported function and is only patched when there is
// exactly one matching comparison; anything else leaves the library untouched.
#include <android/log.h>
#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <dlfcn.h>
#include <elf.h>
#include <link.h>
#include <pthread.h>
#include <sys/mman.h>
#include <sys/system_properties.h>
#include <unistd.h>

#include "native_hooks.h"

namespace {

constexpr char kTag[] = "MuseNatural";
constexpr char kLibraryName[] = "libOPAlgoCamHybridRaw.so";
constexpr char kFunctionPrefix[] = "_ZN18TmcSunsetDetection11CheckSunset";
constexpr char kModuleProp[] = "persist.sys.muse_highpixel.natural_enable";
constexpr char kCompatProp[] = "persist.sys.muse_highpixel.compat_ok";
constexpr char kNaturalOkProp[] = "persist.sys.muse_highpixel.natural_ok";

// 0.6f = 0x3f19999a, built with "mov wN,#0x999a; movk wN,#0x3f19,lsl #16".
constexpr uint32_t kMov = 0x52800000 | (0x999a << 5);
constexpr uint32_t kMovk = 0x72a00000 | (0x3f19 << 5);
constexpr uint32_t kCsetGt = 0x1a9fd7e0;   // cset wN, gt  (csinc wN, wzr, wzr, le)
constexpr uint32_t kMovZero = 0x2a1f03e0;  // mov  wN, wzr (orr wN, wzr, wzr)
constexpr size_t kWindow = 12;

struct Library {
    uintptr_t base;
    char path[512];
};

Library hybridRaw = {};
uint32_t *site = nullptr;
uint32_t siteReg = 0;
bool searched = false;
bool applied = false;
int workerStarted = 0;
pthread_mutex_t patchMutex = PTHREAD_MUTEX_INITIALIZER;

int findLibrary(dl_phdr_info *info, size_t, void *result) {
    if (!info->dlpi_name) return 0;
    const char *slash = strrchr(info->dlpi_name, '/');
    const char *base = slash ? slash + 1 : info->dlpi_name;
    if (strcmp(base, kLibraryName) == 0) {
        auto *library = static_cast<Library *>(result);
        library->base = info->dlpi_addr;
        std::snprintf(library->path, sizeof(library->path), "%s", info->dlpi_name);
    }
    return 0;
}

bool readAt(FILE *file, uint64_t offset, void *out, size_t size) {
    return fseek(file, static_cast<long>(offset), SEEK_SET) == 0 && fread(out, 1, size, file) == size;
}

bool findFunction(const char *path, uint64_t &start, uint64_t &size) {
    FILE *file = fopen(path, "rbe");
    if (!file) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "cannot open %s", path);
        return false;
    }
    bool found = false;
    Elf64_Ehdr header;
    if (readAt(file, 0, &header, sizeof(header)) && header.e_shentsize == sizeof(Elf64_Shdr)) {
        for (int i = 0; i < header.e_shnum && !found; i++) {
            Elf64_Shdr dynsym;
            Elf64_Shdr strtab;
            if (!readAt(file, header.e_shoff + i * sizeof(Elf64_Shdr), &dynsym, sizeof(dynsym)) ||
                dynsym.sh_type != SHT_DYNSYM) {
                continue;
            }
            if (!readAt(file, header.e_shoff + dynsym.sh_link * sizeof(Elf64_Shdr), &strtab, sizeof(strtab))) {
                break;
            }
            char *names = static_cast<char *>(malloc(strtab.sh_size + 1));
            if (!names || !readAt(file, strtab.sh_offset, names, strtab.sh_size)) {
                free(names);
                break;
            }
            names[strtab.sh_size] = '\0';
            for (uint64_t at = 0; at + sizeof(Elf64_Sym) <= dynsym.sh_size; at += sizeof(Elf64_Sym)) {
                Elf64_Sym symbol;
                if (!readAt(file, dynsym.sh_offset + at, &symbol, sizeof(symbol))) break;
                if (ELF64_ST_TYPE(symbol.st_info) != STT_FUNC || symbol.st_size == 0 ||
                    symbol.st_name >= strtab.sh_size) {
                    continue;
                }
                if (strncmp(names + symbol.st_name, kFunctionPrefix, sizeof(kFunctionPrefix) - 1) == 0) {
                    start = symbol.st_value;
                    size = symbol.st_size;
                    found = true;
                    break;
                }
            }
            free(names);
            break;
        }
    }
    fclose(file);
    return found;
}

// The one cset after "mov / movk 0.6 ... fcmp" inside CheckSunset, stock or already rewritten.
bool locate() {
    if (site) return true;
    if (searched) return false;
    if (!hybridRaw.base) dl_iterate_phdr(findLibrary, &hybridRaw);
    if (!hybridRaw.base) return false;
    searched = true;
    uint64_t start = 0, size = 0;
    if (!findFunction(hybridRaw.path, start, size)) {
        __android_log_print(ANDROID_LOG_ERROR, kTag, "CheckSunset not found, library left as is");
        return false;
    }
    auto *code = reinterpret_cast<uint32_t *>(hybridRaw.base + start);
    const size_t count = size / sizeof(uint32_t);
    int matches = 0;
    for (size_t i = 0; i < count; i++) {
        if ((code[i] & ~0x1fu) != kMov) continue;
        const uint32_t constReg = code[i] & 0x1f;
        for (size_t j = i + 1; j < count && j <= i + kWindow; j++) {
            if (code[j] != (kMovk | constReg)) continue;
            for (size_t k = j + 1; k < count && k <= j + kWindow; k++) {
                const uint32_t op = code[k] & ~0x1fu;
                if (op == kCsetGt || op == kMovZero) {
                    site = &code[k];
                    siteReg = code[k] & 0x1f;
                    matches++;
                    break;
                }
            }
            break;
        }
    }
    if (matches != 1) {
        site = nullptr;
        __android_log_print(ANDROID_LOG_ERROR, kTag,
                            "sunset comparison: %d matches, library left as is", matches);
        return false;
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "sunset comparison at +0x%lx (w%u)",
                        static_cast<unsigned long>(reinterpret_cast<uintptr_t>(site) - hybridRaw.base),
                        siteReg);
    return true;
}

bool flagOn() {
    char natural[32] = {};
    char compat[32] = {};
    char naturalOk[32] = {};
    __system_property_get(kModuleProp, natural);
    __system_property_get(kCompatProp, compat);
    __system_property_get(kNaturalOkProp, naturalOk);
    return strcmp(natural, "1") == 0 && strcmp(compat, "1") == 0 && strcmp(naturalOk, "1") == 0;
}

void apply() {
    if (applied || !flagOn()) return;
    pthread_mutex_lock(&patchMutex);
    if (applied) {
        pthread_mutex_unlock(&patchMutex);
        return;
    }
    if (!locate()) {
        pthread_mutex_unlock(&patchMutex);
        return;
    }
    const uint32_t wanted = kMovZero | siteReg;
    if (*site == wanted) {
        applied = true;
        pthread_mutex_unlock(&patchMutex);
        __android_log_print(ANDROID_LOG_INFO, kTag, "sunset classifier already off");
        return;
    }
    const uintptr_t page = reinterpret_cast<uintptr_t>(site) & ~uintptr_t{4095};
    bool writable = mprotect(reinterpret_cast<void *>(page), 4096,
                             PROT_READ | PROT_WRITE | PROT_EXEC) == 0;
    if (!writable) {
        writable = mprotect(reinterpret_cast<void *>(page), 4096, PROT_READ | PROT_WRITE) == 0;
    }
    if (!writable) {
        pthread_mutex_unlock(&patchMutex);
        __android_log_print(ANDROID_LOG_ERROR, kTag, "mprotect failed: %s", strerror(errno));
        return;
    }
    *site = wanted;
    __builtin___clear_cache(reinterpret_cast<char *>(site), reinterpret_cast<char *>(site) + 4);
    mprotect(reinterpret_cast<void *>(page), 4096, PROT_READ | PROT_EXEC);
    applied = true;
    pthread_mutex_unlock(&patchMutex);
    __android_log_print(ANDROID_LOG_INFO, kTag, "sunset classifier off");
}

void *worker(void *) {
    // HybridRaw loads shortly after startup; service.sh may set natural_ok slightly later.
    // Poll quickly for 5 s, then 1 Hz for up to ~2 minutes, and stop permanently on mismatch.
    for (int i = 0; i < 140 && !applied; i++) {
        if (flagOn() && (hybridRaw.base || dl_iterate_phdr(findLibrary, &hybridRaw))) {
            if (site || locate()) {
                apply();
                break;
            }
            if (searched) break;
        }
        usleep(i < 20 ? 250 * 1000 : 1000 * 1000);
    }
    return nullptr;
}

}  // namespace

void startSunsetOff() {
    if (__atomic_load_n(&workerStarted, __ATOMIC_ACQUIRE)) return;
    if (!flagOn()) {
        __android_log_print(ANDROID_LOG_INFO, kTag, "natural mode disabled; sunset hook skipped");
        return;
    }
    if (__atomic_exchange_n(&workerStarted, 1, __ATOMIC_ACQ_REL)) return;
    __android_log_print(ANDROID_LOG_INFO, kTag, "natural mode enabled; waiting for HybridRaw");
    pthread_t thread;
    if (pthread_create(&thread, nullptr, worker, nullptr) == 0) {
        pthread_detach(thread);
    } else {
        __atomic_store_n(&workerStarted, 0, __ATOMIC_RELEASE);
    }
}
