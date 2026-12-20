package com.yeyuchunlan.codeloombackend.controller;

import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HealthControllerTest {

    private final HealthController controller = new HealthController();

    @Test
    void healthCheck_返回ok() {
        BaseResponse<String> response = controller.healthCheck();

        assertThat(response.getCode()).isZero();
        assertThat(response.getData()).isEqualTo("ok");
        assertThat(response.getMessage()).isEqualTo("ok");
    }
}
