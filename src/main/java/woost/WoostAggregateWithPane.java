package woost;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Map.Entry;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import linearroad.TupleCarStops;
import linearroad.WindowCountStops;
import query.LiebreContext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@SuppressWarnings("unchecked")
public class WoostAggregateWithPane<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private Map<String, Map<Long, WoostTimeWindow<IN, OUT>>> paneWindows;
    private long earliestWinLeftBoundary = -1;
    private long lastPaneStart = -1;

    private Metric windowsMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;
    private Metric maxEventTimeMetric;
    private TimeMetric executionTimeMetric;
    private TimeMetric executionRatioTimeMetric;

    public Logger logger = LogManager.getLogger();

    private int panesPerWindow;
    private Map<String, Map<Long, OUT>> paneResultMap;
    private TreeMap<Long, List<String>> tsKeys;
    
    public WoostAggregateWithPane(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor<IN>());
        this.aggregateWindow = aggregateWindow;
        this.paneWindows = new HashMap<>();
        //this.paneResultMap = new HashMap<>();
        this.panesPerWindow = (int) (windowSize / windowSlide);
        this.tsKeys = new TreeMap<>();
        
        // Metrics
        windowsMetric = LiebreContext.userMetrics().newTotalCountMetric("windows", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");
        executionTimeMetric = LiebreContext.userMetrics().newAverageTimeMetric("executiontime", "average");
        executionRatioTimeMetric = LiebreContext.userMetrics().newAverageTimeMetric("executionratio", "percent");
    }

    @Override
    public void enable() {
        super.enable();
        windowsMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        maxEventTimeMetric.enable();
        executionTimeMetric.enable();
        executionRatioTimeMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        windowsMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
        maxEventTimeMetric.disable();
        executionTimeMetric.disable();
        executionRatioTimeMetric.disable();
    }

    // statistics updates
    long memoryChange;
    long decompressions;
    long compressions;
    long tuplesChange;
    long paneWindowsChange;

    public List<OUT> processTupleIn1(IN t) {
        logger.debug("Entering processTupleIn1 () with tuple: " + t);
        long startTime = System.nanoTime(); // starting execution time tracking
        // Prepare statistics vars
        memoryChange = 0;
        decompressions = 0;
        tuplesChange = 0;
        paneWindowsChange = 0;
        // Create result
        List<OUT> result = new LinkedList<>();
        List<OUT> paneAggregatedResult = new LinkedList<>();
        // Map<String, List<OUT>> slidingWindowAggregatedResults = new HashMap<>();
        Map<String, Map<Long, List<OUT>>> paneReusltMap = new HashMap<>();
        // Map<String, Map<Long, OUT>> paneReusltMap = new HashMap<>();

        // check timestamps are not decreasing
        checkIncreasingTimestamps(t);
        
        latestTimestamp = t.getTimestamp();
        logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp);
        long paneStartTime = getPaneST(latestTimestamp);
        logger.debug("paneStartTime: " + paneStartTime);

        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        long slidingWinEnd = slidingWinStart + WS;
        logger.debug("slidingWinStart: " + slidingWinStart + ", slidingWinEnd: " + slidingWinEnd);
        
        // check if the last pane needs to be aggregated
        if (lastPaneStart != -1 && lastPaneStart < paneStartTime) {
            // aggregate and store the previous pane's result
            for (Iterator<Map.Entry<String, Map<Long, WoostTimeWindow<IN, OUT>>>> it = paneWindows.entrySet().iterator(); it.hasNext(); ) {
                Entry<String, Map<Long, WoostTimeWindow<IN, OUT>>> entry = it.next();
                String key = entry.getKey();
                logger.debug("processing key: " + key);
                paneAggregatedResult.clear();
                Map<Long, WoostTimeWindow<IN, OUT>> keyPanes = entry.getValue();
                logger.debug("keyPanes: " + keyPanes);

                for(Iterator<Map.Entry<Long, WoostTimeWindow<IN, OUT>>> paneIt = keyPanes.entrySet().iterator(); paneIt.hasNext(); ){
                    Entry<Long, WoostTimeWindow<IN, OUT>> paneEntry = paneIt.next();
                    long pastPaneStart = paneEntry.getKey();
                    WoostTimeWindow<IN,OUT> pastPane = paneEntry.getValue();
    
                    OUT PaneResultPerKey = pastPane.getAggregatedResult();
                    if (PaneResultPerKey != null) {
                        paneAggregatedResult.add(PaneResultPerKey);
                        logger.debug("paneAggregatedResult: " + paneAggregatedResult);
                    }
                    // if the current pane is empty, then remove
                    if (pastPane.isEmpty()) {
                        paneIt.remove();
                        paneWindowsChange--;
                        logger.debug("removed empty pane for key: " + key + " at paneST: " + pastPaneStart);
                    }
                }
                // if all the panes under one key are removed, then remove this key
                if (keyPanes.isEmpty()) {
                    it.remove();
                    logger.debug("totally removeed the key: " + key);
                }
                // store the entire pane's aggregated results in 'paneResultMap'
                if (!paneAggregatedResult.isEmpty()) {
                    // paneReusltMap.putIfAbsent(key, new HashMap<>());
                    paneReusltMap.putIfAbsent(key, new HashMap<>());
                    paneReusltMap.get(key).putIfAbsent(lastPaneStart, new LinkedList<>());
                    paneReusltMap.get(key).get(lastPaneStart).addAll(paneAggregatedResult);
                    // logger.debug("paneResultMap: " + paneReusltMap);
                    // for (OUT aggregatedResult : paneAggregatedResult) {
                    //     paneReusltMap.get(key).put(lastPaneStart, aggregatedResult);
                    // }
                    logger.debug("Aggregated result for the pane [" + lastPaneStart + ", " + paneStartTime + "): " + paneReusltMap);
                }
            }
            lastPaneStart = getNextPaneST(lastPaneStart);
            logger.debug("updated lastPaneStart: " + lastPaneStart);
        }

        // check if a new sliding window has started
        while (earliestWinLeftBoundary != -1 && earliestWinLeftBoundary < slidingWinStart) {
            // 6. fetch all stored pane results for the slidingw window
            List<OUT> paneResultsForWindow = new LinkedList<>();
            for (String key: paneReusltMap.keySet()) { // get the keys in paneResultMap
                logger.debug("key in the paneResultMap: " + key);

                long paneST = earliestWinLeftBoundary;
                while (paneST < earliestWinLeftBoundary + WS) {
                    if (paneReusltMap.containsKey(key) && paneReusltMap.get(key).containsKey(paneST)) {
                        // paneResultsForWindow.add(paneReusltMap.get(key).get(paneTS));
                        paneResultsForWindow.addAll(paneReusltMap.get(key).get(paneST));
                        logger.debug("paneResultsForWindow [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + "): " + paneResultsForWindow);
                    }
                    paneST = getNextPaneST(paneST);
                    logger.debug("new paneST: " + paneST);
                }

                // combine pane results for sliding window
                if (!paneResultsForWindow.isEmpty()) {
                    WoostTimeWindow<IN, OUT> aggregatedWindow = aggregateWindow.woostFactory();
                    aggregatedWindow.setKey(key);
                    aggregatedWindow.setInstanceNumber(instance);
                    aggregatedWindow.setParallelismDegree(parallelismDegree);
                    aggregatedWindow.slideTo(earliestWinLeftBoundary + WS);

                    List<OUT> slidingWindowResult = (List<OUT>) ((WindowCountStops)aggregatedWindow)
                                                            .combineResults((List<TupleCarStops>)paneResultsForWindow);
                    logger.debug("slidingWindowResult [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + ") (after combined): " + slidingWindowResult);
                    // update ts to the starting time of the sliding window
                    List<OUT> finalSlidingWindowResult = new LinkedList<>();
                    for (OUT resultItem: slidingWindowResult) {
                        if (resultItem instanceof TupleCarStops) {
                            finalSlidingWindowResult.add((OUT)((TupleCarStops) resultItem).withUpdatedTimestamp(earliestWinLeftBoundary));
                        } else {
                            finalSlidingWindowResult.add(resultItem);
                        }
                    }
                    logger.debug("finalSlidingWindowResult [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + "): "+ finalSlidingWindowResult);

                    if (!finalSlidingWindowResult.isEmpty()) {
                        result = finalSlidingWindowResult;
                    }
                }
            }
            earliestWinLeftBoundary += WA;
        }
        // // cleaning empty sliding window
        // paneReusltMap.entrySet().removeIf(entry -> entry.getValue().isEmpty());
        // logger.debug("Cleaned paneResultMap: " + paneReusltMap);

        String k = keyExtractor.getKey(t);
        logger.debug("extracted key: " + k);
        // initialize key if not present
        // ensure there is an entry for the given key 'k' in the 'paneWindows' map
        paneWindows.putIfAbsent(k, new HashMap<>());
        // get or create panes for this "key"
        Map<Long, WoostTimeWindow<IN, OUT>> panes = paneWindows.get(k);
        // logger.debug("panes: " + panes);

         // create or get the current pane
        if (!panes.containsKey(paneStartTime)) {
            WoostTimeWindow<IN, OUT> newPane = aggregateWindow.woostFactory();
            newPane.setKey(k);
            newPane.setInstanceNumber(instance);
            newPane.setParallelismDegree(parallelismDegree);
            newPane.slideTo(paneStartTime);
            panes.put(paneStartTime, newPane);
            paneWindowsChange++;
        }

        //  add tuple to the current pane
        memoryChange -= panes.get(paneStartTime).getSizeInBytes();
        // add tuples to the corresponding pane
        WoostTimeWindow<IN, OUT> pane = panes.get(paneStartTime);
        pane.add(t);
        logger.debug("pane: " + pane);
        memoryChange += panes.get(paneStartTime).getSizeInBytes();
        tuplesChange++;

        lastPaneStart = paneStartTime;
        logger.debug("lastPaneStart: " + lastPaneStart);
        earliestWinLeftBoundary = slidingWinStart;
        logger.debug("earliestWinLeftBoundary: " + earliestWinLeftBoundary);

        List<Long> panePattern = generatePanePattern(earliestWinLeftBoundary);
        logger.debug("panePattern for window [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + "): " + panePattern);

        long endTime = System.nanoTime();
        long elapsedTimePane = (endTime - startTime) / 1000000; // covert nanoseconds to ms

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        windowsMetric.record(paneWindowsChange);
        executionTimeMetric.record(elapsedTimePane); // record pane-based execution time
        long avgWinExecutionTime = WoostAggregate.getAvgExecutionTime(); // get the latest avg execution time
        if (avgWinExecutionTime > 0) {
            executionRatioTimeMetric.record((elapsedTimePane * 100) / avgWinExecutionTime); 
        }

        logger.debug("Returned result: " + result);
        return result;
    }

    private List<Long> generatePanePattern (long earliestWinLeftBoundary) {
        long quotient = WS / WA;
        long remainder = WS % WA;
        List<Long> panePattern = new LinkedList<>();
        // determine which sliding window the 'earliestWinLeftBoundary' belongs to
        long slidingWinIndex = earliestWinLeftBoundary / WA;

        if (slidingWinIndex < quotient) {
            int waCount = (int) (quotient - slidingWinIndex);
            long patternSum = 0;

            for (int i = 0; i < waCount; i++) {
                panePattern.add(WA);
                patternSum += WA;
            }
            while (patternSum < WS) {
                panePattern.add(remainder);
                patternSum += remainder;
                if (patternSum >= WS) break;
                panePattern.add(WA - remainder);
                patternSum += (WA - remainder);
            }
        } else {
            // fixed pattern: {remainder, wa-remainder, remainder, wa-remainder, ...}
            long patternSum = 0;
            while (patternSum < WS) {
                panePattern.add(remainder);
                patternSum += remainder;
                if (patternSum >= WS) break;
                panePattern.add(WA - remainder);
                patternSum += (WA - remainder);
            }
        }
        return panePattern;
    }

    private long getPaneST(long ts) {
        long slidingWinStart = getEarliestWinStartTS(ts);
        List<Long> panePattern = generatePanePattern(slidingWinStart);

        long paneStart = slidingWinStart;
        for (long paneSize : panePattern) {
            if (ts >= paneStart && ts < paneStart + paneSize) {
                return paneStart;
            }
            paneStart += paneSize;
        }
        return paneStart;
    }

    private long getNextPaneST(long paneST) {
        List<Long> panePattern = generatePanePattern(earliestWinLeftBoundary);

        long nextPaneST = paneST;
        long offset = paneST - earliestWinLeftBoundary;
        long patternIndex = 0;
        long accumulatedSize = 0;

        // find where to start the panePattern
        for (int i = 0; i < panePattern.size(); i++) {
            accumulatedSize += panePattern.get(i);
            if (accumulatedSize > offset) {
                patternIndex = i;
                break;
            }
        }

        // find the nextPaneST from the patternIndex
        for (int i = (int) patternIndex; i < panePattern.size(); i++) {
            nextPaneST += panePattern.get(i);
            if (nextPaneST > paneST) break; // found the nextpaneST
        }

        // for (long paneInterval : panePattern) {
        //     if (nextPaneST >= earliestWinLeftBoundary + WS) {
        //         break; // beyond sliding window's range
        //     }
        //     nextPaneST += paneInterval;
        //     if (nextPaneST > earliestWinLeftBoundary) {
        //         return nextPaneST; // found the next paneST
        //     }
        // }
        return nextPaneST;
    }

}
