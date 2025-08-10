package util;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * A utility class to compute pane boundaries based on combinations
 * of window advances (WA) and window sizes (WS).
 *
 * <p>
 * Assumptions:
 * - All WA and WS values are strictly positive.
 * - For every pair (WA, WS), WA <= WS.
 * - Any given ts used in boundary calculations satisfies ts > WS.
 */
public class PaneCalculator {
    public Logger logger = LogManager.getLogger();
    //to measure how long this algorithm takes in average for each call
    private final AtomicLong totalNanos = new AtomicLong(0);
    private final AtomicLong calls = new AtomicLong(0);

    /**
     * Simple immutable pair class to represent (start, end) boundaries or (WA, WS)
     * combinations.
     */
    public static class LongPair {
        public final long start;
        public final long end;

        public LongPair(long start, long end) {
            this.start = start;
            this.end = end;
        }

        @Override
        public String toString() {
            return "(" + start + ", " + end + ")";
        }
    }

    // All (WA, WS) combinations
    private final List<LongPair> waWsPairs;

    /**
     * Constructs a PaneCalculator with all combinations of the given WAs and WSs.
     * Each combination is stored as a LongPair: (WA, WS)
     */
    public PaneCalculator(long[] was, long[] wss) {
        this.waWsPairs = new ArrayList<>();
        for (long wa : was) {
            for (long ws : wss) {
                if (wa > 0 && ws > 0 && wa <= ws) {
                    waWsPairs.add(new LongPair(wa, ws));
                }
            }
        }
    }

    /**
     * Returns the list of all (WA, WS) combinations, with index preserved.
     */
    public List<LongPair> getWaWsPairs() {
        return waWsPairs;
    }

    /**
     * Computes Omega value based on ts, WA, and WS.
     * This value is used in restart semantics to compute the left pane boundary.
     */
    private long computeOmega(long ts, long wa, long ws) {
        return (ts % wa < ws % wa || ws % wa == 0)
                ? (long) Math.ceil((double) ws / wa)
                : (long) Math.ceil((double) ws / wa) - 1;
    }

    /**
     * Computes the left pane boundary under restart semantics.
     */
    private long computeLeftBoundary(long ts, long wa, long ws, long omega) {
        return Math.max((ts / wa) * wa, (ts / wa - omega) * wa + ws);
    }

    /**
     * Computes the right pane boundary (common to both restart and strict).
     */
    private long computeRightBoundary(long ts, long wa, long ws, long omega) {
        return Math.min((ts / wa - (omega - 1)) * wa + ws, (ts / wa + 1) * wa);
    }

    /**
     * Returns pane boundaries assuming RESTART semantics.
     *
     * @param index index of the (WA, WS) pair
     * @param ts   timestamp
     * @return LongPair (start, end) of the pane
     */
    // public LongPair getPaneBoundariesRestart(int index, long ts) {
    //     if (index < 0 || index >= waWsPairs.size()) {
    //         throw new IndexOutOfBoundsException("Invalid WA/WS pair index.");
    //     }

    //     long wa = waWsPairs.get(index).start;
    //     long ws = waWsPairs.get(index).end;
    //     long omega = computeOmega(ts, wa, ws);

    //     return new LongPair(
    //             computeLeftBoundary(ts, wa, ws, omega),
    //             computeRightBoundary(ts, wa, ws, omega));
    // }

    /**
     * Returns the strictest pane boundaries for a given ts,
     * computed across all (WA, WS) combinations.
     * The start is the latest of all left boundaries,
     * and the end is the earliest of all right boundaries.
     */
    public LongPair getPaneBoundariesStrict(long ts) {
        long leftBoundary = Long.MIN_VALUE;
        long rightBoundary = Long.MAX_VALUE;

        for (LongPair pair : waWsPairs) {
            long wa = pair.start;
            long ws = pair.end;
            long omega = computeOmega(ts, wa, ws);

            long currentLeft = computeLeftBoundary(ts, wa, ws, omega);
            long currentRight = computeRightBoundary(ts, wa, ws, omega);

            if (currentLeft > leftBoundary) {
                leftBoundary = currentLeft;
                // If the pane became unitary just stop
                if (rightBoundary - leftBoundary == 1) {
                    break;
                }
            }
            if (currentRight < rightBoundary) {
                rightBoundary = currentRight;
                // If the pane became unitary just stop
                if (rightBoundary - leftBoundary == 1) {
                    break;
                }
            }
        }

        if (leftBoundary > rightBoundary) {
            throw new IllegalStateException("Invalid pane: left boundary exceeds right boundary");
        }

        return new LongPair(leftBoundary, rightBoundary);
    }

    public long getPaneStartRestart (long wa, long ws, long ts) {
        long start = System.nanoTime();
        try {
            if (wa <= 0 || ws <= 0 || wa > ws) {
                throw new IllegalArgumentException("invalid wa/ws: " + ws + "/" + ws);
            }
    
            long omega = computeOmega(ts, wa, ws);
            long paneSTRestart = computeLeftBoundary(ts, wa, ws, omega);
            // logger.debug("paneST (restart): " + paneSTRestart);
            return paneSTRestart;
        } finally {
            long duration = System.nanoTime() - start;
            totalNanos.addAndGet(duration);
            calls.incrementAndGet();
        }
    }

    public long getPaneStartStrict (long ts) {
        long start = System.nanoTime();
        try {
            long paneSTStrict = getPaneBoundariesStrict(ts).start;
            // logger.debug("paneST (strict): " + paneSTStrict);
            return paneSTStrict;
        } finally {
            long duration = System.nanoTime() - start;
            totalNanos.addAndGet(duration);
            calls.incrementAndGet();
        }
    }

    public double getAvgCallNanos() {
        long count = calls.get();
        return count == 0 ? 0.0 : ((double) totalNanos.get()) / count;
    }

    public long getCallCount() {
        return calls.get();
    }

    public void logAvgMillsPerCall() {
        logger.debug("(PaneCalculator) AvgNanos: " + getAvgCallNanos() + ", callCount: " + getCallCount() + ", in totalNanos: " + totalNanos.get());
    }

    // public static void main(String[] args) {
    //     // Define valid WA and WS combinations (must satisfy wa <= ws)
    //     long[] was = { 3, 7 };
    //     long[] wss = { 13, 23 };

    //     // Create PaneCalculator
    //     PaneCalculator calc = new PaneCalculator(was, wss);

    //     // Print all (WA, WS) combinations
    //     System.out.println("WA/WS combinations:");
    //     for (int i = 0; i < calc.getWaWsPairs().size(); i++) {
    //         System.out.println("Index " + i + ": " + calc.getWaWsPairs().get(i));
    //     }

    //     // Try several ts values (must satisfy ts > ws)
    //     long[] tss = { 83 };

    //     for (long ts : tss) {
    //         System.out.println("\nτ = " + ts);

    //         // Restart semantics
    //         for (int i = 0; i < calc.getWaWsPairs().size(); i++) {
    //             LongPair bounds = calc.getPaneBoundariesRestart(i, ts);
    //             System.out.println("Restart - Index " + i + ": " + bounds);
    //         }

    //         // Strict semantics
    //         LongPair strictBounds = calc.getPaneBoundariesStrict(ts);
    //         System.out.println("Strict: " + strictBounds);
    //     }
    // }
}
