package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONUtil;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.model.dto.chathistory.ChatHistoryQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import com.yeyuchunlan.codeloombackend.model.entity.ChatTurnUsage;
import com.yeyuchunlan.codeloombackend.mapper.ChatHistoryMapper;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.ChatHistoryMessageTypeEnum;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryAdminVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistorySegmentVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnUsageVO;
import com.yeyuchunlan.codeloombackend.model.vo.MyTurnVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.ChatTurnUsageService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.annotation.Resource;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 对话历史服务实现。
 *
 * @author yeyuchunlan
 */
@Service
public class ChatHistoryServiceImpl extends ServiceImpl<ChatHistoryMapper, ChatHistory>  implements ChatHistoryService{

    @Resource
    @Lazy
    private AppService appService;

    @Resource
    private UserService userService;

    @Resource
    private ChatTurnUsageService chatTurnUsageService;

    @Override
    public boolean addUserMessage(Long appId, String message, Long userId, String turnId) {
        return saveMessage(appId, message, ChatHistoryMessageTypeEnum.USER, userId, turnId, null);
    }

    @Override
    public boolean addAiMessage(Long appId, String message, Long userId, String turnId, String displaySegments) {
        return saveMessage(appId, message, ChatHistoryMessageTypeEnum.AI, userId, turnId, displaySegments);
    }

    private boolean saveMessage(Long appId, String message, ChatHistoryMessageTypeEnum messageType,
                                Long userId, String turnId, String displaySegments) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        ThrowUtils.throwIf(StrUtil.isBlank(message), ErrorCode.PARAMS_ERROR, "消息内容不能为空");
        ThrowUtils.throwIf(userId == null || userId <= 0, ErrorCode.PARAMS_ERROR, "用户ID不能为空");
        ChatHistory chatHistory = ChatHistory.builder()
                .appId(appId)
                .message(message)
                .messageType(messageType.getValue())
                .userId(userId)
                .turnId(turnId)
                .displaySegments(displaySegments)
                .build();
        return this.save(chatHistory);
    }

    @Override
    public boolean deleteByAppId(Long appId) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        QueryWrapper queryWrapper = QueryWrapper.create()
                .eq("appId", appId);
        return this.remove(queryWrapper);
    }


    @Override
    public QueryWrapper getQueryWrapper(ChatHistoryQueryRequest chatHistoryQueryRequest) {
        QueryWrapper queryWrapper = QueryWrapper.create();
        if (chatHistoryQueryRequest == null) {
            return queryWrapper;
        }
        Long id = chatHistoryQueryRequest.getId();
        String message = chatHistoryQueryRequest.getMessage();
        String messageType = chatHistoryQueryRequest.getMessageType();
        Long appId = chatHistoryQueryRequest.getAppId();
        Long userId = chatHistoryQueryRequest.getUserId();
        LocalDateTime lastCreateTime = chatHistoryQueryRequest.getLastCreateTime();
        LocalDateTime startTime = chatHistoryQueryRequest.getStartTime();
        LocalDateTime endTime = chatHistoryQueryRequest.getEndTime();
        String sortField = chatHistoryQueryRequest.getSortField();
        String sortOrder = chatHistoryQueryRequest.getSortOrder();
        queryWrapper.eq("id", id)
                .like("message", message)
                .eq("messageType", messageType)
                .eq("appId", appId)
                .eq("userId", userId);
        // 游标只使用 createTime
        if (lastCreateTime != null) {
            queryWrapper.lt("createTime", lastCreateTime);
        }
        if (startTime != null) {
            queryWrapper.ge("createTime", startTime);
        }
        if (endTime != null) {
            queryWrapper.le("createTime", endTime);
        }
        if (StrUtil.isNotBlank(sortField)) {
            queryWrapper.orderBy(sortField, "ascend".equals(sortOrder));
        } else {
            queryWrapper.orderBy("createTime", false);
        }
        return queryWrapper;
    }

    @Override
    public Page<ChatHistory> listAppChatHistoryByPage(Long appId, int pageSize,
                                                      LocalDateTime lastCreateTime,
                                                      User loginUser) {
        ThrowUtils.throwIf(appId == null || appId <= 0, ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        ThrowUtils.throwIf(pageSize <= 0 || pageSize > 50, ErrorCode.PARAMS_ERROR, "页面大小必须在1-50之间");
        ThrowUtils.throwIf(loginUser == null, ErrorCode.NOT_LOGIN_ERROR);
        // 验证权限：只有应用创建者和管理员可以查看
        App app = appService.getById(appId);
        ThrowUtils.throwIf(app == null, ErrorCode.NOT_FOUND_ERROR, "应用不存在");
        boolean isAdmin = UserConstant.ADMIN_ROLE.equals(loginUser.getUserRole());
        boolean isCreator = app.getUserId().equals(loginUser.getId());
        ThrowUtils.throwIf(!isAdmin && !isCreator, ErrorCode.NO_AUTH_ERROR, "无权查看该应用的对话历史");
        ChatHistoryQueryRequest queryRequest = new ChatHistoryQueryRequest();
        queryRequest.setAppId(appId);
        queryRequest.setLastCreateTime(lastCreateTime);
        QueryWrapper queryWrapper = this.getQueryWrapper(queryRequest);
        return this.page(Page.of(1, pageSize), queryWrapper);
    }

    @Override
    public ChatHistoryVO getChatHistoryVO(ChatHistory chatHistory) {
        if (chatHistory == null) {
            return null;
        }
        ChatHistoryVO chatHistoryVO = new ChatHistoryVO();
        BeanUtil.copyProperties(chatHistory, chatHistoryVO);
        if (ChatHistoryMessageTypeEnum.AI.getValue().equals(chatHistory.getMessageType())) {
            chatHistoryVO.setSegments(JSONUtil.toList(chatHistory.getDisplaySegments(), ChatHistorySegmentVO.class));
            ChatTurnUsage usage = chatTurnUsageService.getByTurnId(chatHistory.getTurnId());
            if (usage != null) {
                chatHistoryVO.setTurnUsage(toUsageVO(usage));
            }
        }
        return chatHistoryVO;
    }

    @Override
    public List<ChatHistoryVO> getChatHistoryVOList(List<ChatHistory> chatHistoryList) {
        if (CollUtil.isEmpty(chatHistoryList)) {
            return new ArrayList<>();
        }
        Set<String> turnIds = chatHistoryList.stream()
                .filter(history -> ChatHistoryMessageTypeEnum.AI.getValue().equals(history.getMessageType()))
                .map(ChatHistory::getTurnId)
                .filter(StrUtil::isNotBlank)
                .collect(Collectors.toSet());
        Map<String, ChatTurnUsageVO> usageMap = new HashMap<>();
        chatTurnUsageService.listByTurnIds(turnIds)
                .forEach(usage -> usageMap.put(usage.getTurnId(), toUsageVO(usage)));
        List<ChatHistoryVO> result = new ArrayList<>();
        for (ChatHistory history : chatHistoryList) {
            ChatHistoryVO vo = new ChatHistoryVO();
            BeanUtil.copyProperties(history, vo);
            if (ChatHistoryMessageTypeEnum.AI.getValue().equals(history.getMessageType())) {
                vo.setSegments(JSONUtil.toList(history.getDisplaySegments(), ChatHistorySegmentVO.class));
                vo.setTurnUsage(usageMap.get(history.getTurnId()));
            }
            result.add(vo);
        }
        return result;
    }

    @Override
    public Page<ChatHistoryAdminVO> listAdminChatHistoryPage(ChatHistoryQueryRequest chatHistoryQueryRequest) {
        if (chatHistoryQueryRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请求参数为空");
        }
        chatHistoryQueryRequest.setMessage(StrUtil.trimToNull(chatHistoryQueryRequest.getMessage()));
        ThrowUtils.throwIf(StrUtil.isNotBlank(chatHistoryQueryRequest.getMessage())
                        && chatHistoryQueryRequest.getAppId() == null
                        && chatHistoryQueryRequest.getStartTime() == null,
                ErrorCode.PARAMS_ERROR, "搜索消息内容需指定应用或时间范围");
        long pageNum = chatHistoryQueryRequest.getPageNum();
        long pageSize = chatHistoryQueryRequest.getPageSize();
        String sortField = chatHistoryQueryRequest.getSortField();
        String sortDirection;
        if (StrUtil.isBlank(sortField)) {
            sortField = "createTime";
            sortDirection = "DESC";
        } else {
            sortDirection = "ascend".equals(chatHistoryQueryRequest.getSortOrder()) ? "ASC" : "DESC";
        }
        long total = this.getMapper().countAdminHistory(chatHistoryQueryRequest);
        if (total == 0) {
            return new Page<>(List.of(), pageNum, pageSize, 0);
        }
        long offset = (pageNum - 1) * pageSize;
        List<ChatHistoryAdminVO> records = this.getMapper().selectAdminHistoryPage(
                chatHistoryQueryRequest, sortField, sortDirection, offset, pageSize);
        fillAdminHistoryNames(records);
        return new Page<>(records, pageNum, pageSize, total);
    }

    @Override
    public ChatHistoryVO getAdminChatHistory(Long id) {
        ThrowUtils.throwIf(id == null || id <= 0, ErrorCode.PARAMS_ERROR, "消息ID无效");
        ChatHistory chatHistory = this.getById(id);
        ThrowUtils.throwIf(chatHistory == null, ErrorCode.NOT_FOUND_ERROR, "消息不存在");
        return getChatHistoryVO(chatHistory);
    }

    @Override
    public Page<MyTurnVO> listMyTurns(User loginUser, int pageSize, LocalDateTime lastCreateTime) {
        ThrowUtils.throwIf(loginUser == null || loginUser.getId() == null, ErrorCode.NOT_LOGIN_ERROR);
        ThrowUtils.throwIf(pageSize <= 0 || pageSize > 50, ErrorCode.PARAMS_ERROR, "页面大小必须在1-50之间");
        List<Long> appIds = appService.list(QueryWrapper.create()
                        .select("id")
                        .eq("userId", loginUser.getId()))
                .stream()
                .map(App::getId)
                .collect(Collectors.toList());
        if (appIds.isEmpty()) {
            return new Page<>(List.of(), 1, pageSize, 0);
        }
        List<MyTurnVO> records = this.getMapper().selectMyTurns(appIds, lastCreateTime, pageSize);
        if (records == null || records.isEmpty()) {
            return new Page<>(List.of(), 1, pageSize, 0);
        }
        fillMyTurnAppNames(records);
        return new Page<>(records, 1, pageSize, 0);
    }

    private void fillAdminHistoryNames(List<ChatHistoryAdminVO> records) {
        if (CollUtil.isEmpty(records)) {
            return;
        }
        Set<Long> appIds = records.stream()
                .map(ChatHistoryAdminVO::getAppId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (!appIds.isEmpty()) {
            Map<Long, String> appNames = new HashMap<>();
            appService.listByIds(appIds).forEach(app -> appNames.put(app.getId(), app.getAppName()));
            records.forEach(record -> record.setAppName(appNames.get(record.getAppId())));
        }
        Set<Long> userIds = records.stream()
                .map(ChatHistoryAdminVO::getUserId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (!userIds.isEmpty()) {
            Map<Long, String> userNames = new HashMap<>();
            userService.listByIds(userIds).forEach(user -> userNames.put(user.getId(), user.getUserName()));
            records.forEach(record -> record.setUserName(userNames.get(record.getUserId())));
        }
    }

    private ChatTurnUsageVO toUsageVO(ChatTurnUsage usage) {
        ChatTurnUsageVO vo = new ChatTurnUsageVO();
        BeanUtil.copyProperties(usage, vo);
        return vo;
    }

    private void fillMyTurnAppNames(List<MyTurnVO> records) {
        Set<Long> appIds = records.stream()
                .map(MyTurnVO::getAppId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (appIds.isEmpty()) {
            return;
        }
        Map<Long, String> appNames = new HashMap<>();
        appService.listByIds(appIds).forEach(app -> appNames.put(app.getId(), app.getAppName()));
        records.forEach(record -> record.setAppName(appNames.get(record.getAppId())));
    }
}
