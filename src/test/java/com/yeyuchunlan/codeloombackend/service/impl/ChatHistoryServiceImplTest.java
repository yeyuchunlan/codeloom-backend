package com.yeyuchunlan.codeloombackend.service.impl;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.mapper.ChatHistoryMapper;
import com.yeyuchunlan.codeloombackend.model.dto.chathistory.ChatHistoryQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatHistoryServiceImplTest {

    private ChatHistoryServiceImpl service;
    private ChatHistoryMapper mapper;
    private AppService appService;

    @BeforeEach
    void setUp() {
        service = new ChatHistoryServiceImpl();
        mapper = mock(ChatHistoryMapper.class);
        appService = mock(AppService.class);
        ReflectionTestUtils.setField(service, "mapper", mapper);
        ReflectionTestUtils.setField(service, "appService", appService);
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void addChatMessage_参数非法_抛参数异常() {
        assertBizError(() -> service.addChatMessage(null, "msg", "user", 1L), ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        assertBizError(() -> service.addChatMessage(0L, "msg", "user", 1L), ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        assertBizError(() -> service.addChatMessage(1L, "  ", "user", 1L), ErrorCode.PARAMS_ERROR, "消息内容不能为空");
        assertBizError(() -> service.addChatMessage(1L, "msg", "", 1L), ErrorCode.PARAMS_ERROR, "消息类型不能为空");
        assertBizError(() -> service.addChatMessage(1L, "msg", "user", null), ErrorCode.PARAMS_ERROR, "用户ID不能为空");
        assertBizError(() -> service.addChatMessage(1L, "msg", "user", 0L), ErrorCode.PARAMS_ERROR, "用户ID不能为空");
        assertBizError(() -> service.addChatMessage(1L, "msg", "system", 1L), ErrorCode.PARAMS_ERROR, "不支持的消息类型: system");
        verify(mapper, never()).insert(any(ChatHistory.class), eq(true));
    }

    @Test
    void addChatMessage_成功_保存实体字段() {
        when(mapper.insert(any(ChatHistory.class), eq(true))).thenReturn(1);

        boolean result = service.addChatMessage(5L, "你好", "user", 7L, "思考内容");

        assertThat(result).isTrue();
        ArgumentCaptor<ChatHistory> captor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(mapper).insert(captor.capture(), eq(true));
        ChatHistory saved = captor.getValue();
        assertThat(saved.getAppId()).isEqualTo(5L);
        assertThat(saved.getMessage()).isEqualTo("你好");
        assertThat(saved.getMessageType()).isEqualTo("user");
        assertThat(saved.getUserId()).isEqualTo(7L);
        assertThat(saved.getReasoningContent()).isEqualTo("思考内容");
    }

    @Test
    void addChatMessage_四参重载_思考为空() {
        when(mapper.insert(any(ChatHistory.class), eq(true))).thenReturn(1);

        service.addChatMessage(5L, "你好", "user", 7L);

        ArgumentCaptor<ChatHistory> captor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(mapper).insert(captor.capture(), eq(true));
        assertThat(captor.getValue().getReasoningContent()).isNull();
    }

    @Test
    void addChatMessage_保存失败_返回false() {
        when(mapper.insert(any(ChatHistory.class), eq(true))).thenReturn(0);

        assertThat(service.addChatMessage(5L, "你好", "user", 7L)).isFalse();
    }

    @Test
    void deleteByAppId_参数非法_抛参数异常() {
        assertBizError(() -> service.deleteByAppId(null), ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        assertBizError(() -> service.deleteByAppId(0L), ErrorCode.PARAMS_ERROR, "应用ID不能为空");
    }

    @Test
    void deleteByAppId_成功_按应用删除() {
        when(mapper.deleteByQuery(any(QueryWrapper.class))).thenReturn(1);

        boolean result = service.deleteByAppId(5L);

        assertThat(result).isTrue();
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).deleteByQuery(captor.capture());
        assertThat(captor.getValue().toSQL()).contains("appId").contains("5");
    }

    @Test
    void deleteByAppId_无数据_返回false() {
        when(mapper.deleteByQuery(any(QueryWrapper.class))).thenReturn(0);

        assertThat(service.deleteByAppId(5L)).isFalse();
    }

    @Test
    void getQueryWrapper_null请求_返回空条件() {
        QueryWrapper wrapper = service.getQueryWrapper(null);

        assertThat(wrapper).isNotNull();
        assertThat(wrapper.hasCondition()).isFalse();
    }

    @Test
    void getQueryWrapper_带游标与排序_生成查询条件() {
        ChatHistoryQueryRequest request = new ChatHistoryQueryRequest();
        request.setAppId(5L);
        request.setUserId(7L);
        request.setMessage("hello");
        request.setMessageType("user");
        request.setLastCreateTime(LocalDateTime.of(2026, 1, 1, 0, 0));
        request.setSortField("id");
        request.setSortOrder("ascend");

        QueryWrapper wrapper = service.getQueryWrapper(request);

        String sql = wrapper.toSQL();
        assertThat(sql).contains("appId", "userId", "message", "messageType", "createTime")
                .contains("5", "7", "hello", "user", "2026-01-01");
        assertThat(sql).containsIgnoringCase("order by");
    }

    @Test
    void getQueryWrapper_未指定排序_默认按创建时间降序() {
        ChatHistoryQueryRequest request = new ChatHistoryQueryRequest();
        request.setAppId(5L);

        QueryWrapper wrapper = service.getQueryWrapper(request);

        String sql = wrapper.toSQL().toLowerCase();
        assertThat(sql).contains("order by").contains("createTime".toLowerCase());
        assertThat(sql).contains("desc");
    }

    @Test
    void listAppChatHistoryByPage_参数非法_抛异常() {
        User loginUser = User.builder().id(1L).build();
        assertBizError(() -> service.listAppChatHistoryByPage(null, 10, null, loginUser),
                ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        assertBizError(() -> service.listAppChatHistoryByPage(0L, 10, null, loginUser),
                ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        assertBizError(() -> service.listAppChatHistoryByPage(5L, 0, null, loginUser),
                ErrorCode.PARAMS_ERROR, "页面大小必须在1-50之间");
        assertBizError(() -> service.listAppChatHistoryByPage(5L, 51, null, loginUser),
                ErrorCode.PARAMS_ERROR, "页面大小必须在1-50之间");
        assertBizError(() -> service.listAppChatHistoryByPage(5L, 10, null, null),
                ErrorCode.NOT_LOGIN_ERROR, "未登录");
    }

    @Test
    void listAppChatHistoryByPage_应用不存在_抛未找到() {
        when(appService.getById(5L)).thenReturn(null);

        assertBizError(() -> service.listAppChatHistoryByPage(5L, 10, null, User.builder().id(1L).build()),
                ErrorCode.NOT_FOUND_ERROR, "应用不存在");
    }

    @Test
    void listAppChatHistoryByPage_非创建者非管理员_抛无权限() {
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(2L).build());
        User loginUser = User.builder().id(1L).userRole(UserConstant.DEFAULT_ROLE).build();

        assertBizError(() -> service.listAppChatHistoryByPage(5L, 10, null, loginUser),
                ErrorCode.NO_AUTH_ERROR, "无权查看该应用的对话历史");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listAppChatHistoryByPage_创建者可查看_传游标分页() {
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(1L).build());
        ChatHistory record = ChatHistory.builder().id(9L).message("hi").build();
        Page<ChatHistory> page = new Page<>(List.of(record), 1, 10, 1);
        when(mapper.paginateAs(any(Page.class), any(QueryWrapper.class), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(page);
        LocalDateTime cursor = LocalDateTime.of(2026, 1, 1, 12, 0);

        Page<ChatHistory> result = service.listAppChatHistoryByPage(
                5L, 10, cursor, User.builder().id(1L).userRole(UserConstant.DEFAULT_ROLE).build());

        assertThat(result.getRecords()).containsExactly(record);
        ArgumentCaptor<QueryWrapper> captor = ArgumentCaptor.forClass(QueryWrapper.class);
        verify(mapper).paginateAs(any(Page.class), captor.capture(), org.mockito.ArgumentMatchers.isNull());
        String sql = captor.getValue().toSQL();
        assertThat(sql).contains("appId", "5").contains("createTime").contains("2026-01-01");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listAppChatHistoryByPage_管理员可查看他人应用() {
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(2L).build());
        Page<ChatHistory> page = new Page<>(List.of(), 1, 10, 0);
        when(mapper.paginateAs(any(Page.class), any(QueryWrapper.class), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(page);
        User admin = User.builder().id(1L).userRole(UserConstant.ADMIN_ROLE).build();

        Page<ChatHistory> result = service.listAppChatHistoryByPage(5L, 10, null, admin);

        assertThat(result).isSameAs(page);
        verify(mapper).paginateAs(any(Page.class), any(QueryWrapper.class), org.mockito.ArgumentMatchers.isNull());
    }

    @Test
    void getChatHistoryVO_null返回null_正常复制字段() {
        assertThat(service.getChatHistoryVO(null)).isNull();

        ChatHistory history = ChatHistory.builder().id(1L).message("hi").messageType("user")
                .appId(5L).userId(7L).reasoningContent("think").build();
        ChatHistoryVO vo = service.getChatHistoryVO(history);
        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.getMessage()).isEqualTo("hi");
        assertThat(vo.getMessageType()).isEqualTo("user");
        assertThat(vo.getAppId()).isEqualTo(5L);
        assertThat(vo.getUserId()).isEqualTo(7L);
        assertThat(vo.getReasoningContent()).isEqualTo("think");
    }

    @Test
    void getChatHistoryVOList_空返回空列表_正常转换() {
        assertThat(service.getChatHistoryVOList(null)).isEmpty();
        assertThat(service.getChatHistoryVOList(List.of())).isEmpty();

        List<ChatHistoryVO> list = service.getChatHistoryVOList(List.of(
                ChatHistory.builder().id(1L).build(), ChatHistory.builder().id(2L).build()));
        assertThat(list).extracting(ChatHistoryVO::getId).containsExactly(1L, 2L);
    }
}
