package com.yeyuchunlan.codeloombackend.exception;

import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.utils.JsonUtils;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTest {

    private GlobalExceptionHandler handler;
    private JsonUtils jsonUtils;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        jsonUtils = mock(JsonUtils.class);
        ReflectionTestUtils.setField(handler, "jsonUtils", jsonUtils);
    }

    @AfterEach
    void tearDown() {
        RequestContextHolder.resetRequestAttributes();
    }

    private void bindRequest(MockHttpServletRequest request, MockHttpServletResponse response) {
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));
    }

    @Test
    void 业务异常_非SSE_返回对应错误码与消息() {
        BaseResponse<?> response = handler.businessExceptionHandler(
                new BusinessException(ErrorCode.PARAMS_ERROR, "参数有问题"));

        assertThat(response.getCode()).isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThat(response.getMessage()).isEqualTo("参数有问题");
        assertThat(response.getData()).isNull();
    }

    @Test
    void 运行时异常_非SSE_返回系统错误且不泄露细节() {
        BaseResponse<?> response = handler.runtimeExceptionHandler(new RuntimeException("内部秘密"));

        assertThat(response.getCode()).isEqualTo(ErrorCode.SYSTEM_ERROR.getCode());
        assertThat(response.getMessage()).isEqualTo("系统错误");
        assertThat(response.getData()).isNull();
    }

    @Test
    void 上传超限_返回参数错误() {
        BaseResponse<?> response = handler.maxUploadSizeExceededHandler(
                new MaxUploadSizeExceededException(1024));

        assertThat(response.getCode()).isEqualTo(ErrorCode.PARAMS_ERROR.getCode());
        assertThat(response.getMessage()).isEqualTo("图片大小超过上传上限");
    }

    @Test
    void SSE请求_写入业务错误帧与结束帧() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept", "text/event-stream");
        MockHttpServletResponse response = new MockHttpServletResponse();
        bindRequest(request, response);
        when(jsonUtils.toJson(any())).thenReturn("{\"error\":true,\"code\":40000,\"message\":\"bad\"}");

        BaseResponse<?> result = handler.businessExceptionHandler(
                new BusinessException(ErrorCode.PARAMS_ERROR, "bad"));

        assertThat(result).isNull();
        assertThat(response.getContentType()).startsWith("text/event-stream");
        assertThat(response.getCharacterEncoding()).isEqualTo("UTF-8");
        assertThat(response.getHeader("Cache-Control")).isEqualTo("no-cache");
        assertThat(response.getHeader("Connection")).isEqualTo("keep-alive");
        String body = response.getContentAsString(StandardCharsets.UTF_8);
        assertThat(body).isEqualTo("event: business-error\ndata: "
                + "{\"error\":true,\"code\":40000,\"message\":\"bad\"}\n\n"
                + "event: done\ndata: {}\n\n");
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(jsonUtils).toJson(captor.capture());
        assertThat(captor.getValue()).containsEntry("error", true)
                .containsEntry("code", 40000).containsEntry("message", "bad");
    }

    @Test
    void SSE请求_按URI识别_无Accept头也写事件帧() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRequestURI("/app/chat/gen/code");
        MockHttpServletResponse response = new MockHttpServletResponse();
        bindRequest(request, response);
        when(jsonUtils.toJson(any())).thenReturn("{}");

        BaseResponse<?> result = handler.runtimeExceptionHandler(new RuntimeException("x"));

        assertThat(result).isNull();
        assertThat(response.getContentAsString(StandardCharsets.UTF_8))
                .contains("event: business-error").contains("event: done");
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(jsonUtils).toJson(captor.capture());
        assertThat(captor.getValue()).containsEntry("code", ErrorCode.SYSTEM_ERROR.getCode())
                .containsEntry("message", "系统错误");
    }

    @Test
    void SSE响应已提交_不再写入任何内容() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept", "text/event-stream");
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setCommitted(true);
        bindRequest(request, response);

        BaseResponse<?> result = handler.businessExceptionHandler(
                new BusinessException(ErrorCode.PARAMS_ERROR, "bad"));

        assertThat(result).isNull();
        assertThat(response.getContentAsString()).isEmpty();
        verify(jsonUtils, never()).toJson(any());
    }

    @Test
    void 非SSE请求_返回普通响应体且不写响应流() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Accept", "application/json");
        request.setRequestURI("/app/add");
        MockHttpServletResponse response = new MockHttpServletResponse();
        bindRequest(request, response);

        BaseResponse<?> result = handler.businessExceptionHandler(
                new BusinessException(ErrorCode.NOT_FOUND_ERROR, "missing"));

        assertThat(result.getCode()).isEqualTo(ErrorCode.NOT_FOUND_ERROR.getCode());
        assertThat(result.getMessage()).isEqualTo("missing");
        assertThat(response.getContentAsString()).isEmpty();
    }

    @Test
    void SSE写出异常_吞掉异常并返回null() throws IOException {
        HttpServletRequest request = mock(HttpServletRequest.class);
        HttpServletResponse response = mock(HttpServletResponse.class);
        when(request.getHeader("Accept")).thenReturn("text/event-stream");
        when(request.getRequestURI()).thenReturn("/app/chat/gen/code");
        when(response.isCommitted()).thenReturn(false);
        ServletOutputStream outputStream = mock(ServletOutputStream.class);
        when(response.getOutputStream()).thenThrow(new IOException("closed"));
        when(jsonUtils.toJson(any())).thenReturn("{}");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request, response));

        BaseResponse<?> result = handler.businessExceptionHandler(
                new BusinessException(ErrorCode.PARAMS_ERROR, "bad"));

        assertThat(result).isNull();
        verify(outputStream, never()).flush();
    }
}
