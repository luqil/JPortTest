package com.luqili.htools.jporttest;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 端口扫描引擎，供 UI 调用。回调方法均在工作线程中触发，UI 需自行切换到 EDT。
 * 开放端口会进一步通过 {@link ProtocolDetector} 识别协议。
 */
public class PortScanner {

    public interface Listener {
        void onPortOpen(int port, String protocol);

        void onProgress(int scanned, int total);

        /** 扫描结束（完成或被取消），只触发一次。 */
        void onFinished(boolean cancelled, int openCount);
    }

    private static final int CHUNK_SIZE = 256;

    private final String address;
    private final int timeOut;
    private final AtomicInteger scanned = new AtomicInteger();
    private final AtomicInteger openCount = new AtomicInteger();
    private volatile ExecutorService pool;
    private volatile boolean cancelled;

    public PortScanner(String address, int timeOut) {
        this.address = address;
        this.timeOut = timeOut;
    }

    public void scan(int startPort, int endPort, int threadCount, Listener listener) {
        int total = endPort - startPort + 1;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        this.pool = executor;
        Thread coordinator = new Thread(() -> {
            try {
                for (int base = startPort; base <= endPort && !cancelled; base += CHUNK_SIZE) {
                    final int from = base;
                    final int to = Math.min(base + CHUNK_SIZE - 1, endPort);
                    executor.submit(() -> {
                        for (int p = from; p <= to && !cancelled; p++) {
                            if (Main.testPort(address, p, timeOut)) {
                                String protocol = ProtocolDetector.detect(address, p, timeOut);
                                openCount.incrementAndGet();
                                listener.onPortOpen(p, protocol);
                            }
                            listener.onProgress(scanned.incrementAndGet(), total);
                        }
                    });
                }
                executor.shutdown();
                while (!executor.awaitTermination(1, TimeUnit.SECONDS)) {
                    // 等待全部任务结束
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            listener.onFinished(cancelled, openCount.get());
        }, "port-scanner");
        coordinator.setDaemon(true);
        coordinator.start();
    }

    public void cancel() {
        cancelled = true;
        ExecutorService executor = pool;
        if (executor != null) {
            executor.shutdownNow();
        }
    }
}
