package com.yeyuchunlan.codeloombackend.utils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class JsonUtilsTest {

    @Test
    void toJson_正常序列化对象() {
        JsonUtils jsonUtils = new JsonUtils();
        ReflectionTestUtils.setField(jsonUtils, "objectMapper", new ObjectMapper());

        String json = jsonUtils.toJson(Map.of("d", "hello"));

        assertThat(json).isEqualTo("{\"d\":\"hello\"}");
    }

    @Test
    void toJson_序列化失败_抛系统异常() throws Exception {
        JsonUtils jsonUtils = new JsonUtils();
        ObjectMapper objectMapper = mock(ObjectMapper.class);
        when(objectMapper.writeValueAsString(any())).thenThrow(mock(JsonProcessingException.class));
        ReflectionTestUtils.setField(jsonUtils, "objectMapper", objectMapper);

        assertThatThrownBy(() -> jsonUtils.toJson(new Object()))
                .isInstanceOf(BusinessException.class)
                .hasMessage("JSON 序列化失败")
                .extracting("code").isEqualTo(ErrorCode.SYSTEM_ERROR.getCode());
    }
}
