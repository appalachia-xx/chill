package usecases.synthetic;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostTimeWindow;

public class WindowSyntheticPane implements WoostTimeWindow<SyntheticInput, SyntheticOutput>, Serializable{
    public Logger logger = LogManager.getLogger();

    long currentPaneStart;
    String key;
    long getLastAddedTs;
    transient long latestStimulus;

    long sumAbs = 0;
    long tupleSize = 0;

    @Override
    public TimeWindowAddSlide<SyntheticInput, SyntheticOutput> factory() {
        return new WindowSyntheticPane();
    }

    @Override
    public WoostTimeWindow woostFactory() {
        return new WindowSyntheticPane();
    }

    public boolean isEmpty() {
        return sumAbs == 0;
    }

    public void slideTo(long ts) {
        currentPaneStart = ts;
        sumAbs = 0;
        tupleSize = 0;
        getLastAddedTs = Long.MIN_VALUE;
    }

    public void add(SyntheticInput t) {
        sumAbs += Math.abs(t.getValue());
        tupleSize += t.getSize();
        getLastAddedTs = t.getTimestamp();
    }

    public SyntheticOutput getAggregatedResult() {
        return getAggregatedResult(currentPaneStart, Long.MAX_VALUE);
    }

    public SyntheticOutput getAggregatedResult(long winStart, long winEnd) {
        // // only output results when currentPaneStart == winStart
        if (sumAbs == 0) return null;
        if (winStart != currentPaneStart) return null;
        return new SyntheticOutput(winStart, Long.parseLong(key), sumAbs, latestStimulus);
    }

    public List<SyntheticOutput> getAggregatedResultPerKey(long paneStartTime, long stimulus) {
        if (sumAbs == 0) return new ArrayList<>();
        List<SyntheticOutput> out = new ArrayList<>(1);
        out.add(new SyntheticOutput(paneStartTime, Long.parseLong(key), sumAbs, stimulus));
        return out;
    }

    public List<SyntheticOutput> mergeSlidingWin(List<SyntheticOutput> panes, long winStart, long stimulus) {
        Map<String, Long> sumByKey = new HashMap<>();
        for (SyntheticOutput pane: panes) {
            String key = pane.getKey();
            long value = pane.getValue();
            sumByKey.put(key, sumByKey.getOrDefault(key, 0L) + value);
        }
        List<SyntheticOutput> merged = new ArrayList<>();
        for (Map.Entry<String, Long> entry: sumByKey.entrySet()) {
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
        return sumAbs == 0 ? 0 : 1;
    }

    public long getSizeInBytes() {
        return 88 + tupleSize;
    }

    public void setLatestStimulus(long stimulus) {
        this.latestStimulus = stimulus;
    }

    public long getLastAddedTs() {
        return getLastAddedTs;
    }

    public String toString() {
        return "WindowSyntheticPane [paneStart=" + currentPaneStart
                + ", key=" + key
                + ", sumAbs=" + sumAbs
                + ", getLastAddedTs=" + getLastAddedTs
                + ", latestStimulus=" + latestStimulus + "]";
    }
}
