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

    public TupleCarStops getAggregatedResult() {
        return getAggregatedResult(currentWinLeftBoundary, Long.MAX_VALUE);
    }

    @Override
    public TupleCarStops getAggregatedResult(long winStart, long winEnd) {
        boolean stopped = false;
        int stops = 0;
        for (TupleInput t : tuples) {
            if (!stopped && t.getSpeed() == 0) {
                stops++;
                stopped = true;
            } else if (stopped && t.getSpeed() > 0) {
                stopped = false;
            }
        }
        return new TupleCarStops(winStart, key, stops, latestStimulus);
    }

    public List<TupleCarStops> mergeSlidingWin(List<TupleCarStops> panes, long winStart, long stimulus) {
        class Counter {
            int total;
            boolean firstSeenKey;
            boolean lastEndStopped;
        }

        Map<String, Counter> counterMap = new HashMap<>();
        for (TupleCarStops pane: panes) {
            String key = pane.getKey();
            Counter count = counterMap.get(key);
            if (count == null) {
                count = new Counter();
                counterMap.put(key, count);
            } 

            if (!count.firstSeenKey) {
                // first see this key, only count the stops inside this pane and record this pane's endStopped
                count.total = pane.getStops();
                count.lastEndStopped = pane.isEndStopped();
                count.firstSeenKey = true;
            } else {
                // other panes: count internal stops and add the boundary stops depends on the case
                if (!count.lastEndStopped && pane.isStartStopped()) {
                    count.total += 1; // >0 -> 0 happens in adjacent panes
                }
                count.total += pane.getStops();
                count.lastEndStopped = pane.isEndStopped();
            }
        }

        List<TupleCarStops> merged = new ArrayList<>(counterMap.size());
        for (Map.Entry<String, Counter> entry: counterMap.entrySet()) {
            merged.add(new TupleCarStops(winStart, entry.getKey(), entry.getValue().total, stimulus));
        }
        return merged;
    }

    public List<TupleCarStops> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        List<TupleCarStops> result = new ArrayList<>();
        
        boolean startStopped = false;
        boolean endStopped = false;
        int internalStops = 0;
        int prev = -1;
        boolean firstSeen = false;

        for (TupleInput t: tuples) {
            int curr = t.getSpeed();
            if (!firstSeen) {
                // first tuple
                startStopped = (curr == 0);
                prev = curr;
                firstSeen = true;
            } else {
                // check if there are stops with >0 -> 0
                if (prev > 0 && curr == 0) {
                    internalStops++;
                }
                prev = curr;
            }
            // update the endStopped, the last tuple's state is the one that this pane has for the endStopped
            endStopped = (curr == 0);
        }
        result.add(new TupleCarStops(
            paneStartTime,
            key,
            internalStops,
            stimulus,
            startStopped,
            endStopped
        ));
        return result;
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

}
