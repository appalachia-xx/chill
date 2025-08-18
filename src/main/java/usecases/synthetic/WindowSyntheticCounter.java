package usecases.synthetic;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.Map;
import java.util.HashMap;

import component.operator.in1.aggregate.BaseTimeWindowAddSlide;
import component.operator.in1.aggregate.TimeWindowAddSlide;
import usecases.linearroad.TupleCarStops;
import woost.WoostAggregate;
import woost.WoostTimeWindow;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class WindowSyntheticCounter implements WoostTimeWindow<SyntheticInput, SyntheticOutput>, Serializable {
    public Logger logger = LogManager.getLogger();

    // Map<String, Integer> keyCounts = new HashMap<>();
    Map<String, List<Long>> keyCounts = new HashMap<>(); // save all ts for each key
    long currentWinLeftBoundary;
    String key;
    long getLastAddedTs;
    // for the latency
    transient long latestStimulus;

    long tupleSize = 0;

    public TimeWindowAddSlide<SyntheticInput, SyntheticOutput> factory() {
        return new WindowSyntheticCounter();
    }
    
    public WoostTimeWindow woostFactory() {
        return new WindowSyntheticCounter();
    }

    public boolean isEmpty() {
        // logger.debug("isEmpty() returns " + keyCounts.isEmpty() + " with keyCounts: " + keyCounts);
        return keyCounts.isEmpty();
    }

    public void slideTo (long ts) {
        currentWinLeftBoundary = ts;
        // logger.debug("sliding to " + currentWinLeftBoundary + ", keysCounts = " + keyCounts);
        for (Iterator<Map.Entry<String, List<Long>>> it = keyCounts.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<String, List<Long>> entry = it.next();
            List<Long> timestamps = entry.getValue();

            int beforeSize = timestamps.size();
            entry.getValue().removeIf(t -> t < currentWinLeftBoundary);
            int afterSize = timestamps.size();
            tupleSize -= (beforeSize - afterSize) * 24L;

            if (entry.getValue().isEmpty()) {
                it.remove(); // remove the key if no valid timestamps (values) left
                // logger.debug("remove keys: " + entry.getKey());
            }
        }
        // logger.debug("sliding to " + currentWinLeftBoundary + ", keysCounts = " + keyCounts);
    }

    public void add (SyntheticInput t) {
        String k = t.getKey();
        // keyCounts.put(k, keyCounts.getOrDefault(k, 0) + 1);
        List<Long> list = keyCounts.get(k);
        if (list == null) {
            list = new LinkedList<>();
            keyCounts.put(k, list);
        }
        list.add(t.getTimestamp());
        tupleSize += 24L;
        getLastAddedTs = t.getTimestamp();
    }

    // only for nopane
    // public SyntheticOutput getAggregatedResult() {
    //     long count = 0;
    //     for (List<Long> timestamps: keyCounts.values()) {
    //         count += timestamps.size();
    //     }
    //     if (count == 0) {
    //         return null;
    //     }
    //     return new SyntheticOutput(currentWinLeftBoundary, Long.parseLong(key), (int) count, latestStimulus);
    // }

    public SyntheticOutput getAggregatedResult() {
        return getAggregatedResult(currentWinLeftBoundary, Long.MAX_VALUE);
    }

    public SyntheticOutput getAggregatedResult(long winStart, long winEnd) {
        List<Long> timestamps = keyCounts.get(key);
        if (timestamps == null || timestamps.isEmpty()) {
            return null;
        }

        long count = timestamps.stream().filter(ts -> ts >= winStart && ts < winEnd).count();

        if (count == 0) return null;

        return new SyntheticOutput(winStart, Long.parseLong(key), (int) count, latestStimulus);
    }

    public List<SyntheticOutput> mergeSlidingWin(List<SyntheticOutput> panes, long winStart, long stimulus) {
        Map<String, Integer> keyToCount = new HashMap<>();
        for (SyntheticOutput pane: panes) {
            String key = pane.getKey();
            int count = pane.getStops();
            keyToCount.put(key, keyToCount.getOrDefault(key, 0) + count);
        }

        List<SyntheticOutput> merged = new ArrayList<>();
        for (Map.Entry<String, Integer> entry: keyToCount.entrySet()) {
            merged.add(new SyntheticOutput(winStart, Long.parseLong(entry.getKey()), entry.getValue(), stimulus));
        }
        return merged;
    }

    public List<SyntheticOutput> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        List<SyntheticOutput> result = new ArrayList<>();
        // for (Map.Entry<String, Integer> entry: keyCounts.entrySet()) {
        //     result.add(new TupleCarStops(
        //         paneStartTime,
        //         Long.parseLong(entry.getKey()), 
        //         entry.getValue(), 
        //         stimulus));
        // }
        // return result;
        for (Map.Entry<String, List<Long>> entry: keyCounts.entrySet()) {
            String key = entry.getKey();
            List<Long> timestamps = entry.getValue();

            // count how many timestamps fall into [paneStartTime, paneStartTime + WS)
            long count = timestamps.stream().filter(ts -> ts >= paneStartTime).count();
            if (count > 0) {
                result.add(new SyntheticOutput(
                    paneStartTime,
                    Long.parseLong(key),
                    (int) count,
                    stimulus));
            }
        }
        return result;
    }

    // public Map<String, Integer> getKeyCounts() {
    //     return keyCounts;
    // }
    public Map<String, List<Long>> getKeyCounts() {
        return keyCounts;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public void setInstanceNumber(int n) {}

    public void setParallelismDegree(int d) {}

    // public int getNumberOfTuples() {
    //     return keyCounts.values().stream().mapToInt(Integer::intValue).sum();
    // }
    public int getNumberOfTuples() {
        return keyCounts.values().stream().mapToInt(List::size).sum();
    }

    public long getSizeInBytes() {
        return 88 + tupleSize;
    }

    public void setLatestStimulus (long stimulus) {
        this.latestStimulus = stimulus;
    }

    public long getLastAddedTs() {
        return getLastAddedTs;
    }

    public String toString() {
        return "WindowSyntheticCounter [keyCounts=" + keyCounts + 
        ", currentWinLwftBoundary=" + currentWinLeftBoundary + 
        ", getLastAddedts=" + getLastAddedTs + 
        ", latestStimulus=" + latestStimulus + "]";
    }
}
