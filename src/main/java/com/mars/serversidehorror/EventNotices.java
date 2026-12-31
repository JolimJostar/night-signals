package com.mars.serversidehorror;

import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/** Server-thread delivery. Subscribers may unsubscribe or schedule later work during a callback. */
final class EventNotices {
    private static final ThreadLocal<Boolean> DELIVERING = new ThreadLocal<>();
    private record Subscription(long key, long sequence, Consumer<EventOutcome> callback) {}

    // Iterators retain the current delivery order, even when a callback changes subscriptions.
    private final CopyOnWriteArrayList<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private long nextKey;

    static void requireOutsideListener() {
        if (DELIVERING.get() != null)
            throw new IllegalStateException("Event listeners must schedule work for a later tick");
    }

    Runnable observe(Consumer<EventOutcome> listener) {
        long key = ++nextKey;
        subscriptions.add(new Subscription(key, 0, Objects.requireNonNull(listener)));
        // A retained cancellation handle must not keep a callback, player or runtime alive after clear().
        return () -> subscriptions.removeIf(subscription -> subscription.key == key);
    }

    void onTerminal(long sequence, Consumer<EventOutcome> listener) {
        subscriptions.add(new Subscription(++nextKey, sequence, Objects.requireNonNull(listener)));
    }

    boolean empty() { return subscriptions.isEmpty(); }
    void clear() { subscriptions.clear(); }

    void publish(EventOutcome notice) {
        requireOutsideListener();
        DELIVERING.set(Boolean.TRUE);
        try {
            for (var subscription : subscriptions) {
                if (subscription.sequence != 0) {
                    if (subscription.sequence != notice.sequence() || !notice.terminal()) continue;
                    subscriptions.remove(subscription);
                }
                try {
                    subscription.callback.accept(notice);
                } catch (RuntimeException failure) {
                    subscriptions.remove(subscription);
                    Constants.LOG.warn("Detached failing event listener on {}", notice.id(), failure);
                }
            }
        } finally {
            DELIVERING.remove();
        }
    }
}
