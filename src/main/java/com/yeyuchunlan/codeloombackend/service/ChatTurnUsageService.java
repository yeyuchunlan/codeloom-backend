package com.yeyuchunlan.codeloombackend.service;

import com.mybatisflex.core.service.IService;
import com.yeyuchunlan.codeloombackend.model.entity.ChatTurnUsage;

import java.util.Collection;
import java.util.List;

/**
 * 对话轮次用量服务。
 */
public interface ChatTurnUsageService extends IService<ChatTurnUsage> {

    boolean saveIfAbsent(ChatTurnUsage usage);

    List<ChatTurnUsage> listByTurnIds(Collection<String> turnIds);

    ChatTurnUsage getByTurnId(String turnId);
}
