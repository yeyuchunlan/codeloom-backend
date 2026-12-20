package com.yeyuchunlan.codeloombackend.service;

import com.yeyuchunlan.codeloombackend.model.entity.User;
import reactor.core.publisher.Flux;

/**
 * 应用聊天生成服务。
 */
public interface AppChatService {

    /**
     * 聊天生成代码
     *
     * @param appId     应用 ID
     * @param message   消息
     * @param loginUser 登录用户
     * @return 流式生成的代码
     */
    Flux<String> chatToGenCode(Long appId, String message, User loginUser);

    /**
     * 停止当前应用的生成（仅本人）。
     *
     * @param appId     应用 ID
     * @param loginUser 登录用户
     * @return 是否确实取消了运行中的生成
     */
    boolean cancelGeneration(Long appId, User loginUser);

    /**
     * 应用删除后释放该应用的生成锁。
     *
     * @param appId 应用 ID
     */
    void releaseAppLock(Long appId);
}
