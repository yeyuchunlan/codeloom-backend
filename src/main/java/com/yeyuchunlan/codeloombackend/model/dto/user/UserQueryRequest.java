package com.yeyuchunlan.codeloombackend.model.dto.user;

import com.yeyuchunlan.codeloombackend.common.PageRequest;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serial;
import java.io.Serializable;
import java.time.LocalDateTime;
/**
 * 用户查询请求。
 *
 * @author yeyuchunlan
 */
@EqualsAndHashCode(callSuper = true)
@Data
public class UserQueryRequest extends PageRequest implements Serializable {

    /**
     * id
     */
    private Long id;

    /**
     * 用户昵称
     */
    private String userName;

    /**
     * 账号
     */
    private String userAccount;

    /**
     * 简介
     */
    private String userProfile;

    /**
     * 用户角色：user/admin
     */
    private String userRole;

    /**
     * 创建时间起始（含）
     */
    private LocalDateTime startTime;

    /**
     * 创建时间结束（含）
     */
    private LocalDateTime endTime;

    @Serial
    private static final long serialVersionUID = 1L;
}
