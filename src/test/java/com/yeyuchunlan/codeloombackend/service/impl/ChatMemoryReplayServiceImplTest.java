package com.yeyuchunlan.codeloombackend.service.impl;

import com.yeyuchunlan.codeloombackend.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.core.memory.ContextCompactionService;
import com.yeyuchunlan.codeloombackend.core.memory.ThinkingAwareTokenCountEstimator;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiTokenCountEstimator;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatMemoryReplayServiceImplTest {

    private ChatEventLogService eventLogService;
    private ChatMemoryReplayServiceImpl service;
    private MemoryProperties properties;
    private MessageWindowChatMemory memory;

    @BeforeEach
    void setUp() {
        eventLogService = mock(ChatEventLogService.class);
        properties = new MemoryProperties();
        properties.setMaxTokens(300000);
        service = new ChatMemoryReplayServiceImpl();
        ReflectionTestUtils.setField(service, "chatEventLogService", eventLogService);
        ReflectionTestUtils.setField(service, "memoryProperties", properties);
        ReflectionTestUtils.setField(service, "tokenCountEstimator",
                new ThinkingAwareTokenCountEstimator(new OpenAiTokenCountEstimator("gpt-4o")));
        memory = MessageWindowChatMemory.builder()
                .id(1L)
                .chatMemoryStore(new InMemoryStore())
                .maxMessages(1000)
                .build();
    }

    @Test
    void replaysSummaryPlusIncrement() {
        when(eventLogService.getLatestSummary(1L)).thenReturn(summary(100L, "旧摘要", 50L));
        when(eventLogService.listForReplayDesc(1L, 50L, null, 100)).thenReturn(List.of(
                event(52L, ChatEventTypeEnum.ASSISTANT_FINAL, "好的"),
                event(51L, ChatEventTypeEnum.USER_MESSAGE, "新需求")));

        int rebuilt = service.rebuild(1L, memory, 3000);

        assertEquals(3, rebuilt);
        List<ChatMessage> messages = memory.messages();
        UserMessage summaryMessage = (UserMessage) messages.get(0);
        assertTrue(summaryMessage.singleText().startsWith(ContextCompactionService.SUMMARY_MARKER));
        assertTrue(summaryMessage.singleText().contains("旧摘要"));
        assertEquals("新需求", ((UserMessage) messages.get(1)).singleText());
        assertEquals("好的", ((AiMessage) messages.get(2)).text());
    }

    @Test
    void replaysSummaryOnlyWhenNoNewEvents() {
        when(eventLogService.getLatestSummary(1L)).thenReturn(summary(100L, "旧摘要", 50L));
        when(eventLogService.listForReplayDesc(1L, 50L, null, 100)).thenReturn(List.of());

        int rebuilt = service.rebuild(1L, memory, 3000);

        assertEquals(1, rebuilt);
        assertTrue(((UserMessage) memory.messages().get(0)).singleText()
                .contains(ContextCompactionService.SUMMARY_MARKER));
    }

    @Test
    void replaysRecentEventsWithoutSummary() {
        when(eventLogService.getLatestSummary(1L)).thenReturn(null);
        when(eventLogService.listForReplayDesc(1L, null, null, 100)).thenReturn(List.of(
                event(2L, ChatEventTypeEnum.ASSISTANT_FINAL, "答复"),
                event(1L, ChatEventTypeEnum.USER_MESSAGE, "旧需求")));

        int rebuilt = service.rebuild(1L, memory, 3000);

        assertEquals(2, rebuilt);
        assertEquals("旧需求", ((UserMessage) memory.messages().get(0)).singleText());
        assertEquals("答复", ((AiMessage) memory.messages().get(1)).text());
    }

    @Test
    void returnsZeroWhenNoEvents() {
        when(eventLogService.getLatestSummary(1L)).thenReturn(null);
        when(eventLogService.listForReplayDesc(1L, null, null, 100)).thenReturn(List.of());

        assertEquals(0, service.rebuild(1L, memory, 3000));
    }

    @Test
    void stopsLoadingWhenTokenBudgetReached() {
        properties.setMaxTokens(1);
        when(eventLogService.getLatestSummary(1L)).thenReturn(null);
        when(eventLogService.listForReplayDesc(1L, null, null, 100)).thenReturn(List.of(
                event(3L, ChatEventTypeEnum.USER_MESSAGE, "第三轮"),
                event(2L, ChatEventTypeEnum.ASSISTANT_FINAL, "答复"),
                event(1L, ChatEventTypeEnum.USER_MESSAGE, "第一轮")));

        int rebuilt = service.rebuild(1L, memory, 3000);

        assertEquals(1, rebuilt);
        assertEquals("第三轮", ((UserMessage) memory.messages().get(0)).singleText());
    }

    @Test
    void pagesBackwardsWithCursorUntilBudgetOrEnd() {
        List<ChatEventLog> firstPage = new ArrayList<>();
        for (long id = 200; id >= 101; id--) {
            firstPage.add(event(id, ChatEventTypeEnum.ASSISTANT_FINAL, "r"));
        }
        when(eventLogService.getLatestSummary(1L)).thenReturn(null);
        when(eventLogService.listForReplayDesc(1L, null, null, 100)).thenReturn(firstPage);
        when(eventLogService.listForReplayDesc(1L, null, 101L, 100)).thenReturn(List.of(
                event(100L, ChatEventTypeEnum.USER_MESSAGE, "最早的需求")));

        int rebuilt = service.rebuild(1L, memory, 3000);

        assertEquals(101, rebuilt);
        assertEquals("最早的需求", ((UserMessage) memory.messages().get(0)).singleText());
        verify(eventLogService).listForReplayDesc(1L, null, 101L, 100);
    }

    private ChatEventLog summary(Long id, String content, Long upToId) {
        return ChatEventLog.builder()
                .id(id).appId(1L).turnId("compact-1").seq(0).round(0)
                .codeGenType("HTML").role("system")
                .eventType(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue())
                .content(content).summaryUpToId(upToId).userId(7L).build();
    }

    private ChatEventLog event(Long id, ChatEventTypeEnum type, String content) {
        return ChatEventLog.builder()
                .id(id).appId(1L).turnId("t").seq(0).round(0)
                .codeGenType("HTML").role("user").eventType(type.getValue())
                .content(content).userId(7L).build();
    }

    private static class InMemoryStore implements ChatMemoryStore {

        private final Map<Object, List<ChatMessage>> messages = new HashMap<>();

        @Override
        public List<ChatMessage> getMessages(Object memoryId) {
            return messages.get(memoryId);
        }

        @Override
        public void updateMessages(Object memoryId, List<ChatMessage> value) {
            messages.put(memoryId, value);
        }

        @Override
        public void deleteMessages(Object memoryId) {
            messages.remove(memoryId);
        }
    }
}
