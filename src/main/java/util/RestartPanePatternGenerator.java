package util;

import java.util.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class RestartPanePatternGenerator {
        public static final Logger logger = LogManager.getLogger();

    public static List<Long> generatePanePattern (
        long earliestWinLeftBoundary, 
        long currentWA, 
        long currentWS
        ) {
        long quotient = currentWS / currentWA;
        long remainder = currentWS % currentWA;
        List<Long> panePattern = new LinkedList<>();
        // determine which sliding window the 'earliestWinLeftBoundary' belongs to
        long slidingWinIndex = earliestWinLeftBoundary / currentWA;
        long patternSum = 0;

        // special case: if currentWS % currentWA == 0, only repeat currentWA for "quotient" times
        if (remainder == 0) {
            for (int i = 0; i < quotient; i++) {
                panePattern.add(currentWA);
            }
            logger.debug("panePattern for window [" + earliestWinLeftBoundary + "," + (earliestWinLeftBoundary + currentWS) + "): " + panePattern);
            return panePattern;
        }
        // determine how many WAs in the first part of the pattern
        int waCount = (slidingWinIndex < quotient) ? (int) (quotient - slidingWinIndex) : 0;
        // add WAs
        for (int i = 0; i < waCount; i++) {
            panePattern.add(currentWA);
            patternSum += currentWA;
        }
        // add repeat pattern: {remainder, wa-remainder, remainder, wa-remainder, ...}
        while (patternSum < currentWS) {
            panePattern.add(remainder);
            patternSum += remainder;
            if (patternSum >= currentWS) break;
            panePattern.add(currentWA - remainder);
            patternSum += (currentWA - remainder);
        }
        logger.debug("panePattern for window [" + earliestWinLeftBoundary + "," + (earliestWinLeftBoundary + currentWS) + "): " + panePattern);
        return panePattern;
    }

    public static long getPaneST(
        long ts, 
        long slidingWinStart,
        long currentWA,
        long currentWS,
        Map<Long, List<Long>> paneTimeStampsMap
        ) {
        if (!paneTimeStampsMap.containsKey(slidingWinStart)) {
            List<Long> panePattern = generatePanePattern(slidingWinStart, currentWA, currentWS);
            // logger.debug("panePattern for window [" + slidingWinStart + ", " + (slidingWinStart + currentWS) + "): " + panePattern);

            List<Long> paneTimeStamps = new ArrayList<>();
            long paneStart = slidingWinStart;
            for (long paneSize : panePattern) {
                paneTimeStamps.add(paneStart);
                paneStart += paneSize;
            }
            paneTimeStampsMap.put(slidingWinStart, paneTimeStamps);
            logger.debug("paneTimeStamps: " + paneTimeStamps);
        }

        List<Long> paneTimeStamps = paneTimeStampsMap.get(slidingWinStart);
        if (paneTimeStamps == null) {
            throw new IllegalStateException("paneTimeStamps are not initialized for slidingWinStart " + slidingWinStart);
        }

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
        long currentWA,
        long currentWS,
        Map<Long, List<Long>> paneTimeStampsMap
        ) {
        if (!paneTimeStampsMap.containsKey(slidingWinStart)) {
            getPaneST(
                ts, 
                slidingWinStart,
                currentWA,
                currentWS,
                paneTimeStampsMap);
            logger.debug("re-get the getPaneST after siwtchTriggered's cleaning");
        }
    }

    public static long getNextPaneST(
        long paneST, 
        long slidingWinStart,
        Map<Long, List<Long>> paneTimeStampsMap
        ) {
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
}
