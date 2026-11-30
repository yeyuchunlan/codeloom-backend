package com.yeyuchunlan.codeloombackend.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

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
     * token 模式预算（含 system；不含工具 schema/输出预算/请求开销）。
     */
    private int maxTokens = 60000;

    /**
     * TokenCountEstimator 使用的近似分词器名（仅本地 jtokkit 词表，不调用该模型）。
     */
    private String tokenEstimatorModel = "gpt-4o";

    /**
     * message 模式下 Vue 项目的窗口条数。
     */
    private int maxMessagesVue = 160;

    /**
     * message 模式下 HTML / 多文件项目的窗口条数。
     */
    private int maxMessagesDefault = 20;

    /**
     * Redis 为空时回放的事件条数上限。
     */
    private int replayMaxEvents = 300;

    /**
     * 每应用保留的事件条数（物理删除更早的）。
     */
    private int keepEvents = 3000;

    /**
     * 工具结果写库前的截断长度。
     */
    private int toolResultMaxChars = 32768;
}
