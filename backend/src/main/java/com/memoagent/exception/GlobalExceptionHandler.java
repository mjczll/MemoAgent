package com.memoagent.exception;

import com.memoagent.common.Result;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.io.IOException;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Result<Void>> handleBusiness(BusinessException exception) {
        return ResponseEntity.status(exception.getCode())
                .body(Result.fail(exception.getCode(), exception.getMessage()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleValid(MethodArgumentNotValidException exception) {
        FieldError fieldError = exception.getBindingResult().getFieldError();
        String message = fieldError != null && fieldError.getDefaultMessage() != null
                ? fieldError.getDefaultMessage()
                : "参数错误";
        return ResponseEntity.badRequest().body(Result.fail(400, message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraint(ConstraintViolationException exception) {
        String message = exception.getConstraintViolations().stream()
                .findFirst()
                .map(violation -> violation.getMessage())
                .orElse("参数错误");
        return ResponseEntity.badRequest().body(Result.fail(400, message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleUnreadable(HttpMessageNotReadableException exception) {
        return ResponseEntity.badRequest().body(Result.fail(400, "参数错误"));
    }

    /**
     * 静态资源不存在（浏览器自动请求的 /favicon.ico、手敲错路径等）不是故障。
     * 之前落到兜底分支会打成 ERROR 并返回 500，既误导排查也答错了状态码。
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNoResource(NoResourceFoundException exception) {
        log.debug("静态资源不存在：{}", exception.getResourcePath());
        return ResponseEntity.status(404).body(Result.fail(404, "资源不存在"));
    }

    /** 请求方法不支持（GET 打到 POST-only 路由等）：答 405，而不是落进兜底的 500 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        log.debug("请求方法不支持：{}", exception.getMessage());
        return ResponseEntity.status(405).body(Result.fail(405, "请求方法不支持"));
    }

    /**
     * SSE/异步响应通道已失效（客户端关页面、路由切换等正常断开）：静默处理。
     * 返回 void 不写响应体——响应的 Content-Type 已是 text/event-stream，
     * 若走兜底分支写 JSON 会报 No converter 并在日志刷屏。
     */
    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleAsyncNotUsable(AsyncRequestNotUsableException exception) {
        log.debug("异步响应通道已断开（客户端正常离开），忽略：{}", exception.getMessage());
    }

    /**
     * 客户端中途断开（关页面/刷新/超时）时 Tomcat 抛 IOException，属正常现象，降级为 debug；
     * 其余真实 IO 错误换类型重抛（避免 IOException 处理器自引用死循环），交回兜底按 500 处理。
     */
    @ExceptionHandler(IOException.class)
    public void handleIOException(IOException exception) {
        if (isClientDisconnect(exception)) {
            log.debug("客户端连接中断（正常现象），忽略：{}", exception.getMessage());
            return;
        }
        throw new IllegalStateException("IO error", exception);
    }

    /** 客户端断开的常见特征（Windows 中文 / 英文经典表述） */
    private boolean isClientDisconnect(Throwable exception) {
        String message = exception.getMessage() == null ? "" : exception.getMessage().toLowerCase();
        return message.contains("已建立的连接")
                || message.contains("connection reset")
                || message.contains("broken pipe");
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnknown(Exception exception) {
        log.error("Unhandled error", exception);
        return ResponseEntity.internalServerError().body(Result.fail(500, "服务器内部错误"));
    }
}
