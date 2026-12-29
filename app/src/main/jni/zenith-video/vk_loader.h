#ifndef ZENITH_VK_LOADER_H
#define ZENITH_VK_LOADER_H

#define VK_USE_PLATFORM_ANDROID_KHR
#define VK_NO_PROTOTYPES
#include <vulkan/vulkan.h>

#include <android/hardware_buffer.h>
#include <android/native_window.h>
#include <dlfcn.h>
#include <jni.h>

namespace zenith {

// Dynamically resolved API 26+ AHardwareBuffer entry points so libzenith_video.so
// links cleanly against APP_PLATFORM := android-21 while running natively on API 29+.
struct AhbApi {
    using PFN_fromHardwareBuffer = AHardwareBuffer* (*)(JNIEnv*, jobject);
    using PFN_describe = void (*)(const AHardwareBuffer*, AHardwareBuffer_Desc*);
    using PFN_acquire = void (*)(AHardwareBuffer*);
    using PFN_release = void (*)(AHardwareBuffer*);

    void* libHandle = nullptr;
    PFN_fromHardwareBuffer fromHardwareBuffer = nullptr;
    PFN_describe describe = nullptr;
    PFN_acquire acquire = nullptr;
    PFN_release release = nullptr;

    bool load() {
        if (fromHardwareBuffer && describe && acquire && release) {
            return true;
        }
        libHandle = dlopen("libandroid.so", RTLD_NOW | RTLD_LOCAL);
        if (!libHandle) {
            return false;
        }
        fromHardwareBuffer = reinterpret_cast<PFN_fromHardwareBuffer>(
                dlsym(libHandle, "AHardwareBuffer_fromHardwareBuffer"));
        describe = reinterpret_cast<PFN_describe>(
                dlsym(libHandle, "AHardwareBuffer_describe"));
        acquire = reinterpret_cast<PFN_acquire>(
                dlsym(libHandle, "AHardwareBuffer_acquire"));
        release = reinterpret_cast<PFN_release>(
                dlsym(libHandle, "AHardwareBuffer_release"));
        return fromHardwareBuffer && describe && acquire && release;
    }

    void unload() {
        if (libHandle) {
            dlclose(libHandle);
            libHandle = nullptr;
        }
        fromHardwareBuffer = nullptr;
        describe = nullptr;
        acquire = nullptr;
        release = nullptr;
    }
};

struct VkApi {
    void* libHandle = nullptr;

    PFN_vkGetInstanceProcAddr GetInstanceProcAddr = nullptr;
    PFN_vkEnumerateInstanceVersion EnumerateInstanceVersion = nullptr;
    PFN_vkCreateInstance CreateInstance = nullptr;
    PFN_vkDestroyInstance DestroyInstance = nullptr;
    PFN_vkEnumeratePhysicalDevices EnumeratePhysicalDevices = nullptr;
    PFN_vkGetPhysicalDeviceProperties GetPhysicalDeviceProperties = nullptr;
    PFN_vkGetPhysicalDeviceMemoryProperties GetPhysicalDeviceMemoryProperties = nullptr;
    PFN_vkGetPhysicalDeviceQueueFamilyProperties GetPhysicalDeviceQueueFamilyProperties = nullptr;
    PFN_vkGetPhysicalDeviceFeatures2 GetPhysicalDeviceFeatures2 = nullptr;
    PFN_vkEnumerateDeviceExtensionProperties EnumerateDeviceExtensionProperties = nullptr;
    PFN_vkCreateDevice CreateDevice = nullptr;
    PFN_vkCreateAndroidSurfaceKHR CreateAndroidSurfaceKHR = nullptr;
    PFN_vkDestroySurfaceKHR DestroySurfaceKHR = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceSupportKHR GetPhysicalDeviceSurfaceSupportKHR = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceCapabilitiesKHR GetPhysicalDeviceSurfaceCapabilitiesKHR = nullptr;
    PFN_vkGetPhysicalDeviceSurfaceFormatsKHR GetPhysicalDeviceSurfaceFormatsKHR = nullptr;
    PFN_vkGetPhysicalDeviceSurfacePresentModesKHR GetPhysicalDeviceSurfacePresentModesKHR = nullptr;

    PFN_vkGetDeviceProcAddr GetDeviceProcAddr = nullptr;
    PFN_vkDestroyDevice DestroyDevice = nullptr;
    PFN_vkGetDeviceQueue GetDeviceQueue = nullptr;
    PFN_vkDeviceWaitIdle DeviceWaitIdle = nullptr;
    PFN_vkCreateSwapchainKHR CreateSwapchainKHR = nullptr;
    PFN_vkDestroySwapchainKHR DestroySwapchainKHR = nullptr;
    PFN_vkGetSwapchainImagesKHR GetSwapchainImagesKHR = nullptr;
    PFN_vkAcquireNextImageKHR AcquireNextImageKHR = nullptr;
    PFN_vkQueuePresentKHR QueuePresentKHR = nullptr;
    PFN_vkQueueSubmit QueueSubmit = nullptr;
    PFN_vkCreateRenderPass CreateRenderPass = nullptr;
    PFN_vkDestroyRenderPass DestroyRenderPass = nullptr;
    PFN_vkCreateFramebuffer CreateFramebuffer = nullptr;
    PFN_vkDestroyFramebuffer DestroyFramebuffer = nullptr;
    PFN_vkCreateImage CreateImage = nullptr;
    PFN_vkDestroyImage DestroyImage = nullptr;
    PFN_vkCreateImageView CreateImageView = nullptr;
    PFN_vkDestroyImageView DestroyImageView = nullptr;
    PFN_vkCreateBuffer CreateBuffer = nullptr;
    PFN_vkDestroyBuffer DestroyBuffer = nullptr;
    PFN_vkAllocateMemory AllocateMemory = nullptr;
    PFN_vkFreeMemory FreeMemory = nullptr;
    PFN_vkMapMemory MapMemory = nullptr;
    PFN_vkUnmapMemory UnmapMemory = nullptr;
    PFN_vkBindImageMemory BindImageMemory = nullptr;
    PFN_vkBindBufferMemory BindBufferMemory = nullptr;
    PFN_vkGetImageMemoryRequirements GetImageMemoryRequirements = nullptr;
    PFN_vkGetBufferMemoryRequirements GetBufferMemoryRequirements = nullptr;
    PFN_vkCreateSampler CreateSampler = nullptr;
    PFN_vkDestroySampler DestroySampler = nullptr;
    PFN_vkCreateSamplerYcbcrConversion CreateSamplerYcbcrConversion = nullptr;
    PFN_vkDestroySamplerYcbcrConversion DestroySamplerYcbcrConversion = nullptr;
    PFN_vkCreateDescriptorSetLayout CreateDescriptorSetLayout = nullptr;
    PFN_vkDestroyDescriptorSetLayout DestroyDescriptorSetLayout = nullptr;
    PFN_vkCreateDescriptorPool CreateDescriptorPool = nullptr;
    PFN_vkDestroyDescriptorPool DestroyDescriptorPool = nullptr;
    PFN_vkAllocateDescriptorSets AllocateDescriptorSets = nullptr;
    PFN_vkFreeDescriptorSets FreeDescriptorSets = nullptr;
    PFN_vkUpdateDescriptorSets UpdateDescriptorSets = nullptr;
    PFN_vkCreatePipelineLayout CreatePipelineLayout = nullptr;
    PFN_vkDestroyPipelineLayout DestroyPipelineLayout = nullptr;
    PFN_vkCreateShaderModule CreateShaderModule = nullptr;
    PFN_vkDestroyShaderModule DestroyShaderModule = nullptr;
    PFN_vkCreateGraphicsPipelines CreateGraphicsPipelines = nullptr;
    PFN_vkDestroyPipeline DestroyPipeline = nullptr;
    PFN_vkCreateCommandPool CreateCommandPool = nullptr;
    PFN_vkDestroyCommandPool DestroyCommandPool = nullptr;
    PFN_vkAllocateCommandBuffers AllocateCommandBuffers = nullptr;
    PFN_vkResetCommandBuffer ResetCommandBuffer = nullptr;
    PFN_vkBeginCommandBuffer BeginCommandBuffer = nullptr;
    PFN_vkEndCommandBuffer EndCommandBuffer = nullptr;
    PFN_vkCmdBeginRenderPass CmdBeginRenderPass = nullptr;
    PFN_vkCmdEndRenderPass CmdEndRenderPass = nullptr;
    PFN_vkCmdBindPipeline CmdBindPipeline = nullptr;
    PFN_vkCmdBindDescriptorSets CmdBindDescriptorSets = nullptr;
    PFN_vkCmdPushConstants CmdPushConstants = nullptr;
    PFN_vkCmdSetViewport CmdSetViewport = nullptr;
    PFN_vkCmdSetScissor CmdSetScissor = nullptr;
    PFN_vkCmdDraw CmdDraw = nullptr;
    PFN_vkCmdPipelineBarrier CmdPipelineBarrier = nullptr;
    PFN_vkCreateSemaphore CreateSemaphore = nullptr;
    PFN_vkDestroySemaphore DestroySemaphore = nullptr;
    PFN_vkCreateFence CreateFence = nullptr;
    PFN_vkDestroyFence DestroyFence = nullptr;
    PFN_vkWaitForFences WaitForFences = nullptr;
    PFN_vkResetFences ResetFences = nullptr;
    PFN_vkGetAndroidHardwareBufferPropertiesANDROID GetAndroidHardwareBufferPropertiesANDROID = nullptr;
    PFN_vkCreateQueryPool CreateQueryPool = nullptr;
    PFN_vkDestroyQueryPool DestroyQueryPool = nullptr;
    PFN_vkCmdResetQueryPool CmdResetQueryPool = nullptr;
    PFN_vkCmdWriteTimestamp CmdWriteTimestamp = nullptr;
    PFN_vkGetQueryPoolResults GetQueryPoolResults = nullptr;
    PFN_vkCreatePipelineCache CreatePipelineCache = nullptr;
    PFN_vkDestroyPipelineCache DestroyPipelineCache = nullptr;
    PFN_vkGetPipelineCacheData GetPipelineCacheData = nullptr;
    PFN_vkMergePipelineCaches MergePipelineCaches = nullptr;

    bool loadLibrary() {
        if (GetInstanceProcAddr) {
            return true;
        }
        libHandle = dlopen("libvulkan.so", RTLD_NOW | RTLD_LOCAL);
        if (!libHandle) {
            return false;
        }
        GetInstanceProcAddr = reinterpret_cast<PFN_vkGetInstanceProcAddr>(
                dlsym(libHandle, "vkGetInstanceProcAddr"));
        if (!GetInstanceProcAddr) {
            return false;
        }
        EnumerateInstanceVersion = reinterpret_cast<PFN_vkEnumerateInstanceVersion>(
                GetInstanceProcAddr(VK_NULL_HANDLE, "vkEnumerateInstanceVersion"));
        CreateInstance = reinterpret_cast<PFN_vkCreateInstance>(
                GetInstanceProcAddr(VK_NULL_HANDLE, "vkCreateInstance"));
        return CreateInstance != nullptr;
    }

    bool loadInstanceFunctions(VkInstance instance) {
#define LOAD_INST(name) \
        name = reinterpret_cast<PFN_vk##name>(GetInstanceProcAddr(instance, "vk" #name)); \
        if (!name) return false
        LOAD_INST(DestroyInstance);
        LOAD_INST(EnumeratePhysicalDevices);
        LOAD_INST(GetPhysicalDeviceProperties);
        LOAD_INST(GetPhysicalDeviceMemoryProperties);
        LOAD_INST(GetPhysicalDeviceQueueFamilyProperties);
        LOAD_INST(GetPhysicalDeviceFeatures2);
        LOAD_INST(EnumerateDeviceExtensionProperties);
        LOAD_INST(CreateDevice);
        LOAD_INST(CreateAndroidSurfaceKHR);
        LOAD_INST(DestroySurfaceKHR);
        LOAD_INST(GetPhysicalDeviceSurfaceSupportKHR);
        LOAD_INST(GetPhysicalDeviceSurfaceCapabilitiesKHR);
        LOAD_INST(GetPhysicalDeviceSurfaceFormatsKHR);
        LOAD_INST(GetPhysicalDeviceSurfacePresentModesKHR);
        LOAD_INST(GetDeviceProcAddr);
#undef LOAD_INST
        return true;
    }

    bool loadDeviceFunctions(VkDevice device) {
#define LOAD_DEV(name) \
        name = reinterpret_cast<PFN_vk##name>(GetDeviceProcAddr(device, "vk" #name)); \
        if (!name) return false
        LOAD_DEV(DestroyDevice);
        LOAD_DEV(GetDeviceQueue);
        LOAD_DEV(DeviceWaitIdle);
        LOAD_DEV(CreateSwapchainKHR);
        LOAD_DEV(DestroySwapchainKHR);
        LOAD_DEV(GetSwapchainImagesKHR);
        LOAD_DEV(AcquireNextImageKHR);
        LOAD_DEV(QueuePresentKHR);
        LOAD_DEV(QueueSubmit);
        LOAD_DEV(CreateRenderPass);
        LOAD_DEV(DestroyRenderPass);
        LOAD_DEV(CreateFramebuffer);
        LOAD_DEV(DestroyFramebuffer);
        LOAD_DEV(CreateImage);
        LOAD_DEV(DestroyImage);
        LOAD_DEV(CreateImageView);
        LOAD_DEV(DestroyImageView);
        LOAD_DEV(CreateBuffer);
        LOAD_DEV(DestroyBuffer);
        LOAD_DEV(AllocateMemory);
        LOAD_DEV(FreeMemory);
        LOAD_DEV(MapMemory);
        LOAD_DEV(UnmapMemory);
        LOAD_DEV(BindImageMemory);
        LOAD_DEV(BindBufferMemory);
        LOAD_DEV(GetImageMemoryRequirements);
        LOAD_DEV(GetBufferMemoryRequirements);
        LOAD_DEV(CreateSampler);
        LOAD_DEV(DestroySampler);
        LOAD_DEV(CreateSamplerYcbcrConversion);
        LOAD_DEV(DestroySamplerYcbcrConversion);
        LOAD_DEV(CreateDescriptorSetLayout);
        LOAD_DEV(DestroyDescriptorSetLayout);
        LOAD_DEV(CreateDescriptorPool);
        LOAD_DEV(DestroyDescriptorPool);
        LOAD_DEV(AllocateDescriptorSets);
        LOAD_DEV(FreeDescriptorSets);
        LOAD_DEV(UpdateDescriptorSets);
        LOAD_DEV(CreatePipelineLayout);
        LOAD_DEV(DestroyPipelineLayout);
        LOAD_DEV(CreateShaderModule);
        LOAD_DEV(DestroyShaderModule);
        LOAD_DEV(CreateGraphicsPipelines);
        LOAD_DEV(DestroyPipeline);
        LOAD_DEV(CreateCommandPool);
        LOAD_DEV(DestroyCommandPool);
        LOAD_DEV(AllocateCommandBuffers);
        LOAD_DEV(ResetCommandBuffer);
        LOAD_DEV(BeginCommandBuffer);
        LOAD_DEV(EndCommandBuffer);
        LOAD_DEV(CmdBeginRenderPass);
        LOAD_DEV(CmdEndRenderPass);
        LOAD_DEV(CmdBindPipeline);
        LOAD_DEV(CmdBindDescriptorSets);
        LOAD_DEV(CmdPushConstants);
        LOAD_DEV(CmdSetViewport);
        LOAD_DEV(CmdSetScissor);
        LOAD_DEV(CmdDraw);
        LOAD_DEV(CmdPipelineBarrier);
        LOAD_DEV(CreateSemaphore);
        LOAD_DEV(DestroySemaphore);
        LOAD_DEV(CreateFence);
        LOAD_DEV(DestroyFence);
        LOAD_DEV(WaitForFences);
        LOAD_DEV(ResetFences);
        LOAD_DEV(GetAndroidHardwareBufferPropertiesANDROID);
#undef LOAD_DEV
        // Optional GPU timestamp query functions
        CreateQueryPool = reinterpret_cast<PFN_vkCreateQueryPool>(GetDeviceProcAddr(device, "vkCreateQueryPool"));
        DestroyQueryPool = reinterpret_cast<PFN_vkDestroyQueryPool>(GetDeviceProcAddr(device, "vkDestroyQueryPool"));
        CmdResetQueryPool = reinterpret_cast<PFN_vkCmdResetQueryPool>(GetDeviceProcAddr(device, "vkCmdResetQueryPool"));
        CmdWriteTimestamp = reinterpret_cast<PFN_vkCmdWriteTimestamp>(GetDeviceProcAddr(device, "vkCmdWriteTimestamp"));
        GetQueryPoolResults = reinterpret_cast<PFN_vkGetQueryPoolResults>(GetDeviceProcAddr(device, "vkGetQueryPoolResults"));
        CreatePipelineCache = reinterpret_cast<PFN_vkCreatePipelineCache>(GetDeviceProcAddr(device, "vkCreatePipelineCache"));
        DestroyPipelineCache = reinterpret_cast<PFN_vkDestroyPipelineCache>(GetDeviceProcAddr(device, "vkDestroyPipelineCache"));
        GetPipelineCacheData = reinterpret_cast<PFN_vkGetPipelineCacheData>(GetDeviceProcAddr(device, "vkGetPipelineCacheData"));
        MergePipelineCaches = reinterpret_cast<PFN_vkMergePipelineCaches>(GetDeviceProcAddr(device, "vkMergePipelineCaches"));
        return true;
    }

    void unload() {
        if (libHandle) {
            dlclose(libHandle);
            libHandle = nullptr;
        }
        GetInstanceProcAddr = nullptr;
    }
};

} // namespace zenith

#endif // ZENITH_VK_LOADER_H
