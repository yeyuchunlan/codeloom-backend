package com.yeyuchunlan.codeloombackend.service;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.service.IService;
import com.yeyuchunlan.codeloombackend.model.dto.chathistory.ChatHistoryQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryVO;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 对话历史服务。
 *
 * @author yeyuchunlan
 */
public interface ChatHistoryService extends IService<ChatHistory> {

    /**
     * 添加对话消息。
     *
     * @param appId     应用 ID
     * @param message   消息
     * @param messageType 消息类型
     * @param userId    用户 ID
     * @return 是否添加成功
     */
    boolean addChatMessage(Long appId, String message, String messageType, Long userId);

    /**
     * 新增对话消息（可携带深度思考）。
     *
     * @param appId            应用 ID
     * @param message          消息内容
     * @param messageType      消息类型
     * @param userId           用户 ID
     * @param reasoningContent 深度思考，无则为 null
     * @return 是否成功
     */
    boolean addChatMessage(Long appId, String message, String messageType, Long userId, String reasoningContent);

    /**
     * 根据应用 ID删除对话消息。
     *
     * @param appId 应用 ID
     * @return 是否删除成功
     */
    boolean deleteByAppId(Long appId);


    /**
     * 将查询条件封装成 QueryWrapper。
     *
     * @param chatHistoryQueryRequest 查询条件
     * @return 查询条件
     */
    QueryWrapper getQueryWrapper(ChatHistoryQueryRequest chatHistoryQueryRequest);


    /**
     * 根据应用 ID分页获取对话消息。
     *
     * @param appId       应用 ID
     * @param pageSize    页大小
     * @param lastCreateTime 最后创建时间
     * @param loginUser   登录用户
     * @return 对话消息
     */
    Page<ChatHistory> listAppChatHistoryByPage(Long appId, int pageSize,
                                               LocalDateTime lastCreateTime,
                                               User loginUser);

    /**
     * 获取脱敏的对话历史视图对象。
     *
     * @param chatHistory 对话历史实体
     * @return 对话历史视图对象
     */
    ChatHistoryVO getChatHistoryVO(ChatHistory chatHistory);

    /**
     * 获取脱敏的对话历史视图对象列表。
     *
     * @param chatHistoryList 对话历史实体列表
     * @return 对话历史视图对象列表
     */
    List<ChatHistoryVO> getChatHistoryVOList(List<ChatHistory> chatHistoryList);
}
