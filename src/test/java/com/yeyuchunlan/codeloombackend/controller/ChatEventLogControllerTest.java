package com.yeyuchunlan.codeloombackend.controller;

import com.mybatisflex.core.paginate.Page;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.dto.event.ChatEventAppQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.event.ChatEventQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.event.ChatTurnQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.ChatEventLog;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventAppSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatEventSummaryVO;
import com.yeyuchunlan.codeloombackend.model.vo.ChatTurnSummaryVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.ChatEventLogService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ChatEventLogControllerTest {

    private ChatEventLogController controller;
    private ChatEventLogService eventLogService;
    private AppService appService;

    @BeforeEach
    void setUp() {
        controller = new ChatEventLogController();
        eventLogService = mock(ChatEventLogService.class);
        appService = mock(AppService.class);
        ReflectionTestUtils.setField(controller, "chatEventLogService", eventLogService);
        ReflectionTestUtils.setField(controller, "appService", appService);
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void listAppSummaryByPage_null请求_抛参数异常() {
        assertThatThrownBy(() -> controller.listAppSummaryByPage(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void listAppSummaryByPage_分页参数不合法_抛参数异常() {
        ChatEventAppQueryRequest request = new ChatEventAppQueryRequest();
        request.setPageNum(0);
        request.setPageSize(10);
        assertBizError(() -> controller.listAppSummaryByPage(request), ErrorCode.PARAMS_ERROR, "分页参数不合法");

        request.setPageNum(1);
        request.setPageSize(51);
        assertBizError(() -> controller.listAppSummaryByPage(request), ErrorCode.PARAMS_ERROR, "分页参数不合法");
    }

    @Test
    void listAppSummaryByPage_成功_裁剪关键字并补齐应用信息() {
        ChatEventAppQueryRequest request = new ChatEventAppQueryRequest();
        request.setPageNum(1);
        request.setPageSize(10);
        request.setKeyword("  咖啡  ");
        ChatEventAppSummaryVO record1 = new ChatEventAppSummaryVO();
        record1.setAppId(1L);
        ChatEventAppSummaryVO record2 = new ChatEventAppSummaryVO();
        record2.setAppId(2L);
        ChatEventAppSummaryVO record3 = new ChatEventAppSummaryVO();
        record3.setAppId(3L);
        Page<ChatEventAppSummaryVO> page = new Page<>(List.of(record1, record2, record3), 1, 10, 3);
        when(eventLogService.listAppSummaryPage("咖啡", 1, 10)).thenReturn(page);
        when(appService.listByIds(anyList())).thenReturn(List.of(
                App.builder().id(1L).appName("咖啡店").codeGenType("html").userId(7L).build(),
                App.builder().id(2L).appName("应用2").codeGenType("vue_project").userId(8L).build()));

        BaseResponse<Page<ChatEventAppSummaryVO>> response = controller.listAppSummaryByPage(request);

        assertThat(record1.getAppName()).isEqualTo("咖啡店");
        assertThat(record1.getCodeGenType()).isEqualTo("html");
        assertThat(record1.getUserId()).isEqualTo(7L);
        assertThat(record2.getAppName()).isEqualTo("应用2");
        assertThat(record3.getAppName()).isNull();
        assertThat(response.getData().getTotalRow()).isEqualTo(3L);
    }

    @Test
    void listAppSummaryByPage_空白关键字_转为null() {
        ChatEventAppQueryRequest request = new ChatEventAppQueryRequest();
        request.setPageNum(1);
        request.setPageSize(10);
        request.setKeyword("   ");
        Page<ChatEventAppSummaryVO> page = new Page<>(List.of(), 1, 10, 0);
        when(eventLogService.listAppSummaryPage(null, 1, 10)).thenReturn(page);

        controller.listAppSummaryByPage(request);

        verify(eventLogService).listAppSummaryPage(null, 1, 10);
        verify(appService, never()).listByIds(anyList());
    }

    @Test
    void listTurnSummaryByPage_参数非法_抛参数异常() {
        assertThatThrownBy(() -> controller.listTurnSummaryByPage(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        ChatTurnQueryRequest request = new ChatTurnQueryRequest();
        assertBizError(() -> controller.listTurnSummaryByPage(request), ErrorCode.PARAMS_ERROR, "应用ID无效");
        request.setAppId(0L);
        assertBizError(() -> controller.listTurnSummaryByPage(request), ErrorCode.PARAMS_ERROR, "应用ID无效");
        request.setAppId(5L);
        request.setPageNum(1);
        request.setPageSize(51);
        assertBizError(() -> controller.listTurnSummaryByPage(request), ErrorCode.PARAMS_ERROR, "分页参数不合法");
    }

    @Test
    void listTurnSummaryByPage_成功_委托服务() {
        ChatTurnQueryRequest request = new ChatTurnQueryRequest();
        request.setAppId(5L);
        request.setPageNum(2);
        request.setPageSize(10);
        ChatTurnSummaryVO vo = new ChatTurnSummaryVO();
        vo.setTurnId("t1");
        Page<ChatTurnSummaryVO> page = new Page<>(List.of(vo), 2, 10, 1);
        when(eventLogService.listTurnSummaryPage(5L, 2, 10)).thenReturn(page);

        BaseResponse<Page<ChatTurnSummaryVO>> response = controller.listTurnSummaryByPage(request);

        assertThat(response.getData().getRecords()).containsExactly(vo);
        verify(eventLogService).listTurnSummaryPage(5L, 2, 10);
    }

    @Test
    void listTurnEvents_参数非法_抛参数异常() {
        assertThatThrownBy(() -> controller.listTurnEvents(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        ChatEventQueryRequest request = new ChatEventQueryRequest();
        request.setAppId(0L);
        assertBizError(() -> controller.listTurnEvents(request), ErrorCode.PARAMS_ERROR, "应用ID无效");
        request.setAppId(5L);
        request.setTurnId("  ");
        assertBizError(() -> controller.listTurnEvents(request), ErrorCode.PARAMS_ERROR, "轮次ID不能为空");
    }

    @Test
    void listTurnEvents_成功_委托服务() {
        ChatEventQueryRequest request = new ChatEventQueryRequest();
        request.setAppId(5L);
        request.setTurnId("t1");
        List<ChatEventSummaryVO> events = List.of(new ChatEventSummaryVO());
        when(eventLogService.listTurnEvents(5L, "t1")).thenReturn(events);

        BaseResponse<List<ChatEventSummaryVO>> response = controller.listTurnEvents(request);

        assertThat(response.getData()).isSameAs(events);
    }

    @Test
    void getEventById_参数非法或不存在() {
        assertBizError(() -> controller.getEventById(null), ErrorCode.PARAMS_ERROR, "事件ID无效");
        assertBizError(() -> controller.getEventById(0L), ErrorCode.PARAMS_ERROR, "事件ID无效");
        when(eventLogService.getById(5L)).thenReturn(null);
        assertBizError(() -> controller.getEventById(5L), ErrorCode.NOT_FOUND_ERROR, "事件不存在");
    }

    @Test
    void getEventById_成功_返回事件() {
        ChatEventLog event = ChatEventLog.builder().id(5L).build();
        when(eventLogService.getById(5L)).thenReturn(event);

        BaseResponse<ChatEventLog> response = controller.getEventById(5L);

        assertThat(response.getData()).isSameAs(event);
    }
}
