#include <jni.h>
#include <dlfcn.h>
#include <string>
#include <vector>
#include <algorithm>
#include <cctype>
#include <cstddef>
#include <cstdint>
#include <atomic>
#include <android/log.h>
#include <unistd.h>
#include <pthread.h>
#include <errno.h>
#include <fcntl.h>
#include <link.h>
#include <elf.h>
#include <sys/mman.h>
#include <sys/prctl.h>
#include <sys/stat.h>
#include <sched.h>
#include <sstream>
#include <cstdio>
#include <arpa/inet.h>
#include <cstdarg>
#include <cinttypes>
#include "redbox_rge.h"

#define REDBOX_TAG "RedBoxQEMU"

#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, REDBOX_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, REDBOX_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, REDBOX_TAG, __VA_ARGS__)

/*
 * ============================================================================
 * RedBox Android SLIRP Network & DNS Interceptor Subsystem
 *
 * Problem on Android:
 * libslirp (QEMU User Networking) requires nameservers to forward guest DNS.
 * In get_dns_addr_resolv_conf(), it attempts to open and parse "/etc/resolv.conf".
 * On Android, "/etc/resolv.conf" does not exist and cannot be written to.
 * As a result, guest VMs receive DHCP but fail all DNS resolutions, causing
 * guests (Windows / Linux) to show "No Internet" and web browsing to fail.
 *
 * Solution:
 * 1. Seed libslirp.so's internal 'dns_addr' and 'dns_addr_time' cache directly
 *    in memory (Google DNS 8.8.8.8 or active host DNS).
 * 2. Hook stat(), fopen(), and open() via libslirp.so's GOT (.got.plt) so any
 *    access to "/etc/resolv.conf" is seamlessly redirected to the application's
 *    generated resolv.conf containing active Android host DNS servers + Google
 *    and Cloudflare fallbacks.
 * ============================================================================
 */

static std::string g_resolvConfPath;
static int (*g_orig_stat)(const char *pathname, struct stat *statbuf) = nullptr;
static FILE* (*g_orig_fopen)(const char *pathname, const char *mode) = nullptr;
static int (*g_orig_open)(const char *pathname, int flags, ...) = nullptr;

static bool isResolvConfPath(const char* pathname) {
    if (pathname == nullptr) return false;
    return (strstr(pathname, "resolv.conf") != nullptr || strcmp(pathname, "/etc/resolv.conf") == 0);
}

static const char* getEffectiveResolvPath() {
    if (!g_resolvConfPath.empty()) {
        return g_resolvConfPath.c_str();
    }
    return "/data/data/com.rimvydop.redboxpcemulator/files/resolv.conf";
}

static void ensureDefaultResolvConf() {
    const char* target = getEffectiveResolvPath();
    struct stat st;
    if (stat(target, &st) != 0 || st.st_size == 0) {
        FILE* f = fopen(target, "w");
        if (f != nullptr) {
            fprintf(f, "# RedBox Default DNS\nnameserver 8.8.8.8\nnameserver 1.1.1.1\nnameserver 8.8.4.4\n");
            fclose(f);
            LOGI("RedBox Network: Created default resolv.conf at %s", target);
        }
    }
}

static int redbox_slirp_hooked_stat(const char *pathname, struct stat *statbuf) {
    if (isResolvConfPath(pathname)) {
        ensureDefaultResolvConf();
        const char* target = getEffectiveResolvPath();
        LOGI("RedBox SLIRP Hook: stat(%s) -> %s", pathname, target);
        int res = (g_orig_stat != nullptr) ? g_orig_stat(target, statbuf) : stat(target, statbuf);
        if (res == 0) {
            return 0;
        }
        LOGW("RedBox SLIRP Hook: stat on %s failed (errno=%d)", target, errno);
    }
    return (g_orig_stat != nullptr) ? g_orig_stat(pathname, statbuf) : stat(pathname, statbuf);
}

static FILE* redbox_slirp_hooked_fopen(const char *pathname, const char *mode) {
    if (isResolvConfPath(pathname)) {
        ensureDefaultResolvConf();
        const char* target = getEffectiveResolvPath();
        LOGI("RedBox SLIRP Hook: fopen(%s, %s) -> %s", pathname, mode, target);
        FILE* fp = (g_orig_fopen != nullptr) ? g_orig_fopen(target, mode) : fopen(target, mode);
        if (fp != nullptr) {
            return fp;
        }
        LOGW("RedBox SLIRP Hook: fopen on %s failed (errno=%d)", target, errno);
    }
    return (g_orig_fopen != nullptr) ? g_orig_fopen(pathname, mode) : fopen(pathname, mode);
}

static int redbox_slirp_hooked_open(const char *pathname, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list args;
        va_start(args, flags);
        mode = static_cast<mode_t>(va_arg(args, int));
        va_end(args);
    }
    if (isResolvConfPath(pathname)) {
        ensureDefaultResolvConf();
        const char* target = getEffectiveResolvPath();
        LOGI("RedBox SLIRP Hook: open(%s) -> %s", pathname, target);
        int fd = (g_orig_open != nullptr) ? g_orig_open(target, flags, mode) : open(target, flags, mode);
        if (fd >= 0) {
            return fd;
        }
        LOGW("RedBox SLIRP Hook: open on %s failed (errno=%d)", target, errno);
    }
    return (g_orig_open != nullptr) ? g_orig_open(pathname, flags, mode) : open(pathname, flags, mode);
}

struct SlirpFindContext {
    uintptr_t baseAddr = 0;
    const ElfW(Phdr)* phdr = nullptr;
    size_t phnum = 0;
};

static int findSlirpCallback(struct dl_phdr_info *info, size_t size, void *data) {
    auto *ctx = static_cast<SlirpFindContext*>(data);
    if (info->dlpi_name != nullptr && strstr(info->dlpi_name, "libslirp.so") != nullptr) {
        ctx->baseAddr = info->dlpi_addr;
        ctx->phdr = info->dlpi_phdr;
        ctx->phnum = info->dlpi_phnum;
        return 1;
    }
    return 0;
}

static void installSlirpNetworkHooks() {
    ensureDefaultResolvConf();

    SlirpFindContext ctx;
    dl_iterate_phdr(findSlirpCallback, &ctx);

    if (ctx.baseAddr == 0) {
        // Attempt dlopen in case libslirp.so isn't loaded yet
        void* slirpLib = dlopen("libslirp.so", RTLD_NOW | RTLD_GLOBAL);
        if (slirpLib != nullptr) {
            dl_iterate_phdr(findSlirpCallback, &ctx);
        }
    }

    if (ctx.baseAddr == 0) {
        LOGW("RedBox SLIRP Hook: libslirp.so not found in process memory");
        return;
    }

    LOGI("RedBox SLIRP Hook: libslirp.so detected at base 0x%" PRIxPTR, ctx.baseAddr);

    size_t pageSize = static_cast<size_t>(sysconf(_SC_PAGESIZE));
    if (pageSize == 0) pageSize = 4096;

    // 1. Pre-seed libslirp.so internal 'dns_addr' (0x21020) and 'dns_addr_time' (0x21024)
    uintptr_t bssPage = (ctx.baseAddr + 0x00021020) & ~(pageSize - 1);
    if (mprotect(reinterpret_cast<void*>(bssPage), pageSize * 2, PROT_READ | PROT_WRITE) == 0) {
        uint32_t* pDnsAddr = reinterpret_cast<uint32_t*>(ctx.baseAddr + 0x00021020);
        uint32_t* pDnsTime = reinterpret_cast<uint32_t*>(ctx.baseAddr + 0x00021024);
        *pDnsAddr = inet_addr("8.8.8.8");
        *pDnsTime = static_cast<uint32_t>(time(nullptr));
        LOGI("RedBox SLIRP Hook: Successfully seeded libslirp dns_addr to 8.8.8.8");
    } else {
        LOGW("RedBox SLIRP Hook: mprotect on dns_addr page failed (errno=%d)", errno);
    }

    // 2. Discover .rela.plt, .dynsym, .dynstr via PT_DYNAMIC
    const ElfW(Dyn)* dynamic = nullptr;
    for (size_t i = 0; i < ctx.phnum; ++i) {
        if (ctx.phdr[i].p_type == PT_DYNAMIC) {
            dynamic = reinterpret_cast<const ElfW(Dyn)*>(ctx.baseAddr + ctx.phdr[i].p_vaddr);
            break;
        }
    }

    const ElfW(Rela)* jmpRel = nullptr;
    size_t pltRelSz = 0;
    const ElfW(Sym)* symTab = nullptr;
    const char* strTab = nullptr;

    if (dynamic != nullptr) {
        for (const ElfW(Dyn)* d = dynamic; d->d_tag != DT_NULL; ++d) {
            if (d->d_tag == DT_JMPREL) {
                jmpRel = reinterpret_cast<const ElfW(Rela)*>(
                    (d->d_un.d_ptr >= ctx.baseAddr) ? d->d_un.d_ptr : (ctx.baseAddr + d->d_un.d_ptr)
                );
            } else if (d->d_tag == DT_PLTRELSZ) {
                pltRelSz = d->d_un.d_val;
            } else if (d->d_tag == DT_SYMTAB) {
                symTab = reinterpret_cast<const ElfW(Sym)*>(
                    (d->d_un.d_ptr >= ctx.baseAddr) ? d->d_un.d_ptr : (ctx.baseAddr + d->d_un.d_ptr)
                );
            } else if (d->d_tag == DT_STRTAB) {
                strTab = reinterpret_cast<const char*>(
                    (d->d_un.d_ptr >= ctx.baseAddr) ? d->d_un.d_ptr : (ctx.baseAddr + d->d_un.d_ptr)
                );
            }
        }
    }

    bool hookedStat = false;
    bool hookedFopen = false;
    bool hookedOpen = false;

    if (jmpRel != nullptr && symTab != nullptr && strTab != nullptr && pltRelSz > 0) {
        size_t count = pltRelSz / sizeof(ElfW(Rela));
        for (size_t i = 0; i < count; ++i) {
            const ElfW(Rela)& rel = jmpRel[i];
#if defined(__LP64__)
            uint32_t symIdx = ELF64_R_SYM(rel.r_info);
#else
            uint32_t symIdx = ELF32_R_SYM(rel.r_info);
#endif
            const char* symName = strTab + symTab[symIdx].st_name;

            uintptr_t gotAddr = (rel.r_offset >= ctx.baseAddr) ? rel.r_offset : (ctx.baseAddr + rel.r_offset);
            void** gotEntry = reinterpret_cast<void**>(gotAddr);

            auto patchGot = [&](void* hookFunc, void** origFunc) {
                uintptr_t pageStart = gotAddr & ~(pageSize - 1);
                if (mprotect(reinterpret_cast<void*>(pageStart), pageSize * 2, PROT_READ | PROT_WRITE) == 0) {
                    if (*origFunc == nullptr) {
                        *origFunc = *gotEntry;
                    }
                    *gotEntry = hookFunc;
                }
            };

            if (strcmp(symName, "stat") == 0) {
                patchGot(reinterpret_cast<void*>(redbox_slirp_hooked_stat), reinterpret_cast<void**>(&g_orig_stat));
                hookedStat = true;
                LOGI("RedBox SLIRP Hook: Hooked stat() at GOT 0x%" PRIxPTR, gotAddr);
            } else if (strcmp(symName, "fopen") == 0) {
                patchGot(reinterpret_cast<void*>(redbox_slirp_hooked_fopen), reinterpret_cast<void**>(&g_orig_fopen));
                hookedFopen = true;
                LOGI("RedBox SLIRP Hook: Hooked fopen() at GOT 0x%" PRIxPTR, gotAddr);
            } else if (strcmp(symName, "open") == 0) {
                patchGot(reinterpret_cast<void*>(redbox_slirp_hooked_open), reinterpret_cast<void**>(&g_orig_open));
                hookedOpen = true;
                LOGI("RedBox SLIRP Hook: Hooked open() at GOT 0x%" PRIxPTR, gotAddr);
            }
        }
    }

    // Static fallback offsets for libslirp.so arm64-v8a: stat=0x1E260, fopen=0x1E268, open=0x1E340
    if (!hookedStat) {
        uintptr_t gotAddr = ctx.baseAddr + 0x0001E260;
        uintptr_t pageStart = gotAddr & ~(pageSize - 1);
        if (mprotect(reinterpret_cast<void*>(pageStart), pageSize * 2, PROT_READ | PROT_WRITE) == 0) {
            void** gotEntry = reinterpret_cast<void**>(gotAddr);
            if (g_orig_stat == nullptr) g_orig_stat = reinterpret_cast<int(*)(const char*, struct stat*)>(*gotEntry);
            *gotEntry = reinterpret_cast<void*>(redbox_slirp_hooked_stat);
            LOGI("RedBox SLIRP Hook: Fallback hooked stat() at GOT 0x%" PRIxPTR, gotAddr);
        }
    }
    if (!hookedFopen) {
        uintptr_t gotAddr = ctx.baseAddr + 0x0001E268;
        uintptr_t pageStart = gotAddr & ~(pageSize - 1);
        if (mprotect(reinterpret_cast<void*>(pageStart), pageSize * 2, PROT_READ | PROT_WRITE) == 0) {
            void** gotEntry = reinterpret_cast<void**>(gotAddr);
            if (g_orig_fopen == nullptr) g_orig_fopen = reinterpret_cast<FILE*(*)(const char*, const char*)>(*gotEntry);
            *gotEntry = reinterpret_cast<void*>(redbox_slirp_hooked_fopen);
            LOGI("RedBox SLIRP Hook: Fallback hooked fopen() at GOT 0x%" PRIxPTR, gotAddr);
        }
    }
    if (!hookedOpen) {
        uintptr_t gotAddr = ctx.baseAddr + 0x0001E340;
        uintptr_t pageStart = gotAddr & ~(pageSize - 1);
        if (mprotect(reinterpret_cast<void*>(pageStart), pageSize * 2, PROT_READ | PROT_WRITE) == 0) {
            void** gotEntry = reinterpret_cast<void**>(gotAddr);
            if (g_orig_open == nullptr) g_orig_open = reinterpret_cast<int(*)(const char*, int, ...)>(*gotEntry);
            *gotEntry = reinterpret_cast<void*>(redbox_slirp_hooked_open);
            LOGI("RedBox SLIRP Hook: Fallback hooked open() at GOT 0x%" PRIxPTR, gotAddr);
        }
    }
}

static void* qemuHandle = nullptr;

typedef int (*RedBoxQemuRunFunc)(int argc, char** argv);

// QEMU ShutdownCause is generated by QAPI. In QEMU 11.1.1,
// SHUTDOWN_CAUSE_HOST_UI is enum value 5.
typedef void (*QemuSystemShutdownRequestFunc)(int reason);
static constexpr int REDBOX_SHUTDOWN_CAUSE_HOST_UI = 5;

typedef void (*QemuInputQueueBtnFunc)(
        void* console,
        int button,
        bool down
);

typedef void (*QemuInputEventSyncFunc)();
typedef void (*QemuInputEventSendKeyLinuxFunc)(
        void* console,
        unsigned int linuxKeyCode,
        bool down
);

typedef void (*QemuInputQueueRelFunc)(
        void* console,
        int axis,
        int value
);

typedef void (*QemuInputQueueAbsFunc)(
        void* console,
        int axis,
        int value,
        int min_val,
        int max_val
);

static RedBoxQemuRunFunc redBoxQemuRun = nullptr;

// v1.4.0 Performance & Control options (set via nativeConfigureV14Performance before launch)
static std::string g_usbController = "XHCI";
static std::string g_pointerMode = "Tablet";
static bool g_disableHpet = true;
static bool g_virtioIoThread = true;
static bool g_bigCorePinning = true;
static std::string g_portForwards;

static void applyBigCoreAffinity(int guestCores) {
    if (!g_bigCorePinning) {
        return;
    }
    std::vector<std::pair<int, long>> cpuFreqs;
    for (int cpu = 0; cpu < 32; ++cpu) {
        char path[128];
        std::snprintf(path, sizeof(path), "/sys/devices/system/cpu/cpu%d/cpufreq/cpuinfo_max_freq", cpu);
        FILE* f = std::fopen(path, "r");
        if (!f) continue;
        long freq = 0;
        if (std::fscanf(f, "%ld", &freq) == 1 && freq > 0) {
            cpuFreqs.emplace_back(cpu, freq);
        }
        std::fclose(f);
    }
    if (cpuFreqs.size() < 4) {
        return;
    }

    long minFreq = cpuFreqs[0].second;
    long maxFreq = cpuFreqs[0].second;
    for (const auto& entry : cpuFreqs) {
        minFreq = std::min(minFreq, entry.second);
        maxFreq = std::max(maxFreq, entry.second);
    }
    if (minFreq >= maxFreq) {
        return;
    }

    std::vector<int> bigCores;
    for (const auto& entry : cpuFreqs) {
        if (entry.second > minFreq) {
            bigCores.push_back(entry.first);
        }
    }

    // Only pin to performance cores when the VM core count fits inside the Big/Prime cluster;
    // for 6-8 core VMs, allow all cores so vCPU threads never starve.
    if (static_cast<int>(bigCores.size()) >= 2 && guestCores <= static_cast<int>(bigCores.size())) {
        cpu_set_t mask;
        CPU_ZERO(&mask);
        for (int cpu : bigCores) {
            CPU_SET(cpu, &mask);
        }
        if (sched_setaffinity(0, sizeof(mask), &mask) == 0) {
            LOGI("v1.4.0 Big.LITTLE affinity: pinned QEMU (%d vCPUs) to %zu performance cores (max=%ld kHz)",
                 guestCores, bigCores.size(), maxFreq);
        }
    } else {
        LOGI("v1.4.0 Big.LITTLE affinity: using full %zu-core topology (%zu performance cores detected) for %d vCPUs",
             cpuFreqs.size(), bigCores.size(), guestCores);
    }
}

static std::vector<std::string> parseValidHostFwdRules(const std::string& raw) {
    std::vector<std::string> rules;
    if (raw.empty()) return rules;

    std::stringstream ss(raw);
    std::string token;
    while (std::getline(ss, token, ',')) {
        // Trim whitespace
        token.erase(std::remove_if(token.begin(), token.end(),
                                   [](unsigned char c) { return std::isspace(c); }),
                    token.end());
        if (token.empty()) continue;

        // Expected format: proto:hostPort-guestPort (e.g. tcp:2222-22 or udp:19132-19132)
        size_t colonPos = token.find(':');
        size_t dashPos = token.find('-', colonPos == std::string::npos ? 0 : colonPos + 1);
        if (colonPos == std::string::npos || dashPos == std::string::npos) {
            LOGW("Ignoring invalid port forward rule: %s", token.c_str());
            continue;
        }
        std::string proto = token.substr(0, colonPos);
        std::transform(proto.begin(), proto.end(), proto.begin(),
                       [](unsigned char c) { return static_cast<char>(std::tolower(c)); });
        if (proto != "tcp" && proto != "udp") {
            LOGW("Ignoring unsupported protocol in port forward: %s", token.c_str());
            continue;
        }
        int hostPort = std::atoi(token.substr(colonPos + 1, dashPos - colonPos - 1).c_str());
        int guestPort = std::atoi(token.substr(dashPos + 1).c_str());
        if (hostPort < 1024 || hostPort > 65535 || guestPort < 1 || guestPort > 65535) {
            LOGW("Ignoring out-of-range port forward (host>=1024): %s", token.c_str());
            continue;
        }
        rules.emplace_back(
                "hostfwd=" + proto + "::" + std::to_string(hostPort) + "-:" + std::to_string(guestPort)
        );
    }
    return rules;
}

static bool startRedBoxRgeCapture() {
    redbox_rge_start();
    return true;
}

static void stopRedBoxRgeCapture() {
    redbox_rge_stop();
}
static QemuSystemShutdownRequestFunc qemuSystemShutdownRequest = nullptr;

static QemuInputQueueBtnFunc qemuInputQueueBtn = nullptr;
static QemuInputEventSyncFunc qemuInputEventSync = nullptr;
static QemuInputQueueRelFunc qemuInputQueueRel = nullptr;
static QemuInputQueueAbsFunc qemuInputQueueAbs = nullptr;
static QemuInputEventSendKeyLinuxFunc qemuInputEventSendKeyLinux = nullptr;

static std::atomic_bool qemuInitialized(false);
static std::atomic_bool qemuRunning(false);

static jobject redBoxDisplaySurface = nullptr;


struct RedBoxStdioCapture {
    int savedStdout = -1;
    int savedStderr = -1;
    int readFd = -1;
};

static void* redBoxStdioReader(void* opaque) {
    int fd = *static_cast<int*>(opaque);
    delete static_cast<int*>(opaque);

    char buffer[512];
    std::string pending;

    while (true) {
        ssize_t count = read(fd, buffer, sizeof(buffer));

        if (count <= 0) {
            break;
        }

        pending.append(buffer, static_cast<size_t>(count));

        size_t newlinePosition;

        while ((newlinePosition = pending.find('\n')) != std::string::npos) {
            std::string line = pending.substr(0, newlinePosition);
            pending.erase(0, newlinePosition + 1);

            if (!line.empty()) {
                __android_log_print(
                        ANDROID_LOG_ERROR,
                        "RedBoxQEMU-STDERR",
                        "%s",
                        line.c_str()
                );
            }
        }
    }

    if (!pending.empty()) {
        __android_log_print(
                ANDROID_LOG_ERROR,
                "RedBoxQEMU-STDERR",
                "%s",
                pending.c_str()
        );
    }

    close(fd);
    return nullptr;
}

static bool startQemuStdioCapture(
        RedBoxStdioCapture& capture
) {
    int pipeFds[2];

    if (pipe(pipeFds) != 0) {
        LOGE(
                "pipe() failed for QEMU stdio capture: errno=%d",
                errno
        );
        return false;
    }

    capture.savedStdout = dup(STDOUT_FILENO);
    capture.savedStderr = dup(STDERR_FILENO);

    if (capture.savedStdout < 0 ||
        capture.savedStderr < 0) {

        LOGE(
                "dup() failed for QEMU stdio capture: errno=%d",
                errno
        );

        close(pipeFds[0]);
        close(pipeFds[1]);

        if (capture.savedStdout >= 0) {
            close(capture.savedStdout);
            capture.savedStdout = -1;
        }

        if (capture.savedStderr >= 0) {
            close(capture.savedStderr);
            capture.savedStderr = -1;
        }

        return false;
    }

    if (dup2(pipeFds[1], STDOUT_FILENO) < 0 ||
        dup2(pipeFds[1], STDERR_FILENO) < 0) {

        LOGE(
                "dup2() failed for QEMU stdio capture: errno=%d",
                errno
        );

        dup2(capture.savedStdout, STDOUT_FILENO);
        dup2(capture.savedStderr, STDERR_FILENO);

        close(pipeFds[0]);
        close(pipeFds[1]);
        close(capture.savedStdout);
        close(capture.savedStderr);

        capture.savedStdout = -1;
        capture.savedStderr = -1;

        return false;
    }

    close(pipeFds[1]);

    capture.readFd = pipeFds[0];

    int* readerFd =
            new int(capture.readFd);

    pthread_t readerThread;

    int threadResult =
            pthread_create(
                    &readerThread,
                    nullptr,
                    redBoxStdioReader,
                    readerFd
            );

    if (threadResult != 0) {
        LOGE(
                "pthread_create() failed for QEMU stdio capture: %d",
                threadResult
        );

        delete readerFd;

        dup2(capture.savedStdout, STDOUT_FILENO);
        dup2(capture.savedStderr, STDERR_FILENO);

        close(capture.readFd);
        close(capture.savedStdout);
        close(capture.savedStderr);

        capture.readFd = -1;
        capture.savedStdout = -1;
        capture.savedStderr = -1;

        return false;
    }

    pthread_detach(readerThread);

    LOGI(
            "QEMU stdout/stderr capture enabled -> RedBoxQEMU-STDERR"
    );

    return true;
}

static void stopQemuStdioCapture(
        RedBoxStdioCapture& capture
) {
    fflush(stdout);
    fflush(stderr);

    if (capture.savedStdout >= 0) {
        dup2(
                capture.savedStdout,
                STDOUT_FILENO
        );

        close(capture.savedStdout);
        capture.savedStdout = -1;
    }

    if (capture.savedStderr >= 0) {
        dup2(
                capture.savedStderr,
                STDERR_FILENO
        );

        close(capture.savedStderr);
        capture.savedStderr = -1;
    }

    capture.readFd = -1;
}

static std::string jstringToString(
        JNIEnv* env,
        jstring value
) {
    if (value == nullptr) {
        return "";
    }

    const char* chars =
            env->GetStringUTFChars(
                    value,
                    nullptr
            );

    if (chars == nullptr) {
        return "";
    }

    std::string result(chars);

    env->ReleaseStringUTFChars(
            value,
            chars
    );

    return result;
}

/*
 * Split RedBox's custom QEMU parameter field into argv entries without
 * invoking a shell. Spaces separate arguments; single/double quotes preserve
 * spaces; a backslash escapes the following character.
 */
static std::vector<std::string> parseQemuParams(
        const std::string& input
) {
    std::vector<std::string> result;
    std::string current;
    bool inSingleQuote = false;
    bool inDoubleQuote = false;
    bool escaping = false;

    for (char c : input) {
        if (escaping) {
            current.push_back(c);
            escaping = false;
            continue;
        }

        if (c == '\\' && !inSingleQuote) {
            escaping = true;
            continue;
        }

        if (c == '\'' && !inDoubleQuote) {
            inSingleQuote = !inSingleQuote;
            continue;
        }

        if (c == '"' && !inSingleQuote) {
            inDoubleQuote = !inDoubleQuote;
            continue;
        }

        if (std::isspace(static_cast<unsigned char>(c)) &&
            !inSingleQuote &&
            !inDoubleQuote) {
            if (!current.empty()) {
                result.emplace_back(current);
                current.clear();
            }
            continue;
        }

        current.push_back(c);
    }

    if (escaping) {
        current.push_back('\\');
    }

    if (!current.empty()) {
        result.emplace_back(current);
    }

    return result;
}

static std::string getAppFilesDirectory(
        JNIEnv* env,
        jobject thiz
) {
    jclass activityClass =
            env->GetObjectClass(thiz);

    if (activityClass == nullptr) {
        LOGE("Could not get Activity class");
        return "";
    }

    jmethodID getFilesDirMethod =
            env->GetMethodID(
                    activityClass,
                    "getFilesDir",
                    "()Ljava/io/File;"
            );

    if (getFilesDirMethod == nullptr) {
        LOGE("Could not find Context.getFilesDir()");
        env->DeleteLocalRef(activityClass);
        return "";
    }

    jobject filesDirObject =
            env->CallObjectMethod(
                    thiz,
                    getFilesDirMethod
            );

    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        env->DeleteLocalRef(activityClass);
        return "";
    }

    if (filesDirObject == nullptr) {
        LOGE("getFilesDir() returned null");
        env->DeleteLocalRef(activityClass);
        return "";
    }

    jclass fileClass =
            env->FindClass(
                    "java/io/File"
            );

    if (fileClass == nullptr) {
        LOGE("Could not find java.io.File");
        env->DeleteLocalRef(filesDirObject);
        env->DeleteLocalRef(activityClass);
        return "";
    }

    jmethodID getAbsolutePathMethod =
            env->GetMethodID(
                    fileClass,
                    "getAbsolutePath",
                    "()Ljava/lang/String;"
            );

    if (getAbsolutePathMethod == nullptr) {
        LOGE("Could not find File.getAbsolutePath()");
        env->DeleteLocalRef(fileClass);
        env->DeleteLocalRef(filesDirObject);
        env->DeleteLocalRef(activityClass);
        return "";
    }

    jstring pathString =
            static_cast<jstring>(
                    env->CallObjectMethod(
                            filesDirObject,
                            getAbsolutePathMethod
                    )
            );

    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        env->DeleteLocalRef(fileClass);
        env->DeleteLocalRef(filesDirObject);
        env->DeleteLocalRef(activityClass);
        return "";
    }

    if (pathString == nullptr) {
        LOGE("getAbsolutePath() returned null");
        env->DeleteLocalRef(fileClass);
        env->DeleteLocalRef(filesDirObject);
        env->DeleteLocalRef(activityClass);
        return "";
    }

    const char* pathChars =
            env->GetStringUTFChars(
                    pathString,
                    nullptr
            );

    if (pathChars == nullptr) {
        LOGE("Could not read files directory path");
        env->DeleteLocalRef(pathString);
        env->DeleteLocalRef(fileClass);
        env->DeleteLocalRef(filesDirObject);
        env->DeleteLocalRef(activityClass);
        return "";
    }

    std::string result(pathChars);

    env->ReleaseStringUTFChars(
            pathString,
            pathChars
    );

    env->DeleteLocalRef(pathString);
    env->DeleteLocalRef(fileClass);
    env->DeleteLocalRef(filesDirObject);
    env->DeleteLocalRef(activityClass);

    return result;
}

static int openAndroidFd(
        JNIEnv* env,
        jobject thiz,
        const std::string& androidPath
) {
    if (androidPath.empty()) {
        return -1;
    }

    jclass activityClass =
            env->GetObjectClass(thiz);

    if (activityClass == nullptr) {
        LOGE("Could not obtain MainActivity class for get_fd()");
        return -1;
    }

    jmethodID getFdMethod =
            env->GetMethodID(
                    activityClass,
                    "get_fd",
                    "(Ljava/lang/String;)I"
            );

    if (getFdMethod == nullptr) {
        LOGE("Could not find MainActivity.get_fd(String)");

        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
        }

        env->DeleteLocalRef(activityClass);
        return -1;
    }

    jstring pathString =
            env->NewStringUTF(
                    androidPath.c_str()
            );

    if (pathString == nullptr) {
        LOGE("Could not create Java string for Android file path");
        env->DeleteLocalRef(activityClass);
        return -1;
    }

    jint fd =
            env->CallIntMethod(
                    thiz,
                    getFdMethod,
                    pathString
            );

    env->DeleteLocalRef(pathString);
    env->DeleteLocalRef(activityClass);

    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        LOGE("MainActivity.get_fd() threw an exception");
        return -1;
    }

    if (fd < 0) {
        LOGE("MainActivity.get_fd() failed");
        return -1;
    }

    LOGI(
            "Android file opened -> FD %d",
            static_cast<int>(fd)
    );

    return static_cast<int>(fd);
}

static void closeAndroidFd(
        JNIEnv* env,
        jobject thiz,
        int fd
) {
    if (fd < 0) {
        return;
    }

    jclass activityClass =
            env->GetObjectClass(thiz);

    if (activityClass == nullptr) {
        LOGE("Could not obtain MainActivity class for close_fd()");
        return;
    }

    jmethodID closeFdMethod =
            env->GetMethodID(
                    activityClass,
                    "close_fd",
                    "(I)I"
            );

    if (closeFdMethod == nullptr) {
        LOGE("Could not find MainActivity.close_fd(Int)");

        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
        }

        env->DeleteLocalRef(activityClass);
        return;
    }

    jint result =
            env->CallIntMethod(
                    thiz,
                    closeFdMethod,
                    static_cast<jint>(fd)
            );

    env->DeleteLocalRef(activityClass);

    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();
        LOGE("MainActivity.close_fd() threw an exception");
        return;
    }

    LOGI(
            "Android FD %d close result: %d",
            fd,
            static_cast<int>(result)
    );
}

static bool loadQemuEngine() {
    if (qemuHandle != nullptr) {
        return redBoxQemuRun != nullptr;
    }

    LOGI("Loading QEMU 11.1.1 engine...");

    qemuHandle =
            dlopen(
                    "libqemu-system-x86_64.so",
                    RTLD_NOW | RTLD_LOCAL
            );

    if (qemuHandle == nullptr) {
        const char* error = dlerror();

        LOGE(
                "QEMU dlopen failed: %s",
                error != nullptr
                ? error
                : "unknown error"
        );

        return false;
    }

    dlerror();

    redBoxQemuRun =
            reinterpret_cast<RedBoxQemuRunFunc>(
                    dlsym(
                            qemuHandle,
                            "redbox_qemu_run"
                    )
            );

    const char* runError = dlerror();

    if (runError != nullptr ||
        redBoxQemuRun == nullptr) {

        LOGE(
                "Could not find redbox_qemu_run: %s",
                runError != nullptr
                ? runError
                : "unknown error"
        );

        dlclose(qemuHandle);
        qemuHandle = nullptr;
        redBoxQemuRun = nullptr;

        return false;
    }

    // Initialize RedBox Graphics Engine (RGE) with QEMU symbols
    if (redbox_rge_init(qemuHandle)) {
        LOGI("RGE engine successfully initialized with QEMU handle");
    } else {
        LOGI("RGE engine symbols partially resolved or pending");
    }

    // Install SLIRP network hooks and seed DNS cache for guest internet
    installSlirpNetworkHooks();

    dlerror();

    qemuInputQueueBtn =
            reinterpret_cast<QemuInputQueueBtnFunc>(
                    dlsym(
                            qemuHandle,
                            "qemu_input_queue_btn"
                    )
            );

    const char* mouseBtnError = dlerror();

    dlerror();

    qemuInputEventSync =
            reinterpret_cast<QemuInputEventSyncFunc>(
                    dlsym(
                            qemuHandle,
                            "qemu_input_event_sync"
                    )
            );

    const char* mouseSyncError = dlerror();

    dlerror();

    qemuInputQueueRel =
            reinterpret_cast<QemuInputQueueRelFunc>(
                    dlsym(
                            qemuHandle,
                            "qemu_input_queue_rel"
                    )
            );

    const char* mouseRelError = dlerror();

    dlerror();

    qemuInputQueueAbs =
            reinterpret_cast<QemuInputQueueAbsFunc>(
                    dlsym(
                            qemuHandle,
                            "qemu_input_queue_abs"
                    )
            );

    const char* mouseAbsError = dlerror();
    if (qemuInputQueueAbs != nullptr && mouseAbsError == nullptr) {
        LOGI("qemu_input_queue_abs found (Direct Touch enabled)");
    } else {
        LOGW("qemu_input_queue_abs unavailable: %s", mouseAbsError != nullptr ? mouseAbsError : "symbol missing");
    }

    dlerror();

    qemuInputEventSendKeyLinux =
            reinterpret_cast<QemuInputEventSendKeyLinuxFunc>(
                    dlsym(
                            qemuHandle,
                            "qemu_input_event_send_key_linux"
                    )
            );

    const char* keyboardError = dlerror();

    dlerror();

    qemuSystemShutdownRequest =
            reinterpret_cast<QemuSystemShutdownRequestFunc>(
                    dlsym(
                            qemuHandle,
                            "qemu_system_shutdown_request"
                    )
            );

    const char* shutdownError = dlerror();

    LOGI("QEMU 11.1.1 engine loaded");
    LOGI("redbox_qemu_run found");

    if (qemuInputQueueBtn != nullptr &&
        mouseBtnError == nullptr) {
        LOGI("qemu_input_queue_btn found");
    } else {
        LOGE(
                "qemu_input_queue_btn unavailable: %s",
                mouseBtnError != nullptr
                ? mouseBtnError
                : "symbol missing"
        );
    }

    if (qemuInputEventSync != nullptr &&
        mouseSyncError == nullptr) {
        LOGI("qemu_input_event_sync found");
    } else {
        LOGE(
                "qemu_input_event_sync unavailable: %s",
                mouseSyncError != nullptr
                ? mouseSyncError
                : "symbol missing"
        );
    }

    if (qemuInputQueueRel != nullptr &&
        mouseRelError == nullptr) {
        LOGI("qemu_input_queue_rel found");
    } else {
        LOGE(
                "qemu_input_queue_rel unavailable: %s",
                mouseRelError != nullptr
                ? mouseRelError
                : "symbol missing"
        );
    }

    if (qemuInputEventSendKeyLinux != nullptr &&
        keyboardError == nullptr) {
        LOGI("qemu_input_event_send_key_linux found");
    } else {
        LOGE(
                "qemu_input_event_send_key_linux unavailable: %s",
                keyboardError != nullptr
                ? keyboardError
                : "symbol missing"
        );
    }

    if (qemuSystemShutdownRequest != nullptr &&
        shutdownError == nullptr) {
        LOGI("qemu_system_shutdown_request found");
    } else {
        LOGE(
                "qemu_system_shutdown_request unavailable: %s",
                shutdownError != nullptr
                ? shutdownError
                : "symbol missing"
        );
    }

    return true;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuStop(
        JNIEnv* env,
        jobject thiz
) {
    (void) env;
    (void) thiz;

    if (!qemuRunning.load()) {
        LOGI("QEMU stop ignored: no VM is running");
        return JNI_TRUE;
    }

    if (!loadQemuEngine() || qemuSystemShutdownRequest == nullptr) {
        LOGE("QEMU stop failed: shutdown function unavailable");
        return JNI_FALSE;
    }

    LOGI("Requesting QEMU shutdown from RedBox UI");
    redbox_rge_stop();
    qemuSystemShutdownRequest(REDBOX_SHUTDOWN_CAUSE_HOST_UI);
    return JNI_TRUE;
}

extern "C"
JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeSetDisplaySurface(
        JNIEnv* env,
        jobject thiz,
        jobject surface
) {
    (void) thiz;

    if (redBoxDisplaySurface != nullptr) {
        env->DeleteGlobalRef(
                redBoxDisplaySurface
        );

        redBoxDisplaySurface = nullptr;

        LOGI(
                "Previous Android display Surface released"
        );
    }

    if (surface != nullptr) {
        redBoxDisplaySurface =
                env->NewGlobalRef(
                        surface
                );

        if (redBoxDisplaySurface != nullptr) {
            LOGI(
                    "Android display Surface received by native C++"
            );
        } else {
            LOGE(
                    "Failed to create global reference for Android display Surface"
            );
        }
    } else {
        LOGI(
                "Android display Surface cleared in native C++"
        );
    }

    // Forward display surface to RedBox Graphics Engine
    redbox_rge_set_surface(env, surface);
}

/*
 * RedBox Part 2F:
 * QEMU now runs inside QemuService (:qemu).
 * Forward the service Surface call through the existing
 * MainActivity Surface implementation.
 */
extern "C"
JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeSetDisplaySurface(
        JNIEnv* env,
        jobject thiz,
        jobject surface
) {
    LOGI("QemuService nativeSetDisplaySurface() bridge called");

    Java_com_rimvydop_redboxpcemulator_MainActivity_nativeSetDisplaySurface(
            env,
            thiz,
            surface
    );
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuMouseMove(
        JNIEnv* env,
        jobject thiz,
        jint deltaX,
        jint deltaY
) {
    (void) env;
    (void) thiz;

    if (!qemuRunning.load()) {
        return JNI_FALSE;
    }

    if (!loadQemuEngine()) {
        return JNI_FALSE;
    }

    if (qemuInputQueueRel == nullptr ||
        qemuInputEventSync == nullptr) {
        LOGE(
                "Mouse move ignored: QEMU relative input symbols unavailable"
        );
        return JNI_FALSE;
    }

    if (deltaX != 0) {
        qemuInputQueueRel(
                nullptr,
                0,
                static_cast<int>(deltaX)
        );
    }

    if (deltaY != 0) {
        qemuInputQueueRel(
                nullptr,
                1,
                static_cast<int>(deltaY)
        );
    }

    if (deltaX != 0 || deltaY != 0) {
        qemuInputEventSync();
    }

    return JNI_TRUE;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuMouseAbs(
        JNIEnv* env,
        jobject thiz,
        jint xNorm,
        jint yNorm
) {
    (void) env;
    (void) thiz;

    if (!qemuRunning.load() || !loadQemuEngine()) {
        return JNI_FALSE;
    }

    if (qemuInputQueueAbs == nullptr || qemuInputEventSync == nullptr) {
        return JNI_FALSE;
    }

    const int clampedX = std::clamp(static_cast<int>(xNorm), 0, 32767);
    const int clampedY = std::clamp(static_cast<int>(yNorm), 0, 32767);

    qemuInputQueueAbs(nullptr, 0, clampedX, 0, 32767);
    qemuInputQueueAbs(nullptr, 1, clampedY, 0, 32767);
    qemuInputEventSync();
    return JNI_TRUE;
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuMouseButton(
        JNIEnv* env,
        jobject thiz,
        jint button,
        jboolean down
) {
    (void) env;
    (void) thiz;

    if (!qemuRunning.load()) {
        LOGE("Mouse button ignored: QEMU is not running");
        return JNI_FALSE;
    }

    if (!loadQemuEngine()) {
        LOGE("Mouse button ignored: QEMU engine unavailable");
        return JNI_FALSE;
    }

    if (qemuInputQueueBtn == nullptr ||
        qemuInputEventSync == nullptr) {
        LOGE(
                "Mouse button ignored: QEMU input symbols unavailable"
        );
        return JNI_FALSE;
    }

    if (button < 0 || button > 2) {
        LOGE(
                "Mouse button ignored: invalid button %d",
                static_cast<int>(button)
        );
        return JNI_FALSE;
    }

    qemuInputQueueBtn(
            nullptr,
            static_cast<int>(button),
            down == JNI_TRUE
    );

    qemuInputEventSync();

    LOGI(
            "QEMU mouse button %d -> %s",
            static_cast<int>(button),
            down == JNI_TRUE ? "DOWN" : "UP"
    );

    return JNI_TRUE;
}

static int androidKeyCodeToLinuxKeyCode(int keyCode) {
    switch (keyCode) {
        case 7: return 11;  // 0
        case 8: return 2;   // 1
        case 9: return 3;   // 2
        case 10: return 4;  // 3
        case 11: return 5;  // 4
        case 12: return 6;  // 5
        case 13: return 7;  // 6
        case 14: return 8;  // 7
        case 15: return 9;  // 8
        case 16: return 10; // 9
        case 29: return 30; // A
        case 30: return 48; // B
        case 31: return 46; // C
        case 32: return 32; // D
        case 33: return 18; // E
        case 34: return 33; // F
        case 35: return 34; // G
        case 36: return 35; // H
        case 37: return 23; // I
        case 38: return 36; // J
        case 39: return 37; // K
        case 40: return 38; // L
        case 41: return 50; // M
        case 42: return 49; // N
        case 43: return 24; // O
        case 44: return 25; // P
        case 45: return 16; // Q
        case 46: return 19; // R
        case 47: return 31; // S
        case 48: return 20; // T
        case 49: return 22; // U
        case 50: return 47; // V
        case 51: return 17; // W
        case 52: return 45; // X
        case 53: return 21; // Y
        case 54: return 44; // Z
        case 55: return 51; // comma
        case 56: return 52; // period
        case 57: return 56; // left alt
        case 58: return 100; // right alt
        case 59: return 42; // left shift
        case 60: return 54; // right shift
        case 61: return 15; // tab
        case 62: return 57; // space
        case 66: return 28; // enter
        case 67: return 14; // backspace
        case 68: return 41; // grave
        case 69: return 12; // minus
        case 70: return 13; // equals
        case 71: return 26; // [
        case 72: return 27; // ]
        case 73: return 43; // backslash
        case 74: return 39; // semicolon
        case 75: return 40; // apostrophe
        case 76: return 53; // slash
        case 19: return 103; // up
        case 20: return 108; // down
        case 21: return 105; // left
        case 22: return 106; // right
        case 111: return 1; // escape
        case 112: return 111; // forward delete
        case 113: return 29; // left ctrl
        case 114: return 97; // right ctrl
        case 115: return 58; // caps lock
        case 117: return 125; // left meta / Windows key
        case 118: return 126; // right meta / Windows key
        case 120: return 99;  // SysRq / PrintScreen
        case 122: return 102; // home
        case 123: return 107; // end
        case 124: return 110; // insert
        case 92: return 104; // page up
        case 93: return 109; // page down
        case 131: return 59; // F1
        case 132: return 60; // F2
        case 133: return 61; // F3
        case 134: return 62; // F4
        case 135: return 63; // F5
        case 136: return 64; // F6
        case 137: return 65; // F7
        case 138: return 66; // F8
        case 139: return 67; // F9
        case 140: return 68; // F10
        case 141: return 87; // F11
        case 142: return 88; // F12
        default: return -1;
    }
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuKeyboardKey(
        JNIEnv* env,
        jobject thiz,
        jint androidKeyCode,
        jboolean down
) {
    (void) env;
    (void) thiz;

    if (!qemuRunning.load() || !loadQemuEngine()) {
        return JNI_FALSE;
    }

    if (qemuInputEventSendKeyLinux == nullptr) {
        LOGE("Keyboard input unavailable: QEMU Linux-key input symbol missing");
        return JNI_FALSE;
    }

    const int linuxKeyCode =
            androidKeyCodeToLinuxKeyCode(
                    static_cast<int>(androidKeyCode)
            );

    if (linuxKeyCode < 0) {
        LOGE(
                "Ignoring unsupported Android keyboard key code: %d",
                static_cast<int>(androidKeyCode)
        );
        return JNI_FALSE;
    }

    qemuInputEventSendKeyLinux(
            nullptr,
            static_cast<unsigned int>(linuxKeyCode),
            down == JNI_TRUE
    );

    return JNI_TRUE;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuStatus(
        JNIEnv* env,
        jobject thiz
) {
    (void) thiz;

    if (!loadQemuEngine()) {
        return env->NewStringUTF(
                "QEMU 11.1.1 Load Failed"
        );
    }

    if (qemuRunning.load()) {
        return env->NewStringUTF(
                "QEMU 11.1.1 Engine Running"
        );
    }

    if (qemuInitialized.load()) {
        return env->NewStringUTF(
                "QEMU 11.1.1 Engine Initialized"
        );
    }

    return env->NewStringUTF(
            "QEMU 11.1.1 Engine Loaded Successfully"
    );
}

extern "C"
JNIEXPORT jstring JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuStart(
        JNIEnv* env,
        jobject thiz,
        jint ramMb,
        jint cpuCores,
        jstring diskUriJava,
        jstring diskImageNameJava,
        jstring isoUriJava,
        jstring driverIsoUriJava,
        jstring sharedDiskUriJava,
        jstring sharedDiskImageNameJava,
        jboolean sharedFolderEnabledJava,
        jstring cpuModelJava,
        jstring cpuFlagsJava,
        jint tcgCacheMb,
        jboolean multiThreadedTcg,
        jstring machineTypeJava,
        jstring diskInterfaceJava,
        jstring displayAdapterJava,
        jboolean threeDAccelerationJava,
        jboolean networkEnabledJava,
        jstring networkAdapterJava,
        jstring networkModeJava,
        jstring qemuParamsJava,
        jstring biosDateJava,
        jstring soundCardJava,
        jstring bootPriorityJava,
        jstring firmwareModeJava
) {
    LOGI("=================================");
    LOGI("RedBox QEMU 11.1.1 SDL WINDOWS + ISO TEST");
    LOGI("Android fd-set + VHD + AHCI + optional ISO CD-ROM");
    LOGI("=================================");

    if (!loadQemuEngine()) {
        return env->NewStringUTF(
                "QEMU Disk Test Failed: engine could not be loaded"
        );
    }

    if (qemuRunning.load()) {
        return env->NewStringUTF(
                "QEMU Engine Already Running"
        );
    }

    if (qemuInitialized.load()) {
        return env->NewStringUTF(
                "QEMU Engine Already Initialized"
        );
    }

    std::string diskUri =
            jstringToString(
                    env,
                    diskUriJava
            );

    std::string diskImageName =
            jstringToString(
                    env,
                    diskImageNameJava
            );

    std::string isoUri =
            jstringToString(
                    env,
                    isoUriJava
            );

    std::string driverIsoUri =
            jstringToString(
                    env,
                    driverIsoUriJava
            );

    std::string sharedDiskUri =
            jstringToString(
                    env,
                    sharedDiskUriJava
            );

    std::string sharedDiskImageName =
            jstringToString(
                    env,
                    sharedDiskImageNameJava
            );

    const bool sharedFolderEnabled =
            sharedFolderEnabledJava == JNI_TRUE;

    std::string cpuModel =
            jstringToString(
                    env,
                    cpuModelJava
            );

    std::string cpuFlags =
            jstringToString(
                    env,
                    cpuFlagsJava
            );

    std::string machineType =
            jstringToString(
                    env,
                    machineTypeJava
            );

    std::string diskInterface =
            jstringToString(
                    env,
                    diskInterfaceJava
            );

    std::string displayAdapter =
            jstringToString(
                    env,
                    displayAdapterJava
            );

    const bool networkEnabled =
            networkEnabledJava == JNI_TRUE;

    std::string networkAdapter =
            jstringToString(
                    env,
                    networkAdapterJava
            );

    std::string networkMode =
            jstringToString(
                    env,
                    networkModeJava
            );

    std::string qemuParams =
            jstringToString(
                    env,
                    qemuParamsJava
            );

    std::string biosDate =
            jstringToString(
                    env,
                    biosDateJava
            );

    std::string soundCard =
            jstringToString(
                    env,
                    soundCardJava
            );

    std::string bootPriority =
            jstringToString(
                    env,
                    bootPriorityJava
            );

    std::string firmwareMode =
            jstringToString(
                    env,
                    firmwareModeJava
            );

    if (firmwareMode != "UEFI (EDK2)") {
        firmwareMode = "Legacy BIOS";
    }

    if (bootPriority != "Hard Disk First" &&
        bootPriority != "CD/DVD ISO First") {
        bootPriority = "Hard Disk First";
    }

    if (soundCard != "Intel HDA" &&
        soundCard != "AC97" &&
        soundCard != "Sound Blaster 16" &&
        soundCard != "None (Max Speed)") {
        soundCard = "Intel HDA";
    }

    if (networkAdapter != "Realtek RTL8139" &&
        networkAdapter != "Intel E1000" &&
        networkAdapter != "Intel E1000E" &&
        networkAdapter != "AMD PCnet" &&
        networkAdapter != "VirtIO Network" &&
        networkAdapter != "NE2000 (PCI)") {
        networkAdapter = "Intel E1000";
    }

    if (networkMode != "User (NAT)") {
        networkMode = "User (NAT)";
    }

    if (displayAdapter != "Bochs Display" &&
        displayAdapter != "VirtIO VGA" &&
        displayAdapter != "Cirrus VGA") {
        displayAdapter = "Standard VGA";
    }

    const bool threeDAcceleration =
            threeDAccelerationJava == JNI_TRUE &&
            displayAdapter == "VirtIO VGA";

    if (diskInterface != "IDE" &&
        diskInterface != "VirtIO Block" &&
        diskInterface != "VirtIO SCSI") {
        diskInterface = "AHCI";
    }

    const std::vector<std::string> allowedCpuModels = {
            "Default",
            "n270",
            "coreduo",
            "core2duo",
            "Penryn",
            "Nehalem",
            "Westmere",
            "SandyBridge",
            "IvyBridge",
            "Haswell",
            "Broadwell",
            "Skylake-Client",
            "Skylake-Server",
            "Cascadelake-Server",
            "Icelake-Server",
            "SapphireRapids",
            "EPYC",
            "EPYC-Rome",
            "EPYC-Milan",
            "EPYC-Genoa",
            "qemu64",
            "max"
    };

    if (std::find(allowedCpuModels.begin(), allowedCpuModels.end(), cpuModel) == allowedCpuModels.end()) {
        LOGW("Unsupported CPU model '%s'; falling back to Default", cpuModel.c_str());
        cpuModel = "Default";
    }

    if (machineType != "q35" && machineType != "isapc") {
        machineType = "pc";
    }

    // Legacy IDE attachment uses the PC/i440FX or ISA PC IDE buses.
    if (diskInterface == "IDE" && machineType == "q35") {
        LOGI("IDE selected with Q35; falling back to machine=pc");
        machineType = "pc";
    }
    if (machineType == "isapc" && diskInterface != "IDE") {
        LOGI("ISA PC requires IDE; switching disk interface to IDE");
        diskInterface = "IDE";
    }

    const int safeCpuCores =
            cpuCores > 0 ? std::min(static_cast<int>(cpuCores), 8) : 1;

    int safeTcgCacheMb =
            static_cast<int>(tcgCacheMb);

    // Experimental TCG cache sizes, including a 2048 MB stress test.
    if (safeTcgCacheMb != 128 &&
        safeTcgCacheMb != 256 &&
        safeTcgCacheMb != 512 &&
        safeTcgCacheMb != 1024 &&
        safeTcgCacheMb != 2048) {
        safeTcgCacheMb = 256;
    }

    // v1.3.0: 6 & 8 core MTTCG optimization — ensure sufficient translation block cache
    // so multi-core guest execution does not stall on frequent TB flushes.
    if (safeCpuCores >= 6 && safeTcgCacheMb < 512) {
        LOGI(
                "v1.3.0 Multi-core TCG boost: raising TB cache from %d MB to 512 MB for %d cores",
                safeTcgCacheMb,
                safeCpuCores
        );
        safeTcgCacheMb = 512;
    }

    const int safeGuestRamMb =
            ramMb > 0 ? static_cast<int>(ramMb) : 512;
    LOGI(
            "TCG cache effective: %d MB (guest RAM=%d MB, cores=%d)",
            safeTcgCacheMb,
            safeGuestRamMb,
            safeCpuCores
    );

    // Avoid cross-thread MTTCG barrier overhead when running a single vCPU core.
    const bool useMultiThreadedTcg =
            (multiThreadedTcg == JNI_TRUE) && (safeCpuCores > 1);

    // CPU flags are stored as comma-separated names and validated here.
    const std::vector<std::string> allowedCpuFlags = {
            "sse3",
            "ssse3",
            "sse4.1",
            "sse4.2",
            "popcnt",
            "aes",
            "avx"
    };

    std::vector<std::string> enabledCpuFlags;
    std::string currentCpuFlag;

    auto appendCpuFlagIfAllowed = [&]() {
        if (currentCpuFlag.empty()) {
            return;
        }

        currentCpuFlag.erase(
                std::remove_if(
                        currentCpuFlag.begin(),
                        currentCpuFlag.end(),
                        [](unsigned char c) { return std::isspace(c); }
                ),
                currentCpuFlag.end()
        );

        if (std::find(
                allowedCpuFlags.begin(),
                allowedCpuFlags.end(),
                currentCpuFlag
        ) != allowedCpuFlags.end()) {
            enabledCpuFlags.emplace_back(currentCpuFlag);
        } else {
            LOGE("Ignoring unsupported CPU flag: %s", currentCpuFlag.c_str());
        }

        currentCpuFlag.clear();
    };

    for (char c : cpuFlags) {
        if (c == ',') {
            appendCpuFlagIfAllowed();
        } else {
            currentCpuFlag.push_back(c);
        }
    }
    appendCpuFlagIfAllowed();

    LOGI(
            "Performance: cpu=%s, tcg-cache=%dMB, mtTCG=%s, machine=%s, disk=%s, display=%s",
            cpuModel.c_str(),
            safeTcgCacheMb,
            useMultiThreadedTcg ? "on" : "off",
            machineType.c_str(),
            diskInterface.c_str(),
            displayAdapter.c_str()
    );

    LOGI(
            "Network: enabled=%s, adapter=%s, mode=%s",
            networkEnabled ? "yes" : "no",
            networkAdapter.c_str(),
            networkMode.c_str()
    );

    if (diskUri.empty()) {
        return env->NewStringUTF(
                "QEMU Disk Test Failed: no disk image selected"
        );
    }

    /*
     * Select the QEMU block format from the user-visible filename.
     *
     * RedBox previously hardcoded format=vpc for every disk. That is correct
     * for .vhd files, but a .qcow2 file must be opened with format=qcow2.
     * Passing a QCOW2 image to the VPC driver can make QEMU fail during VM
     * startup.
     */
    std::string lowerDiskName = diskImageName;

    std::transform(
            lowerDiskName.begin(),
            lowerDiskName.end(),
            lowerDiskName.begin(),
            [](unsigned char c) {
                return static_cast<char>(std::tolower(c));
            }
    );

    std::string diskFormat;

    if (lowerDiskName.size() >= 6 &&
        lowerDiskName.compare(
                lowerDiskName.size() - 6,
                6,
                ".qcow2"
        ) == 0) {
        diskFormat = "qcow2";
    } else if (lowerDiskName.size() >= 5 &&
               lowerDiskName.compare(
                       lowerDiskName.size() - 5,
                       5,
                       ".qcow"
               ) == 0) {
        diskFormat = "qcow";
    } else if (lowerDiskName.size() >= 4 &&
               lowerDiskName.compare(
                       lowerDiskName.size() - 4,
                       4,
                       ".vdi"
               ) == 0) {
        diskFormat = "vdi";
    } else if (
            (lowerDiskName.size() >= 4 &&
             lowerDiskName.compare(
                     lowerDiskName.size() - 4,
                     4,
                     ".vhd"
             ) == 0) ||
            (lowerDiskName.size() >= 4 &&
             lowerDiskName.compare(
                     lowerDiskName.size() - 4,
                     4,
                     ".vpc"
             ) == 0)
            ) {
        diskFormat = "vpc";
    } else if (
            (lowerDiskName.size() >= 4 &&
             lowerDiskName.compare(
                     lowerDiskName.size() - 4,
                     4,
                     ".img"
             ) == 0) ||
            (lowerDiskName.size() >= 4 &&
             lowerDiskName.compare(
                     lowerDiskName.size() - 4,
                     4,
                     ".raw"
             ) == 0)
            ) {
        diskFormat = "raw";
    } else {
        /*
         * Keep the old RedBox behaviour for unknown extensions rather than
         * silently enabling QEMU format probing for writable disks.
         */
        diskFormat = "vpc";
    }

    LOGI(
            "Disk image: name=%s, format=%s",
            diskImageName.c_str(),
            diskFormat.c_str()
    );

    std::string sharedDiskFormat;

    if (!sharedDiskUri.empty()) {
        std::string lowerSharedDiskName = sharedDiskImageName;

        std::transform(
                lowerSharedDiskName.begin(),
                lowerSharedDiskName.end(),
                lowerSharedDiskName.begin(),
                [](unsigned char c) {
                    return static_cast<char>(std::tolower(c));
                }
        );

        if (lowerSharedDiskName.size() >= 6 &&
            lowerSharedDiskName.compare(lowerSharedDiskName.size() - 6, 6, ".qcow2") == 0) {
            sharedDiskFormat = "qcow2";
        } else if (lowerSharedDiskName.size() >= 5 &&
                   lowerSharedDiskName.compare(lowerSharedDiskName.size() - 5, 5, ".qcow") == 0) {
            sharedDiskFormat = "qcow";
        } else if (lowerSharedDiskName.size() >= 4 &&
                   lowerSharedDiskName.compare(lowerSharedDiskName.size() - 4, 4, ".vdi") == 0) {
            sharedDiskFormat = "vdi";
        } else if ((lowerSharedDiskName.size() >= 4 &&
                    lowerSharedDiskName.compare(lowerSharedDiskName.size() - 4, 4, ".vhd") == 0) ||
                   (lowerSharedDiskName.size() >= 4 &&
                    lowerSharedDiskName.compare(lowerSharedDiskName.size() - 4, 4, ".vpc") == 0)) {
            sharedDiskFormat = "vpc";
        } else if ((lowerSharedDiskName.size() >= 4 &&
                    lowerSharedDiskName.compare(lowerSharedDiskName.size() - 4, 4, ".img") == 0) ||
                   (lowerSharedDiskName.size() >= 4 &&
                    lowerSharedDiskName.compare(lowerSharedDiskName.size() - 4, 4, ".raw") == 0)) {
            sharedDiskFormat = "raw";
        } else {
            sharedDiskFormat = "raw";
        }

        LOGI(
                "Shared disk: name=%s, format=%s",
                sharedDiskImageName.c_str(),
                sharedDiskFormat.c_str()
        );
    }

    std::string appFilesDirectory =
            getAppFilesDirectory(
                    env,
                    thiz
            );

    if (appFilesDirectory.empty()) {
        return env->NewStringUTF(
                "QEMU Disk Test Failed: application directory unavailable"
        );
    }

    const std::string sharedFolderPath =
            appFilesDirectory + "/redbox_shared";

    if (sharedFolderEnabled) {
        LOGI("Shared Folder Part 2 enabled -> %s", sharedFolderPath.c_str());
    }

    jclass activityClass =
            env->GetObjectClass(thiz);

    if (activityClass == nullptr) {
        return env->NewStringUTF(
                "QEMU Disk Test Failed: activity class unavailable"
        );
    }

    jmethodID prepareFirmwareMethod =
            env->GetMethodID(
                    activityClass,
                    "prepareQemuFirmware",
                    "()Z"
            );

    if (prepareFirmwareMethod == nullptr) {
        if (env->ExceptionCheck()) {
            env->ExceptionDescribe();
            env->ExceptionClear();
        }

        env->DeleteLocalRef(activityClass);

        return env->NewStringUTF(
                "QEMU Disk Test Failed: firmware preparation method missing"
        );
    }

    jboolean firmwareReady =
            env->CallBooleanMethod(
                    thiz,
                    prepareFirmwareMethod
            );

    env->DeleteLocalRef(activityClass);

    if (env->ExceptionCheck()) {
        env->ExceptionDescribe();
        env->ExceptionClear();

        return env->NewStringUTF(
                "QEMU Disk Test Failed: firmware preparation exception"
        );
    }

    if (firmwareReady != JNI_TRUE) {
        return env->NewStringUTF(
                "QEMU Disk Test Failed: firmware preparation failed"
        );
    }

    LOGI("QEMU firmware is ready");

    int diskFd =
            openAndroidFd(
                    env,
                    thiz,
                    diskUri
            );

    if (diskFd < 0) {
        return env->NewStringUTF(
                "QEMU Disk Test Failed: could not open disk image"
        );
    }

    /*
     * Android SAF gives RedBox a writable O_RDWR descriptor.
     *
     * RedBox's Android-specific QEMU patch allows that O_RDWR descriptor
     * to satisfy a block-layer O_RDONLY fd-set request as well. Therefore
     * we only need one private descriptor for QEMU.
     *
     * Keep the Java-owned diskFd open until QEMU eventually returns.
     */

    int qemuRwFd =
            dup(diskFd);

    if (qemuRwFd < 0) {
        closeAndroidFd(
                env,
                thiz,
                diskFd
        );

        return env->NewStringUTF(
                "QEMU Disk Test Failed: could not duplicate Android fd"
        );
    }

    int fdFlags =
            fcntl(
                    qemuRwFd,
                    F_GETFD
            );

    if (fdFlags < 0 ||
        fcntl(
                qemuRwFd,
                F_SETFD,
                fdFlags & ~FD_CLOEXEC
        ) < 0) {

        close(qemuRwFd);

        closeAndroidFd(
                env,
                thiz,
                diskFd
        );

        return env->NewStringUTF(
                "QEMU Disk Test Failed: could not clear FD_CLOEXEC"
        );
    }

    int rwStatusFlags =
            fcntl(
                    qemuRwFd,
                    F_GETFL
            );

    LOGI(
            "Android Java fd=%d, QEMU inherited fd=%d flags=0x%x, FD_CLOEXEC cleared",
            diskFd,
            qemuRwFd,
            rwStatusFlags
    );

    /*
     * Optional CD-ROM / ISO.
     *
     * Keep the Java-owned descriptor open while QEMU is running, and pass
     * QEMU its own duplicate through fd-set 2. The ISO remains read-only.
     */
    int isoFd = -1;
    int qemuIsoFd = -1;

    if (!isoUri.empty()) {
        isoFd =
                openAndroidFd(
                        env,
                        thiz,
                        isoUri
                );

        if (isoFd < 0) {
            close(qemuRwFd);

            closeAndroidFd(
                    env,
                    thiz,
                    diskFd
            );

            return env->NewStringUTF(
                    "QEMU ISO Test Failed: could not open ISO image"
            );
        }

        qemuIsoFd = dup(isoFd);

        if (qemuIsoFd < 0) {
            closeAndroidFd(
                    env,
                    thiz,
                    isoFd
            );

            close(qemuRwFd);

            closeAndroidFd(
                    env,
                    thiz,
                    diskFd
            );

            return env->NewStringUTF(
                    "QEMU ISO Test Failed: could not duplicate ISO fd"
            );
        }

        int isoFdFlags =
                fcntl(
                        qemuIsoFd,
                        F_GETFD
                );

        if (isoFdFlags < 0 ||
            fcntl(
                    qemuIsoFd,
                    F_SETFD,
                    isoFdFlags & ~FD_CLOEXEC
            ) < 0) {

            close(qemuIsoFd);

            closeAndroidFd(
                    env,
                    thiz,
                    isoFd
            );

            close(qemuRwFd);

            closeAndroidFd(
                    env,
                    thiz,
                    diskFd
            );

            return env->NewStringUTF(
                    "QEMU ISO Test Failed: could not clear ISO FD_CLOEXEC"
            );
        }

        int isoStatusFlags =
                fcntl(
                        qemuIsoFd,
                        F_GETFL
                );

        LOGI(
                "ISO Java fd=%d, QEMU inherited fd=%d flags=0x%x, FD_CLOEXEC cleared",
                isoFd,
                qemuIsoFd,
                isoStatusFlags
        );
    } else {
        LOGI("No ISO selected; booting without CD-ROM media");
    }

    /* Optional second virtual hard disk used as RedBox shared storage. */
    int sharedDiskFd = -1;
    int qemuSharedDiskFd = -1;

    if (!sharedDiskUri.empty()) {
        sharedDiskFd = openAndroidFd(env, thiz, sharedDiskUri);

        if (sharedDiskFd < 0) {
            if (qemuIsoFd >= 0) {
                close(qemuIsoFd);
            }
            if (isoFd >= 0) {
                closeAndroidFd(env, thiz, isoFd);
            }
            close(qemuRwFd);
            closeAndroidFd(env, thiz, diskFd);
            return env->NewStringUTF(
                    "QEMU Shared Drive Failed: could not open shared disk image"
            );
        }

        qemuSharedDiskFd = dup(sharedDiskFd);

        if (qemuSharedDiskFd < 0) {
            closeAndroidFd(env, thiz, sharedDiskFd);
            if (qemuIsoFd >= 0) {
                close(qemuIsoFd);
            }
            if (isoFd >= 0) {
                closeAndroidFd(env, thiz, isoFd);
            }
            close(qemuRwFd);
            closeAndroidFd(env, thiz, diskFd);
            return env->NewStringUTF(
                    "QEMU Shared Drive Failed: could not duplicate shared disk fd"
            );
        }

        int sharedFdFlags = fcntl(qemuSharedDiskFd, F_GETFD);
        if (sharedFdFlags < 0 ||
            fcntl(qemuSharedDiskFd, F_SETFD, sharedFdFlags & ~FD_CLOEXEC) < 0) {
            close(qemuSharedDiskFd);
            closeAndroidFd(env, thiz, sharedDiskFd);
            if (qemuIsoFd >= 0) {
                close(qemuIsoFd);
            }
            if (isoFd >= 0) {
                closeAndroidFd(env, thiz, isoFd);
            }
            close(qemuRwFd);
            closeAndroidFd(env, thiz, diskFd);
            return env->NewStringUTF(
                    "QEMU Shared Drive Failed: could not clear shared disk FD_CLOEXEC"
            );
        }

        LOGI(
                "Shared disk Java fd=%d, QEMU inherited fd=%d",
                sharedDiskFd,
                qemuSharedDiskFd
        );
    } else {
        LOGI("No shared disk selected");
    }

    /*
     * Optional CD-ROM 2 / driver ISO.
     * fd-set 4 is reserved for this optical disc.
     */
    int driverIsoFd = -1;
    int qemuDriverIsoFd = -1;

    if (!driverIsoUri.empty()) {
        driverIsoFd = openAndroidFd(env, thiz, driverIsoUri);

        if (driverIsoFd < 0) {
            if (qemuSharedDiskFd >= 0) close(qemuSharedDiskFd);
            if (sharedDiskFd >= 0) closeAndroidFd(env, thiz, sharedDiskFd);
            if (qemuIsoFd >= 0) close(qemuIsoFd);
            if (isoFd >= 0) closeAndroidFd(env, thiz, isoFd);
            close(qemuRwFd);
            closeAndroidFd(env, thiz, diskFd);
            return env->NewStringUTF(
                    "QEMU Driver ISO Failed: could not open CD-ROM 2 image"
            );
        }

        qemuDriverIsoFd = dup(driverIsoFd);

        if (qemuDriverIsoFd < 0) {
            closeAndroidFd(env, thiz, driverIsoFd);
            if (qemuSharedDiskFd >= 0) close(qemuSharedDiskFd);
            if (sharedDiskFd >= 0) closeAndroidFd(env, thiz, sharedDiskFd);
            if (qemuIsoFd >= 0) close(qemuIsoFd);
            if (isoFd >= 0) closeAndroidFd(env, thiz, isoFd);
            close(qemuRwFd);
            closeAndroidFd(env, thiz, diskFd);
            return env->NewStringUTF(
                    "QEMU Driver ISO Failed: could not duplicate CD-ROM 2 fd"
            );
        }

        int driverIsoFdFlags = fcntl(qemuDriverIsoFd, F_GETFD);
        if (driverIsoFdFlags < 0 ||
            fcntl(qemuDriverIsoFd, F_SETFD,
                  driverIsoFdFlags & ~FD_CLOEXEC) < 0) {
            close(qemuDriverIsoFd);
            closeAndroidFd(env, thiz, driverIsoFd);
            if (qemuSharedDiskFd >= 0) close(qemuSharedDiskFd);
            if (sharedDiskFd >= 0) closeAndroidFd(env, thiz, sharedDiskFd);
            if (qemuIsoFd >= 0) close(qemuIsoFd);
            if (isoFd >= 0) closeAndroidFd(env, thiz, isoFd);
            close(qemuRwFd);
            closeAndroidFd(env, thiz, diskFd);
            return env->NewStringUTF(
                    "QEMU Driver ISO Failed: could not clear CD-ROM 2 FD_CLOEXEC"
            );
        }

        LOGI(
                "Driver ISO Java fd=%d, QEMU inherited fd=%d",
                driverIsoFd,
                qemuDriverIsoFd
        );
    } else {
        LOGI("No CD-ROM 2 / driver ISO selected");
    }

    std::vector<std::string> arguments;

    arguments.emplace_back("qemu-system-x86_64");

    arguments.emplace_back("-L");
    arguments.emplace_back(appFilesDirectory);

    /*
     * RedBox v0.2.0 Stage 4: real EDK2 UEFI firmware.
     * Existing VMs default to Legacy BIOS. UEFI uses the x86_64 EDK2 code
     * image already bundled in pc-bios plus the EDK2 variable store.
     * prepareQemuFirmware() extracts both files into appFilesDirectory.
     */
    if (firmwareMode == "UEFI (EDK2)") {
        const std::string uefiCodePath =
                appFilesDirectory + "/edk2-x86_64-code.fd";
        const std::string uefiVarsPath =
                appFilesDirectory + "/edk2-i386-vars.fd";

        arguments.emplace_back("-drive");
        arguments.emplace_back(
                "if=pflash,format=raw,readonly=on,file=" + uefiCodePath
        );
        arguments.emplace_back("-drive");
        arguments.emplace_back(
                "if=pflash,format=raw,file=" + uefiVarsPath
        );

        LOGI(
                "Firmware mode: UEFI (EDK2), code=%s, vars=%s",
                uefiCodePath.c_str(),
                uefiVarsPath.c_str()
        );
    } else {
        LOGI("Firmware mode: Legacy BIOS");
    }

    /*
     * RedBox v0.2.0 Stage 6: optional VirtIO 3D acceleration.
     * Only VirtIO VGA may enter the existing VirGL/OpenGL ES path.
     * With the toggle off, VirtIO VGA uses the normal non-GL virtio-vga
     * device and SDL stays on the known-good 2D path.
     */
    const bool useVirglGraphics = threeDAcceleration;

    // RGE (RedBox Graphics Engine) selection.
    // Active if "-display rge" or "-display=rge" is in qemuParams.
    // When active, QEMU runs with "-display none" while RGE DisplayChangeListener
    // captures frames directly from QEMU console with zero SDL overhead.
    const std::vector<std::string> requestedDisplayArgs = parseQemuParams(qemuParams);
    bool useRgeDisplay = false;
    for (size_t i = 0; i < requestedDisplayArgs.size(); ++i) {
        if ((requestedDisplayArgs[i] == "-display" &&
             i + 1 < requestedDisplayArgs.size() &&
             requestedDisplayArgs[i + 1] == "rge") ||
            requestedDisplayArgs[i] == "-display=rge") {
            useRgeDisplay = true;
            break;
        }
    }

    redbox_rge_set_active(useRgeDisplay);

    arguments.emplace_back("-display");
    arguments.emplace_back(
            useRgeDisplay
            ? "none"
            : (useVirglGraphics ? "sdl,gl=es" : "sdl,gl=off")
    );

    LOGI("Display backend selected: %s",
         useRgeDisplay ? "RGE (Pure Native Direct Blit - SDL Bypassed)" :
         (useVirglGraphics ? "SDL OpenGL ES" : "SDL software"));

    LOGI(
            "Stage 6 graphics: adapter=%s, 3D=%s, SDL GL=%s",
            displayAdapter.c_str(),
            threeDAcceleration ? "enabled" : "disabled",
            useVirglGraphics ? "OpenGL ES" : "off"
    );

    arguments.emplace_back("-monitor");
    arguments.emplace_back("none");

    arguments.emplace_back("-nodefaults");

    // v1.4.0: Disable HPET on pc/q35 when requested to eliminate costly HPET MMIO exits under TCG.
    std::string machineArg = machineType;
    if (g_disableHpet && (machineType == "pc" || machineType == "q35")) {
        machineArg += ",hpet=off";
    }
    arguments.emplace_back("-machine");
    arguments.emplace_back(machineArg);
    LOGI("v1.4.0 Machine argument: %s", machineArg.c_str());

    /*
     * v1.4.0 Input & USB Optimization:
     * - Event-driven USB 3.0 (qemu-xhci) removes the 1,000 Hz UHCI timer polling
     *   overhead of legacy "-usb", saving 10-25% CPU on modern Windows/Linux guests.
     * - Optional "UHCI" mode keeps full compatibility with Windows 98 / 2000 / XP / 7.
     * - Attaching "usb-tablet" alongside "usb-mouse" enables seamless runtime switching
     *   between Direct Touch (absolute coordinates) and Trackpad (relative deltas).
     */
    if (machineType != "isapc") {
        if (g_usbController == "XHCI") {
            arguments.emplace_back("-device");
            arguments.emplace_back("qemu-xhci,id=redbox_xhci");
            arguments.emplace_back("-device");
            arguments.emplace_back("usb-kbd,bus=redbox_xhci.0");
            arguments.emplace_back("-device");
            arguments.emplace_back("usb-mouse,bus=redbox_xhci.0");
            if (g_pointerMode == "Tablet") {
                arguments.emplace_back("-device");
                arguments.emplace_back("usb-tablet,bus=redbox_xhci.0");
            }
            LOGI("v1.4.0 Event-driven USB 3.0 (qemu-xhci) enabled; pointer=%s", g_pointerMode.c_str());
        } else {
            arguments.emplace_back("-usb");
            arguments.emplace_back("-device");
            arguments.emplace_back("usb-mouse");
            arguments.emplace_back("-device");
            arguments.emplace_back("usb-kbd");
            if (g_pointerMode == "Tablet") {
                arguments.emplace_back("-device");
                arguments.emplace_back("usb-tablet");
            }
            LOGI("v1.4.0 Legacy USB (UHCI) enabled; pointer=%s", g_pointerMode.c_str());
        }

        // Fast paravirtualized entropy device speeds up Linux & modern OS boot.
        arguments.emplace_back("-device");
        arguments.emplace_back("virtio-rng-pci");
    } else {
        LOGI("ISA PC machine selected: using built-in PS/2 input");
    }

    /*
     * -nodefaults removes QEMU's automatic display adapter.
     * Add the selected emulated graphics device explicitly.
     *
     * Standard VGA and Cirrus use QEMU's -vga option.
     * Bochs and VirtIO VGA are explicit PCI devices.
     */
    if (displayAdapter == "Bochs Display") {
        arguments.emplace_back("-device");
        arguments.emplace_back("bochs-display");
    } else if (displayAdapter == "VirtIO VGA") {
        arguments.emplace_back("-device");
        arguments.emplace_back(
                threeDAcceleration
                ? "virtio-vga-gl"
                : "virtio-vga"
        );
    } else if (displayAdapter == "Cirrus VGA") {
        arguments.emplace_back("-vga");
        arguments.emplace_back("cirrus");
    } else {
        arguments.emplace_back("-vga");
        arguments.emplace_back("std");
    }

    arguments.emplace_back("-m");
    arguments.emplace_back(
            std::to_string(
                    ramMb > 0 ? static_cast<int>(ramMb) : 512
            )
    );

    // v1.3.0: Explicit 1-socket multi-core topology ensures Windows guests
    // (which cap sockets to 1-2) utilize all 4, 6, and 8 virtual cores.
    std::string smpArgument =
            "cpus=" + std::to_string(safeCpuCores) +
            ",sockets=1,cores=" + std::to_string(safeCpuCores) +
            ",threads=1";

    arguments.emplace_back("-smp");
    arguments.emplace_back(smpArgument);

    LOGI("v1.3.0 SMP topology: %s", smpArgument.c_str());

    if (cpuModel != "Default" || !enabledCpuFlags.empty()) {
        std::string cpuArgument =
                cpuModel != "Default"
                ? cpuModel
                : "qemu64";

        for (const std::string& flag : enabledCpuFlags) {
            cpuArgument += ",+" + flag;
        }

        arguments.emplace_back("-cpu");
        arguments.emplace_back(cpuArgument);

        LOGI("CPU argument: %s", cpuArgument.c_str());
    }

    std::string tcgArgument =
            std::string("tcg,thread=") +
            (useMultiThreadedTcg ? "multi" : "single") +
            ",tb-size=" +
            std::to_string(safeTcgCacheMb);

    arguments.emplace_back("-accel");
    arguments.emplace_back(tcgArgument);
    LOGI("v1.3.0 TCG acceleration: %s", tcgArgument.c_str());

    /*
     * Network Part 2:
     * QEMU user-mode networking (SLIRP/NAT) requires no root or TAP device.
     * Configure explicit virtual subnet, DHCP range, and virtual DNS gateway.
     */
    if (networkEnabled) {
        std::string netdevArg = "user,id=redboxnet0,net=10.0.2.0/24,dhcpstart=10.0.2.15,dns=10.0.2.3";
        const std::vector<std::string> fwdRules = parseValidHostFwdRules(g_portForwards);
        for (const std::string& rule : fwdRules) {
            netdevArg += "," + rule;
            LOGI("v1.4.0 SLIRP port forward active: %s", rule.c_str());
        }
        arguments.emplace_back("-netdev");
        arguments.emplace_back(netdevArg);

        const bool isLegacyPciNic = (networkAdapter == "Realtek RTL8139" ||
                                     networkAdapter == "Intel E1000" ||
                                     networkAdapter == "AMD PCnet" ||
                                     networkAdapter == "NE2000 (PCI)");

        if (machineType == "q35" && isLegacyPciNic) {
            arguments.emplace_back("-device");
            arguments.emplace_back("pcie-pci-bridge,id=redbox_pci_bridge");
        }

        arguments.emplace_back("-device");

        std::string nicBusOption = (machineType == "q35" && isLegacyPciNic) ? ",bus=redbox_pci_bridge" : "";

        if (networkAdapter == "Realtek RTL8139") {
            arguments.emplace_back("rtl8139,netdev=redboxnet0" + nicBusOption);
        } else if (networkAdapter == "AMD PCnet") {
            arguments.emplace_back("pcnet,netdev=redboxnet0" + nicBusOption);
        } else if (networkAdapter == "Intel E1000E") {
            arguments.emplace_back("e1000e,netdev=redboxnet0");
        } else if (networkAdapter == "VirtIO Network") {
            arguments.emplace_back("virtio-net-pci,netdev=redboxnet0");
        } else if (networkAdapter == "NE2000 (PCI)") {
            arguments.emplace_back("ne2k_pci,netdev=redboxnet0" + nicBusOption);
        } else {
            arguments.emplace_back("e1000,netdev=redboxnet0" + nicBusOption);
        }
    } else {
        arguments.emplace_back("-nic");
        arguments.emplace_back("none");
    }

    /*
     * Audio v1.4.0:
     * Support "None (Max Speed)" to eliminate HDA/AC97 DMA overhead completely,
     * and apply a 40ms output buffer on active audio devices to prevent TCG crackle.
     */
    if (soundCard == "None (Max Speed)") {
        LOGI("v1.4.0 Audio disabled (None - Max Speed mode)");
    } else {
        arguments.emplace_back("-audiodev");
        arguments.emplace_back("sdl,id=redboxaudio,out.buffer-length=40000");

        if (soundCard == "AC97") {
            arguments.emplace_back("-device");
            arguments.emplace_back("AC97,audiodev=redboxaudio");
        } else if (soundCard == "Sound Blaster 16") {
            arguments.emplace_back("-device");
            arguments.emplace_back("sb16,audiodev=redboxaudio");
        } else {
            arguments.emplace_back("-device");
            arguments.emplace_back("intel-hda");

            arguments.emplace_back("-device");
            arguments.emplace_back("hda-duplex,audiodev=redboxaudio");
        }
    }

    /*
     * Put the Android O_RDWR descriptor into QEMU fd-set 1.
     *
     * The RedBox Android QEMU patch permits this descriptor to satisfy
     * an O_RDONLY request while preserving normal matching elsewhere.
     */
    std::string addFdArgument =
            "fd=" +
            std::to_string(qemuRwFd) +
            ",set=1,opaque=redboxdisk";

    arguments.emplace_back("-add-fd");
    arguments.emplace_back(addFdArgument);

    if (qemuIsoFd >= 0) {
        std::string addIsoFdArgument =
                "fd=" +
                std::to_string(qemuIsoFd) +
                ",set=2,opaque=redboxiso";

        arguments.emplace_back("-add-fd");
        arguments.emplace_back(addIsoFdArgument);
    }

    if (qemuSharedDiskFd >= 0) {
        std::string addSharedDiskFdArgument =
                "fd=" +
                std::to_string(qemuSharedDiskFd) +
                ",set=3,opaque=redboxshared";

        arguments.emplace_back("-add-fd");
        arguments.emplace_back(addSharedDiskFdArgument);
    }

    if (qemuDriverIsoFd >= 0) {
        std::string addDriverIsoFdArgument =
                "fd=" +
                std::to_string(qemuDriverIsoFd) +
                ",set=4,opaque=redboxdriveriso";

        arguments.emplace_back("-add-fd");
        arguments.emplace_back(addDriverIsoFdArgument);
    }

    /*
     * Attach the validated Android VHD to an emulated AHCI controller.
     *
     * QEMU 11.1.1 now uses its SDL2 2D display backend. The SDL2 library
     * is the same Android-patched Limbo/RedBox SDL2 runtime already used by
     * the app, so the guest framebuffer can flow into the existing
     * ExSDLSurface path without changing MainActivity or VMDisplay.
     */
    // AHCI needs an emulated ICH9 SATA controller.
    // VirtIO uses virtio-blk-pci for the main disk. If an ISO is mounted
    // while VirtIO Block is selected, keep a small AHCI controller only for the
    // virtual CD-ROM so Windows installers/driver ISOs continue to work.
    const bool isVirtioStorage =
            (diskInterface == "VirtIO Block" || diskInterface == "VirtIO SCSI");

    const bool needsAhciController =
            diskInterface == "AHCI" ||
            (isVirtioStorage &&
             (qemuIsoFd >= 0 || qemuDriverIsoFd >= 0 || qemuSharedDiskFd >= 0 || sharedFolderEnabled));

    if (needsAhciController) {
        arguments.emplace_back("-device");
        arguments.emplace_back("ich9-ahci,id=ahci");
    }

    const bool attachIoThread = g_virtioIoThread && isVirtioStorage;
    if (attachIoThread) {
        arguments.emplace_back("-object");
        arguments.emplace_back("iothread,id=redbox_io0");
        LOGI("v1.4.0 Dedicated VirtIO disk iothread created: redbox_io0");
    }

    const bool bootIsoFirst =
            bootPriority == "CD/DVD ISO First" && qemuIsoFd >= 0;
    const int diskBootIndex = bootIsoFirst ? 2 : 1;
    const int isoBootIndex = bootIsoFirst ? 1 : 2;

    LOGI(
            "Boot priority: %s (disk bootindex=%d, install ISO bootindex=%d)",
            bootPriority.c_str(),
            diskBootIndex,
            isoBootIndex
    );

    /*
     * v0.2.2 storage compatibility:
     *
     * For legacy IDE, let QEMU connect the backend through the machine's
     * native IDE interface instead of manually creating an ide-hd frontend.
     * This matches QEMU's documented PC IDE path and is friendlier to SeaBIOS
     * and Windows installation media.
     *
     * VirtIO and AHCI keep explicit frontends because they use dedicated
     * controllers. AHCI explicitly selects SATA port 0 / unit 0.
     */
    if (diskInterface == "IDE") {
        std::string ideDiskDriveArgument =
                "file=/dev/fdset/1,if=ide,index=0,media=disk,format=" +
                diskFormat + ",cache=writeback,aio=threads";

        arguments.emplace_back("-drive");
        arguments.emplace_back(ideDiskDriveArgument);

        LOGI("v0.2.2 IDE compatibility path: native machine IDE index 0");
    } else {
        std::string diskDriveArgument =
                "file=/dev/fdset/1,if=none,id=redboxdisk,format=" +
                diskFormat + ",cache=writeback,aio=threads";

        arguments.emplace_back("-drive");
        arguments.emplace_back(diskDriveArgument);

        if (diskInterface == "VirtIO Block") {
            std::string virtioBlk = "virtio-blk-pci,drive=redboxdisk,bootindex=" + std::to_string(diskBootIndex);
            if (attachIoThread) {
                virtioBlk += ",iothread=redbox_io0";
            }
            arguments.emplace_back("-device");
            arguments.emplace_back(virtioBlk);
            LOGI("v1.4.0 VirtIO Block fast I/O path: %s", virtioBlk.c_str());
        } else if (diskInterface == "VirtIO SCSI") {
            std::string scsiCtrl = "virtio-scsi-pci,id=redbox_scsi";
            if (attachIoThread) {
                scsiCtrl += ",iothread=redbox_io0";
            }
            arguments.emplace_back("-device");
            arguments.emplace_back(scsiCtrl);
            arguments.emplace_back("-device");
            arguments.emplace_back("scsi-hd,drive=redboxdisk,bus=redbox_scsi.0,bootindex=" + std::to_string(diskBootIndex));
            LOGI("v1.4.0 VirtIO SCSI fast I/O path: %s", scsiCtrl.c_str());
        } else {
            arguments.emplace_back("-device");
            arguments.emplace_back(
                    "ide-hd,drive=redboxdisk,bus=ahci.0,unit=0,bootindex=" + std::to_string(diskBootIndex)
            );
            LOGI("v1.4.0 AHCI fast I/O path: SATA port 0 / unit 0 (writeback + aio=threads)");
        }
    }

    /*
     * Shared Storage Part 1: expose the selected image as a second writable
     * hard disk. Windows sees it like another physical drive.
     */
    if (qemuSharedDiskFd >= 0) {
        std::string sharedDriveArgument =
                "file=/dev/fdset/3,if=none,id=redboxshared,format=" +
                sharedDiskFormat + ",cache=writeback,aio=threads";

        arguments.emplace_back("-drive");
        arguments.emplace_back(sharedDriveArgument);
        arguments.emplace_back("-device");

        if (diskInterface == "IDE") {
            arguments.emplace_back(
                    "ide-hd,drive=redboxshared,bus=ide.0,unit=1"
            );
        } else if (diskInterface == "VirtIO Block") {
            arguments.emplace_back(
                    "ide-hd,drive=redboxshared,bus=ahci.2"
            );
        } else {
            arguments.emplace_back(
                    "ide-hd,drive=redboxshared,bus=ahci.2"
            );
        }
    }

    /*
     * Shared Storage Part 2:
     * QEMU VVFAT exposes RedBox's private redbox_shared directory as a
     * Windows-readable FAT hard disk. Files selected through Android SAF are
     * copied into that directory by MainActivity/CreateVM before QEMU starts.
     *
     * A manually selected Shared Hard Drive takes priority if both are set.
     */
    if (sharedFolderEnabled && qemuSharedDiskFd < 0) {
        std::string sharedFolderDriveArgument =
                "file=fat:rw:" + sharedFolderPath +
                ",if=none,id=redboxfolder,format=raw";

        arguments.emplace_back("-drive");
        arguments.emplace_back(sharedFolderDriveArgument);
        arguments.emplace_back("-device");

        if (diskInterface == "IDE") {
            arguments.emplace_back(
                    "ide-hd,drive=redboxfolder,bus=ide.0,unit=1"
            );
        } else {
            arguments.emplace_back(
                    "ide-hd,drive=redboxfolder,bus=ahci.2"
            );
        }

        LOGI(
                "QEMU VVFAT shared folder attached: %s",
                sharedFolderPath.c_str()
        );
    }

    /*
     * If an ISO was selected, expose it as a read-only ATAPI CD-ROM on
     * AHCI port 1. Keep the Windows VHD first in boot order so adding the
     * VirtIO driver ISO cannot accidentally replace the normal boot disk.
     */
    if (qemuIsoFd >= 0) {
        if (diskInterface == "IDE") {
            /*
             * v0.2.2 IDE installer compatibility:
             * Keep the installer ISO as an explicit backend/frontend pair so
             * SeaBIOS receives a real bootindex for the ATAPI device.  The
             * previous if=ide,index=2 shortcut did not carry bootindex and
             * could spend a very long time probing/booting Windows media.
             */
            arguments.emplace_back("-drive");
            arguments.emplace_back(
                    "file=/dev/fdset/2,if=none,id=redboxiso,media=cdrom,format=raw,readonly=on"
            );
            arguments.emplace_back("-device");
            arguments.emplace_back(
                    "ide-cd,drive=redboxiso,bus=ide.1,unit=0,bootindex=" + std::to_string(isoBootIndex)
            );
            LOGI(
                    "v0.2.2 IDE installer CD path: secondary IDE master, bootindex=%d",
                    isoBootIndex
            );
        } else {
            arguments.emplace_back("-drive");
            arguments.emplace_back(
                    "file=/dev/fdset/2,if=none,id=redboxiso,media=cdrom,format=raw,readonly=on"
            );
            arguments.emplace_back("-device");
            // AHCI is also used for optical media when the main disk is VirtIO.
            arguments.emplace_back(
                    "ide-cd,drive=redboxiso,bus=ahci.1,unit=0,bootindex=" + std::to_string(isoBootIndex)
            );
        }
    }

    /*
     * CD-ROM 2 is intended for virtio-win.iso or another driver/tools ISO.
     * Primary Windows installer remains bootindex=2; this disc is bootindex=3.
     */
    if (qemuDriverIsoFd >= 0) {
        arguments.emplace_back("-drive");
        arguments.emplace_back(
                "file=/dev/fdset/4,if=none,id=redboxdriveriso,media=cdrom,format=raw,readonly=on"
        );

        arguments.emplace_back("-device");

        if (diskInterface == "IDE") {
            arguments.emplace_back(
                    "ide-cd,drive=redboxdriveriso,bus=ide.1,unit=1,bootindex=3"
            );
        } else {
            arguments.emplace_back(
                    "ide-cd,drive=redboxdriveriso,bus=ahci.3,bootindex=3"
            );
        }
    }

    /*
     * BIOS / Guest Date + v1.4.0 driftfix=slew.
     * Prevents Windows guest clock drift and audio stutter under TCG load.
     */
    bool appliedCustomRtc = false;
    if (!biosDate.empty() && biosDate != "Default") {
        bool validBiosDate =
                biosDate.size() == 10 &&
                biosDate[4] == '-' &&
                biosDate[7] == '-';

        for (size_t i = 0; validBiosDate && i < biosDate.size(); ++i) {
            if (i == 4 || i == 7) {
                continue;
            }
            if (!std::isdigit(static_cast<unsigned char>(biosDate[i]))) {
                validBiosDate = false;
            }
        }

        if (validBiosDate) {
            arguments.emplace_back("-rtc");
            arguments.emplace_back("base=" + biosDate + "T00:00:00,clock=host,driftfix=slew");
            LOGI("Guest RTC / BIOS date enabled (driftfix=slew): %s", biosDate.c_str());
            appliedCustomRtc = true;
        } else {
            LOGE("Ignoring invalid BIOS date '%s'; expected YYYY-MM-DD", biosDate.c_str());
        }
    }
    if (!appliedCustomRtc) {
        arguments.emplace_back("-rtc");
        arguments.emplace_back("base=utc,clock=host,driftfix=slew");
    }

    /*
     * Advanced custom QEMU parameters.
     *
     * Add these after RedBox's normal arguments so advanced users can access
     * QEMU options that do not yet have dedicated UI controls. No shell is
     * involved: the text is tokenized directly into argv.
     */
    if (!qemuParams.empty()) {
        const std::vector<std::string> customArguments =
                parseQemuParams(qemuParams);

        LOGI(
                "Custom QEMU parameters enabled: %zu argument(s)",
                customArguments.size()
        );

        for (size_t customIndex = 0; customIndex < customArguments.size(); ++customIndex) {
            const std::string& customArgument = customArguments[customIndex];

            // The opt-in "-display rge" pair was already applied above.
            // Skip it here to avoid passing QEMU duplicate display options.
            if (useRgeDisplay && customArgument == "-display" &&
                customIndex + 1 < customArguments.size() &&
                customArguments[customIndex + 1] == "rge") {
                ++customIndex;
                LOGI("Custom display override consumed: -display rge");
                continue;
            }
            if (useRgeDisplay && customArgument == "-display=rge") {
                LOGI("Custom display override consumed: -display=rge");
                continue;
            }

            if (!customArgument.empty()) {
                arguments.emplace_back(customArgument);
                LOGI("Custom QEMU argv: %s", customArgument.c_str());
            }
        }
    }

    std::vector<char*> argv;

    argv.reserve(
            arguments.size()
    );

    for (std::string& argument : arguments) {
        argv.push_back(
                const_cast<char*>(
                        argument.c_str()
                )
        );
    }

    int argc =
            static_cast<int>(
                    argv.size()
            );

    LOGI(
            "Calling redbox_qemu_run() Windows + optional ISO test with %d arguments...",
            argc
    );

    for (int i = 0; i < argc; i++) {
        LOGI(
                "argv[%d] = %s",
                i,
                argv[i]
        );
    }

    RedBoxStdioCapture stdioCapture;

    if (!startQemuStdioCapture(stdioCapture)) {
        if (qemuSharedDiskFd >= 0) {
            close(qemuSharedDiskFd);
        }

        if (sharedDiskFd >= 0) {
            closeAndroidFd(
                    env,
                    thiz,
                    sharedDiskFd
            );
        }

        if (qemuDriverIsoFd >= 0) {
            close(qemuDriverIsoFd);
        }
        if (driverIsoFd >= 0) {
            closeAndroidFd(env, thiz, driverIsoFd);
        }

        if (qemuIsoFd >= 0) {
            close(qemuIsoFd);
        }

        if (isoFd >= 0) {
            closeAndroidFd(
                    env,
                    thiz,
                    isoFd
            );
        }

        close(qemuRwFd);

        closeAndroidFd(
                env,
                thiz,
                diskFd
        );

        return env->NewStringUTF(
                "QEMU ADD-FD Test Failed: could not capture QEMU stderr"
        );
    }

    qemuInitialized.store(true);
    qemuRunning.store(true);

    if (useRgeDisplay) {
        startRedBoxRgeCapture();
    }

    // v1.4.0: Apply Big.LITTLE performance core pinning and 50us timer slack
    applyBigCoreAffinity(safeCpuCores);
    if (prctl(PR_SET_TIMERSLACK, 50000UL, 0, 0, 0) == 0) {
        LOGI("v1.4.0 Timer slack reduced to 50us for QEMU thread");
    }

    int status =
            redBoxQemuRun(
                    argc,
                    argv.data()
            );

    if (useRgeDisplay) {
        stopRedBoxRgeCapture();
    }

    qemuRunning.store(false);
    qemuInitialized.store(false);

    stopQemuStdioCapture(stdioCapture);

    LOGI(
            "redbox_qemu_run() returned status %d",
            status
    );

    if (sharedDiskFd >= 0) {
        closeAndroidFd(
                env,
                thiz,
                sharedDiskFd
        );
    }

    if (qemuDriverIsoFd >= 0) {
        close(qemuDriverIsoFd);
    }

    if (driverIsoFd >= 0) {
        closeAndroidFd(
                env,
                thiz,
                driverIsoFd
        );
    }

    if (isoFd >= 0) {
        closeAndroidFd(
                env,
                thiz,
                isoFd
        );
    }

    closeAndroidFd(
            env,
            thiz,
            diskFd
    );

    std::string result =
            "QEMU 11.1.1 Windows + Shared Storage Test Finished (status " +
            std::to_string(status) +
            ")";

    return env->NewStringUTF(
            result.c_str()
    );
}

/*
 * RedBox v0.1.1
 * QEMU isolated-process JNI bridge.
 *
 * QemuService runs in android:process=":qemu".
 *
 * The existing MainActivity implementation already operates on the JNI
 * 'thiz' object generically for get_fd(), close_fd(), getFilesDir(), and
 * prepareQemuFirmware(). Therefore the service JNI entry points can safely
 * forward to the existing implementation while supplying QemuService as
 * 'thiz'.
 */

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeQemuStop(
        JNIEnv* env,
        jobject thiz
) {
    LOGI(
            "QemuService nativeQemuStop() bridge called"
    );

    return
            Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuStop(
                    env,
                    thiz
            );
}


extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeQemuMouseMove(
        JNIEnv* env,
        jobject thiz,
        jint deltaX,
        jint deltaY
) {
    return Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuMouseMove(
            env,
            thiz,
            deltaX,
            deltaY
    );
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeQemuMouseAbs(
        JNIEnv* env,
        jobject thiz,
        jint xNorm,
        jint yNorm
) {
    return Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuMouseAbs(
            env,
            thiz,
            xNorm,
            yNorm
    );
}

extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeQemuMouseButton(
        JNIEnv* env,
        jobject thiz,
        jint button,
        jboolean down
) {
    return Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuMouseButton(
            env,
            thiz,
            button,
            down
    );
}


extern "C"
JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeQemuKeyboardKey(
        JNIEnv* env,
        jobject thiz,
        jint androidKeyCode,
        jboolean down
) {
    return Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuKeyboardKey(
            env,
            thiz,
            androidKeyCode,
            down
    );
}


extern "C"
JNIEXPORT jstring JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeQemuStart(
        JNIEnv* env,
        jobject thiz,
        jint ramMb,
        jint cpuCores,
        jstring diskUriJava,
        jstring diskImageNameJava,
        jstring isoUriJava,
        jstring driverIsoUriJava,
        jstring sharedDiskUriJava,
        jstring sharedDiskImageNameJava,
        jboolean sharedFolderEnabledJava,
        jstring cpuModelJava,
        jstring cpuFlagsJava,
        jint tcgCacheMb,
        jboolean multiThreadedTcg,
        jstring machineTypeJava,
        jstring diskInterfaceJava,
        jstring displayAdapterJava,
        jboolean threeDAccelerationJava,
        jboolean networkEnabledJava,
        jstring networkAdapterJava,
        jstring networkModeJava,
        jstring qemuParamsJava,
        jstring biosDateJava,
        jstring soundCardJava,
        jstring bootPriorityJava,
        jstring firmwareModeJava
) {
    LOGI(
            "QemuService nativeQemuStart() bridge called in PID %d",
            getpid()
    );

    return
            Java_com_rimvydop_redboxpcemulator_MainActivity_nativeQemuStart(
                    env,
                    thiz,
                    ramMb,
                    cpuCores,
                    diskUriJava,
                    diskImageNameJava,
                    isoUriJava,
                    driverIsoUriJava,
                    sharedDiskUriJava,
                    sharedDiskImageNameJava,
                    sharedFolderEnabledJava,
                    cpuModelJava,
                    cpuFlagsJava,
                    tcgCacheMb,
                    multiThreadedTcg,
                    machineTypeJava,
                    diskInterfaceJava,
                    displayAdapterJava,
                    threeDAccelerationJava,
                    networkEnabledJava,
                    networkAdapterJava,
                    networkModeJava,
                    qemuParamsJava,
                    biosDateJava,
                    soundCardJava,
                    bootPriorityJava,
                    firmwareModeJava
            );
}

extern "C" JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeConfigureNetwork(
        JNIEnv* env,
        jobject thiz,
        jstring resolvConfPathJava
) {
    if (resolvConfPathJava != nullptr) {
        const char* pathChars = env->GetStringUTFChars(resolvConfPathJava, nullptr);
        if (pathChars != nullptr) {
            g_resolvConfPath = pathChars;
            LOGI("RedBox Network: Custom resolv.conf path configured: %s", g_resolvConfPath.c_str());
            env->ReleaseStringUTFChars(resolvConfPathJava, pathChars);
        }
    }
    installSlirpNetworkHooks();
}

extern "C" JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeConfigureNetwork(
        JNIEnv* env,
        jobject thiz,
        jstring resolvConfPathJava
) {
    Java_com_rimvydop_redboxpcemulator_MainActivity_nativeConfigureNetwork(
            env,
            thiz,
            resolvConfPathJava
    );
}

extern "C" JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_MainActivity_nativeConfigureV14Performance(
        JNIEnv* env,
        jobject thiz,
        jstring usbControllerJava,
        jstring pointerModeJava,
        jboolean disableHpetJava,
        jboolean virtioIoThreadJava,
        jboolean bigCorePinningJava,
        jstring portForwardsJava
) {
    (void) thiz;
    std::string usb = jstringToString(env, usbControllerJava);
    g_usbController = (usb == "UHCI") ? "UHCI" : "XHCI";

    std::string ptr = jstringToString(env, pointerModeJava);
    g_pointerMode = (ptr == "Mouse") ? "Mouse" : "Tablet";

    g_disableHpet = (disableHpetJava == JNI_TRUE);
    g_virtioIoThread = (virtioIoThreadJava == JNI_TRUE);
    g_bigCorePinning = (bigCorePinningJava == JNI_TRUE);
    g_portForwards = jstringToString(env, portForwardsJava);

    LOGI(
            "v1.4.0 Performance config applied: usb=%s, pointer=%s, hpetOff=%s, ioThread=%s, bigCore=%s, portFwd='%s'",
            g_usbController.c_str(),
            g_pointerMode.c_str(),
            g_disableHpet ? "true" : "false",
            g_virtioIoThread ? "true" : "false",
            g_bigCorePinning ? "true" : "false",
            g_portForwards.c_str()
    );
}

extern "C" JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_QemuService_nativeConfigureV14Performance(
        JNIEnv* env,
        jobject thiz,
        jstring usbControllerJava,
        jstring pointerModeJava,
        jboolean disableHpetJava,
        jboolean virtioIoThreadJava,
        jboolean bigCorePinningJava,
        jstring portForwardsJava
) {
    Java_com_rimvydop_redboxpcemulator_MainActivity_nativeConfigureV14Performance(
            env,
            thiz,
            usbControllerJava,
            pointerModeJava,
            disableHpetJava,
            virtioIoThreadJava,
            bigCorePinningJava,
            portForwardsJava
    );
}
