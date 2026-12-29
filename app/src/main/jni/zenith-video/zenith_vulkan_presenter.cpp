#include "zenith_vulkan_presenter.h"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <cstdio>
#include <cstring>
#include <sys/resource.h>

#include <android/log.h>

#include "shaders/upscale_vert.h"
#include "shaders/window_frag.h"
#include "shaders/sgsr_half_frag.h"
#include "shaders/sgsr_quality_half_frag.h"
#include "shaders/fsr_easu_half_frag.h"
#include "shaders/fsr_rcas_half_frag.h"
#include "shaders/nis_luma_fp32_frag.h"
#include "shaders/nis3_fp32_frag.h"
#include "shaders/nis_coef.h"
#include "shaders/cas_ffx_half_frag.h"
#include "shaders/color_frag.h"
#include "shaders/hdr_frag.h"
#include "shaders/deband_frag.h"

#define VLOG_TAG "ZenithVulkanVideo"
#define VLOGI(...) __android_log_print(ANDROID_LOG_INFO, VLOG_TAG, __VA_ARGS__)
#define VLOGW(...) __android_log_print(ANDROID_LOG_WARN, VLOG_TAG, __VA_ARGS__)
#define VLOGE(...) __android_log_print(ANDROID_LOG_ERROR, VLOG_TAG, __VA_ARGS__)

namespace zenith {

namespace {

struct BlitPC {
    float ndc[4];
    int32_t useTexAlpha;
};

struct SgsrPC {
    float ndc[4];
    float viewportInfo[4];
    float edgeSharpness;
};

struct FsrEasuPC {
    float ndc[4];
    uint32_t con0[4];
    uint32_t con1[4];
    uint32_t con2[4];
    uint32_t con3[4];
    float outW;
    float outH;
};

struct FsrRcasPC {
    float ndc[4];
    uint32_t con[4];
    float outW;
    float outH;
};

struct NisLumaPC {
    float ndc[4];
};

struct Nis3PC {
    float ndc[4];
    float viewportInfo[4];
    float sharpness;
};

struct CasPC {
    float ndc[4];
    float resolution[2];
    float sharpness;
};

struct ColorPC {
    float ndc[4];
    float brightness;
    float contrast;
    float gamma;
    float saturation;
};

struct HdrPC {
    float ndc[4];
    float resolution[2];
};

struct DebandPC {
    float ndc[4];
    float resolution[2];
    float strength;
};

inline uint32_t packFloat(float f) {
    uint32_t u = 0;
    std::memcpy(&u, &f, sizeof(uint32_t));
    return u;
}

void computeFsrEasuCon(uint32_t con0[4], uint32_t con1[4], uint32_t con2[4], uint32_t con3[4],
                       float inW, float inH, float outW, float outH) {
    con0[0] = packFloat(inW / outW);
    con0[1] = packFloat(inH / outH);
    con0[2] = packFloat(0.5f * inW / outW - 0.5f);
    con0[3] = packFloat(0.5f * inH / outH - 0.5f);
    con1[0] = packFloat(1.0f / inW);
    con1[1] = packFloat(1.0f / inH);
    con1[2] = packFloat(1.0f / inW);
    con1[3] = packFloat(-1.0f / inH);
    con2[0] = packFloat(-1.0f / inW);
    con2[1] = packFloat(2.0f / inH);
    con2[2] = packFloat(1.0f / inW);
    con2[3] = packFloat(2.0f / inH);
    con3[0] = packFloat(0.0f);
    con3[1] = packFloat(4.0f / inH);
    con3[2] = 0;
    con3[3] = 0;
}

void computeFsrRcasCon(uint32_t con[4], float sharpness01) {
    con[0] = packFloat(std::clamp(sharpness01, 0.0f, 1.0f));
    con[1] = 0;
    con[2] = 0;
    con[3] = 0;
}

bool hasExtension(const std::vector<VkExtensionProperties>& exts, const char* name) {
    for (const auto& e : exts) {
        if (std::strcmp(e.extensionName, name) == 0) {
            return true;
        }
    }
    return false;
}

} // namespace

bool ZenithVulkanPresenter::probeSupport(std::string* outGpuName) {
    AhbApi ahb;
    if (!ahb.load()) {
        return false;
    }
    VkApi vk;
    if (!vk.loadLibrary()) {
        ahb.unload();
        return false;
    }

    uint32_t apiVersion = VK_API_VERSION_1_0;
    if (vk.EnumerateInstanceVersion) {
        vk.EnumerateInstanceVersion(&apiVersion);
    }
    if (apiVersion < VK_API_VERSION_1_1) {
        vk.unload();
        ahb.unload();
        return false;
    }

    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "MoonlightZenith";
    appInfo.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo ici{};
    ici.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    ici.pApplicationInfo = &appInfo;

    VkInstance inst = VK_NULL_HANDLE;
    if (vk.CreateInstance(&ici, nullptr, &inst) != VK_SUCCESS || !inst) {
        vk.unload();
        ahb.unload();
        return false;
    }

    bool supported = false;
    auto pEnumPhys = reinterpret_cast<PFN_vkEnumeratePhysicalDevices>(
            vk.GetInstanceProcAddr(inst, "vkEnumeratePhysicalDevices"));
    auto pGetProps = reinterpret_cast<PFN_vkGetPhysicalDeviceProperties>(
            vk.GetInstanceProcAddr(inst, "vkGetPhysicalDeviceProperties"));
    auto pGetFeats2 = reinterpret_cast<PFN_vkGetPhysicalDeviceFeatures2>(
            vk.GetInstanceProcAddr(inst, "vkGetPhysicalDeviceFeatures2"));
    auto pEnumExts = reinterpret_cast<PFN_vkEnumerateDeviceExtensionProperties>(
            vk.GetInstanceProcAddr(inst, "vkEnumerateDeviceExtensionProperties"));
    auto pDestroyInst = reinterpret_cast<PFN_vkDestroyInstance>(
            vk.GetInstanceProcAddr(inst, "vkDestroyInstance"));

    if (pEnumPhys && pGetProps && pGetFeats2 && pEnumExts) {
        uint32_t count = 0;
        pEnumPhys(inst, &count, nullptr);
        std::vector<VkPhysicalDevice> devs(count);
        if (count > 0 && pEnumPhys(inst, &count, devs.data()) == VK_SUCCESS) {
            for (VkPhysicalDevice pd : devs) {
                VkPhysicalDeviceProperties props{};
                pGetProps(pd, &props);
                if (props.apiVersion < VK_API_VERSION_1_1) {
                    continue;
                }
                uint32_t extCount = 0;
                pEnumExts(pd, nullptr, &extCount, nullptr);
                std::vector<VkExtensionProperties> exts(extCount);
                pEnumExts(pd, nullptr, &extCount, exts.data());
                if (!hasExtension(exts, VK_KHR_SWAPCHAIN_EXTENSION_NAME) ||
                    !hasExtension(exts, VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME)) {
                    continue;
                }
                VkPhysicalDeviceSamplerYcbcrConversionFeatures ycbcrFeats{};
                ycbcrFeats.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES;
                VkPhysicalDeviceFeatures2 feats2{};
                feats2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
                feats2.pNext = &ycbcrFeats;
                pGetFeats2(pd, &feats2);
                if (ycbcrFeats.samplerYcbcrConversion == VK_TRUE) {
                    supported = true;
                    if (outGpuName) {
                        *outGpuName = props.deviceName;
                    }
                    break;
                }
            }
        }
    }

    if (pDestroyInst) {
        pDestroyInst(inst, nullptr);
    }
    vk.unload();
    ahb.unload();
    return supported;
}

ZenithVulkanPresenter::ZenithVulkanPresenter(ANativeWindow* window, int32_t surfaceW, int32_t surfaceH,
                                             int32_t videoW, int32_t videoH,
                                             const std::string& pipelineCachePath,
                                             const PostProcessConfig& initialConfig)
        : window_(window),
          surfaceW_(surfaceW),
          surfaceH_(surfaceH),
          videoW_(videoW),
          videoH_(videoH),
          pipelineCachePath_(pipelineCachePath),
          config_(initialConfig) {
    for (int i = 0; i < SLOT_COUNT; ++i) {
        slotReady_[i].store(false, std::memory_order_relaxed);
        slotFailed_[i].store(false, std::memory_order_relaxed);
    }
}

ZenithVulkanPresenter::~ZenithVulkanPresenter() {
    cleanup();
}

bool ZenithVulkanPresenter::initialize() {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!window_) {
        return false;
    }
    if (!ahbApi_.load()) {
        VLOGE("Failed to load AHardwareBuffer APIs from libandroid.so");
        return false;
    }
    if (!vk_.loadLibrary()) {
        VLOGE("Failed to load libvulkan.so");
        return false;
    }
    if (!createInstanceAndSurface()) return false;
    if (!pickPhysicalDeviceAndCreateLogicalDevice()) return false;
    if (!createSwapchain()) return false;
    if (!createRenderPasses()) return false;
    if (!createPipelineCacheFromDisk()) return false;
    if (!createDescriptorsAndSamplers()) return false;
    if (!createNisCoefficientBuffer()) return false;
    if (!createBasePipelinesAndInitialConfig()) return false;
    if (!createFrameSlots()) return false;

    initialized_ = true;
    startWarmupThread();
    VLOGI("ZenithVulkanPresenter initialized on %s (%dx%d -> swapchain %ux%u, initialUp=%d)",
          gpuName_.c_str(), videoW_, videoH_, swapchainExtent_.width, swapchainExtent_.height,
          config_.upscalerMode);
    return true;
}

bool ZenithVulkanPresenter::createInstanceAndSurface() {
    uint32_t apiVersion = VK_API_VERSION_1_0;
    if (vk_.EnumerateInstanceVersion) {
        vk_.EnumerateInstanceVersion(&apiVersion);
    }
    if (apiVersion < VK_API_VERSION_1_1) {
        VLOGE("Vulkan 1.1+ required (found 0x%x)", apiVersion);
        return false;
    }

    const char* instExts[] = {
            VK_KHR_SURFACE_EXTENSION_NAME,
            VK_KHR_ANDROID_SURFACE_EXTENSION_NAME
    };

    VkApplicationInfo appInfo{};
    appInfo.sType = VK_STRUCTURE_TYPE_APPLICATION_INFO;
    appInfo.pApplicationName = "MoonlightZenith";
    appInfo.apiVersion = VK_API_VERSION_1_1;

    VkInstanceCreateInfo ici{};
    ici.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    ici.pApplicationInfo = &appInfo;
    ici.enabledExtensionCount = 2;
    ici.ppEnabledExtensionNames = instExts;

    if (vk_.CreateInstance(&ici, nullptr, &instance_) != VK_SUCCESS) {
        VLOGE("vkCreateInstance failed");
        return false;
    }
    if (!vk_.loadInstanceFunctions(instance_)) {
        VLOGE("Failed to resolve Vulkan instance functions");
        return false;
    }

    VkAndroidSurfaceCreateInfoKHR sci{};
    sci.sType = VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;
    sci.window = window_;
    if (vk_.CreateAndroidSurfaceKHR(instance_, &sci, nullptr, &surface_) != VK_SUCCESS) {
        VLOGE("vkCreateAndroidSurfaceKHR failed");
        return false;
    }
    return true;
}

bool ZenithVulkanPresenter::pickPhysicalDeviceAndCreateLogicalDevice() {
    uint32_t devCount = 0;
    vk_.EnumeratePhysicalDevices(instance_, &devCount, nullptr);
    if (devCount == 0) {
        VLOGE("No Vulkan physical devices found");
        return false;
    }
    std::vector<VkPhysicalDevice> devices(devCount);
    vk_.EnumeratePhysicalDevices(instance_, &devCount, devices.data());

    for (VkPhysicalDevice pd : devices) {
        VkPhysicalDeviceProperties props{};
        vk_.GetPhysicalDeviceProperties(pd, &props);
        if (props.apiVersion < VK_API_VERSION_1_1) {
            continue;
        }

        uint32_t extCount = 0;
        vk_.EnumerateDeviceExtensionProperties(pd, nullptr, &extCount, nullptr);
        std::vector<VkExtensionProperties> exts(extCount);
        vk_.EnumerateDeviceExtensionProperties(pd, nullptr, &extCount, exts.data());
        if (!hasExtension(exts, VK_KHR_SWAPCHAIN_EXTENSION_NAME) ||
            !hasExtension(exts, VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME)) {
            continue;
        }

        VkPhysicalDeviceSamplerYcbcrConversionFeatures ycbcrFeats{};
        ycbcrFeats.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES;
        VkPhysicalDeviceFeatures2 feats2{};
        feats2.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2;
        feats2.pNext = &ycbcrFeats;
        vk_.GetPhysicalDeviceFeatures2(pd, &feats2);
        if (ycbcrFeats.samplerYcbcrConversion != VK_TRUE) {
            continue;
        }

        uint32_t qCount = 0;
        vk_.GetPhysicalDeviceQueueFamilyProperties(pd, &qCount, nullptr);
        std::vector<VkQueueFamilyProperties> qProps(qCount);
        vk_.GetPhysicalDeviceQueueFamilyProperties(pd, &qCount, qProps.data());

        for (uint32_t i = 0; i < qCount; ++i) {
            VkBool32 presentSupport = VK_FALSE;
            vk_.GetPhysicalDeviceSurfaceSupportKHR(pd, i, surface_, &presentSupport);
            if ((qProps[i].queueFlags & VK_QUEUE_GRAPHICS_BIT) && presentSupport == VK_TRUE) {
                physDevice_ = pd;
                graphicsQueueFamily_ = i;
                gpuName_ = props.deviceName;
                hasForeignQueueExt_ = hasExtension(exts, VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME);
                timestampPeriodNs_ = props.limits.timestampPeriod;
                timestampsSupported_ = (qProps[i].timestampValidBits > 0 && timestampPeriodNs_ > 0.0f);
                break;
            }
        }
        if (physDevice_ != VK_NULL_HANDLE) {
            break;
        }
    }

    if (physDevice_ == VK_NULL_HANDLE) {
        VLOGE("No Vulkan 1.1 device with AHB + YCbCr + Swapchain support");
        return false;
    }

    vk_.GetPhysicalDeviceMemoryProperties(physDevice_, &memProps_);

    float queuePriority = 1.0f;
    VkDeviceQueueCreateInfo qci{};
    qci.sType = VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO;
    qci.queueFamilyIndex = graphicsQueueFamily_;
    qci.queueCount = 1;
    qci.pQueuePriorities = &queuePriority;

    std::vector<const char*> devExts = {
            VK_KHR_SWAPCHAIN_EXTENSION_NAME,
            VK_ANDROID_EXTERNAL_MEMORY_ANDROID_HARDWARE_BUFFER_EXTENSION_NAME
    };
    if (hasForeignQueueExt_) {
        devExts.push_back(VK_EXT_QUEUE_FAMILY_FOREIGN_EXTENSION_NAME);
    }

    VkPhysicalDeviceSamplerYcbcrConversionFeatures enableYcbcr{};
    enableYcbcr.sType = VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_SAMPLER_YCBCR_CONVERSION_FEATURES;
    enableYcbcr.samplerYcbcrConversion = VK_TRUE;

    VkDeviceCreateInfo dci{};
    dci.sType = VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO;
    dci.pNext = &enableYcbcr;
    dci.queueCreateInfoCount = 1;
    dci.pQueueCreateInfos = &qci;
    dci.enabledExtensionCount = static_cast<uint32_t>(devExts.size());
    dci.ppEnabledExtensionNames = devExts.data();

    if (vk_.CreateDevice(physDevice_, &dci, nullptr, &device_) != VK_SUCCESS) {
        VLOGE("vkCreateDevice failed");
        return false;
    }
    if (!vk_.loadDeviceFunctions(device_)) {
        VLOGE("Failed to resolve Vulkan device functions");
        return false;
    }
    vk_.GetDeviceQueue(device_, graphicsQueueFamily_, 0, &queue_);
    return true;
}

bool ZenithVulkanPresenter::createSwapchain() {
    VkSurfaceCapabilitiesKHR caps{};
    if (vk_.GetPhysicalDeviceSurfaceCapabilitiesKHR(physDevice_, surface_, &caps) != VK_SUCCESS) {
        return false;
    }

    uint32_t fmtCount = 0;
    vk_.GetPhysicalDeviceSurfaceFormatsKHR(physDevice_, surface_, &fmtCount, nullptr);
    if (fmtCount == 0) return false;
    std::vector<VkSurfaceFormatKHR> formats(fmtCount);
    vk_.GetPhysicalDeviceSurfaceFormatsKHR(physDevice_, surface_, &fmtCount, formats.data());

    // All Bannerlator shaders output display/gamma-encoded RGB, so prefer UNORM (no sRGB re-encoding)
    VkSurfaceFormatKHR chosen = formats[0];
    for (const auto& f : formats) {
        if (f.format == VK_FORMAT_R8G8B8A8_UNORM && f.colorSpace == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
            chosen = f;
            break;
        }
    }
    swapchainFormat_ = chosen.format;

    if (caps.currentExtent.width != 0xFFFFFFFFu && caps.currentExtent.width > 0 && caps.currentExtent.height > 0) {
        swapchainExtent_ = caps.currentExtent;
    } else {
        uint32_t w = surfaceW_ > 0 ? static_cast<uint32_t>(surfaceW_) : 1280u;
        uint32_t h = surfaceH_ > 0 ? static_cast<uint32_t>(surfaceH_) : 720u;
        swapchainExtent_.width = std::clamp(w, caps.minImageExtent.width, caps.maxImageExtent.width);
        swapchainExtent_.height = std::clamp(h, caps.minImageExtent.height, caps.maxImageExtent.height);
    }

    uint32_t imageCount = std::max(caps.minImageCount, 3u);
    if (caps.maxImageCount > 0 && imageCount > caps.maxImageCount) {
        imageCount = caps.maxImageCount;
    }

    uint32_t pmCount = 0;
    vk_.GetPhysicalDeviceSurfacePresentModesKHR(physDevice_, surface_, &pmCount, nullptr);
    std::vector<VkPresentModeKHR> modes(pmCount);
    if (pmCount > 0) {
        vk_.GetPhysicalDeviceSurfacePresentModesKHR(physDevice_, surface_, &pmCount, modes.data());
    }
    VkPresentModeKHR presentMode = VK_PRESENT_MODE_FIFO_KHR;
    for (auto m : modes) {
        if (m == VK_PRESENT_MODE_MAILBOX_KHR) {
            presentMode = VK_PRESENT_MODE_MAILBOX_KHR;
            break;
        }
    }

    VkCompositeAlphaFlagBitsKHR compositeAlpha = VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
    if (!(caps.supportedCompositeAlpha & VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR)) {
        compositeAlpha = VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR;
    }

    VkSwapchainCreateInfoKHR sci{};
    sci.sType = VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;
    sci.surface = surface_;
    sci.minImageCount = imageCount;
    sci.imageFormat = chosen.format;
    sci.imageColorSpace = chosen.colorSpace;
    sci.imageExtent = swapchainExtent_;
    sci.imageArrayLayers = 1;
    sci.imageUsage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
    sci.imageSharingMode = VK_SHARING_MODE_EXCLUSIVE;
    sci.preTransform = (caps.supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR)
            ? VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR
            : caps.currentTransform;
    sci.compositeAlpha = compositeAlpha;
    sci.presentMode = presentMode;
    sci.clipped = VK_TRUE;
    sci.oldSwapchain = VK_NULL_HANDLE;

    if (vk_.CreateSwapchainKHR(device_, &sci, nullptr, &swapchain_) != VK_SUCCESS) {
        VLOGE("vkCreateSwapchainKHR failed");
        return false;
    }

    uint32_t scImgCount = 0;
    vk_.GetSwapchainImagesKHR(device_, swapchain_, &scImgCount, nullptr);
    swapchainImages_.resize(scImgCount);
    vk_.GetSwapchainImagesKHR(device_, swapchain_, &scImgCount, swapchainImages_.data());

    swapchainViews_.resize(scImgCount, VK_NULL_HANDLE);
    for (uint32_t i = 0; i < scImgCount; ++i) {
        VkImageViewCreateInfo ivci{};
        ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
        ivci.image = swapchainImages_[i];
        ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
        ivci.format = swapchainFormat_;
        ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
        if (vk_.CreateImageView(device_, &ivci, nullptr, &swapchainViews_[i]) != VK_SUCCESS) {
            return false;
        }
    }

    // If swapchainRenderPass_ already exists (resize recreation), rebuild framebuffers now
    if (swapchainRenderPass_ != VK_NULL_HANDLE) {
        swapchainFramebuffers_.resize(scImgCount, VK_NULL_HANDLE);
        for (uint32_t i = 0; i < scImgCount; ++i) {
            VkFramebufferCreateInfo fbci{};
            fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
            fbci.renderPass = swapchainRenderPass_;
            fbci.attachmentCount = 1;
            fbci.pAttachments = &swapchainViews_[i];
            fbci.width = swapchainExtent_.width;
            fbci.height = swapchainExtent_.height;
            fbci.layers = 1;
            if (vk_.CreateFramebuffer(device_, &fbci, nullptr, &swapchainFramebuffers_[i]) != VK_SUCCESS) {
                return false;
            }
        }
    }
    return true;
}

void ZenithVulkanPresenter::destroySwapchain() {
    for (auto fb : swapchainFramebuffers_) {
        if (fb) vk_.DestroyFramebuffer(device_, fb, nullptr);
    }
    swapchainFramebuffers_.clear();
    for (auto v : swapchainViews_) {
        if (v) vk_.DestroyImageView(device_, v, nullptr);
    }
    swapchainViews_.clear();
    swapchainImages_.clear();
    if (swapchain_) {
        vk_.DestroySwapchainKHR(device_, swapchain_, nullptr);
        swapchain_ = VK_NULL_HANDLE;
    }
}

bool ZenithVulkanPresenter::createRenderPasses() {
    // 1. Offscreen R8G8B8A8_UNORM render pass (clears letterbox bars to black, transitions to SHADER_READ_ONLY_OPTIMAL)
    {
        VkAttachmentDescription att{};
        att.format = VK_FORMAT_R8G8B8A8_UNORM;
        att.samples = VK_SAMPLE_COUNT_1_BIT;
        att.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        att.finalLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;

        VkAttachmentReference ref{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription sub{};
        sub.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        sub.colorAttachmentCount = 1;
        sub.pColorAttachments = &ref;

        VkSubpassDependency dep{};
        dep.srcSubpass = 0;
        dep.dstSubpass = VK_SUBPASS_EXTERNAL;
        dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.dstStageMask = VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT;
        dep.srcAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;
        dep.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;

        VkRenderPassCreateInfo rpci{};
        rpci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        rpci.attachmentCount = 1;
        rpci.pAttachments = &att;
        rpci.subpassCount = 1;
        rpci.pSubpasses = &sub;
        rpci.dependencyCount = 1;
        rpci.pDependencies = &dep;
        if (vk_.CreateRenderPass(device_, &rpci, nullptr, &offscreenRenderPass_) != VK_SUCCESS) {
            return false;
        }
    }

    // 2. Swapchain render pass (clears letterbox bars to black, transitions to PRESENT_SRC_KHR)
    {
        VkAttachmentDescription att{};
        att.format = swapchainFormat_;
        att.samples = VK_SAMPLE_COUNT_1_BIT;
        att.loadOp = VK_ATTACHMENT_LOAD_OP_CLEAR;
        att.storeOp = VK_ATTACHMENT_STORE_OP_STORE;
        att.stencilLoadOp = VK_ATTACHMENT_LOAD_OP_DONT_CARE;
        att.stencilStoreOp = VK_ATTACHMENT_STORE_OP_DONT_CARE;
        att.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
        att.finalLayout = VK_IMAGE_LAYOUT_PRESENT_SRC_KHR;

        VkAttachmentReference ref{0, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL};
        VkSubpassDescription sub{};
        sub.pipelineBindPoint = VK_PIPELINE_BIND_POINT_GRAPHICS;
        sub.colorAttachmentCount = 1;
        sub.pColorAttachments = &ref;

        VkSubpassDependency dep{};
        dep.srcSubpass = VK_SUBPASS_EXTERNAL;
        dep.dstSubpass = 0;
        dep.srcStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.dstStageMask = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
        dep.srcAccessMask = 0;
        dep.dstAccessMask = VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT;

        VkRenderPassCreateInfo rpci{};
        rpci.sType = VK_STRUCTURE_TYPE_RENDER_PASS_CREATE_INFO;
        rpci.attachmentCount = 1;
        rpci.pAttachments = &att;
        rpci.subpassCount = 1;
        rpci.pSubpasses = &sub;
        rpci.dependencyCount = 1;
        rpci.pDependencies = &dep;
        if (vk_.CreateRenderPass(device_, &rpci, nullptr, &swapchainRenderPass_) != VK_SUCCESS) {
            return false;
        }
    }

    // Create initial swapchain framebuffers now that swapchainRenderPass_ exists
    swapchainFramebuffers_.resize(swapchainViews_.size(), VK_NULL_HANDLE);
    for (size_t i = 0; i < swapchainViews_.size(); ++i) {
        VkFramebufferCreateInfo fbci{};
        fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
        fbci.renderPass = swapchainRenderPass_;
        fbci.attachmentCount = 1;
        fbci.pAttachments = &swapchainViews_[i];
        fbci.width = swapchainExtent_.width;
        fbci.height = swapchainExtent_.height;
        fbci.layers = 1;
        if (vk_.CreateFramebuffer(device_, &fbci, nullptr, &swapchainFramebuffers_[i]) != VK_SUCCESS) {
            return false;
        }
    }
    return true;
}

bool ZenithVulkanPresenter::createPipelineCacheFromDisk() {
    if (!vk_.CreatePipelineCache) {
        return true;
    }
    std::vector<uint8_t> initialData;
    if (!pipelineCachePath_.empty()) {
        FILE* f = std::fopen(pipelineCachePath_.c_str(), "rb");
        if (f) {
            if (std::fseek(f, 0, SEEK_END) == 0) {
                long sz = std::ftell(f);
                if (sz > 0 && sz <= 32 * 1024 * 1024 && std::fseek(f, 0, SEEK_SET) == 0) {
                    initialData.resize(static_cast<size_t>(sz));
                    if (std::fread(initialData.data(), 1, initialData.size(), f) != initialData.size()) {
                        initialData.clear();
                    }
                }
            }
            std::fclose(f);
        }
    }

    VkPipelineCacheCreateInfo pcci{};
    pcci.sType = VK_STRUCTURE_TYPE_PIPELINE_CACHE_CREATE_INFO;
    pcci.initialDataSize = initialData.size();
    pcci.pInitialData = initialData.empty() ? nullptr : initialData.data();
    if (vk_.CreatePipelineCache(device_, &pcci, nullptr, &pipelineCache_) != VK_SUCCESS) {
        VLOGW("vkCreatePipelineCache failed; continuing without disk cache");
        pipelineCache_ = VK_NULL_HANDLE;
    } else if (!initialData.empty()) {
        VLOGI("Loaded Vulkan pipeline cache (%zu bytes)", initialData.size());
    }
    return true;
}

void ZenithVulkanPresenter::savePipelineCacheToDisk() {
    if (!pipelineCache_ || !vk_.GetPipelineCacheData || pipelineCachePath_.empty()) {
        return;
    }
    if (!pipelineCacheDirty_.exchange(false, std::memory_order_acq_rel)) {
        return;
    }
    size_t dataSize = 0;
    if (vk_.GetPipelineCacheData(device_, pipelineCache_, &dataSize, nullptr) != VK_SUCCESS ||
        dataSize == 0 || dataSize > 32 * 1024 * 1024) {
        return;
    }
    std::vector<uint8_t> data(dataSize);
    if (vk_.GetPipelineCacheData(device_, pipelineCache_, &dataSize, data.data()) != VK_SUCCESS ||
        dataSize == 0) {
        return;
    }
    std::string tmpPath = pipelineCachePath_ + ".tmp";
    FILE* f = std::fopen(tmpPath.c_str(), "wb");
    if (!f) {
        return;
    }
    const bool ok = (std::fwrite(data.data(), 1, dataSize, f) == dataSize);
    std::fclose(f);
    if (ok) {
        if (std::rename(tmpPath.c_str(), pipelineCachePath_.c_str()) == 0) {
            VLOGI("Saved Vulkan pipeline cache (%zu bytes)", dataSize);
        } else {
            std::remove(tmpPath.c_str());
        }
    } else {
        std::remove(tmpPath.c_str());
    }
}

bool ZenithVulkanPresenter::createDescriptorsAndSamplers() {
    VkSamplerCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
    sci.magFilter = VK_FILTER_LINEAR;
    sci.minFilter = VK_FILTER_LINEAR;
    sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    sci.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.maxLod = 0.0f;
    if (vk_.CreateSampler(device_, &sci, nullptr, &linearSampler_) != VK_SUCCESS) {
        return false;
    }

    VkDescriptorSetLayoutBinding samplerBinding{};
    samplerBinding.binding = 0;
    samplerBinding.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    samplerBinding.descriptorCount = 1;
    samplerBinding.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;

    VkDescriptorSetLayoutCreateInfo dslci{};
    dslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    dslci.bindingCount = 1;
    dslci.pBindings = &samplerBinding;
    if (vk_.CreateDescriptorSetLayout(device_, &dslci, nullptr, &stdDsLayout_) != VK_SUCCESS) {
        return false;
    }

    VkDescriptorSetLayoutBinding uboBinding{};
    uboBinding.binding = 0;
    uboBinding.descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
    uboBinding.descriptorCount = 1;
    uboBinding.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;

    VkDescriptorSetLayoutCreateInfo uboDslci{};
    uboDslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    uboDslci.bindingCount = 1;
    uboDslci.pBindings = &uboBinding;
    if (vk_.CreateDescriptorSetLayout(device_, &uboDslci, nullptr, &nisUboDsLayout_) != VK_SUCCESS) {
        return false;
    }

    VkDescriptorPoolSize poolSizes[] = {
            {VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, 64},
            {VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER, 4}
    };
    VkDescriptorPoolCreateInfo dpci{};
    dpci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_POOL_CREATE_INFO;
    dpci.flags = VK_DESCRIPTOR_POOL_CREATE_FREE_DESCRIPTOR_SET_BIT;
    dpci.maxSets = 68;
    dpci.poolSizeCount = 2;
    dpci.pPoolSizes = poolSizes;
    if (vk_.CreateDescriptorPool(device_, &dpci, nullptr, &descriptorPool_) != VK_SUCCESS) {
        return false;
    }

    VkPushConstantRange pcRange{};
    pcRange.stageFlags = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
    pcRange.offset = 0;
    pcRange.size = 128;

    VkPipelineLayoutCreateInfo plci{};
    plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    plci.setLayoutCount = 1;
    plci.pSetLayouts = &stdDsLayout_;
    plci.pushConstantRangeCount = 1;
    plci.pPushConstantRanges = &pcRange;
    if (vk_.CreatePipelineLayout(device_, &plci, nullptr, &stdPipelineLayout_) != VK_SUCCESS) {
        return false;
    }

    VkDescriptorSetLayout nisLayouts[] = {stdDsLayout_, nisUboDsLayout_};
    VkPipelineLayoutCreateInfo nisPlci{};
    nisPlci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    nisPlci.setLayoutCount = 2;
    nisPlci.pSetLayouts = nisLayouts;
    nisPlci.pushConstantRangeCount = 1;
    nisPlci.pPushConstantRanges = &pcRange;
    if (vk_.CreatePipelineLayout(device_, &nisPlci, nullptr, &nisPipelineLayout_) != VK_SUCCESS) {
        return false;
    }

    return true;
}

bool ZenithVulkanPresenter::createNisCoefficientBuffer() {
    const VkDeviceSize uboSize = sizeof(kNisCoefScale) + sizeof(kNisCoefUsm);

    VkBufferCreateInfo bci{};
    bci.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
    bci.size = uboSize;
    bci.usage = VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT;
    bci.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    if (vk_.CreateBuffer(device_, &bci, nullptr, &nisCoefBuffer_) != VK_SUCCESS) {
        return false;
    }

    VkMemoryRequirements req{};
    vk_.GetBufferMemoryRequirements(device_, nisCoefBuffer_, &req);
    uint32_t memIdx = findMemoryType(
            req.memoryTypeBits,
            VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
    if (memIdx == UINT32_MAX) {
        return false;
    }

    VkMemoryAllocateInfo mai{};
    mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    mai.allocationSize = req.size;
    mai.memoryTypeIndex = memIdx;
    if (vk_.AllocateMemory(device_, &mai, nullptr, &nisCoefMemory_) != VK_SUCCESS) {
        return false;
    }
    vk_.BindBufferMemory(device_, nisCoefBuffer_, nisCoefMemory_, 0);

    void* mapped = nullptr;
    if (vk_.MapMemory(device_, nisCoefMemory_, 0, uboSize, 0, &mapped) != VK_SUCCESS || !mapped) {
        return false;
    }
    std::memcpy(mapped, kNisCoefScale, sizeof(kNisCoefScale));
    std::memcpy(static_cast<uint8_t*>(mapped) + sizeof(kNisCoefScale), kNisCoefUsm, sizeof(kNisCoefUsm));
    vk_.UnmapMemory(device_, nisCoefMemory_);

    VkDescriptorSetAllocateInfo dsai{};
    dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    dsai.descriptorPool = descriptorPool_;
    dsai.descriptorSetCount = 1;
    dsai.pSetLayouts = &nisUboDsLayout_;
    if (vk_.AllocateDescriptorSets(device_, &dsai, &nisCoefDs_) != VK_SUCCESS) {
        return false;
    }

    VkDescriptorBufferInfo dbi{nisCoefBuffer_, 0, uboSize};
    VkWriteDescriptorSet w{};
    w.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w.dstSet = nisCoefDs_;
    w.dstBinding = 0;
    w.descriptorCount = 1;
    w.descriptorType = VK_DESCRIPTOR_TYPE_UNIFORM_BUFFER;
    w.pBufferInfo = &dbi;
    vk_.UpdateDescriptorSets(device_, 1, &w, 0, nullptr);
    return true;
}

VkShaderModule ZenithVulkanPresenter::createShaderModule(const uint32_t* code, size_t sizeBytes) {
    VkShaderModuleCreateInfo smci{};
    smci.sType = VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
    smci.codeSize = sizeBytes;
    smci.pCode = code;
    VkShaderModule mod = VK_NULL_HANDLE;
    if (vk_.CreateShaderModule(device_, &smci, nullptr, &mod) != VK_SUCCESS) {
        return VK_NULL_HANDLE;
    }
    return mod;
}

VkPipeline ZenithVulkanPresenter::createGraphicsPipeline(VkPipelineLayout layout,
                                                         VkRenderPass renderPass,
                                                         VkShaderModule fragModule) {
    VkPipelineShaderStageCreateInfo stages[2]{};
    stages[0].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[0].stage = VK_SHADER_STAGE_VERTEX_BIT;
    stages[0].module = vertModule_;
    stages[0].pName = "main";
    stages[1].sType = VK_STRUCTURE_TYPE_PIPELINE_SHADER_STAGE_CREATE_INFO;
    stages[1].stage = VK_SHADER_STAGE_FRAGMENT_BIT;
    stages[1].module = fragModule;
    stages[1].pName = "main";

    VkPipelineVertexInputStateCreateInfo vi{};
    vi.sType = VK_STRUCTURE_TYPE_PIPELINE_VERTEX_INPUT_STATE_CREATE_INFO;

    VkPipelineInputAssemblyStateCreateInfo ia{};
    ia.sType = VK_STRUCTURE_TYPE_PIPELINE_INPUT_ASSEMBLY_STATE_CREATE_INFO;
    ia.topology = VK_PRIMITIVE_TOPOLOGY_TRIANGLE_STRIP;

    VkPipelineViewportStateCreateInfo vp{};
    vp.sType = VK_STRUCTURE_TYPE_PIPELINE_VIEWPORT_STATE_CREATE_INFO;
    vp.viewportCount = 1;
    vp.scissorCount = 1;

    VkPipelineRasterizationStateCreateInfo rs{};
    rs.sType = VK_STRUCTURE_TYPE_PIPELINE_RASTERIZATION_STATE_CREATE_INFO;
    rs.polygonMode = VK_POLYGON_MODE_FILL;
    rs.cullMode = VK_CULL_MODE_NONE;
    rs.frontFace = VK_FRONT_FACE_COUNTER_CLOCKWISE;
    rs.lineWidth = 1.0f;

    VkPipelineMultisampleStateCreateInfo ms{};
    ms.sType = VK_STRUCTURE_TYPE_PIPELINE_MULTISAMPLE_STATE_CREATE_INFO;
    ms.rasterizationSamples = VK_SAMPLE_COUNT_1_BIT;

    VkPipelineColorBlendAttachmentState cba{};
    cba.colorWriteMask = VK_COLOR_COMPONENT_R_BIT | VK_COLOR_COMPONENT_G_BIT |
                         VK_COLOR_COMPONENT_B_BIT | VK_COLOR_COMPONENT_A_BIT;
    cba.blendEnable = VK_FALSE;

    VkPipelineColorBlendStateCreateInfo cb{};
    cb.sType = VK_STRUCTURE_TYPE_PIPELINE_COLOR_BLEND_STATE_CREATE_INFO;
    cb.attachmentCount = 1;
    cb.pAttachments = &cba;

    VkDynamicState dynStates[] = {VK_DYNAMIC_STATE_VIEWPORT, VK_DYNAMIC_STATE_SCISSOR};
    VkPipelineDynamicStateCreateInfo dyn{};
    dyn.sType = VK_STRUCTURE_TYPE_PIPELINE_DYNAMIC_STATE_CREATE_INFO;
    dyn.dynamicStateCount = 2;
    dyn.pDynamicStates = dynStates;

    VkGraphicsPipelineCreateInfo gpci{};
    gpci.sType = VK_STRUCTURE_TYPE_GRAPHICS_PIPELINE_CREATE_INFO;
    gpci.stageCount = 2;
    gpci.pStages = stages;
    gpci.pVertexInputState = &vi;
    gpci.pInputAssemblyState = &ia;
    gpci.pViewportState = &vp;
    gpci.pRasterizationState = &rs;
    gpci.pMultisampleState = &ms;
    gpci.pColorBlendState = &cb;
    gpci.pDynamicState = &dyn;
    gpci.layout = layout;
    gpci.renderPass = renderPass;
    gpci.subpass = 0;

    VkPipeline pipeline = VK_NULL_HANDLE;
    if (vk_.CreateGraphicsPipelines(device_, pipelineCache_, 1, &gpci, nullptr, &pipeline) != VK_SUCCESS) {
        return VK_NULL_HANDLE;
    }
    pipelineCacheDirty_.store(true, std::memory_order_relaxed);
    return pipeline;
}

int32_t ZenithVulkanPresenter::slotForUpscalerMode(int32_t upMode) {
    switch (upMode) {
        case UP_SGSR: return SLOT_SGSR;
        case UP_SGSR_HQ: return SLOT_SGSR_HQ;
        case UP_FSR1: return SLOT_FSR1;
        case UP_CAS: return SLOT_CAS;
        case UP_NIS: return SLOT_NIS;
        default: return -1;
    }
}

bool ZenithVulkanPresenter::isUpscalerReady(int32_t upMode) const {
    if (upMode == UP_NONE) {
        return true;
    }
    int32_t slot = slotForUpscalerMode(upMode);
    return slot >= 0 && slotReady_[slot].load(std::memory_order_acquire);
}

bool ZenithVulkanPresenter::compilePipelineSlot(int32_t slotId) {
    if (slotId < 0 || slotId >= SLOT_COUNT) {
        return false;
    }
    if (slotReady_[slotId].load(std::memory_order_acquire)) {
        return true;
    }

    auto makePair = [&](const uint32_t* code, size_t bytes, VkPipelineLayout layout,
                        PipelinePair& out) -> bool {
        VkShaderModule mod = createShaderModule(code, bytes);
        if (!mod) return false;
        out.offscreen = createGraphicsPipeline(layout, offscreenRenderPass_, mod);
        out.swapchain = createGraphicsPipeline(layout, swapchainRenderPass_, mod);
        vk_.DestroyShaderModule(device_, mod, nullptr);
        return out.offscreen != VK_NULL_HANDLE && out.swapchain != VK_NULL_HANDLE;
    };

    bool ok = false;
    switch (slotId) {
        case SLOT_SGSR:
            ok = makePair(sgsr_half_code, sizeof(sgsr_half_code), stdPipelineLayout_, sgsrPipeline_);
            break;
        case SLOT_SGSR_HQ:
            ok = makePair(sgsr_quality_half_code, sizeof(sgsr_quality_half_code), stdPipelineLayout_, sgsrHqPipeline_);
            break;
        case SLOT_FSR1: {
            VkShaderModule easuMod = createShaderModule(fsr_easu_half_code, sizeof(fsr_easu_half_code));
            if (easuMod) {
                fsrEasuOffscreenPipeline_ = createGraphicsPipeline(stdPipelineLayout_, offscreenRenderPass_, easuMod);
                vk_.DestroyShaderModule(device_, easuMod, nullptr);
            }
            ok = (fsrEasuOffscreenPipeline_ != VK_NULL_HANDLE) &&
                 makePair(fsr_rcas_half_code, sizeof(fsr_rcas_half_code), stdPipelineLayout_, fsrRcasPipeline_);
            break;
        }
        case SLOT_CAS:
            ok = makePair(cas_ffx_half_code, sizeof(cas_ffx_half_code), stdPipelineLayout_, casPipeline_);
            break;
        case SLOT_NIS: {
            VkShaderModule lumaMod = createShaderModule(nis_luma_fp32_code, sizeof(nis_luma_fp32_code));
            if (lumaMod) {
                nisLumaOffscreenPipeline_ = createGraphicsPipeline(stdPipelineLayout_, offscreenRenderPass_, lumaMod);
                vk_.DestroyShaderModule(device_, lumaMod, nullptr);
            }
            ok = (nisLumaOffscreenPipeline_ != VK_NULL_HANDLE) &&
                 makePair(nis3_fp32_code, sizeof(nis3_fp32_code), nisPipelineLayout_, nis3Pipeline_);
            break;
        }
        case SLOT_DEBAND:
            ok = makePair(deband_code, sizeof(deband_code), stdPipelineLayout_, debandPipeline_);
            break;
        case SLOT_HDR:
            ok = makePair(hdr_code, sizeof(hdr_code), stdPipelineLayout_, hdrPipeline_);
            break;
        case SLOT_COLOR:
            ok = makePair(color_code, sizeof(color_code), stdPipelineLayout_, colorPipeline_);
            break;
        default:
            break;
    }

    if (ok) {
        slotReady_[slotId].store(true, std::memory_order_release);
    } else {
        slotFailed_[slotId].store(true, std::memory_order_release);
        VLOGW("Failed to compile Vulkan pipeline slot %d", slotId);
    }
    return ok;
}

bool ZenithVulkanPresenter::createBasePipelinesAndInitialConfig() {
    vertModule_ = createShaderModule(upscale_vert_code, sizeof(upscale_vert_code));
    windowFragModule_ = createShaderModule(window_frag_code, sizeof(window_frag_code));
    if (!vertModule_ || !windowFragModule_) {
        return false;
    }

    blitPipeline_.offscreen = createGraphicsPipeline(stdPipelineLayout_, offscreenRenderPass_, windowFragModule_);
    blitPipeline_.swapchain = createGraphicsPipeline(stdPipelineLayout_, swapchainRenderPass_, windowFragModule_);
    if (!blitPipeline_.offscreen || !blitPipeline_.swapchain) {
        return false;
    }

    // Compile ONLY the active initial mode + enabled post-fx at startup; warmupThread_ handles the rest
    int32_t initSlot = slotForUpscalerMode(config_.upscalerMode);
    if (initSlot >= 0 && compilePipelineSlot(initSlot)) {
        lastReadyUpMode_ = config_.upscalerMode;
    }
    if (config_.debanding) compilePipelineSlot(SLOT_DEBAND);
    if (config_.fakeHdr) compilePipelineSlot(SLOT_HDR);
    if (config_.isColorGradeActive()) compilePipelineSlot(SLOT_COLOR);
    savePipelineCacheToDisk();
    return true;
}

void ZenithVulkanPresenter::startWarmupThread() {
    bool anyPending = false;
    for (int i = 0; i < SLOT_COUNT; ++i) {
        if (!slotReady_[i].load(std::memory_order_acquire) &&
            !slotFailed_[i].load(std::memory_order_acquire)) {
            anyPending = true;
            break;
        }
    }
    if (!anyPending) {
        return;
    }
    warmupStop_ = false;
    warmupThread_ = std::thread(&ZenithVulkanPresenter::warmupLoop, this);
}

void ZenithVulkanPresenter::stopWarmupThread() {
    {
        std::lock_guard<std::mutex> lk(warmupMutex_);
        warmupStop_ = true;
    }
    warmupCv_.notify_all();
    if (warmupThread_.joinable()) {
        warmupThread_.join();
    }
}

void ZenithVulkanPresenter::warmupLoop() {
    int32_t lastAppliedNice = -100;
    auto applyNice = [&](int32_t niceVal) {
        if (niceVal != lastAppliedNice) {
            setpriority(PRIO_PROCESS, 0, niceVal);
            lastAppliedNice = niceVal;
        }
    };

    while (true) {
        int32_t nextSlot = -1;
        int32_t tier = WARMUP_TIER_IDLE;
        bool isUrgent = false;

        {
            std::unique_lock<std::mutex> lk(warmupMutex_);
            if (warmupStop_) {
                break;
            }
            tier = warmupTier_;
            if (urgentSlot_ >= 0 && urgentSlot_ < SLOT_COUNT &&
                !slotReady_[urgentSlot_].load(std::memory_order_acquire) &&
                !slotFailed_[urgentSlot_].load(std::memory_order_acquire)) {
                nextSlot = urgentSlot_;
                urgentSlot_ = -1;
                isUrgent = true;
            } else {
                urgentSlot_ = -1;
                for (int i = 0; i < SLOT_COUNT; ++i) {
                    if (!slotReady_[i].load(std::memory_order_acquire) &&
                        !slotFailed_[i].load(std::memory_order_acquire)) {
                        nextSlot = i;
                        break;
                    }
                }
            }
            if (nextSlot < 0) {
                break;
            }
        }

        if (isUrgent || tier >= WARMUP_TIER_URGENT) {
            applyNice(0);   // 1x full speed for immediate user-selected mode
        } else if (tier == WARMUP_TIER_MENU) {
            applyNice(10);  // ~1/2x background when Attect menu is open
        } else {
            applyNice(19);  // ~1/4x lowest priority while streaming
        }

        compilePipelineSlot(nextSlot);

        if (!isUrgent) {
            int yieldMs = (tier == WARMUP_TIER_MENU) ? 5 : 25;
            std::unique_lock<std::mutex> lk(warmupMutex_);
            warmupCv_.wait_for(lk, std::chrono::milliseconds(yieldMs), [&]() {
                return warmupStop_ || urgentSlot_ >= 0 || warmupTier_ > tier;
            });
        }
    }

    savePipelineCacheToDisk();
}

void ZenithVulkanPresenter::destroyPipelines() {
    auto destroyPair = [&](PipelinePair& p) {
        if (p.offscreen) vk_.DestroyPipeline(device_, p.offscreen, nullptr);
        if (p.swapchain) vk_.DestroyPipeline(device_, p.swapchain, nullptr);
        p = {};
    };
    destroyPair(blitPipeline_);
    destroyPair(sgsrPipeline_);
    destroyPair(sgsrHqPipeline_);
    destroyPair(fsrRcasPipeline_);
    destroyPair(nis3Pipeline_);
    destroyPair(casPipeline_);
    destroyPair(colorPipeline_);
    destroyPair(hdrPipeline_);
    destroyPair(debandPipeline_);
    if (fsrEasuOffscreenPipeline_) {
        vk_.DestroyPipeline(device_, fsrEasuOffscreenPipeline_, nullptr);
        fsrEasuOffscreenPipeline_ = VK_NULL_HANDLE;
    }
    if (nisLumaOffscreenPipeline_) {
        vk_.DestroyPipeline(device_, nisLumaOffscreenPipeline_, nullptr);
        nisLumaOffscreenPipeline_ = VK_NULL_HANDLE;
    }
    if (windowFragModule_) {
        vk_.DestroyShaderModule(device_, windowFragModule_, nullptr);
        windowFragModule_ = VK_NULL_HANDLE;
    }
    if (vertModule_) {
        vk_.DestroyShaderModule(device_, vertModule_, nullptr);
        vertModule_ = VK_NULL_HANDLE;
    }
    for (int i = 0; i < SLOT_COUNT; ++i) {
        slotReady_[i].store(false, std::memory_order_relaxed);
        slotFailed_[i].store(false, std::memory_order_relaxed);
    }
}

bool ZenithVulkanPresenter::createFrameSlots() {
    VkCommandPoolCreateInfo cpci{};
    cpci.sType = VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    cpci.flags = VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    cpci.queueFamilyIndex = graphicsQueueFamily_;
    if (vk_.CreateCommandPool(device_, &cpci, nullptr, &commandPool_) != VK_SUCCESS) {
        return false;
    }

    VkCommandBufferAllocateInfo cbai{};
    cbai.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    cbai.commandPool = commandPool_;
    cbai.level = VK_COMMAND_BUFFER_LEVEL_PRIMARY;
    cbai.commandBufferCount = kMaxFramesInFlight;
    VkCommandBuffer cmds[kMaxFramesInFlight]{};
    if (vk_.AllocateCommandBuffers(device_, &cbai, cmds) != VK_SUCCESS) {
        return false;
    }

    VkSemaphoreCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    VkFenceCreateInfo fci{};
    fci.sType = VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    fci.flags = VK_FENCE_CREATE_SIGNALED_BIT;

    for (uint32_t i = 0; i < kMaxFramesInFlight; ++i) {
        frames_[i].cmd = cmds[i];
        frames_[i].hasPendingTimestamp = false;
        if (vk_.CreateSemaphore(device_, &sci, nullptr, &frames_[i].imageAvailable) != VK_SUCCESS ||
            vk_.CreateSemaphore(device_, &sci, nullptr, &frames_[i].renderFinished) != VK_SUCCESS ||
            vk_.CreateFence(device_, &fci, nullptr, &frames_[i].inFlight) != VK_SUCCESS) {
            return false;
        }
    }

    if (timestampsSupported_ && vk_.CreateQueryPool && vk_.CmdResetQueryPool &&
        vk_.CmdWriteTimestamp && vk_.GetQueryPoolResults) {
        VkQueryPoolCreateInfo qpci{};
        qpci.sType = VK_STRUCTURE_TYPE_QUERY_POOL_CREATE_INFO;
        qpci.queryType = VK_QUERY_TYPE_TIMESTAMP;
        qpci.queryCount = kMaxFramesInFlight * 2;
        if (vk_.CreateQueryPool(device_, &qpci, nullptr, &timestampPool_) != VK_SUCCESS) {
            timestampPool_ = VK_NULL_HANDLE;
        }
    }
    return true;
}

uint32_t ZenithVulkanPresenter::findMemoryType(uint32_t typeBits, VkMemoryPropertyFlags required) const {
    for (uint32_t i = 0; i < memProps_.memoryTypeCount; ++i) {
        if ((typeBits & (1u << i)) &&
            (memProps_.memoryTypes[i].propertyFlags & required) == required) {
            return i;
        }
    }
    return UINT32_MAX;
}

bool ZenithVulkanPresenter::ensureTarget(RenderTarget& target, uint32_t width, uint32_t height) {
    if (width == 0 || height == 0) return false;
    if (target.image != VK_NULL_HANDLE && target.width == width && target.height == height) {
        return true;
    }
    destroyTarget(target);

    VkImageCreateInfo ici{};
    ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    ici.imageType = VK_IMAGE_TYPE_2D;
    ici.format = VK_FORMAT_R8G8B8A8_UNORM;
    ici.extent = {width, height, 1};
    ici.mipLevels = 1;
    ici.arrayLayers = 1;
    ici.samples = VK_SAMPLE_COUNT_1_BIT;
    ici.tiling = VK_IMAGE_TILING_OPTIMAL;
    ici.usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
    ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    if (vk_.CreateImage(device_, &ici, nullptr, &target.image) != VK_SUCCESS) {
        return false;
    }

    VkMemoryRequirements req{};
    vk_.GetImageMemoryRequirements(device_, target.image, &req);
    uint32_t memIdx = findMemoryType(req.memoryTypeBits, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
    if (memIdx == UINT32_MAX) {
        memIdx = findMemoryType(req.memoryTypeBits, 0);
    }
    if (memIdx == UINT32_MAX) {
        destroyTarget(target);
        return false;
    }

    VkMemoryAllocateInfo mai{};
    mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    mai.allocationSize = req.size;
    mai.memoryTypeIndex = memIdx;
    if (vk_.AllocateMemory(device_, &mai, nullptr, &target.memory) != VK_SUCCESS) {
        destroyTarget(target);
        return false;
    }
    vk_.BindImageMemory(device_, target.image, target.memory, 0);

    VkImageViewCreateInfo ivci{};
    ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
    ivci.image = target.image;
    ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
    ivci.format = VK_FORMAT_R8G8B8A8_UNORM;
    ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    if (vk_.CreateImageView(device_, &ivci, nullptr, &target.view) != VK_SUCCESS) {
        destroyTarget(target);
        return false;
    }

    VkFramebufferCreateInfo fbci{};
    fbci.sType = VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO;
    fbci.renderPass = offscreenRenderPass_;
    fbci.attachmentCount = 1;
    fbci.pAttachments = &target.view;
    fbci.width = width;
    fbci.height = height;
    fbci.layers = 1;
    if (vk_.CreateFramebuffer(device_, &fbci, nullptr, &target.framebuffer) != VK_SUCCESS) {
        destroyTarget(target);
        return false;
    }

    VkDescriptorSetAllocateInfo dsai{};
    dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    dsai.descriptorPool = descriptorPool_;
    dsai.descriptorSetCount = 1;
    dsai.pSetLayouts = &stdDsLayout_;
    if (vk_.AllocateDescriptorSets(device_, &dsai, &target.descriptorSet) != VK_SUCCESS) {
        destroyTarget(target);
        return false;
    }

    VkDescriptorImageInfo dii{linearSampler_, target.view, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL};
    VkWriteDescriptorSet w{};
    w.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w.dstSet = target.descriptorSet;
    w.dstBinding = 0;
    w.descriptorCount = 1;
    w.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    w.pImageInfo = &dii;
    vk_.UpdateDescriptorSets(device_, 1, &w, 0, nullptr);

    target.width = width;
    target.height = height;
    return true;
}

void ZenithVulkanPresenter::destroyTarget(RenderTarget& target) {
    if (target.descriptorSet) {
        vk_.FreeDescriptorSets(device_, descriptorPool_, 1, &target.descriptorSet);
        target.descriptorSet = VK_NULL_HANDLE;
    }
    if (target.framebuffer) {
        vk_.DestroyFramebuffer(device_, target.framebuffer, nullptr);
        target.framebuffer = VK_NULL_HANDLE;
    }
    if (target.view) {
        vk_.DestroyImageView(device_, target.view, nullptr);
        target.view = VK_NULL_HANDLE;
    }
    if (target.image) {
        vk_.DestroyImage(device_, target.image, nullptr);
        target.image = VK_NULL_HANDLE;
    }
    if (target.memory) {
        vk_.FreeMemory(device_, target.memory, nullptr);
        target.memory = VK_NULL_HANDLE;
    }
    target.width = 0;
    target.height = 0;
}

bool ZenithVulkanPresenter::ensureYcbcrPipeline(const VkAndroidHardwareBufferFormatPropertiesANDROID& fmtProps) {
    if (ycbcrConversion_ != VK_NULL_HANDLE && cachedExternalFormat_ == fmtProps.externalFormat) {
        return true;
    }

    // External format changed (or first frame): wait idle before replacing immutable YCbCr pipeline
    vk_.DeviceWaitIdle(device_);
    clearAhbCache();
    destroyYcbcrResources();

    VkExternalFormatANDROID extFmt{};
    extFmt.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
    extFmt.externalFormat = fmtProps.externalFormat;

    const bool linearChroma =
            (fmtProps.formatFeatures & VK_FORMAT_FEATURE_SAMPLED_IMAGE_YCBCR_CONVERSION_LINEAR_FILTER_BIT) != 0;
    const VkFilter filter = linearChroma ? VK_FILTER_LINEAR : VK_FILTER_NEAREST;

    VkSamplerYcbcrConversionCreateInfo yci{};
    yci.sType = VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_CREATE_INFO;
    yci.pNext = &extFmt;
    yci.format = VK_FORMAT_UNDEFINED;
    yci.ycbcrModel = fmtProps.suggestedYcbcrModel;
    yci.ycbcrRange = fmtProps.suggestedYcbcrRange;
    yci.components = fmtProps.samplerYcbcrConversionComponents;
    yci.xChromaOffset = fmtProps.suggestedXChromaOffset;
    yci.yChromaOffset = fmtProps.suggestedYChromaOffset;
    yci.chromaFilter = filter;
    yci.forceExplicitReconstruction = VK_FALSE;

    if (vk_.CreateSamplerYcbcrConversion(device_, &yci, nullptr, &ycbcrConversion_) != VK_SUCCESS) {
        VLOGE("vkCreateSamplerYcbcrConversion failed for externalFormat=0x%llx",
              static_cast<unsigned long long>(fmtProps.externalFormat));
        return false;
    }

    VkSamplerYcbcrConversionInfo ycbcrInfo{};
    ycbcrInfo.sType = VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_INFO;
    ycbcrInfo.conversion = ycbcrConversion_;

    VkSamplerCreateInfo sci{};
    sci.sType = VK_STRUCTURE_TYPE_SAMPLER_CREATE_INFO;
    sci.pNext = &ycbcrInfo;
    sci.magFilter = filter;
    sci.minFilter = filter;
    sci.mipmapMode = VK_SAMPLER_MIPMAP_MODE_NEAREST;
    sci.addressModeU = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.addressModeV = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.addressModeW = VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE;
    sci.anisotropyEnable = VK_FALSE;
    sci.unnormalizedCoordinates = VK_FALSE;
    if (vk_.CreateSampler(device_, &sci, nullptr, &ycbcrSampler_) != VK_SUCCESS) {
        destroyYcbcrResources();
        return false;
    }

    VkDescriptorSetLayoutBinding binding{};
    binding.binding = 0;
    binding.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    binding.descriptorCount = 1;
    binding.stageFlags = VK_SHADER_STAGE_FRAGMENT_BIT;
    binding.pImmutableSamplers = &ycbcrSampler_;

    VkDescriptorSetLayoutCreateInfo dslci{};
    dslci.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_LAYOUT_CREATE_INFO;
    dslci.bindingCount = 1;
    dslci.pBindings = &binding;
    if (vk_.CreateDescriptorSetLayout(device_, &dslci, nullptr, &ycbcrDsLayout_) != VK_SUCCESS) {
        destroyYcbcrResources();
        return false;
    }

    VkPushConstantRange pcRange{};
    pcRange.stageFlags = VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT;
    pcRange.offset = 0;
    pcRange.size = 128;

    VkPipelineLayoutCreateInfo plci{};
    plci.sType = VK_STRUCTURE_TYPE_PIPELINE_LAYOUT_CREATE_INFO;
    plci.setLayoutCount = 1;
    plci.pSetLayouts = &ycbcrDsLayout_;
    plci.pushConstantRangeCount = 1;
    plci.pPushConstantRanges = &pcRange;
    if (vk_.CreatePipelineLayout(device_, &plci, nullptr, &ycbcrPipelineLayout_) != VK_SUCCESS) {
        destroyYcbcrResources();
        return false;
    }

    ycbcrBlitPipeline_.offscreen = createGraphicsPipeline(ycbcrPipelineLayout_, offscreenRenderPass_, windowFragModule_);
    ycbcrBlitPipeline_.swapchain = createGraphicsPipeline(ycbcrPipelineLayout_, swapchainRenderPass_, windowFragModule_);
    if (!ycbcrBlitPipeline_.offscreen || !ycbcrBlitPipeline_.swapchain) {
        destroyYcbcrResources();
        return false;
    }

    cachedExternalFormat_ = fmtProps.externalFormat;
    VLOGI("Created YCbCr immutable pipeline (externalFormat=0x%llx, model=%d, range=%d, linear=%d)",
          static_cast<unsigned long long>(cachedExternalFormat_),
          static_cast<int>(fmtProps.suggestedYcbcrModel),
          static_cast<int>(fmtProps.suggestedYcbcrRange),
          linearChroma ? 1 : 0);
    return true;
}

void ZenithVulkanPresenter::destroyYcbcrResources() {
    if (ycbcrBlitPipeline_.offscreen) {
        vk_.DestroyPipeline(device_, ycbcrBlitPipeline_.offscreen, nullptr);
        ycbcrBlitPipeline_.offscreen = VK_NULL_HANDLE;
    }
    if (ycbcrBlitPipeline_.swapchain) {
        vk_.DestroyPipeline(device_, ycbcrBlitPipeline_.swapchain, nullptr);
        ycbcrBlitPipeline_.swapchain = VK_NULL_HANDLE;
    }
    if (ycbcrPipelineLayout_) {
        vk_.DestroyPipelineLayout(device_, ycbcrPipelineLayout_, nullptr);
        ycbcrPipelineLayout_ = VK_NULL_HANDLE;
    }
    if (ycbcrDsLayout_) {
        vk_.DestroyDescriptorSetLayout(device_, ycbcrDsLayout_, nullptr);
        ycbcrDsLayout_ = VK_NULL_HANDLE;
    }
    if (ycbcrSampler_) {
        vk_.DestroySampler(device_, ycbcrSampler_, nullptr);
        ycbcrSampler_ = VK_NULL_HANDLE;
    }
    if (ycbcrConversion_) {
        vk_.DestroySamplerYcbcrConversion(device_, ycbcrConversion_, nullptr);
        ycbcrConversion_ = VK_NULL_HANDLE;
    }
    cachedExternalFormat_ = 0;
}

const ZenithVulkanPresenter::ImportedAhb* ZenithVulkanPresenter::acquireImportedAhb(AHardwareBuffer* ahb) {
    ++frameSeq_;
    for (auto& entry : ahbCache_) {
        if (entry.ahbRef == ahb) {
            entry.lastUsedSeq = frameSeq_;
            return &entry;
        }
    }

    if (ahbCache_.size() >= kMaxCachedAhbs) {
        // Wait idle once before evicting the least-recently-used AHB slot
        vk_.DeviceWaitIdle(device_);
        size_t lruIdx = 0;
        for (size_t i = 1; i < ahbCache_.size(); ++i) {
            if (ahbCache_[i].lastUsedSeq < ahbCache_[lruIdx].lastUsedSeq) {
                lruIdx = i;
            }
        }
        destroyImportedAhb(ahbCache_[lruIdx]);
        ahbCache_.erase(ahbCache_.begin() + static_cast<ptrdiff_t>(lruIdx));
    }

    ImportedAhb imported{};
    if (!importAhb(ahb, imported)) {
        return nullptr;
    }
    imported.lastUsedSeq = frameSeq_;
    ahbCache_.push_back(imported);
    return &ahbCache_.back();
}

void ZenithVulkanPresenter::clearAhbCache() {
    for (auto& entry : ahbCache_) {
        destroyImportedAhb(entry);
    }
    ahbCache_.clear();
}

bool ZenithVulkanPresenter::importAhb(AHardwareBuffer* ahb, ImportedAhb& out) {
    destroyImportedAhb(out);

    VkAndroidHardwareBufferFormatPropertiesANDROID fmtProps{};
    fmtProps.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_FORMAT_PROPERTIES_ANDROID;
    VkAndroidHardwareBufferPropertiesANDROID ahbProps{};
    ahbProps.sType = VK_STRUCTURE_TYPE_ANDROID_HARDWARE_BUFFER_PROPERTIES_ANDROID;
    ahbProps.pNext = &fmtProps;
    if (vk_.GetAndroidHardwareBufferPropertiesANDROID(device_, ahb, &ahbProps) != VK_SUCCESS) {
        VLOGE("vkGetAndroidHardwareBufferPropertiesANDROID failed");
        return false;
    }

    AHardwareBuffer_Desc desc{};
    ahbApi_.describe(ahb, &desc);
    const bool useExternalYcbcr = (fmtProps.format == VK_FORMAT_UNDEFINED && fmtProps.externalFormat != 0);

    if (useExternalYcbcr) {
        if (!ensureYcbcrPipeline(fmtProps)) {
            return false;
        }
    }

    VkExternalFormatANDROID extFmt{};
    extFmt.sType = VK_STRUCTURE_TYPE_EXTERNAL_FORMAT_ANDROID;
    extFmt.externalFormat = useExternalYcbcr ? fmtProps.externalFormat : 0;

    VkExternalMemoryImageCreateInfo emici{};
    emici.sType = VK_STRUCTURE_TYPE_EXTERNAL_MEMORY_IMAGE_CREATE_INFO;
    emici.handleTypes = VK_EXTERNAL_MEMORY_HANDLE_TYPE_ANDROID_HARDWARE_BUFFER_BIT_ANDROID;
    if (useExternalYcbcr) {
        emici.pNext = &extFmt;
    }

    VkImageCreateInfo ici{};
    ici.sType = VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO;
    ici.pNext = &emici;
    ici.imageType = VK_IMAGE_TYPE_2D;
    ici.format = useExternalYcbcr ? VK_FORMAT_UNDEFINED : fmtProps.format;
    ici.extent = {desc.width, desc.height, 1};
    ici.mipLevels = 1;
    ici.arrayLayers = 1;
    ici.samples = VK_SAMPLE_COUNT_1_BIT;
    ici.tiling = VK_IMAGE_TILING_OPTIMAL;
    ici.usage = VK_IMAGE_USAGE_SAMPLED_BIT;
    ici.sharingMode = VK_SHARING_MODE_EXCLUSIVE;
    ici.initialLayout = VK_IMAGE_LAYOUT_UNDEFINED;

    if (vk_.CreateImage(device_, &ici, nullptr, &out.image) != VK_SUCCESS) {
        VLOGE("vkCreateImage for AHB failed (ycbcr=%d, fmt=%d, extFmt=0x%llx)",
              useExternalYcbcr ? 1 : 0, static_cast<int>(fmtProps.format),
              static_cast<unsigned long long>(fmtProps.externalFormat));
        return false;
    }

    uint32_t memIdx = findMemoryType(ahbProps.memoryTypeBits, 0);
    if (memIdx == UINT32_MAX) {
        destroyImportedAhb(out);
        return false;
    }

    VkImportAndroidHardwareBufferInfoANDROID importInfo{};
    importInfo.sType = VK_STRUCTURE_TYPE_IMPORT_ANDROID_HARDWARE_BUFFER_INFO_ANDROID;
    importInfo.buffer = ahb;

    VkMemoryDedicatedAllocateInfo dedicatedInfo{};
    dedicatedInfo.sType = VK_STRUCTURE_TYPE_MEMORY_DEDICATED_ALLOCATE_INFO;
    dedicatedInfo.pNext = &importInfo;
    dedicatedInfo.image = out.image;

    VkMemoryAllocateInfo mai{};
    mai.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
    mai.pNext = &dedicatedInfo;
    mai.allocationSize = ahbProps.allocationSize;
    mai.memoryTypeIndex = memIdx;
    if (vk_.AllocateMemory(device_, &mai, nullptr, &out.memory) != VK_SUCCESS) {
        VLOGE("vkAllocateMemory for AHB failed");
        destroyImportedAhb(out);
        return false;
    }
    vk_.BindImageMemory(device_, out.image, out.memory, 0);

    VkSamplerYcbcrConversionInfo ycbcrViewInfo{};
    ycbcrViewInfo.sType = VK_STRUCTURE_TYPE_SAMPLER_YCBCR_CONVERSION_INFO;
    ycbcrViewInfo.conversion = ycbcrConversion_;

    VkImageViewCreateInfo ivci{};
    ivci.sType = VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO;
    ivci.pNext = useExternalYcbcr ? &ycbcrViewInfo : nullptr;
    ivci.image = out.image;
    ivci.viewType = VK_IMAGE_VIEW_TYPE_2D;
    ivci.format = useExternalYcbcr ? VK_FORMAT_UNDEFINED : fmtProps.format;
    ivci.components = {VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY,
                       VK_COMPONENT_SWIZZLE_IDENTITY, VK_COMPONENT_SWIZZLE_IDENTITY};
    ivci.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    if (vk_.CreateImageView(device_, &ivci, nullptr, &out.view) != VK_SUCCESS) {
        VLOGE("vkCreateImageView for AHB failed");
        destroyImportedAhb(out);
        return false;
    }

    VkDescriptorSetLayout layout = useExternalYcbcr ? ycbcrDsLayout_ : stdDsLayout_;
    VkDescriptorSetAllocateInfo dsai{};
    dsai.sType = VK_STRUCTURE_TYPE_DESCRIPTOR_SET_ALLOCATE_INFO;
    dsai.descriptorPool = descriptorPool_;
    dsai.descriptorSetCount = 1;
    dsai.pSetLayouts = &layout;
    if (vk_.AllocateDescriptorSets(device_, &dsai, &out.descriptorSet) != VK_SUCCESS) {
        VLOGE("vkAllocateDescriptorSets for AHB failed");
        destroyImportedAhb(out);
        return false;
    }

    VkDescriptorImageInfo dii{};
    dii.sampler = useExternalYcbcr ? VK_NULL_HANDLE : linearSampler_;
    dii.imageView = out.view;
    dii.imageLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;

    VkWriteDescriptorSet w{};
    w.sType = VK_STRUCTURE_TYPE_WRITE_DESCRIPTOR_SET;
    w.dstSet = out.descriptorSet;
    w.dstBinding = 0;
    w.descriptorCount = 1;
    w.descriptorType = VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER;
    w.pImageInfo = &dii;
    vk_.UpdateDescriptorSets(device_, 1, &w, 0, nullptr);

    ahbApi_.acquire(ahb);
    out.ahbRef = ahb;
    out.isYcbcr = useExternalYcbcr;
    out.width = desc.width;
    out.height = desc.height;
    return true;
}

void ZenithVulkanPresenter::destroyImportedAhb(ImportedAhb& imp) {
    if (imp.descriptorSet) {
        vk_.FreeDescriptorSets(device_, descriptorPool_, 1, &imp.descriptorSet);
        imp.descriptorSet = VK_NULL_HANDLE;
    }
    if (imp.view) {
        vk_.DestroyImageView(device_, imp.view, nullptr);
        imp.view = VK_NULL_HANDLE;
    }
    if (imp.image) {
        vk_.DestroyImage(device_, imp.image, nullptr);
        imp.image = VK_NULL_HANDLE;
    }
    if (imp.memory) {
        vk_.FreeMemory(device_, imp.memory, nullptr);
        imp.memory = VK_NULL_HANDLE;
    }
    if (imp.ahbRef) {
        ahbApi_.release(imp.ahbRef);
        imp.ahbRef = nullptr;
    }
    imp.isYcbcr = false;
    imp.width = 0;
    imp.height = 0;
}

void ZenithVulkanPresenter::onSurfaceResized(int32_t surfaceW, int32_t surfaceH) {
    std::lock_guard<std::mutex> lock(mutex_);
    surfaceW_ = surfaceW;
    surfaceH_ = surfaceH;
    pendingRecreate_ = true;
}

void ZenithVulkanPresenter::setConfig(const PostProcessConfig& cfg) {
    {
        std::lock_guard<std::mutex> lock(mutex_);
        config_ = cfg;
    }

    // Prioritize any newly requested uncompiled slot to 1x full speed on warmupThread_
    int32_t needed = -1;
    int32_t upSlot = slotForUpscalerMode(cfg.upscalerMode);
    if (upSlot >= 0 && !slotReady_[upSlot].load(std::memory_order_acquire) &&
        !slotFailed_[upSlot].load(std::memory_order_acquire)) {
        needed = upSlot;
    } else if (cfg.debanding && !slotReady_[SLOT_DEBAND].load(std::memory_order_acquire) &&
               !slotFailed_[SLOT_DEBAND].load(std::memory_order_acquire)) {
        needed = SLOT_DEBAND;
    } else if (cfg.fakeHdr && !slotReady_[SLOT_HDR].load(std::memory_order_acquire) &&
               !slotFailed_[SLOT_HDR].load(std::memory_order_acquire)) {
        needed = SLOT_HDR;
    } else if (cfg.isColorGradeActive() && !slotReady_[SLOT_COLOR].load(std::memory_order_acquire) &&
               !slotFailed_[SLOT_COLOR].load(std::memory_order_acquire)) {
        needed = SLOT_COLOR;
    }
    if (needed >= 0) {
        {
            std::lock_guard<std::mutex> lk(warmupMutex_);
            urgentSlot_ = needed;
        }
        warmupCv_.notify_all();
    }
}

void ZenithVulkanPresenter::setWarmupTier(int32_t tier) {
    int32_t clamped = std::clamp(tier, static_cast<int32_t>(WARMUP_TIER_IDLE),
                                 static_cast<int32_t>(WARMUP_TIER_URGENT));
    {
        std::lock_guard<std::mutex> lk(warmupMutex_);
        warmupTier_ = clamped;
    }
    warmupCv_.notify_all();
}

void ZenithVulkanPresenter::computeFitRect(uint32_t srcW, uint32_t srcH, uint32_t dstW, uint32_t dstH,
                                           bool stretch, int32_t& outX, int32_t& outY,
                                           int32_t& outW, int32_t& outH) const {
    if (stretch || srcW == 0 || srcH == 0) {
        outX = 0;
        outY = 0;
        outW = static_cast<int32_t>(dstW);
        outH = static_cast<int32_t>(dstH);
        return;
    }
    const float sx = static_cast<float>(dstW) / static_cast<float>(srcW);
    const float sy = static_cast<float>(dstH) / static_cast<float>(srcH);
    const float scale = std::min(sx, sy);
    outW = std::max(1, static_cast<int32_t>(std::lround(srcW * scale)));
    outH = std::max(1, static_cast<int32_t>(std::lround(srcH * scale)));
    outX = (static_cast<int32_t>(dstW) - outW) / 2;
    outY = (static_cast<int32_t>(dstH) - outH) / 2;
}

void ZenithVulkanPresenter::recordQuadPass(VkCommandBuffer cmd, VkRenderPass rp, VkFramebuffer fb,
                                           uint32_t fbW, uint32_t fbH, VkPipeline pipeline,
                                           VkPipelineLayout layout, VkDescriptorSet ds0, VkDescriptorSet ds1,
                                           const void* pushData, uint32_t pushSize, bool clearBlack) {
    VkClearValue clearVal{};
    clearVal.color = {{0.0f, 0.0f, 0.0f, 1.0f}};

    VkRenderPassBeginInfo rpbi{};
    rpbi.sType = VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO;
    rpbi.renderPass = rp;
    rpbi.framebuffer = fb;
    rpbi.renderArea = {{0, 0}, {fbW, fbH}};
    rpbi.clearValueCount = clearBlack ? 1u : 0u;
    rpbi.pClearValues = clearBlack ? &clearVal : nullptr;

    vk_.CmdBeginRenderPass(cmd, &rpbi, VK_SUBPASS_CONTENTS_INLINE);

    VkViewport vp{0.0f, 0.0f, static_cast<float>(fbW), static_cast<float>(fbH), 0.0f, 1.0f};
    VkRect2D scissor{{0, 0}, {fbW, fbH}};
    vk_.CmdSetViewport(cmd, 0, 1, &vp);
    vk_.CmdSetScissor(cmd, 0, 1, &scissor);

    vk_.CmdBindPipeline(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, pipeline);
    if (ds1 != VK_NULL_HANDLE) {
        VkDescriptorSet sets[2] = {ds0, ds1};
        vk_.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0, 2, sets, 0, nullptr);
    } else {
        vk_.CmdBindDescriptorSets(cmd, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0, 1, &ds0, 0, nullptr);
    }
    vk_.CmdPushConstants(cmd, layout, VK_SHADER_STAGE_VERTEX_BIT | VK_SHADER_STAGE_FRAGMENT_BIT,
                         0, pushSize, pushData);
    vk_.CmdDraw(cmd, 4, 1, 0, 0);
    vk_.CmdEndRenderPass(cmd);
}

bool ZenithVulkanPresenter::renderFrame(AHardwareBuffer* ahb, int32_t srcW, int32_t srcH) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (!initialized_ || !ahb) {
        return false;
    }

    if (pendingRecreate_) {
        vk_.DeviceWaitIdle(device_);
        destroySwapchain();
        if (!createSwapchain()) {
            return false;
        }
        pendingRecreate_ = false;
    }

    FrameSlot& slot = frames_[currentFrame_];
    vk_.WaitForFences(device_, 1, &slot.inFlight, VK_TRUE, 2'000'000'000ULL);

    // Read completed hardware GPU shader pass duration from this frame slot's previous submit
    if (timestampPool_ != VK_NULL_HANDLE && slot.hasPendingTimestamp) {
        slot.hasPendingTimestamp = false;
        uint64_t ts[2] = {0, 0};
        if (vk_.GetQueryPoolResults(device_, timestampPool_, currentFrame_ * 2, 2,
                                    sizeof(ts), ts, sizeof(uint64_t),
                                    VK_QUERY_RESULT_64_BIT) == VK_SUCCESS && ts[1] >= ts[0]) {
            float gpuMs = static_cast<float>(static_cast<double>(ts[1] - ts[0]) *
                                             static_cast<double>(timestampPeriodNs_) / 1.0e6);
            lastFrameGpuMs_.store(gpuMs, std::memory_order_relaxed);
        }
    }

    uint32_t imageIndex = 0;
    VkResult acqRes = vk_.AcquireNextImageKHR(
            device_, swapchain_, 1'000'000'000ULL, slot.imageAvailable, VK_NULL_HANDLE, &imageIndex);
    if (acqRes == VK_ERROR_OUT_OF_DATE_KHR) {
        pendingRecreate_ = true;
        return true;
    }
    if (acqRes != VK_SUCCESS && acqRes != VK_SUBOPTIMAL_KHR) {
        VLOGW("vkAcquireNextImageKHR returned %d", static_cast<int>(acqRes));
        return false;
    }

    auto tPostAcquire = std::chrono::steady_clock::now();

    // Zero-overhead cached AHB import (ImageReader recycles a fixed pool of 5 AHBs)
    const ImportedAhb* imported = acquireImportedAhb(ahb);
    if (!imported) {
        return false;
    }

    const uint32_t inW = srcW > 0 ? static_cast<uint32_t>(srcW) : imported->width;
    const uint32_t inH = srcH > 0 ? static_cast<uint32_t>(srcH) : imported->height;
    const uint32_t scW = swapchainExtent_.width;
    const uint32_t scH = swapchainExtent_.height;
    if (inW == 0 || inH == 0 || scW == 0 || scH == 0) {
        return false;
    }

    int32_t outX = 0, outY = 0, outW = 0, outH = 0;
    computeFitRect(inW, inH, scW, scH, config_.stretchVideo, outX, outY, outW, outH);
    const float fitNdc[4] = {
            static_cast<float>(outX) / static_cast<float>(scW) * 2.0f - 1.0f,
            static_cast<float>(outY) / static_cast<float>(scH) * 2.0f - 1.0f,
            static_cast<float>(outX + outW) / static_cast<float>(scW) * 2.0f - 1.0f,
            static_cast<float>(outY + outH) / static_cast<float>(scH) * 2.0f - 1.0f
    };
    const float fullNdc[4] = {-1.0f, -1.0f, 1.0f, 1.0f};

    const bool colorActive = config_.isColorGradeActive() && slotReady_[SLOT_COLOR].load(std::memory_order_acquire);
    const bool fakeHdrActive = config_.fakeHdr && slotReady_[SLOT_HDR].load(std::memory_order_acquire);
    const bool debandActive = config_.debanding && slotReady_[SLOT_DEBAND].load(std::memory_order_acquire);

    int32_t upMode = config_.upscalerMode;
    if (isUpscalerReady(upMode)) {
        lastReadyUpMode_ = upMode;
    } else {
        // Selected upscaler is compiling at 1x on warmupThread_; keep rendering smoothly until ready
        upMode = isUpscalerReady(lastReadyUpMode_) ? lastReadyUpMode_ : UP_NONE;
    }

    // Build ordered list of post-upscale effects at swapchain resolution
    enum PostFx { FX_COLOR, FX_HDR, FX_DEBAND };
    std::vector<PostFx> postFx;
    if (colorActive) postFx.push_back(FX_COLOR);
    if (fakeHdrActive) postFx.push_back(FX_HDR);
    if (debandActive) postFx.push_back(FX_DEBAND);

    const bool anyProcessing = (upMode != UP_NONE) || !postFx.empty();
    const bool hasPostFx = !postFx.empty();

    // Pre-allocate all required offscreen targets BEFORE resetting the inFlight fence / recording
    if (anyProcessing) {
        if (!ensureTarget(srcTarget_, inW, inH)) {
            return false;
        }
        if (hasPostFx && !ensureTarget(fxA_, scW, scH)) {
            return false;
        }
        if (postFx.size() >= 2 && !ensureTarget(fxB_, scW, scH)) {
            return false;
        }
        if (upMode == UP_FSR1) {
            if (!ensureTarget(midTarget_, static_cast<uint32_t>(outW), static_cast<uint32_t>(outH))) {
                return false;
            }
        } else if (upMode == UP_NIS) {
            if (!ensureTarget(nisLumaTarget_, inW, inH)) {
                return false;
            }
        } else if (upMode == UP_CAS && (static_cast<uint32_t>(outW) != inW || static_cast<uint32_t>(outH) != inH)) {
            if (!ensureTarget(midTarget_, static_cast<uint32_t>(outW), static_cast<uint32_t>(outH))) {
                return false;
            }
        }
    }

    vk_.ResetFences(device_, 1, &slot.inFlight);
    vk_.ResetCommandBuffer(slot.cmd, 0);

    VkCommandBufferBeginInfo cbbi{};
    cbbi.sType = VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;
    cbbi.flags = VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    vk_.BeginCommandBuffer(slot.cmd, &cbbi);

    if (timestampPool_ != VK_NULL_HANDLE) {
        vk_.CmdResetQueryPool(slot.cmd, timestampPool_, currentFrame_ * 2, 2);
        vk_.CmdWriteTimestamp(slot.cmd, VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, timestampPool_, currentFrame_ * 2);
    }

    // Transition imported AHB image to SHADER_READ_ONLY_OPTIMAL
    VkImageMemoryBarrier ahbBarrier{};
    ahbBarrier.sType = VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    ahbBarrier.srcAccessMask = 0;
    ahbBarrier.dstAccessMask = VK_ACCESS_SHADER_READ_BIT;
    ahbBarrier.oldLayout = VK_IMAGE_LAYOUT_UNDEFINED;
    ahbBarrier.newLayout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
    ahbBarrier.srcQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    ahbBarrier.dstQueueFamilyIndex = VK_QUEUE_FAMILY_IGNORED;
    ahbBarrier.image = imported->image;
    ahbBarrier.subresourceRange = {VK_IMAGE_ASPECT_COLOR_BIT, 0, 1, 0, 1};
    vk_.CmdPipelineBarrier(slot.cmd,
                           VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                           VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT,
                           0, 0, nullptr, 0, nullptr, 1, &ahbBarrier);

    VkFramebuffer scFb = swapchainFramebuffers_[imageIndex];

    if (!anyProcessing) {
        // Fast single-pass direct blit (e.g. user toggled Upscaler/Effects OFF mid-stream from Attect)
        BlitPC pc{{fitNdc[0], fitNdc[1], fitNdc[2], fitNdc[3]}, 0};
        VkPipeline pipe = imported->isYcbcr ? ycbcrBlitPipeline_.swapchain : blitPipeline_.swapchain;
        VkPipelineLayout layout = imported->isYcbcr ? ycbcrPipelineLayout_ : stdPipelineLayout_;
        recordQuadPass(slot.cmd, swapchainRenderPass_, scFb, scW, scH,
                       pipe, layout, imported->descriptorSet, VK_NULL_HANDLE,
                       &pc, sizeof(pc), true);
    } else {
        // Pass 0: Zero-copy hardware YUV -> R8G8B8A8_UNORM srcTarget at exact video resolution
        {
            BlitPC pc{{-1.0f, -1.0f, 1.0f, 1.0f}, 0};
            VkPipeline pipe = imported->isYcbcr ? ycbcrBlitPipeline_.offscreen : blitPipeline_.offscreen;
            VkPipelineLayout layout = imported->isYcbcr ? ycbcrPipelineLayout_ : stdPipelineLayout_;
            recordQuadPass(slot.cmd, offscreenRenderPass_, srcTarget_.framebuffer, inW, inH,
                           pipe, layout, imported->descriptorSet, VK_NULL_HANDLE,
                           &pc, sizeof(pc), true);
        }

        VkRenderPass upRp = hasPostFx ? offscreenRenderPass_ : swapchainRenderPass_;
        VkFramebuffer upFb = hasPostFx ? fxA_.framebuffer : scFb;

        // Pass 1: Spatial Upscaler (or Blit/CAS into swapchain / fxA)
        const float sharp01 = std::clamp(config_.sharpness01, 0.0f, 1.0f);

        if (upMode == UP_SGSR || upMode == UP_SGSR_HQ) {
            SgsrPC pc{};
            std::memcpy(pc.ndc, fitNdc, sizeof(fitNdc));
            pc.viewportInfo[0] = 1.0f / static_cast<float>(inW);
            pc.viewportInfo[1] = 1.0f / static_cast<float>(inH);
            pc.viewportInfo[2] = static_cast<float>(inW);
            pc.viewportInfo[3] = static_cast<float>(inH);
            pc.edgeSharpness = 0.5f + sharp01 * 4.0f;
            const auto& pair = (upMode == UP_SGSR_HQ) ? sgsrHqPipeline_ : sgsrPipeline_;
            recordQuadPass(slot.cmd, upRp, upFb, scW, scH,
                           hasPostFx ? pair.offscreen : pair.swapchain,
                           stdPipelineLayout_, srcTarget_.descriptorSet, VK_NULL_HANDLE,
                           &pc, sizeof(pc), true);
        } else if (upMode == UP_FSR1) {
            FsrEasuPC easu{};
            std::memcpy(easu.ndc, fullNdc, sizeof(fullNdc));
            computeFsrEasuCon(easu.con0, easu.con1, easu.con2, easu.con3,
                              static_cast<float>(inW), static_cast<float>(inH),
                              static_cast<float>(outW), static_cast<float>(outH));
            easu.outW = static_cast<float>(outW);
            easu.outH = static_cast<float>(outH);
            recordQuadPass(slot.cmd, offscreenRenderPass_, midTarget_.framebuffer,
                           static_cast<uint32_t>(outW), static_cast<uint32_t>(outH),
                           fsrEasuOffscreenPipeline_, stdPipelineLayout_,
                           srcTarget_.descriptorSet, VK_NULL_HANDLE,
                           &easu, sizeof(easu), true);

            FsrRcasPC rcas{};
            std::memcpy(rcas.ndc, fitNdc, sizeof(fitNdc));
            computeFsrRcasCon(rcas.con, sharp01);
            rcas.outW = static_cast<float>(outW);
            rcas.outH = static_cast<float>(outH);
            recordQuadPass(slot.cmd, upRp, upFb, scW, scH,
                           hasPostFx ? fsrRcasPipeline_.offscreen : fsrRcasPipeline_.swapchain,
                           stdPipelineLayout_, midTarget_.descriptorSet, VK_NULL_HANDLE,
                           &rcas, sizeof(rcas), true);
        } else if (upMode == UP_NIS) {
            NisLumaPC lumaPc{{fullNdc[0], fullNdc[1], fullNdc[2], fullNdc[3]}};
            recordQuadPass(slot.cmd, offscreenRenderPass_, nisLumaTarget_.framebuffer, inW, inH,
                           nisLumaOffscreenPipeline_, stdPipelineLayout_,
                           srcTarget_.descriptorSet, VK_NULL_HANDLE,
                           &lumaPc, sizeof(lumaPc), true);

            Nis3PC nisPc{};
            std::memcpy(nisPc.ndc, fitNdc, sizeof(fitNdc));
            nisPc.viewportInfo[0] = 1.0f / static_cast<float>(inW);
            nisPc.viewportInfo[1] = 1.0f / static_cast<float>(inH);
            nisPc.viewportInfo[2] = static_cast<float>(inW);
            nisPc.viewportInfo[3] = static_cast<float>(inH);
            nisPc.sharpness = sharp01;
            recordQuadPass(slot.cmd, upRp, upFb, scW, scH,
                           hasPostFx ? nis3Pipeline_.offscreen : nis3Pipeline_.swapchain,
                           nisPipelineLayout_, nisLumaTarget_.descriptorSet, nisCoefDs_,
                           &nisPc, sizeof(nisPc), true);
        } else if (upMode == UP_CAS) {
            // FidelityFX CAS runs 1:1 on input resolution (or scaled intermediate)
            VkDescriptorSet casInputDs = srcTarget_.descriptorSet;
            uint32_t casW = inW;
            uint32_t casH = inH;
            if (static_cast<uint32_t>(outW) != inW || static_cast<uint32_t>(outH) != inH) {
                BlitPC bpc{{fullNdc[0], fullNdc[1], fullNdc[2], fullNdc[3]}, 0};
                recordQuadPass(slot.cmd, offscreenRenderPass_, midTarget_.framebuffer,
                               static_cast<uint32_t>(outW), static_cast<uint32_t>(outH),
                               blitPipeline_.offscreen, stdPipelineLayout_,
                               srcTarget_.descriptorSet, VK_NULL_HANDLE,
                               &bpc, sizeof(bpc), true);
                casInputDs = midTarget_.descriptorSet;
                casW = static_cast<uint32_t>(outW);
                casH = static_cast<uint32_t>(outH);
            }
            CasPC casPc{};
            std::memcpy(casPc.ndc, fitNdc, sizeof(fitNdc));
            casPc.resolution[0] = static_cast<float>(casW);
            casPc.resolution[1] = static_cast<float>(casH);
            casPc.sharpness = sharp01;
            recordQuadPass(slot.cmd, upRp, upFb, scW, scH,
                           hasPostFx ? casPipeline_.offscreen : casPipeline_.swapchain,
                           stdPipelineLayout_, casInputDs, VK_NULL_HANDLE,
                           &casPc, sizeof(casPc), true);
        } else {
            // UP_NONE with post-effects active: blit into fxA at fit rect
            BlitPC bpc{{fitNdc[0], fitNdc[1], fitNdc[2], fitNdc[3]}, 0};
            recordQuadPass(slot.cmd, upRp, upFb, scW, scH,
                           hasPostFx ? blitPipeline_.offscreen : blitPipeline_.swapchain,
                           stdPipelineLayout_, srcTarget_.descriptorSet, VK_NULL_HANDLE,
                           &bpc, sizeof(bpc), true);
        }

        // Pass 2..N: Post-effects chain (Color -> Fake-HDR -> Debanding), final pass writes swapchain
        RenderTarget* curIn = &fxA_;
        RenderTarget* curOut = &fxB_;
        for (size_t i = 0; i < postFx.size(); ++i) {
            const bool isLast = (i + 1 == postFx.size());
            VkRenderPass rp = isLast ? swapchainRenderPass_ : offscreenRenderPass_;
            VkFramebuffer fb = isLast ? scFb : curOut->framebuffer;

            switch (postFx[i]) {
                case FX_COLOR: {
                    ColorPC cpc{};
                    std::memcpy(cpc.ndc, fullNdc, sizeof(fullNdc));
                    cpc.brightness = std::clamp(config_.brightness, -1.0f, 1.0f);
                    cpc.contrast = std::clamp(config_.contrast, -0.5f, 1.0f);
                    cpc.gamma = std::clamp(config_.gamma, 0.1f, 5.0f);
                    cpc.saturation = std::clamp(config_.saturation, 0.0f, 2.0f);
                    recordQuadPass(slot.cmd, rp, fb, scW, scH,
                                   isLast ? colorPipeline_.swapchain : colorPipeline_.offscreen,
                                   stdPipelineLayout_, curIn->descriptorSet, VK_NULL_HANDLE,
                                   &cpc, sizeof(cpc), true);
                    break;
                }
                case FX_HDR: {
                    HdrPC hpc{};
                    std::memcpy(hpc.ndc, fullNdc, sizeof(fullNdc));
                    hpc.resolution[0] = static_cast<float>(scW);
                    hpc.resolution[1] = static_cast<float>(scH);
                    recordQuadPass(slot.cmd, rp, fb, scW, scH,
                                   isLast ? hdrPipeline_.swapchain : hdrPipeline_.offscreen,
                                   stdPipelineLayout_, curIn->descriptorSet, VK_NULL_HANDLE,
                                   &hpc, sizeof(hpc), true);
                    break;
                }
                case FX_DEBAND: {
                    DebandPC dpc{};
                    std::memcpy(dpc.ndc, fullNdc, sizeof(fullNdc));
                    dpc.resolution[0] = static_cast<float>(scW);
                    dpc.resolution[1] = static_cast<float>(scH);
                    dpc.strength = 1.0f;
                    recordQuadPass(slot.cmd, rp, fb, scW, scH,
                                   isLast ? debandPipeline_.swapchain : debandPipeline_.offscreen,
                                   stdPipelineLayout_, curIn->descriptorSet, VK_NULL_HANDLE,
                                   &dpc, sizeof(dpc), true);
                    break;
                }
            }
            std::swap(curIn, curOut);
        }
    }

    if (timestampPool_ != VK_NULL_HANDLE) {
        vk_.CmdWriteTimestamp(slot.cmd, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, timestampPool_, currentFrame_ * 2 + 1);
    }

    vk_.EndCommandBuffer(slot.cmd);

    VkPipelineStageFlags waitStage = VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT;
    VkSubmitInfo si{};
    si.sType = VK_STRUCTURE_TYPE_SUBMIT_INFO;
    si.waitSemaphoreCount = 1;
    si.pWaitSemaphores = &slot.imageAvailable;
    si.pWaitDstStageMask = &waitStage;
    si.commandBufferCount = 1;
    si.pCommandBuffers = &slot.cmd;
    si.signalSemaphoreCount = 1;
    si.pSignalSemaphores = &slot.renderFinished;

    if (vk_.QueueSubmit(queue_, 1, &si, slot.inFlight) != VK_SUCCESS) {
        VLOGE("vkQueueSubmit failed");
        return false;
    }
    if (timestampPool_ != VK_NULL_HANDLE) {
        slot.hasPendingTimestamp = true;
    }

    VkPresentInfoKHR pi{};
    pi.sType = VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    pi.waitSemaphoreCount = 1;
    pi.pWaitSemaphores = &slot.renderFinished;
    pi.swapchainCount = 1;
    pi.pSwapchains = &swapchain_;
    pi.pImageIndices = &imageIndex;
    VkResult presRes = vk_.QueuePresentKHR(queue_, &pi);
    if (presRes == VK_ERROR_OUT_OF_DATE_KHR || presRes == VK_SUBOPTIMAL_KHR) {
        pendingRecreate_ = true;
    }

    currentFrame_ = (currentFrame_ + 1u) % kMaxFramesInFlight;

    if (timestampPool_ == VK_NULL_HANDLE) {
        auto tEnd = std::chrono::steady_clock::now();
        float ms = std::chrono::duration<float, std::milli>(tEnd - tPostAcquire).count();
        lastFrameGpuMs_.store(ms, std::memory_order_relaxed);
    }
    return true;
}

float ZenithVulkanPresenter::getLastFrameGpuMs() const {
    return lastFrameGpuMs_.load(std::memory_order_relaxed);
}

std::string ZenithVulkanPresenter::getDeviceName() const {
    return gpuName_;
}

void ZenithVulkanPresenter::cleanup() {
    stopWarmupThread();

    std::lock_guard<std::mutex> lock(mutex_);
    if (device_) {
        vk_.DeviceWaitIdle(device_);
        savePipelineCacheToDisk();
        clearAhbCache();
        for (uint32_t i = 0; i < kMaxFramesInFlight; ++i) {
            if (frames_[i].inFlight) vk_.DestroyFence(device_, frames_[i].inFlight, nullptr);
            if (frames_[i].imageAvailable) vk_.DestroySemaphore(device_, frames_[i].imageAvailable, nullptr);
            if (frames_[i].renderFinished) vk_.DestroySemaphore(device_, frames_[i].renderFinished, nullptr);
            frames_[i] = {};
        }
        if (timestampPool_ && vk_.DestroyQueryPool) {
            vk_.DestroyQueryPool(device_, timestampPool_, nullptr);
            timestampPool_ = VK_NULL_HANDLE;
        }
        if (commandPool_) {
            vk_.DestroyCommandPool(device_, commandPool_, nullptr);
            commandPool_ = VK_NULL_HANDLE;
        }

        destroyTarget(srcTarget_);
        destroyTarget(nisLumaTarget_);
        destroyTarget(midTarget_);
        destroyTarget(fxA_);
        destroyTarget(fxB_);

        destroyYcbcrResources();
        destroyPipelines();

        if (pipelineCache_ && vk_.DestroyPipelineCache) {
            vk_.DestroyPipelineCache(device_, pipelineCache_, nullptr);
            pipelineCache_ = VK_NULL_HANDLE;
        }
        if (nisCoefDs_) {
            vk_.FreeDescriptorSets(device_, descriptorPool_, 1, &nisCoefDs_);
            nisCoefDs_ = VK_NULL_HANDLE;
        }
        if (nisCoefBuffer_) {
            vk_.DestroyBuffer(device_, nisCoefBuffer_, nullptr);
            nisCoefBuffer_ = VK_NULL_HANDLE;
        }
        if (nisCoefMemory_) {
            vk_.FreeMemory(device_, nisCoefMemory_, nullptr);
            nisCoefMemory_ = VK_NULL_HANDLE;
        }
        if (nisPipelineLayout_) {
            vk_.DestroyPipelineLayout(device_, nisPipelineLayout_, nullptr);
            nisPipelineLayout_ = VK_NULL_HANDLE;
        }
        if (stdPipelineLayout_) {
            vk_.DestroyPipelineLayout(device_, stdPipelineLayout_, nullptr);
            stdPipelineLayout_ = VK_NULL_HANDLE;
        }
        if (descriptorPool_) {
            vk_.DestroyDescriptorPool(device_, descriptorPool_, nullptr);
            descriptorPool_ = VK_NULL_HANDLE;
        }
        if (nisUboDsLayout_) {
            vk_.DestroyDescriptorSetLayout(device_, nisUboDsLayout_, nullptr);
            nisUboDsLayout_ = VK_NULL_HANDLE;
        }
        if (stdDsLayout_) {
            vk_.DestroyDescriptorSetLayout(device_, stdDsLayout_, nullptr);
            stdDsLayout_ = VK_NULL_HANDLE;
        }
        if (linearSampler_) {
            vk_.DestroySampler(device_, linearSampler_, nullptr);
            linearSampler_ = VK_NULL_HANDLE;
        }

        destroySwapchain();

        if (swapchainRenderPass_) {
            vk_.DestroyRenderPass(device_, swapchainRenderPass_, nullptr);
            swapchainRenderPass_ = VK_NULL_HANDLE;
        }
        if (offscreenRenderPass_) {
            vk_.DestroyRenderPass(device_, offscreenRenderPass_, nullptr);
            offscreenRenderPass_ = VK_NULL_HANDLE;
        }
        vk_.DestroyDevice(device_, nullptr);
        device_ = VK_NULL_HANDLE;
    }

    if (instance_) {
        if (surface_) {
            vk_.DestroySurfaceKHR(instance_, surface_, nullptr);
            surface_ = VK_NULL_HANDLE;
        }
        vk_.DestroyInstance(instance_, nullptr);
        instance_ = VK_NULL_HANDLE;
    }

    if (window_) {
        ANativeWindow_release(window_);
        window_ = nullptr;
    }

    vk_.unload();
    ahbApi_.unload();
    initialized_ = false;
}

} // namespace zenith
