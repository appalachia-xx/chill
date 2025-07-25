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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListMap;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import util.ChangeThreadLogger;
import util.RestartPanePatternGenerator;
import util.WatermarkTuple;

@SuppressWarnings("unchecked")
public class WoostAggregateWithPane<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private final ConcurrentHashMap<String, WoostTimeWindow<IN, OUT>> paneWindows = new ConcurrentHashMap<>();
    private final ConcurrentSkipListMap<Long, List<OUT>> globalPaneResults= new ConcurrentSkipListMap<>();
    private Map<Long, List<Long>> paneTimeStampsMap = new HashMap<>();

    private long earliestWinLeftBoundary = -1;
    private long lastPaneStart = -1;
    private long watermarkEarliestWinLeftBoundary = -1;
    private long lastCleanupThreshold = -1;

    private long totalMemory = 0;
    private long totalPaneWindows = 0;
    // private long totalPaneWindowsRemoved = 0;
    private long totalTuples = 0;

    private Metric paneWindowsChangeMetric;
    private Metric paneWindowsTotalMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;
    private Metric maxEventTimeMetric;

    private volatile long currentWS;
    private volatile long currentWA;
    // private volatile boolean switchTriggered = false;

    public Logger logger = LogManager.getLogger();
    
    public WoostAggregateWithPane(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow
            ) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor<IN>());
        this.aggregateWindow = aggregateWindow;
        this.currentWS = super.WS;
        this.currentWA = super.WA;
        
        // Metrics
        paneWindowsChangeMetric = LiebreContext.userMetrics().newTotalCountMetric("paneWindowsChange", "count");
        paneWindowsTotalMetric = LiebreContext.userMetrics().newTotalCountMetric("paneWindowsTotal", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count"); // global tuple counts
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");
        
        // ChangeThreadLogger.log("Restart-init", this.currentWA, this.currentWS);
        // logger.debug("initialized restartWoostAggregateWithPane with initial wa/ws: " + this.currentWA + "/" + this.currentWS);
        logger.debug("pane preliminary with fixed wa/ws " + this.currentWA + "/" + this.currentWS);
    }

    // public synchronized void setWindowParams (long ws, long wa) {
    //     this.currentWS = ws;
    //     this.currentWA = wa;
    //     this.switchTriggered = true;
    //     ChangeThreadLogger.log("Restart-setWindowParams", this.currentWA, this.currentWS);
    //     logger.debug("update wa/ws: " + this.currentWA + "/" + this.currentWS + ", switchTrigger has changed to " + this.switchTriggered);

    //     // clear old states
    //     paneWindows.clear(); // stop collecting tuples into old panes
    //     // paneTimeStampsMap.clear(); // clear old pane patterns
    //     logger.debug("clear states after switch: paneWindows");
    // }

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
        paneWindowsChangeMetric.enable();
        paneWindowsTotalMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        maxEventTimeMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        paneWindowsChangeMetric.disable();
        paneWindowsTotalMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
        maxEventTimeMetric.disable();
    }

    // statistics updates
    long memoryChange;
    long tuplesChange;
    long paneWindowsChange;

    public List<OUT> processTupleIn1(IN t) {
        logger.debug("Entering processTupleIn1 () with tuple: " + t);
        // Prepare statistics vars
        memoryChange = 0;
        tuplesChange = 0;
        paneWindowsChange = 0;

        // Create result
        List<OUT> result = new LinkedList<>();
        List<OUT> paneAggregatedResult = new LinkedList<>();
        Map<Long, List<OUT>> paneResultMap = new HashMap<>();

        long paneStartTime = RestartPanePatternGenerator.getPaneST(
            t.getTimestamp(), 
            getEarliestWinStartTS(t.getTimestamp()),
            currentWA, 
            currentWS, 
            paneTimeStampsMap);
        logger.debug("paneStartTime: " + paneStartTime);

        // aggregate the panes
        if (lastPaneStart < paneStartTime) {
            List<String> keysToRemove = new ArrayList<>();
            for (Map.Entry<String, WoostTimeWindow<IN, OUT>> entry: paneWindows.entrySet()) {
                String key = entry.getKey();
                logger.debug("processing key: " + key);
                WoostTimeWindow<IN, OUT> pastPane = entry.getValue();
                logger.debug("processing pane/window: " + pastPane);
                
                pastPane.setLatestStimulus(t.getStimulus());
                paneAggregatedResult.addAll(pastPane.getAggregatedResultPerKey(lastPaneStart, t.getStimulus()));

                tuplesChange -= pastPane.getNumberOfTuples();
                memoryChange -= pastPane.getSizeInBytes();
                logger.debug("(before slideTo) tuplesChange = " + tuplesChange + ", memoryChange = " + memoryChange);
                pastPane.slideTo(paneStartTime);
                tuplesChange += pastPane.getNumberOfTuples();
                memoryChange += pastPane.getSizeInBytes();
                logger.debug("(after slideTo) tuplesChange = " + tuplesChange + ", memoryChange = " + memoryChange);

                if (pastPane.isEmpty()) {
                    keysToRemove.add(key);
                    paneWindowsChange--;
                }
                // logger.debug("keysToremove: " + keysToRemove + ", paneWindowsChange: " + paneWindowsChange);
                logger.debug("paneWindowsChange = " + paneWindowsChange);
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

        // watermark triggers the sliding window to (merge the panes + return the results)
        if (t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark()) {
            long watermark = t.getTimestamp();
            logger.info("(" + currentWA + "," + currentWS + ") received watermark: " + watermark + ", watermarkEarliestBoundary: " + watermarkEarliestWinLeftBoundary);
            
            if (watermarkEarliestWinLeftBoundary == -1) {
                watermarkEarliestWinLeftBoundary = getEarliestWinStartTS(watermark);
                logger.debug("initialize the watermarkEarliesBoundary to " + watermarkEarliestWinLeftBoundary);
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
                        result.addAll(finalSlidingWinResult);
                    }
                    watermarkEarliestWinLeftBoundary += currentWA;
                    logger.debug("update watermarkEarliestBoundary to " + watermarkEarliestWinLeftBoundary);
                }
            }
            logger.debug("returned result in watermark loop: " + result);
            return result;
        }
        
        // // when change the (wa, ws)
        // if (switchTriggered) {
        //     logger.debug("window combo switch trigger, finalize previous sliding window early");

        //     List<OUT> panesToAgg = new ArrayList<>();

        //     logger.debug("globalPaneResults in switchTriggered: " + globalPaneResults);
        //     Iterator<Map.Entry<Long, List<OUT>>> iter = globalPaneResults.entrySet().iterator();
        //     while (iter.hasNext()) {
        //         Map.Entry<Long, List<OUT>> entry = iter.next();
        //         long paneST = entry.getKey();
        //         boolean inValidWin = (earliestWinLeftBoundary != -1 && paneST >= earliestWinLeftBoundary && paneST < t.getTimestamp());
        //         if (inValidWin) {
        //             List<OUT> paneResult = entry.getValue();
        //             if (paneResult != null) {
        //                 panesToAgg.addAll(paneResult);
        //             }
        //             iter.remove();
        //         }
        //     }
        //     // globalPaneResults.entrySet().removeIf(entry -> {
        //     //     long paneST = entry.getKey();
        //     //     boolean inValidWin = (earliestWinLeftBoundary != -1 && paneST >= earliestWinLeftBoundary && paneST < t.getTimestamp());

        //     //     if (inValidWin) {
        //     //         List<OUT> paneResult = entry.getValue();
        //     //         if (paneResult != null) {
        //     //             panesToAgg.addAll(paneResult);
        //     //         }
        //     //         return true;
        //     //     }
        //     //     return false;
        //     // });

        //     List<OUT> shortSlidingWinResult = aggregateWindow.mergeSlidingWin(panesToAgg, earliestWinLeftBoundary, t.getStimulus());
        //     result.addAll(shortSlidingWinResult);

        //     globalPaneResults.clear();
        //     // tuplesChangeInMemory = 0;
        //     paneWindows.clear();
        //     paneTimeStampsMap.clear();
        //     switchTriggered = false;
        //     logger.debug("switchTriiggered has changed to: " + switchTriggered);
        //     earliestWinLeftBoundary = getEarliestWinStartTS(t.getTimestamp());
        //     watermarkEarliestWinLeftBoundary = earliestWinLeftBoundary;
        //     RestartPanePatternGenerator.ensurePaneTSInitialized(
        //         t.getStimulus(),
        //         earliestWinLeftBoundary,
        //         currentWA,
        //         currentWS, 
        //         paneTimeStampsMap);
        //     lastPaneStart = RestartPanePatternGenerator.getPaneST(
        //         t.getTimestamp(), 
        //         getEarliestWinStartTS(t.getTimestamp()), 
        //         currentWA, 
        //         currentWS, 
        //         paneTimeStampsMap);
        //     logger.debug("(in switchTriggered) lastPaneStart: " + lastPaneStart + ", watermarkEarliestWinLeftBoundary: " + watermarkEarliestWinLeftBoundary + ", earliestWinLwftBoundary: " + earliestWinLeftBoundary + " from tuple: " + t);
        //     logger.debug("returned finalized early/short window result: " + result);
        //     logger.warn("Triggered reconfiguration again at ts=" + t.getTimestamp());
        //     return result;
        // }
        
        // check timestamps are not decreasing
        checkIncreasingTimestamps(t);
        latestTimestamp = t.getTimestamp();
        // logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp);
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        logger.debug("slidingWinStart: " + slidingWinStart + ", slidingWinEnd: " + (slidingWinStart + currentWS));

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
            totalPaneWindows++;
            paneWindowsTotalMetric.record(1);
        }
        logger.debug("(adding the tuple) paneWindowsChange: " + paneWindowsChange + ", totalPaneWindows: " + totalPaneWindows);
        memoryChange -= paneWindows.get(k).getSizeInBytes();
        logger.debug("(before adding the tuple) memoryChange = " + memoryChange);
        paneWindows.get(k).add(t);
        memoryChange += paneWindows.get(k).getSizeInBytes(); // memory changes caused by adding the tuple
        totalMemory += paneWindows.get(k).getSizeInBytes();
        logger.debug("(after adding the tuple) memoryChange = " + memoryChange + ", totalMemory = " + totalMemory);
        tuplesChange++;
        totalTuples++;
        logger.debug("tuplesChange = " + tuplesChange + ", totalTuples = " + totalTuples);

        // lastPaneStart = paneStartTime;
        earliestWinLeftBoundary = slidingWinStart;
        logger.debug("lastPaneStart: " + lastPaneStart + ", earliestWinLeftBoundary: " + earliestWinLeftBoundary);

        // // remove the results ousides the cleanupThread
        // long cleanupThreshold = earliestWinLeftBoundary - currentWS;
        // if (cleanupThreshold >= 0 && cleanupThreshold > lastCleanupThreshold) {
        //     logger.debug("cleanupThreshold (" + cleanupThreshold + ") = earliestWinLeftBoundary (" + slidingWinStart + ") - currentWS (" + currentWS + ")" + ", lastCleanupThreshold (" + lastCleanupThreshold + ")");
        //     Iterator<Map.Entry<Long, List<OUT>>> iterToRemove = globalPaneResults.entrySet().iterator();
        //     while (iterToRemove.hasNext()) {
        //         Map.Entry<Long, List<OUT>> entry = iterToRemove.next();
        //         if (entry.getKey() <= cleanupThreshold) {
        //             iterToRemove.remove();
        //         }
        //     }   
        //     logger.debug("globalPaneResults after cleanup: " + globalPaneResults);
        //     lastCleanupThreshold = cleanupThreshold;
        // }

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        paneWindowsChangeMetric.record(paneWindowsChange);

        if (result.isEmpty()) {
            Thread.yield(); // temporarily release CPU to avoid idling
        }
        // logger.debug("final returned result: " + result);
        return result;
    }
}
