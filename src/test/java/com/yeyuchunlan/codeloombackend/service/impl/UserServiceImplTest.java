package com.yeyuchunlan.codeloombackend.service.impl;

import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.mapper.UserMapper;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserQueryRequest;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.LoginUserVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.stream.Stream;

import static com.yeyuchunlan.codeloombackend.constant.UserConstant.USER_LOGIN_STATE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * UserServiceImpl 纯单元测试：不启动 Spring、不连数据库。
 *
 * <p>测试原则：
 * <ul>
 *   <li>把「边界」全部替换成 mock——{@link UserMapper}（数据库）和 {@link HttpServletRequest}（会话），
 *       只测 Service 自己的分支和组装逻辑；</li>
 *   <li>每个测试只验证一个行为，名字写清楚「什么条件下、期望什么结果」；</li>
 *   <li>断言结果和状态，不断言内部调用次数（唯一例外是「不该写库」这种业务约束）。</li>
 * </ul>
 */
@ExtendWith(MockitoExtension.class)
@DisplayName("UserServiceImpl 单元测试")
class UserServiceImplTest {

    private static final String PLAIN_PASSWORD = "12345678";

    /** md5("yupi" + "12345678")，盐值见 UserServiceImpl#getEncryptPassword */
    private static final String ENCRYPTED_PASSWORD = "b0dd3697a192885d7c055db46155b26a";

    @Mock
    private UserMapper userMapper;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpSession session;

    private UserServiceImpl userService;

    @BeforeEach
    void setUp() {
        userService = new UserServiceImpl();
        // mapper 字段声明在 MyBatis-Flex 的父类 ServiceImpl 中，类型是泛型变量 M，
        // Mockito 的 @InjectMocks 无法按类型匹配这种父类字段，只能手动注入。
        ReflectionTestUtils.setField(userService, "mapper", userMapper);
    }

    // region 注册

    @Test
    @DisplayName("注册成功：保存加密后的用户，并返回框架生成的 id")
    void register_savesEncryptedUserAndReturnsId() {
        given(userMapper.selectCountByQuery(any(QueryWrapper.class))).willReturn(0L);
        given(userMapper.insert(any(User.class), anyBoolean())).willAnswer(invocation -> {
            // 真实环境里 id 由 MyBatis-Flex 的雪花算法在 insert 时回填，mock 需要手动模拟这一步
            User saved = invocation.getArgument(0);
            saved.setId(1001L);
            return 1;
        });

        long id = userService.userRegister("alice", PLAIN_PASSWORD, PLAIN_PASSWORD);

        assertThat(id).isEqualTo(1001L);
        ArgumentCaptor<User> savedUser = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(savedUser.capture(), eq(true));
        assertThat(savedUser.getValue().getUserAccount()).isEqualTo("alice");
        assertThat(savedUser.getValue().getUserPassword()).isEqualTo(ENCRYPTED_PASSWORD);
        assertThat(savedUser.getValue().getUserPassword()).isNotEqualTo(PLAIN_PASSWORD);
        assertThat(savedUser.getValue().getUserName()).isEqualTo("无名");
        assertThat(savedUser.getValue().getUserRole()).isEqualTo("user");
    }

    static Stream<Arguments> invalidRegisterParams() {
        return Stream.of(
                Arguments.of(null, PLAIN_PASSWORD, PLAIN_PASSWORD, "参数为空"),
                Arguments.of("", PLAIN_PASSWORD, PLAIN_PASSWORD, "参数为空"),
                Arguments.of("abc", PLAIN_PASSWORD, PLAIN_PASSWORD, "用户账号过短"),
                Arguments.of("alice", "1234567", "1234567", "用户密码过短"),
                Arguments.of("alice", PLAIN_PASSWORD, "87654321", "两次输入的密码不一致")
        );
    }

    @ParameterizedTest(name = "[{index}] 账号={0}, 密码={1}, 确认密码={2} → {3}")
    @MethodSource("invalidRegisterParams")
    @DisplayName("注册参数不合法：抛参数错误，且不访问数据库")
    void register_rejectsInvalidParams(String account, String password, String checkPassword,
                                       String expectedMessage) {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.userRegister(account, password, checkPassword));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThat(ex.getMessage()).isEqualTo(expectedMessage);
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("注册边界值：账号 4 位、密码 8 位刚好可以通过校验")
    void register_acceptsMinimumLengths() {
        given(userMapper.selectCountByQuery(any(QueryWrapper.class))).willReturn(0L);
        given(userMapper.insert(any(User.class), anyBoolean())).willAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(2L);
            return 1;
        });

        long id = userService.userRegister("abcd", "12345678", "12345678");

        assertThat(id).isEqualTo(2L);
    }

    @Test
    @DisplayName("注册重复账号：抛异常，且不写入数据库")
    void register_rejectsDuplicateAccount() {
        given(userMapper.selectCountByQuery(any(QueryWrapper.class))).willReturn(1L);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.userRegister("alice", PLAIN_PASSWORD, PLAIN_PASSWORD));

        assertThat(ex.getMessage()).isEqualTo("账号重复");
        verify(userMapper, never()).insert(any(User.class), anyBoolean());
    }

    // endregion

    // region 密码加密

    @Test
    @DisplayName("密码加密：同一明文得到同一密文，且密文不等于明文")
    void encryptPassword_isDeterministicAndSalted() {
        String encrypted = userService.getEncryptPassword(PLAIN_PASSWORD);

        assertThat(encrypted).isEqualTo(ENCRYPTED_PASSWORD);
        assertThat(encrypted).isNotEqualTo(PLAIN_PASSWORD);
        assertThat(userService.getEncryptPassword(PLAIN_PASSWORD)).isEqualTo(encrypted);
    }

    // endregion

    // region 登录 / 登出 / 当前用户

    @Test
    @DisplayName("登录成功：登录态写入 session，返回脱敏后的用户信息")
    void login_storesSessionAndReturnsDesensitizedUser() {
        User user = User.builder()
                .id(1L)
                .userAccount("alice")
                .userPassword(ENCRYPTED_PASSWORD)
                .userName("无名")
                .userRole("user")
                .build();
        given(userMapper.selectOneByQuery(any(QueryWrapper.class))).willReturn(user);
        given(request.getSession()).willReturn(session);

        LoginUserVO vo = userService.userLogin("alice", PLAIN_PASSWORD, request);

        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.getUserAccount()).isEqualTo("alice");
        assertThat(vo.getUserName()).isEqualTo("无名");
        verify(session).setAttribute(USER_LOGIN_STATE, user);
    }

    @Test
    @DisplayName("登录失败：账号或密码错误时抛异常，且不写 session")
    void login_rejectsUnknownUser() {
        given(userMapper.selectOneByQuery(any(QueryWrapper.class))).willReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.userLogin("alice", PLAIN_PASSWORD, request));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        verifyNoInteractions(request);
    }

    @Test
    @DisplayName("获取当前用户：session 中没有登录态时抛未登录异常")
    void getLoginUser_rejectsWhenNotLoggedIn() {
        given(request.getSession()).willReturn(session);
        given(session.getAttribute(USER_LOGIN_STATE)).willReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.getLoginUser(request));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.NOT_LOGIN_ERROR.getCode());
        verifyNoInteractions(userMapper);
    }

    @Test
    @DisplayName("获取当前用户：根据 session 中的 id 回查数据库，返回最新数据")
    void getLoginUser_loadsFreshUserFromDatabase() {
        User sessionUser = User.builder().id(1L).userAccount("alice").build();
        User dbUser = User.builder().id(1L).userAccount("alice").userName("新昵称").build();
        given(request.getSession()).willReturn(session);
        given(session.getAttribute(USER_LOGIN_STATE)).willReturn(sessionUser);
        given(userMapper.selectOneById(1L)).willReturn(dbUser);

        User result = userService.getLoginUser(request);

        assertThat(result).isSameAs(dbUser);
    }

    @Test
    @DisplayName("登出失败：未登录时抛操作异常")
    void logout_rejectsWhenNotLoggedIn() {
        given(request.getSession()).willReturn(session);
        given(session.getAttribute(USER_LOGIN_STATE)).willReturn(null);

        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.userLogout(request));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.OPERATION_ERROR.getCode());
        verify(session, never()).removeAttribute(USER_LOGIN_STATE);
    }

    @Test
    @DisplayName("登出成功：移除 session 中的登录态")
    void logout_removesLoginState() {
        given(request.getSession()).willReturn(session);
        given(session.getAttribute(USER_LOGIN_STATE)).willReturn(User.builder().id(1L).build());

        boolean result = userService.userLogout(request);

        assertThat(result).isTrue();
        verify(session).removeAttribute(USER_LOGIN_STATE);
    }

    // endregion

    // region 脱敏转换

    @Test
    @DisplayName("脱敏列表：输入为空时返回空列表，而不是 null")
    void getUserVOList_returnsEmptyListForEmptyInput() {
        assertThat(userService.getUserVOList(null)).isEmpty();
        assertThat(userService.getUserVOList(List.of())).isEmpty();
    }

    @Test
    @DisplayName("脱敏列表：逐个复制字段，密码不会出现在 UserVO 中")
    void getUserVOList_mapsUserFields() {
        User user = User.builder()
                .id(1L)
                .userAccount("alice")
                .userPassword(ENCRYPTED_PASSWORD)
                .userName("无名")
                .userRole("user")
                .build();

        List<UserVO> result = userService.getUserVOList(List.of(user));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).getId()).isEqualTo(1L);
        assertThat(result.get(0).getUserAccount()).isEqualTo("alice");
        assertThat(result.get(0).getUserName()).isEqualTo("无名");
        assertThat(result.get(0).getUserRole()).isEqualTo("user");
    }

    // endregion

    // region 查询条件转换

    @Test
    @DisplayName("查询条件转换：请求为 null 时抛参数错误")
    void getQueryWrapper_rejectsNullRequest() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> userService.getQueryWrapper(null));

        assertThat(ex.getCode()).isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    @DisplayName("查询条件转换：把 DTO 字段映射到对应列并拼接排序")
    void getQueryWrapper_mapsConditions() {
        UserQueryRequest request = new UserQueryRequest();
        request.setUserAccount("ali");
        request.setUserRole("user");
        request.setSortField("id");
        request.setSortOrder("ascend");

        QueryWrapper wrapper = userService.getQueryWrapper(request);
        wrapper.from("user");

        assertThat(wrapper.toSQL())
                .contains("userAccount")
                .contains("ali")
                .contains("userRole")
                .contains("ORDER BY");
    }

    // endregion
}
