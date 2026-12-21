package com.yeyuchunlan.codeloombackend.controller;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.DeleteRequest;
import com.yeyuchunlan.codeloombackend.constant.AppConstant;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppAddRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppAdminUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.app.AppUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.AppVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppControllerTest {

    private AppController controller;
    private AppService appService;
    private UserService userService;
    private HttpServletRequest request;

    @BeforeEach
    void setUp() {
        controller = new AppController();
        appService = mock(AppService.class);
        userService = mock(UserService.class);
        ReflectionTestUtils.setField(controller, "appService", appService);
        ReflectionTestUtils.setField(controller, "userService", userService);
        request = new MockHttpServletRequest();
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void addApp_null请求_抛参数异常_正常委托() {
        assertThatThrownBy(() -> controller.addApp(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        AppAddRequest addRequest = new AppAddRequest();
        addRequest.setInitPrompt("做个官网");
        User loginUser = User.builder().id(1L).build();
        when(userService.getLoginUser(request)).thenReturn(loginUser);
        when(appService.createApp(addRequest, loginUser)).thenReturn(88L);

        BaseResponse<Long> response = controller.addApp(addRequest, request);

        assertThat(response.getData()).isEqualTo(88L);
    }

    @Test
    void updateApp_请求非法_抛参数异常() {
        assertThatThrownBy(() -> controller.updateApp(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThatThrownBy(() -> controller.updateApp(new AppUpdateRequest(), request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void updateApp_应用不存在_抛未找到() {
        AppUpdateRequest updateRequest = new AppUpdateRequest();
        updateRequest.setId(5L);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(appService.getById(5L)).thenReturn(null);

        assertBizError(() -> controller.updateApp(updateRequest, request), ErrorCode.NOT_FOUND_ERROR, "请求数据不存在");
    }

    @Test
    void updateApp_非本人_抛无权限() {
        AppUpdateRequest updateRequest = new AppUpdateRequest();
        updateRequest.setId(5L);
        updateRequest.setAppName("新名称");
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(2L).build());

        assertBizError(() -> controller.updateApp(updateRequest, request), ErrorCode.NO_AUTH_ERROR, "无权限");
        verify(appService, never()).updateById(any(App.class));
    }

    @Test
    void updateApp_本人成功_更新名称与编辑时间() {
        AppUpdateRequest updateRequest = new AppUpdateRequest();
        updateRequest.setId(5L);
        updateRequest.setAppName("新名称");
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(1L).build());
        when(appService.updateById(any(App.class))).thenReturn(true);

        BaseResponse<Boolean> response = controller.updateApp(updateRequest, request);

        assertThat(response.getData()).isTrue();
        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(appService).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(5L);
        assertThat(captor.getValue().getAppName()).isEqualTo("新名称");
        assertThat(captor.getValue().getEditTime()).isNotNull();
    }

    @Test
    void updateApp_更新失败_抛操作异常() {
        AppUpdateRequest updateRequest = new AppUpdateRequest();
        updateRequest.setId(5L);
        updateRequest.setAppName("新名称");
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(1L).build());
        when(appService.updateById(any(App.class))).thenReturn(false);

        assertBizError(() -> controller.updateApp(updateRequest, request), ErrorCode.OPERATION_ERROR, "操作失败");
    }

    @Test
    void deleteApp_请求非法_抛参数异常() {
        assertThatThrownBy(() -> controller.deleteApp(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        DeleteRequest deleteRequest = new DeleteRequest();
        assertThatThrownBy(() -> controller.deleteApp(deleteRequest, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        deleteRequest.setId(0L);
        assertThatThrownBy(() -> controller.deleteApp(deleteRequest, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void deleteApp_应用不存在_抛未找到() {
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(5L);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(appService.getById(5L)).thenReturn(null);

        assertBizError(() -> controller.deleteApp(deleteRequest, request), ErrorCode.NOT_FOUND_ERROR, "请求数据不存在");
    }

    @Test
    void deleteApp_非本人非管理员_抛无权限() {
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(5L);
        when(userService.getLoginUser(request)).thenReturn(
                User.builder().id(1L).userRole(UserConstant.DEFAULT_ROLE).build());
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(2L).build());

        assertBizError(() -> controller.deleteApp(deleteRequest, request), ErrorCode.NO_AUTH_ERROR, "无权限");
        verify(appService, never()).removeById(any());
    }

    @Test
    void deleteApp_本人可删除_管理员可删除他人应用() {
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(5L);
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).userId(1L).build());
        when(appService.removeById(5L)).thenReturn(true);

        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        assertThat(controller.deleteApp(deleteRequest, request).getData()).isTrue();

        when(userService.getLoginUser(request)).thenReturn(
                User.builder().id(9L).userRole(UserConstant.ADMIN_ROLE).build());
        assertThat(controller.deleteApp(deleteRequest, request).getData()).isTrue();
    }

    @Test
    void getAppVOById_id非法_抛参数异常_应用不存在_抛未找到() {
        assertBizError(() -> controller.getAppVOById(0L, request), ErrorCode.PARAMS_ERROR, "请求参数错误");
        when(userService.getLoginUser(request)).thenReturn(
                User.builder().id(1L).userRole(UserConstant.DEFAULT_ROLE).build());
        when(appService.getById(5L)).thenReturn(null);
        assertBizError(() -> controller.getAppVOById(5L, request), ErrorCode.NOT_FOUND_ERROR, "请求数据不存在");
    }

    @Test
    void getAppVOById_未登录_抛未登录() {
        when(userService.getLoginUser(request))
                .thenThrow(new BusinessException(ErrorCode.NOT_LOGIN_ERROR));

        assertBizError(() -> controller.getAppVOById(5L, request), ErrorCode.NOT_LOGIN_ERROR, "未登录");
    }

    @Test
    void getAppVOById_本人非精选_可见() {
        User owner = User.builder().id(1L).userRole(UserConstant.DEFAULT_ROLE).build();
        App app = App.builder().id(5L).userId(1L).priority(0).build();
        AppVO vo = new AppVO();
        vo.setId(5L);
        when(userService.getLoginUser(request)).thenReturn(owner);
        when(appService.getById(5L)).thenReturn(app);
        when(appService.getAppVO(app)).thenReturn(vo);

        BaseResponse<AppVO> response = controller.getAppVOById(5L, request);

        assertThat(response.getData()).isSameAs(vo);
    }

    @Test
    void getAppVOById_他人非精选_抛无权限() {
        User other = User.builder().id(2L).userRole(UserConstant.DEFAULT_ROLE).build();
        App app = App.builder().id(5L).userId(1L).priority(0).build();
        when(userService.getLoginUser(request)).thenReturn(other);
        when(appService.getById(5L)).thenReturn(app);

        assertBizError(() -> controller.getAppVOById(5L, request), ErrorCode.NO_AUTH_ERROR, "无权限");
        verify(appService, never()).getAppVO(any(App.class));
    }

    @Test
    void getAppVOById_他人精选_可见() {
        User other = User.builder().id(2L).userRole(UserConstant.DEFAULT_ROLE).build();
        App app = App.builder().id(5L).userId(1L).priority(AppConstant.GOOD_APP_PRIORITY).build();
        AppVO vo = new AppVO();
        vo.setId(5L);
        when(userService.getLoginUser(request)).thenReturn(other);
        when(appService.getById(5L)).thenReturn(app);
        when(appService.getAppVO(app)).thenReturn(vo);

        BaseResponse<AppVO> response = controller.getAppVOById(5L, request);

        assertThat(response.getData()).isSameAs(vo);
    }

    @Test
    void getAppVOById_管理员可看他人非精选() {
        User admin = User.builder().id(9L).userRole(UserConstant.ADMIN_ROLE).build();
        App app = App.builder().id(5L).userId(1L).priority(0).build();
        AppVO vo = new AppVO();
        vo.setId(5L);
        when(userService.getLoginUser(request)).thenReturn(admin);
        when(appService.getById(5L)).thenReturn(app);
        when(appService.getAppVO(app)).thenReturn(vo);

        BaseResponse<AppVO> response = controller.getAppVOById(5L, request);

        assertThat(response.getData()).isSameAs(vo);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listMyAppVOByPage_null请求_抛参数异常_每页超限_抛参数异常() {
        assertThatThrownBy(() -> controller.listMyAppVOByPage(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        AppQueryRequest queryRequest = new AppQueryRequest();
        queryRequest.setPageSize(21);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        assertBizError(() -> controller.listMyAppVOByPage(queryRequest, request),
                ErrorCode.PARAMS_ERROR, "每页最多查询 20 个应用");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listMyAppVOByPage_成功_强制按当前用户过滤并转换分页() {
        AppQueryRequest queryRequest = new AppQueryRequest();
        queryRequest.setPageNum(2);
        queryRequest.setPageSize(10);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(5L).build());
        Page<App> appPage = new Page<>(List.of(App.builder().id(1L).build()), 2, 10, 12);
        AppVO vo = new AppVO();
        vo.setId(1L);
        when(appService.getQueryWrapper(queryRequest)).thenReturn(QueryWrapper.create());
        when(appService.page(any(Page.class), any(QueryWrapper.class))).thenReturn(appPage);
        when(appService.getAppVOList(anyList())).thenReturn(List.of(vo));

        BaseResponse<Page<AppVO>> response = controller.listMyAppVOByPage(queryRequest, request);

        assertThat(queryRequest.getUserId()).isEqualTo(5L);
        assertThat(response.getData().getTotalRow()).isEqualTo(12L);
        assertThat(response.getData().getRecords()).containsExactly(vo);
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listGoodAppVOByPage_null请求_抛参数异常_每页超限_抛参数异常() {
        assertThatThrownBy(() -> controller.listGoodAppVOByPage(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        AppQueryRequest queryRequest = new AppQueryRequest();
        queryRequest.setPageSize(21);
        assertBizError(() -> controller.listGoodAppVOByPage(queryRequest),
                ErrorCode.PARAMS_ERROR, "每页最多查询 20 个应用");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listGoodAppVOByPage_成功_设置精选优先级并分页() {
        AppQueryRequest queryRequest = new AppQueryRequest();
        queryRequest.setPageNum(1);
        queryRequest.setPageSize(10);
        Page<App> appPage = new Page<>(List.of(App.builder().id(1L).build()), 1, 10, 1);
        AppVO vo = new AppVO();
        vo.setId(1L);
        when(appService.getQueryWrapper(queryRequest)).thenReturn(QueryWrapper.create());
        when(appService.page(any(Page.class), any(QueryWrapper.class))).thenReturn(appPage);
        when(appService.getAppVOList(anyList())).thenReturn(List.of(vo));

        BaseResponse<Page<AppVO>> response = controller.listGoodAppVOByPage(queryRequest);

        assertThat(queryRequest.getPriority()).isEqualTo(AppConstant.GOOD_APP_PRIORITY);
        assertThat(response.getData().getRecords()).containsExactly(vo);
    }

    @Test
    void deleteAppByAdmin_请求非法_抛参数异常_不存在_抛未找到() {
        assertThatThrownBy(() -> controller.deleteAppByAdmin(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(5L);
        when(appService.getById(5L)).thenReturn(null);
        assertBizError(() -> controller.deleteAppByAdmin(deleteRequest), ErrorCode.NOT_FOUND_ERROR, "请求数据不存在");
    }

    @Test
    void deleteAppByAdmin_成功_删除应用() {
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(5L);
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).build());
        when(appService.removeById(5L)).thenReturn(true);

        BaseResponse<Boolean> response = controller.deleteAppByAdmin(deleteRequest);

        assertThat(response.getData()).isTrue();
    }

    @Test
    void updateAppByAdmin_请求非法_抛参数异常_不存在_抛未找到() {
        assertThatThrownBy(() -> controller.updateAppByAdmin(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        AppAdminUpdateRequest updateRequest = new AppAdminUpdateRequest();
        updateRequest.setId(5L);
        when(appService.getById(5L)).thenReturn(null);
        assertBizError(() -> controller.updateAppByAdmin(updateRequest), ErrorCode.NOT_FOUND_ERROR, "请求数据不存在");
    }

    @Test
    void updateAppByAdmin_成功_复制属性并更新编辑时间() {
        AppAdminUpdateRequest updateRequest = new AppAdminUpdateRequest();
        updateRequest.setId(5L);
        updateRequest.setAppName("名称");
        updateRequest.setCover("https://cover");
        updateRequest.setPriority(99);
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).build());
        when(appService.updateById(any(App.class))).thenReturn(true);

        BaseResponse<Boolean> response = controller.updateAppByAdmin(updateRequest);

        assertThat(response.getData()).isTrue();
        ArgumentCaptor<App> captor = ArgumentCaptor.forClass(App.class);
        verify(appService).updateById(captor.capture());
        assertThat(captor.getValue().getAppName()).isEqualTo("名称");
        assertThat(captor.getValue().getCover()).isEqualTo("https://cover");
        assertThat(captor.getValue().getPriority()).isEqualTo(99);
        assertThat(captor.getValue().getEditTime()).isNotNull();
    }

    @Test
    void updateAppByAdmin_更新失败_抛操作异常() {
        AppAdminUpdateRequest updateRequest = new AppAdminUpdateRequest();
        updateRequest.setId(5L);
        when(appService.getById(5L)).thenReturn(App.builder().id(5L).build());
        when(appService.updateById(any(App.class))).thenReturn(false);

        assertBizError(() -> controller.updateAppByAdmin(updateRequest), ErrorCode.OPERATION_ERROR, "操作失败");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listAppVOByPageByAdmin_null请求_抛参数异常_正常分页() {
        assertThatThrownBy(() -> controller.listAppVOByPageByAdmin(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        AppQueryRequest queryRequest = new AppQueryRequest();
        queryRequest.setPageNum(1);
        queryRequest.setPageSize(10);
        Page<App> appPage = new Page<>(List.of(App.builder().id(1L).build()), 1, 10, 1);
        AppVO vo = new AppVO();
        vo.setId(1L);
        when(appService.getQueryWrapper(queryRequest)).thenReturn(QueryWrapper.create());
        when(appService.page(any(Page.class), any(QueryWrapper.class))).thenReturn(appPage);
        when(appService.getAppVOList(anyList())).thenReturn(List.of(vo));

        BaseResponse<Page<AppVO>> response = controller.listAppVOByPageByAdmin(queryRequest);

        assertThat(response.getData().getRecords()).containsExactly(vo);
    }
}
