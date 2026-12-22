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
import com.yeyuchunlan.codeloombackend.model.entity.ChatTurnUsage;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryAdminVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistorySegmentVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryVO;
import com.yeyuchunlan.codeloombackend.model.vo.MyTurnVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ChatTurnUsageService;
import com.yeyuchunlan.codeloombackend.service.UserService;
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
    private UserService userService;
    private ChatTurnUsageService chatTurnUsageService;

    @BeforeEach
    void setUp() {
        service = new ChatHistoryServiceImpl();
        mapper = mock(ChatHistoryMapper.class);
        appService = mock(AppService.class);
        userService = mock(UserService.class);
        chatTurnUsageService = mock(ChatTurnUsageService.class);
        ReflectionTestUtils.setField(service, "mapper", mapper);
        ReflectionTestUtils.setField(service, "appService", appService);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "chatTurnUsageService", chatTurnUsageService);
        when(chatTurnUsageService.listByTurnIds(any())).thenReturn(List.of());
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void addUserMessage_参数非法_抛参数异常() {
        assertBizError(() -> service.addUserMessage(null, "msg", 1L, "turn-1"),
                ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        assertBizError(() -> service.addUserMessage(0L, "msg", 1L, "turn-1"),
                ErrorCode.PARAMS_ERROR, "应用ID不能为空");
        assertBizError(() -> service.addUserMessage(1L, "  ", 1L, "turn-1"),
                ErrorCode.PARAMS_ERROR, "消息内容不能为空");
        assertBizError(() -> service.addUserMessage(1L, "msg", null, "turn-1"),
                ErrorCode.PARAMS_ERROR, "用户ID不能为空");
        assertBizError(() -> service.addUserMessage(1L, "msg", 0L, "turn-1"),
                ErrorCode.PARAMS_ERROR, "用户ID不能为空");
        verify(mapper, never()).insert(any(ChatHistory.class), eq(true));
    }

    @Test
    void addUserMessage_保存用户消息与轮次() {
        when(mapper.insert(any(ChatHistory.class), eq(true))).thenReturn(1);

        boolean result = service.addUserMessage(5L, "你好", 7L, "turn-1");

        assertThat(result).isTrue();
        ArgumentCaptor<ChatHistory> captor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(mapper).insert(captor.capture(), eq(true));
        ChatHistory saved = captor.getValue();
        assertThat(saved.getAppId()).isEqualTo(5L);
        assertThat(saved.getMessage()).isEqualTo("你好");
        assertThat(saved.getMessageType()).isEqualTo("user");
        assertThat(saved.getUserId()).isEqualTo(7L);
        assertThat(saved.getTurnId()).isEqualTo("turn-1");
        assertThat(captor.getValue().getDisplaySegments()).isNull();
    }

    @Test
    void addAiMessage_保存完整展示时间线() {
        when(mapper.insert(any(ChatHistory.class), eq(true))).thenReturn(1);
        String segments = "[{\"kind\":\"thinking\",\"text\":\"思考\"},{\"kind\":\"text\",\"text\":\"完成\"}]";

        service.addAiMessage(5L, "完成", 7L, "turn-1", segments);

        ArgumentCaptor<ChatHistory> captor = ArgumentCaptor.forClass(ChatHistory.class);
        verify(mapper).insert(captor.capture(), eq(true));
        assertThat(captor.getValue().getMessageType()).isEqualTo("ai");
        assertThat(captor.getValue().getTurnId()).isEqualTo("turn-1");
        assertThat(captor.getValue().getDisplaySegments()).isEqualTo(segments);
    }

    @Test
    void addUserMessage_保存失败_返回false() {
        when(mapper.insert(any(ChatHistory.class), eq(true))).thenReturn(0);

        assertThat(service.addUserMessage(5L, "你好", 7L, "turn-1")).isFalse();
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
                .appId(5L).userId(7L).build();
        ChatHistoryVO vo = service.getChatHistoryVO(history);
        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.getMessage()).isEqualTo("hi");
        assertThat(vo.getMessageType()).isEqualTo("user");
        assertThat(vo.getAppId()).isEqualTo(5L);
        assertThat(vo.getUserId()).isEqualTo(7L);
    }

    @Test
    void getChatHistoryVO_解析展示分段() {
        ChatHistory history = ChatHistory.builder().id(1L).message("完成").messageType("ai")
                .displaySegments("[{\"kind\":\"thinking\",\"text\":\"想\"},"
                        + "{\"kind\":\"action\",\"id\":\"c1\",\"action\":\"write\","
                        + "\"path\":\"a.js\",\"summary\":\"写入文件 a.js\",\"state\":\"done\"},"
                        + "{\"kind\":\"text\",\"text\":\"完成\"}]")
                .build();

        ChatHistoryVO vo = service.getChatHistoryVO(history);

        assertThat(vo.getSegments()).hasSize(3);
        assertThat(vo.getSegments()).extracting(ChatHistorySegmentVO::getKind)
                .containsExactly("thinking", "action", "text");
        assertThat(vo.getSegments().get(1).getPath()).isEqualTo("a.js");
        assertThat(vo.getSegments().get(1).getState()).isEqualTo("done");
        assertThat(vo.getSegments().get(2).getText()).isEqualTo("完成");
    }

    @Test
    void getChatHistoryVOList_空返回空列表_正常转换() {
        assertThat(service.getChatHistoryVOList(null)).isEmpty();
        assertThat(service.getChatHistoryVOList(List.of())).isEmpty();

        List<ChatHistoryVO> list = service.getChatHistoryVOList(List.of(
                ChatHistory.builder().id(1L).build(), ChatHistory.builder().id(2L).build()));
        assertThat(list).extracting(ChatHistoryVO::getId).containsExactly(1L, 2L);
    }

    @Test
    void getChatHistoryVOList_批量回填AI行用量且不重复查库() {
        ChatHistory ai = ChatHistory.builder().id(1L).messageType("ai").turnId("turn-1")
                .displaySegments("[{\"kind\":\"text\",\"text\":\"回复\"}]").build();
        ChatHistory user = ChatHistory.builder().id(2L).messageType("user").turnId("turn-1").build();
        when(chatTurnUsageService.listByTurnIds(any())).thenReturn(List.of(
                ChatTurnUsage.builder().turnId("turn-1").inputTokens(12L).outputTokens(3L)
                        .totalTokens(15L).modelCallCount(2).toolCallCount(1).status("success").build()));

        List<ChatHistoryVO> list = service.getChatHistoryVOList(List.of(ai, user));

        assertThat(list.get(0).getTurnUsage().getTotalTokens()).isEqualTo(15L);
        assertThat(list.get(0).getTurnUsage().getToolCallCount()).isEqualTo(1);
        assertThat(list.get(1).getTurnUsage()).isNull();
        verify(chatTurnUsageService, org.mockito.Mockito.times(1)).listByTurnIds(any());
    }

    @Test
    void getChatHistoryVOList_逐条解析展示分段() {
        ChatHistory ai = ChatHistory.builder().id(1L).messageType("ai")
                .displaySegments("[{\"kind\":\"text\",\"text\":\"回复\"}]").build();
        ChatHistory user = ChatHistory.builder().id(2L).messageType("user").message("提问").build();

        List<ChatHistoryVO> list = service.getChatHistoryVOList(List.of(ai, user));

        assertThat(list.get(0).getSegments()).hasSize(1);
        assertThat(list.get(0).getSegments().get(0).getText()).isEqualTo("回复");
        assertThat(list.get(1).getSegments()).isNull();
    }

    @Test
    void listAdminChatHistoryPage_无条件全文搜索_抛参数异常() {
        ChatHistoryQueryRequest request = new ChatHistoryQueryRequest();
        request.setMessage("hello");

        assertBizError(() -> service.listAdminChatHistoryPage(request),
                ErrorCode.PARAMS_ERROR, "搜索消息内容需指定应用或时间范围");
        verify(mapper, never()).countAdminHistory(any());
    }

    @Test
    void listAdminChatHistoryPage_带应用_放行并填充名称() {
        ChatHistoryQueryRequest request = new ChatHistoryQueryRequest();
        request.setMessage("hello");
        request.setAppId(5L);
        ChatHistoryAdminVO row = new ChatHistoryAdminVO();
        row.setId(1L);
        row.setAppId(5L);
        row.setUserId(7L);
        row.setMessagePreview("hello");
        when(mapper.countAdminHistory(request)).thenReturn(1L);
        when(mapper.selectAdminHistoryPage(eq(request), eq("createTime"), eq("DESC"), eq(0L), eq(10L)))
                .thenReturn(List.of(row));
        when(appService.listByIds(any())).thenReturn(List.of(App.builder().id(5L).appName("个人博客").build()));
        when(userService.listByIds(any())).thenReturn(List.of(User.builder().id(7L).userName("张三").build()));

        Page<ChatHistoryAdminVO> page = service.listAdminChatHistoryPage(request);

        assertThat(page.getTotalRow()).isEqualTo(1L);
        assertThat(page.getRecords().get(0).getAppName()).isEqualTo("个人博客");
        assertThat(page.getRecords().get(0).getUserName()).isEqualTo("张三");
    }

    @Test
    void listAdminChatHistoryPage_带起始时间_放行() {
        ChatHistoryQueryRequest request = new ChatHistoryQueryRequest();
        request.setMessage("hello");
        request.setStartTime(LocalDateTime.of(2026, 12, 1, 0, 0));
        when(mapper.countAdminHistory(request)).thenReturn(0L);

        Page<ChatHistoryAdminVO> page = service.listAdminChatHistoryPage(request);

        assertThat(page.getRecords()).isEmpty();
        verify(mapper).countAdminHistory(request);
    }

    @Test
    void getAdminChatHistory_参数非法_不存在_成功返回全文() {
        assertBizError(() -> service.getAdminChatHistory(null), ErrorCode.PARAMS_ERROR, "消息ID无效");
        assertBizError(() -> service.getAdminChatHistory(0L), ErrorCode.PARAMS_ERROR, "消息ID无效");
        when(mapper.selectOneById(9L)).thenReturn(null);
        assertBizError(() -> service.getAdminChatHistory(9L), ErrorCode.NOT_FOUND_ERROR, "消息不存在");

        ChatHistory history = ChatHistory.builder().id(9L).message("full").build();
        when(mapper.selectOneById(9L)).thenReturn(history);
        ChatHistoryVO vo = service.getAdminChatHistory(9L);

        assertThat(vo.getMessage()).isEqualTo("full");
    }

    @Test
    void listMyTurns_空appIds_短路返回空页() {
        when(appService.list(any(QueryWrapper.class))).thenReturn(List.of());

        Page<MyTurnVO> page = service.listMyTurns(User.builder().id(1L).build(), 10, null);

        assertThat(page.getRecords()).isEmpty();
        assertThat(page.getTotalRow()).isZero();
        verify(mapper, never()).selectMyTurns(any(), any(), org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void listMyTurns_参数校验_正常查询并填充应用名() {
        assertBizError(() -> service.listMyTurns(null, 10, null), ErrorCode.NOT_LOGIN_ERROR, "未登录");
        assertBizError(() -> service.listMyTurns(User.builder().id(1L).build(), 0, null),
                ErrorCode.PARAMS_ERROR, "页面大小必须在1-50之间");
        assertBizError(() -> service.listMyTurns(User.builder().id(1L).build(), 51, null),
                ErrorCode.PARAMS_ERROR, "页面大小必须在1-50之间");

        when(appService.list(any(QueryWrapper.class))).thenReturn(List.of(App.builder().id(5L).build()));
        MyTurnVO turn = new MyTurnVO();
        turn.setId(3L);
        turn.setAppId(5L);
        turn.setMessagePreview("hi");
        LocalDateTime cursor = LocalDateTime.of(2026, 12, 1, 0, 0);
        when(mapper.selectMyTurns(any(), eq(cursor), eq(10))).thenReturn(List.of(turn));
        when(appService.listByIds(any())).thenReturn(List.of(App.builder().id(5L).appName("博客").build()));

        Page<MyTurnVO> page = service.listMyTurns(User.builder().id(1L).build(), 10, cursor);

        assertThat(page.getRecords()).containsExactly(turn);
        assertThat(turn.getAppName()).isEqualTo("博客");
        assertThat(page.getTotalRow()).isZero();
    }
}
