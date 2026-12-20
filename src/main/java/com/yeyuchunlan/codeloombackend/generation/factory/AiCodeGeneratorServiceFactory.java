package com.yeyuchunlan.codeloombackend.generation.factory;

import com.yeyuchunlan.codeloombackend.generation.api.AiCodeGeneratorService;
import com.yeyuchunlan.codeloombackend.generation.guardrail.PromptSafetyInputGuardrail;
import com.yeyuchunlan.codeloombackend.generation.tool.ToolManager;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.generation.memory.ContextCompactionService;
import com.yeyuchunlan.codeloombackend.generation.memory.MemoryPairingRepair;
import com.yeyuchunlan.codeloombackend.generation.memory.ToolResultMicroCompactor;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.generation.memory.ChatMemoryReplayService;
import com.yeyuchunlan.codeloombackend.utils.SpringContextUtil;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.memory.chat.TokenWindowChatMemory;
import dev.langchain4j.model.TokenCountEstimator;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.service.AiServices;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * AI 代码生成服务工厂（无缓存：每次请求按 appId + codeGenType 动态创建）。
 */
@Component
public class AiCodeGeneratorServiceFactory {

    @Resource
    private ChatMemoryStore redisChatMemoryStore;

    @Resource
    private ToolManager toolManager;

    @Resource
    private MemoryProperties memoryProperties;

    @Resource
    private MemoryPairingRepair memoryPairingRepair;

    @Resource
    private ChatMemoryReplayService chatMemoryReplayService;

    @Resource
    private ToolResultMicroCompactor toolResultMicroCompactor;

    @Resource
    private ContextCompactionService contextCompactionService;

    @Resource
    private TokenCountEstimator tokenCountEstimator;

    /**
     * 创建新的 AI 服务实例：构建 memory → 配对修复 / 事件回放 → 装配 AiServices。
     * 本应用的并发锁（Semaphore）由调用方（AppChatServiceImpl）持有，构建期间无并发写。
     */
    private AiCodeGeneratorService createAiCodeGeneratorService(long appId, CodeGenTypeEnum codeGenType) {
        ChatMemory chatMemory = buildChatMemory(appId, codeGenType);
        // 构建前一次性修复 Redis 残留，空则从事件表回放
        memoryPairingRepair.repairAndPersist(chatMemory.id(), redisChatMemoryStore);
        if (chatMemory.messages().isEmpty()) {
            chatMemoryReplayService.rebuild(appId, chatMemory, memoryProperties.getReplayMaxEvents());
        }
        // P1：旧工具结果微压缩（不调模型）
        toolResultMicroCompactor.compactAndPersist(chatMemory.id(), redisChatMemoryStore);
        // P2：估算 token 超阈值时摘要压缩
        contextCompactionService.compactIfNeeded(chatMemory, appId, codeGenType);
        StreamingChatModel streamingChatModel = switch (codeGenType) {
            // 使用多例模式的 StreamingChatModel 解决并发问题
            case VUE_PROJECT -> SpringContextUtil.getBean("reasoningStreamingChatModelPrototype", StreamingChatModel.class);
            case HTML, MULTI_FILE -> SpringContextUtil.getBean("streamingChatModelPrototype", StreamingChatModel.class);
            default -> throw new BusinessException(ErrorCode.SYSTEM_ERROR,
                    "不支持的代码生成类型: " + codeGenType.getValue());
        };
        return buildAiService(streamingChatModel, chatMemory, codeGenType);
    }

    /**
     * token 模式（默认）按预算滑窗；message 模式按条数。
     * system 固定头部受保护（alwaysKeepSystemMessageFirst）。
     */
    private ChatMemory buildChatMemory(long appId, CodeGenTypeEnum codeGenType) {
        if ("message".equalsIgnoreCase(memoryProperties.getWindowMode())) {
            int maxMessages = codeGenType == CodeGenTypeEnum.VUE_PROJECT
                    ? memoryProperties.getMaxMessagesVue()
                    : memoryProperties.getMaxMessagesDefault();
            return MessageWindowChatMemory.builder()
                    .id(appId)
                    .chatMemoryStore(redisChatMemoryStore)
                    .maxMessages(maxMessages)
                    .alwaysKeepSystemMessageFirst(true)
                    .build();
        }
        return TokenWindowChatMemory.builder()
                .id(appId)
                .chatMemoryStore(redisChatMemoryStore)
                .maxTokens(memoryProperties.getMaxTokens(), tokenCountEstimator)
                .alwaysKeepSystemMessageFirst(true)
                .build();
    }

    private AiCodeGeneratorService buildAiService(StreamingChatModel streamingChatModel, ChatMemory chatMemory,
                                                  CodeGenTypeEnum codeGenType) {
        return AiServices.builder(AiCodeGeneratorService.class)
                .streamingChatModel(streamingChatModel)
                .chatMemoryProvider(memoryId -> chatMemory)
                .tools(toolManager.getToolsFor(codeGenType))
                // 全局兜底上限：单次响应内工具轮次封顶（精确控制靠 ToolSessionGuard 按工具限次）
                .maxSequentialToolsInvocations(50)
                .inputGuardrails(new PromptSafetyInputGuardrail())
                .hallucinatedToolNameStrategy(toolExecutionRequest -> ToolExecutionResultMessage.from(
                        toolExecutionRequest, "Error: there is no tool called " + toolExecutionRequest.name()
                                + ". Do not guess tool names again; only use tools from the provided tool list."
                ))
                .build();
    }

    /**
     * 根据 appId 和代码生成类型获取服务（每次请求动态创建，不做实例缓存）
     */
    public AiCodeGeneratorService getAiCodeGeneratorService(long appId, CodeGenTypeEnum codeGenType) {
        return createAiCodeGeneratorService(appId, codeGenType);
    }
}
