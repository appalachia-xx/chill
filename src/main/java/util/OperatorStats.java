package util;

import java.util.concurrent.atomic.LongAdder;

public class OperatorStats {
    private final LongAdder count = new LongAdder();
    private final LongAdder totalNs = new LongAdder();

    public void record(long ns) {
        if (ns < 0) return;
        count.increment();
        totalNs.add(ns);
    }

    public long getCount() {
        return count.sum();
    }

    public long getTotalNS() {
        return totalNs.sum();
    }

    public double getAvgNS() {
        long c = getCount();
        return c == 0 ? 0.0 : (double) getTotalNS() / c;
    }

    public double getAvgMicroS() {
        return getAvgNS() / 1_000.0;
    }

    public double getAvgMS() {
        return getAvgNS() / 1_000_000.0;
    }
}
