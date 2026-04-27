package util;

import java.util.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class StrictPanePatternGenerator {
    public static final Logger logger = LogManager.getLogger();

    private static List<Integer> firstSegment;
    private static List<Integer> repeatSegment;
    private static Set<Integer> boundarySet;
    // private static int alignPoint;
    private static int lcmWA;
    private static int alignMultiplier;
    private static int repeatEnd;

    private static final Map<String, List<Long>> paneCache = new HashMap<>(); // to save the window that already generated the pane pattern

    public static void init(List<int[]> wawsList) {
        boolean allAligned = true;
        boolean halfAligned = false;
        boolean allWAEqual = true;

        firstSegment = new ArrayList<>();
        repeatSegment = new ArrayList<>();
        boundarySet = new TreeSet<>();

        int baseWA = wawsList.get(0)[0];

        for (int[] pair: wawsList) {
            int wa = pair[0];
            int ws = pair[1];
            if (wa != baseWA) {
                allWAEqual = false;
                allAligned = false; // different wa --> definitely not AllAligned
            }
            if (ws % wa != 0) {
                allAligned = false;
            }
        }

        if (!allAligned && allWAEqual) {
            halfAligned = true; // not all ws % wa != 0 but wall wa is the same
        }

        WindowParams params = getRepeatParams(wawsList);
        lcmWA = params.lcmWA;
        // alignPoint = params.alignPoint;
        repeatEnd = params.repeatEnd;
        alignMultiplier = params.alignMultiplier;

        if (allAligned) {
            // aligned case: all the (wa,ws) has the same wa and every ws exactly divied by every wa
            logger.debug("(allAligned) all (wa,ws) divisible, pane size: " + baseWA + " (for all (wa,ws) is the same)");
            // alignPoint = baseWA;
            // repeatEnd = baseWA;
            // firstSegment = new ArrayList<>();
            // repeatSegment = new ArrayList<>();
            repeatSegment.add(baseWA);
            logger.debug("aligned mode: all (wa,ws) divisible --> pane size: " + baseWA + " (for all (wa,ws) is the same)");
            return;
        }

        // get the boundaries
        int smallestWS = wawsList.stream().mapToInt(p -> p[1]).min().orElse(Integer.MAX_VALUE);
        int maxWS = wawsList.stream().mapToInt(pair -> pair[1]).max().orElse(0);
        logger.debug("smallestWS: " + smallestWS + ", maxWS: " + maxWS);

        if (halfAligned) {
            for (int[] pair: wawsList) {
                int wa = pair[0];
                int ws = pair[1];
                Set<Integer> localSet = new TreeSet<>();
                collectHalfAlignedBoundaries(localSet, wa, ws, maxWS);
                logger.debug("(" + wa + "," + ws + ") boundaries: " + localSet);
                boundarySet.addAll(localSet);
            }
        } else {
            for (int[] pair: wawsList) {
                int wa = pair[0];
                int ws = pair[1];
                Set<Integer> localSet = new TreeSet<>();
                collectBoundaries(localSet, wa, ws, repeatEnd);
                logger.debug("(" + wa + "," + ws + ") boundaries: " + localSet);
                boundarySet.addAll(localSet);
            }
        }

        // get the pane pattern
        if (halfAligned) {
            List<Integer> sorted = new ArrayList<>();
            for (int b: boundarySet) {
                if (b <= maxWS) {
                    sorted.add(b);
                }
            }
            Collections.sort(sorted);
            logger.debug("(halfAligned) sorted window boundaries: " + sorted + " (smaller than maxWS: " + maxWS + ")");

            for (int i = 1; i < sorted.size(); i++) {
                int curr = sorted.get(i);
                int prev = sorted.get(i-1);
                int diff = curr - prev;
                if (prev == smallestWS) {
                    // stop collecting firstSegment here
                    firstSegment.add(diff);
                    for (int j = i+1; j < sorted.size(); j++) {
                        int d = sorted.get(j) - sorted.get(j-1);
                        repeatSegment.add(d);
                    }
                    break;
                } else {
                    firstSegment.add(diff);
                }
            }
            logger.debug("(halfAligned) firstSegment: " + firstSegment);
            logger.debug("(halfAligned) repeatSegment: " + repeatSegment);
        } else {
            List<Integer> sorted = new ArrayList<>(boundarySet);
            Collections.sort(sorted);
            logger.debug("(noAligned) sorted window boundaris: " + sorted);

            for (int i = 1; i < sorted.size(); i++) {
                int curr = sorted.get(i);
                int diff = curr - sorted.get(i - 1);
                if (curr <= lcmWA * (alignMultiplier - 1)) {
                    firstSegment.add(diff);
                } else if (curr <= repeatEnd) {
                    repeatSegment.add(diff);
                } else {
                    break;
                }
            }
    
            logger.debug("(noAligned) firstSegment panePattern: " + firstSegment);
            logger.debug("(noAligned) repeatSegment panePattern: " + repeatSegment);  
        }
    }

    public static class WindowParams {
        int lcmWA;
        // int alignPoint;
        int repeatEnd;
        int alignMultiplier;
        public WindowParams(int lcmWA, int repeatEnd, int alignMultiplier) {
            this.lcmWA = lcmWA;
            // this.alignPoint = alignPoint;
            this.repeatEnd = repeatEnd;
            this.alignMultiplier = alignMultiplier;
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

        if (firstSegment == null || repeatSegment == null || repeatSegment.isEmpty()) {
            throw new IllegalStateException("StrictPanePatternGenerator.init() must be called before getPaneST()");
        }

        for (int size : firstSegment) {
            if (paneST >= winEnd) break;
            if (paneST >= winStart) paneStartTS.add(paneST);
            paneST += size;
        }

        // window ends before or at alignPoint -> done
        if (winEnd <= lcmWA) {
            for (int i = 0; i < paneStartTS.size(); i++) {
                long start = paneStartTS.get(i);
                long end = (i + 1 < paneStartTS.size() ? paneStartTS.get(i + 1) : winEnd);
                panePattern.add(end - start);
            }
            logger.debug("panePattern for window [" + winStart + "," + winEnd + "): " + panePattern);
            paneCache.put(key, paneStartTS);
            return paneStartTS;
        }

        if (paneST < lcmWA) paneST = lcmWA;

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
        int alignMultiplier = 2;
        int repeatEnd = alignPoint * alignMultiplier;

        int maxWS = wawsList.stream().mapToInt(pair -> pair[1]).max().orElse(0);
        while(repeatEnd < maxWS) {
            alignMultiplier++;
            repeatEnd = lcmWA * alignMultiplier;
        }
        logger.debug("lcmWA: " + lcmWA + ", repeatEnd: " + repeatEnd + ", alignMultiplier: " + alignMultiplier);
        return new WindowParams(lcmWA, repeatEnd, alignMultiplier);
    }

    private static void collectBoundaries (Set<Integer> boundarySet, int wa, int ws, int repeatEnd) {
        for (int start = 0; start + ws <= (repeatEnd + wa * ws/wa); start += wa) {
            boundarySet.add(start);
            boundarySet.add(start + ws);
        }
    }

    private static void collectHalfAlignedBoundaries (Set<Integer> boundarySet, int wa, int ws, int maxWS) {
        for (int start = 0; start <= maxWS; start += wa) {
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