package woost;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Map.Entry;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.Set;
import java.util.HashSet;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import util.ChangeThreadLogger;
import util.StrictPanePatternGenerator;
import util.WatermarkTuple;

@SuppressWarnings("unchecked")
public class StrictWoostAggregateWithPane<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private final ConcurrentHashMap<String, WoostTimeWindow<IN, OUT>> paneWindows = new ConcurrentHashMap<>();
    private final ConcurrentSkipListMap<Long, List<OUT>> globalPaneResults= new ConcurrentSkipListMap<>();
    private Map<Long, List<Long>> paneTimeStampsMap = new HashMap<>();
    private final Set<Long> loggedSlidingWinStarts = new HashSet<>();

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
    private final long maxWS;

    public Logger logger = LogManager.getLogger();
    
    public StrictWoostAggregateWithPane(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow,
            long maxWS) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor<IN>());
        this.aggregateWindow = aggregateWindow;
        this.maxWS = maxWS;
        this.currentWS = super.WS;
        this.currentWA = super.WA;
        
        // Metrics
        paneWindowsMetric = LiebreContext.userMetrics().newTotalCountMetric("paneWindows", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");

        logger.debug("maxWS = " + maxWS);
        ChangeThreadLogger.log("Strict-init", this.currentWA, this.currentWS);
        logger.debug("initialized StrictWoostAggregateWithPane with initial wa/ws: " + this.currentWA + "/" + this.currentWS);
    }

    public synchronized void setWindowParams (long ws, long wa) {
        this.currentWS = ws;
        this.currentWA = wa;
        this.switchTriggered = true;
        ChangeThreadLogger.log("Strict-setWindowParams", this.currentWA, this.currentWS);
        logger.debug("update wa/ws: " + this.currentWA + "/" + this.currentWS + ", switchTrigger has changed to " + this.switchTriggered);

        // clear old states
        // paneWindows.clear(); // stop collecting tuples into old panes
        paneTimeStampsMap.clear(); // clear old pane patterns
        loggedSlidingWinStarts.clear(); // clear logging window starts
        logger.debug("clear all states after switch: paneTimeStmapsMap, loggedWinStarts");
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
    long tuplesChange;
    long paneWindowsChange;

    public List<OUT> processTupleIn1(IN t) {
        // logger.debug("Entering processTupleIn1 () with tuple: " + t);
        // Prepare statistics vars
        memoryChange = 0;
        tuplesChange = 0;
        paneWindowsChange = 0;
        // Create result
        List<OUT> result = new LinkedList<>();
        List<OUT> paneAggregatedResult = new LinkedList<>();
        Map<Long, List<OUT>> paneResultMap = new HashMap<>();

        long paneStartTime = StrictPanePatternGenerator.getPaneST(
            t.getTimestamp(), 
            getEarliestWinStartTS(t.getTimestamp()),
            currentWS,
            paneTimeStampsMap,
            loggedSlidingWinStarts);
        // logger.debug("paneStartTime: " + paneStartTime);

        // aggregate the panes
        if (lastPaneStart < paneStartTime) {
            List<String> keysToRemove = new ArrayList<>();
            for (Map.Entry<String, WoostTimeWindow<IN, OUT>> entry: paneWindows.entrySet()) {
                String key = entry.getKey();
                // logger.debug("processing key: " + key);
                WoostTimeWindow<IN, OUT> pastPane = entry.getValue();
                // logger.debug("processing pane/window: " + pastPane);
                
                pastPane.setLatestStimulus(t.getStimulus());
                OUT paneResultPerKey = pastPane.getAggregatedResult();
                if (paneResultPerKey != null) {
                    paneAggregatedResult.add(paneResultPerKey);
                }

                // logger.debug("(processing the pane) the size before slideTo - pastPane.getNumberOfTuples(): " + pastPane.getNumberOfTuples() + ", pastPane.getSizeInBytes(): " + pastPane.getSizeInBytes());
                tuplesChange -= pastPane.getNumberOfTuples();
                memoryChange -= pastPane.getSizeInBytes();
                // logger.debug("(processing the pane) the size before slideTo - tuplesChange: " + tuplesChange + ", memoryChange: " + memoryChange);
                pastPane.slideTo(paneStartTime);
                tuplesChange += pastPane.getNumberOfTuples();
                memoryChange += pastPane.getSizeInBytes();
                // logger.debug("(processing the pane) the size after slideTo - pastPane.getNumberOfTuples(): " + pastPane.getNumberOfTuples() + ", pastPane.getSizeInBytes(): " + pastPane.getSizeInBytes());
                // logger.debug("(processing the pane) the size after slideTo - tuplesChange: " + tuplesChange + ", memoryChange: " + memoryChange);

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
            
            logger.debug("result for the pane [" + lastPaneStart + "," + paneStartTime + "): " + paneResultMap);
            globalPaneResults.putAll(paneResultMap);
            logger.debug("globalPaneResults: " + globalPaneResults);
            lastPaneStart = paneStartTime;
        }
        // watermark trigger the sliding window to merge the panes + return the results
        if (t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark()) {
            long watermark = t.getTimestamp();
            // long slidingWinStartWatermark = getEarliestWinStartTS(watermark);
            // logger.info("(" + currentWA + "," + currentWS + ") received watermark: " + watermark + ", watermarkEarliestBoundary: " + watermarkEarliestWinLeftBoundary);

            if (watermarkEarliestWinLeftBoundary == -1) {
                watermarkEarliestWinLeftBoundary = getEarliestWinStartTS(watermark);
                // logger.debug("initialize the watermarkEarliesBoundary to " + watermarkEarliestWinLeftBoundary);
            }

            if (lastPaneStart != -1) {
                while (watermarkEarliestWinLeftBoundary + currentWS < watermark) {
                    List<OUT> panesInWin = new ArrayList<>();
                    for (Map.Entry<Long, List<OUT>> entry: globalPaneResults.entrySet()) {
                        long paneST = entry.getKey();
                        if (paneST >= watermarkEarliestWinLeftBoundary && paneST < (watermarkEarliestWinLeftBoundary + currentWS)) {
                            List<OUT> paneResult = entry.getValue();
                            if (paneResult != null) {
                                panesInWin.addAll(paneResult);
                            } 
                        }
                    }
                    
                    List<OUT> finalSlidingWinResult = aggregateWindow.mergeSlidingWin(panesInWin, watermarkEarliestWinLeftBoundary, t.getStimulus());
                    logger.debug("watermark " + watermark + " triggered finalSlidingWinResult [" + watermarkEarliestWinLeftBoundary + "," + (watermarkEarliestWinLeftBoundary + currentWS) + "): " + finalSlidingWinResult);
                    if (!finalSlidingWinResult.isEmpty()) {
                        // result = finalSlidingWinResult;
                        result.addAll(finalSlidingWinResult);
                    }
                    watermarkEarliestWinLeftBoundary += currentWA;
                    // logger.debug("update watermarkEarliestBoundary to " + watermarkEarliestWinLeftBoundary);
                }
            }
            logger.debug("returned result in watermark loop: " + result);
            return result;
        }
        // when change the (wa, ws)
        if (switchTriggered) {
            logger.debug("window combo switch trigger, finalize previous sliding window early");

            List<OUT> panesToAgg = new ArrayList<>();
            
            logger.debug("globalPaneResults in switchTriggered: " + globalPaneResults);
            for (Map.Entry<Long, List<OUT>> entry: globalPaneResults.entrySet()) {
                long paneST = entry.getKey();
                boolean inValidWin = (earliestWinLeftBoundary != -1 && paneST >= earliestWinLeftBoundary && paneST < t.getTimestamp());
                
                if (inValidWin) {
                    // logger.debug("collect the result in switchTriggered for paneST " + paneST + " and earliestWinLeftBoundary " + earliestWinLeftBoundary);
                    List<OUT> paneResult = entry.getValue();
                    if (paneResult != null) {
                        panesToAgg.addAll(paneResult);
                    }
                }
            }
            
            List<OUT> shortSlidingWinResult = aggregateWindow.mergeSlidingWin(panesToAgg, earliestWinLeftBoundary, t.getStimulus());
            result.addAll(shortSlidingWinResult);

            paneTimeStampsMap.clear();
            loggedSlidingWinStarts.clear();
            switchTriggered = false;
            logger.debug("switchTriiggered has changed to " + switchTriggered);
            earliestWinLeftBoundary = getEarliestWinStartTS(t.getTimestamp());
            watermarkEarliestWinLeftBoundary = earliestWinLeftBoundary;
            StrictPanePatternGenerator.ensurePaneTSInitialized(
                t.getTimestamp(),
                earliestWinLeftBoundary,
                currentWS,
                paneTimeStampsMap,
                loggedSlidingWinStarts);
            lastPaneStart = StrictPanePatternGenerator.getPaneST(
                t.getTimestamp(), 
                getEarliestWinStartTS(t.getTimestamp()), 
                currentWS, 
                paneTimeStampsMap,
                loggedSlidingWinStarts);
            logger.debug("(in switchTriggered) lastPaneStart: " + lastPaneStart + ", watermarkEarliestWinLeftBoundary: " + watermarkEarliestWinLeftBoundary + ", earliestWinLwftBoundary: " + earliestWinLeftBoundary + " from tuple: " + t);
            logger.debug("returned finalized early/short window result: " + result);
            return result;
        }
        
        // check timestamps are not decreasing
        checkIncreasingTimestamps(t);
        latestTimestamp = t.getTimestamp();
        // logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp);
        
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        // logger.debug("slidingWinStart: " + slidingWinStart + ", slidingWinEnd: " + (slidingWinStart + currentWS));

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
        // logger.debug("(injecting the tuple into the pane) the size before injection - memoryChange: " + memoryChange);
        paneWindows.get(k).add(t);
        memoryChange += paneWindows.get(k).getSizeInBytes();
        // logger.debug("(injecting the tuple into the pane) the size after injection - memoryChange: " + memoryChange);
        tuplesChange++;
        // logger.debug("(injecting the tuple into the pane) the size after injection - tuplesChange: " + tuplesChange);

        earliestWinLeftBoundary = slidingWinStart;
        // logger.debug("lastPaneStart: " + lastPaneStart + ", earliestWinLeftBoundary: " + earliestWinLeftBoundary);
        // remove the results ousides the cleanupThread
        long cleanupThreshold = earliestWinLeftBoundary - maxWS;
        if (cleanupThreshold >= 0) {
            logger.debug("cleanupThreshold (" + cleanupThreshold + ") = earliestWinLeftBoundary (" + slidingWinStart + ") - maxWS (" + maxWS + ")");
            Iterator<Map.Entry<Long, List<OUT>>> iterToRemove = globalPaneResults.entrySet().iterator();
            while (iterToRemove.hasNext()) {
                Map.Entry<Long, List<OUT>> entry = iterToRemove.next();
                if (entry.getKey() <= cleanupThreshold) {
                    iterToRemove.remove();
                }
            }   
            logger.debug("globalPaneResults after cleanup: " + globalPaneResults);
        }

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        paneWindowsMetric.record(paneWindowsChange);

        // logger.debug("final returned result: " + result);
        return result;
    }
}
