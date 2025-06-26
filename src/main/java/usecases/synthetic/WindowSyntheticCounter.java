package usecases.synthetic;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.Map;
import java.util.HashMap;

import component.operator.in1.aggregate.BaseTimeWindowAddSlide;
import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostAggregate;
import woost.WoostTimeWindow;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class WindowSyntheticCounter implements WoostTimeWindow<TupleInput, TupleCarStops>, Serializable {

    Map<String, Integer> keyCounts = new HashMap<>();
    long currentWinLeftBoundary;
    long getLastAddedTs;
    // for the latency
    transient long latestStimulus;

    public TimeWindowAddSlide<TupleInput, TupleCarStops> factory() {
        return new WindowSyntheticCounter();
    }
    
    public WoostTimeWindow woostFactory() {
        return new WindowSyntheticCounter();
    }

    public boolean isEmpty() {
        return keyCounts.isEmpty();
    }

    public void slideTo (long ts) {
        keyCounts.clear(); // remove old keys
        currentWinLeftBoundary = ts;
    }

    public void add (TupleInput t) {
        String k = String.valueOf(t.getKey());
        keyCounts.put(k, keyCounts.getOrDefault(k, 0) + 1);
        getLastAddedTs = t.getTimestamp();
    }

    public TupleCarStops getAggregatedResult() {
        return null; // aggregation will hapen in mergeSlidingWin
    }

    public List<TupleCarStops> mergeSlidingWin(List<TupleCarStops> panes, long winStart, long stimulus) {
        Map<String, Integer> keyToCount = new HashMap<>();
        for (TupleCarStops pane: panes) {
            String key = pane.getKey();
            int count = pane.getStops();
            keyToCount.put(key, keyToCount.getOrDefault(key, 0) + count);
        }

        List<TupleCarStops> merged = new ArrayList<>();
        for (Map.Entry<String, Integer> entry: keyToCount.entrySet()) {
            merged.add(new TupleCarStops(winStart, Long.parseLong(entry.getKey()), entry.getValue(), stimulus));
        }
        return merged;
    }

    public List<TupleCarStops> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        List<TupleCarStops> result = new ArrayList<>();
        for (Map.Entry<String, Integer> entry: keyCounts.entrySet()) {
            result.add(new TupleCarStops(
                paneStartTime,
                Long.parseLong(entry.getKey()), 
                entry.getValue(), 
                stimulus));
        }
        return result;
    }

    public Map<String, Integer> getKeyCounts() {
        return keyCounts;
    }

    public void setKey(String key) {}

    public void setInstanceNumber(int n) {}

    public void setParallelismDegree(int d) {}

    public int getNumberOfTuples() {
        return keyCounts.values().stream().mapToInt(Integer::intValue).sum();
    }

    public long getSizeInBytes() {
        return 88 + 80 * keyCounts.size();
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
