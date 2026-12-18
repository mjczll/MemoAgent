package com.memoagent.ai;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.time.Duration;
import java.util.function.Supplier;

/**
 * 模型调用统一重试。首次调用（或间隔较久后的调用）常因连接池冷启动、
 * TLS/DNS 抖动、上游瞬时 5xx / 限流而失败，这类瞬时故障重试一两次就能恢复；
 * 没有重试时用户看到的是「这次没有得到有效回复」，体验等同于掉线。
 *
 * 只重试「值得重试」的错误：网络类异常与 5xx/429；
 * 4xx（鉴权失败、参数非法等请求本身的问题）重试也不会好，直接抛出。
 */
@Slf4j
public final class ModelCallRetry {

    /** 最大尝试次数（含首次）。2 次重试加指数退避能兜住绝大多数瞬时抖动。 */
    private static final int MAX_ATTEMPTS = 3;

    /** 重试基础间隔，按次数指数退避：2s → 4s。 */
    private static final Duration BACKOFF = Duration.ofSeconds(2);

    private ModelCallRetry() {
    }

    /** 阻塞式调用统一入口：失败按指数退避重试；重试间隔内被中断则立即放弃并抛出最后一次的错误。 */
    public static <T> T call(String action, Supplier<T> call) {
        RuntimeException last = null;
        long delayMs = BACKOFF.toMillis();
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            try {
                return call.get();
            } catch (RuntimeException exception) {
                last = exception;
                if (attempt == MAX_ATTEMPTS || !retryable(exception)) {
                    break;
                }
                log.warn("{}：第 {}/{} 次调用失败，{}ms 后重试", action, attempt, MAX_ATTEMPTS, delayMs, exception);
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
                delayMs *= 2;
            }
        }
        throw last;
    }

    /** 是否值得重试：网络/超时类异常与 5xx、429 属瞬时故障；其余是请求本身的问题。 */
    static boolean retryable(Throwable error) {
        if (error instanceof WebClientResponseException response) {
            int status = response.getStatusCode().value();
            return status >= 500 || status == 429;
        }
        // Spring AI 把 4xx 包装成 NonTransientAiException：鉴权/配额/参数问题，重试无意义
        return !(error instanceof NonTransientAiException)
                && !(error instanceof IllegalArgumentException);
    }
}
