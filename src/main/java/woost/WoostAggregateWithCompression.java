package woost;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.Map.Entry;

import common.metrics.Metric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

public class WoostAggregateWithCompression<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private Map<String, WoostTimeWindow<IN, OUT>> uncompressedWins;
    private Map<String, WoostTimeWindow<IN, OUT>> compressedWins;
    private long earliestWinLeftBoundary = -1;

    private Metric windowsMetric;
    private Metric tuplesMetric;
    private Metric memoryMetric;

    private long compressionTimeThreshold;
    private Metric compressionsMetric;
    private Metric decompressionMetric;

    private Metric maxEventTimeMetric;

    private TreeMap<Long, Set<String>> tsKeys;
    private HashMap<String, Long> keyLatestTs;

    public WoostAggregateWithCompression(
            String id,
            int instance,
            int parallelismDegree,
            long windowSize,
            long windowSlide,
            WoostTimeWindow<IN, OUT> aggregateWindow,
            long compressionTimeThreshold) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow, new BaseKeyExtractor());
        uncompressedWins = new HashMap<>();
        compressedWins = new HashMap<>();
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

        tsKeys = new TreeMap<>();
        keyLatestTs = new HashMap<>();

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

        while (earliestWinLeftBoundary != -1 && earliestWinLeftBoundary < tL) {

            // Produce results for compressed (if any)
            Iterator<Entry<String, WoostTimeWindow<IN, OUT>>> iterator = compressedWins.entrySet().iterator();
            while (iterator.hasNext()) {
                Entry<String, WoostTimeWindow<IN, OUT>> e = iterator.next();

                long winMemBeforeDecompress = e.getValue().getSizeInBytes();

                // Decompress
                e.getValue().decompress();
                decompressionMetric.record(1);

                // Get output
                e.getValue().setLatestStimulus(t.getStimulus());
                OUT outT = e.getValue().getAggregatedResult();
                if (outT != null) {
                    result.add(outT);
                }

                int tuplesBeforeSlide = e.getValue().getNumberOfTuples();

                // Slide
                e.getValue().slideTo(earliestWinLeftBoundary + WA);

                tuplesMetric.record(e.getValue().getNumberOfTuples() - tuplesBeforeSlide);

                // Remove or compress again
                if (e.getValue().isEmpty()) {

                    tsKeys.get(keyLatestTs.get(e.getKey())).remove(e.getKey());
                    if (tsKeys.get(keyLatestTs.get(e.getKey())).isEmpty()) {
                        tsKeys.remove(keyLatestTs.get(e.getKey()));
                    }
                    keyLatestTs.remove(e.getKey());

                    memoryMetric.record(-winMemBeforeDecompress);

                    iterator.remove();
                } else {
                    e.getValue().compress();
                    memoryMetric.record(e.getValue().getSizeInBytes() - winMemBeforeDecompress);
                    compressionsMetric.record(1);
                }

            }

            // Produce results for uncompressed (if any)
            iterator = uncompressedWins.entrySet().iterator();
            while (iterator.hasNext()) {
                Entry<String, WoostTimeWindow<IN, OUT>> e = iterator.next();

                long winMemBefore = e.getValue().getSizeInBytes();

                // Get output
                e.getValue().setLatestStimulus(t.getStimulus());
                OUT outT = e.getValue().getAggregatedResult();
                if (outT != null) {
                    result.add(outT);
                }

                int tuplesBeforeSlide = e.getValue().getNumberOfTuples();

                // Slide
                e.getValue().slideTo(earliestWinLeftBoundary + WA);

                tuplesMetric.record(e.getValue().getNumberOfTuples() - tuplesBeforeSlide);

                // Remove or compress again
                if (e.getValue().isEmpty()) {

                    tsKeys.get(keyLatestTs.get(e.getKey())).remove(e.getKey());
                    if (tsKeys.get(keyLatestTs.get(e.getKey())).isEmpty()) {
                        tsKeys.remove(keyLatestTs.get(e.getKey()));
                    }
                    keyLatestTs.remove(e.getKey());

                    memoryMetric.record(-winMemBefore);

                    iterator.remove();
                }

            }

            earliestWinLeftBoundary += tL;
        }

        // Add contribution of this tuple and update metrics
        WoostTimeWindow<IN, OUT> w = getWindow(tL, k);
        long winMemBeforeAdd = w.getSizeInBytes();
        w.add(t);
        tuplesMetric.record(1);
        memoryMetric.record(w.getSizeInBytes() - winMemBeforeAdd);

        // if the key was already observed before, it has been
        // stored associated to its previous timestamp, so that can be
        // removed
        if (keyLatestTs.containsKey(k)) {
            tsKeys.get(keyLatestTs.get(k)).remove(k);
            if (tsKeys.get(keyLatestTs.get(k)).isEmpty()) {
                tsKeys.remove(keyLatestTs.get(k));
            }
        }
        // Now store the latest key and ts pair in both variables
        keyLatestTs.put(k, latestTimestamp);
        if (!tsKeys.containsKey(latestTimestamp)) {
            tsKeys.put(latestTimestamp, new HashSet<>());
        }
        tsKeys.get(latestTimestamp).add(k);

        // Compress early windows (if any)
        Iterator<Map.Entry<Long, Set<String>>> iterator = tsKeys.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Long, Set<String>> entry = iterator.next();
            if (latestTimestamp - entry.getKey() >= compressionTimeThreshold) {

                for (String wK : entry.getValue()) {
                    // Move to compressed windows and update memory metric
                    long winMemBeforeCompress = uncompressedWins.get(wK).getSizeInBytes();
                    uncompressedWins.get(wK).compress();
                    memoryMetric.record(uncompressedWins.get(wK).getSizeInBytes() - winMemBeforeCompress);
                    compressionsMetric.record(1);

                    assert (!compressedWins.containsKey(wK));
                    compressedWins.put(wK, uncompressedWins.get(wK));

                    // Remove from keyLatestTs, because now they are compressed
                    keyLatestTs.remove(wK);
                }

                iterator.remove(); // Remove the current entry safely
            } else {
                break;
            }
        }

        maxEventTimeMetric.record(t.getTimestamp());

        earliestWinLeftBoundary = tL;

        return result;
    }

    private WoostTimeWindow<IN, OUT> getWindow(long tL, String k) {
        WoostTimeWindow<IN, OUT> result = null;
        if (compressedWins.containsKey(k)) {
            result = compressedWins.get(k);
            long winMemBeforeDecompress = result.getSizeInBytes();
            result.decompress();
            memoryMetric.record(result.getSizeInBytes() - winMemBeforeDecompress);
            decompressionMetric.record(1);
            assert (!uncompressedWins.containsKey(k));
            uncompressedWins.put(k, result);
            compressedWins.remove(k);
        } else if (uncompressedWins.containsKey(k)) {
            result = uncompressedWins.get(k);
        } else {
            result = aggregateWindow.woostFactory();
            assert (!uncompressedWins.containsKey(k));
            uncompressedWins.put(k, result);
            uncompressedWins.get(k).setKey(k);
            uncompressedWins.get(k).setInstanceNumber(instance);
            uncompressedWins.get(k).setParallelismDegree(parallelismDegree);
            uncompressedWins.get(k).slideTo(tL);
            windowsMetric.record(1);

        }
        return result;
    }

}
