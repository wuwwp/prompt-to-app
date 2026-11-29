package com.onetoall.generation.sse;

import com.onetoall.common.exception.ClientGoneException;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 直接在请求线程里写 text/event-stream，并定期发送注释行保活。
 */
public class SseWriter implements AutoCloseable {

    private static final byte[] HEARTBEAT = ": ping\n\n".getBytes(StandardCharsets.UTF_8);
    private static final ScheduledExecutorService HEARTBEAT_SCHEDULER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "sse-heartbeat");
                thread.setDaemon(true);
                return thread;
            });

    private final OutputStream out;
    private final Object lock = new Object();
    private final ScheduledFuture<?> heartbeat;
    private volatile boolean closed;

    public SseWriter(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType("text/event-stream;charset=UTF-8");
        response.setHeader("Cache-Control", "no-cache, no-transform");
        response.setHeader("Connection", "keep-alive");
        response.setHeader("X-Accel-Buffering", "no");
        this.out = response.getOutputStream();
        response.flushBuffer();
        this.heartbeat = HEARTBEAT_SCHEDULER.scheduleAtFixedRate(
                this::ping, 15, 15, TimeUnit.SECONDS);
    }

    public void send(TaskEvent event) {
        String payload = "id: " + event.seq() + "\n"
                + "event: " + event.type() + "\n"
                + "data: " + event.dataJson() + "\n\n";
        write(payload.getBytes(StandardCharsets.UTF_8));
    }

    public boolean isClosed() {
        return closed;
    }

    private void ping() {
        try {
            write(HEARTBEAT);
        } catch (ClientGoneException ignored) {
            // 客户端已断开，下一次业务写入时由上层的关闭逻辑结束任务
        }
    }

    private void write(byte[] bytes) {
        synchronized (lock) {
            if (closed) {
                throw new ClientGoneException();
            }
            try {
                out.write(bytes);
                out.flush();
            } catch (IOException ex) {
                closed = true;
                throw new ClientGoneException();
            }
        }
    }

    @Override
    public void close() {
        synchronized (lock) {
            closed = true;
        }
        heartbeat.cancel(false);
        try {
            out.close();
        } catch (IOException ignored) {
            // 连接已断开，无需处理
        }
    }
}
