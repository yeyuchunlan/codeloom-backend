package com.yeyuchunlan.codeloombackend.exception;

import com.yeyuchunlan.codeloombackend.common.BaseResponse;
import com.yeyuchunlan.codeloombackend.common.ResultUtils;
import com.yeyuchunlan.codeloombackend.utils.JsonUtils;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.annotation.Resource;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * 全局异常处理器
 */
@Hidden
@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @Resource
    private JsonUtils jsonUtils;

    @ExceptionHandler(BusinessException.class)
    public BaseResponse<?> businessExceptionHandler(BusinessException e) {
        // 业务异常是预期分支（限流、无权限、正在生成等），不打堆栈，避免刷日志
        log.warn("BusinessException: code={}, message={}", e.getCode(), e.getMessage());
        // 尝试处理 SSE 请求
        if (handleSseError(e.getCode(), e.getMessage())) {
            return null;
        }
        // 对于普通请求，返回标准 JSON 响应
        return ResultUtils.error(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(RuntimeException.class)
    public BaseResponse<?> runtimeExceptionHandler(RuntimeException e) {
        log.error("RuntimeException", e);
        // 尝试处理 SSE 请求
        if (handleSseError(ErrorCode.SYSTEM_ERROR.getCode(), "系统错误")) {
            return null;
        }
        return ResultUtils.error(ErrorCode.SYSTEM_ERROR, "系统错误");
    }

    /**
     * 上传文件超过大小限制：返回参数错误，避免被通用处理器吞成系统错误。
     */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public BaseResponse<?> maxUploadSizeExceededHandler(MaxUploadSizeExceededException e) {
        log.warn("上传文件超过大小限制: {}", e.getMessage());
        return ResultUtils.error(ErrorCode.PARAMS_ERROR.getCode(), "图片大小超过上传上限");
    }

    /**
     * 处理SSE请求的错误响应
     *
     * @param errorCode 错误码
     * @param errorMessage 错误信息
     * @return true表示是SSE请求并已处理，false表示不是SSE请求
     */
    private boolean handleSseError(int errorCode, String errorMessage) {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return false;
        }
        HttpServletRequest request = attributes.getRequest();
        HttpServletResponse response = attributes.getResponse();
        // 判断是否是SSE请求（通过Accept头或URL路径）
        String accept = request.getHeader("Accept");
        String uri = request.getRequestURI();
        if (!((accept != null && accept.contains("text/event-stream")) ||
                uri.contains("/chat/gen/code"))) {
            return false;
        }
        // 响应已提交（流式输出已开始）时不能再写任何内容，只记录日志
        if (response.isCommitted()) {
            log.warn("SSE响应已提交，无法写入错误帧: code={}, message={}", errorCode, errorMessage);
            return true;
        }
        try {
            // 设置SSE响应头
            response.setContentType("text/event-stream");
            response.setCharacterEncoding("UTF-8");
            response.setHeader("Cache-Control", "no-cache");
            response.setHeader("Connection", "keep-alive");
            // 构造错误消息的SSE格式
            Map<String, Object> errorData = Map.of(
                    "error", true,
                    "code", errorCode,
                    "message", errorMessage
            );
            String errorJson = jsonUtils.toJson(errorData);
            // 与流式输出使用同一通道（OutputStream），避免 getWriter 与 getOutputStream 冲突
            ServletOutputStream outputStream = response.getOutputStream();
            outputStream.write(("event: business-error\ndata: " + errorJson + "\n\n")
                    .getBytes(StandardCharsets.UTF_8));
            outputStream.write("event: done\ndata: {}\n\n".getBytes(StandardCharsets.UTF_8));
            outputStream.flush();
            // 表示已处理SSE请求
            return true;
        } catch (IOException | IllegalStateException writeException) {
            log.error("Failed to write SSE error response", writeException);
            // 即使写入失败，也表示这是SSE请求
            return true;
        }
    }
}
