package com.yeyuchunlan.codeloombackend.service;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.service.IService;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventAppSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnSummaryVO;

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
     * @param appId    应用 id
     * @param pageNum  页号
     * @param pageSize 页大小
     * @return 轮次摘要分页
     */
    Page<ChatTurnSummaryVO> listTurnSummaryPage(Long appId, long pageNum, long pageSize);

    /**
     * 某轮的事件时间线摘要（按 seq 升序，不含 longtext）。
     *
     * @param appId  应用 id
     * @param turnId 轮次 id
     * @return 事件摘要列表
     */
    List<ChatEventSummaryVO> listTurnEvents(Long appId, String turnId);
}
