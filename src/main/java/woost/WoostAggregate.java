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
import util.WatermarkTuple;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

@SuppressWarnings("unchecked")
public class WoostAggregate<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {
    public Logger logger = LogManager.getLogger();

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private HashMap<String, WoostTimeWindow<IN, OUT>> windows;
    private long earliestWinLeftBoundary = -1;
    private long watermarkEarliestWinLeftBoundary = -1;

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
        // Prepare statistics vars
        memoryChange = 0;
        tuplesChange = 0;
        windowsChange = 0;

        List<OUT> result = new LinkedList<OUT>();

        checkIncreasingTimestamps(t);

        latestTimestamp = t.getTimestamp();
        long slidingWinStart = getEarliestWinStartTS(latestTimestamp);
        logger.debug("tuple's TS/latesetTimeStamp: " + latestTimestamp + ", slidingWinStart: " + slidingWinStart);

        // watermark triggers the sliding window aggregation
        if (t instanceof WatermarkTuple && ((WatermarkTuple) t).isWatermark()) {
            long watermark = t.getTimestamp();
            logger.debug("(" + WA + "," + WS + ") received watermark: " + watermark + ", watermarkEarliestBoundary: " + watermarkEarliestWinLeftBoundary);

            if (watermarkEarliestWinLeftBoundary == -1) {
                watermarkEarliestWinLeftBoundary = getEarliestWinStartTS(watermark);
                logger.debug("initilize the watermarkEarliestBoundary to " + watermarkEarliestWinLeftBoundary);
            }
            while ((watermarkEarliestWinLeftBoundary + WS < watermark) && !windows.isEmpty()) {
                // iterate over all windows in 'windows'
                i1 = windows.entrySet().iterator();
                while (i1.hasNext()) {
                    e1 = i1.next();
                    String key = e1.getKey();
                    logger.debug("processing key: " + key);
                    WoostTimeWindow<IN, OUT> windows = e1.getValue();
                    logger.debug("processing windows: " + windows);
                    // retrieve aggregated results from each active window
                    e1.getValue().setLatestStimulus(t.getStimulus());
                    List<OUT> outList = e1.getValue().getAggregatedResultPerKey(watermarkEarliestWinLeftBoundary, t.getStimulus());
                    result.addAll(outList);
                    // logger.debug("result: " + result);
    
                    // remove tuples and memory usage of the old window before sliding
                    tuplesChange -= e1.getValue().getNumberOfTuples();
                    memoryChange -= e1.getValue().getSizeInBytes();
                    // mmoving the window forward by WA
                    e1.getValue().slideTo(watermarkEarliestWinLeftBoundary + WA);
                    // updates memory and tuple count after sliding
                    tuplesChange += e1.getValue().getNumberOfTuples();
                    memoryChange += e1.getValue().getSizeInBytes();
                    // if the window is empty after sliding, remove it from 'windows'
                    if (e1.getValue().isEmpty()) {
                        i1.remove();
                        logger.debug("remove keys: " + e1.getKey());
                        windowsChange--;
                    }
                }
                logger.debug("watermark " + watermark + " triggered window [" + watermarkEarliestWinLeftBoundary + "," + (watermarkEarliestWinLeftBoundary + WS) + "): " + result);
                watermarkEarliestWinLeftBoundary += WA;
                logger.debug("update watermarkEarliestBoundary to " + watermarkEarliestWinLeftBoundary);
            }
            logger.debug("returned result in watermark loop: " + result);
            return result;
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
            windowsTotalMetric.record(1);
        }
        // substract the current memory usage of the window associated with key 'k' from the 'memoryChange'
        memoryChange -= windows.get(k).getSizeInBytes();

        windows.get(k).add(t);
       // add the updated memroy usage of the window (after adding the tuple) back to the 'memoryChange' -- net memory change
        memoryChange += windows.get(k).getSizeInBytes();
        tuplesChange++;
        
        earliestWinLeftBoundary = slidingWinStart;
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
