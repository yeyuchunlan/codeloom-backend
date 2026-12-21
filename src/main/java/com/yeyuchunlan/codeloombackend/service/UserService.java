package com.yeyuchunlan.codeloombackend.service;

import com.mybatisflex.core.query.QueryWrapper;
import com.mybatisflex.core.service.IService;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserQueryRequest;
import com.yeyuchunlan.codeloombackend.model.dto.user.UserSelfUpdateRequest;
import com.yeyuchunlan.codeloombackend.model.entity.User;
import com.yeyuchunlan.codeloombackend.model.vo.LoginUserVO;
import com.yeyuchunlan.codeloombackend.model.vo.UserVO;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 用户服务。
 *
 * @author yeyuchunlan
 */
public interface UserService extends IService<User> {

    /**
     * 用户注册
     *
     * @param userAccount   用户账户
     * @param userPassword  用户密码
     * @param checkPassword 校验密码
     * @return 新用户 ID
     */
    long userRegister(String userAccount, String userPassword, String checkPassword);

    /**
     * 使用 BCrypt 加密密码
     *
     * @param userPassword 用户密码（明文）
     * @return BCrypt 哈希后的密码
     */
    String getEncryptPassword(String userPassword);

    /**
     * 获取脱敏的已登录用户信息
     *
     * @param user 已登录的用户
     * @return 脱敏的已登录用户信息
     *
     */
    LoginUserVO getLoginUserVO(User user);


    /**
     * 用户登录
     *
     * @param userAccount  用户账户
     * @param userPassword 用户密码
     * @param request HttpServletRequest
     * @return 脱敏后的用户信息
     */
    LoginUserVO userLogin(String userAccount, String userPassword, HttpServletRequest request);

    /**
     * 获取当前登录用户
     *
     * @param request HttpServletRequest
     * @return 当前登录用户
     */
    User getLoginUser(HttpServletRequest request);


    /**
     * 用户注销
     *
     * @param request HttpServletRequest
     * @return 是否注销成功
     */
    boolean userLogout(HttpServletRequest request);

    /**
     * 修改本人密码。
     *
     * @param userId      用户 ID
     * @param oldPassword 旧密码（明文）
     * @param newPassword 新密码（明文）
     * @return 是否修改成功
     */
    boolean changePassword(Long userId, String oldPassword, String newPassword);

    /**
     * 获取脱敏的用户信息
     *
     * @param user 用户
     * @return 脱敏的用户信息
     */
    UserVO getUserVO(User user);

    /**
     * 获取脱敏的用户信息列表
     *
     * @param userList 用户列表
     * @return 脱敏的用户信息列表
     */
    List<UserVO> getUserVOList(List<User> userList);

    /**
     * 将用户查询条件转换为数据库查询条件
     *
     * @param userQueryRequest 查询条件
     * @return 查询条件
     */
    QueryWrapper getQueryWrapper(UserQueryRequest userQueryRequest);

    /**
     * 更新本人资料（昵称/简介/头像 URL）。
     *
     * @param request   资料更新请求
     * @param loginUser 当前登录用户
     * @return 是否更新成功
     */
    boolean updateSelf(UserSelfUpdateRequest request, User loginUser);

    /**
     * 上传本人头像到 COS。
     *
     * @param file      头像文件
     * @param loginUser 当前登录用户
     * @return 头像访问 URL
     */
    String uploadAvatar(MultipartFile file, User loginUser);

    /**
     * 填充管理端用户列表的聚合字段（应用数、轮次数、最近活跃时间）。
     *
     * @param userVOList 用户视图列表
     */
    void fillAdminUserStats(List<UserVO> userVOList);
}
