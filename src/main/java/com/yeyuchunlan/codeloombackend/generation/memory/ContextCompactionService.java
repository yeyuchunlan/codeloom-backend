package com.yeyuchunlan.codeloombackend.generation.memory;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.yeyuchunlan.codeloombackend.generation.factory.AiContextSummaryServiceFactory;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.model.TokenCountEstimator;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 上下文摘要压缩（P2）：token 估算超阈值时，用轻量模型把旧前缀压缩成摘要，
 * 保留最近若干个完整轮次原文，摘要写入 chat_event_log 供回放使用。
 * <p>
 * 事件表始终是完整事实源，本类只改 Redis 工作上下文并追加一条摘要事件。
 */
@Slf4j
@Service
public class ContextCompactionService {

    /**
     * 摘要消息标记，与回放共用。
     */
    public static final String SUMMARY_MARKER = "[历史对话摘要，完整记录见事件日志]";

    /**
     * 摘要输入超限时保留的头部长度上限（用于保住上一次摘要与早期关键约束）。
     */
    private static final int HEAD_KEEP_CHARS = 20000;

    private static final int TOOL_ARGUMENTS_MAX_CHARS = 200;

    private static final int TOOL_RESULT_MAX_CHARS = 500;

    @Resource
    private MemoryProperties memoryProperties;

    @Resource
    private ChatEventLogService chatEventLogService;

    @Resource
    private AppMapper appMapper;

    @Resource
    private TokenCountEstimator tokenCountEstimator;

    @Resource
    private AiContextSummaryServiceFactory aiContextSummaryServiceFactory;

    /**
     * 检查并执行摘要压缩。失败时保持原上下文不变。
     *
     * @return true 表示本次执行了压缩
     */
    public boolean compactIfNeeded(ChatMemory chatMemory, long appId, CodeGenTypeEnum codeGenType) {
        if (!memoryProperties.isCompactEnabled()) {
            return false;
        }
        List<ChatMessage> messages = chatMemory.messages();
        if (messages == null || messages.isEmpty()) {
            return false;
        }
        int triggerTokens = (int) (memoryProperties.getMaxTokens() * memoryProperties.getCompactTriggerRatio());
        int estimatedTokens = tokenCountEstimator.estimateTokenCountInMessages(messages);
        if (estimatedTokens <= triggerTokens) {
            return false;
        }
        int boundary = findBoundary(messages);
        if (boundary <= 0) {
            return false;
        }
        List<ChatMessage> prefix = messages.subList(0, boundary);
        List<ChatMessage> retained = messages.subList(boundary, messages.size());
        if (prefix.stream().allMatch(SystemMessage.class::isInstance)) {
            return false;
        }
        log.info("触发上下文摘要压缩, appId={}, estimatedTokens={}, triggerTokens={}, 消息数={}",
                appId, estimatedTokens, triggerTokens, messages.size());
        try {
            String summary = generateSummary(prefix);
            if (StrUtil.isBlank(summary)) {
                return false;
            }
            App app = appMapper.selectOneById(appId);
            Long upToId = chatEventLogService.getLatestEventId(appId);
            if (app == null || app.getUserId() == null || upToId == null) {
                log.warn("摘要事件缺少落库信息，跳过压缩, appId={}", appId);
                return false;
            }
            if (!saveSummaryEvent(appId, codeGenType, app.getUserId(), upToId, summary)) {
                return false;
            }
            List<ChatMessage> compacted = new ArrayList<>();
            prefix.stream().filter(SystemMessage.class::isInstance).forEach(compacted::add);
            compacted.add(UserMessage.from(SUMMARY_MARKER + "\n\n" + summary));
            retained.stream().filter(message -> !(message instanceof SystemMessage)).forEach(compacted::add);
            chatMemory.set(compacted);
            log.info("上下文摘要压缩完成, appId={}, 原消息数={}, 压缩后消息数={}, 摘要长度={}",
                    appId, messages.size(), compacted.size(), summary.length());
            return true;
        } catch (Exception e) {
            log.error("上下文摘要压缩失败，保持原上下文不变, appId={}", appId, e);
            return false;
        }
    }

    /**
     * 以 UserMessage 为轮边界，返回保留轮次的起始下标。不足可压缩轮次时返回 -1。
     * 摘要消息本身不计入轮次，否则保留轮数会少算一轮。
     */
    private int findBoundary(List<ChatMessage> messages) {
        List<Integer> turnStarts = new ArrayList<>();
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i) instanceof UserMessage userMessage
                    && !userMessage.singleText().startsWith(SUMMARY_MARKER)) {
                turnStarts.add(i);
            }
        }
        int keepTurns = memoryProperties.getKeepRecentTurns();
        if (turnStarts.size() <= keepTurns) {
            return -1;
        }
        return turnStarts.get(turnStarts.size() - keepTurns);
    }

    private String generateSummary(List<ChatMessage> prefix) {
        String conversation = formatPrefix(prefix);
        if (StrUtil.isBlank(conversation)) {
            return null;
        }
        return aiContextSummaryServiceFactory.createAiContextSummaryService().summarize(conversation);
    }

    private String formatPrefix(List<ChatMessage> prefix) {
        StringBuilder text = new StringBuilder();
        for (ChatMessage message : prefix) {
            if (message instanceof SystemMessage) {
                continue;
            }
            if (message instanceof UserMessage userMessage) {
                text.append("[用户] ").append(userMessage.singleText()).append('\n');
            } else if (message instanceof AiMessage aiMessage) {
                if (aiMessage.hasToolExecutionRequests()) {
                    text.append("[AI 工具调用] ");
                    aiMessage.toolExecutionRequests().forEach(request ->
                            text.append(request.name()).append('(')
                                    .append(truncate(request.arguments(), TOOL_ARGUMENTS_MAX_CHARS)).append(") "));
                    text.append('\n');
                } else if (StrUtil.isNotBlank(aiMessage.text())) {
                    text.append("[AI] ").append(aiMessage.text()).append('\n');
                }
            } else if (message instanceof ToolExecutionResultMessage toolMessage) {
                text.append("[工具结果: ").append(toolMessage.toolName()).append("] ")
                        .append(truncate(toolMessage.text(), TOOL_RESULT_MAX_CHARS)).append('\n');
            }
        }
        return fitInputLimit(text.toString());
    }

    /**
     * 超限时保留头部（旧摘要与早期约束）和尾部，丢弃中间部分。
     */
    private String fitInputLimit(String text) {
        int maxChars = memoryProperties.getMaxSummaryInputChars();
        if (text.length() <= maxChars) {
            return text;
        }
        int headLen = Math.min(HEAD_KEEP_CHARS, maxChars / 5);
        int tailLen = maxChars - headLen;
        return text.substring(0, headLen)
                + "\n...[中间内容省略]...\n"
                + text.substring(text.length() - tailLen);
    }

    private String truncate(String text, int maxChars) {
        if (text == null) {
            return "";
        }
        return text.length() > maxChars ? text.substring(0, maxChars) + "...[截断]" : text;
    }

    private boolean saveSummaryEvent(long appId, CodeGenTypeEnum codeGenType, Long userId,
                                     Long upToId, String summary) {
        ChatEventLog event = ChatEventLog.builder()
                .appId(appId)
                .turnId("compact-" + IdUtil.fastSimpleUUID())
                .seq(0)
                .round(0)
                .codeGenType(codeGenType.getValue())
                .role("system")
                .eventType(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue())
                .content(summary)
                .summaryUpToId(upToId)
                .userId(userId)
                .build();
        return chatEventLogService.saveBatchEvents(List.of(event));
    }
}
