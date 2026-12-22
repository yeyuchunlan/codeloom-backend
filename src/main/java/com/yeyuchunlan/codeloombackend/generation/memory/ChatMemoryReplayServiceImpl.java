package com.yeyuchunlan.codeloombackend.generation.memory;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.generation.message.ToolRoundMessage;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.generation.memory.ContextCompactionService;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import com.yeyuchunlan.codeloombackend.generation.memory.ChatMemoryReplayService;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.model.TokenCountEstimator;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 基于 chat_event_log 的 memory 回放实现。
 */
@Service
@Slf4j
public class ChatMemoryReplayServiceImpl implements ChatMemoryReplayService {

    /**
     * 回放分页大小
     */
    private static final int PAGE_SIZE = 100;

    @Resource
    private ChatEventLogService chatEventLogService;

    @Resource
    private MemoryProperties memoryProperties;

    @Resource
    private TokenCountEstimator tokenCountEstimator;

    @Resource
    private ToolResultMicroCompactor toolResultMicroCompactor;

    @Override
    public int rebuild(long appId, ChatMemory chatMemory, int maxEvents) {
        try {
            ChatEventLog summary = chatEventLogService.getLatestSummary(appId);
            List<ChatMessage> summaryMessages = new ArrayList<>();
            Long afterId = null;
            if (summary != null && StrUtil.isNotBlank(summary.getContent())) {
                String summaryText = ContextCompactionService.SUMMARY_MARKER + "\n\n" + summary.getContent();
                summaryMessages.add(UserMessage.from(summaryText));
                afterId = summary.getSummaryUpToId() == null
                        ? summary.getId() : summary.getSummaryUpToId();
            }
            ReplayTurns replayTurns = loadTurnsWithinBudget(appId, afterId, maxEvents, summaryMessages);
            List<ChatMessage> messages = assembleMessages(summaryMessages, replayTurns.newestFirstTurns());
            messages = toolResultMicroCompactor.compactIfNeeded(messages);
            if (messages.isEmpty()) {
                return 0;
            }
            chatMemory.set(messages);
            log.info("记忆回放完成, appId={}, 含摘要={}, events={}, turns={}, messages={}",
                    appId, summary != null, replayTurns.eventCount(), replayTurns.newestFirstTurns().size(),
                    messages.size());
            return messages.size();
        } catch (Exception e) {
            log.error("记忆回放失败, appId={}", appId, e);
            return 0;
        }
    }

    /**
     * 从最新事件往回按完整轮次装载；超出预算时先微压缩，仍超出则丢弃最旧轮次。
     */
    private ReplayTurns loadTurnsWithinBudget(long appId, Long afterId, int maxEvents,
                                             List<ChatMessage> summaryMessages) {
        List<List<ChatMessage>> newestFirstTurns = new ArrayList<>();
        List<ChatEventLog> pendingReverse = new ArrayList<>();
        Long beforeId = null;
        int loadedEvents = 0;
        int acceptedEvents = 0;
        boolean budgetExceeded = false;
        while (!budgetExceeded && loadedEvents < maxEvents) {
            int pageSize = Math.min(PAGE_SIZE, maxEvents - loadedEvents);
            List<ChatEventLog> page = chatEventLogService.listForReplayDesc(appId, afterId, beforeId, pageSize);
            if (page.isEmpty()) {
                break;
            }
            for (ChatEventLog event : page) {
                loadedEvents++;
                pendingReverse.add(event);
                if (!ChatEventTypeEnum.USER_MESSAGE.getValue().equals(event.getEventType())) {
                    continue;
                }
                List<ChatEventLog> turnEvents = new ArrayList<>(pendingReverse);
                Collections.reverse(turnEvents);
                pendingReverse.clear();
                List<ChatMessage> turnMessages = toMessages(turnEvents);
                if (turnMessages.isEmpty()) {
                    continue;
                }
                newestFirstTurns.add(turnMessages);
                List<ChatMessage> candidate = assembleMessages(summaryMessages, newestFirstTurns);
                candidate = toolResultMicroCompactor.compactIfNeeded(candidate);
                if (estimateTokens(candidate) > memoryProperties.getMaxTokens()) {
                    newestFirstTurns.remove(newestFirstTurns.size() - 1);
                    budgetExceeded = true;
                    break;
                }
                acceptedEvents += turnEvents.size();
            }
            beforeId = page.get(page.size() - 1).getId();
            if (page.size() < pageSize) {
                break;
            }
        }
        return new ReplayTurns(newestFirstTurns, acceptedEvents);
    }

    private List<ChatMessage> assembleMessages(List<ChatMessage> summaryMessages,
                                                List<List<ChatMessage>> newestFirstTurns) {
        List<ChatMessage> messages = new ArrayList<>(summaryMessages);
        for (int i = newestFirstTurns.size() - 1; i >= 0; i--) {
            messages.addAll(newestFirstTurns.get(i));
        }
        return messages;
    }

    private int estimateTokens(List<ChatMessage> messages) {
        return tokenCountEstimator.estimateTokenCountInMessages(messages);
    }

    /**
     * 按轮分组重建消息：含 ERROR 的轮整轮跳过；工具轮按 toolCallId 配对，缺结果则整轮丢弃。
     */
    private List<ChatMessage> toMessages(List<ChatEventLog> events) {
        List<ChatMessage> messages = new ArrayList<>();
        List<ChatEventLog> turn = new ArrayList<>();
        for (ChatEventLog event : events) {
            if (ChatEventTypeEnum.USER_MESSAGE.getValue().equals(event.getEventType()) && !turn.isEmpty()) {
                appendTurn(messages, turn);
                turn = new ArrayList<>();
            }
            turn.add(event);
        }
        if (!turn.isEmpty()) {
            appendTurn(messages, turn);
        }
        return messages;
    }

    private void appendTurn(List<ChatMessage> messages, List<ChatEventLog> turn) {
        boolean failed = turn.stream()
                .anyMatch(event -> ChatEventTypeEnum.ERROR.getValue().equals(event.getEventType()));
        if (failed) {
            return;
        }
        for (int i = 0; i < turn.size(); i++) {
            ChatEventLog event = turn.get(i);
            String eventType = event.getEventType();
            if (ChatEventTypeEnum.USER_MESSAGE.getValue().equals(eventType)) {
                if (StrUtil.isNotBlank(event.getContent())) {
                    messages.add(UserMessage.from(event.getContent()));
                }
            } else if (ChatEventTypeEnum.ASSISTANT_TOOL_ROUND.getValue().equals(eventType)) {
                i = appendToolRound(messages, turn, i);
            } else if (ChatEventTypeEnum.ASSISTANT_FINAL.getValue().equals(eventType)) {
                if (event.getContent() != null) {
                    AiMessage.Builder builder = AiMessage.builder().text(event.getContent());
                    if (StrUtil.isNotBlank(event.getReasoningContent())) {
                        builder.thinking(event.getReasoningContent());
                    }
                    messages.add(builder.build());
                }
            }
            // TOOL_RESULT 孤立 / ERROR：跳过
        }
    }

    /**
     * 处理一条工具轮事件及其后续结果，返回最后一个被消费的事件下标。
     */
    private int appendToolRound(List<ChatMessage> messages, List<ChatEventLog> turn, int roundIndex) {
        List<ToolRoundMessage.ToolCallItem> calls = parseToolCalls(turn.get(roundIndex).getToolCalls());
        int next = roundIndex + 1;
        Map<String, ChatEventLog> resultsById = new HashMap<>();
        while (next < turn.size()
                && ChatEventTypeEnum.TOOL_RESULT.getValue().equals(turn.get(next).getEventType())) {
            ChatEventLog resultEvent = turn.get(next);
            if (resultEvent.getToolCallId() != null) {
                resultsById.put(resultEvent.getToolCallId(), resultEvent);
            }
            next++;
        }
        if (calls.isEmpty()) {
            return next - 1;
        }
        boolean complete = calls.stream().allMatch(call -> resultsById.containsKey(call.getId()));
        if (!complete) {
            log.debug("回放丢弃未应答完整的工具轮, turnId={}, round={}",
                    turn.get(roundIndex).getTurnId(), turn.get(roundIndex).getRound());
            return next - 1;
        }
        List<ToolExecutionRequest> requests = calls.stream()
                .map(call -> ToolExecutionRequest.builder()
                        .id(call.getId())
                        .name(call.getName())
                        .arguments(StrUtil.nullToEmpty(call.getArguments()))
                        .build())
                .toList();
        messages.add(AiMessage.builder()
                .text(turn.get(roundIndex).getContent())
                .thinking(turn.get(roundIndex).getReasoningContent())
                .toolExecutionRequests(requests)
                .build());
        for (ToolExecutionRequest request : requests) {
            ChatEventLog resultEvent = resultsById.get(request.id());
            messages.add(ToolExecutionResultMessage.from(
                    request.id(), request.name(), StrUtil.nullToEmpty(resultEvent.getToolResult())));
        }
        return next - 1;
    }

    private List<ToolRoundMessage.ToolCallItem> parseToolCalls(String toolCallsJson) {
        if (StrUtil.isBlank(toolCallsJson)) {
            return List.of();
        }
        return JSONUtil.parseArray(toolCallsJson).toList(ToolRoundMessage.ToolCallItem.class);
    }

    private record ReplayTurns(List<List<ChatMessage>> newestFirstTurns, int eventCount) {
    }
}
