package woost;

import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Map.Entry;

import common.metrics.Metric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

public class WoostAggregateWithCompression<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private TreeMap<Long, Map<String, WoostTimeWindow<IN, OUT>>> uncompressedWins;
    private TreeMap<Long, Map<String, WoostTimeWindow<IN, OUT>>> compressedWins;

    private Metric windowsMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;

    private long compressionTimeThreshold;
    private Metric compressionsMetric;
    private Metric decompressionMetric;

    private Metric maxEventTimeMetric;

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
        compressedWins = new TreeMap<>();
        this.aggregateWindow = aggregateWindow;
        this.compressionTimeThreshold = compressionTimeThreshold;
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

        // Create result
        List<OUT> result = new LinkedList<OUT>();

        // Check timestamps are not decreasing
        checkIncreasingTimestamps(t);

        // Extract tuple info
        latestTimestamp = t.getTimestamp();
        long tL = getEarliestWinStartTS(latestTimestamp);
        String k = keyExtractor.getKey(t);

        // Produce results (if any)
        // Find minimum timestamp for both uncompressed and compressed
        long earliestTsUncompressed = uncompressedWins.isEmpty() ? Long.MAX_VALUE : uncompressedWins.firstKey();
        long earliestTsCompressed = compressedWins.isEmpty() ? Long.MAX_VALUE : compressedWins.firstKey();
        long minTs = Long.min(earliestTsUncompressed, earliestTsCompressed);

        if (minTs != Long.MAX_VALUE) {
            while (minTs + WS <= latestTimestamp) {

                // Produce results for compressed (if any)
                produceResults(minTs, t.getStimulus(), compressedWins, uncompressedWins, true, result);

                // Produce results for uncompressed (if any)
                produceResults(minTs, t.getStimulus(), uncompressedWins, uncompressedWins, false, result);

                minTs += WA;

            }
        }

        // Add contribution of this tuple and update metrics
        WoostTimeWindow<IN, OUT> w = getWindow(tL, k);
        long winMemBeforeAdd = w.getSizeInBytes();
        w.add(t);
        tuplesMetric.record(1);
        memoryMetric.record(w.getSizeInBytes() - winMemBeforeAdd);

        // Compress early windows (if any)
        long l = uncompressedWins.firstKey();
        while (latestTimestamp - l >= compressionTimeThreshold) {

            if (uncompressedWins.containsKey(l)) {
                // Produce results for stale windows
                for (Entry<String, WoostTimeWindow<IN, OUT>> e : uncompressedWins.get(l).entrySet()) {

                    // Move to compressed windows and update memory metric
                    long winMemBeforeCompress = e.getValue().getSizeInBytes();
                    e.getValue().compress();
                    memoryMetric.record(e.getValue().getSizeInBytes() - winMemBeforeCompress);
                    compressionsMetric.record(1);
                    addWin(compressedWins, l, e.getKey(), e.getValue(), false);

                }

                // All entries for given left boundary have been shifted, so OK to remove
                uncompressedWins.remove(l);
            }

            l += WA;

        }

        maxEventTimeMetric.record(t.getTimestamp());

        if (compressedWins.size()>1) {
            throw new RuntimeException("compressed win size > 1");
        }
        if (uncompressedWins.size()>1) {
            throw new RuntimeException("uncompressed win size > 1");
        }
        return result;
    }

    private void produceResults(long ts, long latestStimulus,
            TreeMap<Long, Map<String, WoostTimeWindow<IN, OUT>>> origMap,
            TreeMap<Long, Map<String, WoostTimeWindow<IN, OUT>>> destMap, boolean decompress, List<OUT> result) {

        if (origMap.containsKey(ts)) {
            for (Entry<String, WoostTimeWindow<IN, OUT>> e : origMap.get(ts).entrySet()) {

                // Decompress (if requested)
                if (decompress) {
                    long winMemBeforeDecompress = e.getValue().getSizeInBytes();
                    e.getValue().decompress();
                    memoryMetric.record(e.getValue().getSizeInBytes() - winMemBeforeDecompress);
                    decompressionMetric.record(1);
                }

                e.getValue().setLatestStimulus(latestStimulus);
                OUT outT = e.getValue().getAggregatedResult();
                if (outT != null) {
                    result.add(outT);
                }

                int winSizeBeforeSlide = e.getValue().getNumberOfTuples();
                long winMemBeforeSlide = e.getValue().getSizeInBytes();

                e.getValue().slideTo(ts + WA);

                tuplesMetric.record(-(winSizeBeforeSlide - e.getValue().getNumberOfTuples()));
                memoryMetric.record(-(winMemBeforeSlide - e.getValue().getSizeInBytes()));

                if (!e.getValue().isEmpty()) {
                    addWin(destMap, ts + WA, e.getKey(), e.getValue(), false);
                } else {
                    windowsMetric.record(-1);
                }
            }
            // All results produced, and non-empty windows shifted. Safe to delete
            origMap.remove(ts);
        }

    }

    private WoostTimeWindow<IN, OUT> getWindow(long tL, String k) {
        WoostTimeWindow<IN, OUT> result = null;
        if (compressedWins.containsKey(tL) && compressedWins.get(tL).containsKey(k)) {
            result = compressedWins.get(tL).get(k);
            long winMemBeforeDecompress = result.getSizeInBytes();
            result.decompress();
            memoryMetric.record(result.getSizeInBytes() - winMemBeforeDecompress);
            decompressionMetric.record(1);
            addWin(uncompressedWins, tL, k, result, false);
            removeWinFromCompressed(tL, k);
        } else if (uncompressedWins.containsKey(tL)) {
            if (uncompressedWins.get(tL).containsKey(k)) {
                result = uncompressedWins.get(tL).get(k);
            } else {
                result = aggregateWindow.woostFactory();
                uncompressedWins.get(tL).put(k, result);
                windowsMetric.record(1);
            }
        } else {
            result = aggregateWindow.woostFactory();
            addWin(uncompressedWins, tL, k, result, true);
        }
        return result;
    }

    private void removeWinFromCompressed(long tL, String k) {
        compressedWins.get(tL).remove(k);
        if (compressedWins.get(tL).isEmpty()) {
            compressedWins.remove(tL);
        }
    }

    private void addWin(TreeMap<Long, Map<String, WoostTimeWindow<IN, OUT>>> map, long tL, String k,
            WoostTimeWindow<IN, OUT> result, boolean increaseMetric) {
        if (!map.containsKey(tL)) {
            map.put(tL, new HashMap<>());
        } else {
            assert (!map.get(tL).containsKey(k));
        }
        map.get(tL).put(k, result);
        if (increaseMetric) {
            windowsMetric.record(1);
        }
    }

}
