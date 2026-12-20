package com.yeyuchunlan.codeloombackend.exception;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ThrowUtilsTest {

    @Test
    void throwIf_条件不成立_不抛异常() {
        assertThatCode(() -> ThrowUtils.throwIf(false, ErrorCode.PARAMS_ERROR)).doesNotThrowAnyException();
    }

    @Test
    void throwIf_条件成立_抛出指定运行时异常() {
        RuntimeException exception = new IllegalStateException("boom");

        assertThatThrownBy(() -> ThrowUtils.throwIf(true, exception))
                .isSameAs(exception);
    }

    @Test
    void throwIf_条件成立_按错误码抛业务异常() {
        assertThatThrownBy(() -> ThrowUtils.throwIf(true, ErrorCode.NOT_FOUND_ERROR))
                .isInstanceOf(BusinessException.class)
                .hasMessage(ErrorCode.NOT_FOUND_ERROR.getMessage())
                .extracting("code").isEqualTo(ErrorCode.NOT_FOUND_ERROR.getCode());
    }

    @Test
    void throwIf_条件成立_按错误码与自定义消息抛业务异常() {
        assertThatThrownBy(() -> ThrowUtils.throwIf(true, ErrorCode.PARAMS_ERROR, "自定义消息"))
                .isInstanceOf(BusinessException.class)
                .hasMessage("自定义消息")
                .extracting("code").isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
    }
}
