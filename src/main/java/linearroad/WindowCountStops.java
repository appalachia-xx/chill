package linearroad;

import java.io.Serializable;
import java.util.LinkedList;
import java.util.Queue;

import component.operator.in1.aggregate.BaseTimeWindowAddSlide;
import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostAggregate;
import woost.WoostTimeWindow;

public class WindowCountStops implements WoostTimeWindow<TupleInput, TupleCarStops>, Serializable {

    Queue<TupleInput> tuples;
    long currentWinLeftBoundary;
    String key;
    int instanceNumber;
    int parallelismDegree;
    long tuplesSize;
    long getLastAddedTs;

    // Compression related
    transient boolean isCompressed;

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
            tuplesSize -= Integer.BYTES * 7 + Long.BYTES * 3 + Character.BYTES * t.getKey().length() + 20;
        }
        currentWinLeftBoundary = ts;
    }

    @Override
    public void add(TupleInput t) {
        tuples.add(t);
        // 20 has been estimated using LinedListOverheadTest
        tuplesSize += Integer.BYTES * 7 + Long.BYTES * 3 + Character.BYTES * t.getKey().length() + 20;
        getLastAddedTs = t.getTimestamp();
    }

    @Override
    public TupleCarStops getAggregatedResult() {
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
        return new TupleCarStops(currentWinLeftBoundary, key, stops, latestStimulus);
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
        return tuplesSize + Integer.BYTES * 3 + Long.BYTES * 2 + Character.BYTES * key.length();
    }

    @Override
    public boolean isCompressed() {
        return isCompressed;
    }

    @Override
    public void compress() {
        if (isCompressed) {
            throw new UnsupportedOperationException("Cannot invoke method 'compress' on an already compressed window");
        } else {
            isCompressed = true;
        }
    }

    @Override
    public void decompress() {
        if (!isCompressed) {
            throw new UnsupportedOperationException("Cannot invoke method 'decompress' on an already decompressed window");
        } else {
            isCompressed = false;
        }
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
                + ", tuplesSize=" + tuplesSize + ", getLastAddedTs=" + getLastAddedTs + ", isCompressed=" + isCompressed
                + ", latestStimulus=" + latestStimulus + "]";
    }

    

}
