package net.minecraftforge.fml.common.eventhandler;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflective event bus. Register scans {@link SubscribeEvent} methods once per
 * listener; post dispatches to every listener whose parameter type is
 * assignable from the event, honouring priority and receiveCanceled.
 */
public class EventBus {
    private static final class Entry {
        final Object owner;
        final Method method;
        final EventPriority priority;
        final boolean receiveCanceled;

        Entry(Object owner, Method method, SubscribeEvent anno) {
            this.owner = owner;
            this.method = method;
            this.priority = anno.priority();
            this.receiveCanceled = anno.receiveCanceled();
            this.method.setAccessible(true);
        }
    }

    private final Map<Object, List<Entry>> listeners = new ConcurrentHashMap<Object, List<Entry>>();

    public void register(Object target) {
        if (target == null || listeners.containsKey(target)) {
            return;
        }
        List<Entry> entries = new ArrayList<Entry>();
        Class<?> type = target.getClass();
        while (type != null && type != Object.class) {
            for (Method method : type.getDeclaredMethods()) {
                SubscribeEvent anno = method.getAnnotation(SubscribeEvent.class);
                if (anno == null) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if (params.length != 1) {
                    continue;
                }
                entries.add(new Entry(target, method, anno));
            }
            type = type.getSuperclass();
        }
        entries.sort(new Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                return a.priority.ordinal() - b.priority.ordinal();
            }
        });
        listeners.put(target, entries);
    }

    public void unregister(Object object) {
        listeners.remove(object);
    }

    public boolean post(Event event) {
        if (event == null) {
            return false;
        }
        for (List<Entry> batch : listeners.values()) {
            for (Entry entry : batch) {
                if (event.isCanceled() && !entry.receiveCanceled) {
                    continue;
                }
                Class<?> param = entry.method.getParameterTypes()[0];
                if (!param.isInstance(event)) {
                    continue;
                }
                try {
                    entry.method.invoke(entry.owner, event);
                } catch (Throwable throwable) {
                    Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                    System.err.println("[uwutils] event handler failed: "
                            + entry.method + " : " + cause);
                }
            }
        }
        return event.isCanceled();
    }
}
