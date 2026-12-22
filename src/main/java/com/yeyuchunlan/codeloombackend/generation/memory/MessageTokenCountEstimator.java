package com.yeyuchunlan.codeloombackend.generation.memory;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import dev.langchain4j.agent.tool.ToolExecutionRequest;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.ToolExecutionResultMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.TokenCountEstimator;

import java.util.List;

/**
 * 与分词器实现解耦的消息级 token 估算。
 * <p>
 * 文本交给 {@link TextTokenCounter}；消息封装与工具调用开销沿用现有估算器的经验常数，
 * 仅用于上下文预算判断，不等同于具体模型的实际计费。
 */
public class MessageTokenCountEstimator implements TokenCountEstimator {

    private final TextTokenCounter textTokenCounter;

    public MessageTokenCountEstimator(TextTokenCounter textTokenCounter) {
        this.textTokenCounter = textTokenCounter;
    }

    @Override
    public int estimateTokenCountInText(String text) {
        return count(text);
    }

    @Override
    public int estimateTokenCountInMessage(ChatMessage message) {
        int tokenCount = 4;
        if (message instanceof SystemMessage systemMessage) {
            tokenCount += count(systemMessage.text());
        } else if (message instanceof UserMessage userMessage) {
            tokenCount += countUserMessage(userMessage);
        } else if (message instanceof AiMessage aiMessage) {
            tokenCount += countAiMessage(aiMessage);
        } else if (message instanceof ToolExecutionResultMessage resultMessage) {
            tokenCount += count(resultMessage.text());
        } else {
            throw new IllegalArgumentException("未知消息类型: " + message);
        }
        return tokenCount;
    }

    @Override
    public int estimateTokenCountInMessages(Iterable<ChatMessage> messages) {
        int tokenCount = 3;
        for (ChatMessage message : messages) {
            tokenCount += estimateTokenCountInMessage(message);
        }
        return tokenCount;
    }

    private int countUserMessage(UserMessage userMessage) {
        int tokenCount = 0;
        for (Content content : userMessage.contents()) {
            if (content instanceof TextContent textContent) {
                tokenCount += count(textContent.text());
            } else {
                throw new IllegalArgumentException("暂不支持非文本消息内容: " + content);
            }
        }
        if (userMessage.name() != null) {
            tokenCount += 1 + count(userMessage.name());
        }
        return tokenCount;
    }

    private int countAiMessage(AiMessage aiMessage) {
        int tokenCount = count(aiMessage.text());
        if (!aiMessage.hasToolExecutionRequests()) {
            return tokenCount;
        }
        List<ToolExecutionRequest> requests = aiMessage.toolExecutionRequests();
        tokenCount += 6;
        if (requests.size() == 1) {
            ToolExecutionRequest request = requests.get(0);
            tokenCount -= 1;
            tokenCount += count(request.name()) * 2 + count(request.arguments());
            return tokenCount;
        }
        tokenCount += 15;
        for (ToolExecutionRequest request : requests) {
            tokenCount += 7 + count(request.name());
            if (StrUtil.isBlank(request.arguments())) {
                continue;
            }
            JSONObject arguments = JSONUtil.parseObj(request.arguments());
            for (String key : arguments.keySet()) {
                tokenCount += 2 + count(key) + count(String.valueOf(arguments.get(key)));
            }
        }
        return tokenCount;
    }

    private int count(String text) {
        return text == null ? 0 : textTokenCounter.count(text);
    }
}
