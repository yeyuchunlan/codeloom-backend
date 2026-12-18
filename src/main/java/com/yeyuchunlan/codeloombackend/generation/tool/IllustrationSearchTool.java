package com.yeyuchunlan.codeloombackend.generation.tool;

import com.yeyuchunlan.codeloombackend.generation.project.AppProjectContext;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.integration.undraw.UndrawManager;
import com.yeyuchunlan.codeloombackend.model.image.ImageResult;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 插画搜索工具
 * 从 unDraw 搜索风格统一的扁平插画，换色转存后返回可用的图片 URL
 */
@Slf4j
@Component
public class IllustrationSearchTool extends BaseTool {

    /**
     * 单次生成内最多调用次数
     */
    private static final int MAX_CALLS = 4;

    /**
     * 连续失败达到该次数后强制停止插画获取
     */
    private static final int MAX_CONSECUTIVE_FAILURES = 2;

    /**
     * 停止指令：插画服务不可用的降级出口
     */
    private static final String STOP_MESSAGE = "当前会话的图片获取已停止（达到调用上限或连续失败）。"
            + "禁止再调用任何图片工具；请立即使用 CSS 渐变、纯色块或简单图形作为占位，继续完成页面代码。";

    @Resource
    private UndrawManager undrawManager;

    @Resource
    private ImageAssetManager imageAssetManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    @Tool("按关键词搜索扁平风格插画，插画主色会自动替换为传入的网站主色后返回图片 URL 列表，用于空状态图、功能介绍等辅助性图文位置")
    public String searchIllustrations(
            @P("插画关键词，使用简洁的英文单词，例如：teamwork、empty、coding、celebration")
            String term,
            @P("需要的插画数量，取 1 到 3")
            int count,
            @P("网站主色，16 进制色值（#RRGGBB），用于把插画配色替换为网站主题色")
            String primaryColor,
            @ToolMemoryId String memoryId
    ) {
        if (toolSessionGuard.recordCall(memoryId, getToolName()) > MAX_CALLS) {
            log.warn("插画搜索达到单次生成调用上限: {}", memoryId);
            return STOP_MESSAGE;
        }
        int size = Math.max(1, Math.min(count, 3));
        String color = normalizeHexColor(primaryColor);
        List<ImageResult> illustrations;
        try {
            illustrations = undrawManager.search(term, size);
        } catch (Exception e) {
            log.error("插画搜索失败: {}", term, e);
            return buildFailureMessage(memoryId, "插画搜索失败（网络错误）。若暂时无法获取插画，请改用占位方案并继续完成页面。");
        }
        JSONArray results = JSONUtil.createArray();
        long appId = AppProjectContext.fromMemoryId(memoryId).appId();
        for (ImageResult illustration : illustrations) {
            try {
                String url = color != null
                        ? undrawManager.uploadRecolored(illustration.getUrl(), color, appId)
                        : imageAssetManager.fetchAndUpload(illustration.getUrl(), appId, "illustrations");
                results.add(JSONUtil.createObj()
                        .set("title", illustration.getTitle())
                        .set("url", url));
            } catch (Exception e) {
                log.error("插画转存失败: {}", illustration.getUrl(), e);
            }
        }
        if (results.isEmpty()) {
            return buildFailureMessage(memoryId, "没有获取到可用插画。请勿反复搜索，可改用占位方案并继续完成页面。");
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

    /**
     * 校验并规范化 #RRGGBB 色值，非法时返回 null（走原色转存）
     */
    private String normalizeHexColor(String color) {
        if (StrUtil.isBlank(color)) {
            return null;
        }
        String normalized = color.trim().toLowerCase();
        if (normalized.matches("#[0-9a-f]{6}")) {
            return normalized;
        }
        if (normalized.matches("[0-9a-f]{6}")) {
            return "#" + normalized;
        }
        return null;
    }

    @Override
    public String getToolName() {
        return "searchIllustrations";
    }

    @Override
    public String getDisplayName() {
        return "搜索插画";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("""
                        [工具调用] %s
                        关键词：%s
                        数量：%s
                        主色：%s
                        """,
                getDisplayName(), arguments.getStr("term"), arguments.getStr("count"), arguments.getStr("primaryColor"));
    }
}