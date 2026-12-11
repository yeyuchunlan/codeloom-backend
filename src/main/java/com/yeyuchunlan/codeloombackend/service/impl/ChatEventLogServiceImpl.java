package com.yeyuchunlan.codeloombackend.service.impl;

import com.mybatisflex.core.logicdelete.LogicDeleteManager;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.update.UpdateChain;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.yeyuchunlan.codeloombackend.mapper.ChatEventLogMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.enums.ChatEventTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventAppSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnSummaryVO;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 聊天事件日志 服务层实现。
 */
@Service
public class ChatEventLogServiceImpl extends ServiceImpl<ChatEventLogMapper, ChatEventLog>
        implements ChatEventLogService {

    @Override
    public boolean saveBatchEvents(List<ChatEventLog> events) {
        return this.saveBatch(events);
    }

    @Override
    public List<ChatEventLog> listForReplayDesc(Long appId, Long afterId, Long beforeId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 5000));
        QueryWrapper query = QueryWrapper.create().eq(ChatEventLog::getAppId, appId);
        if (afterId != null) {
            query.gt(ChatEventLog::getId, afterId);
        }
        if (beforeId != null) {
            query.lt(ChatEventLog::getId, beforeId);
        }
        return this.list(query.orderBy(ChatEventLog::getId, false).limit(0, safeLimit));
    }

    @Override
    public ChatEventLog getLatestSummary(Long appId) {
        if (appId == null || appId <= 0) {
            return null;
        }
        return this.getOne(QueryWrapper.create()
                .eq(ChatEventLog::getAppId, appId)
                .eq(ChatEventLog::getEventType, ChatEventTypeEnum.CONTEXT_SUMMARY.getValue())
                .orderBy(ChatEventLog::getId, false)
                .limit(1));
    }

    @Override
    public Long getLatestEventId(Long appId) {
        if (appId == null || appId <= 0) {
            return null;
        }
        ChatEventLog latest = this.getOne(QueryWrapper.create()
                .select("id")
                .eq(ChatEventLog::getAppId, appId)
                .orderBy(ChatEventLog::getId, false)
                .limit(1));
        return latest == null ? null : latest.getId();
    }

    @Override
    public boolean deleteByAppId(Long appId) {
        if (appId == null || appId <= 0) {
            return false;
        }
        return UpdateChain.of(ChatEventLog.class)
                .set(ChatEventLog::getIsDelete, 1)
                .where(ChatEventLog::getAppId).eq(appId)
                .update();
    }

    @Override
    public boolean deleteOlderThan(Long appId, int keepCount) {
        if (appId == null || appId <= 0 || keepCount <= 0) {
            return false;
        }
        ChatEventLog threshold = this.getOne(QueryWrapper.create()
                .eq(ChatEventLog::getAppId, appId)
                .orderBy(ChatEventLog::getId, false)
                .limit(keepCount - 1, 1));
        if (threshold == null) {
            return false;
        }
        long deleteBelowId = threshold.getId();
        // 最新摘要及其后事件必须保留，否则回放会丢失压缩成果
        ChatEventLog latestSummary = getLatestSummary(appId);
        if (latestSummary != null && latestSummary.getId() < deleteBelowId) {
            deleteBelowId = latestSummary.getId();
        }
        // keep-events 是保留策略，必须物理删，不能走逻辑删
        long finalDeleteBelowId = deleteBelowId;
        return LogicDeleteManager.execWithoutLogicDelete(() -> this.remove(QueryWrapper.create()
                .eq(ChatEventLog::getAppId, appId)
                .lt(ChatEventLog::getId, finalDeleteBelowId)));
    }

    @Override
    public Page<ChatEventAppSummaryVO> listAppSummaryPage(String keyword, long pageNum, long pageSize) {
        long total = this.getMapper().countAppSummary(keyword);
        if (total == 0) {
            return new Page<>(List.of(), pageNum, pageSize, 0);
        }
        long offset = (pageNum - 1) * pageSize;
        List<ChatEventAppSummaryVO> records = this.getMapper().selectAppSummaryPage(keyword, offset, pageSize);
        return new Page<>(records, pageNum, pageSize, total);
    }

    @Override
    public Page<ChatTurnSummaryVO> listTurnSummaryPage(Long appId, long pageNum, long pageSize) {
        long total = this.getMapper().countTurns(appId);
        if (total == 0) {
            return new Page<>(List.of(), pageNum, pageSize, 0);
        }
        long offset = (pageNum - 1) * pageSize;
        List<ChatTurnSummaryVO> records = this.getMapper().selectTurnSummaryPage(appId, offset, pageSize);
        if (records.isEmpty()) {
            return new Page<>(records, pageNum, pageSize, total);
        }
        List<String> turnIds = records.stream()
                .map(ChatTurnSummaryVO::getTurnId)
                .collect(Collectors.toList());
        Map<String, String> previews = new HashMap<>();
        this.getMapper().selectUserPreviews(appId, turnIds)
                .forEach(item -> previews.putIfAbsent(item.getTurnId(), item.getUserPreview()));
        records.forEach(record -> record.setUserPreview(previews.getOrDefault(record.getTurnId(), "")));
        return new Page<>(records, pageNum, pageSize, total);
    }

    @Override
    public List<ChatEventSummaryVO> listTurnEvents(Long appId, String turnId) {
        return this.getMapper().selectTurnEvents(appId, turnId);
    }
}
