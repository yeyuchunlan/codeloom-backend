package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.yeyuchunlan.codeloombackend.mapper.ChatTurnUsageMapper;
import com.yeyuchunlan.codeloombackend.model.entity.ChatTurnUsage;
import com.yeyuchunlan.codeloombackend.service.ChatTurnUsageService;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 对话轮次用量服务实现。
 */
@Service
public class ChatTurnUsageServiceImpl extends ServiceImpl<ChatTurnUsageMapper, ChatTurnUsage>
        implements ChatTurnUsageService {

    @Override
    public boolean saveIfAbsent(ChatTurnUsage usage) {
        return this.getMapper().insertIfAbsent(usage) >= 0;
    }

    @Override
    public List<ChatTurnUsage> listByTurnIds(java.util.Collection<String> turnIds) {
        if (CollUtil.isEmpty(turnIds)) {
            return List.of();
        }
        return this.list(QueryWrapper.create().in("turnId", turnIds));
    }

    @Override
    public ChatTurnUsage getByTurnId(String turnId) {
        if (StrUtil.isBlank(turnId)) {
            return null;
        }
        return this.getOne(QueryWrapper.create().eq("turnId", turnId));
    }
}
