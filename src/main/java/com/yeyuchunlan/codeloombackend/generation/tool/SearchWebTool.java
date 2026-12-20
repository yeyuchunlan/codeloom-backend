package com.yeyuchunlan.codeloombackend.generation.tool;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.integration.deepseek.DeepSeekSearchManager;
import com.yeyuchunlan.codeloombackend.model.search.WebSearchResult;
import dev.langchain4j.agent.tool.P;
import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agent.tool.ToolMemoryId;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 联网搜索工具
 * 通过 DeepSeek Search API 查询公开资料，解决模型对新角色、新作品等特定事物的知识盲区。
 */
@Slf4j
@Component
public class SearchWebTool extends BaseTool {

    /**
     * 单轮对话内最多调用次数，覆盖 5-6 个实体的资料查询，同时控制搜索费用
     */
    private static final int MAX_CALLS = 6;

    /**
     * 连续失败达到该次数后强制停止搜索
     */
    private static final int MAX_CONSECUTIVE_FAILURES = 3;

    /**
     * 停止指令：搜索服务不可用时的降级出口
     */
    private static final String STOP_MESSAGE = "当前会话的联网搜索已停止（达到调用上限或连续失败）。"
            + "禁止再调用搜索工具；请基于已获取的资料和你掌握的知识继续完成页面，不要编造具体的事实性信息（如设定、日期、数据）。";

    @Resource
    private DeepSeekSearchManager deepSeekSearchManager;

    @Resource
    private ToolSessionGuard toolSessionGuard;

    @Tool("联网搜索公开资料。当网站主题涉及具体的人物、游戏角色、影视动漫作品、品牌、时事等你可能不了解或已过时的信息时，先调用本工具查询真实资料，避免编造；摘要不够用 readUrl 读原文，找图片用 searchImages")
    public String searchWeb(
            @P("搜索关键词，用简洁中文描述要查询的事物，例如：鸣潮 弗洛洛 角色介绍") String query,
            @ToolMemoryId String memoryId
    ) {
        if (toolSessionGuard.recordCall(memoryId, getToolName()) > MAX_CALLS) {
            log.warn("联网搜索达到单次生成调用上限: {}", memoryId);
            return STOP_MESSAGE;
        }
        List<WebSearchResult> results;
        try {
            results = deepSeekSearchManager.search(query, 5);
        } catch (Exception e) {
            log.error("联网搜索失败: {}", query, e);
            return buildFailureMessage(memoryId, "联网搜索失败（网络错误）。请基于你已掌握的知识继续完成页面，不要编造具体的事实性信息；不要反复重试搜索。");
        }
        if (results.isEmpty()) {
            return buildFailureMessage(memoryId, "没有搜索到相关资料。请基于你已掌握的知识继续完成页面，不要编造具体的事实性信息；不要反复重试搜索。");
        }
        JSONArray array = JSONUtil.createArray();
        for (WebSearchResult item : results) {
            String summary = item.getSummary();
            array.add(JSONUtil.createObj()
                    .set("title", item.getTitle())
                    .set("url", item.getUrl())
                    .set("date", item.getDate())
                    .set("summary", summary != null && summary.length() > 300 ? summary.substring(0, 300) + "…" : summary));
        }
        toolSessionGuard.recordSuccess(memoryId, getToolName());
        return array.toString();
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
        return "searchWeb";
    }

    @Override
    public String getDisplayName() {
        return "联网搜索";
    }

    @Override
    public String generateToolExecutedResult(JSONObject arguments) {
        return String.format("""
                        [工具调用] %s
                        关键词：%s
                        """,
                getDisplayName(), arguments.getStr("query"));
    }
}
