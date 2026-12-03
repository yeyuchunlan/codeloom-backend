package com.yeyuchunlan.codeloombackend.controller;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.core.io.FileUtil;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import com.mybatisflex.core.paginate.Page;
import com.mybatisflex.core.query.QueryWrapper;
import com.yeyuchunlan.codeloombackend.annotation.AuthCheck;
import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.DeleteRequest;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import com.yeyuchunlan.codeloombackend.config.CosClientConfig;
import com.yeyuchunlan.codeloombackend.config.UploadProperties;
import com.yeyuchunlan.codeloombackend.constant.UserConstant;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import com.yeyuchunlan.codeloombackend.exception.ThrowUtils;
import com.yeyuchunlan.codeloombackend.manager.ImageAssetManager;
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
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

/**
 * 用户 控制层。
 *
 * @author yeyuchunlan
 */
@RestController
@RequestMapping("/user")
public class UserController {

    /**
     * 头像允许的后缀与内容类型（小写）
     */
    private static final Set<String> AVATAR_SUFFIXES = Set.of("jpg", "jpeg", "png", "webp", "gif");

    private static final Set<String> AVATAR_CONTENT_TYPES = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif");

    @Resource
    private UserService userService;

    @Resource
    private ImageAssetManager imageAssetManager;

    @Resource
    private CosClientConfig cosClientConfig;

    @Resource
    private UploadProperties uploadProperties;

    /**
     * 用户注册
     *
     * @param userRegisterRequest 用户注册请求
     * @return 注册结果
     */
    @PostMapping("/register")
    public BaseResponse<Long> userRegister(@RequestBody UserRegisterRequest userRegisterRequest) {
        // 校验参数
        ThrowUtils.throwIf(userRegisterRequest == null, ErrorCode.PARAMS_ERROR);
        //获取用户参数
        String userAccount = userRegisterRequest.getUserAccount();
        String userPassword = userRegisterRequest.getUserPassword();
        String checkPassword = userRegisterRequest.getCheckPassword();
        // 调用服务层方法进行用户注册
        long result = userService.userRegister(userAccount, userPassword, checkPassword);
        // 返回结果
        return ResultUtils.success(result);
    }


    /**
     * 用户登录
     *
     * @param userLoginRequest 用户登录请求
     * @param request HttpServletRequest
     * @return 登录结果
     */
    @PostMapping("/login")
    public BaseResponse<LoginUserVO> userLogin(@RequestBody UserLoginRequest userLoginRequest, HttpServletRequest request) {
        // 校验参数
        ThrowUtils.throwIf(userLoginRequest == null, ErrorCode.PARAMS_ERROR);
        // 获取用户参数
        String userAccount = userLoginRequest.getUserAccount();
        String userPassword = userLoginRequest.getUserPassword();
        // 调用服务层方法进行用户登录
        LoginUserVO loginUserVO = userService.userLogin(userAccount, userPassword, request);
        // 返回结果
        return ResultUtils.success(loginUserVO);
    }


    /**
     * 获取当前登录用户
     *
     * @param request HttpServletRequest
     * @return LoginUserVO 登录的脱敏后的用户信息
     */
    @GetMapping("/get/login")
    public BaseResponse<LoginUserVO> getLoginUser(HttpServletRequest request) {
        // 调用服务层方法获取当前登录用户
        User loginUser = userService.getLoginUser(request);
        // 调用服务层方法获取脱敏后的用户信息
        return ResultUtils.success(userService.getLoginUserVO(loginUser));
    }


    /**
     * 用户登出
     *
     * @param request HttpServletRequest
     * @return 登出结果
     */
    @PostMapping("/logout")
    public BaseResponse<Boolean> userLogout(HttpServletRequest request) {
        // 校验参数
        ThrowUtils.throwIf(request == null, ErrorCode.PARAMS_ERROR);
        // 调用服务层方法进行用户登出
        boolean result = userService.userLogout(request);
        // 返回结果
        return ResultUtils.success(result);
    }


    /**
     * 创建用户(仅管理员)
     * @param userAddRequest 用户添加请求
     * @return 新增用户的 id
     */
    @PostMapping("/add")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Long> addUser(@RequestBody UserAddRequest userAddRequest) {
        // 校验参数
        ThrowUtils.throwIf(userAddRequest == null, ErrorCode.PARAMS_ERROR);
        User user = new User();
        BeanUtil.copyProperties(userAddRequest, user);
        // 默认密码 12345678
        final String DEFAULT_PASSWORD = "12345678";
        String encryptPassword = userService.getEncryptPassword(DEFAULT_PASSWORD);
        user.setUserPassword(encryptPassword);
        boolean result = userService.save(user);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        return ResultUtils.success(user.getId());
    }

//    /**
//     * 根据 id 获取用户（仅管理员）
//     * @param id 用户 id
//     * @return 用户(未脱敏)
//     */
//    @GetMapping("/get")
//    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
//    public BaseResponse<User> getUserById(long id) {
//        ThrowUtils.throwIf(id <= 0, ErrorCode.PARAMS_ERROR);
//        User user = userService.getById(id);
//        ThrowUtils.throwIf(user == null, ErrorCode.NOT_FOUND_ERROR);
//        return ResultUtils.success(user);
//    }
//
//    /**
//     * 根据 id 获取包装类
//     * @param id 用户 id
//     * @return 用户包装类(脱敏)
//     **/
//    @GetMapping("/get/vo")
//    public BaseResponse<UserVO> getUserVOById(long id) {
//        BaseResponse<User> response = getUserById(id);
//        User user = response.getData();
//        return ResultUtils.success(userService.getUserVO(user));
//    }

    /**
     * 删除用户(仅管理员)
     * @param deleteRequest 删除请求
     * @return 是否删除成功
     */
    @PostMapping("/delete")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> deleteUser(@RequestBody DeleteRequest deleteRequest, HttpServletRequest request) {
        if (deleteRequest == null || deleteRequest.getId() == null || deleteRequest.getId() <= 0) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User loginUser = userService.getLoginUser(request);
        long id = deleteRequest.getId();
        ThrowUtils.throwIf(loginUser.getId() == id, ErrorCode.NO_AUTH_ERROR, "不能删除自己");
        User target = userService.getById(id);
        ThrowUtils.throwIf(target == null, ErrorCode.NOT_FOUND_ERROR, "用户不存在");
        if (UserConstant.ADMIN_ROLE.equals(target.getUserRole())) {
            long adminCount = userService.count(QueryWrapper.create().eq("userRole", UserConstant.ADMIN_ROLE));
            ThrowUtils.throwIf(adminCount <= 1, ErrorCode.OPERATION_ERROR, "不能删除最后一个管理员");
        }
        boolean b = userService.removeById(id);
        return ResultUtils.success(b);
    }

    /**
     * 更新用户(仅管理员)
     * @param userUpdateRequest 用户更新请求
     * @return 是否更新成功
     */
    @PostMapping("/update")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Boolean> updateUser(@RequestBody UserUpdateRequest userUpdateRequest) {
        if (userUpdateRequest == null || userUpdateRequest.getId() == null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR);
        }
        User user = new User();
        BeanUtil.copyProperties(userUpdateRequest, user);
        boolean result = userService.updateById(user);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR);
        return ResultUtils.success(true);
    }

    /**
     * 分页获取用户封装列表（仅管理员）
     *
     * @param userQueryRequest 查询请求参数
     * @return 用户封装列表(脱敏)
     */
    @PostMapping("/list/page/vo")
    @AuthCheck(mustRole = UserConstant.ADMIN_ROLE)
    public BaseResponse<Page<UserVO>> listUserVOByPage(@RequestBody UserQueryRequest userQueryRequest) {
        ThrowUtils.throwIf(userQueryRequest == null, ErrorCode.PARAMS_ERROR);
        long pageNum = userQueryRequest.getPageNum();
        long pageSize = userQueryRequest.getPageSize();
        Page<User> userPage = userService.page(Page.of(pageNum, pageSize),
                userService.getQueryWrapper(userQueryRequest));
        // 数据脱敏
        Page<UserVO> userVOPage = new Page<>(pageNum, pageSize, userPage.getTotalRow());
        List<UserVO> userVOList = userService.getUserVOList(userPage.getRecords());
        userVOPage.setRecords(userVOList);
        return ResultUtils.success(userVOPage);
    }

    /**
     * 更新本人资料（昵称/简介/头像 URL）
     *
     * @param userSelfUpdateRequest 资料更新请求
     * @param request               请求
     * @return 是否更新成功
     */
    @PostMapping("/self/update")
    public BaseResponse<Boolean> updateSelf(@RequestBody UserSelfUpdateRequest userSelfUpdateRequest,
                                            HttpServletRequest request) {
        ThrowUtils.throwIf(userSelfUpdateRequest == null, ErrorCode.PARAMS_ERROR);
        User loginUser = userService.getLoginUser(request);
        User updateUser = new User();
        updateUser.setId(loginUser.getId());
        if (userSelfUpdateRequest.getUserName() != null) {
            String userName = userSelfUpdateRequest.getUserName().trim();
            ThrowUtils.throwIf(StrUtil.isBlank(userName), ErrorCode.PARAMS_ERROR, "昵称不能为空");
            ThrowUtils.throwIf(userName.length() > 20, ErrorCode.PARAMS_ERROR, "昵称最长 20 个字符");
            updateUser.setUserName(userName);
        }
        if (userSelfUpdateRequest.getUserProfile() != null) {
            String userProfile = userSelfUpdateRequest.getUserProfile().trim();
            ThrowUtils.throwIf(userProfile.length() > 200, ErrorCode.PARAMS_ERROR, "简介最长 200 个字符");
            updateUser.setUserProfile(userProfile);
        }
        if (userSelfUpdateRequest.getUserAvatar() != null) {
            String userAvatar = userSelfUpdateRequest.getUserAvatar().trim();
            // 只允许本站头像桶下当前用户自己的地址，避免外链注入
            String avatarPrefix = cosClientConfig.getHost() + "/users/" + loginUser.getId() + "/avatars/";
            ThrowUtils.throwIf(!userAvatar.startsWith(avatarPrefix),
                    ErrorCode.PARAMS_ERROR, "头像地址不合法");
            updateUser.setUserAvatar(userAvatar);
        }
        updateUser.setUpdateTime(LocalDateTime.now());
        boolean result = userService.updateById(updateUser);
        ThrowUtils.throwIf(!result, ErrorCode.OPERATION_ERROR, "更新失败");
        return ResultUtils.success(true);
    }

    /**
     * 修改本人密码
     *
     * @param userPasswordUpdateRequest 改密请求
     * @param request                   请求
     * @return 是否修改成功
     */
    @PostMapping("/self/password")
    public BaseResponse<Boolean> updatePassword(@RequestBody UserPasswordUpdateRequest userPasswordUpdateRequest,
                                                HttpServletRequest request) {
        ThrowUtils.throwIf(userPasswordUpdateRequest == null, ErrorCode.PARAMS_ERROR);
        String oldPassword = userPasswordUpdateRequest.getOldPassword();
        String newPassword = userPasswordUpdateRequest.getNewPassword();
        String checkPassword = userPasswordUpdateRequest.getCheckPassword();
        ThrowUtils.throwIf(StrUtil.hasBlank(oldPassword, newPassword, checkPassword),
                ErrorCode.PARAMS_ERROR, "参数为空");
        ThrowUtils.throwIf(newPassword.length() < 8, ErrorCode.PARAMS_ERROR, "新密码至少 8 位");
        ThrowUtils.throwIf(!newPassword.equals(checkPassword),
                ErrorCode.PARAMS_ERROR, "两次输入的新密码不一致");
        User loginUser = userService.getLoginUser(request);
        return ResultUtils.success(userService.changePassword(loginUser.getId(), oldPassword, newPassword));
    }

    /**
     * 上传本人头像到 COS
     *
     * @param file    头像文件
     * @param request 请求
     * @return 头像访问 URL
     */
    @PostMapping("/avatar")
    public BaseResponse<String> uploadAvatar(@RequestParam("file") MultipartFile file,
                                             HttpServletRequest request) {
        User loginUser = userService.getLoginUser(request);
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
            return ResultUtils.success(imageAssetManager.upload(tempFile,
                    "users/" + loginUser.getId() + "/avatars", suffix));
        } catch (IOException | IllegalStateException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "头像上传失败");
        } finally {
            FileUtil.del(tempFile);
        }
    }

}
