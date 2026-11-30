package com.yeyuchunlan.codeloombackend.service;

import com.mybatisflex.core.service.IService;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;

import java.util.List;

/**
 * 聊天事件日志 服务层。
 */
public interface ChatEventLogService extends IService<ChatEventLog> {

    /**
     * 批量写入一轮的事件。
     *
     * @param events 事件列表
     * @return 是否写入成功
     */
    boolean saveBatchEvents(List<ChatEventLog> events);

    /**
     * 按 id 倒序取最近事件，再反转成正序（供记忆回放）。
     *
     * @param appId 应用 id
     * @param limit 条数上限
     * @return 时间正序的事件列表
     */
    List<ChatEventLog> listRecentForReplay(Long appId, int limit);

    /**
     * 物理删除某应用的全部事件。
     *
     * @param appId 应用 id
     * @return 是否删除成功
     */
    boolean deleteByAppId(Long appId);

    /**
     * 仅保留最近 keepCount 条事件，物理删除更早的。
     *
     * @param appId     应用 id
     * @param keepCount 保留条数
     * @return 是否发生删除
     */
    boolean deleteOlderThan(Long appId, int keepCount);
}
