package woost;

import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.TreeMap;
import java.util.Map.Entry;

import common.metrics.Metric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

public class WoostAggregate<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private HashMap<String, WoostTimeWindow<IN, OUT>> windows;
    private long earliestWinLeftBoundary = -1;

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
        windows = new HashMap<>();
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
        // boolean purgingNotDone = true;
        while (earliestWinLeftBoundary != -1 && earliestWinLeftBoundary < tL && !windows.isEmpty()) {

            Iterator<Entry<String, WoostTimeWindow<IN, OUT>>> iterator = windows.entrySet().iterator();
            while (iterator.hasNext()) {
                Entry<String, WoostTimeWindow<IN, OUT>> e = iterator.next();

                // long l = windows.firstKey();

                // if (l + WS <= latestTimestamp) {

                // Produce results for stale windows
                // for (Entry<String, WoostTimeWindow<IN, OUT>> e : windows.entrySet()) {

                e.getValue().setLatestStimulus(t.getStimulus());
                OUT outT = e.getValue().getAggregatedResult();
                if (outT != null) {
                    result.add(outT);
                }
                // }

                // // // Shift windows
                // // if (!windows.containsKey(l + WA)) {
                // // windows.put(l + WA, new HashMap<>());
                // // }
                // for (String s : windows.get(l).keySet()) {

                int winSizeBeforeSlide = e.getValue().getNumberOfTuples();
                long winMemBeforeSlide = e.getValue().getSizeInBytes();

                e.getValue().slideTo(earliestWinLeftBoundary + WA);

                int winSizeAfterSlide = e.getValue().getNumberOfTuples();
                long winMemAfterSlide = e.getValue().getSizeInBytes();

                tuplesMetric.record(-(winSizeBeforeSlide - winSizeAfterSlide));
                memoryMetric.record(-(winMemBeforeSlide - winMemAfterSlide));

                if (e.getValue().isEmpty()) {
                    iterator.remove();
                }
            }

            // windows.remove(l);

            // } else {
            // purgingNotDone = false;
            // // Recording a 0 on purpose to force the logging of data
            // compressionsMetric.record(0);
            // decompressionMetric.record(0);
            // }

            earliestWinLeftBoundary += WA;
        }

        String k = keyExtractor.getKey(t);

        // // Add contribution of this tuple
        // if (!windows.containsKey(tL)) {
        // windows.put(tL, new HashMap<>());
        // }
        if (!windows.containsKey(k)) {
            windows.put(k, aggregateWindow.woostFactory());
            windows.get(k).setKey(k);
            windows.get(k).setInstanceNumber(instance);
            windows.get(k).setParallelismDegree(parallelismDegree);
            windows.get(k).slideTo(tL);
            windowsMetric.record(1);
        }

        long winMemBeforeAdd = windows.get(k).getSizeInBytes();

        windows.get(k).add(t);

        long winMemAfterAdd = windows.get(k).getSizeInBytes();

        tuplesMetric.record(1);
        memoryMetric.record(winMemAfterAdd - winMemBeforeAdd);

        maxEventTimeMetric.record(t.getTimestamp());

        if (windows.size() > 1) {
            throw new RuntimeException("compressed win size > 1");
        }

        return result;
    }

}
