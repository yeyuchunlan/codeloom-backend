package com.yeyuchunlan.codeloombackend.model.dto.user;

import lombok.Data;

import java.io.Serial;
import java.io.Serializable;

/**
 * 本人资料更新请求。
 */
@Data
public class UserSelfUpdateRequest implements Serializable {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * 用户昵称
     */
    private String userName;

    /**
     * 用户简介
     */
    private String userProfile;

    /**
     * 用户头像 URL（必须为本站 COS 下当前用户的头像地址）
     */
    private String userAvatar;
}
