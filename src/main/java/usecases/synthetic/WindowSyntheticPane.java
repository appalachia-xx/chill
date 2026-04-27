package usecases.synthetic;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import component.operator.in1.aggregate.TimeWindowAddSlide;
import util.OperatorCostProfiler;
import woost.WoostTimeWindow;

public class WindowSyntheticPane implements WoostTimeWindow<SyntheticInput, SyntheticOutput>, Serializable{
    public Logger logger = LogManager.getLogger();

    long currentPaneStart;
    String key;
    long getLastAddedTs;
    transient long latestStimulus;
    long squareSum = 0;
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
        return squareSum == 0;
    }

    public void slideTo(long ts) {
        boolean hasStateToDelete = (squareSum != 0 || tupleSize != 0);
        long paneDeleteStartNS = 0L;
        if (hasStateToDelete) {
            paneDeleteStartNS = System.nanoTime();
        }

        currentPaneStart = ts;
        squareSum = 0;
        tupleSize = 0;
        getLastAddedTs = Long.MIN_VALUE;

        if (hasStateToDelete) {
            long paneDeleteEndNS = System.nanoTime();
            OperatorCostProfiler.get().recordPaneDelete(paneDeleteEndNS - paneDeleteStartNS);
        }
    }

    public void add(SyntheticInput t) {
        squareSum += squaredValue(t);
        tupleSize += t.getSize();
        getLastAddedTs = t.getTimestamp();
    }

    public SyntheticOutput getAggregatedResult() {
        return getAggregatedResult(currentPaneStart, Long.MAX_VALUE);
    }

    public SyntheticOutput getAggregatedResult(long winStart, long winEnd) {
        // // only output results when currentPaneStart == winStart
        if (squareSum == 0) return null;
        if (winStart != currentPaneStart) return null;
        return new SyntheticOutput(winStart, Long.parseLong(key), squareSum, latestStimulus);
    }

    public List<SyntheticOutput> getAggregatedResultPerKey(long paneStartTime, long stimulus) {
        if (squareSum == 0) return new ArrayList<>();
        List<SyntheticOutput> out = new ArrayList<>(1);

        long paneAggregationStartNS = System.nanoTime();
        
        out.add(new SyntheticOutput(paneStartTime, Long.parseLong(key), squareSum, stimulus));

        long paneAggregationEndNS = System.nanoTime();
        OperatorCostProfiler.get().recordPaneAggregation(paneAggregationEndNS - paneAggregationStartNS);

        return out;
    }

    public List<SyntheticOutput> mergeSlidingWin(List<SyntheticOutput> panes, long winStart, long stimulus) {
        long mergePanePerKeyStartNS = System.nanoTime();

        Map<String, Long> sumByKey = new HashMap<>();
        long countAfterKeyExist = 0L;

        for (SyntheticOutput pane: panes) {
            String key = pane.getKey();
            long value = pane.getValue();
            if(sumByKey.containsKey(key)) {
                countAfterKeyExist++;
            }
            sumByKey.put(key, sumByKey.getOrDefault(key, 0L) + value);
        }
        List<SyntheticOutput> merged = new ArrayList<>();
        for (Map.Entry<String, Long> entry: sumByKey.entrySet()) {
            merged.add(new SyntheticOutput(winStart, Long.parseLong(entry.getKey()), entry.getValue(), stimulus));
        }

        long mergePanePerKeyEndNS = System.nanoTime();
        OperatorCostProfiler.get().recordPaneMerge(mergePanePerKeyEndNS - mergePanePerKeyStartNS);
        // cost per existed key merge unit
        if (countAfterKeyExist > 0) {
            long perKeyExistNS = (mergePanePerKeyEndNS - mergePanePerKeyStartNS) / countAfterKeyExist;
            for (long i = 0; i < countAfterKeyExist; i++) {
                OperatorCostProfiler.get().recordPaneMergePerKey(perKeyExistNS);
            }
        }
        return merged;
    }

    public void setKey(String key) {
        this.key = key;
    }

    public void setInstanceNumber(int n) {}

    public void setParallelismDegree(int d) {}

    public int getNumberOfTuples() {
        return squareSum == 0 ? 0 : 1;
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
                + ", squareSum=" + squareSum
                + ", getLastAddedTs=" + getLastAddedTs
                + ", latestStimulus=" + latestStimulus + "]";
    }

    private long squaredValue(SyntheticInput t) {
        long v = t.getValue();
        return v * v;
    }
}
