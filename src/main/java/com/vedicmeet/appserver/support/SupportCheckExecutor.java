package com.vedicmeet.appserver.support;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.concurrent.*;
import java.util.function.Supplier;

/** Source five-second response deadline, bounded workers/queue; never starts a thread per request. */
@Component
public class SupportCheckExecutor {
    private final ExecutorService pool = new ThreadPoolExecutor(4, 4, 0, TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(32), task -> { Thread thread = new Thread(task, "support-bot-check"); thread.setDaemon(true); return thread; },
            new ThreadPoolExecutor.AbortPolicy());

    public <T> T run(Supplier<T> work) {
        Future<T> future = pool.submit(work::get);
        try { return future.get(5, TimeUnit.SECONDS); }
        catch (InterruptedException interrupted) { future.cancel(true); Thread.currentThread().interrupt(); throw new IllegalStateException("Support check interrupted"); }
        catch (ExecutionException | TimeoutException failure) { future.cancel(true); throw new IllegalStateException("Support check unavailable", failure); }
    }
    @PreDestroy public void close() { pool.shutdownNow(); }
}
