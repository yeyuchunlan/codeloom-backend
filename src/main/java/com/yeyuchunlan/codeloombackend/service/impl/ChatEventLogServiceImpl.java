package com.yeyuchunlan.codeloombackend.service.impl;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.yeyuchunlan.codeloombackend.mapper.ChatEventLogMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import org.springframework.stereotype.Service;

import java.util.List;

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
    public List<ChatEventLog> listRecentForReplay(Long appId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 5000));
        List<ChatEventLog> list = this.list(QueryWrapper.create()
                .eq(ChatEventLog::getAppId, appId)
                .orderBy(ChatEventLog::getId, false)
                .limit(0, safeLimit));
        return list.reversed();
    }

    @Override
    public boolean deleteByAppId(Long appId) {
        if (appId == null || appId <= 0) {
            return false;
        }
        return this.remove(QueryWrapper.create().eq(ChatEventLog::getAppId, appId));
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
        return this.remove(QueryWrapper.create()
                .eq(ChatEventLog::getAppId, appId)
                .lt(ChatEventLog::getId, threshold.getId()));
    }

    @Override
    public Page<ChatEventSummaryVO> listSummaryPage(Long appId, long pageNum, long pageSize) {
        long total = this.count(QueryWrapper.create().eq(ChatEventLog::getAppId, appId));
        if (total == 0) {
            return new Page<>(List.of(), pageNum, pageSize, 0);
        }
        long offset = (pageNum - 1) * pageSize;
        List<ChatEventSummaryVO> records = this.getMapper().selectSummaryPage(appId, offset, pageSize);
        return new Page<>(records, pageNum, pageSize, total);
    }
}
