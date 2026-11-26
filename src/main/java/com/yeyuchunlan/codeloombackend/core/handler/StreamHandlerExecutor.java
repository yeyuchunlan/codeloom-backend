package com.yeyuchunlan.codeloombackend.core.handler;

import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 流处理器执行器
 * 三类应用的 TokenStream 统一交由 JsonMessageStreamHandler 处理
 */
@Component
public class StreamHandlerExecutor {

    @Resource
    private JsonMessageStreamHandler jsonMessageStreamHandler;

    /**
     * 处理流式响应并记录聊天历史
     *
     * @param originFlux         原始流
     * @param chatHistoryService 聊天历史服务
     * @param appId              应用ID
     * @param loginUser          登录用户
     * @param codeChanged        是否执行过改动项目文件的工具
     * @return 处理后的流
     */
    public Flux<String> doExecute(Flux<String> originFlux,
                                  ChatHistoryService chatHistoryService,
                                  long appId, User loginUser,
                                  AtomicBoolean codeChanged) {
        return jsonMessageStreamHandler.handle(originFlux, chatHistoryService, appId, loginUser, codeChanged);
    }
}

