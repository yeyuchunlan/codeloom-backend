package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.SecureUtil;
import cn.hutool.json.JSONObject;
import com.yeyuchunlan.codeloombackend.integration.deepseek.DeepSeekFetchManager;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 网页阅读工具
 * 通过 DeepSeek Fetch API 抓取单个网页的 Markdown 正文，供模型阅读 searchWeb 摘要之外的原文细节。
 */
@Slf4j
@Component
public class ReadUrlTool extends BaseTool {

    /**
     * 单轮对话内最多调用次数（付费接口，控制成本）
     */
    private static final int MAX_CALLS = 6;

    /**
     * 连续失败达到该次数后强制停止抓取
     */
    private static final int MAX_CONSECUTIVE_FAILURES = 3;

    /**
     * 返回正文的最大字符数
     */
    private static final int MAX_CONTENT_CHARS = 6000;

    /**
     * 官方对 URL 参数的长度上限
     */
    private static final int MAX_URL_LENGTH = 8192;

    private static final String CACHE_KEY_PREFIX = "codeloom:fetch:";

    private static final Duration CACHE_TTL = Duration.ofMinutes(30);

    /**
     * 停止指令：抓取服务不可用时的降级出口
     */
    private static final String STOP_MESSAGE = "当前会话的网页抓取已停止（达到调用上限或连续失败）。"
            + "禁止再调用 readUrl；请基于已获取的资料和你掌握的知识继续完成页面，不要编造具体的事实性信息。";

    @Resource
    private DeepSeekFetchManager deepSeekFetchManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Tool("读取指定 URL 的网页正文（Markdown），用于 searchWeb 摘要不够用时深入阅读某个搜索结果或用户给出的链接；找资料用 searchWeb，找图片用 searchImages")
    public String readUrl(
            @P("要阅读的网页地址，必须以 http:// 或 https:// 开头")
            String url,
            @ToolMemoryId String memoryId
    ) {
        if (StrUtil.isBlank(url) || !url.matches("(?i)^https?://.+")) {
            return "错误：url 必须是以 http:// 或 https:// 开头的完整地址";
        }
        if (url.length() > MAX_URL_LENGTH) {
            return "错误：url 超过 " + MAX_URL_LENGTH + " 字符上限";
        }
        if (toolSessionGuard.recordCall(memoryId, getToolName()) > MAX_CALLS) {
            log.warn("网页抓取达到单轮调用上限: {}", memoryId);
            return STOP_MESSAGE;
        }
        String cacheKey = CACHE_KEY_PREFIX + SecureUtil.sha256(url);
        try {
            String cached = stringRedisTemplate.opsForValue().get(cacheKey);
            if (cached != null) {
                toolSessionGuard.recordSuccess(memoryId, getToolName());
                return cached;
            }
        } catch (Exception e) {
            log.warn("读取抓取缓存失败，按未命中处理: {}", url, e);
        }
        DeepSeekFetchManager.FetchResult result;
        try {
            result = deepSeekFetchManager.fetch(url);
        } catch (Exception e) {
            log.error("网页抓取失败: {}", url, e);
            return buildFailureMessage(memoryId, e.getMessage());
        }
        if (StrUtil.isBlank(result.content())) {
            return buildFailureMessage(memoryId, "未能提取到网页正文（可能被拦截或内容类型不支持），请更换 URL 或使用 searchWeb 的摘要");
        }
        String content = result.content();
        String text = "标题：" + StrUtil.blankToDefault(result.title(), url) + "\n\n"
                + (content.length() > MAX_CONTENT_CHARS
                        ? content.substring(0, MAX_CONTENT_CHARS) + "\n\n[正文共 " + content.length() + " 字符，已截断]"
                        : content);
        try {
            stringRedisTemplate.opsForValue().set(cacheKey, text, CACHE_TTL);
        } catch (Exception e) {
            log.warn("写入抓取缓存失败: {}", url, e);
        }
        toolSessionGuard.recordSuccess(memoryId, getToolName());
        return text;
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
        return "readUrl";
    }

    @Override
    public String getDisplayName() {
        return "阅读网页";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("[工具调用] %s %s", getDisplayName(), arguments.getStr("url"));
    }
}