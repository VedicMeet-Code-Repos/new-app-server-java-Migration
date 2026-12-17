package com.vedicmeet.appserver.realtime;

/** Timer callbacks never block on Mongo/Redis. Test implementations can advance time deterministically. */
public interface JoinAckTasks {
    interface Cancellation {void cancel();}
    long now();
    Cancellation later(Runnable task,long delayMillis);
    void work(Runnable task);
}
