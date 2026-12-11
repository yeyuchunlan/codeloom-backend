package com.yeyuchunlan.codeloombackend.ai;

import com.yeyuchunlan.codeloombackend.utils.SpringContextUtil;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 摘要服务工厂：验证 bean 名、提示词资源加载与对话透传。
 */
class AiContextSummaryServiceFactoryTest {

    @Test
    void buildsServiceWithSystemPromptAndConversation() {
        ChatModel chatModel = mock(ChatModel.class);
        when(chatModel.chat(any(ChatRequest.class))).thenReturn(
                ChatResponse.builder().aiMessage(AiMessage.from("摘要内容")).build());

        String summary;
        try (MockedStatic<SpringContextUtil> mocked = mockStatic(SpringContextUtil.class)) {
            mocked.when(() -> SpringContextUtil.getBean("summaryChatModelPrototype", ChatModel.class))
                    .thenReturn(chatModel);
            summary = new AiContextSummaryServiceFactory()
                    .createAiContextSummaryService()
                    .summarize("第一轮需求");
        }

        assertEquals("摘要内容", summary);
        ArgumentCaptor<ChatRequest> captor = ArgumentCaptor.forClass(ChatRequest.class);
        verify(chatModel).chat(captor.capture());
        List<ChatMessage> messages = captor.getValue().messages();
        assertEquals(2, messages.size());
        assertTrue(((SystemMessage) messages.get(0)).text().contains("上下文摘要助手"));
        assertEquals("第一轮需求", ((UserMessage) messages.get(1)).singleText());
    }
}
