package usecases.synthetic;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Queue;
import java.util.Map;

import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostTimeWindow;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class WindowSynthetic implements WoostTimeWindow<SyntheticInput, SyntheticOutput>, Serializable {
    public Logger logger = LogManager.getLogger();

    Queue<SyntheticInput> tuples;
    long currentWinLeftBoundary;
    long key;
    transient int instanceNumber;
    transient int parallelismDegree;
    long tuplesSize;
    long getLastAddedTs;
    long squareSum;
    // Latency related
    transient long latestStimulus;
    // long lastAddedStimulus;

    public WindowSynthetic() {
        tuples = new LinkedList<>();
        tuplesSize = 0;
        squareSum = 0;
        // lastAddedStimulus = -1;
    }

    @Override
    public TimeWindowAddSlide<SyntheticInput, SyntheticOutput> factory() {
        return new WindowSynthetic();
    }

    @Override
    public WoostTimeWindow woostFactory() {
        return new WindowSynthetic();
    }

    @Override
    public boolean isEmpty() {
        return tuples.isEmpty();
    }

    @Override
    public void slideTo(long ts) {
        while (!tuples.isEmpty() && tuples.peek().getTimestamp() < ts) {
            SyntheticInput t = tuples.poll();
            // 20 has been estimated using LinedListOverheadTest
            tuplesSize -= t.getSize();
            // squareSum -= Math.pow(t.getValue(), 2);
            squareSum -= Math.sqrt(Math.pow(t.getValue(), 2));
        }
        currentWinLeftBoundary = ts;
    }

    @Override
    public void add(SyntheticInput t) {
        tuples.add(t);
        // 20 has been estimated using LinedListOverheadTest
        tuplesSize += t.getSize();
        getLastAddedTs = t.getTimestamp();
    }

    public SyntheticOutput getAggregatedResult() {
        return getAggregatedResult(currentWinLeftBoundary, Long.MAX_VALUE);
    }

    public SyntheticOutput getAggregatedResult(long winStart, long winEnd) {
        for (SyntheticInput tuple: tuples) {
            if (tuple.getTimestamp() < winStart) continue;
            if (tuple.getTimestamp() >= winEnd) break;
            // squareSum += Math.pow(tuple.getValue(), 2);
            squareSum += Math.abs(tuple.getValue());
            // logger.debug("squaresSum: " + squareSum + " for the tuple: " + tuple);
        }
        return new SyntheticOutput(winStart, key, squareSum, latestStimulus);
    }

    public List<SyntheticOutput> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        List<SyntheticOutput> result = new ArrayList<>();
        for (SyntheticInput tuple: tuples) {
            // squareSum += Math.pow(tuple.getValue(), 2);
            squareSum += Math.abs(tuple.getValue());
        }
        result.add(new SyntheticOutput(paneStartTime, key, squareSum, stimulus));
        return result;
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

    @Override
    public void setKey(String key) {
        this.key = Long.valueOf(key);
    }

    @Override
    public void setInstanceNumber(int n) {
        instanceNumber = n;
    }

    @Override
    public void setParallelismDegree(int d) {
        parallelismDegree = d;
    }

    @Override
    public int getNumberOfTuples() {
        return tuples.size();
    }

    @Override
    public long getSizeInBytes() {
        return tuplesSize + 96;
    }

	@Override
	public void setLatestStimulus(long latestStimulus) {
		this.latestStimulus = latestStimulus;
	}

	@Override
	public long getLastAddedTs() {
		return getLastAddedTs;
	}

    @Override
    public String toString() {
        return "WindowSynthetic [tuples=" + tuples + ", currentWinLeftBoundary=" + currentWinLeftBoundary + ", key="
                + key + ", instanceNumber=" + instanceNumber + ", parallelismDegree=" + parallelismDegree
                + ", tuplesSize=" + tuplesSize + ", getLastAddedTs=" + getLastAddedTs
                + ", latestStimulus=" + latestStimulus + "]";
    }
}
