package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.crypto.digest.BCrypt;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.integration.cos.CosClientConfig;
import com.yeyuchunlan.codeloombackend.integration.cos.UploadProperties;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.mapper.UserMapper;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserSelfUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.LoginUserVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserStatsVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.DigestUtils;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceImplTest {

    private UserServiceImpl service;
    private UserMapper mapper;
    private AppService appService;
    private ImageAssetManager imageAssetManager;
    private CosClientConfig cosClientConfig;
    private UploadProperties uploadProperties;

    @BeforeEach
    void setUp() {
        service = new UserServiceImpl();
        mapper = mock(UserMapper.class);
        appService = mock(AppService.class);
        imageAssetManager = mock(ImageAssetManager.class);
        cosClientConfig = new CosClientConfig();
        cosClientConfig.setHost("https://cos.example.com");
        uploadProperties = new UploadProperties();
        ReflectionTestUtils.setField(service, "mapper", mapper);
        ReflectionTestUtils.setField(service, "appService", appService);
        ReflectionTestUtils.setField(service, "imageAssetManager", imageAssetManager);
        ReflectionTestUtils.setField(service, "cosClientConfig", cosClientConfig);
        ReflectionTestUtils.setField(service, "uploadProperties", uploadProperties);
    }

    private static String md5(String raw) {
        return DigestUtils.md5DigestAsHex(("yupi" + raw).getBytes(StandardCharsets.UTF_8));
    }

    private static void assertBizError(Runnable action, ErrorCode code, String messagePart) {
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(code.getCode());
        assertThatThrownBy(action::run)
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining(messagePart);
    }

    private static HttpServletRequest requestWithSession(HttpSession session) {
        HttpServletRequest request = mock(HttpServletRequest.class);
        when(request.getSession()).thenReturn(session);
        return request;
    }

    @Test
    void userRegister_参数为空_抛参数异常() {
        assertBizError(() -> service.userRegister("", "password1", "password1"), ErrorCode.PARAMS_ERROR, "参数为空");
        assertBizError(() -> service.userRegister("abcd", null, "password1"), ErrorCode.PARAMS_ERROR, "参数为空");
        assertBizError(() -> service.userRegister("abcd", "password1", " "), ErrorCode.PARAMS_ERROR, "参数为空");
    }

    @Test
    void userRegister_账号过短_抛参数异常() {
        assertBizError(() -> service.userRegister("abc", "password1", "password1"), ErrorCode.PARAMS_ERROR, "用户账号过短");
    }

    @Test
    void userRegister_密码过短_抛参数异常() {
        assertBizError(() -> service.userRegister("abcd", "1234567", "1234567"), ErrorCode.PARAMS_ERROR, "用户密码过短");
    }

    @Test
    void userRegister_密码超过72字节_抛参数异常() {
        String longPassword = "密".repeat(25);
        assertBizError(() -> service.userRegister("abcd", longPassword, longPassword),
                ErrorCode.PARAMS_ERROR, "用户密码过长");
    }

    @Test
    void userRegister_两次密码不一致_抛参数异常() {
        assertBizError(() -> service.userRegister("abcd", "password1", "password2"),
                ErrorCode.PARAMS_ERROR, "两次输入的密码不一致");
    }

    @Test
    void userRegister_账号重复_抛参数异常() {
        when(mapper.selectCountByQuery(any())).thenReturn(1L);

        assertBizError(() -> service.userRegister("abcd", "password1", "password1"),
                ErrorCode.PARAMS_ERROR, "账号重复");
        verify(mapper, never()).insert(any(User.class), eq(true));
    }

    @Test
    void userRegister_保存失败_抛系统异常() {
        when(mapper.selectCountByQuery(any())).thenReturn(0L);
        when(mapper.insert(any(User.class), eq(true))).thenReturn(0);

        assertBizError(() -> service.userRegister("abcd", "password1", "password1"),
                ErrorCode.SYSTEM_ERROR, "注册失败，数据库错误");
    }

    @Test
    void userRegister_成功_写入BCrypt哈希并返回ID() {
        when(mapper.selectCountByQuery(any())).thenReturn(0L);
        when(mapper.insert(any(User.class), eq(true))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(123L);
            return 1;
        });

        long id = service.userRegister("abcd", "password1", "password1");

        assertThat(id).isEqualTo(123L);
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(mapper).insert(captor.capture(), eq(true));
        User saved = captor.getValue();
        assertThat(saved.getUserAccount()).isEqualTo("abcd");
        assertThat(saved.getUserName()).isEqualTo("无名");
        assertThat(saved.getUserRole()).isEqualTo(UserConstant.DEFAULT_ROLE);
        assertThat(saved.getUserPassword()).startsWith("$2");
        assertThat(BCrypt.checkpw("password1", saved.getUserPassword())).isTrue();
    }

    @Test
    void getEncryptPassword_生成可校验的BCrypt哈希() {
        String hash1 = service.getEncryptPassword("password1");
        String hash2 = service.getEncryptPassword("password1");

        assertThat(hash1).isNotEqualTo("password1").isNotEqualTo(hash2);
        assertThat(BCrypt.checkpw("password1", hash1)).isTrue();
        assertThat(BCrypt.checkpw("password2", hash1)).isFalse();
    }

    @Test
    void userLogin_参数为空或过短_抛参数异常() {
        HttpServletRequest request = mock(HttpServletRequest.class);
        assertBizError(() -> service.userLogin("", "password1", request), ErrorCode.PARAMS_ERROR, "参数为空");
        assertBizError(() -> service.userLogin("abc", "password1", request), ErrorCode.PARAMS_ERROR, "账号错误");
        assertBizError(() -> service.userLogin("abcd", "1234567", request), ErrorCode.PARAMS_ERROR, "密码错误");
    }

    @Test
    void userLogin_用户不存在_抛参数异常() {
        when(mapper.selectOneByQuery(any())).thenReturn(null);

        assertBizError(() -> service.userLogin("abcd", "password1", mock(HttpServletRequest.class)),
                ErrorCode.PARAMS_ERROR, "用户不存在或密码错误");
    }

    @Test
    void userLogin_BCrypt密码正确_登录成功并写入会话() {
        User user = User.builder().id(5L).userAccount("abcd").userName("昵称")
                .userPassword(BCrypt.hashpw("password1", BCrypt.gensalt())).build();
        when(mapper.selectOneByQuery(any())).thenReturn(user);
        HttpSession session = mock(HttpSession.class);
        HttpServletRequest request = requestWithSession(session);

        LoginUserVO vo = service.userLogin("abcd", "password1", request);

        assertThat(vo.getId()).isEqualTo(5L);
        assertThat(vo.getUserAccount()).isEqualTo("abcd");
        assertThat(vo.getUserName()).isEqualTo("昵称");
        verify(session).setAttribute(UserConstant.USER_LOGIN_STATE, user);
        verify(mapper, never()).update(any(User.class), eq(true));
    }

    @Test
    void userLogin_BCrypt密码错误_抛参数异常() {
        User user = User.builder().id(5L).userAccount("abcd")
                .userPassword(BCrypt.hashpw("password1", BCrypt.gensalt())).build();
        when(mapper.selectOneByQuery(any())).thenReturn(user);

        assertBizError(() -> service.userLogin("abcd", "wrong-password", mock(HttpServletRequest.class)),
                ErrorCode.PARAMS_ERROR, "用户不存在或密码错误");
    }

    @Test
    void userLogin_旧MD5密码正确_登录成功并升级为BCrypt() {
        User user = User.builder().id(5L).userAccount("abcd").userPassword(md5("password1")).build();
        when(mapper.selectOneByQuery(any())).thenReturn(user);
        when(mapper.update(any(User.class), eq(true))).thenReturn(1);
        HttpSession session = mock(HttpSession.class);

        LoginUserVO vo = service.userLogin("abcd", "password1", requestWithSession(session));

        assertThat(vo.getId()).isEqualTo(5L);
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(mapper).update(captor.capture(), eq(true));
        User upgraded = captor.getValue();
        assertThat(upgraded.getId()).isEqualTo(5L);
        assertThat(upgraded.getUserPassword()).startsWith("$2");
        assertThat(BCrypt.checkpw("password1", upgraded.getUserPassword())).isTrue();
        assertThat(upgraded.getUpdateTime()).isNotNull();
        verify(session).setAttribute(UserConstant.USER_LOGIN_STATE, user);
    }

    @Test
    void userLogin_旧MD5密码错误_抛参数异常且不升级() {
        User user = User.builder().id(5L).userAccount("abcd").userPassword(md5("password1")).build();
        when(mapper.selectOneByQuery(any())).thenReturn(user);

        assertBizError(() -> service.userLogin("abcd", "wrong-password", mock(HttpServletRequest.class)),
                ErrorCode.PARAMS_ERROR, "用户不存在或密码错误");
        verify(mapper, never()).update(any(User.class), eq(true));
    }

    @Test
    void getLoginUser_未登录_抛未登录异常() {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(UserConstant.USER_LOGIN_STATE)).thenReturn(null);

        assertThatThrownBy(() -> service.getLoginUser(requestWithSession(session)))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.NOT_LOGIN_ERROR.getCode());
    }

    @Test
    void getLoginUser_会话用户缺少ID_抛未登录异常() {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(UserConstant.USER_LOGIN_STATE)).thenReturn(User.builder().build());

        assertThatThrownBy(() -> service.getLoginUser(requestWithSession(session)))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.NOT_LOGIN_ERROR.getCode());
    }

    @Test
    void getLoginUser_数据库用户不存在_抛未登录异常() {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(UserConstant.USER_LOGIN_STATE)).thenReturn(User.builder().id(5L).build());
        when(mapper.selectOneById(5L)).thenReturn(null);

        assertThatThrownBy(() -> service.getLoginUser(requestWithSession(session)))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.NOT_LOGIN_ERROR.getCode());
    }

    @Test
    void getLoginUser_成功_返回数据库最新用户() {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(UserConstant.USER_LOGIN_STATE)).thenReturn(User.builder().id(5L).build());
        User dbUser = User.builder().id(5L).userAccount("abcd").userName("新昵称").build();
        when(mapper.selectOneById(5L)).thenReturn(dbUser);

        User result = service.getLoginUser(requestWithSession(session));

        assertThat(result).isSameAs(dbUser);
    }

    @Test
    void userLogout_未登录_抛操作异常() {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(UserConstant.USER_LOGIN_STATE)).thenReturn(null);

        assertBizError(() -> service.userLogout(requestWithSession(session)),
                ErrorCode.OPERATION_ERROR, "未登录");
    }

    @Test
    void userLogout_已登录_移除会话属性并返回true() {
        HttpSession session = mock(HttpSession.class);
        when(session.getAttribute(UserConstant.USER_LOGIN_STATE)).thenReturn(User.builder().id(5L).build());

        boolean result = service.userLogout(requestWithSession(session));

        assertThat(result).isTrue();
        verify(session).removeAttribute(UserConstant.USER_LOGIN_STATE);
    }

    @Test
    void changePassword_参数非法_抛参数异常() {
        assertBizError(() -> service.changePassword(null, "old", "new"), ErrorCode.PARAMS_ERROR, "参数为空");
        assertBizError(() -> service.changePassword(0L, "old", "new"), ErrorCode.PARAMS_ERROR, "参数为空");
        assertBizError(() -> service.changePassword(5L, " ", "new"), ErrorCode.PARAMS_ERROR, "参数为空");
        String longPassword = "密".repeat(25);
        assertBizError(() -> service.changePassword(5L, "old", longPassword), ErrorCode.PARAMS_ERROR, "新密码过长");
    }

    @Test
    void changePassword_用户不存在_抛未找到() {
        when(mapper.selectOneById(5L)).thenReturn(null);

        assertBizError(() -> service.changePassword(5L, "old", "newPassword1"),
                ErrorCode.NOT_FOUND_ERROR, "用户不存在");
    }

    @Test
    void changePassword_旧密码错误_抛参数异常() {
        User user = User.builder().id(5L).userPassword(BCrypt.hashpw("old-password", BCrypt.gensalt())).build();
        when(mapper.selectOneById(5L)).thenReturn(user);

        assertBizError(() -> service.changePassword(5L, "wrong-old", "newPassword1"),
                ErrorCode.PARAMS_ERROR, "旧密码错误");
        verify(mapper, never()).update(any(User.class), eq(true));
    }

    @Test
    void changePassword_更新失败_抛操作异常() {
        User user = User.builder().id(5L).userPassword(BCrypt.hashpw("old-password", BCrypt.gensalt())).build();
        when(mapper.selectOneById(5L)).thenReturn(user);
        when(mapper.update(any(User.class), eq(true))).thenReturn(0);

        assertBizError(() -> service.changePassword(5L, "old-password", "newPassword1"),
                ErrorCode.OPERATION_ERROR, "修改密码失败");
    }

    @Test
    void changePassword_成功_保存新密码BCrypt哈希() {
        User user = User.builder().id(5L).userPassword(md5("old-password")).build();
        when(mapper.selectOneById(5L)).thenReturn(user);
        when(mapper.update(any(User.class), eq(true))).thenReturn(1);

        boolean result = service.changePassword(5L, "old-password", "newPassword1");

        assertThat(result).isTrue();
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(mapper).update(captor.capture(), eq(true));
        assertThat(captor.getValue().getId()).isEqualTo(5L);
        assertThat(BCrypt.checkpw("newPassword1", captor.getValue().getUserPassword())).isTrue();
        assertThat(captor.getValue().getUpdateTime()).isNotNull();
    }

    @Test
    void getLoginUserVO_空返回null_正常复制字段() {
        assertThat(service.getLoginUserVO(null)).isNull();

        User user = User.builder().id(1L).userAccount("a").userName("n").userRole("user").build();
        LoginUserVO vo = service.getLoginUserVO(user);
        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.getUserAccount()).isEqualTo("a");
        assertThat(vo.getUserName()).isEqualTo("n");
        assertThat(vo.getUserRole()).isEqualTo("user");
    }

    @Test
    void getUserVO_空返回null_正常复制字段() {
        assertThat(service.getUserVO(null)).isNull();

        User user = User.builder().id(1L).userAccount("a").userName("n").build();
        UserVO vo = service.getUserVO(user);
        assertThat(vo.getId()).isEqualTo(1L);
        assertThat(vo.getUserAccount()).isEqualTo("a");
        assertThat(vo.getUserName()).isEqualTo("n");
    }

    @Test
    void getUserVOList_空返回空列表_正常转换() {
        assertThat(service.getUserVOList(null)).isEmpty();
        assertThat(service.getUserVOList(List.of())).isEmpty();

        List<UserVO> list = service.getUserVOList(List.of(User.builder().id(1L).build(), User.builder().id(2L).build()));
        assertThat(list).extracting(UserVO::getId).containsExactly(1L, 2L);
    }

    @Test
    void getQueryWrapper_null请求_抛参数异常() {
        assertThatThrownBy(() -> service.getQueryWrapper((UserQueryRequest) null))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void updateSelf_请求为空_抛参数异常() {
        assertThatThrownBy(() -> service.updateSelf(null, User.builder().id(1L).build()))
                .isInstanceOf(BusinessException.class)
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }

    @Test
    void updateSelf_昵称为空白或过长_抛参数异常() {
        User loginUser = User.builder().id(1L).build();
        UserSelfUpdateRequest blank = new UserSelfUpdateRequest();
        blank.setUserName("   ");
        assertBizError(() -> service.updateSelf(blank, loginUser), ErrorCode.PARAMS_ERROR, "昵称不能为空");

        UserSelfUpdateRequest tooLong = new UserSelfUpdateRequest();
        tooLong.setUserName("a".repeat(21));
        assertBizError(() -> service.updateSelf(tooLong, loginUser), ErrorCode.PARAMS_ERROR, "昵称最长 20 个字符");
    }

    @Test
    void updateSelf_简介过长_抛参数异常() {
        UserSelfUpdateRequest request = new UserSelfUpdateRequest();
        request.setUserProfile("a".repeat(201));

        assertBizError(() -> service.updateSelf(request, User.builder().id(1L).build()),
                ErrorCode.PARAMS_ERROR, "简介最长 200 个字符");
    }

    @Test
    void updateSelf_头像地址不合法_抛参数异常() {
        UserSelfUpdateRequest request = new UserSelfUpdateRequest();
        request.setUserAvatar("https://evil.example.com/avatar.png");

        assertBizError(() -> service.updateSelf(request, User.builder().id(5L).build()),
                ErrorCode.PARAMS_ERROR, "头像地址不合法");
        verify(mapper, never()).update(any(User.class), eq(true));
    }

    @Test
    void updateSelf_合法资料_去空白后更新成功() {
        User loginUser = User.builder().id(5L).build();
        UserSelfUpdateRequest request = new UserSelfUpdateRequest();
        request.setUserName("  新昵称  ");
        request.setUserProfile("  新简介  ");
        request.setUserAvatar("  https://cos.example.com/users/5/avatars/a.png  ");
        when(mapper.update(any(User.class), eq(true))).thenReturn(1);

        boolean result = service.updateSelf(request, loginUser);

        assertThat(result).isTrue();
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(mapper).update(captor.capture(), eq(true));
        User updated = captor.getValue();
        assertThat(updated.getId()).isEqualTo(5L);
        assertThat(updated.getUserName()).isEqualTo("新昵称");
        assertThat(updated.getUserProfile()).isEqualTo("新简介");
        assertThat(updated.getUserAvatar()).isEqualTo("https://cos.example.com/users/5/avatars/a.png");
        assertThat(updated.getUpdateTime()).isNotNull();
    }

    @Test
    void updateSelf_只更新昵称_其他字段不设置() {
        UserSelfUpdateRequest request = new UserSelfUpdateRequest();
        request.setUserName("昵称");
        when(mapper.update(any(User.class), eq(true))).thenReturn(1);

        service.updateSelf(request, User.builder().id(5L).build());

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(mapper).update(captor.capture(), eq(true));
        assertThat(captor.getValue().getUserProfile()).isNull();
        assertThat(captor.getValue().getUserAvatar()).isNull();
    }

    @Test
    void updateSelf_更新失败_抛操作异常() {
        UserSelfUpdateRequest request = new UserSelfUpdateRequest();
        request.setUserName("昵称");
        when(mapper.update(any(User.class), eq(true))).thenReturn(0);

        assertBizError(() -> service.updateSelf(request, User.builder().id(5L).build()),
                ErrorCode.OPERATION_ERROR, "更新失败");
    }

    @Test
    void uploadAvatar_文件为空_抛参数异常() {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[0]);

        assertBizError(() -> service.uploadAvatar(file, User.builder().id(5L).build()),
                ErrorCode.PARAMS_ERROR, "头像文件不能为空");
        assertBizError(() -> service.uploadAvatar(null, User.builder().id(5L).build()),
                ErrorCode.PARAMS_ERROR, "头像文件不能为空");
    }

    @Test
    void uploadAvatar_超过大小上限_抛参数异常() {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png",
                new byte[2 * 1024 * 1024 + 1]);

        assertBizError(() -> service.uploadAvatar(file, User.builder().id(5L).build()),
                ErrorCode.PARAMS_ERROR, "头像大小超过上传上限");
    }

    @Test
    void uploadAvatar_后缀非法_抛参数异常() {
        MockMultipartFile file = new MockMultipartFile("file", "a.exe", "image/png", new byte[]{1});

        assertBizError(() -> service.uploadAvatar(file, User.builder().id(5L).build()),
                ErrorCode.PARAMS_ERROR, "仅支持 jpg/jpeg/png/webp/gif");
    }

    @Test
    void uploadAvatar_ContentType非法_抛参数异常() {
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "application/pdf", new byte[]{1});

        assertBizError(() -> service.uploadAvatar(file, User.builder().id(5L).build()),
                ErrorCode.PARAMS_ERROR, "头像格式不支持");
    }

    @Test
    void uploadAvatar_成功_按用户路径转存并清理临时文件() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "Avatar.PNG", "image/png", "img-data".getBytes());
        AtomicReference<File> uploadedFile = new AtomicReference<>();
        when(imageAssetManager.upload(any(File.class), eq("users/5/avatars"), eq("png")))
                .thenAnswer(invocation -> {
                    File temp = invocation.getArgument(0);
                    uploadedFile.set(temp);
                    assertThat(temp).exists();
                    assertThat(java.nio.file.Files.readString(temp.toPath())).isEqualTo("img-data");
                    return "https://cos.example.com/users/5/avatars/a.png";
                });

        String url = service.uploadAvatar(file, User.builder().id(5L).build());

        assertThat(url).isEqualTo("https://cos.example.com/users/5/avatars/a.png");
        assertThat(uploadedFile.get()).doesNotExist();
    }

    @Test
    void removeById_null或非正数_返回false且不访问数据库() {
        assertThat(service.removeById(null)).isFalse();
        assertThat(service.removeById(0L)).isFalse();
        assertThat(service.removeById("-1")).isFalse();
        verify(mapper, never()).deleteById(any());
    }

    @Test
    void removeById_删除关联应用失败_抛操作异常() {
        when(appService.list(any(QueryWrapper.class))).thenReturn(List.of(App.builder().id(11L).build()));
        when(appService.removeById(11L)).thenReturn(false);

        assertBizError(() -> service.removeById(5L), ErrorCode.OPERATION_ERROR, "删除用户关联应用失败");
        verify(mapper, never()).deleteById(any());
    }

    @Test
    void removeById_成功_先删关联应用再删用户() {
        when(appService.list(any(QueryWrapper.class))).thenReturn(List.of(
                App.builder().id(11L).build(), App.builder().id(12L).build()));
        when(appService.removeById(11L)).thenReturn(true);
        when(appService.removeById(12L)).thenReturn(true);
        when(mapper.deleteById(5L)).thenReturn(1);

        boolean result = service.removeById(5L);

        assertThat(result).isTrue();
        verify(appService).removeById(11L);
        verify(appService).removeById(12L);
        verify(mapper).deleteById(5L);
    }

    @Test
    void fillAdminUserStats_空列表直接返回() {
        service.fillAdminUserStats(null);
        service.fillAdminUserStats(List.of());
        verify(mapper, never()).selectUserAppCounts(any());
    }

    @Test
    void fillAdminUserStats_按页批量填充_无应用用户补0() {
        UserVO withApps = new UserVO();
        withApps.setId(1L);
        UserVO noApps = new UserVO();
        noApps.setId(2L);
        UserStatsVO appCount = new UserStatsVO();
        appCount.setUserId(1L);
        appCount.setAppCount(3L);
        UserStatsVO turnStats = new UserStatsVO();
        turnStats.setUserId(1L);
        turnStats.setTurnCount(8L);
        turnStats.setLastActiveTime(java.time.LocalDateTime.of(2026, 12, 21, 10, 0));
        when(mapper.selectUserAppCounts(any())).thenReturn(List.of(appCount));
        when(mapper.selectUserTurnStats(any())).thenReturn(List.of(turnStats));

        service.fillAdminUserStats(List.of(withApps, noApps));

        assertThat(withApps.getAppCount()).isEqualTo(3L);
        assertThat(withApps.getTurnCount()).isEqualTo(8L);
        assertThat(withApps.getLastActiveTime()).isEqualTo(java.time.LocalDateTime.of(2026, 12, 21, 10, 0));
        assertThat(noApps.getAppCount()).isZero();
        assertThat(noApps.getTurnCount()).isZero();
        assertThat(noApps.getLastActiveTime()).isNull();
    }
}
