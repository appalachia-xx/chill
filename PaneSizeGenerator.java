import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class PaneSizeGenerator {
    private final List<Integer> waList;
    private final List<Integer> wsList;

    public PaneSizeGenerator(List<Integer> waList, List<Integer> wsList) {
        this.waList = waList;
        this.wsList = wsList;
    }

    public long nextEnd(int wa, int ws, long ts) {
        long winIndex = 1 + (ts - ws) / wa;

        if (winIndex < 0) {
            winIndex = 0;
        }

        System.out.println("earliestWinStart: " + (winIndex * wa) + " for wa: " + wa);
        return winIndex * wa + ws;
    }

    public long getEarliestWinStartTS(long wa, long ws, long ts) {
        long ws_wa_ceil = (long) Math.ceil((double) ws / wa);
        long ws_wa_ceil_minus_1 = ws_wa_ceil - 1L;
        long contributing = (ts % wa >= ws % wa && ws % wa != 0L) ? ws_wa_ceil_minus_1 : ws_wa_ceil;
        long earliestWinLeftBoundary = Math.max((ts / wa - contributing + 1) * wa, 0);
        System.out.println("(" + wa + "," + ws + ") earliestWinLeftBoundary = " + earliestWinLeftBoundary + " for ts = " + ts);
        return earliestWinLeftBoundary;
    }

    public long nextWinSTEveryCombo(int wa, long ts) {
        return ts + (wa - (ts % wa));
    }

    public long getNextPaneST(long ts) {
        List<Long> nextPaneSTCands = new ArrayList<>();

        for (int wa: waList) {
            // get the next winStart for every (wa,ws) pair at ts
            long nextWinSTEveryCombo = nextWinSTEveryCombo(wa, ts);
            nextPaneSTCands.add(nextWinSTEveryCombo);
            System.out.println("nextPaneSTCands: " + nextPaneSTCands + " for WA: " + wa);
        }

        for (int wa: waList) {
            for (int ws: wsList) {
                // get the next windEnd for each (wa,ws) pair at ts
                long nextWinEndEveryCombo = getEarliestWinStartTS(wa, ws, ts) + ws;
                nextPaneSTCands.add(nextWinEndEveryCombo);
            }
        }

        long nextPaneST = nextPaneSTCands.stream().min(Long::compare).orElse(Long.MAX_VALUE);
        System.out.println("finalNextPaneSTCands: " + nextPaneSTCands + ", nextPaneST: " + nextPaneST + " (minNextPaneSTCands)");
        return nextPaneST;
    }

    private List<long[]> nextWinsAllCombo(long ts) {
        /*
         * return next window (start, size) for all (wa,ws) pairs such that window contains time ts
         */
        List<long[]> result = new ArrayList<>();
        for (int wa: waList) {
            for (int ws: wsList) {
                long winStart = getEarliestWinStartTS(wa, ws, ts);
                result.add(new long[]{winStart, ws});
            }
        }

        for (long[] w: result) {
            System.out.println("winStart: " + w[0] + ", ws: " + w[1]);
        }
        
        return result;
    }

    public List<long[]> panesForWin(long ts) {
        /*
         * given time ts, find the earliest window containing it
         * and return a list of all its pane (start, end) boundaries
         */
        List<long[]> windows = nextWinsAllCombo(ts);
        long[] earlistWinStartWS = windows.stream().min((a,b) -> Long.compare(a[0], b[0])).orElse(new long[]{0,0});

        long earliestWinStart = earlistWinStartWS[0];
        long earliestWS = earlistWinStartWS[1];
        System.out.println("(ts = " + ts + ") earliestWinStart: " + earliestWinStart + ", ws: " + earliestWS);

        List<long[]> panes = new ArrayList<>();
        long paneST = earliestWinStart;

        while (paneST < earliestWinStart + earliestWS) {
            long nextPaneST = getNextPaneST(paneST);
            panes.add(new long[]{paneST, nextPaneST});
            paneST = nextPaneST;
        }

        return panes;
    }

    public static void main(String[] args) {
        List<Integer> waList = Arrays.asList(3,7);
        List<Integer> wsList = Arrays.asList(15);

        PaneSizeGenerator psg = new PaneSizeGenerator(waList, wsList);
        List<long[]> panes = psg.panesForWin(21);
        for (long[] pane: panes) {
            System.out.println("panes: (" + pane[0] + "," + pane[1] + "]");
        }
    }
}
