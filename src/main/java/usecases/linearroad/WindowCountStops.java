package usecases.linearroad;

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

/**
 * TODO Please notice: the right way would be to define serialyzers, not put
 * transient here, otherwise the tuple might not be usable in other
 * applications.
 */
public class WindowCountStops implements WoostTimeWindow<TupleInput, TupleCarStops>, Serializable {

    Queue<TupleInput> tuples;
    long currentWinLeftBoundary;
    String key;
    transient int instanceNumber;
    transient int parallelismDegree;
    long tuplesSize;
    long getLastAddedTs;

    public Logger logger = LogManager.getLogger();

    // Latency related
    transient long latestStimulus;

    public WindowCountStops() {
        tuples = new LinkedList<>();
        tuplesSize = 0;
    }

    @Override
    public TimeWindowAddSlide<TupleInput, TupleCarStops> factory() {
        return new WindowCountStops();
    }

    @Override
    public WoostTimeWindow woostFactory() {
        return new WindowCountStops();
    }

    @Override
    public boolean isEmpty() {
        return tuples.isEmpty();
    }

    @Override
    public void slideTo(long ts) {
        while (!tuples.isEmpty() && tuples.peek().getTimestamp() < ts) {
            TupleInput t = tuples.poll();
            // 20 has been estimated using LinedListOverheadTest
            tuplesSize -= t.getSize();
        }
        currentWinLeftBoundary = ts;
    }

    @Override
    public void add(TupleInput t) {
        tuples.add(t);
        // 20 has been estimated using LinedListOverheadTest
        tuplesSize += t.getSize();
        getLastAddedTs = t.getTimestamp();
    }

    @Override
    // public TupleCarStops getAggregatedResult() {
    //     boolean stopped = false;
    //     int stops = 0;
    //     for (TupleInput t : tuples) {
    //         if (!stopped && t.getSpeed() == 0) {
    //             stops++;
    //             stopped = true;
    //         } else if (stopped && t.getSpeed() > 0) {
    //             stopped = false;
    //         }
    //     }
    //     return new TupleCarStops(currentWinLeftBoundary, key, stops, latestStimulus);
    // }

    public TupleCarStops getAggregatedResult() {
        int tupleCount = tuples.size();
        logger.debug("tuples for aggregation: " + tuples);
        return new TupleCarStops(currentWinLeftBoundary, key, tupleCount, latestStimulus);
    }

    public List<TupleCarStops> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        return null;
    }

    @Override
    public void setKey(String key) {
        this.key = key;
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
        return tuplesSize + 144;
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
        return "WindowCountStops [tuples=" + tuples + ", currentWinLeftBoundary=" + currentWinLeftBoundary + ", key="
                + key + ", instanceNumber=" + instanceNumber + ", parallelismDegree=" + parallelismDegree
                + ", tuplesSize=" + tuplesSize + ", getLastAddedTs=" + getLastAddedTs
                + ", latestStimulus=" + latestStimulus + "]";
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

    @Override
    public TupleCarStops getAggregatedResult(long winStart, long winEnd) {
        // TODO Auto-generated method stub
        throw new UnsupportedOperationException("Unimplemented method 'getAggregatedResult'");
    }

}
