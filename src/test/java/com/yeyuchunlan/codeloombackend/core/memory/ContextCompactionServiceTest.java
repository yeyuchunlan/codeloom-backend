package com.yeyuchunlan.codeloombackend.core.memory;

import com.yeyuchunlan.codeloombackend.ai.AiContextSummaryService;
import com.yeyuchunlan.codeloombackend.ai.AiContextSummaryServiceFactory;
import com.yeyuchunlan.codeloombackend.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.mapper.AppMapper;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.model.enums.CodeGenTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.ChatMemory;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.model.openai.OpenAiTokenCountEstimator;
import dev.langchain4j.store.memory.chat.ChatMemoryStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.util.ReflectionTestUtils.setField;

class ContextCompactionServiceTest {

    private static final String LONG_TEXT = "很长的历史内容".repeat(100);

    private ContextCompactionService service;
    private MemoryProperties properties;
    private ChatEventLogService eventLogService;
    private AppMapper appMapper;
    private AiContextSummaryService summaryService;
    private AiContextSummaryServiceFactory summaryServiceFactory;

    @BeforeEach
    void setUp() {
        properties = new MemoryProperties();
        properties.setMaxTokens(100);
        properties.setCompactTriggerRatio(0.75);
        properties.setKeepRecentTurns(2);
        properties.setMaxSummaryInputChars(100000);

        eventLogService = mock(ChatEventLogService.class);
        appMapper = mock(AppMapper.class);
        summaryService = mock(AiContextSummaryService.class);
        summaryServiceFactory = mock(AiContextSummaryServiceFactory.class);
        when(summaryServiceFactory.createAiContextSummaryService()).thenReturn(summaryService);

        service = new ContextCompactionService();
        setField(service, "memoryProperties", properties);
        setField(service, "chatEventLogService", eventLogService);
        setField(service, "appMapper", appMapper);
        setField(service, "aiContextSummaryServiceFactory", summaryServiceFactory);
        setField(service, "tokenCountEstimator",
                new ThinkingAwareTokenCountEstimator(new OpenAiTokenCountEstimator("gpt-4o")));
    }

    @Test
    void compressesOldPrefixAndKeepsRecentTurns() {
        List<ChatMessage> messages = new ArrayList<>(List.of(
                SystemMessage.from("system"),
                UserMessage.from("第一轮需求"), AiMessage.from(LONG_TEXT),
                UserMessage.from("第二轮需求"), AiMessage.from("短回复"),
                UserMessage.from("第三轮需求"), AiMessage.from("短回复")));
        ChatMemory memory = memoryWith(messages);
        mockBackend("摘要内容");

        boolean compacted = service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML);

        assertTrue(compacted);
        List<ChatMessage> after = memory.messages();
        assertEquals(6, after.size());
        assertInstanceOf(SystemMessage.class, after.get(0));
        UserMessage summary = assertInstanceOf(UserMessage.class, after.get(1));
        assertTrue(summary.singleText().startsWith(ContextCompactionService.SUMMARY_MARKER));
        assertTrue(summary.singleText().contains("摘要内容"));
        assertEquals("第二轮需求", ((UserMessage) after.get(2)).singleText());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<ChatEventLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(eventLogService).saveBatchEvents(captor.capture());
        ChatEventLog event = captor.getValue().get(0);
        assertEquals(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue(), event.getEventType());
        assertEquals(999L, event.getSummaryUpToId());
        assertEquals(7L, event.getUserId());
        assertEquals(1L, event.getAppId());
    }

    @Test
    void keepsRecentToolRoundIntact() {
        properties.setKeepRecentTurns(1);
        ToolExecutionRequest request = ToolExecutionRequest.builder()
                .id("t1").name("readFile")
                .arguments("{\"relativeFilePath\":\"src/App.vue\"}").build();
        List<ChatMessage> messages = new ArrayList<>(List.of(
                UserMessage.from("看看文件"),
                AiMessage.builder().text("").toolExecutionRequests(List.of(request)).build(),
                ToolExecutionResultMessage.from("t1", "readFile", LONG_TEXT),
                UserMessage.from("继续修改"),
                AiMessage.from("修改完成")));
        ChatMemory memory = memoryWith(messages);
        mockBackend("摘要内容");

        boolean compacted = service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML);

        assertTrue(compacted);
        List<ChatMessage> after = memory.messages();
        assertEquals(3, after.size());
        assertInstanceOf(UserMessage.class, after.get(1));
        assertEquals("继续修改", ((UserMessage) after.get(1)).singleText());
        assertEquals("修改完成", ((AiMessage) after.get(2)).text());
        assertTrue(after.stream().noneMatch(ToolExecutionResultMessage.class::isInstance));
    }

    @Test
    void doesNotTriggerBelowThreshold() {
        List<ChatMessage> messages = new ArrayList<>(List.of(
                UserMessage.from("你好"), AiMessage.from("你好"),
                UserMessage.from("再问"), AiMessage.from("好的"),
                UserMessage.from("继续"), AiMessage.from("完成")));
        ChatMemory memory = memoryWith(messages);

        assertFalse(service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML));
        assertEquals(6, memory.messages().size());
        verify(eventLogService, never()).saveBatchEvents(anyList());
    }

    @Test
    void skipsWhenTurnsNotExceedKeepRecentTurns() {
        List<ChatMessage> messages = new ArrayList<>(List.of(
                UserMessage.from("第一轮"), AiMessage.from(LONG_TEXT),
                UserMessage.from("第二轮"), AiMessage.from(LONG_TEXT)));
        ChatMemory memory = memoryWith(messages);

        assertFalse(service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML));
        assertEquals(4, memory.messages().size());
        verify(eventLogService, never()).saveBatchEvents(anyList());
    }

    @Test
    void keepsContextWhenSummaryFails() {
        List<ChatMessage> messages = new ArrayList<>(List.of(
                SystemMessage.from("system"),
                UserMessage.from("第一轮需求"), AiMessage.from(LONG_TEXT),
                UserMessage.from("第二轮需求"), AiMessage.from("短回复"),
                UserMessage.from("第三轮需求"), AiMessage.from("短回复")));
        ChatMemory memory = memoryWith(messages);
        when(summaryService.summarize(anyString())).thenThrow(new RuntimeException("boom"));

        boolean compacted = service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML);

        assertFalse(compacted);
        assertEquals(7, memory.messages().size());
        verify(eventLogService, never()).saveBatchEvents(anyList());
    }

    @Test
    void doesNotCountSummaryMessageAsTurn() {
        properties.setKeepRecentTurns(3);
        List<ChatMessage> messages = new ArrayList<>(List.of(
                SystemMessage.from("system"),
                UserMessage.from(ContextCompactionService.SUMMARY_MARKER + "\n\n旧摘要"),
                UserMessage.from("第一轮"), AiMessage.from(LONG_TEXT),
                UserMessage.from("第二轮"), AiMessage.from("短回复"),
                UserMessage.from("第三轮"), AiMessage.from("短回复")));
        ChatMemory memory = memoryWith(messages);

        assertFalse(service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML));
        assertEquals(8, memory.messages().size());
        verify(eventLogService, never()).saveBatchEvents(anyList());
    }

    @Test
    void keepsConfiguredRecentTurnsWhenSummaryPresent() {
        properties.setKeepRecentTurns(3);
        List<ChatMessage> messages = new ArrayList<>(List.of(
                SystemMessage.from("system"),
                UserMessage.from(ContextCompactionService.SUMMARY_MARKER + "\n\n旧摘要"),
                UserMessage.from("第一轮"), AiMessage.from(LONG_TEXT),
                UserMessage.from("第二轮"), AiMessage.from("短回复"),
                UserMessage.from("第三轮"), AiMessage.from("短回复"),
                UserMessage.from("第四轮"), AiMessage.from("短回复")));
        ChatMemory memory = memoryWith(messages);
        mockBackend("新摘要");

        boolean compacted = service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML);

        assertTrue(compacted);
        List<ChatMessage> after = memory.messages();
        assertEquals(8, after.size());
        assertInstanceOf(SystemMessage.class, after.get(0));
        assertTrue(((UserMessage) after.get(1)).singleText().contains("新摘要"));
        assertEquals("第二轮", ((UserMessage) after.get(2)).singleText());
        assertEquals("第四轮", ((UserMessage) after.get(6)).singleText());
    }

    @Test
    void countsThinkingTowardTrigger() {
        properties.setKeepRecentTurns(1);
        List<ChatMessage> messages = new ArrayList<>(List.of(
                UserMessage.from("第一轮"),
                AiMessage.builder().text("短回复").thinking(LONG_TEXT).build(),
                UserMessage.from("第二轮"), AiMessage.from("短回复")));
        ChatMemory memory = memoryWith(messages);
        mockBackend("摘要内容");

        boolean compacted = service.compactIfNeeded(memory, 1L, CodeGenTypeEnum.HTML);

        assertTrue(compacted);
        assertEquals(3, memory.messages().size());
        assertEquals("第二轮", ((UserMessage) memory.messages().get(1)).singleText());
    }

    private void mockBackend(String summary) {
        when(appMapper.selectOneById(1L)).thenReturn(App.builder().id(1L).userId(7L).build());
        when(eventLogService.getLatestEventId(1L)).thenReturn(999L);
        when(eventLogService.saveBatchEvents(anyList())).thenReturn(true);
        when(summaryService.summarize(anyString())).thenReturn(summary);
    }

    private ChatMemory memoryWith(List<ChatMessage> messages) {
        MessageWindowChatMemory memory = MessageWindowChatMemory.builder()
                .id(1L)
                .chatMemoryStore(new InMemoryStore())
                .maxMessages(100)
                .build();
        memory.set(messages);
        return memory;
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
