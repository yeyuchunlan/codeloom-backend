package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.spring.service.impl.ServiceImpl;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.integration.cos.CosClientConfig;
import com.yeyuchunlan.codeloombackend.integration.cos.UploadProperties;
import com.yeyuchunlan.codeloombackend.integration.image.ImageAssetManager;
import com.yeyuchunlan.codeloombackend.mapper.UserMapper;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserSelfUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.entity.App;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.enums.UserRoleEnum;
import com.yeyuchunlan.codeloombackend.model.vo.LoginUserVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import com.yeyuchunlan.codeloombackend.service.AppService;
import com.yeyuchunlan.codeloombackend.service.UserService;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.DigestUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.io.Serializable;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static com.yeyuchunlan.codeloombackend.constant.UserConstant.USER_LOGIN_STATE;

/**
 * 用户 服务层实现。
 *
 * @author yeyuchunlan
 */
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User>  implements UserService{

    private static final Set<String> AVATAR_SUFFIXES = Set.of("jpg", "jpeg", "png", "webp", "gif");

    private static final Set<String> AVATAR_CONTENT_TYPES = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif");

    @Resource
    @Lazy
    private AppService appService;

    @Resource
    private ImageAssetManager imageAssetManager;

    @Resource
    private CosClientConfig cosClientConfig;

    @Resource
    private UploadProperties uploadProperties;

    @Override
    public boolean removeById(Serializable id) {
        if (id == null) {
            return false;
        }
        long userId = Long.parseLong(id.toString());
        if (userId <= 0) {
            return false;
        }
        List<App> apps = appService.list(QueryWrapper.create().eq("userId", userId));
        for (App app : apps) {
            boolean removed = appService.removeById(app.getId());
            ThrowUtils.throwIf(!removed, ErrorCode.OPERATION_ERROR, "删除用户关联应用失败");
        }
        return super.removeById(id);
    }

    @Override
    public long userRegister(String userAccount, String userPassword, String checkPassword) {
        // 1. 校验参数
        if (StrUtil.hasBlank(userAccount, userPassword, checkPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "参数为空");
        }
        if (userAccount.length() < 4) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户账号过短");
        }
        if (userPassword.length() < 8 || checkPassword.length() < 8) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户密码过短");
        }
        if (!userPassword.equals(checkPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "两次输入的密码不一致");
        }
        // 2. 检查是否重复
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq("userAccount", userAccount);
        long count = this.mapper.selectCountByQuery(queryWrapper);
        if (count > 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "账号重复");
        }
        // 3. 加密
        String encryptPassword = getEncryptPassword(userPassword);
        // 4. 插入数据
        User user = new User();
        user.setUserAccount(userAccount);
        user.setUserPassword(encryptPassword);
        user.setUserName("无名");
        user.setUserRole(UserRoleEnum.USER.getValue());
        boolean saveResult = this.save(user);
        if (!saveResult) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "注册失败，数据库错误");
        }
        return user.getId();
    }

    @Override
    public String getEncryptPassword(String userPassword) {
        // 盐值，混淆密码
        final String SALT = "yupi";
        return DigestUtils.md5DigestAsHex((SALT + userPassword).getBytes());
    }

    @Override
    public LoginUserVO getLoginUserVO(User user) {
        if (user == null) {
            return null;
        }
        LoginUserVO loginUserVO = new LoginUserVO();
        BeanUtil.copyProperties(user, loginUserVO);
        return loginUserVO;
    }


    @Override
    public LoginUserVO userLogin(String userAccount, String userPassword, HttpServletRequest request) {
        // 1. 校验参数
        if (StrUtil.hasBlank(userAccount, userPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "参数为空");
        }
        if (userAccount.length() < 4) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "账号错误");
        }
        if (userPassword.length() < 8) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "密码错误");
        }
        // 2. 加密
        String encryptPassword = getEncryptPassword(userPassword);
        // 查询用户是否存在
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq("userAccount", userAccount);
        queryWrapper.eq("userPassword", encryptPassword);
        User user = this.mapper.selectOneByQuery(queryWrapper);
        // 用户不存在
        if (user == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户不存在或密码错误");
        }
        // 3. 记录用户的登录态
        request.getSession().setAttribute(USER_LOGIN_STATE, user);
        // 4. 获得脱敏后的用户信息
        return this.getLoginUserVO(user);
    }

    @Override
    public User getLoginUser(HttpServletRequest request) {
        // 先判断是否已登录
        Object userObj = request.getSession().getAttribute(USER_LOGIN_STATE);
        User currentUser = (User) userObj;
        if (currentUser == null || currentUser.getId() == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        // 从数据库查询（追求性能的话可以注释，直接返回上述结果）
        long userId = currentUser.getId();
        currentUser = this.getById(userId);
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        return currentUser;
    }

    @Override
    public boolean userLogout(HttpServletRequest request) {
        // 先判断是否已登录
        Object userObj = request.getSession().getAttribute(USER_LOGIN_STATE);
        if (userObj == null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "未登录");
        }
        // 移除登录态
        request.getSession().removeAttribute(USER_LOGIN_STATE);
        return true;
    }

    @Override
    public boolean changePassword(Long userId, String oldPassword, String newPassword) {
        if (userId == null || userId <= 0 || StrUtil.hasBlank(oldPassword, newPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "参数为空");
        }
        User user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        }
        if (!user.getUserPassword().equals(getEncryptPassword(oldPassword))) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "旧密码错误");
        }
        User updateUser = new User();
        updateUser.setId(userId);
        updateUser.setUserPassword(getEncryptPassword(newPassword));
        updateUser.setUpdateTime(LocalDateTime.now());
        boolean result = this.updateById(updateUser);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "修改密码失败");
        return true;
    }

    @Override
    public UserVO getUserVO(User user) {
        if (user == null) {
            return null;
        }
        UserVO userVO = new UserVO();
        BeanUtil.copyProperties(user, userVO);
        return userVO;
    }

    @Override
    public List<UserVO> getUserVOList(List<User> userList) {
        if (CollUtil.isEmpty(userList)) {
            return new ArrayList<>();
        }
        return userList.stream().map(this::getUserVO).collect(Collectors.toList());
    }

    @Override
    public QueryWrapper getQueryWrapper(UserQueryRequest userQueryRequest) {
        if (userQueryRequest == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请求参数为空");
        }
        Long id = userQueryRequest.getId();
        String userAccount = userQueryRequest.getUserAccount();
        String userName = userQueryRequest.getUserName();
        String userProfile = userQueryRequest.getUserProfile();
        String userRole = userQueryRequest.getUserRole();
        String sortField = userQueryRequest.getSortField();
        String sortOrder = userQueryRequest.getSortOrder();
        return QueryWrapper.create()
                .eq("id", id)
                .eq("userRole", userRole)
                .like("userAccount", userAccount)
                .like("userName", userName)
                .like("userProfile", userProfile)
                .orderBy(sortField, "ascend".equals(sortOrder));
    }

    @Override
    public boolean updateSelf(UserSelfUpdateRequest request, User loginUser) {
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        User updateUser = new User();
        updateUser.setId(loginUser.getId());
        if (request.getUserName() != null) {
            String userName = request.getUserName().trim();
            ThrowUtils.throwIf(StrUtil.isBlank(userName), ErrorCode.PARAMS_ERROR, "昵称不能为空");
            ThrowUtils.throwIf(userName.length() > 20, ErrorCode.PARAMS_ERROR, "昵称最长 20 个字符");
            updateUser.setUserName(userName);
        }
        if (request.getUserProfile() != null) {
            String userProfile = request.getUserProfile().trim();
            ThrowUtils.throwIf(userProfile.length() > 200, ErrorCode.PARAMS_ERROR, "简介最长 200 个字符");
            updateUser.setUserProfile(userProfile);
        }
        if (request.getUserAvatar() != null) {
            String userAvatar = request.getUserAvatar().trim();
            // 只允许本站头像桶下当前用户自己的地址，避免外链注入
            String avatarPrefix = cosClientConfig.getHost() + "/users/" + loginUser.getId() + "/avatars/";
            ThrowUtils.throwIf(!userAvatar.startsWith(avatarPrefix),
                    ErrorCode.PARAMS_ERROR, "头像地址不合法");
            updateUser.setUserAvatar(userAvatar);
        }
        updateUser.setUpdateTime(LocalDateTime.now());
        boolean result = this.updateById(updateUser);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "更新失败");
        return true;
    }

    @Override
    public String uploadAvatar(MultipartFile file, User loginUser) {
        ThrowUtils.throwIf(file == null || file.isEmpty(), ErrorCode.PARAMS_ERROR, "头像文件不能为空");
        ThrowUtils.throwIf(file.getSize() > uploadProperties.getAvatarMaxSize().toBytes(),
                ErrorCode.PARAMS_ERROR, "头像大小超过上传上限");
        String suffix = StrUtil.blankToDefault(FileUtil.getSuffix(file.getOriginalFilename()), "").toLowerCase();
        ThrowUtils.throwIf(!AVATAR_SUFFIXES.contains(suffix),
                ErrorCode.PARAMS_ERROR, "仅支持 jpg/jpeg/png/webp/gif");
        String contentType = file.getContentType();
        ThrowUtils.throwIf(contentType == null || !AVATAR_CONTENT_TYPES.contains(contentType.toLowerCase()),
                ErrorCode.PARAMS_ERROR, "头像格式不支持");
        File tempFile = FileUtil.file(FileUtil.getTmpDirPath(),
                "avatar_" + loginUser.getId() + "_" + IdUtil.fastSimpleUUID() + "." + suffix);
        try {
            file.transferTo(tempFile);
            return imageAssetManager.upload(tempFile,
                    "users/" + loginUser.getId() + "/avatars", suffix);
        } catch (IOException | IllegalStateException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "头像上传失败");
        } finally {
            FileUtil.del(tempFile);
        }
    }
}
