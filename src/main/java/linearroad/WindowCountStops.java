package linearroad;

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

    // public <T extends TupleCarStops> List<T> combineResults(List<T> paneResults) {
    //     if (paneResults == null || paneResults.isEmpty()) {
    //         System.err.println("Error: combineResults() received an empty list!");
    //         // return new LinkedList<>();
    //         return Collections.emptyList(); // return an immutable list to avoid creating a new Linkedlist instance each time
    //     }

    //     Map<String, Integer> aggregatedCounts = new HashMap<>();
    //     long earlistTimestamp = Long.MAX_VALUE;
    //     long latestStimulus = 0;

    //     for (T paneResult: paneResults) {
    //         if (paneResult != null) {
    //             String key = paneResult.getKey();
    //             int counts = paneResult.getStops();
    //             // logger.debug("paneResult ts: " + paneResult.getTimestamp() + ", key: " + key + ", counts: " + counts);
    //             aggregatedCounts.put(key, aggregatedCounts.getOrDefault(key, 0) + counts);
    //             earlistTimestamp = Math.min(earlistTimestamp, paneResult.getTimestamp());
    //             latestStimulus = Math.max(latestStimulus, paneResult.getStimulus());
    //         }
    //     }

    //     // List<T> mergedResults = new LinkedList<>();
    //     List<T> mergedResults = new ArrayList<>(aggregatedCounts.size());
    //     for (Map.Entry<String, Integer> entry : aggregatedCounts.entrySet()) {
    //         mergedResults.add((T)new TupleCarStops(earlistTimestamp, entry.getKey(), entry.getValue(), latestStimulus));
    //     }
    //     return mergedResults;
    // }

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
