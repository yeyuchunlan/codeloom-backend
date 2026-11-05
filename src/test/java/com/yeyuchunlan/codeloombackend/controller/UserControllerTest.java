package com.yeyuchunlan.codeloombackend.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.common.DeleteRequest;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.GlobalExceptionHandler;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserAddRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserLoginRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserRegisterRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.LoginUserVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import com.yeyuchunlan.codeloombackend.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * UserController 的 Web 层测试。
 *
 * <p>使用 standalone MockMvc：不启动 Spring 容器，只挂载 UserController 和全局异常处理器，
 * UserService 用 mock 替换。重点验证：路径映射、JSON 请求体绑定、统一返回格式、
 * 参数校验分支、异常到错误码的映射。
 *
 * <p>注意：{@code @AuthCheck} 切面不会在这里执行；权限逻辑见 AuthInterceptorTest。
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("UserController 接口测试")
class UserControllerTest {

    @Mock
    private UserService userService;

    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        UserController controller = new UserController();
        ReflectionTestUtils.setField(controller, "userService", userService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    // region 注册 / 登录 / 登出

    @Test
    @DisplayName("POST /user/register：参数透传给 Service，返回统一成功格式")
    void register_returnsSuccessEnvelope() throws Exception {
        UserRegisterRequest body = new UserRegisterRequest();
        body.setUserAccount("alice");
        body.setUserPassword("12345678");
        body.setCheckPassword("12345678");
        given(userService.userRegister("alice", "12345678", "12345678")).willReturn(1L);

        mockMvc.perform(post("/user/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(1))
                .andExpect(jsonPath("$.message").value("ok"));
    }

    @Test
    @DisplayName("POST /user/login：返回脱敏后的登录用户信息")
    void login_returnsLoginUserVO() throws Exception {
        UserLoginRequest body = new UserLoginRequest();
        body.setUserAccount("alice");
        body.setUserPassword("12345678");
        LoginUserVO vo = new LoginUserVO();
        vo.setId(1L);
        vo.setUserAccount("alice");
        vo.setUserName("无名");
        vo.setUserRole("user");
        given(userService.userLogin(eq("alice"), eq("12345678"), any())).willReturn(vo);

        mockMvc.perform(post("/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value(1))
                .andExpect(jsonPath("$.data.userAccount").value("alice"))
                .andExpect(jsonPath("$.data.userName").value("无名"));
    }

    @Test
    @DisplayName("业务异常：由全局异常处理器转成对应错误码，HTTP 状态仍为 200")
    void businessException_isMappedByGlobalHandler() throws Exception {
        UserLoginRequest body = new UserLoginRequest();
        body.setUserAccount("alice");
        body.setUserPassword("12345678");
        given(userService.userLogin(any(), any(), any()))
                .willThrow(new BusinessException(ErrorCode.PARAMS_ERROR, "用户不存在或密码错误"));

        mockMvc.perform(post("/user/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()))
                .andExpect(jsonPath("$.message").value("用户不存在或密码错误"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    @DisplayName("GET /user/get/login：返回当前登录用户")
    void getLoginUser_returnsCurrentUser() throws Exception {
        User user = User.builder().id(1L).userAccount("alice").userName("无名").userRole("user").build();
        LoginUserVO vo = new LoginUserVO();
        vo.setId(1L);
        vo.setUserAccount("alice");
        given(userService.getLoginUser(any())).willReturn(user);
        given(userService.getLoginUserVO(user)).willReturn(vo);

        mockMvc.perform(get("/user/get/login"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userAccount").value("alice"));
    }

    @Test
    @DisplayName("POST /user/logout：返回登出结果")
    void logout_returnsTrue() throws Exception {
        given(userService.userLogout(any())).willReturn(true);

        mockMvc.perform(post("/user/logout"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(true));
    }

    // endregion

    // region 管理员：新增 / 查询 / 删除 / 更新 / 分页

    @Test
    @DisplayName("POST /user/add：使用默认密码加密后保存")
    void addUser_usesDefaultPassword() throws Exception {
        UserAddRequest body = new UserAddRequest();
        body.setUserAccount("bob");
        body.setUserName("鲍勃");
        body.setUserRole("user");
        given(userService.getEncryptPassword("12345678")).willReturn("encrypted-password");
        given(userService.save(any(User.class))).willAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(9L);
            return true;
        });

        mockMvc.perform(post("/user/add")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(9));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(userService).save(saved.capture());
        assertThat(saved.getValue().getUserAccount()).isEqualTo("bob");
        assertThat(saved.getValue().getUserName()).isEqualTo("鲍勃");
        assertThat(saved.getValue().getUserPassword()).isEqualTo("encrypted-password");
    }

    @Test
    @DisplayName("POST /user/add：保存失败时返回操作失败错误码")
    void addUser_returnsOperationErrorWhenSaveFails() throws Exception {
        UserAddRequest body = new UserAddRequest();
        body.setUserAccount("bob");
        given(userService.getEncryptPassword("12345678")).willReturn("encrypted-password");
        given(userService.save(any(User.class))).willReturn(false);

        mockMvc.perform(post("/user/add")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.OPERATION_ERROR.getCode()));
    }

    @Test
    @DisplayName("GET /user/get：id 非法时返回参数错误，且不查库")
    void getUserById_rejectsNonPositiveId() throws Exception {
        mockMvc.perform(get("/user/get").param("id", "0"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()));

        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("GET /user/get：用户不存在时返回未找到")
    void getUserById_returnsNotFoundWhenMissing() throws Exception {
        given(userService.getById(1L)).willReturn(null);

        mockMvc.perform(get("/user/get").param("id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.NOT_FOUND_ERROR.getCode()));
    }

    @Test
    @DisplayName("GET /user/get：管理员查询返回未脱敏用户")
    void getUserById_returnsUser() throws Exception {
        User user = User.builder().id(1L).userAccount("alice").userPassword("encrypted-password").build();
        given(userService.getById(1L)).willReturn(user);

        mockMvc.perform(get("/user/get").param("id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userAccount").value("alice"));
    }

    @Test
    @DisplayName("GET /user/get/vo：返回脱敏后的用户")
    void getUserVOById_returnsDesensitizedUser() throws Exception {
        User user = User.builder().id(1L).userAccount("alice").userPassword("encrypted-password").build();
        UserVO vo = new UserVO();
        vo.setId(1L);
        vo.setUserAccount("alice");
        given(userService.getById(1L)).willReturn(user);
        given(userService.getUserVO(user)).willReturn(vo);

        mockMvc.perform(get("/user/get/vo").param("id", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.userAccount").value("alice"))
                .andExpect(jsonPath("$.data.userPassword").doesNotExist());
    }

    @Test
    @DisplayName("POST /user/delete：id 非法时返回参数错误，且不删除")
    void deleteUser_rejectsInvalidId() throws Exception {
        DeleteRequest body = new DeleteRequest();
        body.setId(0L);

        mockMvc.perform(post("/user/delete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()));

        verify(userService, never()).removeById(anyLong());
    }

    @Test
    @DisplayName("POST /user/delete：按 id 删除")
    void deleteUser_deletesById() throws Exception {
        DeleteRequest body = new DeleteRequest();
        body.setId(2L);
        given(userService.removeById(2L)).willReturn(true);

        mockMvc.perform(post("/user/delete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(true));
    }

    @Test
    @DisplayName("POST /user/update：缺少 id 时返回参数错误")
    void updateUser_rejectsMissingId() throws Exception {
        UserUpdateRequest body = new UserUpdateRequest();
        body.setUserName("新昵称");

        mockMvc.perform(post("/user/update")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ErrorCode.PARAMS_ERROR.getCode()));

        verifyNoInteractions(userService);
    }

    @Test
    @DisplayName("POST /user/update：把请求字段复制到实体后更新")
    void updateUser_updatesById() throws Exception {
        UserUpdateRequest body = new UserUpdateRequest();
        body.setId(3L);
        body.setUserName("新昵称");
        given(userService.updateById(any(User.class))).willReturn(true);

        mockMvc.perform(post("/user/update")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data").value(true));

        ArgumentCaptor<User> updated = ArgumentCaptor.forClass(User.class);
        verify(userService).updateById(updated.capture());
        assertThat(updated.getValue().getId()).isEqualTo(3L);
        assertThat(updated.getValue().getUserName()).isEqualTo("新昵称");
    }

    @Test
    @DisplayName("POST /user/list/page/vo：分页返回脱敏记录")
    void listUserVOByPage_returnsPageWithVOs() throws Exception {
        UserQueryRequest body = new UserQueryRequest();
        body.setPageNum(1);
        body.setPageSize(10);
        User user = User.builder().id(1L).userAccount("alice").build();
        Page<User> userPage = new Page<>(1, 10, 1);
        userPage.setRecords(List.of(user));
        UserVO vo = new UserVO();
        vo.setId(1L);
        vo.setUserAccount("alice");
        given(userService.getQueryWrapper(any(UserQueryRequest.class))).willReturn(QueryWrapper.create());
        given(userService.page(any(Page.class), any(QueryWrapper.class))).willReturn(userPage);
        given(userService.getUserVOList(anyList())).willReturn(List.of(vo));

        mockMvc.perform(post("/user/list/page/vo")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.totalRow").value(1))
                .andExpect(jsonPath("$.data.records[0].userAccount").value("alice"))
                .andExpect(jsonPath("$.data.records[0].userPassword").doesNotExist());
    }

    // endregion
}
