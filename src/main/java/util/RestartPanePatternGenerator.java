package util;

import java.util.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class RestartPanePatternGenerator {
        public static final Logger logger = LogManager.getLogger();

        public static List<Long> generatePanePattern (long earliestWinLeftBoundary, long currentWA, long currentWS) {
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
            logger.debug("panePattern for window [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + currentWS) + "): " + panePattern);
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
        logger.debug("panePattern for window [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + currentWS) + "): " + panePattern);
        return panePattern;
    }
}
