package usecases.linearroad;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;

import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostTimeWindow;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class WindowLinearCounterPane implements WoostTimeWindow<TupleInput, TupleCarStops>, Serializable {
    public Logger logger = LogManager.getLogger();

    long currentPaneStart;
    String key;
    long getLastAddedTs;
    // for the latency
    transient long latestStimulus;

    long count = 0;
    long tupleSize = 0;

    public TimeWindowAddSlide<TupleInput, TupleCarStops> factory() {
        return new WindowLinearCounterPane();
    }
    
    public WoostTimeWindow woostFactory() {
        return new WindowLinearCounterPane();
    }

    public boolean isEmpty() {
        // logger.debug("isEmpty() returns " + keyCounts.isEmpty() + " with keyCounts: " + keyCounts);
        // return keyCounts.isEmpty();
        return count == 0;
    }

    public void slideTo (long ts) {
        // pane's boundry is reaching --> enter a new pane, and clear the old pane's state
        currentPaneStart = ts;
        count = 0;
        tupleSize = 0;
        getLastAddedTs = Long.MIN_VALUE;
    }

    public void add (TupleInput t) {
        count++;
        tupleSize += 24L;
        getLastAddedTs = t.getTimestamp();
    }

    public TupleCarStops getAggregatedResult() {
        return getAggregatedResult(currentPaneStart, Long.MAX_VALUE);
    }

    public TupleCarStops getAggregatedResult(long winStart, long winEnd) {
        // only output results when currentPaneStart == winStart
        if (count == 0) return null;
        if (winStart != currentPaneStart) return null;
        return new TupleCarStops(winStart, key, (int) count, latestStimulus);
    }

    public List<TupleCarStops> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        if (count == 0) return new ArrayList<>();
        List<TupleCarStops> out = new ArrayList<>(1);
        out.add(new TupleCarStops(paneStartTime, key, (int) count, stimulus));
        return out;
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
        return (int) count;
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
        return "WindowLinearroadCounterPane [paneStart=" + currentPaneStart + 
        ", key=" + key + 
        ", count=" + count +
        ", getLastAddedts=" + getLastAddedTs + 
        ", latestStimulus=" + latestStimulus + "]";
    }
}
