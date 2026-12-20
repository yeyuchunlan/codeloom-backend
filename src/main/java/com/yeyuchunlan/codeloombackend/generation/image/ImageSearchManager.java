package com.yeyuchunlan.codeloombackend.generation.image;

import cn.hutool.core.util.StrUtil;
import com.yeyuchunlan.codeloombackend.generation.tool.ToolSessionGuard;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.integration.pixabay.PixabayManager;
import com.yeyuchunlan.codeloombackend.integration.tencent.TencentImageSearchConfig;
import com.yeyuchunlan.codeloombackend.integration.tencent.TencentImageSearchManager;
import com.yeyuchunlan.codeloombackend.model.image.ImageCandidate;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 图片搜索编排层
 * 英文查询 Pixabay 主源、中文查询腾讯主源（Pixabay 中文召回差）；主源重排判空才走另一源；
 * 规则清洗 → 视觉重排 → 转存 COS。
 */
@Component
@Slf4j
public class ImageSearchManager {

    /**
     * 腾讯兜底每轮调用上限（付费接口，成本封顶；按关键词计次，4 次覆盖 3-4 个中文专有名词主体）
     */
    private static final int MAX_TENCENT_CALLS = 4;

    /**
     * 候选原图长边下限，过滤缩略图/截图类小图（宽高未知的 Pixabay 项跳过）
     */
    private static final int MIN_LONG_EDGE = 600;

    /**
     * 送入视觉重排的候选上限，控制 VLM 输入成本
     */
    private static final int MAX_CANDIDATES = 10;

    /**
     * 降级路径下原始 title 最多保留几个去重关键词
     */
    private static final int MAX_TITLE_KEYWORDS = 5;

    @Resource
    private PixabayManager pixabayManager;

    @Resource
    private TencentImageSearchManager tencentImageSearchManager;

    @Resource
    private TencentImageSearchConfig tencentImageSearchConfig;

    @Resource
    private ImageRerankManager imageRerankManager;

    @Resource
    private ImageAssetManager imageAssetManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    /**
     * 搜索图片并转存，返回可直接使用的 COS 地址与画面描述
     *
     * @param query     搜索关键词
     * @param count     期望数量
     * @param imageType 图片类型（photo/illustration/vector）
     * @param memoryId  会话标识（codeGenType:appId）
     * @param appId     应用 ID（转存路径用）
     * @return 转存后的图片列表；两源均无结果时返回空列表
     */
    public List<ImageResult> search(String query, int count, String imageType, String memoryId, long appId) {
        // 中文查询 Pixabay 召回差（实测返回无关热门图或空），直接腾讯主源；英文查询 Pixabay 主源
        boolean cjk = query.codePoints().anyMatch(cp -> cp >= 0x4E00 && cp <= 0x9FFF);
        List<ImageCandidate> candidates = cjk
                ? clean(searchTencentFallback(query, memoryId))
                : clean(searchPixabay(query, count, imageType));
        ImageRerankManager.RerankResult rerank = imageRerankManager.rerank(query, imageType, count, candidates);
        List<Integer> selectedIndexes = selectedIndexes(rerank, count, candidates.size());
        // 主源重排判空才走另一源；不做不足补量（付费调用频率闸门）
        if (selectedIndexes.isEmpty()) {
            List<ImageCandidate> secondary = cjk
                    ? clean(searchPixabay(query, count, imageType))
                    : clean(searchTencentFallback(query, memoryId));
            if (!secondary.isEmpty()) {
                candidates = secondary;
                rerank = imageRerankManager.rerank(query, imageType, count, candidates);
                selectedIndexes = selectedIndexes(rerank, count, candidates.size());
            }
        }
        List<ImageResult> results = new ArrayList<>();
        for (Integer index : selectedIndexes) {
            ImageCandidate candidate = candidates.get(index - 1);
            String cosUrl = transfer(candidate, appId);
            if (cosUrl == null) {
                continue;
            }
            String description = rerank != null ? rerank.descriptions().get(index) : null;
            String title = StrUtil.blankToDefault(description, briefTitle(candidate.getTitle()));
            results.add(new ImageResult(title, cosUrl, orientation(candidate)));
        }
        return results;
    }

    /**
     * 腾讯候选带宽高；Pixabay 转换时宽高为 0，方向未知
     */
    private String orientation(ImageCandidate candidate) {
        if (candidate.getWidth() <= 0 || candidate.getHeight() <= 0) {
            return "unknown";
        }
        return candidate.getWidth() >= candidate.getHeight() ? "landscape" : "portrait";
    }

    /**
     * 重排选中编号；重排失败降级为规则序前 count 条，重排判空则返回空列表
     */
    private List<Integer> selectedIndexes(ImageRerankManager.RerankResult rerank, int count, int candidateSize) {
        List<Integer> indexes = new ArrayList<>();
        if (rerank != null) {
            indexes.addAll(rerank.selected());
        } else if (candidateSize > 0) {
            for (int i = 1; i <= Math.min(count, candidateSize); i++) {
                indexes.add(i);
            }
        }
        return indexes;
    }

    private List<ImageCandidate> searchPixabay(String query, int count, String imageType) {
        try {
            List<ImageResult> photos = pixabayManager.searchPhotos(query, count, imageType);
            List<ImageCandidate> candidates = new ArrayList<>();
            for (ImageResult photo : photos) {
                // Pixabay 无独立缩略图字段与宽高，重排直接看 largeImageURL
                candidates.add(new ImageCandidate(photo.getTitle(), photo.getUrl(), photo.getUrl(), 0, 0, "pixabay"));
            }
            return candidates;
        } catch (Exception e) {
            log.warn("Pixabay 搜索失败，尝试腾讯兜底: query={}", query, e);
            return new ArrayList<>();
        }
    }

    private List<ImageCandidate> searchTencentFallback(String query, String memoryId) {
        if (!tencentImageSearchConfig.isEnabled()) {
            return new ArrayList<>();
        }
        if (toolSessionGuard.recordCall(memoryId, "searchImages:tencent") > MAX_TENCENT_CALLS) {
            log.warn("腾讯搜图兜底达到每轮上限: {}", memoryId);
            return new ArrayList<>();
        }
        try {
            return tencentImageSearchManager.searchByText(query);
        } catch (Exception e) {
            log.error("腾讯搜图兜底失败: query={}", query, e);
            return new ArrayList<>();
        }
    }

    /**
     * 规则清洗：尺寸过滤、去重、截断候选上限
     */
    private List<ImageCandidate> clean(List<ImageCandidate> candidates) {
        List<ImageCandidate> cleaned = new ArrayList<>();
        Set<String> seenTitles = new HashSet<>();
        Set<String> seenUrls = new HashSet<>();
        for (ImageCandidate candidate : candidates) {
            if (StrUtil.isBlank(candidate.getOrigUrl())) {
                continue;
            }
            int longEdge = Math.max(candidate.getWidth(), candidate.getHeight());
            if (longEdge > 0 && longEdge < MIN_LONG_EDGE) {
                continue;
            }
            String title = StrUtil.trimToEmpty(candidate.getTitle());
            if (!seenUrls.add(candidate.getOrigUrl()) || (!title.isEmpty() && !seenTitles.add(title))) {
                continue;
            }
            cleaned.add(candidate);
            if (cleaned.size() >= MAX_CANDIDATES) {
                break;
            }
        }
        return cleaned;
    }

    /**
     * 转存选中项；腾讯项原图下载失败（防盗链/签名过期）时降级缩略图
     */
    private String transfer(ImageCandidate candidate, long appId) {
        try {
            return imageAssetManager.fetchAndUpload(candidate.getOrigUrl(), appId, "photos");
        } catch (Exception e) {
            if (!"tencent".equals(candidate.getSource())
                    || StrUtil.isBlank(candidate.getThumbnailUrl())
                    || candidate.getThumbnailUrl().equals(candidate.getOrigUrl())) {
                log.error("图片转存失败: {}", candidate.getOrigUrl(), e);
                return null;
            }
            log.warn("原图转存失败，降级缩略图: {}", candidate.getOrigUrl());
            try {
                return imageAssetManager.fetchAndUpload(candidate.getThumbnailUrl(), appId, "photos");
            } catch (Exception ex) {
                log.error("缩略图转存也失败: {}", candidate.getThumbnailUrl(), ex);
                return null;
            }
        }
    }

    /**
     * Pixabay 原始 title 是含大量重复的长标签串，去重后只保留前几个关键词（降级路径用）
     */
    private String briefTitle(String title) {
        if (StrUtil.isBlank(title)) {
            return "";
        }
        Set<String> keywords = new LinkedHashSet<>();
        for (String part : title.split(",")) {
            String keyword = part.trim();
            if (!keyword.isEmpty()) {
                keywords.add(keyword);
            }
            if (keywords.size() >= MAX_TITLE_KEYWORDS) {
                break;
            }
        }
        return String.join(", ", keywords);
    }
}