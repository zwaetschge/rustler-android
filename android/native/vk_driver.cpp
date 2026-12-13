// On-Demand Droid-Deck/Drivers (DD-Turnip-Emu) & Custom Vulkan driver loader via libadrenotools (BSD-2-Clause).
// Implements mandatory Day-1 mobile Vulkan guards:
//   - Vendor check (vendorID == 0x5143 Qualcomm Adreno 6xx/7xx/8xx for Auto-Turnip; Mali/Immortalis/Xclipse -> System)
//   - Android SDK_INT >= meta.minApi check (HP_VK_DRIVER_MIN_API)
//   - ELF64 PT_LOAD p_align >= sysconf(_SC_PAGESIZE) check (16-KiB kernel safety)
//   - .vk_boot_pending crash guard (created before custom/Turnip init, cleared on first Present();
//     if present on next launch, automatically falls back to System Vulkan + writes fallback notice)
//   - Exact active driver + Mesa/driverInfo query via vkGetPhysicalDeviceProperties2 (VK_KHR_driver_properties)
//     written to <userDir>/vk_driver_active.txt for the Launcher diagnostic header.
#include <android/log.h>
#include <dlfcn.h>
#include <elf.h>
#include <sys/system_properties.h>
#include <unistd.h>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <string>
#include <vulkan/vulkan.h>
#ifdef HP_ADRENOTOOLS
#include <adrenotools/driver.h>
#endif

static PFN_vkGetInstanceProcAddr g_custom_gipa = nullptr;
static char g_vk_summary[512] = "Vulkan driver: System (default, path=libvulkan.so)";
static std::string g_boot_guard_path;
static bool g_boot_guard_cleared = false;

extern "C" PFN_vkGetInstanceProcAddr hp_vk_get_instance_proc_addr(void) {
    return g_custom_gipa;
}

extern "C" const char* hp_vk_driver_summary(void) {
    return g_vk_summary;
}

extern "C" void hp_vk_mark_boot_ok(void) {
    if (g_boot_guard_cleared) return;
    g_boot_guard_cleared = true;
    if (!g_boot_guard_path.empty()) {
        unlink(g_boot_guard_path.c_str());
    }
}

static void writeActiveDriverFile(const std::string& summaryLine) {
    const char* outPath = std::getenv("HP_VK_ACTIVE_FILE");
    if (!outPath || !*outPath) return;
    FILE* f = std::fopen(outPath, "wb");
    if (!f) return;
    std::fwrite(summaryLine.data(), 1, summaryLine.size(), f);
    std::fputc('\n', f);
    std::fclose(f);
}

static void setSummary(const std::string& text) {
    std::snprintf(g_vk_summary, sizeof(g_vk_summary), "%s", text.c_str());
    __android_log_print(ANDROID_LOG_INFO, "rustler", "[vulkan] %s", g_vk_summary);
    writeActiveDriverFile(text);
}

static int getAndroidApiLevel() {
    char buf[PROP_VALUE_MAX] = {};
    if (__system_property_get("ro.build.version.sdk", buf) > 0) {
        return std::atoi(buf);
    }
    return 0;
}

struct VkProbeInfo {
    bool ok = false;
    uint32_t vendorId = 0;
    uint32_t deviceId = 0;
    uint32_t driverVersion = 0;
    std::string deviceName;
    std::string driverName;
    std::string driverInfo;
};

static VkProbeInfo probeVulkanDriver(void* gipaRaw) {
    VkProbeInfo info;
    auto gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(gipaRaw);
    if (!gipa) return info;
    auto createInst = reinterpret_cast<PFN_vkCreateInstance>(gipa(VK_NULL_HANDLE, "vkCreateInstance"));
    if (!createInst) return info;

    VkApplicationInfo app{};
    app.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    app.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo ici{};
    ici.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    ici.pApplicationInfo = &app;

    VkInstance inst = VK_NULL_HANDLE;
    if (createInst(&ici, nullptr, &inst) != VK_SUCCESS || !inst) return info;

    auto enumDevs = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(gipa(inst, "vkEnumeratePhysicalDevices"));
    auto getProps = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(gipa(inst, "vkGetPhysicalDeviceProperties"));
    auto getProps2 = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties2>(gipa(inst, "vkGetPhysicalDeviceProperties2"));
    auto destroyInst = reinterpret_cast<PFN_vkDestroyInstance>(gipa(inst, "vkDestroyInstance"));

    uint32_t count = 0;
    if (enumDevs && enumDevs(inst, &count, nullptr) == VK_SUCCESS && count > 0) {
        VkPhysicalDevice dev = VK_NULL_HANDLE;
        uint32_t one = 1;
        if (enumDevs(inst, &one, &dev) == VK_SUCCESS && dev != VK_NULL_HANDLE) {
            info.ok = true;
            if (getProps2) {
                VkPhysicalDeviceDriverProperties drvProps{};
                drvProps.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_DRIVER_PROPERTIES;
                VkPhysicalDeviceProperties2 props2{};
                props2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_PROPERTIES_2;
                props2.pNext = &drvProps;
                getProps2(dev, &props2);
                info.vendorId = props2.properties.vendorID;
                info.deviceId = props2.properties.deviceID;
                info.driverVersion = props2.properties.driverVersion;
                info.deviceName = props2.properties.deviceName;
                info.driverName = drvProps.driverName;
                info.driverInfo = drvProps.driverInfo;
            } else if (getProps) {
                VkPhysicalDeviceProperties props{};
                getProps(dev, &props);
                info.vendorId = props.vendorID;
                info.deviceId = props.deviceID;
                info.driverVersion = props.driverVersion;
                info.deviceName = props.deviceName;
            }
        }
    }
    if (destroyInst) destroyInst(inst, nullptr);
    return info;
}

static VkProbeInfo querySystemVulkanInfo() {
    VkProbeInfo info;
    void* sysVk = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
    if (!sysVk) return info;
    void* fn = dlsym(sysVk, "vkGetInstanceProcAddr");
    if (fn) info = probeVulkanDriver(fn);
    dlclose(sysVk);
    return info;
}

static bool isQualcommAdreno678(const VkProbeInfo& sys) {
    if (sys.vendorId != 0x5143) return false;
    const std::string& n = sys.deviceName;
    auto pos = n.find("Adreno");
    if (pos == std::string::npos) return true; // vendorID 0x5143 is Qualcomm Adreno
    for (size_t i = pos; i + 2 < n.size(); ++i) {
        if ((n[i] == '6' || n[i] == '7' || n[i] == '8')
            && n[i + 1] >= '0' && n[i + 1] <= '9'
            && n[i + 2] >= '0' && n[i + 2] <= '9') {
            return true;
        }
    }
    return false;
}

// Verify ELF64 arm64 shared object has PT_LOAD p_align >= system page size (4 KiB vs 16 KiB kernel).
static bool checkElfPageSizeCompat(const std::string& path, long& outMinAlign, long& outPageSize) {
    outPageSize = sysconf(_SC_PAGESIZE);
    if (outPageSize <= 0) outPageSize = 4096;
    outMinAlign = 0;

    FILE* f = std::fopen(path.c_str(), "rb");
    if (!f) return false;
    Elf64_Ehdr eh{};
    if (std::fread(&eh, 1, sizeof(eh), f) != sizeof(eh)
        || std::memcmp(eh.e_ident, ELFMAG, SELFMAG) != 0
        || eh.e_ident[EI_CLASS] != ELFCLASS64
        || eh.e_machine != EM_AARCH64) {
        std::fclose(f);
        return false;
    }
    bool sawLoad = false;
    long minAlign = 0;
    if (eh.e_phnum > 0 && eh.e_phentsize >= sizeof(Elf64_Phdr)) {
        for (uint16_t i = 0; i < eh.e_phnum; ++i) {
            if (std::fseek(f, (long)(eh.e_phoff + (uint64_t)i * eh.e_phentsize), SEEK_SET) != 0) break;
            Elf64_Phdr ph{};
            if (std::fread(&ph, 1, sizeof(ph), f) != sizeof(ph)) break;
            if (ph.p_type == PT_LOAD) {
                long al = (long)ph.p_align;
                if (!sawLoad || al < minAlign) minAlign = al;
                sawLoad = true;
            }
        }
    }
    std::fclose(f);
    outMinAlign = minAlign;
    return sawLoad && minAlign >= outPageSize;
}

static void* openCustomVulkanLib(const char* tempDir, const std::string& hooks,
                                 const std::string& drvDir, const std::string& drvLib,
                                 const std::string& fullPath, std::string* outLoader) {
    void* h = nullptr;
#ifdef HP_ADRENOTOOLS
    if (!hooks.empty()) {
        h = adrenotools_open_libvulkan(RTLD_NOW, ADRENOTOOLS_DRIVER_CUSTOM,
            tempDir && *tempDir ? tempDir : nullptr, hooks.c_str(),
            drvDir.c_str(), drvLib.c_str(), nullptr, nullptr);
        if (h) {
            if (outLoader) *outLoader = "libadrenotools";
            return h;
        }
    }
#else
    (void)tempDir; (void)hooks; (void)drvDir; (void)drvLib;
#endif
    h = dlopen(fullPath.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (h && outLoader) *outLoader = "dlopen";
    return h;
}

static void* resolveInstanceProcAddr(void* h) {
    void* fn = dlsym(h, "vkGetInstanceProcAddr");
    if (!fn) fn = dlsym(h, "vk_icdGetInstanceProcAddr");
    return fn;
}

static std::string formatSystemSummary(const VkProbeInfo& sys, const std::string& reason) {
    std::string drv = sys.driverName;
    if (!sys.driverInfo.empty()) {
        if (!drv.empty()) drv += " ";
        drv += sys.driverInfo;
    }
    if (drv.empty()) drv = "libvulkan.so";
    std::string gpu = sys.deviceName.empty() ? "unknown" : sys.deviceName;
    return "System Vulkan (" + gpu + ", " + drv + ") [" + reason + "]";
}

extern "C" void hp_load_custom_vulkan_driver(const char* tempDir) {
    g_custom_gipa = nullptr;
    g_boot_guard_cleared = false;

    const char* guardPath = std::getenv("HP_VK_BOOT_GUARD");
    if (guardPath && *guardPath) g_boot_guard_path = guardPath;
    else g_boot_guard_path.clear();

    const char* noticePath = std::getenv("HP_VK_BOOT_NOTICE");

    Dl_info dli{};
    std::string hooks;
    if (dladdr(reinterpret_cast<const void*>(&hp_load_custom_vulkan_driver), &dli) && dli.dli_fname) {
        hooks = dli.dli_fname;
        auto slash = hooks.rfind('/');
        if (slash != std::string::npos) hooks.resize(slash + 1);
        else hooks.clear();
    }

    const char* mode = std::getenv("HP_VK_DRIVER");
    if (!mode || !*mode) mode = "auto";
    const char* extDir = std::getenv("HP_VK_DRIVER_DIR");
    const char* extLib = std::getenv("HP_VK_DRIVER_LIB");
    const char* extName = std::getenv("HP_VK_DRIVER_NAME");
    const char* minApiEnv = std::getenv("HP_VK_DRIVER_MIN_API");
    int minApi = (minApiEnv && *minApiEnv) ? std::atoi(minApiEnv) : 0;

    VkProbeInfo sys = querySystemVulkanInfo();

    if (std::strcmp(mode, "system") == 0) {
        if (!g_boot_guard_path.empty()) unlink(g_boot_guard_path.c_str());
        setSummary(formatSystemSummary(sys, "system"));
        return;
    }

    bool isCustom = (std::strcmp(mode, "custom") == 0);
    bool isTurnip = (std::strcmp(mode, "turnip") == 0);
    bool isAuto   = (!isCustom && !isTurnip);

    // Boot crash guard: if previous non-system launch crashed before first Present(), fall back cleanly to System Vulkan.
    if (!g_boot_guard_path.empty() && access(g_boot_guard_path.c_str(), F_OK) == 0) {
        unlink(g_boot_guard_path.c_str());
        if (noticePath && *noticePath) {
            FILE* nf = std::fopen(noticePath, "wb");
            if (nf) { std::fputs("1\n", nf); std::fclose(nf); }
        }
        setSummary(formatSystemSummary(sys, "boot-crash-guard fallback from " + std::string(mode)));
        return;
    }

    if (isAuto) {
        // Non-Qualcomm GPUs (Mali / Immortalis / Dimensity / Xclipse / PowerVR) stay on System Vulkan in Auto mode.
        if (!isQualcommAdreno678(sys)) {
            setSummary(formatSystemSummary(sys, "auto"));
            return;
        }
        if (!extDir || !*extDir || !extLib || !*extLib) {
            setSummary(formatSystemSummary(sys, "auto, no DD-Turnip installed"));
            return;
        }
    } else if (isTurnip) {
        if (sys.vendorId != 0 && sys.vendorId != 0x5143) {
            setSummary(formatSystemSummary(sys, "turnip skipped: non-Qualcomm vendor"));
            return;
        }
        if (!extDir || !*extDir || !extLib || !*extLib) {
            setSummary(formatSystemSummary(sys, "turnip not downloaded yet"));
            return;
        }
    } else {
        if (!extDir || !*extDir || !extLib || !*extLib) {
            setSummary(formatSystemSummary(sys, "custom selected but no driver imported"));
            return;
        }
    }

    // Pre-flight 1: Android API level >= meta.minApi
    int apiLevel = getAndroidApiLevel();
    if (minApi > 0 && apiLevel > 0 && apiLevel < minApi) {
        setSummary(formatSystemSummary(sys,
            "skipped driver (API " + std::to_string(apiLevel) + " < minApi " + std::to_string(minApi) + ")"));
        return;
    }

    std::string drvDir = extDir;
    std::string drvLib = extLib;
    std::string label = (extName && *extName) ? extName : drvLib;
    if (!drvDir.empty() && drvDir.back() != '/') drvDir += '/';
    std::string fullPath = drvDir + drvLib;
    if (access(fullPath.c_str(), R_OK) != 0) {
        setSummary(formatSystemSummary(sys, "driver file missing: " + fullPath));
        return;
    }

    // Pre-flight 2: ELF64 PT_LOAD alignment >= system page size (4 KiB vs 16 KiB kernel)
    long minAlign = 0, pageSize = 4096;
    if (!checkElfPageSizeCompat(fullPath, minAlign, pageSize)) {
        setSummary(formatSystemSummary(sys,
            "skipped '" + label + "' (ELF p_align=" + std::to_string(minAlign)
            + " < pagesize=" + std::to_string(pageSize) + ")"));
        return;
    }

    // Arm boot crash guard right before loading/probing the custom/Turnip driver.
    if (!g_boot_guard_path.empty()) {
        FILE* gf = std::fopen(g_boot_guard_path.c_str(), "wb");
        if (gf) { std::fputs(label.c_str(), gf); std::fputc('\n', gf); std::fclose(gf); }
    }

    std::string loader;
    void* h = openCustomVulkanLib(tempDir, hooks, drvDir, drvLib, fullPath, &loader);
    if (h) {
        void* fn = resolveInstanceProcAddr(h);
        VkProbeInfo probe = fn ? probeVulkanDriver(fn) : VkProbeInfo{};
        if (probe.ok) {
            g_custom_gipa = reinterpret_cast<PFN_vkGetInstanceProcAddr>(fn);
            std::string drvVer = probe.driverInfo;
            if (drvVer.empty()) drvVer = probe.driverName;
            std::string gpu = probe.deviceName.empty() ? drvLib : probe.deviceName;
            std::string s = label;
            if (!drvVer.empty()) s += " (" + drvVer + ")";
            s += " [" + std::string(mode) + ", gpu=" + gpu + ", loader=" + loader + "]";
            setSummary(s);
            return;
        }
        dlclose(h);
        if (!g_boot_guard_path.empty()) unlink(g_boot_guard_path.c_str());
        setSummary(formatSystemSummary(sys, "fallback: '" + label + "' yielded 0 adapters"));
    } else {
        const char* err = dlerror();
        if (!g_boot_guard_path.empty()) unlink(g_boot_guard_path.c_str());
        setSummary(formatSystemSummary(sys, "fallback: '" + label + "' load failed: " + (err ? err : "unknown")));
    }
}
