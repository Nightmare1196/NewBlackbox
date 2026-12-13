#include <jni.h>
#include <string>
#include <dlfcn.h>
#include <fcntl.h>
#include <unistd.h>
#include <cstdarg>
#include <mutex>
#include <algorithm>
#include <string.h>
#include <android/log.h>
#include "dobby.h"

#define LOG_TAG "BB_SpoofEngine"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

// ==========================================
// 1. OPENAT HOOK (Path Spoofing)
// ==========================================
static int (*orig_openat)(int, const char*, int, ...) = nullptr;
static thread_local bool in_openat = false;

int my_openat(int dirfd, const char* pathname, int flags, ...) {
    if (in_openat || !orig_openat) {
        // Re-entrancy guard: Dobby daxildə çağıranda birbaşa orijinala yönləndir
        mode_t mode = 0;
        if ((flags & O_CREAT) || (flags & O_TMPFILE) == O_TMPFILE) {
            va_list ap; va_start(ap, flags); mode = va_arg(ap, int); va_end(ap);
            return orig_openat(dirfd, pathname, flags, mode);
        }
        return orig_openat(dirfd, pathname, flags);
    }

    in_openat = true;

    std::string path(pathname);
    // BlackBox virtual yollarını təmizlə
    if (path.find("/virtual/") != std::string::npos || 
        path.find("blackbox") != std::string::npos) {
        // Qeyd: Real yolu dinamik tapmaq üçün JNI-dən ötürəcəyik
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

    in_openat = false;
    return ret;
}

// ==========================================
// 2. READ HOOK (Maps Cleanup)
// ==========================================
static ssize_t (*orig_read)(int, void*, size_t) = nullptr;
static thread_local bool in_read = false;

ssize_t my_read(int fd, void* buf, size_t count) {
    if (in_read || !orig_read) return orig_read(fd, buf, count);
    
    in_read = true;
    ssize_t ret = orig_read(fd, buf, count);
    
    if (ret > 0) {
        char* char_buf = (char*)buf;
        std::string content(char_buf, ret);

        if (content.find("libblackbox.so") != std::string::npos ||
            content.find("libsandhook.so") != std::string::npos ||
            content.find("libdobby.so") != std::string::npos) {
            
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
            size_t n = std::min(filtered.length(), count);
            memcpy(char_buf, filtered.data(), n);
            ret = n;
        }
    }
    in_read = false;
    return ret;
}

// ==========================================
// 3. DL_ITERATE_PHDR HOOK (Library Hiding)
// ==========================================
static int (*orig_dl_iterate_phdr)(int (*)(struct dl_phdr_info*, size_t, void*), void*) = nullptr;
static thread_local bool in_dl = false;

struct callback_data {
    int (*original_callback)(struct dl_phdr_info*, size_t, void*);
    void* original_data;
};

int my_dl_callback(struct dl_phdr_info* info, size_t size, void* data) {
    auto* cb_data = (callback_data*)data;
    std::string name(info->dlpi_name);
    
    if (name.find("blackbox") != std::string::npos ||
        name.find("sandhook") != std::string::npos ||
        name.find("dobby") != std::string::npos) {
        return 0; // Bu kitabxananı gizlət, amma iterasiyanı dayandırma
    }
    return cb_data->original_callback(info, size, cb_data->original_data);
}

int my_dl_iterate_phdr(int (*callback)(struct dl_phdr_info*, size_t, void*), void* data) {
    if (in_dl || !orig_dl_iterate_phdr) return orig_dl_iterate_phdr(callback, data);
    
    in_dl = true;
    callback_data cb_data = { callback, data };
    int ret = orig_dl_iterate_phdr(my_dl_callback, &cb_data);
    in_dl = false;
    return ret;
}

// ==========================================
// JNI ONLOAD (Eager Initialization)
// ==========================================
JNIEXPORT jint JNI_OnLoad(JavaVM* vm, void* reserved) {
    // Hook-ları dərhal quraşdır
    std::call_once(std::once_flag(), []() {}); // dummy once_flag to suppress warning
    static std::once_flag hook_once;
    std::call_once(hook_once, []() {
        int rc1 = DobbyHook((void*)openat, (void*)my_openat, (void**)&orig_openat);
        int rc2 = DobbyHook((void*)read, (void*)my_read, (void**)&orig_read);
        int rc3 = DobbyHook((void*)dl_iterate_phdr, (void*)my_dl_iterate_phdr, (void**)&orig_dl_iterate_phdr);
        
        LOGI("Hooks installed: openat=%d, read=%d, dl_iterate=%d", rc1, rc2, rc3);
    });
    
    return JNI_VERSION_1_6;
}