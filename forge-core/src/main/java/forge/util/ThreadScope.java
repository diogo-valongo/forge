package forge.util;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ThreadFactory;

/**
 * Whose data the current thread works with (Forja-Mágica). A program that serves several players at once, such as the web server, runs each
 * player's work inside that player's scope. The scope follows the work into the threads it starts through {@link ThreadUtil} or {@link #wrap}.
 * A thread with no scope works with the program's own data, as every desktop and mobile thread does.
 */
public final class ThreadScope {
    private static final ThreadLocal<Object> CURRENT = new ThreadLocal<>();

    private ThreadScope() {
    }

    /** The current thread's scope, or null for the program's own data. */
    public static Object get() {
        return CURRENT.get();
    }

    /** Runs work inside a scope, then puts back the scope the thread had. */
    public static void run(final Object scope, final Runnable work) {
        final Object before = CURRENT.get();
        set(scope);
        try {
            work.run();
        } finally {
            set(before);
        }
    }

    /** The same work, which will run inside the scope of the thread that asks now. */
    public static Runnable wrap(final Runnable work) {
        final Object scope = CURRENT.get();
        return () -> run(scope, work);
    }

    /** Threads that work inside the scope of the thread that asks now, however late they are made. */
    public static ThreadFactory factory(final ThreadFactory threads) {
        final Object scope = CURRENT.get();
        return work -> threads.newThread(() -> run(scope, work));
    }

    /** A value that each scope has its own copy of, in place of a static field that several players would share. */
    public static final class Local<T> {
        // The key is null for the program's own copy
        private final Map<Object, T> values = Collections.synchronizedMap(new WeakHashMap<>());
        private final T initial;

        public Local(final T initial) {
            this.initial = initial;
        }

        public T get() {
            return values.getOrDefault(CURRENT.get(), initial);
        }

        public void set(final T value) {
            values.put(CURRENT.get(), value);
        }
    }

    private static void set(final Object scope) {
        if (scope == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(scope);
        }
    }
}
