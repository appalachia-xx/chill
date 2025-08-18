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
import java.util.Queue;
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
// import util.RestartPanePatternGenerator;
// import util.PaneSizeGenerator;
import util.PaneCalculator;
import util.RestartPanePatternGenerator;
import util.WatermarkTuple;

@SuppressWarnings("unchecked")
public class RestartWoostAggregateWithPane<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private final ConcurrentHashMap<String, WoostTimeWindow<IN, OUT>> paneWindows = new ConcurrentHashMap<>();
    private final ConcurrentSkipListMap<Long, List<OUT>> globalPaneResults= new ConcurrentSkipListMap<>();

    private long earliestWinLeftBoundary = -1;
    private long watermarkEarliestLeftBoundary = -1;
    private long firstEventWinStart = -1; 
    private long lastPaneStart = -1;
    private long lastCleanupThreshold = -1;
    private Long pendingCleanupThreshold = null;

    private long totalMemory = 0;
    private long totalPaneWindows = 0;
    private long totalTuples = 0;

    private Metric throughputMetric;
    private Metric windowsChangeMetric;
    private Metric windowsTotalMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;
    private Metric maxEventTimeMetric;

    private volatile long currentWS;
    private volatile long currentWA;
    private volatile boolean switchTriggered = false;
    // private final PaneSizeGenerator paneSizeGenerator;
    private final PaneCalculator paneCalculator;
    private final boolean outOfOrder;

    public Logger logger = LogManager.getLogger();
    
    public RestartWoostAggregateWithPane(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow,
            boolean outOfOrder
            ) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor<IN>());
        this.aggregateWindow = aggregateWindow;
        this.currentWS = super.WS;
        this.currentWA = super.WA;
        // this.paneSizeGenerator = new PaneSizeGenerator(Collections.singletonList(currentWA), Collections.singletonList(currentWS));
        this.paneCalculator = new PaneCalculator(new long[]{currentWA}, new long[]{currentWS});
        this.outOfOrder = outOfOrder;
        
        // Metrics
        throughputMetric = LiebreContext.userMetrics().newCountPerSecondMetric("throughput", "rate");
        windowsChangeMetric = LiebreContext.userMetrics().newTotalCountMetric("windowsChange", "count");
        windowsTotalMetric = LiebreContext.userMetrics().newTotalCountMetric("windowsTotal", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count"); // global tuple counts
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");
        
        ChangeThreadLogger.log("Restart-init", this.currentWA, this.currentWS);
        logger.debug("initialized restartWoostAggregateWithPane with initial wa/ws: " + this.currentWA + "/" + this.currentWS);
    }

    public synchronized void setWindowParams(long ws, long wa) {
        this.currentWA = wa;
        this.currentWS = ws;
        this.switchTriggered = true;
        ChangeThreadLogger.log("Restart-setWindowParams", this.currentWA, this.currentWS);
        logger.debug("update wa/ws: " + this.currentWA + "/" + this.currentWS + ", switchTriggered has changed to " + this.switchTriggered);

        // clear old states
        paneWindows.clear(); // stop collecting tuples into old panes
        // paneTimeStampsMap.clear(); // clear old pane patterns
        logger.debug("clear states after switch: paneWindows");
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
        throughputMetric.enable();
        windowsChangeMetric.enable();
        windowsTotalMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        maxEventTimeMetric.enable();
    }

    @Override
    public void disable() {
        // paneSizeGenerator.logAvgMillsPerCall();
        paneCalculator.logAvgMillsPerCall();

        super.disable();
        throughputMetric.disable();
        windowsChangeMetric.disable();
        windowsTotalMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
        maxEventTimeMetric.disable();
    }

    // statistics updates
    long memoryChange;
    long tuplesChange;
    long windowsChange;

    public List<OUT> processTupleIn1(IN t) {
        throughputMetric.record(1);
        
        logger.debug("Entering processTupleIn1 () with tuple: " + t);
        // Prepare statistics vars
        memoryChange = 0;
        tuplesChange = 0;
        windowsChange = 0;

        // Create result
        List<OUT> result = new LinkedList<>();
        List<OUT> paneAggregatedResult = new LinkedList<>();
        Map<Long, List<OUT>> paneResultMap = new HashMap<>();

        // handle deferred cleanup if needed
        if (pendingCleanupThreshold != null && pendingCleanupThreshold > lastCleanupThreshold) {
            logger.debug("executing deferred pendingCleanupThreshold: " + pendingCleanupThreshold);
            Iterator<Map.Entry<Long, List<OUT>>> iterToRemove = globalPaneResults.entrySet().iterator();
            while (iterToRemove.hasNext()) {
                Map.Entry<Long, List<OUT>> entry = iterToRemove.next();
                if (entry.getKey() < earliestWinLeftBoundary) {
                    iterToRemove.remove();
                }
            }   
            logger.debug("globalPaneResults after cleanup: " + globalPaneResults);
            lastCleanupThreshold = pendingCleanupThreshold;
            pendingCleanupThreshold = null; // clear flag
        }

        if (!outOfOrder) {
            // check timestamps are not decreasing
            // logger.debug("sorted: " + !outOfOrder + ", checking the if the ts is decreasing");
            checkIncreasingTimestamps(t);
        } else if (outOfOrder) {
            // logger.debug("unsorted: " + outOfOrder + ", skipping checking if the ts is decreasing");
        }
        latestTimestamp = t.getTimestamp();
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        // logger.debug("slidingWinStart: " + slidingWinStart + ", slidingWinEnd: " + (slidingWinStart + currentWS));
        if (!(t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark())) {
            if (firstEventWinStart == -1) {
                firstEventWinStart = slidingWinStart; // get the slidingWinStart of the first event
                logger.debug("firstEventWinStart: " + firstEventWinStart);
            }
        }

        // long paneStartTime = paneSizeGenerator.getPaneSTsForWin(currentWA, currentWS, slidingWinStart, latestTimestamp);
        long paneStartTime = paneCalculator.getPaneStartRestart(currentWA, currentWS, latestTimestamp);

        // aggregate the panes
        if (lastPaneStart < paneStartTime) {
            List<String> keysToRemove = new ArrayList<>();
            for (Map.Entry<String, WoostTimeWindow<IN, OUT>> entry: paneWindows.entrySet()) {
                String key = entry.getKey();
                WoostTimeWindow<IN, OUT> pastPane = entry.getValue();
                // logger.debug("processing key: " + key + ", pane/window: " + pastPane);
                
                pastPane.setLatestStimulus(t.getStimulus());
                paneAggregatedResult.addAll(pastPane.getAggregatedResultPerKey(lastPaneStart, t.getStimulus()));

                tuplesChange -= pastPane.getNumberOfTuples();
                memoryChange -= pastPane.getSizeInBytes();
                // logger.debug("(before slideTo) tuplesChange = " + tuplesChange + ", memoryChange = " + memoryChange);
                pastPane.slideTo(paneStartTime);
                tuplesChange += pastPane.getNumberOfTuples();
                memoryChange += pastPane.getSizeInBytes();
                // logger.debug("(after slideTo) tuplesChange = " + tuplesChange + ", memoryChange = " + memoryChange);

                if (pastPane.isEmpty()) {
                    keysToRemove.add(key);
                    windowsChange--;
                }
                // logger.debug("keysToremove: " + keysToRemove + ", windowsChange: " + windowsChange);
                // logger.debug("windowsChange = " + windowsChange);
            }

            for (String k: keysToRemove) {
                paneWindows.remove(k);
            }

            if (!paneAggregatedResult.isEmpty()) {
                paneResultMap.put(lastPaneStart, new LinkedList<>(paneAggregatedResult));
            }
            
            logger.debug("result for the pane [" + lastPaneStart + "," + paneStartTime + "): " + paneResultMap);
            globalPaneResults.putAll(paneResultMap);
            // logger.debug("globalPaneResults: " + globalPaneResults);
            lastPaneStart = paneStartTime;
        }

        // watermark triggeres the sliding window to (merge the panes + return the results)
        if (t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark()) {
            long watermark = latestTimestamp;
            logger.debug("(" + currentWA + "," + currentWS + ") received watermark: " + watermark + ", watermarkEarliestBoundary: " + watermarkEarliestLeftBoundary);

            if (watermarkEarliestLeftBoundary == -1) {
                // watermarkEarliestLeftBoundary = slidingWinStart;
                watermarkEarliestLeftBoundary = (firstEventWinStart != -1) ? firstEventWinStart : getEarliestWinStartTS(watermark);
                // logger.debug("initialize the watermarkEaliestBoundary to " + watermarkEarliestLeftBoundary);
            }

            if (lastPaneStart != -1) {
                while (watermarkEarliestLeftBoundary + currentWS < watermark) {
                    List<OUT> panesInWin = new ArrayList<>();
    
                    for (Map.Entry<Long, List<OUT>> entry: globalPaneResults.entrySet()) {
                        long paneST = entry.getKey();
                        if (paneST >= watermarkEarliestLeftBoundary && paneST < (watermarkEarliestLeftBoundary + currentWS)) {
                            List<OUT> paneResult = entry.getValue();
                            if (paneResult != null) {
                                panesInWin.addAll(paneResult);
                            } 
                        }
                    }
    
                    List<OUT> finalSlidingWinResult = aggregateWindow.mergeSlidingWin(panesInWin, watermarkEarliestLeftBoundary, t.getStimulus());
                    // result = finalSlidingWinResult;
                    logger.debug("watermark " + watermark + " triggered finalSlidingWinResult [" + watermarkEarliestLeftBoundary + "," + (watermarkEarliestLeftBoundary + currentWS) + "): " + finalSlidingWinResult);
                    if (!finalSlidingWinResult.isEmpty()) {
                        result.addAll(finalSlidingWinResult);
                    } 
    
                    // only keep the #state of currentWS
                    long cleanupThreshold = lastPaneStart - currentWS;
                    if (cleanupThreshold >= 0 && cleanupThreshold > lastCleanupThreshold) {
                        logger.debug("deferring cleanupThreshold (" + cleanupThreshold + ") = lastOutputWinEnd (" + (watermarkEarliestLeftBoundary + currentWS) + ") - currentWS (" + currentWS + ")" + ", lastCleanupThreshold (" + lastCleanupThreshold + ")");
                        pendingCleanupThreshold = cleanupThreshold;
                    }
    
                    watermarkEarliestLeftBoundary += currentWA;
                }
            }
            logger.debug("returned result in watermark loop: " + result);
            return result;
        }

        // when changing the (wa,ws)
        if (switchTriggered) {
            logger.debug("windowCombo triggered swtich, finialize previous window only");
            
            List<OUT> panesToAgg = new ArrayList<>();

            logger.debug("globalPaneResults in switchTriggered: " + globalPaneResults);
            Iterator<Map.Entry<Long, List<OUT>>> iter = globalPaneResults.entrySet().iterator();
            while (iter.hasNext()) {
                Map.Entry<Long, List<OUT>> entry = iter.next();
                long paneST = entry.getKey();
                boolean inValidWin = (earliestWinLeftBoundary != -1 && paneST >= earliestWinLeftBoundary && paneST < t.getTimestamp());
                if (inValidWin) {
                    List<OUT> paneResult = entry.getValue();
                    if (paneResult != null) {
                        panesToAgg.addAll(paneResult);
                    }
                    iter.remove();
                }
            }
            // globalPaneResults.entrySet().removeIf(entry -> {
            //     long paneST = entry.getKey();
            //     boolean inValidWin = (earliestWinLeftBoundary != -1 && paneST >= earliestWinLeftBoundary && paneST < t.getTimestamp());

            //     if (inValidWin) {
            //         List<OUT> paneResult = entry.getValue();
            //         if (paneResult != null) {
            //             panesToAgg.addAll(paneResult);
            //         }
            //         return true;
            //     }
            //     return false;
            // });

            List<OUT> shortSlidingWinResult = aggregateWindow.mergeSlidingWin(panesToAgg, earliestWinLeftBoundary, t.getStimulus());
            result.addAll(shortSlidingWinResult);

            globalPaneResults.clear();
            // tuplesChangeInMemory = 0;
            paneWindows.clear();
            // paneTimeStampsMap.clear();
            switchTriggered = false;
            logger.debug("switchTriiggered has changed to: " + switchTriggered);
            earliestWinLeftBoundary = getEarliestWinStartTS(t.getTimestamp());
            watermarkEarliestLeftBoundary = earliestWinLeftBoundary;
            lastPaneStart = paneCalculator.getPaneStartRestart(currentWA, currentWS, t.getTimestamp());

            logger.debug("(in switchTriggered) lastPaneStart: " + lastPaneStart + ", watermarkEarliestLeftBoundary: " + watermarkEarliestLeftBoundary + ", earliestWinLwftBoundary: " + earliestWinLeftBoundary + " from tuple: " + t);
            logger.debug("returned finalized early/short window result: " + result);
            logger.warn("Triggered reconfiguration again at ts=" + t.getTimestamp());
            return result;
        }

        String k = keyExtractor.getKey(t);
        if (!paneWindows.containsKey(k)) {
            WoostTimeWindow<IN, OUT> newPane = aggregateWindow.woostFactory();
            newPane.setKey(k);
            newPane.setInstanceNumber(instance);
            newPane.setParallelismDegree(parallelismDegree);
            newPane.slideTo(paneStartTime);
            paneWindows.put(k, newPane);

            windowsChange++;
            totalPaneWindows++;
            windowsTotalMetric.record(1);
        }
        // logger.debug("(adding the tuple) windowsChange: " + windowsChange + ", totalPaneWindows: " + totalPaneWindows);
        memoryChange -= paneWindows.get(k).getSizeInBytes();
        // logger.debug("(before adding the tuple) memoryChange = " + memoryChange);
        paneWindows.get(k).add(t);
        memoryChange += paneWindows.get(k).getSizeInBytes(); // memory changes caused by adding the tuple
        totalMemory += paneWindows.get(k).getSizeInBytes();
        // logger.debug("(after adding the tuple) memoryChange = " + memoryChange + ", totalMemory = " + totalMemory);
        tuplesChange++;
        totalTuples++;
        // logger.debug("tuplesChange = " + tuplesChange + ", totalTuples = " + totalTuples);

        earliestWinLeftBoundary = slidingWinStart;

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        windowsChangeMetric.record(windowsChange);

        logger.debug("final returned result: " + result);
        return result;
    }
}
