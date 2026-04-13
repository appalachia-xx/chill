package woost;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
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
import util.OperatorCostProfiler;
import util.PaneCalculator;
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
    private TimeMetric paneLengthMetric;
    private Metric panesActiveMetric;
    private Metric panesActivePerSecMetric;    

    private volatile long currentWS;
    private volatile long currentWA;
    private volatile long pendingWS;
    private volatile long pendingWA;
    private volatile boolean switchRequested = false;
    private volatile long requestSwitchWallclock = -1L; // the hard wallclock time the switch happens based on the interval
    private volatile long switchoverEventtime = -1L; // effective event time boundary for the switch (start of the next second)
    private volatile long maxObservedEventtime = -1L; // max event time that has been observed

    private volatile boolean convergenceTracking = false; // track the convergence of the switch
    private Long firstPaneStartAfterSwitch = -1L; // the first pane start after the switch
    private long switchAppliedWallclock = -1L; // the time when the actual switch applies

    private final PaneCalculator paneCalculator;
    private final boolean outOfOrder;
    private final boolean tsMills;

    // temp: time-related vars
    private long discardNS = 0;
    private long collectNS = 0;
    private long mergeNS = 0;
    private long pendingCleaupNS = 0;
    private long discardCount = 0;
    private long collectCount = 0;
    private long mergeCount = 0;
    private long pendingCleaupCount = 0;
    private long paneIterNS = 0;
    private long paneIterCount = 0;

    private long lastLogWallClock = 0L;
    private static final long logIntervalMS = 10000;


    public Logger logger = LogManager.getLogger();
    
    public RestartWoostAggregateWithPane(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow,
            boolean outOfOrder,
            boolean tsMills
            ) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor<IN>());
        this.aggregateWindow = aggregateWindow;
        this.currentWS = super.WS;
        this.currentWA = super.WA;
        this.paneCalculator = new PaneCalculator(new long[]{currentWA}, new long[]{currentWS});
        this.outOfOrder = outOfOrder;
        this.tsMills = tsMills;
        
        // Metrics
        throughputMetric = LiebreContext.userMetrics().newCountPerSecondMetric("throughput", "rate");
        windowsChangeMetric = LiebreContext.userMetrics().newTotalCountMetric("windowsChange", "count");
        windowsTotalMetric = LiebreContext.userMetrics().newTotalCountMetric("windowsTotal", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count"); // global tuple counts
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");
        paneLengthMetric = LiebreContext.userMetrics().newAverageTimeMetric("paneLength", "average");
        panesActiveMetric = LiebreContext.userMetrics().newTotalCountMetric("paneActive", "count");
        panesActivePerSecMetric = LiebreContext.userMetrics().newCountPerSecondMetric("panesActive", "rate");
        
        ChangeThreadLogger.log("Restart-init", this.currentWA, this.currentWS);
        logger.debug("initialized restartWoostAggregateWithPane with initial wa/ws: " + this.currentWA + "/" + this.currentWS);
    }

    public synchronized void requestSwitch(long ws, long wa) {
        this.pendingWA = wa;
        this.pendingWS = ws;
        this.requestSwitchWallclock = System.currentTimeMillis(); // t1
        this.switchRequested = true;

        long baseMaxObservedEventtime = (maxObservedEventtime >= 0) ? maxObservedEventtime : (this.latestTimestamp > 0 ? this.latestTimestamp : -1L);

        if (baseMaxObservedEventtime > 0) {
            if (tsMills) {
                this.switchoverEventtime = ((baseMaxObservedEventtime / 1000L) + 1) * 1000L;
            } else {
                this.switchoverEventtime = baseMaxObservedEventtime + 1;
            }
        } else {
            this.switchoverEventtime = -1L; // haven't seen the tuple yet -> wait for the first tuple/watermark before proceeding
        }

        ChangeThreadLogger.log("Restart-switchRequested, t1: " + this.requestSwitchWallclock + ", switchoverEventtime: " + switchoverEventtime, wa, ws);
        logger.debug("switch requested: target wa/ws: " + wa + "/" + ws + ", t1: " + requestSwitchWallclock + ", switchoverEventtime: " + switchoverEventtime);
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
        paneLengthMetric.enable();
        panesActiveMetric.enable();
        panesActivePerSecMetric.enable();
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
        paneLengthMetric.disable();
        panesActiveMetric.disable();
        panesActivePerSecMetric.disable();
    }

    // statistics updates
    long memoryChange;
    long tuplesChange;
    long windowsChange;

    public List<OUT> processTupleIn1(IN t) {
        throughputMetric.record(1);
        
        // logger.debug("Entering processTupleIn1 () with tuple: " + t);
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
            long t0 = System.nanoTime();

            // logger.debug("executing deferred pendingCleanupThreshold: " + pendingCleanupThreshold);
            Iterator<Map.Entry<Long, List<OUT>>> iterToRemove = globalPaneResults.entrySet().iterator();
            while (iterToRemove.hasNext()) {
                Map.Entry<Long, List<OUT>> entry = iterToRemove.next();
                if (entry.getKey() < pendingCleanupThreshold) {
                    iterToRemove.remove();
                }
            }   
            // logger.debug("globalPaneResults after cleanup: " + globalPaneResults);
            Map.Entry<Long, List<OUT>> first = globalPaneResults.firstEntry();
            Map.Entry<Long, List<OUT>> last = globalPaneResults.lastEntry();
            if (first == null || last == null) {
                logger.debug("globalPaneResults after cleanup is empty!");
            } else {
                logger.debug("globalPaneResults after cleanup, firstKey: " + first.getKey() + ", lastKey: " + last.getKey());
            }
            lastCleanupThreshold = pendingCleanupThreshold;
            pendingCleanupThreshold = null; // clear flag

            long t1 = System.nanoTime();
            pendingCleaupNS += (t1 - t0);
            pendingCleaupCount++;
        }

        if (!outOfOrder) {
            checkIncreasingTimestamps(t); // check timestamps are not decreasing
        }

        latestTimestamp = t.getTimestamp();
        if (!(t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark())) {
            if (latestTimestamp > maxObservedEventtime) {
                maxObservedEventtime = latestTimestamp;
                // logger.debug("maxObservedEventtime: " + maxObservedEventtime);
            }
        }
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);

        if (!(t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark())) {
            if (firstEventWinStart == -1) {
                firstEventWinStart = slidingWinStart; // get the slidingWinStart of the first event
                logger.debug("firstEventWinStart: " + firstEventWinStart);
            }
        }
        
        // process old (wa,ws) first before switching to new (wa,ws) 
        if (!(t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark()) && switchRequested && switchoverEventtime >= 0 && latestTimestamp >= switchoverEventtime) {
            // logger.debug("start processing for the old wa/ws: " + currentWA + "/" + currentWS + " before switch to the new wa/ws: " + pendingWA + "/" + pendingWS);
            // merge the panes within [earliestWinLeftBoundary, switoverEventtime)
            logger.debug("skip to process the old wa/ws: " + currentWA + "/" + currentWS + " before switching to the new wa/ws: " + pendingWA + "/" + pendingWS);
            switchApplied(t, switchoverEventtime, result);
            
            slidingWinStart = getEarliestWinStartTS(lastPaneStart); //get the new slidingWinStart for new (wa,ws)
            logger.debug("(in switch) slidingWinStart: " + slidingWinStart + ", short window result: " + result);
        }

        long paneStartTime = paneCalculator.getPaneStartRestart(currentWA, currentWS, latestTimestamp);
        // logger.debug("paneStartTime: " + paneStartTime + ", lastPaneStart: " + lastPaneStart);

        // aggregate the panes
        if (lastPaneStart < paneStartTime) {
            if (paneWindows.size() > 0) {
                panesActivePerSecMetric.record(paneWindows.size());
            }
            if (lastPaneStart >= 0) {
                long paneLength = paneStartTime - lastPaneStart;
                logger.debug("paneLength: " + paneLength);
                paneLengthMetric.record(paneLength);
            }
            List<String> keysToRemove = new ArrayList<>();

            long paneItert0 = System.nanoTime();

            for (Map.Entry<String, WoostTimeWindow<IN, OUT>> entry: paneWindows.entrySet()) {
                String key = entry.getKey();
                WoostTimeWindow<IN, OUT> pastPane = entry.getValue();
                // logger.debug("processing key: " + key + ", pane/window: " + pastPane);
                
                pastPane.setLatestStimulus(t.getStimulus());

                long paneAggregationStartNS = System.nanoTime();
                paneAggregatedResult.addAll(pastPane.getAggregatedResultPerKey(lastPaneStart, t.getStimulus()));
                long paneAggregationEndNS = System.nanoTime();
                OperatorCostProfiler.get().recordPaneAggregation(paneAggregationEndNS - paneAggregationStartNS);
                // logger.debug("OperatorCostProfiler.get().recordPaneAggregation: " + (paneAggregationEndNS - paneAggregationStartNS));
    
                tuplesChange -= pastPane.getNumberOfTuples();
                memoryChange -= pastPane.getSizeInBytes();
                pastPane.slideTo(paneStartTime);
                tuplesChange += pastPane.getNumberOfTuples();
                memoryChange += pastPane.getSizeInBytes();

                if (pastPane.isEmpty()) {
                    keysToRemove.add(key);
                    windowsChange--;
                    // logger.debug("(aggregated panes) windowsChange: " + windowsChange);
                }
            }

            long paneItert1 = System.nanoTime();
            paneIterNS += (paneItert1 - paneItert0);
            paneIterCount++;

            for (String k: keysToRemove) {
                long paneDeleteStartNS = System.nanoTime();
                paneWindows.remove(k);
                long paneDeleteEndNS = System.nanoTime();
                OperatorCostProfiler.get().recordPaneDelete(paneDeleteEndNS - paneDeleteStartNS);
                // logger.debug("OperatorCostProfiler.get().recordPaneDelete: " + (paneDeleteEndNS - paneDeleteStartNS));
            }

            panesActiveMetric.record(paneAggregatedResult.size());

            if (!paneAggregatedResult.isEmpty()) {
                paneResultMap.put(lastPaneStart, new LinkedList<>(paneAggregatedResult));
            }
            
            // logger.debug("result for the pane [" + lastPaneStart + "," + paneStartTime + "): " + paneResultMap);
            logger.debug("result for the pane [" + lastPaneStart + "," + paneStartTime + "):");
            globalPaneResults.putAll(paneResultMap);
            // convergence check
            if (convergenceTracking) {
                if (firstPaneStartAfterSwitch == null && !globalPaneResults.isEmpty()) {
                    // firstPaneStartAfterSwitch = globalPaneResults.firstKey();
                    firstPaneStartAfterSwitch = paneStartTime;
                    ChangeThreadLogger.log("Restart-convergeStart, firsPaneStartAfterSwitch: " + firstPaneStartAfterSwitch, currentWA, currentWS);
                    logger.debug("converge starts -- firsPaneStartAfterSwitch: " + firstPaneStartAfterSwitch);
                }
                // compare the pane's right bounday (paneStartTime) with the firsPaneStartAfterSwitch
                if (firstPaneStartAfterSwitch != null) {
                    long convergenceSpan = paneStartTime - firstPaneStartAfterSwitch;
                    if (convergenceSpan > currentWS) {
                        long convergenceTime = System.currentTimeMillis() - switchAppliedWallclock;
                        ChangeThreadLogger.log("Restart-converged, convergedTime: " + convergenceTime + ", firsPaneStartAfterSwitch: " + firstPaneStartAfterSwitch + ", paneEnd: " + paneStartTime, currentWA, currentWS);
                        logger.debug("converged -- convergedTime: " + convergenceTime  + ", firsPaneStartAfterSwitch: " + firstPaneStartAfterSwitch + ", paneEnd: " + paneStartTime);
                        // stop tracking, clear flag
                        convergenceTracking = false;
                        firstPaneStartAfterSwitch = null;
                        switchAppliedWallclock = -1L;
                    }
                }
            }
            // logger.debug("globalPaneResults: " + globalPaneResults);
            lastPaneStart = paneStartTime;
        }

        // watermark triggeres the sliding window to (merge the panes + return the results)
        if (outOfOrder && (t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark())) {
            long watermark = latestTimestamp;
            logger.debug("(" + currentWA + "," + currentWS + ") received watermark: " + watermark + ", watermarkEarliestBoundary: " + watermarkEarliestLeftBoundary);

            if (watermarkEarliestLeftBoundary == -1) {
                watermarkEarliestLeftBoundary = (firstEventWinStart != -1) ? firstEventWinStart : getEarliestWinStartTS(watermark);
                // logger.debug("initialize the watermarkEarliestBoundary to " + watermarkEarliestLeftBoundary);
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
                    
                    long paneMergeStartNS = System.nanoTime();
                    List<OUT> finalSlidingWinResult = aggregateWindow.mergeSlidingWin(panesInWin, watermarkEarliestLeftBoundary, t.getStimulus());
                    long paneMergeEndNS = System.nanoTime();
                    // OperatorCostProfiler.get().recordPaneMerge(paneMergeEndNS - paneMergeStartNS);
                    logger.debug("watermark " + watermark + " triggered finalSlidingWinResult [" + watermarkEarliestLeftBoundary + "," + (watermarkEarliestLeftBoundary + currentWS) + "): ");
                    
                    Map<String, Object> discardedInfo = discardPanes(watermarkEarliestLeftBoundary + currentWA);
                    int panesLeaveWins = (int) discardedInfo.get("discardedPanesCount");
                    List<Long> discardedPaneSTs = (List<Long>) discardedInfo.get("discardedPaneSTs");
                    logger.debug("panesLeaveWins: " + panesLeaveWins + ", discardedPaneSTs: " + discardedPaneSTs);
                    if (panesLeaveWins > 0) {
                        panesActiveMetric.record(-panesLeaveWins);
                    }

                    if (!finalSlidingWinResult.isEmpty()) {
                        result.addAll(finalSlidingWinResult);
                    } 
    
                    // only keep the #state of currentWS
                    long cleanupThreshold = (watermarkEarliestLeftBoundary + currentWS) - currentWS + currentWA;
                    if (cleanupThreshold >= 0 && cleanupThreshold > lastCleanupThreshold) {
                        logger.debug("deferring cleanupThreshold (" + cleanupThreshold + ") = lastOutputWinEnd (" + (watermarkEarliestLeftBoundary + currentWS) + ") - currentWS (" + currentWS + ") + currentWA (" + currentWA + "), lastCleanupThreshold (" + lastCleanupThreshold + ")");
                        pendingCleanupThreshold = cleanupThreshold;
                    }
    
                    watermarkEarliestLeftBoundary += currentWA;
                }
            }
            // permit switch (wa,ws) to apply on the watermark even if no new tuples
            if (switchRequested) {
                if (switchoverEventtime < 0) {
                    long baseMaxObservedEventtime = (maxObservedEventtime >= 0) ? maxObservedEventtime : (this.latestTimestamp > 0 ? this.latestTimestamp : -1L);
                    if (baseMaxObservedEventtime >= 0) {
                        switchoverEventtime = tsMills ? ((baseMaxObservedEventtime / 1000L) + 1) * 1000L : (baseMaxObservedEventtime + 1);
                    }
                }
                if (switchoverEventtime >= 0 && latestTimestamp >= switchoverEventtime) {
                    switchApplied(t, switchoverEventtime, result);
                    logger.debug("(in watermark loop) early/short window result: " + result);

                }
            }
            // logger.debug("(unsorted) returned result: " + result);
            return result;
        }

        // sorted: no watermark
        if (!outOfOrder && !(t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark())) {
            if (earliestWinLeftBoundary == -1) {
                earliestWinLeftBoundary = slidingWinStart;
            }

            // time-based window to output the results
            while (earliestWinLeftBoundary < slidingWinStart) {
                long collectt0 = System.nanoTime();

                List<OUT> panesInWin = new ArrayList<>();
                for (Map.Entry<Long, List<OUT>> entry : globalPaneResults.entrySet()) {
                    long paneST = entry.getKey();
                    if (paneST >= earliestWinLeftBoundary && paneST < (earliestWinLeftBoundary + currentWS)) {
                        List<OUT> paneResult = entry.getValue();
                        if (paneResult != null) {
                            panesInWin.addAll(paneResult);
                        }
                    }
                }

                long collectt1 = System.nanoTime();
                collectNS += (collectt1 - collectt0);
                collectCount++;

                long paneMergeStartNS = System.nanoTime();
                List<OUT> finalSlidingWinResult = aggregateWindow.mergeSlidingWin(panesInWin, earliestWinLeftBoundary, t.getStimulus());
                long paneMergeEndNS = System.nanoTime();
                // OperatorCostProfiler.get().recordPaneMerge(paneMergeEndNS - paneMergeStartNS);
                mergeNS += (paneMergeEndNS - paneMergeStartNS);
                mergeCount++;

                // logger.debug("(sorted) tuple-triggered finalSlidingWinResult [" + earliestWinLeftBoundary + "," + (earliestWinLeftBoundary + currentWS) + "): " + finalSlidingWinResult);
                logger.debug("(sorted) tuple-triggered finalSlidingWinResult [" + earliestWinLeftBoundary + "," + (earliestWinLeftBoundary + currentWS) + "): ");
                
                long discardt0 = System.nanoTime();

                Map<String, Object> discardedInfo = discardPanes(earliestWinLeftBoundary + currentWA);

                long discardt1 = System.nanoTime();
                discardNS += (discardt1 - discardt0);
                discardCount++;

                int panesLeaveWins = (int) discardedInfo.get("discardedPanesCount");
                List<Long> discardedPaneSTs = (List<Long>) discardedInfo.get("discardedPaneSTs");
                logger.debug("panesLeaveWins: " + panesLeaveWins + ", discardedPaneSTs: " + discardedPaneSTs);
                if (panesLeaveWins > 0) {
                    panesActiveMetric.record(-panesLeaveWins);
                }

                if (!finalSlidingWinResult.isEmpty()) {
                    result.addAll(finalSlidingWinResult);
                }

                long cleanupThreshold = lastPaneStart - currentWS + currentWA;
                if (cleanupThreshold >= 0 && cleanupThreshold > lastCleanupThreshold) {
                    logger.debug("(sorted) deferring cleanupThreshold (" + cleanupThreshold + ") = lastPaneStart (" + lastPaneStart + ") - currentWS (" + currentWS + ") + currentWA (" + currentWA + "), lastCleanupThreshold (" + lastCleanupThreshold + ")");
                    logger.debug("deferring cleanupThreshold (" + cleanupThreshold + ") = lastOutputWinEnd (" + (watermarkEarliestLeftBoundary + currentWS) + ") - currentWS (" + currentWS + ") + currentWA (" + currentWA + "), lastCleanupThreshold (" + lastCleanupThreshold + ")");
                    pendingCleanupThreshold = cleanupThreshold;
                }

                earliestWinLeftBoundary += currentWA;
            }
            // logger.debug("(sorted) returned result: " + result);
        }

        String k = keyExtractor.getKey(t);
        if (!paneWindows.containsKey(k)) {
            long paneCreationStartNS = System.nanoTime();

            WoostTimeWindow<IN, OUT> newPane = aggregateWindow.woostFactory();
            newPane.setKey(k);
            newPane.setInstanceNumber(instance);
            newPane.setParallelismDegree(parallelismDegree);
            newPane.slideTo(paneStartTime);
            paneWindows.put(k, newPane);
            
            long paneCreationEndNS = System.nanoTime();
            OperatorCostProfiler.get().recordPaneCreation(paneCreationEndNS - paneCreationStartNS);
            // logger.debug("OperatorCostProfiler.get().recordPaneCreation: " + (paneCreationEndNS - paneCreationStartNS));

            windowsChange++;
            totalPaneWindows++;
            windowsTotalMetric.record(1);
        }
        // logger.debug("(adding the tuple) windowsChange: " + windowsChange);

        memoryChange -= paneWindows.get(k).getSizeInBytes();

        long paneUpdateStartNS = System.nanoTime();
        paneWindows.get(k).add(t);
        long paneUpdateEndNS = System.nanoTime();
        OperatorCostProfiler.get().recordPaneUpdate(paneUpdateEndNS - paneUpdateStartNS);
        // logger.debug("OperatorCostProfiler.get().recordPaneUpdate: " + (paneUpdateEndNS - paneUpdateStartNS));

        memoryChange += paneWindows.get(k).getSizeInBytes(); // memory changes caused by adding the tuple
        totalMemory += paneWindows.get(k).getSizeInBytes();
        tuplesChange++;
        totalTuples++;

        earliestWinLeftBoundary = slidingWinStart;

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        windowsChangeMetric.record(windowsChange);

        // logger.debug("final returned result: " + result);
        logTime();
        return result;
    }

    private void switchApplied(IN t, long switchoverEventtime, List<OUT> shortWinResult) {
        // List<OUT> panesToAgg = new ArrayList<>();
        // Iterator<Map.Entry<Long, List<OUT>>> it = globalPaneResults.entrySet().iterator();
        // while(it.hasNext()) {
        //     Map.Entry<Long, List<OUT>> entry = it.next();
        //     long paneST = entry.getKey();
        //     if (earliestWinLeftBoundary != -1 && paneST >= earliestWinLeftBoundary && paneST < switchoverEventtime) {
        //         logger.debug("collect the result in switchApplied for paneST: " + paneST + ", earliestWinLeftBoundary: " + earliestWinLeftBoundary);
        //         List<OUT> paneResult = entry.getValue();
        //         if (paneResult != null) {
        //             panesToAgg.addAll(paneResult);
        //         }
        //         it.remove();
        //     }
        // }
        // List<OUT> shortWin = aggregateWindow.mergeSlidingWin(panesToAgg, earliestWinLeftBoundary, t.getStimulus());
        // if (!shortWin.isEmpty()) {
        //     shortWinResult.addAll(shortWin);
        // }

        // // switch (wa,ws) and align to the switchoverEventtime
        // windowsChange -= paneWindows.size(); // substract #old panes when switch happens
        // // // logger.debug("(in switch) windowsChange: " + windowsChange + ", clear paneWindows.size: " + paneWindows.size());
        // // globalPaneResults.clear(); // clear old pane results for restart 
        // // paneWindows.clear(); // clear old panes for restart
        currentWA = pendingWA;
        currentWS = pendingWS;

        earliestWinLeftBoundary = getEarliestWinStartTS(switchoverEventtime);
        if (outOfOrder) {
            watermarkEarliestLeftBoundary = earliestWinLeftBoundary;
        }
        lastPaneStart = paneCalculator.getPaneStartRestart(currentWA, currentWS, switchoverEventtime);
        logger.debug("switchoverEventtime: " + switchoverEventtime + ", lastPaneStart: " + lastPaneStart + ", earliestWinLwftBoundary: " + earliestWinLeftBoundary + " from tuple: " + t);

        // new (wa,ws) has taken effect
        long reconfigurationt2 = System.currentTimeMillis();
        long reconfigurationTime = reconfigurationt2 - requestSwitchWallclock;
        ChangeThreadLogger.log("Restart-switchApplied, reconfigurationt2: " + reconfigurationt2 + ", reconfiguration time: " + reconfigurationTime + ", switchoverEventtime: " + switchoverEventtime, pendingWA, pendingWS);
        logger.debug("switch applied with wa/ws: " + currentWA + "/" + currentWS + ", reconfiguration2: " + reconfigurationt2 + ", reconfiguration time: " + reconfigurationTime + ", switchoverEventtime: " + switchoverEventtime + ", from tuple: " + t);

        // try{
        //     panesActiveMetric.reset();
        //     panesActivePerSecMetric.reset();
        // } catch (UnsupportedOperationException e) {}

        switchAppliedWallclock = reconfigurationt2;
        convergenceTracking = true;
        firstPaneStartAfterSwitch = null;

        // clear the flag
        switchRequested = false;
        requestSwitchWallclock = -1L;
        switchoverEventtime = -1L;
    }

    private Map<String, Object> discardPanes(long endExclusive) {
        List<Long> discardedPaneSTs = new ArrayList<>();
        int discardedPanesCount = 0;
        logger.debug("endExclusive (discard panes earlier than): " + endExclusive);
        for (Map.Entry<Long, List<OUT>> e : globalPaneResults.headMap(endExclusive, false).entrySet()) {
            Long discardedPaneST = e.getKey();
            discardedPaneSTs.add(discardedPaneST);
            List<OUT> discardedPaneResults = e.getValue();
            if (discardedPaneResults != null) {
                discardedPanesCount += discardedPaneResults.size(); // each OUT is a pane × key
            }
            globalPaneResults.remove(discardedPaneST);
            // logger.debug("removed paneSTs: " + discardedPaneST);
        }

        Map<String, Object> discrdedInfo = new HashMap<>();
        discrdedInfo.put("discardedPaneSTs", discardedPaneSTs);
        discrdedInfo.put("discardedPanesCount", discardedPanesCount);
        return discrdedInfo;
    }

    // temp: time-related method
    private void logTime() {
        long now = System.currentTimeMillis();
        if (lastLogWallClock == 0L) lastLogWallClock = now;
        if (now - lastLogWallClock < logIntervalMS) return;

        long discardAvg = (discardCount == 0) ? 0 : (discardNS / discardCount);
        long collectAvg = (collectCount == 0) ? 0 : (collectNS / collectCount);
        long mergeAvg = (mergeCount == 0) ? 0 : (mergeNS / mergeCount);
        long cleanupAvg = (pendingCleaupCount == 0) ? 0 : (pendingCleaupNS / pendingCleaupCount);
        long paneIterAvg = (paneIterCount == 0) ? 0 : (paneIterNS / paneIterCount);

        logger.debug("[time consuming (us)] discardAvg: " + discardAvg / 1000 + 
                    ", collectAvg; " + collectAvg / 1000 + 
                    ", mergeAvg: " + mergeAvg / 1000 + 
                    ", cleanupAvg: " + cleanupAvg / 1000 + 
                    ", paneIterAvg: " + paneIterAvg / 1000);
        // reset
        discardNS = collectNS = mergeNS = pendingCleaupNS = paneIterNS = 0;
        discardCount = collectCount = mergeCount = pendingCleaupCount = paneIterCount = 0;
        lastLogWallClock = now;
    }

}
