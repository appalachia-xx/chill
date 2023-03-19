package woost;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.TreeMap;

import common.metrics.Metric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

public class WoostAggregate<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    // public static volatile long latestStimulus;

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private TreeMap<Long, HashMap<String, WoostTimeWindow<IN, OUT>>> windows;

    private Metric windowsMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;

    // compression related
    private Metric compressionsMetric;
    private Metric decompressionMetric;

    private Metric maxEventTimeMetric;

    public WoostAggregate(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor());
        windows = new TreeMap<>();
        this.aggregateWindow = aggregateWindow;
        windowsMetric = LiebreContext.userMetrics().newTotalCountMetric("windows", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");

        // I am always creating the metrics, even if not used, so that each experiment
        // produces the same files
        compressionsMetric = LiebreContext.userMetrics().newCountPerSecondMetric("compressions", "count");
        decompressionMetric = LiebreContext.userMetrics().newCountPerSecondMetric("decompressions", "count");

        maxEventTimeMetric = LiebreContext.userMetrics().newTotalMaxMetric("eventtime", "max");

    }

    @Override
    public void enable() {
        super.enable();
        windowsMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        compressionsMetric.enable();
        decompressionMetric.enable();
        maxEventTimeMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        windowsMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
        compressionsMetric.disable();
        decompressionMetric.disable();
        maxEventTimeMetric.disable();
    }

    public List<OUT> processTupleIn1(IN t) {

        // latestStimulus = t.getStimulus();

        List<OUT> result = new LinkedList<OUT>();

        checkIncreasingTimestamps(t);

        latestTimestamp = t.getTimestamp();

        long tL = getEarliestWinStartTS(latestTimestamp);

        // Managing of stale windows
        boolean purgingNotDone = true;
        while (purgingNotDone && windows.size() > 0) {

            long l = windows.firstKey();

            if (l + WS <= latestTimestamp) {

                // Produce results for stale windows
                for (WoostTimeWindow<IN, OUT> w : windows.get(l).values()) {

                    w.setLatestStimulus(t.getStimulus());
                    OUT outT = w.getAggregatedResult();
                    if (outT != null) {
                        result.add(outT);
                    }
                }

                // Shift windows
                if (!windows.containsKey(l + WA)) {
                    windows.put(l + WA, new HashMap<>());
                }
                for (String s : windows.get(l).keySet()) {

                    int winSizeBeforeSlide = windows.get(l).get(s).getNumberOfTuples();
                    long winMemBeforeSlide = windows.get(l).get(s).getSizeInBytes();

                    windows.get(l).get(s).slideTo(l + WA);

                    int winSizeAfterSlide = windows.get(l).get(s).getNumberOfTuples();
                    long winMemAfterSlide = windows.get(l).get(s).getSizeInBytes();

                    tuplesMetric.record(-(winSizeBeforeSlide - winSizeAfterSlide));
                    memoryMetric.record(-(winMemBeforeSlide - winMemAfterSlide));

                    if (!windows.get(l).get(s).isEmpty()) {
                        windows.get(l + WA).put(s, windows.get(l).get(s));
                    } else {
                        windowsMetric.record(-1);
                    }
                }

                windows.remove(l);

            } else {
                purgingNotDone = false;
                // Recording a 0 on purpose to force the logging of data
                compressionsMetric.record(0);
                decompressionMetric.record(0);
            }
        }

        String k = keyExtractor.getKey(t);

        // Add contribution of this tuple
        if (!windows.containsKey(tL)) {
            windows.put(tL, new HashMap<>());
        }
        if (!windows.get(tL).containsKey(k)) {
            windows.get(tL).put(k, aggregateWindow.woostFactory());
            windows.get(tL).get(k).setKey(k);
            windows.get(tL).get(k).setInstanceNumber(instance);
            windows.get(tL).get(k).setParallelismDegree(parallelismDegree);
            windows.get(tL).get(k).slideTo(tL);
            windowsMetric.record(1);
        }

        long winMemBeforeAdd = windows.get(tL).get(k).getSizeInBytes();

        windows.get(tL).get(k).add(t);

        long winMemAfterAdd = windows.get(tL).get(k).getSizeInBytes();

        tuplesMetric.record(1);
        memoryMetric.record(winMemAfterAdd - winMemBeforeAdd);

        maxEventTimeMetric.record(t.getTimestamp());

        return result;
    }

}
