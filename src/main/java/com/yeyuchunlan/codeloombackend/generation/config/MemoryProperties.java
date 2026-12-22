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
     * token 模式预算（含 system 与 thinking；不含工具 schema/输出预算/请求开销）。
     */
    private int maxTokens = 300000;

    /**
     * token 文本计数器配置；消息结构开销由通用估算器统一处理。
     */
    private TokenEstimator tokenEstimator = new TokenEstimator();

    /**
     * 是否把 AiMessage.thinking() 计入 token 估算。
     * 应与模型侧 send-thinking 保持一致：回传思考才计入，不回传则关闭。
     */
    private boolean countThinkingTokens = true;

    /**
     * Redis 为空时回放的硬上限（实际由 token 预算决定）。
     */
    private int replayMaxEvents = 3000;

    /**
     * 每应用保留的活跃事件条数（更早的标记逻辑删除，到期后物理清理）。
     */
    private int keepEvents = 3000;

    /**
     * 是否启用工具结果微压缩（P1，不调模型）。
     */
    private boolean microCompactEnabled = true;

    /**
     * 摘要至少比原文少该字符数时才替换，避免为很小收益改动历史前缀。
     */
    private int microCompactMinChars = 300;

    /**
     * 参与微压缩的工具白名单（结果可从磁盘重读或可重新调用获取的工具）。
     */
    private List<String> microCompactTools = new ArrayList<>(List.of(
            "readFile", "listFiles", "searchFiles", "searchImages", "readUrl"));

    /**
     * 是否启用摘要压缩（P2，调模型）。
     */
    private boolean compactEnabled = true;

    /**
     * 压缩触发比例：微压缩和摘要压缩共用，估算 token 超过 maxTokens × 该比例时触发。
     */
    private double compactTriggerRatio = 0.8;

    /**
     * 微压缩和摘要压缩共同保留原文的最近完整轮次数。
     */
    private int keepRecentTurns = 3;

    /**
     * 送入摘要模型的最大字符数，避免摘要请求本身超长。
     */
    private int maxSummaryInputChars = 350000;

    @Data
    public static class TokenEstimator {

        /**
         * jtokkit（内置 OpenAI 词表近似）或 huggingface（标准 tokenizer.json）。
         */
        private String type = "huggingface";

        /**
         * type=jtokkit 时使用的 jtokkit 模型名。
         */
        private String modelName = "gpt-4o";

        /**
         * type=huggingface 时 tokenizer.json 的资源路径，支持 classpath: 与 file:。
         */
        private String tokenizer = "classpath:tokenizers/deepseek-v4.1-flash/tokenizer.json";
    }
}
