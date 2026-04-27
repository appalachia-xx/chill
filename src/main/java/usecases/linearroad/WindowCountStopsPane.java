package usecases.linearroad;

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

/**
 * TODO Please notice: the right way would be to define serialyzers, not put
 * transient here, otherwise the tuple might not be usable in other
 * applications.
 */

/*
O(1) add the tuple while recoding the speed
do not store tuples in pane-based
 */
public class WindowCountStopsPane implements WoostTimeWindow<TupleInput, TupleCarStops>, Serializable {
    public Logger logger = LogManager.getLogger();

    long currentPaneStart;
    String key;
    long getLastAddedTs;
    // Latency related
    transient long latestStimulus;

    long count = 0;
    long tuplesSize = 0;

    boolean seenAny = false;
    int prevSpeed = 0;
    boolean startStopped = false;
    boolean endStopped = false;
    int internalStops = 0;

    public WindowCountStopsPane() {}

    @Override
    public TimeWindowAddSlide<TupleInput, TupleCarStops> factory() {
        return new WindowCountStopsPane();
    }

    @Override
    public WoostTimeWindow woostFactory() {
        return new WindowCountStopsPane();
    }

    @Override
    public boolean isEmpty() {
        return !seenAny;
    }

    @Override
    public void slideTo(long ts) {
        currentPaneStart = ts;
        // reset
        count = 0;
        tuplesSize = 0;
        getLastAddedTs = Long.MIN_VALUE;
        seenAny = false;
        prevSpeed = 0;
        startStopped = false;
        endStopped = false;
        internalStops = 0;
    }

    @Override
    public void add(TupleInput t) {
        int speed = t.getSpeed();
        long ts = t.getTimestamp();

        count++;
        tuplesSize += t.getSize();
        getLastAddedTs = ts;

        if (!seenAny) {
            seenAny = true;
            startStopped = (speed == 0);
            endStopped = (speed == 0);
            prevSpeed = speed;
            return;
        }
        // internal stop: >0 -> 0
        if (prevSpeed > 0 && speed == 0) {
            internalStops ++;
        }
        endStopped = (speed == 0);
        prevSpeed = speed;
    }

    public List<TupleCarStops> getAggregatedResultPerKey (long paneStartTime, long stimulus) {
        if (!seenAny) return new ArrayList<>(0);

        List<TupleCarStops> out = new ArrayList<>(1);
        out.add(new TupleCarStops(paneStartTime, key, internalStops, stimulus, startStopped, endStopped));
        return out;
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
                count.total = pane.getStops() + (pane.isStartStopped() ? 1 : 0);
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

    public TupleCarStops getAggregatedResult() {
        return getAggregatedResult(currentPaneStart, Long.MAX_VALUE);
    }

    @Override
    public TupleCarStops getAggregatedResult(long winStart, long winEnd) {
        // this method will be not used in pane mode
        if (!seenAny) return null;
        if (winStart != currentPaneStart) return null;
        int stops = internalStops + (startStopped ? 1 : 0);
        return new TupleCarStops(winStart, key, stops, latestStimulus);
    }

    @Override
    public void setKey(String key) {
        this.key = key;
    }

    @Override
    public void setInstanceNumber(int n) {}

    @Override
    public void setParallelismDegree(int d) {}

    @Override
    public int getNumberOfTuples() {
        return (int) count;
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
        return "WindowCountStopsPane [paneStart=" + currentPaneStart + 
        ", key=" + key + 
        ", internalStops=" + internalStops +
        ", startStopped=" + startStopped + 
        ", endStopped=" + endStopped + 
        ", getLastAddedTs=" + getLastAddedTs + 
        ", latestStimulus=" + latestStimulus + "]";
    }

}
