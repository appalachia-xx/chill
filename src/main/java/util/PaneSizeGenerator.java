package util;

import java.util.ArrayList;
import java.util.Set;
import java.util.HashSet;
import java.util.List;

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
    private final Set<String> loggedWins = new HashSet<>();

    public PaneSizeGenerator(List<Long> waList, List<Long> wsList) {
        this.waList = waList;
        this.wsList = wsList;
        logger.debug("waList:" + waList + ", wsList: " + wsList);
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
        List<Long> nextPaneSTCands = new ArrayList<>();

        for (long wa: waList) {
            long nextWinStart = nextWinStart(wa, ts);
            nextPaneSTCands.add(nextWinStart);
            // logger.debug("nextPaneSTCands: " + nextPaneSTCands + " for wa: " + wa);
        }

        for (long wa: waList) {
            for (long ws: wsList) {
                long nextWinEnd = getEarliestWinStartTS(wa, ws, ts) + ws;
                nextPaneSTCands.add(nextWinEnd);
            }
        }

        long nextPaneST = nextPaneSTCands.stream().min(Long::compare).orElse(Long.MAX_VALUE);
        // logger.debug("finalNextPaneSTCands: " + nextPaneSTCands + ", nextPaneST: " + nextPaneST + " (minNextPaneSTCands)");
        return nextPaneST;
    }

    public List<long[]> panesForWin(long wa, long ws, long ts) {
        long earliestWinStart = getEarliestWinStartTS(wa, ws, ts);
        long winEnd = earliestWinStart + ws;
        // logger.debug("(ts=" + ts + ") (wa=" + wa + ", ws=" + ws + ") in window: [" + earliestWinStart + "," + winEnd + ")");

        List<long[]> panes = new ArrayList<>();
        long paneST = earliestWinStart;

        while (paneST < winEnd) {
            long nextPaneST = getNextPaneST(paneST);
            panes.add(new long[]{paneST, nextPaneST});
            paneST = nextPaneST;
        }

        return panes;
    }

    public Long getPaneSTsForWin(long wa, long ws, long ts) {
        List<long[]> panes = panesForWin(wa, ws, ts);
        long winStart = panes.get(0)[0]; // start time of the first pane
        long winEnd = panes.get(panes.size()-1)[1]; // end time of the last pane

        String loggedWinKey = wa + "-" + ws + "-" + winStart;
        if (!loggedWins.contains(loggedWinKey)) {
            List<Long> paneSTs = new ArrayList<>();
            for (long[] pane: panes) {
                paneSTs.add(pane[0]);
            }
            // logger.debug("paneSTs for window [" + winStart + "," + winEnd + "): " + paneSTs);
            loggedWins.add(loggedWinKey);
        }

        Long targetPaneST = null;
        for (long[] pane: panes) {
            long paneST = pane[0];
            long paneEnd = pane[1];
            if (ts >= paneST && ts < paneEnd) {
                targetPaneST = paneST;
            }
        }
        // logger.debug("paneStartTime: " + targetPaneST);
        
        return targetPaneST;
    }
}

