package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.image.ImageSearchManager;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 图片搜索工具
 * 按关键词搜索素材图片（Pixabay 主源 + 腾讯文搜图兜底 + 视觉重排），下载转存后返回可用的图片 URL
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
     * 停止指令：外部图片服务不可用的降级出口
     */
    private static final String STOP_MESSAGE = "当前会话的图片获取已停止（达到调用上限或连续失败）。"
            + "禁止再调用任何图片工具；请立即使用 CSS 渐变、纯色块或简单图形作为图片位置占位，继续完成页面代码。";

    @Resource
    private ImageSearchManager imageSearchManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    @Tool("按关键词搜索素材图片（写实照片、插画、矢量图形），返回图片 URL 列表，用于网站的内容配图（横幅、卡片图、案例图等）")
    public String searchPhotos(
            @P("搜索关键词，用简洁词组描述画面主体，例如：electric car、city night、coffee shop；主体是中文专有名词（游戏角色、人物、品牌）时直接用中文，例如：弗洛洛")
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
            long appId = AppProjectContext.fromMemoryId(memoryId).appId();
            photos = imageSearchManager.search(query, size, imageType, memoryId, appId);
        } catch (Exception e) {
            log.error("图片搜索失败: {}", query, e);
            return buildFailureMessage(memoryId, "图片搜索失败（网络错误）。若暂时无法获取图片，请改用图片占位方案并继续完成页面。");
        }
        if (photos.isEmpty()) {
            return buildFailureMessage(memoryId, "没有获取到可用图片。请勿反复搜索，可改用图片占位方案并继续完成页面。");
        }
        JSONArray results = JSONUtil.createArray();
        for (ImageResult photo : photos) {
            results.add(JSONUtil.createObj()
                    .set("title", photo.getTitle())
                    .set("url", photo.getUrl()));
        }
        toolSessionGuard.recordSuccess(memoryId, getToolName());
        return results.toString();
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