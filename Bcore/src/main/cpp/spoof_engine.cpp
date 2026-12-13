#include <jni.h>
#include <string>
#include <dlfcn.h>
#include <fcntl.h>
#include <unistd.h>
#include <cstdarg>
#include <mutex>
#include <algorithm>
#include <string.h>
#include <set>
#include <android/log.h>
#include "Dobby/dobby.h"

#define LOG_TAG "BB_SpoofEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static std::set<int> maps_fds;
static std::set<int> cmdline_fds;
static std::mutex maps_mutex;
static std::mutex cmdline_mutex;

// ==========================================
// 1. OPENAT HOOK (Path Spoofing & FD Tracking)
// ==========================================
static int (*orig_openat)(int, const char*, int, ...) = nullptr;
static thread_local bool in_openat = false;

extern "C" int my_openat(int dirfd, const char* pathname, int flags, ...) {
    if (in_openat || !orig_openat) {
        mode_t mode = 0;
        if ((flags & O_CREAT) || (flags & O_TMPFILE) == O_TMPFILE) {
            va_list ap; va_start(ap, flags); mode = va_arg(ap, int); va_end(ap);
            return orig_openat(dirfd, pathname, flags, mode);
        }
        return orig_openat(dirfd, pathname, flags);
    }

    in_openat = true;
    std::string path(pathname);

    // BlackBox virtual yollarını təmizlə (Path Spoofing)
    if (path.find("/virtual/") != std::string::npos || path.find("blackbox") != std::string::npos) {
        path = "/data/app/~~X/com.tencent.ig-X/base.apk"; 
    }

    mode_t mode = 0;
    int ret;
    if ((flags & O_CREAT) || (flags & O_TMPFILE) == O_TMPFILE) {
        va_list ap; va_start(ap, flags); mode = va_arg(ap, int); va_end(ap);
        ret = orig_openat(dirfd, path.c_str(), flags, mode);
    } else {
        ret = orig_openat(dirfd, path.c_str(), flags);
    }

    // Əgər maps və ya cmdline açılırsa, fd-ləri yadda saxla
    if (ret >= 0) {
        if (path == "/proc/self/maps" || path == "/proc/self/task/" + std::to_string(gettid()) + "/maps") {
            std::lock_guard<std::mutex> lock(maps_mutex);
            maps_fds.insert(ret);
        } else if (path == "/proc/self/cmdline") {
            std::lock_guard<std::mutex> lock(cmdline_mutex);
            cmdline_fds.insert(ret);
        }
    }

    in_openat = false;
    return ret;
}

// ==========================================
// 2. READ HOOK (Maps & Cmdline Cleanup)
// ==========================================
static ssize_t (*orig_read)(int, void*, size_t) = nullptr;
static thread_local bool in_read = false;

extern "C" ssize_t my_read(int fd, void* buf, size_t count) {
    if (in_read || !orig_read) return orig_read(fd, buf, count);

    bool is_maps = false;
    bool is_cmdline = false;
    
    {
        std::lock_guard<std::mutex> lock1(maps_mutex);
        if (maps_fds.count(fd)) is_maps = true;
    }
    {
        std::lock_guard<std::mutex> lock2(cmdline_mutex);
        if (cmdline_fds.count(fd)) is_cmdline = true;
    }

    if (!is_maps && !is_cmdline) return orig_read(fd, buf, count);

    in_read = true;
    ssize_t ret = orig_read(fd, buf, count);

    if (ret > 0) {
        char* char_buf = (char*)buf;
        std::string content(char_buf, ret);

        // 1. MAPS Təmizliyi
        if (is_maps && (content.find("libblackbox.so") != std::string::npos ||
                        content.find("libsandhook.so") != std::string::npos ||
                        content.find("libdobby.so") != std::string::npos)) {

            std::string filtered;
            size_t pos = 0, prev = 0;
            while ((pos = content.find('\n', prev)) != std::string::npos) {
                std::string line = content.substr(prev, pos - prev + 1);
                if (line.find("blackbox") == std::string::npos && 
                    line.find("sandhook") == std::string::npos &&
                    line.find("dobby") == std::string::npos &&
                    line.find("/virtual/") == std::string::npos) {
                    filtered += line;
                }
                prev = pos + 1;
            }
            size_t n = std::min(filtered.length(), (size_t)count);
            if (n > 0) {
                memcpy(char_buf, filtered.data(), n);
                ret = n;
            } else {
                ret = 0;
            }
        }
        
        // 2. CMDLINE Təmizliyi (Prosesin adını dəyişmək)
        if (is_cmdline) {
            // Əgər prosesin adı com.tencent.igce-dirsə, onu com.tencent.ig ilə əvəz et
            std::string host_pkg = "com.tencent.igce"; // BlackBox-un hazırkı paket adı
            std::string target_pkg = "com.tencent.ig"; // PUBG-nin real paket adı
            
            size_t pos = content.find(host_pkg);
            if (pos != std::string::npos) {
                content.replace(pos, host_pkg.length(), target_pkg);
                size_t n = std::min(content.length(), (size_t)count);
                memcpy(char_buf, content.c_str(), n);
                ret = n;
            } else {
                // Əgər top.niunaijun.blackbox ilə yüklənibsə
                std::string bb_pkg = "top.niunaijun.blackbox";
                pos = content.find(bb_pkg);
                if (pos != std::string::npos) {
                    content.replace(pos, bb_pkg.length(), target_pkg);
                    size_t n = std::min(content.length(), (size_t)count);
                    memcpy(char_buf, content.c_str(), n);
                    ret = n;
                }
            }
        }
    }
    in_read = false;
    return ret;
}

// ==========================================
// 3. CLOSE HOOK (FD Təmizləmə)
// ==========================================
static int (*orig_close)(int) = nullptr;
extern "C" int my_close(int fd) {
    {
        std::lock_guard<std::mutex> lock1(maps_mutex);
        maps_fds.erase(fd);
    }
    {
        std::lock_guard<std::mutex> lock2(cmdline_mutex);
        cmdline_fds.erase(fd);
    }
    return orig_close(fd);
}

// ==========================================
// 4. DL_ITERATE_PHDR HOOK (Library Hiding)
// ==========================================
static int (*orig_dl_iterate_phdr)(int (*)(struct dl_phdr_info*, size_t, void*), void*) = nullptr;
static thread_local bool in_dl = false;

struct callback_data {
    int (*original_callback)(struct dl_phdr_info*, size_t, void*);
    void* original_data;
};

extern "C" int my_dl_callback(struct dl_phdr_info* info, size_t size, void* data) {
    auto* cb_data = (callback_data*)data;
    std::string name(info->dlpi_name);

    if (name.find("blackbox") != std::string::npos ||
        name.find("sandhook") != std::string::npos ||
        name.find("dobby") != std::string::npos) {
        return 0;
    }
    return cb_data->original_callback(info, size, cb_data->original_data);
}

extern "C" int my_dl_iterate_phdr(int (*callback)(struct dl_phdr_info*, size_t, void*), void* data) {
    if (in_dl || !orig_dl_iterate_phdr) return orig_dl_iterate_phdr(callback, data);

    in_dl = true;
    callback_data cb_data = { callback, data };
    int ret = orig_dl_iterate_phdr(my_dl_callback, &cb_data);
    in_dl = false;
    return ret;
}

// ==========================================
// CONSTRUCTOR (JNI_OnLoad Əvəzinə)
// ==========================================
__attribute__((constructor))
void init_spoof_hooks() {
    DobbyHook((void*)openat, (void*)my_openat, (void**)&orig_openat);
    DobbyHook((void*)read, (void*)my_read, (void**)&orig_read);
    DobbyHook((void*)close, (void*)my_close, (void**)&orig_close);
    DobbyHook((void*)dl_iterate_phdr, (void*)my_dl_iterate_phdr, (void**)&orig_dl_iterate_phdr);
    LOGI("BB_SpoofEngine hooks installed successfully.");
}