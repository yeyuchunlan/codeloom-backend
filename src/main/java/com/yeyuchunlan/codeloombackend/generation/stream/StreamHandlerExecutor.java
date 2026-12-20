package com.yeyuchunlan.codeloombackend.generation.stream;

import com.yeyuchunlan.codeloombackend.model.entity.User;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 流处理器执行器
 * 三类应用的 TokenStream 统一交由 JsonMessageStreamHandler 处理。
 */
@Component
public class StreamHandlerExecutor {

    @Resource
    private JsonMessageStreamHandler jsonMessageStreamHandler;

    /**
     * 处理流式响应并在轮末统一落库
     *
     * @param originFlux   原始流
     * @param appId        应用ID
     * @param codeGenType  代码生成类型
     * @param loginUser    登录用户
     * @param turnId       本轮对话标识
     * @param userMessage  用户消息
     * @param codeChanged  是否执行过改动项目文件的工具
     * @return 处理后的流
     */
    public Flux<String> doExecute(Flux<String> originFlux, long appId, String codeGenType, User loginUser,
                                  String turnId, String userMessage, AtomicBoolean codeChanged) {
        return jsonMessageStreamHandler.handle(originFlux, appId, codeGenType, loginUser, turnId, userMessage, codeChanged);
    }
}
