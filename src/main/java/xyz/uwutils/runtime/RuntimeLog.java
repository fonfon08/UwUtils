package xyz.uwutils.runtime;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;

/** Diagnostics go to stderr; the client never writes logs to disk. */
public final class RuntimeLog {
    private RuntimeLog() {
    }

    public static synchronized void info(String message) {
        write("INFO " + message);
    }

    public static synchronized void failure(String context, Throwable throwable) {
        StringWriter trace = new StringWriter();
        throwable.printStackTrace(new PrintWriter(trace));
        write("ERROR " + context + ": " + trace);
    }

    private static void write(String message) {
        String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").format(new Date()) + " " + message;
        System.err.println("[uwutils-runtime] " + line);
    }
}
