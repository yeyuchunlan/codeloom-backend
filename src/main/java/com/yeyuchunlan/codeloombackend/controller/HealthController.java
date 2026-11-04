package com.yeyuchunlan.codeloombackend.controller;

import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
/**
 * 健康检查
 *
 */
@RestController
@RequestMapping("/health")
public class HealthController {

    @GetMapping("/")
    public BaseResponse<String> healthCheck() {
        return ResultUtils.success( "ok");
    }
}
