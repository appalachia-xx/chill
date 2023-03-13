package linearroad;

import java.util.LinkedList;
import java.util.Queue;

import component.operator.in1.aggregate.BaseTimeWindowAddSlide;
import component.operator.in1.aggregate.TimeWindowAddSlide;
import woost.WoostAggregate;
import woost.WoostTimeWindow;

public class WindowCountStops implements WoostTimeWindow<TupleInput, TupleCarStops> {

    Queue<TupleInput> tuples;
    long currentWinLeftBoundary;
    String key;
    int instanceNumber;
    int parallelismDegree;
    long tuplesSize;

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
            tuplesSize -= Integer.BYTES*7 + Long.BYTES*3 + Character.BYTES*t.getKey().length();
        }
        currentWinLeftBoundary = ts;
    }

    @Override
    public void add(TupleInput t) {
        tuples.add(t);
        tuplesSize += Integer.BYTES*7 + Long.BYTES*3 + Character.BYTES*t.getKey().length();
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
        return new TupleCarStops(currentWinLeftBoundary, key, stops, WoostAggregate.latestStimulus);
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
        return tuplesSize;
    }

}
