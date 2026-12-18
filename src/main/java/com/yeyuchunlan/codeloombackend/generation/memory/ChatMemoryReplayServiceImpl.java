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

    @Override
    public int rebuild(long appId, ChatMemory chatMemory, int maxEvents) {
        try {
            ChatEventLog summary = chatEventLogService.getLatestSummary(appId);
            List<ChatMessage> messages = new ArrayList<>();
            Long afterId = null;
            int budget = memoryProperties.getMaxTokens();
            if (summary != null && StrUtil.isNotBlank(summary.getContent())) {
                // 有摘要：摘要占用的预算先扣掉，其余留给边界后的增量
                String summaryText = ContextCompactionService.SUMMARY_MARKER + "\n\n" + summary.getContent();
                messages.add(UserMessage.from(summaryText));
                budget -= tokenCountEstimator.estimateTokenCountInText(summaryText);
                afterId = summary.getSummaryUpToId() == null
                        ? summary.getId() : summary.getSummaryUpToId();
            }
            List<ChatEventLog> events = loadWithinBudget(appId, afterId, maxEvents, budget);
            int start = events.isEmpty() ? -1 : findFirstUserMessage(events);
            if (start >= 0) {
                messages.addAll(toMessages(events.subList(start, events.size())));
            }
            if (messages.isEmpty()) {
                return 0;
            }
            chatMemory.set(messages);
            log.info("记忆回放完成, appId={}, 含摘要={}, events={}, messages={}",
                    appId, summary != null, start < 0 ? 0 : events.size() - start, messages.size());
            return messages.size();
        } catch (Exception e) {
            log.error("记忆回放失败, appId={}", appId, e);
            return 0;
        }
    }

    /**
     * 从最新事件往回分页累加，直到达到 token 预算或条数硬上限，再反转为正序。
     * 与滑窗同口径，避免按条数截断导致轻会话提前丢历史。
     */
    private List<ChatEventLog> loadWithinBudget(long appId, Long afterId, int maxEvents, int budget) {
        List<ChatEventLog> newestFirst = new ArrayList<>();
        Long beforeId = null;
        int tokens = 0;
        while (newestFirst.size() < maxEvents) {
            int pageSize = Math.min(PAGE_SIZE, maxEvents - newestFirst.size());
            List<ChatEventLog> page = chatEventLogService.listForReplayDesc(appId, afterId, beforeId, pageSize);
            if (page.isEmpty()) {
                break;
            }
            for (ChatEventLog event : page) {
                newestFirst.add(event);
                tokens += estimateTokens(event);
                if (tokens >= budget) {
                    break;
                }
            }
            beforeId = page.get(page.size() - 1).getId();
            if (tokens >= budget || page.size() < pageSize) {
                break;
            }
        }
        Collections.reverse(newestFirst);
        return newestFirst;
    }

    private int estimateTokens(ChatEventLog event) {
        return tokenCountEstimator.estimateTokenCountInText(StrUtil.nullToEmpty(event.getContent()))
                + tokenCountEstimator.estimateTokenCountInText(StrUtil.nullToEmpty(event.getReasoningContent()))
                + tokenCountEstimator.estimateTokenCountInText(StrUtil.nullToEmpty(event.getToolCalls()))
                + tokenCountEstimator.estimateTokenCountInText(StrUtil.nullToEmpty(event.getToolResult()));
    }

    private int findFirstUserMessage(List<ChatEventLog> events) {
        for (int i = 0; i < events.size(); i++) {
            if (ChatEventTypeEnum.USER_MESSAGE.getValue().equals(events.get(i).getEventType())) {
                return i;
            }
        }
        return -1;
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
}
