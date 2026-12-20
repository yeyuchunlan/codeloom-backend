package com.yeyuchunlan.codeloombackend.controller;

import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
/**
 * 健康检查接口。
 */
@Hidden
@RestController
@RequestMapping("/health")
public class HealthController {

    /**
     * 服务存活探测。
     *
     * @return 固定返回 ok
     */
    @GetMapping
    public BaseResponse<String> healthCheck() {
        return ResultUtils.success("ok");
    }
}
