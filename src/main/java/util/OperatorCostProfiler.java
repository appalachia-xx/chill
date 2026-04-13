package util;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.LinkedHashMap;
import java.util.Map;

public class OperatorCostProfiler {
    private static volatile OperatorCostProfiler INSTANCE;

    public static synchronized void init(String outputPath) {
        if (INSTANCE == null) {
            INSTANCE = new OperatorCostProfiler(outputPath);
        }
    }

    public static OperatorCostProfiler get() {
        if (INSTANCE == null) {
            throw new IllegalStateException("OperatorCostProfiler is not initialized");
        }
        return INSTANCE;
    }

    public static synchronized void closeProfiler() {
        if (INSTANCE != null) {
            INSTANCE.close();
            INSTANCE = null;
        }
    }

    private final String outputPath;
    private final Map<String, OperatorStats> stats = new LinkedHashMap<>();

    private OperatorCostProfiler(String outputPath) {
        this.outputPath = outputPath;

        stats.put("tuple_sending", new OperatorStats());
        stats.put("pane_creation", new OperatorStats());
        stats.put("pane_update", new OperatorStats());
        stats.put("pane_aggregation", new OperatorStats());
        stats.put("pane_merge", new OperatorStats());
        stats.put("pane_merge_each_key", new OperatorStats());
        stats.put("pane_delete", new OperatorStats());
    }

    public void recordTupleSending(long ns) {
        stats.get("tuple_sending").record(ns);
    }

    public void recordPaneCreation(long ns) {
        stats.get("pane_creation").record(ns);
    }

    public void recordPaneUpdate(long ns) {
        stats.get("pane_update").record(ns);
    }

    public void recordPaneAggregation(long ns) {
        stats.get("pane_aggregation").record(ns);
    }

    public void recordPaneMerge(long ns) {
        stats.get("pane_merge").record(ns);
    }

    public void recordPaneMergePerKey(long ns) {
        stats.get("pane_merge_each_key").record(ns);
    }

    public void recordPaneDelete(long ns) {
        stats.get("pane_delete").record(ns);
    }

    private synchronized void close() {
        File out = new File(outputPath);
        File parent = out.getParentFile();
        if (parent != null) {
            parent.mkdirs();
        }

        try (PrintWriter printWriter = new PrintWriter(new FileWriter(out, false))) {
            printWriter.println("operation,count,total_ns,avg_ns,avg_micros,avg_ms");
            for (Map.Entry<String, OperatorStats> e: stats.entrySet()) {
                String name = e.getKey();
                OperatorStats stat = e.getValue();
                printWriter.printf(
                    "%s,%d,%d,%.7f,%.10f,%.13f%n",
                    name,
                    stat.getCount(),
                    stat.getTotalNS(),
                    stat.getAvgNS(),
                    stat.getAvgMicroS(),
                    stat.getAvgMS()
                );
            }
        } catch (IOException e) {
            throw new RuntimeException("failed to write operator cost profile to " + outputPath, e);
        }
    }
}
