package com.vedicmeet.appserver.realtime;

import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Bounded transport work; no one-thread-per-client or blocking sleep on a Netty event loop. */
@Component
public class JoinAckExecutors implements JoinAckTasks {
    private final ScheduledThreadPoolExecutor timer=new ScheduledThreadPoolExecutor(2,threads("vm-join-clock-"));
    private final ThreadPoolExecutor work=new ThreadPoolExecutor(4,8,30,TimeUnit.SECONDS,new ArrayBlockingQueue<>(256),threads("vm-join-io-"),new ThreadPoolExecutor.AbortPolicy());
    public JoinAckExecutors(){timer.setRemoveOnCancelPolicy(true);}
    public long now(){return System.currentTimeMillis();}
    public Cancellation later(Runnable task,long delayMillis){var future=timer.schedule(task,Math.max(0,delayMillis),TimeUnit.MILLISECONDS);return ()->future.cancel(false);}
    public void work(Runnable task){work.execute(task);}
    @PreDestroy public void close(){timer.shutdownNow();work.shutdownNow();}
    private static ThreadFactory threads(String prefix){var number=new AtomicInteger();return task->{Thread thread=new Thread(task,prefix+number.incrementAndGet());thread.setDaemon(true);return thread;};}
}
