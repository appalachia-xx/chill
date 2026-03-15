package usecases.synthetic;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostTimeWindow;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class WindowSyntheticCounterPane implements WoostTimeWindow<SyntheticInput, SyntheticOutput>, Serializable {
    public Logger logger = LogManager.getLogger();

    long currentPaneStart;
    String key;
    long getLastAddedTs;
    // for the latency
    transient long latestStimulus;

    long count = 0;
    long tupleSize = 0;

    public TimeWindowAddSlide<SyntheticInput, SyntheticOutput> factory() {
        return new WindowSyntheticCounterPane();
    }
    
    public WoostTimeWindow woostFactory() {
        return new WindowSyntheticCounterPane();
    }

    public boolean isEmpty() {
        return count == 0;
    }

    public void slideTo (long ts) {
        // pane's boundry is reaching --> enter a new pane, and clear the old pane's state
        currentPaneStart = ts;
        count = 0;
        tupleSize = 0;
        getLastAddedTs = Long.MIN_VALUE;
    }

    public void add (SyntheticInput t) {
        count++;
        tupleSize += 24L;
        getLastAddedTs = t.getTimestamp();
    }

    public SyntheticOutput getAggregatedResult() {
        return getAggregatedResult(currentPaneStart, Long.MAX_VALUE);
    }

    public SyntheticOutput getAggregatedResult(long winStart, long winEnd) {
        // only output results when currentPaneStart == winStart
        if (count == 0) return null;
        if (winStart != currentPaneStart) return null;
        return new SyntheticOutput(winStart, Long.parseLong(key), (int) count, latestStimulus);
    }

    public List<SyntheticOutput> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        if(count == 0) return new ArrayList<>();
        List<SyntheticOutput> out = new ArrayList<>(1);
        out.add(new SyntheticOutput(paneStartTime, Long.parseLong(key), (int) count, stimulus));
        return out;
    }

    public List<SyntheticOutput> mergeSlidingWin(List<SyntheticOutput> panes, long winStart, long stimulus) {
        Map<String, Long> keyToCount = new HashMap<>();
        for (SyntheticOutput pane: panes) {
            String key = pane.getKey();
            long count = pane.getValue();
            keyToCount.put(key, keyToCount.getOrDefault(key, 0L) + count);
        }

        List<SyntheticOutput> merged = new ArrayList<>();
        for (Map.Entry<String, Long> entry: keyToCount.entrySet()) {
            merged.add(new SyntheticOutput(winStart, Long.parseLong(entry.getKey()), entry.getValue(), stimulus));
        }
        return merged;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public void setInstanceNumber(int n) {}

    public void setParallelismDegree(int d) {}

    public int getNumberOfTuples() {
        // return keyCounts.values().stream().mapToInt(List::size).sum();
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
        return "WindowSyntheticCounter [paneStart=" + currentPaneStart + 
        ", key=" + key +
        ", count=" + count +
        ", getLastAddedts=" + getLastAddedTs + 
        ", latestStimulus=" + latestStimulus + "]";
    }

    // @Override
    // public long getLastAddedStimulus() {
    //     // TODO Auto-generated method stub
    //     throw new UnsupportedOperationException("Unimplemented method 'getLastAddedStimulus'");
    // }
}
