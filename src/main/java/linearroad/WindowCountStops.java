package linearroad;

import java.util.LinkedList;
import java.util.Queue;

import component.operator.in1.aggregate.BaseTimeWindowAddSlide;
import component.operator.in1.aggregate.TimeWindowAddSlide;

public class WindowCountStops extends BaseTimeWindowAddSlide<TupleInput, TupleCarStops> {

    Queue<TupleInput> tuples;
    long currentWinLeftBoundary;

    public WindowCountStops() {
        tuples = new LinkedList<>();
    }

    @Override
    public TimeWindowAddSlide<TupleInput, TupleCarStops> factory() {
        return new WindowCountStops();
    }

    @Override
    public boolean isEmpty() {
        return tuples.isEmpty();
    }

    @Override
    public void slideTo(long ts) {
        while (!tuples.isEmpty() && tuples.peek().getTimestamp() < ts) {
            tuples.poll();
        }
        currentWinLeftBoundary = ts;
    }

    @Override
    public void add(TupleInput t) {
        // System.out.println("adding "+t+" for key "+key);
        tuples.add(t);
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
        return new TupleCarStops(currentWinLeftBoundary, key, stops, System.currentTimeMillis());
    }

}
