package woost;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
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

public class WoostAggregateWithCompression<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    // public static volatile long latestStimulus;

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private TreeMap<Long, Map<String, WoostTimeWindow<IN, OUT>>> uncompressedWins;
    private TreeMap<Long, Map<String, WoostTimeWindow<IN, OUT>>> compressedWins;

    private Metric windowsMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;

    // compression related
    private long compressionTimeThreshold;
    private Metric compressionsMetric;
    private Metric decompressionMetric;

    public WoostAggregateWithCompression(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow,
            long compressionTimeThreshold) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor());
        uncompressedWins = new TreeMap<>();
        this.aggregateWindow = aggregateWindow;
        this.compressionTimeThreshold = compressionTimeThreshold;
        windowsMetric = LiebreContext.userMetrics().newTotalCountMetric("windows", "count");
        tuplesMetric = LiebreContext.userMetrics().newTotalCountMetric("tuples", "count");
        memoryMetric = LiebreContext.userMetrics().newTotalCountMetric("memory", "size");

        // I am always creating the metrics, even if not used, so that each experiment
        // produces the same files
        compressionsMetric = LiebreContext.userMetrics().newCountPerSecondMetric("compressions", "count");
        decompressionMetric = LiebreContext.userMetrics().newCountPerSecondMetric("decompressions", "count");

    }

    @Override
    public void enable() {
        super.enable();
        windowsMetric.enable();
        tuplesMetric.enable();
        memoryMetric.enable();
        compressionsMetric.enable();
        decompressionMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        windowsMetric.disable();
        tuplesMetric.disable();
        memoryMetric.disable();
        compressionsMetric.disable();
        decompressionMetric.disable();
    }

    public List<OUT> processTupleIn1(IN t) {

        List<OUT> result = new LinkedList<OUT>();

        checkIncreasingTimestamps(t);

        latestTimestamp = t.getTimestamp();

        long tL = getEarliestWinStartTS(latestTimestamp);

        // Managing of stale windows
        boolean purgingNotDone = true;
        while (purgingNotDone && uncompressedWins.size() > 0) {

            long l = uncompressedWins.firstKey();

            if (l + WS <= latestTimestamp) {

                // Produce results for stale windows
                for (WoostTimeWindow<IN, OUT> w : uncompressedWins.get(l).values()) {

                    // Compression related
                    if (w.isCompressed()) {
                        w.decompress();
                        decompressionMetric.record(1);
                    }

                    w.setLatestStimulus(t.getStimulus());
                    OUT outT = w.getAggregatedResult();
                    if (outT != null) {
                        result.add(outT);
                    }
                }

                // Shift windows
                if (!uncompressedWins.containsKey(l + WA)) {
                    uncompressedWins.put(l + WA, new HashMap<>());
                }
                for (String s : uncompressedWins.get(l).keySet()) {

                    int winSizeBeforeSlide = uncompressedWins.get(l).get(s).getNumberOfTuples();
                    long winMemBeforeSlide = uncompressedWins.get(l).get(s).getSizeInBytes();

                    uncompressedWins.get(l).get(s).slideTo(l + WA);

                    int winSizeAfterSlide = uncompressedWins.get(l).get(s).getNumberOfTuples();
                    long winMemAfterSlide = uncompressedWins.get(l).get(s).getSizeInBytes();

                    tuplesMetric.record(-(winSizeBeforeSlide - winSizeAfterSlide));
                    memoryMetric.record(-(winMemBeforeSlide - winMemAfterSlide));

                    if (!uncompressedWins.get(l).get(s).isEmpty()) {
                        uncompressedWins.get(l + WA).put(s, uncompressedWins.get(l).get(s));
                    } else {
                        windowsMetric.record(-1);
                    }
                }

                uncompressedWins.remove(l);

            } else {
                purgingNotDone = false;
            }
        }

        String k = keyExtractor.getKey(t);

        // Add contribution of this tuple and update metrics
        WoostTimeWindow<IN, OUT> w = getWindow(tL, k);
       
        long winMemBeforeAdd = w.getSizeInBytes();

        w.add(t);

        tuplesMetric.record(1);
        memoryMetric.record(w.getSizeInBytes() - winMemBeforeAdd);

        // Compression related
        long l = uncompressedWins.firstKey();

        while (uncompressedWins.containsKey(l) && latestTimestamp - l >= compressionTimeThreshold) {

            // Produce results for stale windows
            for (WoostTimeWindow<IN, OUT> w : uncompressedWins.get(l).values()) {
                if (!w.isCompressed()) {
                    w.compress();
                    compressionsMetric.record(1);
                }
            }

            l += WA;

        }

        return result;
    }

    private WoostTimeWindow<IN, OUT> getWindow(long tL, String k) {
        WoostTimeWindow<IN, OUT> result = compressedWins.getOrDefault(tL, Collections.emptyMap()).getOrDefault(k, null);
        if (result != null) {
            long winMemBeforeDecompress = result.getSizeInBytes();
            result.decompress();
            memoryMetric.record(result.getSizeInBytes() - winMemBeforeDecompress);
            decompressionMetric.record(1);
            uncompressedWins.computeIfAbsent(tL, key -> new HashMap<>()).put(k, result);
            removeWinFromCompressed(tL, k);
        } else {
            result = uncompressedWins.computeIfAbsent(tL, k1 -> new HashMap<>())
                    .computeIfAbsent(k, k2 -> {windowsMetric.record(1); return aggregateWindow.woostFactory();});
        }
        return result;
    }

    private void removeWinFromCompressed(long tL, String k) {
        compressedWins.get(tL).remove(k);
        if (compressedWins.get(tL).isEmpty()) {
            compressedWins.remove(tL);
        }
    }

}
