package com.yeyuchunlan.codeloombackend.generation.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

/**
 * 会话记忆配置。
 */
@Configuration
@ConfigurationProperties(prefix = "codeloom.memory")
@Data
public class MemoryProperties {

    /**
     * 窗口模式：token（默认，按 token 预算）或 message（按条数）。
     */
    private String windowMode = "token";

    /**
     * token 模式预算（含 system 与 thinking；不含工具 schema/输出预算/请求开销）。
     */
    private int maxTokens = 300000;

    /**
     * TokenCountEstimator 使用的近似分词器名（仅本地 jtokkit 词表，不调用该模型）。
     */
    private String tokenEstimatorModel = "gpt-4o";

    /**
     * 是否把 AiMessage.thinking() 计入 token 估算。
     * 应与模型侧 send-thinking 保持一致：回传思考才计入，不回传则关闭。
     */
    private boolean countThinkingTokens = true;

    /**
     * message 模式下 Vue 项目的窗口条数。
     */
    private int maxMessagesVue = 160;

    /**
     * message 模式下 HTML / 多文件项目的窗口条数。
     */
    private int maxMessagesDefault = 20;

    /**
     * Redis 为空时回放的硬上限（实际由 token 预算决定）。
     */
    private int replayMaxEvents = 3000;

    /**
     * 每应用保留的事件条数（物理删除更早的）。
     */
    private int keepEvents = 3000;

    /**
     * 工具结果写库前的截断长度（工具返回值上界约 16k，留一倍余量）。
     */
    private int toolResultMaxChars = 32768;

    /**
     * 是否启用工具结果微压缩（P1，不调模型）。
     */
    private boolean microCompactEnabled = true;

    /**
     * 微压缩时保留原文的最近工具结果条数。
     */
    private int keepRecentToolResults = 8;

    /**
     * 工具结果短于该字符数时不压缩。
     */
    private int microCompactMinChars = 300;

    /**
     * 参与微压缩的工具白名单（结果可从磁盘重读或可重新调用获取的工具；readDir/searchPhotos 为旧名，兼容历史记忆）
     */
    private List<String> microCompactTools = new ArrayList<>(List.of(
            "readFile", "listFiles", "searchFiles", "searchImages", "readUrl", "readDir", "searchPhotos"));

    /**
     * 是否启用摘要压缩（P2，调模型）。
     */
    private boolean compactEnabled = true;

    /**
     * 摘要压缩触发比例：估算 token 超过 maxTokens × 该比例时触发。
     */
    private double compactTriggerRatio = 0.8;

    /**
     * 摘要压缩后保留原文的最近完整轮次数。
     */
    private int keepRecentTurns = 3;

    /**
     * 送入摘要模型的最大字符数，避免摘要请求本身超长。
     */
    private int maxSummaryInputChars = 350000;
}
