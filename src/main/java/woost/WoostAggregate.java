package woost;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.TreeMap;

import common.metrics.Metric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import component.operator.in1.aggregate.TimeSWAggregate;
import component.operator.in1.aggregate.TimeWindowAddRemove;
import component.operator.in1.aggregate.TimeWindowAddRemoveWrapper;
import component.operator.in1.aggregate.TimeWindowAddSlide;
import query.LiebreContext;

public class WoostAggregate<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    public static volatile long latestStimulus;

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private TreeMap<Long, HashMap<String, WoostTimeWindow<IN, OUT>>> windows;

    private Metric windowsMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;

    // compression related
    private boolean compressionActive;
    private long compressionTimeThreshold;
    private Metric compressionsMetric;
    private Metric decompressionMetric;

    public WoostAggregate(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow,
            boolean compressionActive,
            long compressionTimeThreshold) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor());
        windows = new TreeMap<>();
        this.aggregateWindow = aggregateWindow;
        this.compressionActive = compressionActive;
        this.compressionTimeThreshold = compressionTimeThreshold;
        windowsMetric = LiebreContext.userMetrics().newTotalCountMetric("windows", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");
    }

    public WoostAggregate(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow) {
        this(id,instance,parallelismDegree,windowSize,windowSlide,aggregateWindow,false,Long.MAX_VALUE);
    }

    @Override
    public void enable() {
        super.enable();
        windowsMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        windowsMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
    }

    public List<OUT> processTupleIn1(IN t) {

        latestStimulus = t.getStimulus();

        List<OUT> result = new LinkedList<OUT>();

        checkIncreasingTimestamps(t);

        latestTimestamp = t.getTimestamp();

        long earliestWinStartTSforT = getEarliestWinStartTS(latestTimestamp);

        // Managing of stale windows
        boolean purgingNotDone = true;
        while (purgingNotDone && windows.size() > 0) {

            long earliestWinStartTS = windows.firstKey();

            if (earliestWinStartTS + WS <= latestTimestamp) {

                // Produce results for stale windows
                for (TimeWindowAddSlide<IN, OUT> w : windows.get(earliestWinStartTS).values()) {
                    OUT outT = w.getAggregatedResult();
                    if (outT != null) {
                        result.add(outT);
                    }
                }

                // Shift windows
                if (!windows.containsKey(earliestWinStartTS + WA)) {
                    windows.put(earliestWinStartTS + WA, new HashMap<>());
                }
                for (String s : windows.get(earliestWinStartTS).keySet()) {
                    
                    int winSizeBeforeSlide = windows.get(earliestWinStartTS).get(s).getNumberOfTuples();
                    long winMemBeforeSlide = windows.get(earliestWinStartTS).get(s).getSizeInBytes();
                    
                    windows.get(earliestWinStartTS).get(s).slideTo(earliestWinStartTS + WA);
                    
                    int winSizeAfterSlide = windows.get(earliestWinStartTS).get(s).getNumberOfTuples();
                    long winMemAfterSlide = windows.get(earliestWinStartTS).get(s).getSizeInBytes();

                    tuplesMetric.record(-(winSizeBeforeSlide-winSizeAfterSlide));
                    memoryMetric.record(-(winMemBeforeSlide-winMemAfterSlide));
                    
                    if (!windows.get(earliestWinStartTS).get(s).isEmpty()) {
                        windows.get(earliestWinStartTS + WA).put(s, windows.get(earliestWinStartTS).get(s));
                    } else {
                        windowsMetric.record(-1);
                    }
                }
                
                windows.remove(earliestWinStartTS);

            } else {
                purgingNotDone = false;
            }
        }

        // Add contribution of this tuple
        if (!windows.containsKey(earliestWinStartTSforT)) {
            windows.put(earliestWinStartTSforT, new HashMap<>());
        }
        if (!windows.get(earliestWinStartTSforT).containsKey(keyExtractor.getKey(t))) {
            windows.get(earliestWinStartTSforT).put(keyExtractor.getKey(t), aggregateWindow.woostFactory());
            windows.get(earliestWinStartTSforT).get(keyExtractor.getKey(t)).setKey(keyExtractor.getKey(t));
            windows.get(earliestWinStartTSforT).get(keyExtractor.getKey(t)).setInstanceNumber(instance);
            windows.get(earliestWinStartTSforT).get(keyExtractor.getKey(t)).setParallelismDegree(parallelismDegree);
            windows.get(earliestWinStartTSforT).get(keyExtractor.getKey(t)).slideTo(earliestWinStartTSforT);
            windowsMetric.record(1);
        }

        long winMemBeforeAdd = windows.get(earliestWinStartTSforT).get(keyExtractor.getKey(t)).getSizeInBytes();

        windows.get(earliestWinStartTSforT).get(keyExtractor.getKey(t)).add(t);
        
        long winMemAfterAdd = windows.get(earliestWinStartTSforT).get(keyExtractor.getKey(t)).getSizeInBytes();
        
        tuplesMetric.record(1);
        memoryMetric.record(winMemAfterAdd-winMemBeforeAdd);

        return result;
    }

}
