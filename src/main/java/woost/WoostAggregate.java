package woost;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Map.Entry;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;
import util.WatermarkTuple;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import util.ChangeThreadLogger;

@SuppressWarnings("unchecked")
public class WoostAggregate<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {
    public Logger logger = LogManager.getLogger();

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private HashMap<String, WoostTimeWindow<IN, OUT>> windows;

    private long earliestWinLeftBoundary = -1;
    private long watermarkEarliestLeftBoundary = -1;
    private long firstEventWinStart = -1; 

    private long totalMemory = 0;
    private long totalWindows = 0;
    private long totalTuples = 0;

    private Metric throughputMetric;
    private Metric windowsChangeMetric;
    private Metric windowsTotalMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;
    private Metric maxEventTimeMetric;

    private volatile long currentWA;
    private volatile long currentWS;
    private volatile boolean switchTriggered = false;
    private final boolean outOfOrder;

    public WoostAggregate(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow,
            boolean outOfOrder) 
            {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor());
        windows = new HashMap<>();
        this.aggregateWindow = aggregateWindow;
        this.currentWA = super.WA;
        this.currentWS = super.WS;
        this.outOfOrder = outOfOrder;

        throughputMetric = LiebreContext.userMetrics().newCountPerSecondMetric("throughput", "rate");
        windowsChangeMetric = LiebreContext.userMetrics().newTotalCountMetric("windowsChange", "count");
        windowsTotalMetric = LiebreContext.userMetrics().newTotalCountMetric("windowsTotal", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");

        ChangeThreadLogger.log("SW-init", this.currentWA, this.currentWS);
        logger.debug("initialized WoostAggregate with initial wa/ws: " + this.currentWA + "/" + this.currentWS);
    }

    public synchronized void setWindowParams(long ws, long wa) {
        this.currentWA = wa;
        this.currentWS = ws;
        this.switchTriggered = true;
        ChangeThreadLogger.log("SW-setWindowParams", this.currentWA, this.currentWS);
        logger.debug("update wa/ws: " + this.currentWA + "/" + this.currentWS + ", switchTriggered has changed to " + this.switchTriggered);

        // clear old states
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
        super.disable();
        throughputMetric.disable();
        windowsChangeMetric.disable();
        windowsTotalMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
        maxEventTimeMetric.disable();
    }

    // Iterators, entries and wins
    Iterator<Entry<String, WoostTimeWindow<IN, OUT>>> i1;
    Entry<String, WoostTimeWindow<IN, OUT>> e1;
    WoostTimeWindow<IN, OUT> wToAdd;

    // Statistics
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

        List<OUT> result = new LinkedList<OUT>();
        
        if (!outOfOrder) {
            // check timestamps are not decreasing
            // logger.debug("sorted: " + !outOfOrder + ", checking the if the ts is decreasing");
            checkIncreasingTimestamps(t);
        } else if (outOfOrder) {
            // logger.debug("unsorted: " + outOfOrder + ", skipping checking if the ts is decreasing");
        }
        latestTimestamp = t.getTimestamp();
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        // logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp + ", slidingWinStart: " + slidingWinStart);
        if (!(t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark())) {
            if (firstEventWinStart == -1) {
                firstEventWinStart = slidingWinStart; // get the slidingWinStart of the first event
                logger.debug("firstEventWinStart: " + firstEventWinStart);
            }
        }

        if (t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark()) {
            long watermark = latestTimestamp;

            if (watermarkEarliestLeftBoundary == -1) {
                // watermarkEarliestLeftBoundary = slidingWinStart;
                watermarkEarliestLeftBoundary = (firstEventWinStart != -1) ? firstEventWinStart : getEarliestWinStartTS(watermark);
                logger.debug("initial watermarkEarliestLeftBounday: " + watermarkEarliestLeftBoundary);
            }

            while (watermarkEarliestLeftBoundary + currentWS < watermark) {
                i1 = windows.entrySet().iterator();
                while (i1.hasNext()) {
                    e1 = i1.next();
                    String key = e1.getKey();
                    WoostTimeWindow<IN, OUT> window = e1.getValue();
                    // logger.debug("processing key: " + key);
                    window.setLatestStimulus(t.getStimulus());
    
                    // OUT outT = window.getAggregatedResult();
                    OUT outT = window.getAggregatedResult(watermarkEarliestLeftBoundary, watermarkEarliestLeftBoundary + currentWS);
                    if (outT != null) {
                        result.add(outT);
                    }
                    
                    tuplesChange -= window.getNumberOfTuples();
                    memoryChange -= window.getSizeInBytes();
                    // logger.debug("(before slideTo) tupleChanges = " + tuplesChange + ", memoryChange = " + memoryChange);
                    window.slideTo(watermarkEarliestLeftBoundary + currentWA);
                    tuplesChange += window.getNumberOfTuples();
                    memoryChange += window.getSizeInBytes();
                    // logger.debug("(after slideTo) tuplesChange = " + tuplesChange + ", memoryChange = " + memoryChange);
                    
                    if (window.isEmpty()) {
                        i1.remove();
                        // logger.debug("remove keys: " + e1.getKey());
                        windowsChange--;
                    }
                    // logger.debug("windowsChange = " + windowsChange);
                }
                logger.debug("watermark " + watermark + " triggered window [" + watermarkEarliestLeftBoundary + "," + (watermarkEarliestLeftBoundary + currentWS) + "): ");
                watermarkEarliestLeftBoundary += currentWA;
            }
            logger.debug("returned result in watermark loop: " + result);
            return result;
        }

        // when changing the (wa,ws)
        if (switchTriggered) {
            logger.debug("windowCombo triggered swtich, finialize previous window only");

            // clear all old windows
            windows.clear();
            earliestWinLeftBoundary = getEarliestWinStartTS(t.getTimestamp());
            watermarkEarliestLeftBoundary = earliestWinLeftBoundary;
            firstEventWinStart = -1;

            switchTriggered = false;
            logger.debug("(in switchtriggered) cleared all state, watermarkEarliestLeftBoundary: " + watermarkEarliestLeftBoundary + ", earliestWinLeftBoundary: " + earliestWinLeftBoundary + " at tuple: " + t);
            logger.debug("Triggered reconfiguration again at ts=" + t.getTimestamp() + " from the tuple; " + t);
            return new LinkedList<>(); // do not emit result
        }

        String k = keyExtractor.getKey(t);
        // logger.debug("Extracted key: " + k);
        if (!windows.containsKey(k)) {
            wToAdd = aggregateWindow.woostFactory();
            wToAdd.setKey(k);
            wToAdd.setInstanceNumber(instance);
            wToAdd.setParallelismDegree(parallelismDegree);
            wToAdd.slideTo(slidingWinStart);
            windows.put(k, wToAdd);

            windowsChange++;
            totalWindows++;
            windowsTotalMetric.record(1);
        }

        // logger.debug("(adding the tuple) windowsChange: " + windowsChange + ", totalWindows: " + totalWindows);
        memoryChange -= windows.get(k).getSizeInBytes();
        // logger.debug("(before adding the tuple) memoryChange = " + memoryChange);
        windows.get(k).add(t);
        memoryChange += windows.get(k).getSizeInBytes();
        totalMemory += windows.get(k).getSizeInBytes();
        // logger.debug("(adter adding the tuple) memoryChange = " + memoryChange + ", totalMemory = " + totalMemory);
        tuplesChange++;
        totalTuples++;
        // logger.debug("tuplesChange = " + tuplesChange + ", totalTuples = " + totalTuples);
        
        earliestWinLeftBoundary = slidingWinStart;

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        windowsChangeMetric.record(windowsChange);

        // logger.debug("returned result: " + result);
        return result;
    }

}
