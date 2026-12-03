package com.memoagent.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

/**
 * 流式生成的内容缓冲：每个 turn 一个 Redis List，按 chunk 顺序追加。
 * 前端断线后凭 turnId + 已收 chunk 序号从 resume 端点续播。
 * <p>
 * 定位是<b>传输缓冲</b>，不是事实源——落库仍由 finishTurn 统一负责，
 * key 带 10 分钟 TTL 自清，完成终态后不再有读者。
 * 任何 Redis 故障都静默降级（{@link #available()} 变 false）：
 * 调用方退回「断连即止损」的旧行为，流式输出本身不受影响。
 * <p>
 * conversationId 编进 key：turnId 是随机 UUID 但仍不单独作为访问凭据，
 * 所有权校验由 requireOwned(conversationId) + key 前缀共同保证。
 */
@Component
public class StreamTurnBuffer {

    private static final Logger log = LoggerFactory.getLogger(StreamTurnBuffer.class);

    private static final String PREFIX = "memoagent:stream:";
    private static final Duration TTL = Duration.ofMinutes(10);

    public static final String RUNNING = "RUNNING";
    public static final String DONE = "DONE";
    public static final String FAILED = "FAILED";

    private final StringRedisTemplate redis;
    /** 第一次故障后置位：之后所有操作直接跳过，避免逐 token 打日志 */
    private volatile boolean broken;

    public StreamTurnBuffer(StringRedisTemplate redis) {
        this.redis = redis;
    }

    /** Redis 可用性。false 时调用方应走「断连即止损」的旧路径。 */
    public boolean available() {
        return !broken;
    }

    /** 一轮生成开始：清掉同 turnId 的残留，写入 RUNNING 状态。失败返回 false（当轮不缓冲）。 */
    public boolean start(Long conversationId, String turnId) {
        if (broken) {
            return false;
        }
        try {
            redis.delete(chunksKey(conversationId, turnId));
            redis.delete(settledKey(conversationId, turnId));
            redis.opsForValue().set(statusKey(conversationId, turnId), RUNNING, TTL);
            return true;
        } catch (RuntimeException exception) {
            breakOnce(exception);
            return false;
        }
    }

    /** 追加一个已清洗的 chunk。RPUSH 先于推送给前端，保证 Redis 里的进度不落后于客户端。 */
    public void append(Long conversationId, String turnId, String chunk) {
        if (broken) {
            return;
        }
        try {
            String key = chunksKey(conversationId, turnId);
            redis.opsForList().rightPush(key, chunk);
            redis.expire(key, TTL);
        } catch (RuntimeException exception) {
            breakOnce(exception);
        }
    }

    /** 从 offset 起读剩余 chunk（LRANGE offset -1）。Redis 不可用返回 null。 */
    public List<String> readFrom(Long conversationId, String turnId, long offset) {
        if (broken) {
            return null;
        }
        try {
            return redis.opsForList().range(chunksKey(conversationId, turnId), offset, -1);
        } catch (RuntimeException exception) {
            breakOnce(exception);
            return null;
        }
    }

    /** 读轮次状态：RUNNING / DONE / FAILED；key 过期或 Redis 不可用返回 null。 */
    public String status(Long conversationId, String turnId) {
        if (broken) {
            return null;
        }
        try {
            return redis.opsForValue().get(statusKey(conversationId, turnId));
        } catch (RuntimeException exception) {
            breakOnce(exception);
            return null;
        }
    }

    public void markDone(Long conversationId, String turnId, String status) {
        if (broken) {
            return;
        }
        try {
            redis.opsForValue().set(statusKey(conversationId, turnId), status, TTL);
        } catch (RuntimeException exception) {
            breakOnce(exception);
        }
    }

    /**
     * 孤儿轮收尾锁：后端重启后缓冲还在但没人收尾，多个续播连接同时发现孤儿轮时，
     * 只有 setIfAbsent 抢到锁的那次负责把半截内容落库，其余只等终态出现。
     */
    public boolean claimSettle(Long conversationId, String turnId) {
        if (broken) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(
                    redis.opsForValue().setIfAbsent(settledKey(conversationId, turnId), "1", TTL));
        } catch (RuntimeException exception) {
            breakOnce(exception);
            return false;
        }
    }

    private void breakOnce(RuntimeException exception) {
        if (!broken) {
            broken = true;
            log.warn("Redis 流式缓冲不可用，断线续播降级为「断连即止损」", exception);
        }
    }

    private String chunksKey(Long conversationId, String turnId) {
        return PREFIX + conversationId + ":" + turnId + ":chunks";
    }

    private String statusKey(Long conversationId, String turnId) {
        return PREFIX + conversationId + ":" + turnId + ":status";
    }

    private String settledKey(Long conversationId, String turnId) {
        return PREFIX + conversationId + ":" + turnId + ":settled";
    }
}
