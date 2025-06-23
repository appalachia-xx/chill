package util;

import java.util.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class StrictPanePatternGenerator {
    public static final Logger logger = LogManager.getLogger();

    private static List<Integer> firstSegment;
    private static List<Integer> repeatSegment;
    private static int alignPoint;
    private static int repeatEnd;

    private static final Map<String, List<Long>> paneCache = new HashMap<>(); // to save the window that already generated the pane pattern

    public static void init(List<int[]> wawsList) {
        WindowParams params = getRepeatParams(wawsList);
        alignPoint = params.alignPoint;
        repeatEnd = params.repeatEnd;

        Set<Integer> boundarySet = new TreeSet<>();
        for (int[] pair: wawsList) {
            collectBoundaries(boundarySet, pair[0], pair[1], repeatEnd);
        }

        List<Integer> sorted = new ArrayList<>(boundarySet);
        Collections.sort(sorted);
        logger.debug("sorted window boudaries: " + sorted);

        firstSegment = new ArrayList<>();
        repeatSegment = new ArrayList<>();

        for (int i = 1; i < sorted.size(); i++) {
            int curr = sorted.get(i);
            if (curr > repeatEnd) break;

            int diff = curr - sorted.get(i - 1);
            if (curr <= alignPoint) {
                firstSegment.add(diff);
            } else {
                repeatSegment.add(diff);
            }
        }

        logger.debug("firstSegment panePattern: " + firstSegment);
        logger.debug("repeatSegment panePattern: " + repeatSegment);
    }

    public static class WindowParams {
        int alignPoint;
        int repeatEnd;
        public WindowParams(int alignPoint, int repeatEnd) {
            this.alignPoint = alignPoint;
            this.repeatEnd = repeatEnd;
        }
    }

    public static List<Long> getPanePattern(long winStart, long winEnd) {
        String key = winStart + "-" + winEnd;
        if (paneCache.containsKey(key)) {
            return paneCache.get(key);
        }

        List<Long> paneStartTS = new ArrayList<>();
        List<Long> panePattern = new ArrayList<>();
        long paneST = 0;

        if (firstSegment == null || repeatSegment == null) {
            throw new IllegalStateException("StrictPanePatternGenerator.init() must be called before getPaneST()");
        }

        for (int size : firstSegment) {
            if (paneST >= winEnd) break;
            if (paneST >= winStart) paneStartTS.add(paneST);
            paneST += size;
        }

        // window ends before or at alignPoint -> done
        if (winEnd <= alignPoint) {
            for (int i = 0; i < paneStartTS.size(); i++) {
                long start = paneStartTS.get(i);
                long end = (i + 1 < paneStartTS.size() ? paneStartTS.get(i + 1) : winEnd);
                panePattern.add(end - start);
            }
            logger.debug("panePattern for window [" + winStart + "," + winEnd + "): " + panePattern);
            paneCache.put(key, paneStartTS);
            return paneStartTS;
        }

        if (paneST < alignPoint) paneST = alignPoint;

        while (paneST < winEnd) {
            for (int size : repeatSegment) {
                if (paneST >= winEnd) break;
                if (paneST >= winStart) paneStartTS.add(paneST);
                paneST += size;
            }
        }
        for (int i = 0; i < paneStartTS.size(); i++) {
            long start = paneStartTS.get(i);
            long end = (i + 1 < paneStartTS.size() ? paneStartTS.get(i + 1) : winEnd);
            panePattern.add(end - start);
        }
        logger.debug("panePattern for window [" + winStart + "," + winEnd + "): " + panePattern);
        paneCache.put(key, paneStartTS);
        return paneStartTS;
    }

    public static long getPaneST(
        long ts,
        long slidingWinStart,
        long currentWS,
        Map<Long, List<Long>> paneTimeStampsMap,
        Set<Long> loggedSlidingWinStarts) {

        long slidingWinEnd = slidingWinStart + currentWS;
        List<Long> paneTimeStamps = getPanePattern(slidingWinStart, slidingWinEnd);
        if (!loggedSlidingWinStarts.contains(slidingWinStart)) {
            logger.debug("paneSTs for window [" + slidingWinStart + "," + slidingWinEnd + "): " + paneTimeStamps);
            loggedSlidingWinStarts.add(slidingWinStart);
        }
        paneTimeStampsMap.put(slidingWinStart, paneTimeStamps);

        // find closest paneST using binarySearch
        int index = Collections.binarySearch(paneTimeStamps, ts);
        if (index >= 0) {
            return paneTimeStamps.get(index);
        } else {
            index = -(index + 1);
            return (index > 0) ? paneTimeStamps.get(index - 1) : paneTimeStamps.get(0);
        }
    }

    public static void ensurePaneTSInitialized (
        long ts, 
        long slidingWinStart,
        long currentWS,
        Map<Long, List<Long>> paneTimeStampsMap,
        Set<Long> loggedSlidingWinStarts) {
        if (!paneTimeStampsMap.containsKey(slidingWinStart)) {
            getPaneST(
                ts, 
                slidingWinStart,
                currentWS,
                paneTimeStampsMap,
                loggedSlidingWinStarts);
            logger.debug("re-get the getPaneST after siwtchTriggered's cleaning");
        }
    }

    public static long getNextPaneST(
        long paneST, 
        long slidingWinStart,
        Map<Long, List<Long>> paneTimeStampsMap) {
        List<Long> paneTimeStamps = paneTimeStampsMap.get(slidingWinStart);
        if (paneTimeStamps == null || paneTimeStamps.isEmpty()) {
            throw new IllegalStateException("paneTimeStamps is not initialized, call getPaneST first");
        }
        // find the next index of the current paneST
        int index = Collections.binarySearch(paneTimeStamps, paneST);
        if (index >= 0 && index + 1 < paneTimeStamps.size()) {
            return paneTimeStamps.get(index + 1);
        } else if (index < 0) {
            index = -(index + 1);
            return (index < paneTimeStamps.size()) ? paneTimeStamps.get(index) : paneST;
        }
        return paneST;
    }

    private static WindowParams getRepeatParams (List<int[]> wawsList) {
        int lcmWA = wawsList.get(0)[0];
        for (int i = 1; i < wawsList.size(); i++) {
            lcmWA = lcm(lcmWA, wawsList.get(i)[0]);
        }

        int alignPoint = lcmWA;
        int repeatEnd = alignPoint + lcmWA;
        return new WindowParams(alignPoint, repeatEnd);
    }

    private static void collectBoundaries (Set<Integer> boundarySet, int wa, int ws, int repeatEnd) {
        for (int start = 0; start + ws <= (repeatEnd + wa * ws/wa); start += wa) {
            boundarySet.add(start);
            boundarySet.add(start + ws);
        }
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }

    private static int lcm(int a, int b) {
        return a * b / gcd(a, b);
    }
}