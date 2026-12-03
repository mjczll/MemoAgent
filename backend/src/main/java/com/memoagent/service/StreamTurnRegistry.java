package com.memoagent.service;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进行中生成轮的进程内注册表。两个用途：
 * <ul>
 *   <li>「停止」端点按对话 id 找到活跃轮并触发其停止动作；</li>
 *   <li>续播端点判断 RUNNING 状态的轮是否还活着——状态在 Redis 里说 RUNNING
 *       但注册表里没有，说明后端重启过（孤儿轮），需要有人把半截内容落库收尾。</li>
 * </ul>
 * 同时承担同对话并发守卫：断连后生成继续跑，前端刷新页面会丢掉本地守卫，
 * 同对话的第二轮必须在这里被挡住。
 */
@Component
public class StreamTurnRegistry {

    /**
     * @param conversationId 所属对话
     * @param stopAction     用户主动停止时执行：dispose 订阅 + 半截内容落库
     */
    public record LiveTurn(Long conversationId, Runnable stopAction) {
    }

    private final Map<String, LiveTurn> turns = new ConcurrentHashMap<>();
    private final Map<Long, String> byConversation = new ConcurrentHashMap<>();

    public void register(String turnId, Long conversationId, Runnable stopAction) {
        turns.put(turnId, new LiveTurn(conversationId, stopAction));
        byConversation.put(conversationId, turnId);
    }

    public LiveTurn get(String turnId) {
        return turns.get(turnId);
    }

    public LiveTurn findByConversation(Long conversationId) {
        String turnId = byConversation.get(conversationId);
        return turnId == null ? null : turns.get(turnId);
    }

    /** 正常结束/失败/停止都要注销；按值删除避免并发轮误删新注册的条目 */
    public void unregister(String turnId, Long conversationId) {
        turns.remove(turnId);
        byConversation.remove(conversationId, turnId);
    }
}
