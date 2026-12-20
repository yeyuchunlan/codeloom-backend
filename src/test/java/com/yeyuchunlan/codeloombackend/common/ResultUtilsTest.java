package com.yeyuchunlan.codeloombackend.common;

import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ResultUtilsTest {

    @Test
    void success_返回成功码与数据() {
        BaseResponse<String> response = ResultUtils.success("data");

        assertThat(response.getCode()).isZero();
        assertThat(response.getData()).isEqualTo("data");
        assertThat(response.getMessage()).isEqualTo("ok");
    }

    @Test
    void error_按错误码返回默认消息() {
        BaseResponse<?> response = ResultUtils.error(ErrorCode.PARAMS_ERROR);

        assertThat(response.getCode()).isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThat(response.getMessage()).isEqualTo(ErrorCode.PARAMS_ERROR.getMessage());
        assertThat(response.getData()).isNull();
    }

    @Test
    void error_按错误码与自定义消息返回() {
        BaseResponse<?> response = ResultUtils.error(ErrorCode.OPERATION_ERROR, "自定义失败");

        assertThat(response.getCode()).isEqualTo(ErrorCode.OPERATION_ERROR.getCode());
        assertThat(response.getMessage()).isEqualTo("自定义失败");
        assertThat(response.getData()).isNull();
    }

    @Test
    void error_按数字码与消息返回() {
        BaseResponse<?> response = ResultUtils.error(12345, "任意错误");

        assertThat(response.getCode()).isEqualTo(12345);
        assertThat(response.getMessage()).isEqualTo("任意错误");
        assertThat(response.getData()).isNull();
    }
}
