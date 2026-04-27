package util;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

// /* the pane only can start either at winStart or winEnd of any (wa,ws) pairs
//  * given the ts
//  * 1. [earliestWinStart] get the earliestWinStart for every (wa,ws) as the first paneST for every (wa,ws) pair at ts
//  * 2. [finalNextPaneSTCands] find the closest next winStart and winEnd of all (wa,ws) pairs after paneST every (wa,ws) pair
//  * 3. [nextPaneST] get the min(finalNextPaneSTCands) as the nextPaneST in each (wa,ws)
//  * 4. iterate until reaches the winEnd of each (wa,ws)
//  */

public class PaneSizeGenerator {
    public Logger logger = LogManager.getLogger();

    private final List<Long> waList;
    private final List<Long> wsList;
    //to measure how long this algorithm takes in average for each call
    private final AtomicLong totalNanos = new AtomicLong(0);
    private final AtomicLong calls = new AtomicLong(0);

    public PaneSizeGenerator(List<Long> waList, List<Long> wsList) {
        this.waList = waList;
        this.wsList = wsList;
        // logger.debug("waList:" + waList + ", wsList: " + wsList);
    }

    public long getEarliestWinStartTS(long wa, long ws, long ts) {
        long ws_wa_ceil = (long) Math.ceil((double) ws / wa);
        long ws_wa_ceil_minus_1 = ws_wa_ceil - 1L;
        long contributing = (ts % wa >= ws % wa && ws % wa != 0L) ? ws_wa_ceil_minus_1 : ws_wa_ceil;
        long earliestWinLeftBoundary = Math.max((ts / wa - contributing + 1) * wa, 0);
        return earliestWinLeftBoundary;
    }

    public long nextWinStart(long wa, long ts) {
        return ts + (wa - (ts % wa));
    }

    public long getNextPaneST(long ts) {
        long minStart = Long.MAX_VALUE;
        for (long wa: waList) {
            long nextWinStart = nextWinStart(wa, ts);
            if (nextWinStart < minStart) {
                minStart = nextWinStart;
            }
            // logger.debug("min nextPaneSTCands: " + minStart + " for wa: " + wa);
        }

        long minEnd = Long.MAX_VALUE;
        for (long wa: waList) {
            for (long ws: wsList) {
                long nextWinEnd = getEarliestWinStartTS(wa, ws, ts) + ws;
                if (nextWinEnd < minEnd) {
                    minEnd = nextWinEnd;
                }
            }
        }

        long nextPaneST = Math.min(minStart, minEnd);
        // logger.debug("min nextWinStart: " + minStart + ", min nextWinEnd: " + minEnd + ", nextPaneST: " + nextPaneST);
        return nextPaneST;
    }

    // public List<long[]> panesForWin(long wa, long ws, long earliestWinStart) {
    //     // long earliestWinStart = getEarliestWinStartTS(wa, ws, ts);
    //     String cacheKey = wa + "-" + ws + "-" + earliestWinStart;
    //     // check if already cached
    //     if (winPaneCache.containsKey(cacheKey)) {
    //         return winPaneCache.get(cacheKey);
    //     }

    //     long winEnd = earliestWinStart + ws;
    //     // logger.debug("(ts=" + ts + ") (wa=" + wa + ", ws=" + ws + ") in window: [" + earliestWinStart + "," + winEnd + ")");
    //     List<long[]> panes = new ArrayList<>();
    //     long paneST = earliestWinStart;

    //     while (paneST < winEnd) {
    //         long nextPaneST = getNextPaneST(paneST);
    //         panes.add(new long[]{paneST, nextPaneST});
    //         paneST = nextPaneST;
    //     }

    //     winPaneCache.put(cacheKey, panes); // store in chche
    //     return panes;
    // }

    public Long getPaneSTsForWin(long wa, long ws, long slidingWinStart, long ts) {
    //     List<long[]> panes = panesForWin(wa, ws, slidingWinStart);

    //     Long targetPaneST = null;
    //     for (long[] pane: panes) {
    //         long paneST = pane[0];
    //         long paneEnd = pane[1];
    //         if (ts >= paneST && ts < paneEnd) {
    //             targetPaneST = paneST;
    //             // logger.debug("paneStartTime: " + targetPaneST);
    //             return targetPaneST;
    //         }
    //     }
    //     return null;
    // }
        long start = System.nanoTime();
        try {
            // logger.debug("slidingwinStart: "+ slidingWinStart);
            long winEnd = slidingWinStart + ws;
            if (ts < slidingWinStart || ts >= winEnd) {
                throw new IllegalArgumentException("ts " + ts + " is outside window [" + slidingWinStart + "," + winEnd + ")");
            }

            long paneST = slidingWinStart;
            while(true) {
                long nextPaneST = getNextPaneST(paneST);
                if (ts < nextPaneST) {
                    // logger.debug("paneStartTime: " + paneST);
                    return paneST;
                }
                paneST = nextPaneST;
            }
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
        logger.debug("(PaneSizeGenerator) AvgNanos: " + getAvgCallNanos() + ", callCount: " + getCallCount() + ", in totalNanos: " + totalNanos.get());
    }
}

