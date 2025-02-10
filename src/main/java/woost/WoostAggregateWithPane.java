package woost;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Map.Entry;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.Collection;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import linearroad.TupleCarStops;
import linearroad.WindowCountStops;
import query.LiebreContext;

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

    private int panesPerWindow;
    // private Map<String, Map<Long, OUT>> paneResultMap;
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
        System.out.println("Entering processTupleIn1 () with tuple: " + t);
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

        // Check timestamps are not decreasing
        checkIncreasingTimestamps(t);
        
        latestTimestamp = t.getTimestamp();
        System.out.println("tuple's TS/latesetTimeStamp: " + latestTimestamp);
        long paneStartTime = getPaneStartTS(latestTimestamp);
        System.out.println("paneStartTime: " + paneStartTime);

        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        long slidingWinEnd = slidingWinStart + WS;
        System.out.println("slidingWinStart: " + slidingWinStart + ", slidingWinEnd: " + slidingWinEnd);
        
        // check if the last pane needs to be aggregated
        if (lastPaneStart != -1 && lastPaneStart < paneStartTime) {
            // aggregate and store the previous pane's result
            for (Iterator<Map.Entry<String, Map<Long, WoostTimeWindow<IN, OUT>>>> it = paneWindows.entrySet().iterator(); it.hasNext(); ) {
                Entry<String, Map<Long, WoostTimeWindow<IN, OUT>>> entry = it.next();
                String key = entry.getKey();
                System.out.println("processing key: " + key);
                paneAggregatedResult.clear();
                Map<Long, WoostTimeWindow<IN, OUT>> keyPanes = entry.getValue();
                System.out.println("keyPanes: " + keyPanes);

                for(Iterator<Map.Entry<Long, WoostTimeWindow<IN, OUT>>> paneIt = keyPanes.entrySet().iterator(); paneIt.hasNext(); ){
                    Entry<Long, WoostTimeWindow<IN, OUT>> paneEntry = paneIt.next();
                    long pastPaneStart = paneEntry.getKey();
                    WoostTimeWindow<IN,OUT> pastPane = paneEntry.getValue();
    
                    OUT PaneResultPerKey = pastPane.getAggregatedResult();
                    if (PaneResultPerKey != null) {
                        paneAggregatedResult.add(PaneResultPerKey);
                        System.out.println("paneAggregatedResult: " + paneAggregatedResult);
                    }
                    // remove past pane after aggregation
                    // paneIt.remove();
                }
                // store the entire pane's aggregated results in 'paneResultMap'
                if (!paneAggregatedResult.isEmpty()) {
                    // paneReusltMap.putIfAbsent(key, new HashMap<>());
                    paneReusltMap.putIfAbsent(key, new HashMap<>());
                    paneReusltMap.get(key).putIfAbsent(lastPaneStart, new LinkedList<>());
                    paneReusltMap.get(key).get(lastPaneStart).addAll(paneAggregatedResult);
                    System.out.println("paneReaultMap: " + paneReusltMap);
                    // for (OUT aggregatedResult : paneAggregatedResult) {
                    //     paneReusltMap.get(key).put(lastPaneStart, aggregatedResult);
                    // }
                    // System.out.println("Aggregated result for the pane [" + lastPaneStart + ", " + paneStartTime + "): " + paneReusltMap);
                }
            }
            lastPaneStart += WA;
        }

        // check if a new sliding window has started
        while (earliestWinLeftBoundary != -1 && earliestWinLeftBoundary < slidingWinStart) {
            // 6. fetch all stored pane results for the slidingw window
            List<OUT> paneResultsForWindow = new LinkedList<>();
            for (String key: paneReusltMap.keySet()) { // get the keys in paneResultMap
                System.out.println("Key in the paneResultMap: " + key);
                if (paneReusltMap.containsKey(key)) {
                    for (long paneTS = earliestWinLeftBoundary; paneTS < earliestWinLeftBoundary + WS; paneTS += WA) {
                        if (paneReusltMap.containsKey(key) && paneReusltMap.get(key).containsKey(paneTS)) {
                            // paneResultsForWindow.add(paneReusltMap.get(key).get(paneTS));
                            paneResultsForWindow.addAll(paneReusltMap.get(key).get(paneTS));
                            System.out.println("paneResultsForWindow: " + paneResultsForWindow);
                        }
                    }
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
                    System.out.println("slidingWindowResult: " + slidingWindowResult);
                    // update ts to the starting time of the sliding window
                    List<OUT> finalSlidingWindowResult = new LinkedList<>();
                    for (OUT resultItem: slidingWindowResult) {
                        if (resultItem instanceof TupleCarStops) {
                            finalSlidingWindowResult.add((OUT)((TupleCarStops) resultItem).withUpdatedTimestamp(earliestWinLeftBoundary));
                        } else {
                            finalSlidingWindowResult.add(resultItem);
                        }
                    }
                    System.out.println("finalSlidingWindowResult: " + finalSlidingWindowResult);

                    if (!finalSlidingWindowResult.isEmpty()) {
                        result = finalSlidingWindowResult;
                    }
                }
            }
            earliestWinLeftBoundary += WA;
        }

        String k = keyExtractor.getKey(t);
        System.out.println("extracted key: " + k);
        // initialize key if not present
        // ensure there is an entry for the given key 'k' in the 'paneWindows' map
        paneWindows.putIfAbsent(k, new HashMap<>());
        // get or create panes for this "key"
        Map<Long, WoostTimeWindow<IN, OUT>> panes = paneWindows.get(k);
        // System.out.println("panes: " + panes);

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
        System.out.println("pane: " + pane);
        memoryChange += panes.get(paneStartTime).getSizeInBytes();
        tuplesChange++;

        lastPaneStart = paneStartTime;
        System.out.println("lastPaneStart: " + lastPaneStart);
        earliestWinLeftBoundary = slidingWinStart;
        System.out.println("earliestWinLeftBoundary: " + earliestWinLeftBoundary);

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

        System.out.println("Returned result: " + result);
        return result;
    }

    private long getPaneStartTS(long ts) {
        return (ts / WA) * WA;
    }

}
