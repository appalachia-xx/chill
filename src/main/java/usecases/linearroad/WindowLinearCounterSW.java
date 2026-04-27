package usecases.linearroad;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;

import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostTimeWindow;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class WindowLinearCounterSW implements WoostTimeWindow<TupleInput, TupleCarStops>, Serializable {
    public Logger logger = LogManager.getLogger();

    private final Queue<Long> timestamps;
    long currentWinLeftBoundary;
    String key;
    long getLastAddedTs;
    // for the latency
    transient long latestStimulus;

    long tupleSize = 0;

    public WindowLinearCounterSW() {
        this.timestamps = new LinkedList<>();
    }

    public TimeWindowAddSlide<TupleInput, TupleCarStops> factory() {
        return new WindowLinearCounterSW();
    }
    
    public WoostTimeWindow woostFactory() {
        return new WindowLinearCounterSW();
    }

    public boolean isEmpty() {
        return timestamps.isEmpty();
    }

    public void slideTo (long ts) {
        currentWinLeftBoundary = ts;
        while (!timestamps.isEmpty() && timestamps.peek() < currentWinLeftBoundary) {
            timestamps.poll();
            tupleSize -= 24L;
        }
    }

    public void add (TupleInput t) {
        timestamps.add(t.getTimestamp());
        tupleSize += 24L;
        getLastAddedTs = t.getTimestamp();
    }

    public TupleCarStops getAggregatedResult() {
        return getAggregatedResult(currentWinLeftBoundary, Long.MAX_VALUE);
    }

    public TupleCarStops getAggregatedResult(long winStart, long winEnd) {
        if (timestamps.isEmpty()) {
            return null;
        }
        return new TupleCarStops(winStart, key, timestamps.size(), latestStimulus);
    }

    public List<TupleCarStops> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        if (timestamps.isEmpty()) {
            return new ArrayList<>(0);
        }
        List<TupleCarStops> result = new ArrayList<>(1);
        result.add(new TupleCarStops(paneStartTime, key, timestamps.size(), stimulus));
        return result;
    }

    public List<TupleCarStops> mergeSlidingWin(List<TupleCarStops> panes, long winStart, long stimulus) {
        java.util.Map<String, Integer> keyToCount = new java.util.HashMap<>();
        for (TupleCarStops pane : panes) {
            String key = pane.getKey();
            int count = pane.getStops();
            keyToCount.put(key, keyToCount.getOrDefault(key, 0) + count);
        }

        List<TupleCarStops> merged = new ArrayList<>(keyToCount.size());
        for (java.util.Map.Entry<String, Integer> entry : keyToCount.entrySet()) {
            merged.add(new TupleCarStops(winStart, entry.getKey(), entry.getValue(), stimulus));
        }
        return merged;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public void setInstanceNumber(int n) {}

    public void setParallelismDegree(int d) {}

    public int getNumberOfTuples() {
        return timestamps.size();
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
        return "WindowLinearCounterSW [timestamps=" + timestamps +
        ", currentWinLeftBoundary=" + currentWinLeftBoundary +
        ", key=" + key +
        ", getLastAddedTs=" + getLastAddedTs +
        ", latestStimulus=" + latestStimulus + "]";
    }
}
