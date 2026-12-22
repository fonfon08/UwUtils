package xyz.uwutils.backend;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import net.minecraft.client.Minecraft;
import xyz.uwutils.runtime.RuntimeLog;

/**
 * Local JSON state store: config/uwutils/state.json under the game directory.
 * Same API the rest of the client was written against (getObject/set/save),
 * but the snapshot lives on disk and never leaves the machine.
 */
public final class RemoteState {

    private static final Object LOCK = new Object();
    private static final Object SAVE_LOCK = new Object();
    private static final long DEBOUNCE_MS = 350L;
    private static final long RETRY_MS = 2000L;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final ScheduledExecutorService SAVER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "UwUtils state save");
                thread.setDaemon(true);
                return thread;
            });

    private static JsonObject root = new JsonObject();
    private static boolean loaded;
    private static boolean dirty;
    private static boolean flushScheduled;

    private RemoteState() {
    }

    private static File stateFile() {
        try {
            Minecraft mc = Minecraft.getMinecraft();
            File base = mc != null && mc.mcDataDir != null ? mc.mcDataDir : new File(".");
            return new File(new File(base, "config" + File.separator + "uwutils"), "state.json");
        } catch (Throwable throwable) {
            return new File(new File(".", "config" + File.separator + "uwutils"), "state.json");
        }
    }

    private static void ensureLoaded() {
        synchronized (LOCK) {
            if (loaded) {
                return;
            }
            loaded = true;
            File file = stateFile();
            if (file == null || !file.isFile()) {
                return;
            }
            try (Reader reader = new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
                JsonElement parsed = new JsonParser().parse(reader);
                if (parsed != null && parsed.isJsonObject()) {
                    root = parsed.getAsJsonObject();
                }
            } catch (Throwable throwable) {
                RuntimeLog.failure("state load", throwable);
            }
        }
    }

    public static void reset(JsonObject state) {
        synchronized (LOCK) {
            ensureLoaded();
            root = state == null ? new JsonObject() : state;
            loaded = true;
            dirty = true;
        }
        scheduleFlush(DEBOUNCE_MS);
    }

    public static boolean isLoaded() {
        ensureLoaded();
        return true;
    }

    public static JsonObject root() {
        ensureLoaded();
        synchronized (LOCK) {
            return root;
        }
    }

    public static JsonObject getObject(String key) {
        ensureLoaded();
        synchronized (LOCK) {
            JsonElement element = root.get(key);
            if (element != null && element.isJsonObject()) {
                return element.getAsJsonObject();
            }
            return null;
        }
    }

    public static void set(String key, JsonElement value) {
        ensureLoaded();
        synchronized (LOCK) {
            root.add(key, value);
            dirty = true;
        }
        scheduleFlush(DEBOUNCE_MS);
    }

    /** Marks the state dirty and queues a debounced disk write. */
    public static void save() {
        ensureLoaded();
        synchronized (LOCK) {
            dirty = true;
        }
        scheduleFlush(DEBOUNCE_MS);
    }

    private static void scheduleFlush(long delayMs) {
        synchronized (LOCK) {
            if (!dirty || flushScheduled) {
                return;
            }
            flushScheduled = true;
        }
        SAVER.schedule(RemoteState::runFlush, delayMs, TimeUnit.MILLISECONDS);
    }

    private static void runFlush() {
        synchronized (LOCK) {
            flushScheduled = false;
        }
        boolean ok = flushNow();
        if (!ok) {
            boolean retry;
            synchronized (LOCK) {
                retry = dirty;
            }
            if (retry) {
                scheduleFlush(RETRY_MS);
            }
        }
    }

    /** Queues an immediate write without blocking the calling thread. */
    public static void flushAsync() {
        ensureLoaded();
        SAVER.execute(RemoteState::flushNow);
    }

    /** Blocking write of the current snapshot to disk. Returns true when clean. */
    public static boolean flushNow() {
        ensureLoaded();
        synchronized (SAVE_LOCK) {
            JsonObject snapshot;
            synchronized (LOCK) {
                if (!dirty) {
                    return true;
                }
                snapshot = copy(root);
                dirty = false;
            }
            if (write(snapshot)) {
                return true;
            }
            synchronized (LOCK) {
                dirty = true;
            }
            return false;
        }
    }

    private static boolean write(JsonObject snapshot) {
        File file = stateFile();
        File parent = file.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            RuntimeLog.info("state save failed: cannot create " + parent);
            return false;
        }
        File temp = new File(parent, "state.json.tmp");
        try {
            try (Writer writer = new OutputStreamWriter(new FileOutputStream(temp), StandardCharsets.UTF_8)) {
                GSON.toJson(snapshot, writer);
            }
            try {
                Files.move(temp.toPath(), file.toPath(),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } catch (Throwable throwable) {
            RuntimeLog.failure("state save", throwable);
            if (temp.isFile() && !temp.delete()) {
                temp.deleteOnExit();
            }
            return false;
        }
    }

    private static JsonObject copy(JsonObject source) {
        return new JsonParser().parse(source.toString()).getAsJsonObject();
    }

    public static void clear() {
        ensureLoaded();
        synchronized (LOCK) {
            root = new JsonObject();
            dirty = true;
        }
        scheduleFlush(DEBOUNCE_MS);
    }
}
