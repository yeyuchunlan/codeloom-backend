package com.yeyuchunlan.codeloombackend.ai.tools;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.manager.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.manager.PixabayManager;
import com.yeyuchunlan.codeloombackend.model.dto.image.ImageResult;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 图片搜索工具
 * 按关键词从 Pixabay 搜索素材图片（照片/插画/矢量图），下载转存后返回可用的图片 URL
 */
@Slf4j
@Component
public class ImageSearchTool extends BaseTool {

    /**
     * 单次生成内最多调用次数，防止外部服务故障时模型无限重试
     */
    private static final int MAX_CALLS = 8;

    /**
     * 连续失败达到该次数后强制停止图片获取
     */
    private static final int MAX_CONSECUTIVE_FAILURES = 3;

    /**
     * 返回给模型的 title 最多保留几个去重关键词
     */
    private static final int MAX_TITLE_KEYWORDS = 5;

    /**
     * 停止指令：外部图片服务不可用的降级出口
     */
    private static final String STOP_MESSAGE = "当前会话的图片获取已停止（达到调用上限或连续失败）。"
            + "禁止再调用任何图片工具；请立即使用 CSS 渐变、纯色块或简单图形作为图片位置占位，继续完成页面代码。";

    @Resource
    private PixabayManager pixabayManager;

    @Resource
    private ImageAssetManager imageAssetManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    @Tool("按关键词搜索素材图片（写实照片、插画、矢量图形），返回图片 URL 列表，用于网站的内容配图（横幅、卡片图、案例图等）")
    public String searchPhotos(
            @P("搜索关键词，用简洁的英文词组描述画面主体，例如：electric car、city night、coffee shop")
            String query,
            @P("需要的图片数量，取 1 到 5")
            int count,
            @P("图片类型：photorealistic photo 用 photo；插画、卡通、扁平风格用 illustration；图标、矢量图形用 vector")
            String imageType,
            @ToolMemoryId String memoryId
    ) {
        if (toolSessionGuard.recordCall(memoryId, getToolName()) > MAX_CALLS) {
            log.warn("图片搜索达到单次生成调用上限: {}", memoryId);
            return STOP_MESSAGE;
        }
        int size = Math.max(1, Math.min(count, 5));
        List<ImageResult> photos;
        try {
            photos = pixabayManager.searchPhotos(query, size, imageType);
        } catch (Exception e) {
            log.error("图片搜索失败: {}", query, e);
            return buildFailureMessage(memoryId, "图片搜索失败（网络错误）。若暂时无法获取图片，请改用图片占位方案并继续完成页面。");
        }
        JSONArray results = JSONUtil.createArray();
        long appId = AppProjectContext.fromMemoryId(memoryId).appId();
        for (ImageResult photo : photos) {
            try {
                results.add(JSONUtil.createObj()
                        .set("title", briefTitle(photo.getTitle()))
                        .set("url", imageAssetManager.fetchAndUpload(photo.getUrl(), appId, "photos")));
            } catch (Exception e) {
                log.error("图片转存失败: {}", photo.getUrl(), e);
            }
        }
        if (results.isEmpty()) {
            return buildFailureMessage(memoryId, "没有获取到可用图片。请勿反复搜索，可改用图片占位方案并继续完成页面。");
        }
        toolSessionGuard.recordSuccess(memoryId, getToolName());
        return results.toString();
    }

    /**
     * Pixabay 原始 title 是含大量重复的长标签串（实测占结果字符 59%），
     * 去重后只保留前几个关键词，足够模型判断画面相关性。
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

    /**
     * 记录失败并返回回执，连续失败达到阈值时返回强制停止指令
     */
    private String buildFailureMessage(String memoryId, String message) {
        int failures = toolSessionGuard.recordFailure(memoryId, getToolName());
        return failures >= MAX_CONSECUTIVE_FAILURES ? STOP_MESSAGE : message;
    }

    @Override
    public String getToolName() {
        return "searchPhotos";
    }

    @Override
    public String getDisplayName() {
        return "搜索图片";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("""
                        [工具调用] %s
                        描述：%s
                        数量：%s
                        """,
                getDisplayName(), arguments.getStr("query"), arguments.getStr("count"));
    }
}