package com.yeyuchunlan.codeloombackend.generation.session;

import dev.langchain4j.model.chat.response.StreamingHandle;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;

/**
 * 应用生成轮次注册表：按 appId 记录当前轮次（turnId）的取消标记、流句柄与终止器。
 * 生命周期与应用生成锁对齐；clear 只置 running=false，保留 cancelled 与 turnId。
 */
@Component
public class AppGenerationRegistry {

    private final ConcurrentHashMap<Long, Entry> entries = new ConcurrentHashMap<>();

    private final ConcurrentHashMap<String, Long> turnApps = new ConcurrentHashMap<>();

    /**
     * 开始新一轮：覆盖上一轮的状态。
     */
    public void begin(long appId, String turnId) {
        Entry entry = entries.computeIfAbsent(appId, key -> new Entry());
        synchronized (entry) {
            entry.running = true;
            entry.cancelled = false;
            entry.turnId = turnId;
            entry.handle = null;
            entry.terminator = null;
        }
        turnApps.put(turnId, appId);
    }

    /**
     * 请求取消当前轮：空闲（无运行中轮次）返回 false 且不创建标记。
     */
    public boolean requestCancel(long appId) {
        Entry entry = entries.get(appId);
        if (entry == null) {
            return false;
        }
        StreamingHandle handle;
        Runnable terminator;
        synchronized (entry) {
            if (!entry.running) {
                return false;
            }
            entry.cancelled = true;
            handle = entry.handle;
            terminator = entry.terminator;
        }
        if (handle != null) {
            handle.cancel();
        }
        if (terminator != null) {
            terminator.run();
        }
        return true;
    }

    /**
     * 登记流句柄；轮次不匹配、已结束或已取消时不写入。
     *
     * @return 是否属于当前可继续的轮次
     */
    public boolean registerHandle(String turnId, StreamingHandle handle) {
        Entry entry = current(turnId);
        if (entry == null) {
            return false;
        }
        synchronized (entry) {
            if (!entry.running || entry.cancelled) {
                return false;
            }
            entry.handle = handle;
            return true;
        }
    }

    /**
     * 登记终止器；若轮次已取消则立即执行终止器（与 requestCancel 使用 entry 内同一把锁）。
     *
     * @return 是否仍属于当前可继续的轮次
     */
    public boolean registerTerminator(String turnId, Runnable terminator) {
        Entry entry = current(turnId);
        if (entry == null) {
            return false;
        }
        boolean stop;
        synchronized (entry) {
            stop = !entry.running || entry.cancelled;
            if (!stop) {
                entry.terminator = terminator;
            }
        }
        if (stop) {
            terminator.run();
        }
        return !stop;
    }

    /**
     * 当前轮是否已被取消（陈旧轮或已清理返回 false）。
     */
    public boolean isCancelled(String turnId) {
        Entry entry = current(turnId);
        if (entry == null) {
            return false;
        }
        synchronized (entry) {
            return entry.cancelled;
        }
    }

    /**
     * 轮次结束：只置 running=false，保留 cancelled 与 turnId。
     */
    public void clear(long appId) {
        Entry entry = entries.get(appId);
        if (entry == null) {
            return;
        }
        synchronized (entry) {
            entry.running = false;
            entry.handle = null;
            entry.terminator = null;
            if (entry.turnId != null) {
                turnApps.remove(entry.turnId, appId);
            }
        }
    }

    /**
     * 应用删除后移除注册信息，避免 entries 按已删应用累积。
     */
    public void remove(long appId) {
        Entry entry = entries.remove(appId);
        if (entry == null) {
            return;
        }
        synchronized (entry) {
            entry.running = false;
            entry.cancelled = false;
            entry.handle = null;
            entry.terminator = null;
            if (entry.turnId != null) {
                turnApps.remove(entry.turnId, appId);
                entry.turnId = null;
            }
        }
    }

    private Entry current(String turnId) {
        if (turnId == null) {
            return null;
        }
        Long appId = turnApps.get(turnId);
        if (appId == null) {
            return null;
        }
        Entry entry = entries.get(appId);
        if (entry == null) {
            return null;
        }
        synchronized (entry) {
            if (!turnId.equals(entry.turnId)) {
                return null;
            }
        }
        return entry;
    }

    private static final class Entry {

        private boolean running;

        private boolean cancelled;

        private String turnId;

        private StreamingHandle handle;

        private Runnable terminator;
    }
}
