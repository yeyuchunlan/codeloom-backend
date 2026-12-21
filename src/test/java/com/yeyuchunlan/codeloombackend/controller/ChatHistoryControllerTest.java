package com.yeyuchunlan.codeloombackend.controller;

import com.mybatisflex.core.paginate.Page;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.dto.chathistory.ChatHistoryQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryAdminVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryVO;
import com.yeyuchunlan.codeloombackend.model.vo.MyTurnVO;
import com.yeyuchunlan.codeloombackend.service.ChatHistoryService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatHistoryControllerTest {

    private ChatHistoryController controller;
    private ChatHistoryService chatHistoryService;
    private UserService userService;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        controller = new ChatHistoryController();
        chatHistoryService = mock(ChatHistoryService.class);
        userService = mock(UserService.class);
        ReflectionTestUtils.setField(controller, "chatHistoryService", chatHistoryService);
        ReflectionTestUtils.setField(controller, "userService", userService);
        request = new MockHttpServletRequest();
    }

    @Test
    void listAppChatHistory_委托服务并转换VO分页() {
        User loginUser = User.builder().id(1L).build();
        LocalDateTime cursor = LocalDateTime.of(2026, 1, 1, 0, 0);
        ChatHistory history = ChatHistory.builder().id(9L).message("hi").build();
        Page<ChatHistory> page = new Page<>(List.of(history), 1, 10, 1);
        ChatHistoryVO vo = new ChatHistoryVO();
        vo.setId(9L);
        when(userService.getLoginUser(request)).thenReturn(loginUser);
        when(chatHistoryService.listAppChatHistoryByPage(5L, 10, cursor, loginUser)).thenReturn(page);
        when(chatHistoryService.getChatHistoryVOList(List.of(history))).thenReturn(List.of(vo));

        BaseResponse<Page<ChatHistoryVO>> response =
                controller.listAppChatHistory(5L, 10, cursor, request);

        assertThat(response.getData().getTotalRow()).isEqualTo(1L);
        assertThat(response.getData().getRecords()).containsExactly(vo);
        verify(chatHistoryService).listAppChatHistoryByPage(5L, 10, cursor, loginUser);
    }

    @Test
    void listAllChatHistoryByPageForAdmin_null请求_抛参数异常() {
        assertThatThrownBy(() -> controller.listAllChatHistoryByPageForAdmin(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void listAllChatHistoryByPageForAdmin_分页超限或非法排序_抛参数异常() {
        ChatHistoryQueryRequest bigPage = new ChatHistoryQueryRequest();
        bigPage.setPageSize(51);
        assertThatThrownBy(() -> controller.listAllChatHistoryByPageForAdmin(bigPage))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("每页最多 50 条")
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        ChatHistoryQueryRequest badSort = new ChatHistoryQueryRequest();
        badSort.setSortField("message");
        assertThatThrownBy(() -> controller.listAllChatHistoryByPageForAdmin(badSort))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("不支持的排序字段")
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void listAllChatHistoryByPageForAdmin_成功_委托服务返回预览分页() {
        ChatHistoryQueryRequest queryRequest = new ChatHistoryQueryRequest();
        queryRequest.setPageNum(2);
        queryRequest.setPageSize(20);
        ChatHistoryAdminVO vo = new ChatHistoryAdminVO();
        vo.setId(9L);
        vo.setMessagePreview("hi");
        Page<ChatHistoryAdminVO> page = new Page<>(List.of(vo), 2, 20, 1);
        when(chatHistoryService.listAdminChatHistoryPage(queryRequest)).thenReturn(page);

        BaseResponse<Page<ChatHistoryAdminVO>> response =
                controller.listAllChatHistoryByPageForAdmin(queryRequest);

        assertThat(response.getData().getPageNumber()).isEqualTo(2);
        assertThat(response.getData().getRecords()).containsExactly(vo);
        verify(chatHistoryService).listAdminChatHistoryPage(queryRequest);
    }

    @Test
    void getChatHistoryById_id非法_抛参数异常_正常委托() {
        assertBizError(() -> controller.getChatHistoryById(0L), ErrorCode.PARAMS_ERROR, "消息ID无效");
        ChatHistoryVO vo = new ChatHistoryVO();
        vo.setId(9L);
        when(chatHistoryService.getAdminChatHistory(9L)).thenReturn(vo);

        BaseResponse<ChatHistoryVO> response = controller.getChatHistoryById(9L);

        assertThat(response.getData()).isSameAs(vo);
    }

    @Test
    void listMyTurns_委托服务强制当前用户() {
        User loginUser = User.builder().id(1L).build();
        LocalDateTime cursor = LocalDateTime.of(2026, 1, 1, 0, 0);
        MyTurnVO turn = new MyTurnVO();
        turn.setId(3L);
        Page<MyTurnVO> page = new Page<>(List.of(turn), 1, 10, 0);
        when(userService.getLoginUser(request)).thenReturn(loginUser);
        when(chatHistoryService.listMyTurns(loginUser, 10, cursor)).thenReturn(page);

        BaseResponse<Page<MyTurnVO>> response = controller.listMyTurns(10, cursor, request);

        assertThat(response.getData().getRecords()).containsExactly(turn);
        verify(chatHistoryService).listMyTurns(loginUser, 10, cursor);
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }
}
