package woost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import linearroad.TupleCarStops;
import linearroad.TupleInput;
import linearroad.WindowCountStops;
import query.LiebreContext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@SuppressWarnings("unchecked")
public class WoostAggregateWithPane<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    // private Map<String, WoostTimeWindow<IN, OUT>> paneWindows;
    private final ConcurrentHashMap<String, WoostTimeWindow<IN, OUT>> paneWindows = new ConcurrentHashMap<>();
    // private Map<Long, List<OUT>> globalPaneResults = new LinkedHashMap<>();
    // private Map<Long, List<OUT>> globalPaneResults = new ConcurrentHashMap<>();
    private final ConcurrentSkipListMap<Long, List<OUT>> globalPaneResults= new ConcurrentSkipListMap<>();
    private List<Long> panePattern = null; 
    private Map<Long, List<Long>> paneTimeStampsMap = new HashMap<>();

    private long earliestWinLeftBoundary = -1;
    private long lastPaneStart = -1;
    private long watermarkEarliestWinLeftBoundary = -1;

    private Metric paneWindowsMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;
    private Metric maxEventTimeMetric;

    private volatile long currentWS;
    private volatile long currentWA;
    private volatile boolean switchTriggered = false;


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
        this.currentWS = super.WS;
        this.currentWA = super.WA;
        
        // Metrics
        paneWindowsMetric = LiebreContext.userMetrics().newTotalCountMetric("paneWindows", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");
    }

    public synchronized void setWindowParams (long ws, long wa) {
        this.currentWS = ws;
        this.currentWA = wa;
        logger.debug("update wa/ws: " + this.currentWA + "/" + this.currentWS);
        this.switchTriggered = true;
        logger.debug("switchTrigger has changed to: " + this.switchTriggered);

        // clear old states
        paneWindows.clear(); // stop collecting tuples into old panes
        paneTimeStampsMap.clear(); // clear old pane patterns
        logger.debug("clear all states after switch: paneWindows, globalPaneResults, paneTimeStmapsMap");
    }

    public long getEarliestWinStartTS(long ts) {
        long wa = currentWA;
        long ws = currentWS;
        long ws_wa_ceil = (long) Math.ceil((double) ws / wa);
        long ws_wa_ceil_minus_1 = ws_wa_ceil - 1L;
        long contributing = (ts % wa >= ws % wa && ws % wa != 0L) ? ws_wa_ceil_minus_1 : ws_wa_ceil;
        return Math.max((ts / wa - contributing + 1) * wa, 0);
    }

    @Override
    public void enable() {
        super.enable();
        paneWindowsMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        maxEventTimeMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        paneWindowsMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
        maxEventTimeMetric.disable();
    }

    // statistics updates
    long memoryChange;
    long decompressions;
    long compressions;
    long tuplesChange;
    long paneWindowsChange;

    public List<OUT> processTupleIn1(IN t) {
        logger.debug("Entering processTupleIn1 () with tuple: " + t);
        // Prepare statistics vars
        memoryChange = 0;
        decompressions = 0;
        tuplesChange = 0;
        paneWindowsChange = 0;
        // Create result
        List<OUT> result = new LinkedList<>();
        List<OUT> paneAggregatedResult = new LinkedList<>();
        Map<Long, List<OUT>> paneResultMap = new HashMap<>();

        if (t instanceof TupleInput && ((TupleInput) t).isWatermark()) {
            long watermark = t.getTimestamp();
            logger.info("(" + currentWA + ", " + currentWS + ") received watermark: " + watermark + ", watermarkEarliestBoundary: " + watermarkEarliestWinLeftBoundary);

            if (watermarkEarliestWinLeftBoundary == -1) {
                watermarkEarliestWinLeftBoundary = getEarliestWinStartTS(watermark);
            }

            while (watermarkEarliestWinLeftBoundary + currentWS <= watermark) {
                Map<String, Integer> keyToCount = new HashMap<>();
    
                for (Map.Entry<Long, List<OUT>> entry : globalPaneResults.entrySet()) {
                    long paneST = entry.getKey();
                    if (paneST >= watermarkEarliestWinLeftBoundary && paneST < (watermarkEarliestWinLeftBoundary + currentWS)) {
                        List<OUT> paneResult = entry.getValue();
                        if (paneResult != null && !paneResult.isEmpty()) {
                            for (OUT item : paneResult) {
                                if (item instanceof TupleCarStops) {
                                    TupleCarStops tcs = (TupleCarStops) item;
                                    String key = tcs.getKey();
                                    int count = tcs.getStops();
                                    keyToCount.put(key, keyToCount.getOrDefault(key, 0) + count);
                                }
                            }
                        }
                    }
                }
    
                List<OUT> finalSlidingWinResult = new LinkedList<>();
                for (Map.Entry<String, Integer> entry : keyToCount.entrySet()) {
                    finalSlidingWinResult.add((OUT) new TupleCarStops(
                        watermarkEarliestWinLeftBoundary, 
                        entry.getKey(), 
                        entry.getValue(), 
                        t.getStimulus()));
                }
    
                logger.debug("watermark " + watermark + " triggered finalSlidingWinResult [" + watermarkEarliestWinLeftBoundary + ", " + (watermarkEarliestWinLeftBoundary + currentWS) + "): " + finalSlidingWinResult);
                if (!finalSlidingWinResult.isEmpty()) {
                    result = finalSlidingWinResult;
                }
                watermarkEarliestWinLeftBoundary += currentWA;
            }
            return result;
        }

        if (switchTriggered) {
            logger.debug("window combo switch trigger, finalize previous sliding window early");
            Map<String, Integer> keyToCount = new HashMap<>();
            
            logger.debug("globalPaneResults in switchTriggered: " + globalPaneResults);
            globalPaneResults.entrySet().removeIf(entry -> {
                long paneST = entry.getKey();
                if (earliestWinLeftBoundary != -1 && paneST >= earliestWinLeftBoundary && paneST < t.getTimestamp()) {
                    List<OUT> paneResult = entry.getValue();
                    if (paneResult != null) {
                        for (OUT item: paneResult) {
                            if (item instanceof TupleCarStops) {
                                TupleCarStops tcs = (TupleCarStops) item;
                                String key = tcs.getKey();
                                int count = tcs.getStops();
                                keyToCount.put(key, keyToCount.getOrDefault(key, 0) + count);
                            }
                        }
                    }
                    return true;
                }
                return false;
            });
            
            for (Map.Entry<String, Integer> entry: keyToCount.entrySet()) {
                // long stimulus = t.getStimulus() > 0 ? t.getStimulus() : System.currentTimeMillis();
                result.add((OUT) new TupleCarStops(
                    earliestWinLeftBoundary,
                    entry.getKey(),
                    entry.getValue(),
                    t.getStimulus()));
            }
            // for (Long key: new ArrayList<>(globalPaneResults.keySet())) {
            //     globalPaneResults.remove(key);
            // }
            globalPaneResults.clear();
            paneWindows.clear();
            paneTimeStampsMap.clear();
            switchTriggered = false;
            logger.debug("switchTriiggered has changed to: " + switchTriggered);
            earliestWinLeftBoundary = getEarliestWinStartTS(t.getTimestamp());
            watermarkEarliestWinLeftBoundary = -1;
            lastPaneStart = -1;
            logger.debug("(in switchTriggered) lastPaneStart: " + lastPaneStart + ", watermarkEarliestWinLeftBoundary: " + watermarkEarliestWinLeftBoundary + ", earliestWinLwftBoundary: " + earliestWinLeftBoundary + " from tuple: " + t);
            logger.debug("returned finalized early/short window result: " + result);
            return result;
        }
        
        // check timestamps are not decreasing
        checkIncreasingTimestamps(t);
        
        latestTimestamp = t.getTimestamp();
        // logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp);
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        logger.debug("slidingWinStart: " + slidingWinStart + ", slidingWinEnd: " + (slidingWinStart + currentWS));
        long paneStartTime = getPaneST(latestTimestamp, slidingWinStart);
        logger.debug("paneStartTime: " + paneStartTime);

        if (lastPaneStart != -1 && lastPaneStart < paneStartTime) {
            List<String> keysToRemove = new ArrayList<>();
            for (Map.Entry<String, WoostTimeWindow<IN, OUT>> entry: paneWindows.entrySet()) {
                String key = entry.getKey();
                logger.debug("processing key: " + key);
                WoostTimeWindow<IN, OUT> pastPane = entry.getValue();
                logger.debug("processing pane/window: " + pastPane);
                
                pastPane.setLatestStimulus(t.getStimulus());
                OUT paneResultPerKey = pastPane.getAggregatedResult();
                if (paneResultPerKey != null) {
                    paneAggregatedResult.add(paneResultPerKey);
                }

                tuplesChange -= pastPane.getNumberOfTuples();
                memoryChange -= pastPane.getSizeInBytes();
                pastPane.slideTo(paneStartTime);
                tuplesChange += pastPane.getNumberOfTuples();
                memoryChange += pastPane.getSizeInBytes();

                if (pastPane.isEmpty()) {
                    keysToRemove.add(key);
                    paneWindowsChange--;
                }
            }
            for (String k: keysToRemove) {
                paneWindows.remove(k);
            }
            // logger.debug("result for the pane [" + lastPaneStart + ", " + paneStartTime + "): " + paneAggregatedResult);
            if (!paneAggregatedResult.isEmpty()) {
                paneResultMap.put(lastPaneStart, new LinkedList<>(paneAggregatedResult));
            }
            logger.debug("result for the pane [" + lastPaneStart + ", " + paneStartTime + "): " + paneResultMap);
            globalPaneResults.putAll(paneResultMap);
            // remove pane results outside of sliding window
            Iterator<Map.Entry<Long, List<OUT>>> iterToRemove = globalPaneResults.entrySet().iterator();
            while (iterToRemove.hasNext()) {
                Map.Entry<Long, List<OUT>> entry = iterToRemove.next();
                if (entry.getKey() < earliestWinLeftBoundary) {
                    iterToRemove.remove();
                }
            }
            // globalPaneResults.entrySet().removeIf(entry -> entry.getKey() < earliestWinLeftBoundary);
            logger.debug("globalPaneResults: " + globalPaneResults);
            
            ensurePaneTSInitialized(t.getTimestamp(), slidingWinStart);
            lastPaneStart = getNextPaneST(lastPaneStart, slidingWinStart);
            logger.debug("updated lastPaneStart: " + lastPaneStart);
        }

        // while (earliestWinLeftBoundary != -1 && earliestWinLeftBoundary < slidingWinStart && earliestWinLeftBoundary < getEarliestWinStartTS(latestTimestamp)) {
        //     Map<String, Integer> keyToCount = new HashMap<>();

        //     for (Map.Entry<Long, List<OUT>> entry : globalPaneResults.entrySet()) {
        //         long paneST = entry.getKey();
        //         if (paneST >= earliestWinLeftBoundary && paneST < (earliestWinLeftBoundary + currentWS)) {
        //             List<OUT> paneResult = entry.getValue();
        //             if (paneResult != null && !paneResult.isEmpty()) {
        //                 for (OUT item : paneResult) {
        //                     if (item instanceof TupleCarStops) {
        //                         TupleCarStops tcs = (TupleCarStops) item;
        //                         String key = tcs.getKey();
        //                         int count = tcs.getStops();
        //                         keyToCount.put(key, keyToCount.getOrDefault(key, 0) + count);
        //                     }
        //                 }
        //             }
        //         }
        //     }

        //     List<OUT> finalSlidingWinResult = new LinkedList<>();
        //     for (Map.Entry<String, Integer> entry : keyToCount.entrySet()) {
        //         finalSlidingWinResult.add((OUT) new TupleCarStops(
        //             earliestWinLeftBoundary, 
        //             entry.getKey(), 
        //             entry.getValue(), 
        //             t.getStimulus()));
        //     }

        //     logger.debug("finalSlidingWinResult [" + earliestWinLeftBoundary + ", " + (earliestWinLeftBoundary + currentWS) + "): " + finalSlidingWinResult);
        //     if (!finalSlidingWinResult.isEmpty()) {
        //         result = finalSlidingWinResult;
        //     }

        //     earliestWinLeftBoundary += currentWA;
        // }

        String k = keyExtractor.getKey(t);
        // logger.debug("extracted key: " + k);
        if (!paneWindows.containsKey(k)) {
            WoostTimeWindow<IN, OUT> newPane = aggregateWindow.woostFactory();
            newPane.setKey(k);
            newPane.setInstanceNumber(instance);
            newPane.setParallelismDegree(parallelismDegree);
            newPane.slideTo(paneStartTime);
            paneWindows.put(k, newPane);
            paneWindowsChange++;
        }
        memoryChange -= paneWindows.get(k).getSizeInBytes();
        paneWindows.get(k).add(t);
        memoryChange += paneWindows.get(k).getSizeInBytes();
        tuplesChange++;

        lastPaneStart = paneStartTime;
        earliestWinLeftBoundary = slidingWinStart;
        logger.debug("lastPaneStart: " + lastPaneStart + ", earliestWinLeftBoundary: " + earliestWinLeftBoundary);

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        paneWindowsMetric.record(paneWindowsChange);

        logger.debug("final returned result: " + result);
        return result;
    }

    private long getPaneST(long ts, long slidingWinStart) {
        if (!paneTimeStampsMap.containsKey(slidingWinStart)) {
            panePattern = generatePanePattern(slidingWinStart);
            logger.debug("panePattern for window [" + slidingWinStart + ", " + (slidingWinStart + currentWS) + "): " + panePattern);

            List<Long> paneTimeStamps = new ArrayList<>();
            long paneStart = slidingWinStart;
            for (long paneSize : panePattern) {
                paneTimeStamps.add(paneStart);
                paneStart += paneSize;
            }
            paneTimeStampsMap.put(slidingWinStart, paneTimeStamps);
            logger.debug("(getPaneST) paneTimeStamps: " + paneTimeStamps);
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

    private void ensurePaneTSInitialized (long ts, long slidingWinStart) {
        if (!paneTimeStampsMap.containsKey(slidingWinStart)) {
            getPaneST(ts, slidingWinStart);
            logger.debug("re-get the getPaneST after siwtchTriggered's cleaning");
        }
    }

    private List<Long> generatePanePattern (long earliestWinLeftBoundary) {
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
