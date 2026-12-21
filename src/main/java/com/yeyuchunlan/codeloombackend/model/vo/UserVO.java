package com.yeyuchunlan.codeloombackend.model.vo;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
/**
 * 用户视图对象。
 *
 * @author yeyuchunlan
 */
@Data
public class UserVO implements Serializable {

    /**
     * id
     */
    private Long id;

    /**
     * 账号
     */
    private String userAccount;

    /**
     * 用户昵称
     */
    private String userName;

    /**
     * 用户头像
     */
    private String userAvatar;

    /**
     * 用户简介
     */
    private String userProfile;

    /**
     * 用户角色：user/admin
     */
    private String userRole;

    /**
     * 创建时间
     */
    private LocalDateTime createTime;

    /**
     * 更新时间
     */
    private LocalDateTime updateTime;

    /**
     * 应用数量（仅 admin 列表填充）
     */
    private Long appCount;

    /**
     * 轮次数量（仅 admin 列表填充）
     */
    private Long turnCount;

    /**
     * 最近活跃时间（仅 admin 列表填充）
     */
    private LocalDateTime lastActiveTime;

    @Serial
    private static final long serialVersionUID = 1L;
}
