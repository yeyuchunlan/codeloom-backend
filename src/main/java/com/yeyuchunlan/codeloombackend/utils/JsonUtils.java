package com.yeyuchunlan.codeloombackend.utils;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyuchunlan.codeloombackend.exception.BusinessException;
import com.yeyuchunlan.codeloombackend.exception.ErrorCode;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Component;

/**
 * JSON 序列化工具：复用 Spring MVC 的 ObjectMapper，用于对外 HTTP/SSE 输出，保证字段类型一致。
 * <p>
 * 边界：内部流协议（AI 分片消息、工具参数、事件落库 JSON）统一用 Hutool，不走本类。
 */
@Component
public class JsonUtils {

    @Resource
    private ObjectMapper objectMapper;

    /**
     * 将对象序列化为 JSON 字符串。
     *
     * @param value 待序列化对象
     * @return JSON 字符串
     */
    public String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "JSON 序列化失败");
        }
    }
}
