package com.yeyuchunlan.codeloombackend.generation.factory;

import com.yeyuchunlan.codeloombackend.generation.api.AiContextSummaryService;
import com.yeyuchunlan.codeloombackend.utils.SpringContextUtil;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.stereotype.Component;

/**
 * AI 上下文摘要服务工厂。
 */
@Component
public class AiContextSummaryServiceFactory {

    /**
     * 创建 AI 上下文摘要服务实例
     */
    public AiContextSummaryService createAiContextSummaryService() {
        // 动态获取多例的摘要 ChatModel，支持并发
        ChatModel chatModel = SpringContextUtil.getBean("summaryChatModelPrototype", ChatModel.class);
        return AiServices.builder(AiContextSummaryService.class)
                .chatModel(chatModel)
                .build();
    }
}
