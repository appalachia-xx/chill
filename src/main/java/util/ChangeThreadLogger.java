package util;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;

// import javax.management.RuntimeErrorException;

public class ChangeThreadLogger {
    private static PrintWriter writer;
    private static final ReentrantLock lock = new ReentrantLock();

    public static void init(String path) {
        try {
            writer = new PrintWriter(new FileWriter(path, true)); // append mode
            // writer.println("timestamp,source,wa,ws,thread");
            writer.flush();
        } catch (IOException e) {
            throw new RuntimeException("failed to initialize ChangeThreadLogger", e);
        }
    }

    public static void log (String source, long wa, long ws) {
        long ts = Instant.now().toEpochMilli();
        String thread = Thread.currentThread().getName();
        lock.lock();
        try {
            writer.printf("%d,%s,%d,%d,%s\n", ts, source, wa, ws, thread);
            writer.flush();
        } finally {
            lock.unlock();
        }
    }

    public static void close() {
        if (writer != null) {
            writer.close();
        }
    }
}
