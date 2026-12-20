package com.yeyuchunlan.codeloombackend.generation.memory;

import com.yeyuchunlan.codeloombackend.generation.api.AiContextSummaryService;
import com.yeyuchunlan.codeloombackend.generation.config.MemoryProperties;
import com.yeyuchunlan.codeloombackend.generation.factory.AiContextSummaryServiceFactory;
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
import dev.langchain4j.model.TokenCountEstimator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ContextCompactionServiceTest {

    private ContextCompactionService service;
    private MemoryProperties properties;
    private ChatEventLogService eventService;
    private AppMapper appMapper;
    private TokenCountEstimator estimator;
    private AiContextSummaryService summaryService;
    private AiContextSummaryServiceFactory summaryFactory;
    private ChatMemory chatMemory;

    @BeforeEach
    void setUp() {
        service = new ContextCompactionService();
        properties = new MemoryProperties();
        properties.setCompactEnabled(true);
        properties.setMaxTokens(1000);
        properties.setCompactTriggerRatio(0.8);
        properties.setKeepRecentTurns(2);
        properties.setMaxSummaryInputChars(350000);

        eventService = mock(ChatEventLogService.class);
        appMapper = mock(AppMapper.class);
        estimator = mock(TokenCountEstimator.class);
        summaryService = mock(AiContextSummaryService.class);
        summaryFactory = mock(AiContextSummaryServiceFactory.class);
        chatMemory = mock(ChatMemory.class);
        when(summaryFactory.createAiContextSummaryService()).thenReturn(summaryService);

        ReflectionTestUtils.setField(service, "memoryProperties", properties);
        ReflectionTestUtils.setField(service, "chatEventLogService", eventService);
        ReflectionTestUtils.setField(service, "appMapper", appMapper);
        ReflectionTestUtils.setField(service, "tokenCountEstimator", estimator);
        ReflectionTestUtils.setField(service, "aiContextSummaryServiceFactory", summaryFactory);
    }

    private static List<ChatMessage> threeTurns() {
        return new ArrayList<>(List.of(
                UserMessage.from("u1"), AiMessage.from("a1"),
                UserMessage.from("u2"), AiMessage.from("a2"),
                UserMessage.from("u3"), AiMessage.from("a3")));
    }

    @Test
    void 压缩未开启_返回false() {
        properties.setCompactEnabled(false);
        when(chatMemory.messages()).thenReturn(threeTurns());

        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();
        verify(estimator, never()).estimateTokenCountInMessages(any());
    }

    @Test
    void 消息为空_返回false() {
        when(chatMemory.messages()).thenReturn(null);
        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();

        when(chatMemory.messages()).thenReturn(List.of());
        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();
        verify(estimator, never()).estimateTokenCountInMessages(any());
    }

    @Test
    void 估算未超过触发阈值_返回false() {
        List<ChatMessage> messages = threeTurns();
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(800);

        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();
        verify(summaryFactory, never()).createAiContextSummaryService();
    }

    @Test
    void 可压缩轮次不足_返回false() {
        List<ChatMessage> messages = List.of(
                UserMessage.from("u1"), AiMessage.from("a1"),
                UserMessage.from("u2"), AiMessage.from("a2"));
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);

        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();
        verify(summaryService, never()).summarize(any());
    }

    @Test
    void 已含摘要标记的用户消息_不计入可压缩轮次() {
        List<ChatMessage> messages = List.of(
                UserMessage.from(ContextCompactionService.SUMMARY_MARKER + "\n\nold"),
                UserMessage.from("u1"), AiMessage.from("a1"),
                UserMessage.from("u2"), AiMessage.from("a2"));
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);

        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();
        verify(summaryService, never()).summarize(any());
    }

    @Test
    void 摘要为空_返回false且不改上下文() {
        List<ChatMessage> messages = threeTurns();
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("   ");

        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();
        verify(chatMemory, never()).set(any(Iterable.class));
        verify(eventService, never()).saveBatchEvents(anyList());
    }

    @Test
    void 摘要生成异常_返回false且不改上下文() {
        List<ChatMessage> messages = threeTurns();
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenThrow(new RuntimeException("model down"));

        assertThat(service.compactIfNeeded(chatMemory, 1L, CodeGenTypeEnum.HTML)).isFalse();
        verify(chatMemory, never()).set(any(Iterable.class));
        verify(eventService, never()).saveBatchEvents(anyList());
    }

    @Test
    void 应用信息缺失_跳过压缩() {
        List<ChatMessage> messages = threeTurns();
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("summary");
        when(appMapper.selectOneById(9L)).thenReturn(null);

        assertThat(service.compactIfNeeded(chatMemory, 9L, CodeGenTypeEnum.HTML)).isFalse();
        verify(chatMemory, never()).set(any(Iterable.class));
        verify(eventService, never()).saveBatchEvents(anyList());
    }

    @Test
    void 应用用户为空_跳过压缩() {
        List<ChatMessage> messages = threeTurns();
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("summary");
        when(appMapper.selectOneById(9L)).thenReturn(App.builder().id(9L).build());

        assertThat(service.compactIfNeeded(chatMemory, 9L, CodeGenTypeEnum.HTML)).isFalse();
        verify(eventService, never()).saveBatchEvents(anyList());
    }

    @Test
    void 无最新事件ID_跳过压缩() {
        List<ChatMessage> messages = threeTurns();
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("summary");
        when(appMapper.selectOneById(9L)).thenReturn(App.builder().id(9L).userId(7L).build());
        when(eventService.getLatestEventId(9L)).thenReturn(null);

        assertThat(service.compactIfNeeded(chatMemory, 9L, CodeGenTypeEnum.HTML)).isFalse();
        verify(eventService, never()).saveBatchEvents(anyList());
    }

    @Test
    void 摘要事件保存失败_返回false且不改上下文() {
        List<ChatMessage> messages = threeTurns();
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("summary");
        when(appMapper.selectOneById(9L)).thenReturn(App.builder().id(9L).userId(7L).build());
        when(eventService.getLatestEventId(9L)).thenReturn(100L);
        when(eventService.saveBatchEvents(anyList())).thenReturn(false);

        assertThat(service.compactIfNeeded(chatMemory, 9L, CodeGenTypeEnum.HTML)).isFalse();
        verify(chatMemory, never()).set(any(Iterable.class));
    }

    @Test
    @SuppressWarnings("unchecked")
    void 压缩成功_保留系统消息与最近轮次并写入摘要事件() {
        SystemMessage system = SystemMessage.from("sys");
        List<ChatMessage> messages = new ArrayList<>(List.of(
                system,
                UserMessage.from("u1"), AiMessage.from("a1"),
                UserMessage.from("u2"), AiMessage.from("a2"),
                UserMessage.from("u3"), AiMessage.from("a3")));
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("摘要正文");
        when(appMapper.selectOneById(9L)).thenReturn(App.builder().id(9L).userId(7L).build());
        when(eventService.getLatestEventId(9L)).thenReturn(100L);
        when(eventService.saveBatchEvents(anyList())).thenReturn(true);

        boolean compacted = service.compactIfNeeded(chatMemory, 9L, CodeGenTypeEnum.HTML);

        assertThat(compacted).isTrue();
        ArgumentCaptor<Iterable<ChatMessage>> memoryCaptor = ArgumentCaptor.forClass(Iterable.class);
        verify(chatMemory).set(memoryCaptor.capture());
        List<ChatMessage> newMessages = new ArrayList<>();
        memoryCaptor.getValue().forEach(newMessages::add);
        assertThat(newMessages).hasSize(6);
        assertThat(newMessages.get(0)).isEqualTo(system);
        assertThat(newMessages.get(1)).isInstanceOf(UserMessage.class);
        assertThat(((UserMessage) newMessages.get(1)).singleText())
                .isEqualTo(ContextCompactionService.SUMMARY_MARKER + "\n\n摘要正文");
        assertThat(newMessages.subList(2, 6)).containsExactly(
                messages.get(3), messages.get(4), messages.get(5), messages.get(6));

        ArgumentCaptor<List<ChatEventLog>> eventCaptor = ArgumentCaptor.forClass(List.class);
        verify(eventService).saveBatchEvents(eventCaptor.capture());
        List<ChatEventLog> events = eventCaptor.getValue();
        assertThat(events).hasSize(1);
        ChatEventLog event = events.get(0);
        assertThat(event.getAppId()).isEqualTo(9L);
        assertThat(event.getTurnId()).startsWith("compact-");
        assertThat(event.getSeq()).isZero();
        assertThat(event.getRound()).isZero();
        assertThat(event.getCodeGenType()).isEqualTo("html");
        assertThat(event.getRole()).isEqualTo("system");
        assertThat(event.getEventType()).isEqualTo(ChatEventTypeEnum.CONTEXT_SUMMARY.getValue());
        assertThat(event.getContent()).isEqualTo("摘要正文");
        assertThat(event.getSummaryUpToId()).isEqualTo(100L);
        assertThat(event.getUserId()).isEqualTo(7L);
    }

    @Test
    void 摘要输入格式化_包含各类消息并截断工具参数与结果() {
        properties.setKeepRecentTurns(1);
        String longArgs = "a".repeat(250);
        String longResult = "r".repeat(600);
        List<ChatMessage> messages = new ArrayList<>(List.of(
                SystemMessage.from("系统提示"),
                UserMessage.from("用户需求"),
                AiMessage.from(List.of(ToolExecutionRequest.builder()
                        .id("c1").name("readFile").arguments(longArgs).build())),
                ToolExecutionResultMessage.from("c1", "readFile", longResult),
                AiMessage.from("模型回复"),
                UserMessage.from("下一轮"),
                AiMessage.from("下一轮回复")));
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("s");
        when(appMapper.selectOneById(9L)).thenReturn(App.builder().id(9L).userId(7L).build());
        when(eventService.getLatestEventId(9L)).thenReturn(100L);
        when(eventService.saveBatchEvents(anyList())).thenReturn(true);

        service.compactIfNeeded(chatMemory, 9L, CodeGenTypeEnum.HTML);

        ArgumentCaptor<String> conversationCaptor = ArgumentCaptor.forClass(String.class);
        verify(summaryService).summarize(conversationCaptor.capture());
        String conversation = conversationCaptor.getValue();
        assertThat(conversation)
                .contains("[用户] 用户需求")
                .contains("[AI 工具调用] readFile(" + "a".repeat(200) + "...[截断])")
                .contains("[工具结果: readFile] " + "r".repeat(500) + "...[截断]")
                .contains("[AI] 模型回复")
                .doesNotContain("系统提示")
                .doesNotContain("下一轮");
    }

    @Test
    void 摘要输入超限_保留头尾并省略中间() {
        properties.setKeepRecentTurns(1);
        properties.setMaxSummaryInputChars(200);
        List<ChatMessage> messages = new ArrayList<>(List.of(
                UserMessage.from("H".repeat(300)),
                AiMessage.from("a1"),
                UserMessage.from("u2"),
                AiMessage.from("a2")));
        when(chatMemory.messages()).thenReturn(messages);
        when(estimator.estimateTokenCountInMessages(messages)).thenReturn(900);
        when(summaryService.summarize(any())).thenReturn("s");
        when(appMapper.selectOneById(9L)).thenReturn(App.builder().id(9L).userId(7L).build());
        when(eventService.getLatestEventId(9L)).thenReturn(100L);
        when(eventService.saveBatchEvents(anyList())).thenReturn(true);

        service.compactIfNeeded(chatMemory, 9L, CodeGenTypeEnum.HTML);

        ArgumentCaptor<String> conversationCaptor = ArgumentCaptor.forClass(String.class);
        verify(summaryService).summarize(conversationCaptor.capture());
        String conversation = conversationCaptor.getValue();
        assertThat(conversation).contains("...[中间内容省略]...");
        assertThat(conversation.length())
                .isEqualTo(40 + "\n...[中间内容省略]...\n".length() + 160);
    }
}
