package woost;

import java.util.ArrayList;
import java.util.Collections;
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
    private Map<String, Map<Long, List<OUT>>> globalPaneResults = new HashMap<>();
    // private Map<String, TreeMap<Long, List<OUT>>> globalPaneResults = new HashMap<>();
    private List<Long> panePattern = null; 
    private Map<Long, List<Long>> paneTimeStampsMap = new HashMap<>();

    private long earliestWinLeftBoundary = -1;
    private long lastPaneStart = -1;

    private Metric paneWindowsMetric;
    private Metric slidingWindowMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;
    private Metric maxEventTimeMetric;
    private TimeMetric executionTimeMetric;
    private TimeMetric executionRatioTimeMetric;

    public Logger logger = LogManager.getLogger();
    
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
        
        // Metrics
        paneWindowsMetric = LiebreContext.userMetrics().newTotalCountMetric("paneWindows", "count");
        slidingWindowMetric = LiebreContext.userMetrics().newAverageMetric("slidingWindows", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");
        executionTimeMetric = LiebreContext.userMetrics().newAverageTimeMetric("executiontime", "average");
        executionRatioTimeMetric = LiebreContext.userMetrics().newAverageTimeMetric("executionratio", "ratio");
    }

    @Override
    public void enable() {
        super.enable();
        paneWindowsMetric.enable();
        slidingWindowMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        maxEventTimeMetric.enable();
        executionTimeMetric.enable();
        executionRatioTimeMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        paneWindowsMetric.disable();
        slidingWindowMetric.enable();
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
    long slidingWindowChange;

    public List<OUT> processTupleIn1(IN t) {
        logger.debug("Entering processTupleIn1 () with tuple: " + t);
        long startTime = System.nanoTime(); // starting execution time tracking
        // Prepare statistics vars
        memoryChange = 0;
        decompressions = 0;
        tuplesChange = 0;
        paneWindowsChange = 0;
        slidingWindowChange = 0;
        // Create result
        List<OUT> result = new LinkedList<>();
        List<OUT> paneAggregatedResult = new LinkedList<>();
        Map<String, Map<Long, List<OUT>>> paneReusltMap = new HashMap<>();
        
        // check timestamps are not decreasing
        checkIncreasingTimestamps(t);
        
        latestTimestamp = t.getTimestamp();
        // logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp);
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        logger.debug("slidingWinStart: " + slidingWinStart + ", slidingWinEnd: " + (slidingWinStart + WS));
        long paneStartTime = getPaneST(latestTimestamp, slidingWinStart);
        // long paneStartTime = getPaneST(paneStartTime);
        logger.debug("paneStartTime: " + paneStartTime);
        
        // check if the last pane needs to be aggregated
        if (lastPaneStart != -1 && lastPaneStart < paneStartTime) {
            // aggregate and store the previous pane's result
            for (Iterator<Map.Entry<String, Map<Long, WoostTimeWindow<IN, OUT>>>> it = paneWindows.entrySet().iterator(); it.hasNext(); ) {
                Entry<String, Map<Long, WoostTimeWindow<IN, OUT>>> entry = it.next();
                String key = entry.getKey();
                logger.debug("processing key: " + key);
                paneAggregatedResult.clear();
                Map<Long, WoostTimeWindow<IN, OUT>> keyPanes = entry.getValue();
                // logger.debug("keyPanes: " + keyPanes);

                for(Iterator<Map.Entry<Long, WoostTimeWindow<IN, OUT>>> paneIt = keyPanes.entrySet().iterator(); paneIt.hasNext(); ){
                    Entry<Long, WoostTimeWindow<IN, OUT>> paneEntry = paneIt.next();
                    // long pastPaneStart = paneEntry.getKey();
                    WoostTimeWindow<IN,OUT> pastPane = paneEntry.getValue();
                    
                    // ensure the stimulus is updated before aggregation
                    pastPane.setLatestStimulus(t.getStimulus());

                    OUT paneResultPerKey = pastPane.getAggregatedResult();
                    if (paneResultPerKey != null) {
                        paneAggregatedResult.add(paneResultPerKey); // paneAggregatedResult: list
                        // logger.debug("paneAggregatedResult: " + paneAggregatedResult);
                    }
                    
                    tuplesChange -= pastPane.getNumberOfTuples();
                    memoryChange -= pastPane.getSizeInBytes();
                    // ensure only current pane tuples are processed
                    pastPane.slideTo(paneStartTime);
                    // logger.debug("pane slide to: " + paneStartTime);
                    tuplesChange += pastPane.getNumberOfTuples();
                    memoryChange += pastPane.getSizeInBytes();
                    // if the current pane is empty, then remove
                    if (pastPane.isEmpty()) {
                        paneIt.remove();
                        paneWindowsChange--;
                        // logger.debug("removed empty pane for key: " + key + " at paneST: " + pastPaneStart);
                    }
                }
                // if all the panes under one key are removed, then remove this key
                if (keyPanes.isEmpty()) {
                    it.remove();
                    // logger.debug("totally removeed the key: " + key);
                }
                // store the entire pane's aggregated results in 'paneResultMap'
                // if (!paneAggregatedResult.isEmpty()) {
                //     paneReusltMap.putIfAbsent(key, new HashMap<>());
                //     paneReusltMap.get(key).putIfAbsent(lastPaneStart, new LinkedList<>());
                //     paneReusltMap.get(key).get(lastPaneStart).addAll(paneAggregatedResult);
                //     // logger.debug("aggregated result for the pane [" + lastPaneStart + ", " + paneStartTime + "): " + paneReusltMap);
                // }
                if (!paneAggregatedResult.isEmpty()) {
                    paneReusltMap.putIfAbsent("merged", new HashMap<>());
                    paneReusltMap.get("merged").putIfAbsent(lastPaneStart, new LinkedList<>());
                    paneReusltMap.get("merged").get(lastPaneStart).addAll(paneAggregatedResult);
                    // logger.debug("aggregated result for the pane [" + lastPaneStart + ", " + paneStartTime + "): " + paneReusltMap);
                }
            }
            logger.debug("aggregated result for the pane [" + lastPaneStart + ", " + paneStartTime + "): " + paneReusltMap);
            
            // for (Map.Entry<String, Map<Long, List<OUT>>> entry : paneReusltMap.entrySet()) {
            //     String key = entry.getKey();
            //     globalPaneResults.putIfAbsent(key, new HashMap<>());
            //     for (Map.Entry<Long, List<OUT>> timeEntry : entry.getValue().entrySet()) {
            //         long timestamp = timeEntry.getKey();
            //         List<OUT> results = timeEntry.getValue();
            //         globalPaneResults.get(key).putIfAbsent(timestamp, new LinkedList<>());
            //         globalPaneResults.get(key).get(timestamp).addAll(results);
            //     }
            //     // logger.debug("globalPaneResults: " + globalPaneResults);
            // }
            // // remove pane results outside of sliding window
            // for (String key : globalPaneResults.keySet()) {
            //     // logger.debug("before remove, earliestWinLeftBoundary: " + earliestWinLeftBoundary);
            //     globalPaneResults.get(key).entrySet().removeIf(entry -> entry.getKey() < earliestWinLeftBoundary);
            // }
            // logger.debug("globalPaneResults: " + globalPaneResults);
            for (Map.Entry<Long, List<OUT>> timeEntry : paneReusltMap.get("merged").entrySet()) {
                long timestamp = timeEntry.getKey();
                List<OUT> results = timeEntry.getValue();
                globalPaneResults.putIfAbsent("merged", new HashMap<>());
                globalPaneResults.get("merged").putIfAbsent(timestamp, new LinkedList<>());
                globalPaneResults.get("merged").get(timestamp).addAll(results);
                
                // logger.debug("globalPaneResults: " + globalPaneResults);
            }
            // remove pane results outside of sliding window
            // logger.debug("before remove, earliestWinLeftBoundary: " + earliestWinLeftBoundary);
            globalPaneResults.get("merged").entrySet().removeIf(entry -> entry.getKey() < earliestWinLeftBoundary);
            logger.debug("globalPaneResults: " + globalPaneResults);
            
            lastPaneStart = getNextPaneST(lastPaneStart, slidingWinStart);
            logger.debug("updated lastPaneStart: " + lastPaneStart);
        }

        // check if a new sliding window has started
        while (earliestWinLeftBoundary != -1 && earliestWinLeftBoundary < slidingWinStart) {
            slidingWindowChange++;
            List<Long> paneSTs = paneTimeStampsMap.getOrDefault(earliestWinLeftBoundary, new ArrayList<>());
            logger.debug("paneSTs: " + paneSTs);
            // fetch all stored pane results for the slidingw window
            List<OUT> paneResultsForWindow = new LinkedList<>();
            boolean hasValidPanes = false; // if this window has valid panes

            for (String key: globalPaneResults.keySet()) { // get the keys in globalPaneResults
                // logger.debug("key in the globalPaneResults: " + key);
                int index = 0;

                while (index < paneSTs.size() && paneSTs.get(index) < earliestWinLeftBoundary + WS) {
                    long paneST = paneSTs.get(index);
                    // logger.debug("new paneST: " + paneST);
                    index ++;

                    if (globalPaneResults.containsKey(key) && globalPaneResults.get(key).containsKey(paneST)) {
                        paneResultsForWindow.addAll(globalPaneResults.get(key).get(paneST));
                        logger.debug("paneResultsForWindow [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + ") after paneST (" + paneST + "): " + paneResultsForWindow);
                        hasValidPanes = true;
                    }
                }

                // combine pane results for sliding window
                if (!paneResultsForWindow.isEmpty()) {
                    WoostTimeWindow<IN, OUT> aggregatedWindow = aggregateWindow.woostFactory();
                    aggregatedWindow.setKey(key);
                    aggregatedWindow.setInstanceNumber(instance);
                    aggregatedWindow.setParallelismDegree(parallelismDegree);
                    aggregatedWindow.slideTo(earliestWinLeftBoundary + WA);

                    List<OUT> slidingWindowResult = (List<OUT>) ((WindowCountStops)aggregatedWindow)
                                                            .combineResults((List<TupleCarStops>)paneResultsForWindow);
                    logger.debug("slidingWindowResult [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + ") (after combined): " + slidingWindowResult);
                    if (!slidingWindowResult.isEmpty()) {
                        result = slidingWindowResult;
                    }
                    // update ts to the starting time of the sliding window
                    // List<OUT> finalSlidingWindowResult = new LinkedList<>();
                    // for (OUT resultItem: slidingWindowResult) {
                    //     if (resultItem instanceof TupleCarStops) {
                    //         finalSlidingWindowResult.add((OUT)((TupleCarStops) resultItem).withUpdatedTimestamp(earliestWinLeftBoundary));
                    //     } else {
                    //         finalSlidingWindowResult.add(resultItem);
                    //     }
                    // }
                    // logger.debug("finalSlidingWindowResult [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + "): "+ finalSlidingWindowResult);

                    // if (!finalSlidingWindowResult.isEmpty()) {
                    //     result = finalSlidingWindowResult;
                    // }
                }
            }
            if (!hasValidPanes) {
                slidingWindowChange--;
                logger.debug("removed empty sliding window [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + WS) + ")");
            }
            earliestWinLeftBoundary += WA;
        }

        String k = keyExtractor.getKey(t);
        // logger.debug("extracted key: " + k);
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
        
        memoryChange -= pane.getSizeInBytes();
        pane.add(t);
        // logger.debug("pane: " + pane);
        memoryChange += panes.get(paneStartTime).getSizeInBytes();
        tuplesChange++;

        lastPaneStart = paneStartTime;
        earliestWinLeftBoundary = slidingWinStart;
        logger.debug("lastPaneStart: " + lastPaneStart + ", earliestWinLeftBoundary: " + earliestWinLeftBoundary);

        long endTime = System.nanoTime();
        long elapsedTimePane = (endTime - startTime); // nanoseconds

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        paneWindowsMetric.record(paneWindowsChange);
        executionTimeMetric.record(elapsedTimePane); // record pane-based execution time
        long avgWinExecutionTime = WoostAggregate.getAvgExecutionTime(); // get the latest avg execution time
        if (avgWinExecutionTime > 0) {
            executionRatioTimeMetric.record(((long) elapsedTimePane / 1000000) / avgWinExecutionTime); 
        }

        logger.debug("returned result: " + result);
        return result;
    }

    private long getPaneST(long ts, long slidingWinStart) {
        if (!paneTimeStampsMap.containsKey(slidingWinStart)) {
            panePattern = generatePanePattern(slidingWinStart);
            logger.debug("panePattern for window [" + slidingWinStart + ", " + (slidingWinStart + WS) + "): " + panePattern);

            List<Long> paneTimeStamps = new ArrayList<>();
            long paneStart = slidingWinStart;
            for (long paneSize : panePattern) {
                paneTimeStamps.add(paneStart);
                paneStart += paneSize;
            }
            paneTimeStampsMap.put(slidingWinStart, paneTimeStamps);
            // logger.debug("(getPaneST) paneTimeStamps: " + paneTimeStamps);
        }

        List<Long> paneTimeStamps = paneTimeStampsMap.get(slidingWinStart);

        // find closest paneST using binarySearch
        int index = Collections.binarySearch(paneTimeStamps, ts);
        if (index >= 0) {
            return paneTimeStamps.get(index);
        } else {
            index = -(index + 1);
            return (index > 0) ? paneTimeStamps.get(index - 1) : paneTimeStamps.get(0);
        }
    }

    private List<Long> generatePanePattern (long earliestWinLeftBoundary) {
        long quotient = WS / WA;
        long remainder = WS % WA;
        List<Long> panePattern = new LinkedList<>();
        // determine which sliding window the 'earliestWinLeftBoundary' belongs to
        long slidingWinIndex = earliestWinLeftBoundary / WA;
        long patternSum = 0;

        // special case: if WS % WA == 0, only repeat WA for "quotient" times
        if (remainder == 0) {
            for (int i = 0; i < quotient; i++) {
                panePattern.add(WA);
            }
            return panePattern;
        }
        // determine how many WAs in the first part of the pattern
        int waCount = (slidingWinIndex < quotient) ? (int) (quotient - slidingWinIndex) : 0;
        // add WAs
        for (int i = 0; i < waCount; i++) {
            panePattern.add(WA);
            patternSum += WA;
        }
        // add repeat pattern: {remainder, wa-remainder, remainder, wa-remainder, ...}
        while (patternSum < WS) {
            panePattern.add(remainder);
            patternSum += remainder;
            if (patternSum >= WS) break;
            panePattern.add(WA - remainder);
            patternSum += (WA - remainder);
        }
        return panePattern;
    }

    private long getNextPaneST(long paneST, long slidingWinStart) {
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
