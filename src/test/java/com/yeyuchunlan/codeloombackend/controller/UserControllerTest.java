package com.yeyuchunlan.codeloombackend.controller;

import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.DeleteRequest;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserAddRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserLoginRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserPasswordUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserRegisterRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserSelfUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.LoginUserVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserControllerTest {

    private UserController controller;
    private UserService userService;

    @BeforeEach
    void setUp() {
        controller = new UserController();
        userService = mock(UserService.class);
        ReflectionTestUtils.setField(controller, "userService", userService);
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart)
                .extracting("code").isEqualTo(code.getCode());
    }

    @Test
    void userRegister_null请求_抛参数异常() {
        assertThatThrownBy(() -> controller.userRegister(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void userRegister_成功_委托服务并返回ID() {
        UserRegisterRequest request = new UserRegisterRequest();
        request.setUserAccount("abcd");
        request.setUserPassword("password1");
        request.setCheckPassword("password1");
        when(userService.userRegister("abcd", "password1", "password1")).thenReturn(88L);

        BaseResponse<Long> response = controller.userRegister(request);

        assertThat(response.getCode()).isZero();
        assertThat(response.getData()).isEqualTo(88L);
    }

    @Test
    void userLogin_null请求_抛参数异常_正常委托返回VO() {
        assertThatThrownBy(() -> controller.userLogin(null, new MockHttpServletRequest()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        UserLoginRequest request = new UserLoginRequest();
        request.setUserAccount("abcd");
        request.setUserPassword("password1");
        HttpServletRequest httpRequest = new MockHttpServletRequest();
        LoginUserVO vo = new LoginUserVO();
        vo.setId(5L);
        when(userService.userLogin("abcd", "password1", httpRequest)).thenReturn(vo);

        BaseResponse<LoginUserVO> response = controller.userLogin(request, httpRequest);

        assertThat(response.getCode()).isZero();
        assertThat(response.getData()).isSameAs(vo);
    }

    @Test
    void getLoginUser_委托服务并返回脱敏VO() {
        HttpServletRequest request = new MockHttpServletRequest();
        User user = User.builder().id(5L).build();
        LoginUserVO vo = new LoginUserVO();
        vo.setId(5L);
        when(userService.getLoginUser(request)).thenReturn(user);
        when(userService.getLoginUserVO(user)).thenReturn(vo);

        BaseResponse<LoginUserVO> response = controller.getLoginUser(request);

        assertThat(response.getData()).isSameAs(vo);
    }

    @Test
    void userLogout_null请求_抛参数异常_正常委托() {
        assertThatThrownBy(() -> controller.userLogout(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        HttpServletRequest request = new MockHttpServletRequest();
        when(userService.userLogout(request)).thenReturn(true);

        BaseResponse<Boolean> response = controller.userLogout(request);

        assertThat(response.getData()).isTrue();
    }

    @Test
    void addUser_null请求_抛参数异常() {
        assertThatThrownBy(() -> controller.addUser(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void addUser_成功_使用默认密码哈希并返回新用户ID() {
        UserAddRequest request = new UserAddRequest();
        request.setUserAccount("newuser");
        request.setUserName("新用户");
        request.setUserRole("user");
        when(userService.getEncryptPassword("12345678")).thenReturn("ENCODED");
        when(userService.save(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(99L);
            return true;
        });

        BaseResponse<Long> response = controller.addUser(request);

        assertThat(response.getData()).isEqualTo(99L);
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userService).save(captor.capture());
        User saved = captor.getValue();
        assertThat(saved.getUserAccount()).isEqualTo("newuser");
        assertThat(saved.getUserName()).isEqualTo("新用户");
        assertThat(saved.getUserRole()).isEqualTo("user");
        assertThat(saved.getUserPassword()).isEqualTo("ENCODED");
    }

    @Test
    void addUser_保存失败_抛操作异常() {
        when(userService.getEncryptPassword("12345678")).thenReturn("ENCODED");
        when(userService.save(any(User.class))).thenReturn(false);

        assertBizError(() -> controller.addUser(new UserAddRequest()), ErrorCode.OPERATION_ERROR, "操作失败");
    }

    @Test
    void deleteUser_请求非法_抛参数异常() {
        assertThatThrownBy(() -> controller.deleteUser(null, new MockHttpServletRequest()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        DeleteRequest request = new DeleteRequest();
        assertThatThrownBy(() -> controller.deleteUser(request, new MockHttpServletRequest()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        request.setId(0L);
        assertThatThrownBy(() -> controller.deleteUser(request, new MockHttpServletRequest()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void deleteUser_不能删除自己() {
        HttpServletRequest request = new MockHttpServletRequest();
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(1L);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());

        assertBizError(() -> controller.deleteUser(deleteRequest, request),
                ErrorCode.NO_AUTH_ERROR, "不能删除自己");
        verify(userService, never()).removeById(any());
    }

    @Test
    void deleteUser_目标用户不存在_抛未找到() {
        HttpServletRequest request = new MockHttpServletRequest();
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(2L);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(userService.getById(2L)).thenReturn(null);

        assertBizError(() -> controller.deleteUser(deleteRequest, request),
                ErrorCode.NOT_FOUND_ERROR, "用户不存在");
    }

    @Test
    void deleteUser_最后一个管理员_拒绝删除() {
        HttpServletRequest request = new MockHttpServletRequest();
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(2L);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(userService.getById(2L)).thenReturn(User.builder().id(2L).userRole(UserConstant.ADMIN_ROLE).build());
        when(userService.count(any(QueryWrapper.class))).thenReturn(1L);

        assertBizError(() -> controller.deleteUser(deleteRequest, request),
                ErrorCode.OPERATION_ERROR, "不能删除最后一个管理员");
        verify(userService, never()).removeById(any());
    }

    @Test
    void deleteUser_管理员且还有其他管理员_删除成功() {
        HttpServletRequest request = new MockHttpServletRequest();
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(2L);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(userService.getById(2L)).thenReturn(User.builder().id(2L).userRole(UserConstant.ADMIN_ROLE).build());
        when(userService.count(any(QueryWrapper.class))).thenReturn(2L);
        when(userService.removeById(2L)).thenReturn(true);

        BaseResponse<Boolean> response = controller.deleteUser(deleteRequest, request);

        assertThat(response.getData()).isTrue();
        verify(userService).removeById(2L);
    }

    @Test
    void deleteUser_普通用户_直接删除() {
        HttpServletRequest request = new MockHttpServletRequest();
        DeleteRequest deleteRequest = new DeleteRequest();
        deleteRequest.setId(3L);
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(1L).build());
        when(userService.getById(3L)).thenReturn(User.builder().id(3L).userRole(UserConstant.DEFAULT_ROLE).build());
        when(userService.removeById(3L)).thenReturn(true);

        BaseResponse<Boolean> response = controller.deleteUser(deleteRequest, request);

        assertThat(response.getData()).isTrue();
        verify(userService, never()).count(any(QueryWrapper.class));
    }

    @Test
    void updateUser_请求非法_抛参数异常() {
        assertThatThrownBy(() -> controller.updateUser(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThatThrownBy(() -> controller.updateUser(new UserUpdateRequest()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void updateUser_成功_复制属性并更新() {
        UserUpdateRequest request = new UserUpdateRequest();
        request.setId(5L);
        request.setUserName("改名");
        when(userService.updateById(any(User.class))).thenReturn(true);

        BaseResponse<Boolean> response = controller.updateUser(request);

        assertThat(response.getData()).isTrue();
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userService).updateById(captor.capture());
        assertThat(captor.getValue().getId()).isEqualTo(5L);
        assertThat(captor.getValue().getUserName()).isEqualTo("改名");
    }

    @Test
    void updateUser_更新失败_抛操作异常() {
        UserUpdateRequest request = new UserUpdateRequest();
        request.setId(5L);
        when(userService.updateById(any(User.class))).thenReturn(false);

        assertBizError(() -> controller.updateUser(request), ErrorCode.OPERATION_ERROR, "操作失败");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void listUserVOByPage_null请求_抛参数异常_正常分页() {
        assertThatThrownBy(() -> controller.listUserVOByPage(null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        UserQueryRequest request = new UserQueryRequest();
        request.setPageNum(2);
        request.setPageSize(10);
        Page<User> userPage = new Page<>(List.of(User.builder().id(1L).build()), 2, 10, 11);
        when(userService.getQueryWrapper(request)).thenReturn(QueryWrapper.create());
        when(userService.page(any(Page.class), any(QueryWrapper.class))).thenReturn(userPage);
        UserVO vo = new UserVO();
        vo.setId(1L);
        when(userService.getUserVOList(any())).thenReturn(List.of(vo));

        BaseResponse<Page<UserVO>> response = controller.listUserVOByPage(request);

        assertThat(response.getCode()).isZero();
        assertThat(response.getData().getTotalRow()).isEqualTo(11L);
        assertThat(response.getData().getRecords()).containsExactly(vo);
    }

    @Test
    void updateSelf_null请求_抛参数异常_正常委托() {
        assertThatThrownBy(() -> controller.updateSelf(null, new MockHttpServletRequest()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        HttpServletRequest request = new MockHttpServletRequest();
        UserSelfUpdateRequest selfRequest = new UserSelfUpdateRequest();
        selfRequest.setUserName("昵称");
        User loginUser = User.builder().id(5L).build();
        when(userService.getLoginUser(request)).thenReturn(loginUser);
        when(userService.updateSelf(selfRequest, loginUser)).thenReturn(true);

        BaseResponse<Boolean> response = controller.updateSelf(selfRequest, request);

        assertThat(response.getData()).isTrue();
    }

    @Test
    void updatePassword_请求非法_抛参数异常() {
        HttpServletRequest request = new MockHttpServletRequest();
        assertThatThrownBy(() -> controller.updatePassword(null, request))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());

        UserPasswordUpdateRequest blank = new UserPasswordUpdateRequest();
        blank.setOldPassword("");
        blank.setNewPassword("newPassword1");
        blank.setCheckPassword("newPassword1");
        assertBizError(() -> controller.updatePassword(blank, request), ErrorCode.PARAMS_ERROR, "参数为空");

        UserPasswordUpdateRequest shortPassword = new UserPasswordUpdateRequest();
        shortPassword.setOldPassword("old");
        shortPassword.setNewPassword("1234567");
        shortPassword.setCheckPassword("1234567");
        assertBizError(() -> controller.updatePassword(shortPassword, request), ErrorCode.PARAMS_ERROR, "新密码至少 8 位");

        UserPasswordUpdateRequest mismatch = new UserPasswordUpdateRequest();
        mismatch.setOldPassword("old");
        mismatch.setNewPassword("newPassword1");
        mismatch.setCheckPassword("newPassword2");
        assertBizError(() -> controller.updatePassword(mismatch, request), ErrorCode.PARAMS_ERROR, "两次输入的新密码不一致");
    }

    @Test
    void updatePassword_成功_委托修改当前用户密码() {
        HttpServletRequest request = new MockHttpServletRequest();
        UserPasswordUpdateRequest passwordRequest = new UserPasswordUpdateRequest();
        passwordRequest.setOldPassword("oldPassword1");
        passwordRequest.setNewPassword("newPassword1");
        passwordRequest.setCheckPassword("newPassword1");
        when(userService.getLoginUser(request)).thenReturn(User.builder().id(5L).build());
        when(userService.changePassword(5L, "oldPassword1", "newPassword1")).thenReturn(true);

        BaseResponse<Boolean> response = controller.updatePassword(passwordRequest, request);

        assertThat(response.getData()).isTrue();
        verify(userService).changePassword(5L, "oldPassword1", "newPassword1");
    }

    @Test
    void uploadAvatar_委托服务并返回头像地址() {
        HttpServletRequest request = new MockHttpServletRequest();
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[]{1});
        User loginUser = User.builder().id(5L).build();
        when(userService.getLoginUser(request)).thenReturn(loginUser);
        when(userService.uploadAvatar(file, loginUser)).thenReturn("https://cos/avatar.png");

        BaseResponse<String> response = controller.uploadAvatar(file, request);

        assertThat(response.getData()).isEqualTo("https://cos/avatar.png");
        verify(userService).uploadAvatar(file, loginUser);
    }
}
