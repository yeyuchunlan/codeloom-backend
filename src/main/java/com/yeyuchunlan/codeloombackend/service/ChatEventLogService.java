package com.yeyuchunlan.codeloombackend.service;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.service.IService;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventAppSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnSummaryVO;

import java.util.List;

/**
 * 聊天事件日志服务。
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
     * 按 id 倒序分页取事件，供 token 预算内的记忆回放。
     *
     * @param appId    应用 ID
     * @param afterId  下界（不含），null 表示不限
     * @param beforeId 上界（不含），null 表示从最新开始
     * @param limit    条数上限
     * @return id 倒序的事件列表
     */
    List<ChatEventLog> listForReplayDesc(Long appId, Long afterId, Long beforeId, int limit);

    /**
     * 取某应用最新一条上下文摘要事件。
     *
     * @param appId 应用 ID
     * @return 摘要事件，不存在返回 null
     */
    ChatEventLog getLatestSummary(Long appId);

    /**
     * 取某应用当前最大的事件 id。
     *
     * @param appId 应用 ID
     * @return 最大事件 id，无事件返回 null
     */
    Long getLatestEventId(Long appId);

    /**
     * 软删除某应用的全部事件。
     *
     * @param appId 应用 ID
     * @return 是否删除成功
     */
    boolean deleteByAppId(Long appId);

    /**
     * 保留最近 keepCount 条事件与最新摘要，物理删除更早的。
     *
     * @param appId     应用 ID
     * @param keepCount 保留条数
     * @return 是否发生删除
     */
    boolean softDeleteOlderThan(Long appId, int keepCount);

    /**
     * 管理端事件应用摘要分页（按应用聚合，只含有事件的应用）。
     *
     * @param keyword  应用 ID/名称关键字
     * @param pageNum  页号
     * @param pageSize 页大小
     * @return 应用摘要分页
     */
    Page<ChatEventAppSummaryVO> listAppSummaryPage(String keyword, long pageNum, long pageSize);

    /**
     * 管理端事件轮次摘要分页（按 turnId 聚合）。
     *
     * @param appId    应用 ID
     * @param pageNum  页号
     * @param pageSize 页大小
     * @return 轮次摘要分页
     */
    Page<ChatTurnSummaryVO> listTurnSummaryPage(Long appId, long pageNum, long pageSize);

    /**
     * 某轮的事件时间线摘要（按 seq 升序，不含 longtext）。
     *
     * @param appId  应用 ID
     * @param turnId 轮次 ID
     * @return 事件摘要列表
     */
    List<ChatEventSummaryVO> listTurnEvents(Long appId, String turnId);
}
