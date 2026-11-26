package com.yeyuchunlan.codeloombackend.core.handler;

import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import com.yeyuchunlan.codeloombackend.ai.model.message.AiResponseMessage;
import com.yeyuchunlan.codeloombackend.ai.model.message.StreamMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.ai.model.message.ThinkingMessage;
import com.yeyuchunlan.codeloombackend.ai.tools.FileReadTool;
import com.yeyuchunlan.codeloombackend.ai.tools.FileWriteTool;
import com.yeyuchunlan.codeloombackend.ai.tools.ToolManager;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.ChatHistoryMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class JsonMessageStreamHandlerTest {

    private static final long APP_ID = 1L;

    private static final long USER_ID = 2L;

    private JsonMessageStreamHandler handler;

    private ChatHistoryService chatHistoryService;

    private User user;

    @BeforeEach
    void setUp() {
        ToolManager toolManager = mock(ToolManager.class);
        when(toolManager.getTool("readFile")).thenReturn(new FileReadTool());
        when(toolManager.getTool("writeFile")).thenReturn(new FileWriteTool());

        handler = new JsonMessageStreamHandler();
        ReflectionTestUtils.setField(handler, "toolManager", toolManager);
        chatHistoryService = mock(ChatHistoryService.class);
        user = User.builder().id(USER_ID).build();
    }

    @Test
    void shouldPassThroughTextAndKeepThinkingOutOfHistory() {
        AtomicBoolean codeChanged = new AtomicBoolean(false);
        String thinking = JSONUtil.toJsonStr(new ThinkingMessage("思考过程"));

        List<String> output = handler.handle(
                        Flux.just(
                                JSONUtil.toJsonStr(new AiResponseMessage("你好，")),
                                thinking,
                                JSONUtil.toJsonStr(new AiResponseMessage("这是项目说明"))),
                        chatHistoryService, APP_ID, user, codeChanged)
                .collectList()
                .block();

        assertEquals(List.of("你好，", thinking, "这是项目说明"), output);
        assertEquals("你好，这是项目说明", captureHistoryMessage());
        assertFalse(codeChanged.get());
    }

    @Test
    void shouldExposeToolProcessAndMarkCodeChanged() {
        AtomicBoolean codeChanged = new AtomicBoolean(false);
        JSONObject arguments = new JSONObject()
                .set("relativeFilePath", "index.html")
                .set("content", "<h1>首页</h1>");
        JSONObject toolExecuted = new JSONObject()
                .set("type", StreamMessageTypeEnum.TOOL_EXECUTED.getValue())
                .set("id", "tool-1")
                .set("name", "writeFile")
                .set("arguments", arguments.toString())
                .set("result", "文件写入成功");

        List<String> output = handler.handle(
                        Flux.just(JSONUtil.toJsonStr(toolExecuted)),
                        chatHistoryService, APP_ID, user, codeChanged)
                .collectList()
                .block();

        assertTrue(output.get(0).contains("[工具调用] 写入文件 index.html"));
        assertTrue(captureHistoryMessage().contains("[工具调用] 写入文件 index.html"));
        assertTrue(codeChanged.get());
    }

    private String captureHistoryMessage() {
        ArgumentCaptor<String> messageCaptor = ArgumentCaptor.forClass(String.class);
        verify(chatHistoryService).addChatMessage(eq(APP_ID), messageCaptor.capture(),
                eq(ChatHistoryMessageTypeEnum.AI.getValue()), eq(USER_ID));
        return messageCaptor.getValue();
    }
}