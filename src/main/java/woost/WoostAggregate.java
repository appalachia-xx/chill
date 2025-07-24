package woost;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map.Entry;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@SuppressWarnings("unchecked")
public class WoostAggregate<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {
    public Logger logger = LogManager.getLogger();

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private HashMap<String, WoostTimeWindow<IN, OUT>> windows;
    private long earliestWinLeftBoundary = -1;

    private long totalMemory = 0;
    private long totalWindows = 0;
    private long totalTuples = 0;

    private Metric windowsMetric;
    private Metric windowsTotalMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;
    private Metric maxEventTimeMetric;

    public WoostAggregate(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow) 
            {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor());
        windows = new HashMap<>();
        this.aggregateWindow = aggregateWindow;
        windowsMetric = LiebreContext.userMetrics().newTotalCountMetric("windows", "count");
        windowsTotalMetric = LiebreContext.userMetrics().newTotalCountMetric("windowsTotal", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");

    }

    @Override
    public void enable() {
        super.enable();
        windowsMetric.enable();
        windowsTotalMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        maxEventTimeMetric.enable();
    }

    // disable all the metrics when the operator stops execution
    @Override
    public void disable() {
        super.disable();
        windowsMetric.disable();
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
        logger.debug("Entering processTupleIn1 () with tuple: " + t);
        // long startTime = System.nanoTime(); // starting execution time tracking
        // Prepare statistics vars
        memoryChange = 0;
        tuplesChange = 0;
        windowsChange = 0;

        List<OUT> result = new LinkedList<OUT>();

        checkIncreasingTimestamps(t);

        latestTimestamp = t.getTimestamp();
        // logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp);
        // the left boundary of the earliest time window that should be active for this tuple
        long tL = getEarliestWinStartTS(latestTimestamp);
        logger.debug("(" + WA + "," + WS + ") slidingWinStart: " + tL + ", slidingWinEnd: " + (tL + WS));

        while (earliestWinLeftBoundary != -1 && earliestWinLeftBoundary < tL && !windows.isEmpty()) {
            // iterate over all windows in 'windows'
            i1 = windows.entrySet().iterator();
            while (i1.hasNext()) {
                e1 = i1.next();
                String key = e1.getKey();
                logger.debug("processing key: " + key);
                // WoostTimeWindow<IN, OUT> windows = e1.getValue();
                logger.debug("processing windows: " + e1.getValue());
                // retrieve aggregated results from each active window
                e1.getValue().setLatestStimulus(t.getStimulus());
                OUT outT = e1.getValue().getAggregatedResult();
                // added to 'result' if a result is available
                if (outT != null) {
                    result.add(outT);
                    // logger.debug("result: " + result);
                }

                tuplesChange -= e1.getValue().getNumberOfTuples();
                memoryChange -= e1.getValue().getSizeInBytes();
                logger.debug("(before slideTo) tuplesChange = " + tuplesChange + ", memoryChange = " + memoryChange);
                e1.getValue().slideTo(earliestWinLeftBoundary + WA);
                tuplesChange += e1.getValue().getNumberOfTuples();
                memoryChange += e1.getValue().getSizeInBytes();
                logger.debug("(after slideTo) tuplesChange = " + tuplesChange + ", memoryChange = " + memoryChange);
                // if the window is empty after sliding, remove it from 'windows'
                if (e1.getValue().isEmpty()) {
                    i1.remove();
                    windowsChange--;
                    logger.debug("removed empty window for key: " + key);
                }
            }
            earliestWinLeftBoundary += WA;
            logger.debug("update earliestWinLeftBoundary to " + earliestWinLeftBoundary);
        }

        // if a window for the key doesn't exist, it creates one
        String k = keyExtractor.getKey(t);
        // logger.debug("extracted key: " + k);
        if (!windows.containsKey(k)) {
            wToAdd = aggregateWindow.woostFactory();
            wToAdd.setKey(k);
            wToAdd.setInstanceNumber(instance);
            wToAdd.setParallelismDegree(parallelismDegree);
            wToAdd.slideTo(tL);
            windows.put(k, wToAdd);

            windowsChange++;
            totalWindows++;
            windowsTotalMetric.record(1);
        }
        logger.debug("(adding the tuple) windowsChange = " + windowsChange + ", totalWindows = " + totalWindows);
        // substract the current memory usage of the window associated with key 'k' from the 'memoryChange'
        memoryChange -= windows.get(k).getSizeInBytes();
        logger.debug("(before adding the tuple) memoryChange = " + memoryChange);
        windows.get(k).add(t);
       // add the updated memroy usage of the window (after adding the tuple) back to the 'memoryChange' -- net memory change
        memoryChange += windows.get(k).getSizeInBytes();
        logger.debug("(after adding the tuple) memoryChange = " + memoryChange);
        tuplesChange++;
        totalTuples++;
        logger.debug("tuplesChange = " + tuplesChange + ", totalTuples = " + totalTuples);
        earliestWinLeftBoundary = tL;
        logger.debug("earlistWinLeftBoundary updates to: " + earliestWinLeftBoundary);

        // Update metrics
        maxEventTimeMetric.record(t.getTimestamp());
        memoryMetric.record(memoryChange);
        tuplesMetric.record(tuplesChange);
        windowsMetric.record(windowsChange);

        logger.debug("returned result: " + result);
        return result;
    }

}
