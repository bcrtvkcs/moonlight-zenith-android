#ifndef ZENITH_VULKAN_PRESENTER_H
#define ZENITH_VULKAN_PRESENTER_H

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "vk_loader.h"

namespace zenith {

enum UpscalerMode : int32_t {
    UP_NONE = 0,
    UP_SGSR = 1,
    UP_SGSR_HQ = 2,
    UP_FSR1 = 3,
    UP_NIS = 4,
    UP_CAS = 5
};

enum WarmupTier : int32_t {
    WARMUP_TIER_IDLE = 0,   // Lowest priority + inter-pipeline yield (~1/4x background)
    WARMUP_TIER_MENU = 1,   // Background priority when Attect menu opens (~1/2x)
    WARMUP_TIER_URGENT = 2  // Normal priority when user selects an uncompiled mode (1x)
};

enum ColorSpaceHint : int32_t {
    COLOR_SPACE_AUTO = 0,
    COLOR_SPACE_BT601 = 1,
    COLOR_SPACE_BT709 = 2
};

struct PostProcessConfig {
    int32_t upscalerMode = UP_NONE;
    float sharpness01 = 0.5f;   // [0..1]
    bool debanding = false;
    bool fakeHdr = false;
    bool stretchVideo = false;
    float brightness = 0.0f;    // [-1..1], neutral 0
    float contrast = 0.0f;      // [-0.5..1], neutral 0
    float gamma = 1.0f;         // [0.1..5], neutral 1
    float saturation = 1.0f;    // [0..2], neutral 1

    bool isColorGradeActive() const {
        return brightness < -0.005f || brightness > 0.005f ||
               contrast < -0.005f || contrast > 0.005f ||
               gamma < 0.995f || gamma > 1.005f ||
               saturation < 0.995f || saturation > 1.005f;
    }
};

/**
 * Pure native Android Vulkan 1.1 video presenter for Moonlight Zenith.
 *
 * Imports MediaCodec ImageReader AHardwareBuffers via cached
 * VK_ANDROID_external_memory_android_hardware_buffer + VK_KHR_sampler_ycbcr_conversion,
 * compiles only the active shader pipeline on startup using a persistent disk VkPipelineCache,
 * and pre-warms remaining modes in the background with 3-tier priority scaling.
 */
class ZenithVulkanPresenter {
public:
    ZenithVulkanPresenter(ANativeWindow* window, int32_t surfaceW, int32_t surfaceH,
                          int32_t videoW, int32_t videoH,
                          const std::string& pipelineCachePath,
                          const PostProcessConfig& initialConfig,
                          bool allowFrameDrop,
                          int32_t colorSpaceHint,
                          bool fullRangeHint);
    ~ZenithVulkanPresenter();

    bool initialize();
    void onSurfaceResized(int32_t surfaceW, int32_t surfaceH);
    void setConfig(const PostProcessConfig& cfg);
    void setColorMetadata(int32_t colorSpaceHint, bool fullRangeHint);
    void setWarmupTier(int32_t tier);
    bool renderFrame(AHardwareBuffer* ahb, int32_t cropLeft, int32_t cropTop,
                     int32_t cropRight, int32_t cropBottom);

    float getLastFrameGpuMs() const;
    int32_t getActiveStatusFlags() const;
    std::string getDeviceName() const;

    static bool probeSupport(std::string* outGpuName = nullptr);

private:
    static constexpr uint32_t kMaxFramesInFlight = 2;
    static constexpr size_t kMaxCachedAhbs = 32;

    enum PipelineSlotId : int32_t {
        SLOT_SGSR = 0,
        SLOT_SGSR_HQ = 1,
        SLOT_FSR1 = 2,
        SLOT_CAS = 3,
        SLOT_NIS = 4,
        SLOT_DEBAND = 5,
        SLOT_HDR = 6,
        SLOT_COLOR = 7,
        SLOT_COUNT = 8
    };

    struct RenderTarget {
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkImageView view = VK_NULL_HANDLE;
        VkFramebuffer framebuffer = VK_NULL_HANDLE;
        VkDescriptorSet descriptorSet = VK_NULL_HANDLE;
        uint32_t width = 0;
        uint32_t height = 0;
    };

    struct ImportedAhb {
        AHardwareBuffer* ahbRef = nullptr;
        VkImage image = VK_NULL_HANDLE;
        VkDeviceMemory memory = VK_NULL_HANDLE;
        VkImageView view = VK_NULL_HANDLE;
        VkDescriptorSet descriptorSet = VK_NULL_HANDLE;
        bool isYcbcr = false;
        uint32_t width = 0;
        uint32_t height = 0;
        uint64_t lastUsedSeq = 0;
    };

    struct FrameSlot {
        VkCommandBuffer cmd = VK_NULL_HANDLE;
        VkSemaphore imageAvailable = VK_NULL_HANDLE;
        VkFence inFlight = VK_NULL_HANDLE;
        bool hasPendingTimestamp = false;
        std::vector<ImportedAhb> retiredAhbs;
    };

    struct PipelinePair {
        VkPipeline offscreen = VK_NULL_HANDLE;
        VkPipeline swapchain = VK_NULL_HANDLE;
    };

    bool createInstanceAndSurface();
    bool pickPhysicalDeviceAndCreateLogicalDevice();
    bool createSwapchain();
    void destroySwapchain();
    bool createRenderPasses();
    bool createDescriptorsAndSamplers();
    bool createNisCoefficientBuffer();
    bool createPipelineCacheFromDisk();
    void savePipelineCacheToDisk();
    bool createBasePipelinesAndInitialConfig();
    bool compilePipelineSlot(int32_t slotId, VkPipelineCache cacheOverride = VK_NULL_HANDLE);
    void destroyPipelines();
    bool createFrameSlots();

    void startWarmupThread();
    void stopWarmupThread();
    void warmupLoop();
    static int32_t slotForUpscalerMode(int32_t upMode);
    bool isUpscalerReady(int32_t upMode) const;

    bool ensureTarget(RenderTarget& target, uint32_t width, uint32_t height, VkRenderPass rp);
    void destroyTarget(RenderTarget& target);

    bool ensureYcbcrPipeline(const VkAndroidHardwareBufferFormatPropertiesANDROID& fmtProps,
                             bool useExternalFormat);
    void destroyYcbcrResources();

    const ImportedAhb* acquireImportedAhb(AHardwareBuffer* ahb, uint32_t frameSlotIdx);
    bool importAhb(AHardwareBuffer* ahb, ImportedAhb& out);
    void destroyImportedAhb(ImportedAhb& imp);
    void clearAhbCache();

    VkShaderModule createShaderModule(const uint32_t* code, size_t sizeBytes);
    VkPipeline createGraphicsPipeline(VkPipelineLayout layout, VkRenderPass renderPass,
                                      VkShaderModule fragModule,
                                      VkPipelineCache cacheOverride = VK_NULL_HANDLE);
    uint32_t findMemoryType(uint32_t typeBits, VkMemoryPropertyFlags required) const;

    void computeFitRect(uint32_t srcW, uint32_t srcH, uint32_t dstW, uint32_t dstH,
                        bool stretch, int32_t& outX, int32_t& outY,
                        int32_t& outW, int32_t& outH) const;

    void recordQuadPass(VkCommandBuffer cmd, VkRenderPass rp, VkFramebuffer fb,
                        uint32_t fbW, uint32_t fbH, VkPipeline pipeline,
                        VkPipelineLayout layout, VkDescriptorSet ds0, VkDescriptorSet ds1,
                        const void* pushData, uint32_t pushSize, bool clearBlack,
                        const VkRect2D* customScissor = nullptr);

    void cleanup();

    ANativeWindow* window_ = nullptr;
    int32_t surfaceW_ = 0;
    int32_t surfaceH_ = 0;
    int32_t videoW_ = 0;
    int32_t videoH_ = 0;
    std::string pipelineCachePath_;
    bool allowFrameDrop_ = true;
    int32_t colorSpaceHint_ = COLOR_SPACE_AUTO;
    bool fullRangeHint_ = false;

    VkApi vk_;
    AhbApi ahbApi_;
    bool initialized_ = false;
    bool hasForeignQueueExt_ = false;
    bool pendingRecreate_ = false;
    std::string gpuName_;

    std::mutex mutex_;
    std::mutex pipelineCacheMutex_;
    PostProcessConfig config_;
    int32_t lastReadyUpMode_ = UP_NONE;
    std::atomic<int32_t> activeStatusFlags_{UP_NONE};

    VkInstance instance_ = VK_NULL_HANDLE;
    VkSurfaceKHR surface_ = VK_NULL_HANDLE;
    VkPhysicalDevice physDevice_ = VK_NULL_HANDLE;
    VkPhysicalDeviceMemoryProperties memProps_{};
    uint32_t graphicsQueueFamily_ = 0;
    VkDevice device_ = VK_NULL_HANDLE;
    VkQueue queue_ = VK_NULL_HANDLE;

    VkSwapchainKHR swapchain_ = VK_NULL_HANDLE;
    VkFormat swapchainFormat_ = VK_FORMAT_R8G8B8A8_UNORM;
    VkExtent2D swapchainExtent_{0, 0};
    VkSurfaceTransformFlagBitsKHR swapchainPreTransform_ = VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    std::vector<VkImage> swapchainImages_;
    std::vector<VkImageView> swapchainViews_;
    std::vector<VkFramebuffer> swapchainFramebuffers_;
    std::vector<VkSemaphore> swapchainRenderFinished_;

    VkRenderPass offscreenRenderPass_ = VK_NULL_HANDLE;
    VkRenderPass offscreenDontCareRenderPass_ = VK_NULL_HANDLE;
    VkRenderPass swapchainRenderPass_ = VK_NULL_HANDLE;

    VkPipelineCache pipelineCache_ = VK_NULL_HANDLE;
    std::atomic<bool> pipelineCacheDirty_{false};

    VkSampler linearSampler_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout stdDsLayout_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout nisUboDsLayout_ = VK_NULL_HANDLE;
    VkDescriptorPool descriptorPool_ = VK_NULL_HANDLE;
    VkPipelineLayout stdPipelineLayout_ = VK_NULL_HANDLE;
    VkPipelineLayout nisPipelineLayout_ = VK_NULL_HANDLE;

    // NIS3 FP32 coefficient UBO (set 1, binding 0)
    VkBuffer nisCoefBuffer_ = VK_NULL_HANDLE;
    VkDeviceMemory nisCoefMemory_ = VK_NULL_HANDLE;
    VkDescriptorSet nisCoefDs_ = VK_NULL_HANDLE;

    // Cached YCbCr conversion for opaque MediaCodec AHardwareBuffers
    uint64_t cachedExternalFormat_ = 0;
    VkFormat cachedConcreteYcbcrFormat_ = VK_FORMAT_UNDEFINED;
    VkSamplerYcbcrModelConversion cachedYcbcrModel_ = VK_SAMPLER_YCBCR_MODEL_CONVERSION_RGB_IDENTITY;
    VkSamplerYcbcrRange cachedYcbcrRange_ = VK_SAMPLER_YCBCR_RANGE_ITU_FULL;
    VkSamplerYcbcrConversion ycbcrConversion_ = VK_NULL_HANDLE;
    VkSampler ycbcrSampler_ = VK_NULL_HANDLE;
    VkDescriptorSetLayout ycbcrDsLayout_ = VK_NULL_HANDLE;
    VkPipelineLayout ycbcrPipelineLayout_ = VK_NULL_HANDLE;
    PipelinePair ycbcrBlitPipeline_{};

    // Shader modules & lazily compiled graphics pipelines
    VkShaderModule vertModule_ = VK_NULL_HANDLE;
    VkShaderModule windowFragModule_ = VK_NULL_HANDLE;
    PipelinePair blitPipeline_{};
    PipelinePair sgsrPipeline_{};
    PipelinePair sgsrHqPipeline_{};
    VkPipeline fsrEasuOffscreenPipeline_ = VK_NULL_HANDLE;
    PipelinePair fsrRcasPipeline_{};
    VkPipeline nisLumaOffscreenPipeline_ = VK_NULL_HANDLE;
    PipelinePair nis3Pipeline_{};
    PipelinePair casPipeline_{};
    PipelinePair colorPipeline_{};
    PipelinePair hdrPipeline_{};
    PipelinePair debandPipeline_{};

    std::atomic<bool> slotReady_[SLOT_COUNT]{};
    std::atomic<bool> slotFailed_[SLOT_COUNT]{};

    // 3-tier background warmup thread
    std::mutex warmupMutex_;
    std::condition_variable warmupCv_;
    std::thread warmupThread_;
    bool warmupStop_ = false;
    int32_t warmupTier_ = WARMUP_TIER_IDLE;
    int32_t urgentSlot_ = -1;

    // Offscreen GPU targets
    RenderTarget srcTarget_;      // videoW x videoH (clean R8G8B8A8_UNORM after YCbCr ingest)
    RenderTarget nisLumaTarget_;  // videoW x videoH (RGB + luma in A for NIS3 FP32)
    RenderTarget midTarget_;      // outW x outH (FSR1 EASU / CAS intermediate)
    RenderTarget fxA_;            // swapW x swapH (post-effect ping-pong A)
    RenderTarget fxB_;            // swapW x swapH (post-effect ping-pong B)

    std::vector<ImportedAhb> ahbCache_;
    uint64_t frameSeq_ = 0;

    VkQueryPool timestampPool_ = VK_NULL_HANDLE;
    float timestampPeriodNs_ = 0.0f;
    uint32_t timestampValidBits_ = 0;
    bool timestampsSupported_ = false;

    VkCommandPool commandPool_ = VK_NULL_HANDLE;
    FrameSlot frames_[kMaxFramesInFlight]{};
    uint32_t currentFrame_ = 0;

    std::atomic<float> lastFrameGpuMs_{-1.0f};
};

} // namespace zenith

#endif // ZENITH_VULKAN_PRESENTER_H
