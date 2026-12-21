package com.yeyuchunlan.codeloombackend.service.impl;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.BCrypt;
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
import com.yeyuchunlan.codeloombackend.model.vo.UserStatsVO;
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
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static com.yeyuchunlan.codeloombackend.constant.UserConstant.USER_LOGIN_STATE;

/**
 * 用户服务实现。
 *
 * @author yeyuchunlan
 */
@Service
public class UserServiceImpl extends ServiceImpl<UserMapper, User>  implements UserService{

    private static final Set<String> AVATAR_SUFFIXES = Set.of("jpg", "jpeg", "png", "webp", "gif");

    private static final Set<String> AVATAR_CONTENT_TYPES = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif");

    // BCrypt 只取前 72 字节，超长部分会被静默忽略
    private static final int MAX_PASSWORD_BYTES = 72;

    // 历史密码摘要格式（md5(SALT + 明文)），仅用于登录校验兼容与登录后升级
    private static final String LEGACY_MD5_SALT = "yupi";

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
        if (StrUtil.hasBlank(userAccount, userPassword, checkPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "参数为空");
        }
        if (userAccount.length() < 4) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户账号过短");
        }
        if (userPassword.length() < 8 || checkPassword.length() < 8) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户密码过短");
        }
        if (userPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户密码过长");
        }
        if (!userPassword.equals(checkPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "两次输入的密码不一致");
        }
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq("userAccount", userAccount);
        long count = this.mapper.selectCountByQuery(queryWrapper);
        if (count > 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "账号重复");
        }
        String encryptPassword = getEncryptPassword(userPassword);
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
        return BCrypt.hashpw(userPassword, BCrypt.gensalt());
    }

    private boolean matchesPassword(String rawPassword, String storedPassword) {
        if (StrUtil.isBlank(storedPassword)) {
            return false;
        }
        if (isBcryptHash(storedPassword)) {
            return BCrypt.checkpw(rawPassword, storedPassword);
        }
        return storedPassword.equals(encryptLegacyPassword(rawPassword));
    }

    private boolean isBcryptHash(String storedPassword) {
        return storedPassword.startsWith("$2a$")
                || storedPassword.startsWith("$2b$")
                || storedPassword.startsWith("$2y$");
    }

    private String encryptLegacyPassword(String rawPassword) {
        return DigestUtils.md5DigestAsHex((LEGACY_MD5_SALT + rawPassword).getBytes(StandardCharsets.UTF_8));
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
        if (StrUtil.hasBlank(userAccount, userPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "参数为空");
        }
        if (userAccount.length() < 4) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "账号错误");
        }
        if (userPassword.length() < 8) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "密码错误");
        }
        // BCrypt 每次哈希带随机盐，无法按摘要等值查询，只能先按账号取出再校验密码
        QueryWrapper queryWrapper = new QueryWrapper();
        queryWrapper.eq("userAccount", userAccount);
        User user = this.mapper.selectOneByQuery(queryWrapper);
        if (user == null || !matchesPassword(userPassword, user.getUserPassword())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "用户不存在或密码错误");
        }
        // 历史 MD5 摘要在登录成功后升级为 BCrypt
        if (!isBcryptHash(user.getUserPassword())) {
            User upgradeUser = new User();
            upgradeUser.setId(user.getId());
            upgradeUser.setUserPassword(getEncryptPassword(userPassword));
            upgradeUser.setUpdateTime(LocalDateTime.now());
            this.updateById(upgradeUser);
        }
        request.getSession().setAttribute(USER_LOGIN_STATE, user);
        return this.getLoginUserVO(user);
    }

    @Override
    public User getLoginUser(HttpServletRequest request) {
        Object userObj = request.getSession().getAttribute(USER_LOGIN_STATE);
        User currentUser = (User) userObj;
        if (currentUser == null || currentUser.getId() == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        long userId = currentUser.getId();
        currentUser = this.getById(userId);
        if (currentUser == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        return currentUser;
    }

    @Override
    public boolean userLogout(HttpServletRequest request) {
        Object userObj = request.getSession().getAttribute(USER_LOGIN_STATE);
        if (userObj == null) {
            throw new BusinessException(ErrorCode.OPERATION_ERROR, "未登录");
        }
        request.getSession().removeAttribute(USER_LOGIN_STATE);
        return true;
    }

    @Override
    public boolean changePassword(Long userId, String oldPassword, String newPassword) {
        if (userId == null || userId <= 0 || StrUtil.hasBlank(oldPassword, newPassword)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "参数为空");
        }
        if (newPassword.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "新密码过长");
        }
        User user = this.getById(userId);
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        }
        if (!matchesPassword(oldPassword, user.getUserPassword())) {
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
        LocalDateTime startTime = userQueryRequest.getStartTime();
        LocalDateTime endTime = userQueryRequest.getEndTime();
        QueryWrapper queryWrapper = QueryWrapper.create()
                .eq("id", id)
                .eq("userRole", userRole)
                .like("userAccount", userAccount)
                .like("userName", userName)
                .like("userProfile", userProfile);
        if (startTime != null) {
            queryWrapper.ge("createTime", startTime);
        }
        if (endTime != null) {
            queryWrapper.le("createTime", endTime);
        }
        return queryWrapper.orderBy(sortField, "ascend".equals(sortOrder));
    }

    @Override
    public void fillAdminUserStats(List<UserVO> userVOList) {
        if (CollUtil.isEmpty(userVOList)) {
            return;
        }
        Set<Long> userIds = userVOList.stream()
                .map(UserVO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (userIds.isEmpty()) {
            return;
        }
        Map<Long, UserStatsVO> appCountMap = new HashMap<>();
        List<UserStatsVO> appCounts = this.getMapper().selectUserAppCounts(userIds);
        if (appCounts != null) {
            appCounts.forEach(item -> appCountMap.put(item.getUserId(), item));
        }
        Map<Long, UserStatsVO> turnStatsMap = new HashMap<>();
        List<UserStatsVO> turnStats = this.getMapper().selectUserTurnStats(userIds);
        if (turnStats != null) {
            turnStats.forEach(item -> turnStatsMap.put(item.getUserId(), item));
        }
        for (UserVO userVO : userVOList) {
            UserStatsVO appCount = appCountMap.get(userVO.getId());
            UserStatsVO turnStat = turnStatsMap.get(userVO.getId());
            userVO.setAppCount(appCount == null || appCount.getAppCount() == null ? 0L : appCount.getAppCount());
            userVO.setTurnCount(turnStat == null || turnStat.getTurnCount() == null ? 0L : turnStat.getTurnCount());
            userVO.setLastActiveTime(turnStat == null ? null : turnStat.getLastActiveTime());
        }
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
