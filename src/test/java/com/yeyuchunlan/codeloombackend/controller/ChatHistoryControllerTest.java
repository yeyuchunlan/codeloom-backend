package com.yeyuchunlan.codeloombackend.controller;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.dto.chathistory.ChatHistoryQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.ChatHistory;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.ChatHistoryVO;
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
import static org.mockito.ArgumentMatchers.any;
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
    void listAllChatHistoryByPageForAdmin_成功_转换VO分页() {
        ChatHistoryQueryRequest queryRequest = new ChatHistoryQueryRequest();
        queryRequest.setPageNum(2);
        queryRequest.setPageSize(20);
        ChatHistory history = ChatHistory.builder().id(9L).message("hi").build();
        Page<ChatHistory> page = new Page<>(List.of(history), 2, 20, 1);
        ChatHistoryVO vo = new ChatHistoryVO();
        vo.setId(9L);
        when(chatHistoryService.getQueryWrapper(queryRequest)).thenReturn(QueryWrapper.create());
        when(chatHistoryService.page(any(Page.class), any(QueryWrapper.class))).thenReturn(page);
        when(chatHistoryService.getChatHistoryVOList(List.of(history))).thenReturn(List.of(vo));

        BaseResponse<Page<ChatHistoryVO>> response =
                controller.listAllChatHistoryByPageForAdmin(queryRequest);

        assertThat(response.getData().getPageNumber()).isEqualTo(2);
        assertThat(response.getData().getRecords()).containsExactly(vo);
    }
}
