package com.yeyuchunlan.codeloombackend.generation.memory;

import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MessageTokenCountEstimatorTest {

    private final MessageTokenCountEstimator estimator =
            new MessageTokenCountEstimator(text -> text == null ? 0 : text.length());

    @Test
    void 文本计数_直接委托给文本计数器() {
        assertThat(estimator.estimateTokenCountInText("abcd")).isEqualTo(4);
        assertThat(estimator.estimateTokenCountInText(null)).isZero();
    }

    @Test
    void 系统与用户消息_包含固定开销与名称() {
        int systemTokens = estimator.estimateTokenCountInMessage(SystemMessage.from("abc"));
        assertThat(systemTokens).isEqualTo(4 + 3);

        int userTokens = estimator.estimateTokenCountInMessage(UserMessage.from("hi"));
        assertThat(userTokens).isEqualTo(4 + 2);

        int namedUserTokens = estimator.estimateTokenCountInMessage(UserMessage.from("bob", "hi"));
        assertThat(namedUserTokens).isEqualTo(4 + 2 + 1 + 3);
    }

    @Test
    void AI单工具调用_按工具名与参数计数() {
        String arguments = "{\"relativeFilePath\":\"src/App.vue\"}";
        AiMessage message = AiMessage.from(ToolExecutionRequest.builder()
                .id("call-1")
                .name("readFile")
                .arguments(arguments)
                .build());

        int tokens = estimator.estimateTokenCountInMessage(message);

        assertThat(tokens).isEqualTo(4 + 6 - 1 + "readFile".length() * 2 + arguments.length());
    }

    @Test
    void AI多工具调用_按参数键值计数() {
        AiMessage message = AiMessage.from(List.of(
                ToolExecutionRequest.builder().id("call-1").name("readFile")
                        .arguments("{\"a\":\"x\",\"b\":2}").build(),
                ToolExecutionRequest.builder().id("call-2").name("listFiles")
                        .arguments("{}").build()));

        int tokens = estimator.estimateTokenCountInMessage(message);

        assertThat(tokens).isEqualTo(4 + 6 + 15
                + (7 + "readFile".length() + (2 + 1 + 1) + (2 + 1 + 1))
                + (7 + "listFiles".length()));
    }

    @Test
    void 工具结果与消息列表_每消息及回复起始标记计数() {
        int resultTokens = estimator.estimateTokenCountInMessage(
                ToolExecutionResultMessage.from("call-1", "readFile", "ok"));
        assertThat(resultTokens).isEqualTo(4 + 2);

        List<ChatMessage> messages = List.of(
                SystemMessage.from("abc"),
                UserMessage.from("hi"),
                ToolExecutionResultMessage.from("call-1", "readFile", "ok"));
        assertThat(estimator.estimateTokenCountInMessages(messages))
                .isEqualTo(3 + (4 + 3) + (4 + 2) + (4 + 2));
    }
}
