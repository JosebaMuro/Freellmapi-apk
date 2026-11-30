package io.github.josebamuro.freellmapi;

import java.util.ArrayDeque;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Process-wide server status, shared by the service and the UI. */
final class ServerState {
    enum Status { STOPPED, PREPARING, STARTING, RUNNING, STOPPING, ERROR }

    private static final int MAX_LINES = 400;
    private static final Pattern SETUP_CODE = Pattern.compile("setup code:\\s*([A-Z0-9]{6,})");

    private static Status status = Status.STOPPED;
    private static String detail = "";
    private static String setupCode = null;
    private static final ArrayDeque<String> log = new ArrayDeque<>();
    private static long version = 0;

    private ServerState() {}

    static synchronized void set(Status s, String d) {
        status = s;
        detail = d == null ? "" : d;
        version++;
    }

    static synchronized Status status() {
        return status;
    }

    static synchronized String detail() {
        return detail;
    }

    static synchronized String setupCode() {
        return setupCode;
    }

    static synchronized long version() {
        return version;
    }

    static synchronized void clearLog() {
        log.clear();
        setupCode = null;
        version++;
    }

    static synchronized void appendLog(String line) {
        if (log.size() >= MAX_LINES) log.removeFirst();
        log.addLast(line);
        Matcher m = SETUP_CODE.matcher(line);
        if (m.find()) setupCode = m.group(1);
        if (line.contains("Server running on") && status == Status.STARTING) {
            status = Status.RUNNING;
            detail = "";
        }
        version++;
    }

    static synchronized String logText() {
        StringBuilder sb = new StringBuilder();
        for (String l : log) sb.append(l).append('\n');
        return sb.toString();
    }
}
