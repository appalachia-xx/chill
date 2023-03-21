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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import org.xerial.snappy.Snappy;

import common.metrics.Metric;
import common.tuple.RichTuple;
import component.operator.in1.aggregate.BaseKeyExtractor;
import component.operator.in1.aggregate.TimeAggregate;
import query.LiebreContext;

@SuppressWarnings("unchecked")
public class WoostAggregateWithCompression<IN extends RichTuple, OUT extends RichTuple> extends TimeAggregate<IN, OUT> {

    private WoostTimeWindow<IN, OUT> aggregateWindow;
    private Map<String, WoostTimeWindow<IN, OUT>> uncompressedWins;
    private Map<String, byte[]> compressedWins;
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

    // Used for compression
    private ByteArrayOutputStream baos;
    private ObjectOutputStream oos;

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
            Iterator<Entry<String, byte[]>> i1 = compressedWins.entrySet().iterator();
            while (i1.hasNext()) {
                Entry<String, byte[]> e = i1.next();

                memoryMetric.record(-e.getValue().length);

                // Decompress
                WoostTimeWindow<IN, OUT> w = null;
                try {
                    w = (WoostTimeWindow<IN, OUT>) new ObjectInputStream(
                            new ByteArrayInputStream(Snappy.uncompress(e.getValue()))).readObject();
                } catch (ClassNotFoundException | IOException e1) {
                    e1.printStackTrace();
                }

                decompressionMetric.record(1);

                // Get output
                w.setLatestStimulus(t.getStimulus());
                OUT outT = w.getAggregatedResult();
                if (outT != null) {
                    result.add(outT);
                }

                tuplesMetric.record(-w.getNumberOfTuples());

                // Slide
                w.slideTo(earliestWinLeftBoundary + WA);

                tuplesMetric.record(w.getNumberOfTuples());

                // Remove or compress again
                if (w.isEmpty()) {

                    tsKeys.get(keyLatestTs.get(e.getKey())).remove(e.getKey());
                    if (tsKeys.get(keyLatestTs.get(e.getKey())).isEmpty()) {
                        tsKeys.remove(keyLatestTs.get(e.getKey()));
                    }
                    keyLatestTs.remove(e.getKey());

                    i1.remove();
                } else {

                    try {
                        baos = new ByteArrayOutputStream();
                        oos = new ObjectOutputStream(baos);
                        oos.writeObject(w);
                        oos.close();
                        e.setValue(Snappy.compress(baos.toByteArray()));
                    } catch (IOException exception) {
                        exception.printStackTrace();
                    }

                    memoryMetric.record(e.getValue().length);
                    compressionsMetric.record(1);
                }

            }

            // Produce results for uncompressed (if any)
            Iterator<Entry<String, WoostTimeWindow<IN, OUT>>> i2 = uncompressedWins.entrySet().iterator();
            while (i2.hasNext()) {
                Entry<String, WoostTimeWindow<IN, OUT>> e = i2.next();

                memoryMetric.record(-e.getValue().getSizeInBytes());

                // Get output
                e.getValue().setLatestStimulus(t.getStimulus());
                OUT outT = e.getValue().getAggregatedResult();
                if (outT != null) {
                    result.add(outT);
                }

                tuplesMetric.record(-e.getValue().getNumberOfTuples());

                // Slide
                e.getValue().slideTo(earliestWinLeftBoundary + WA);

                tuplesMetric.record(e.getValue().getNumberOfTuples());

                // Remove or compress again
                if (e.getValue().isEmpty()) {

                    tsKeys.get(keyLatestTs.get(e.getKey())).remove(e.getKey());
                    if (tsKeys.get(keyLatestTs.get(e.getKey())).isEmpty()) {
                        tsKeys.remove(keyLatestTs.get(e.getKey()));
                    }
                    keyLatestTs.remove(e.getKey());

                    i1.remove();
                } else {
                    memoryMetric.record(e.getValue().getSizeInBytes());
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
                    memoryMetric.record(-uncompressedWins.get(wK).getSizeInBytes());

                    try {
                        baos = new ByteArrayOutputStream();
                        oos = new ObjectOutputStream(baos);
                        oos.writeObject(w);
                        oos.close();
                        assert (!compressedWins.containsKey(wK));
                        compressedWins.put(wK, Snappy.compress(baos.toByteArray()));
                        memoryMetric.record(compressedWins.get(wK).length);
                    } catch (IOException exception) {
                        exception.printStackTrace();
                    }
                    
                    // e.setValue(Snappy.compress(baos.toByteArray()));

                    // uncompressedWins.get(wK).compress();
                    // memoryMetric.record(uncompressedWins.get(wK).getSizeInBytes() -
                    // winMemBeforeCompress);
                    compressionsMetric.record(1);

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
            // Decompress

            memoryMetric.record(-compressedWins.get(k).length);

            try {
                result = (WoostTimeWindow<IN, OUT>) new ObjectInputStream(
                        new ByteArrayInputStream(Snappy.uncompress(compressedWins.get(k)))).readObject();
            } catch (ClassNotFoundException | IOException e1) {
                e1.printStackTrace();
            }

            // long winMemBeforeDecompress = result.getSizeInBytes();
            // result.decompress();
            memoryMetric.record(result.getSizeInBytes());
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
