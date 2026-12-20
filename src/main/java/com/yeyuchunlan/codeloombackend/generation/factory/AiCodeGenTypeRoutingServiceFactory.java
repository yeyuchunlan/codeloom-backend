package com.yeyuchunlan.codeloombackend.generation.factory;

import com.yeyuchunlan.codeloombackend.generation.api.AiCodeGenTypeRoutingService;
import com.yeyuchunlan.codeloombackend.utils.SpringContextUtil;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;
import org.springframework.stereotype.Component;

/**
 * AI 代码生成类型路由服务工厂。
 */
@Component
public class AiCodeGenTypeRoutingServiceFactory {

    /**
     * 创建AI 代码生成类型路由服务实例
     */
    public AiCodeGenTypeRoutingService createAiCodeGenTypeRoutingService() {
        // 动态获取多例的路由 ChatModel，支持并发
        ChatModel chatModel = SpringContextUtil.getBean("routingChatModelPrototype", ChatModel.class);
        return AiServices.builder(AiCodeGenTypeRoutingService.class)
                .chatModel(chatModel)
                .build();
    }
}
