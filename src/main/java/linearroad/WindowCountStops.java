package linearroad;

import java.util.LinkedList;
import java.util.List;

import component.operator.in1.aggregate.TimeBasedSingleWindow;

public class WindowCountStops implements TimeBasedSingleWindow<TupleInput,TupleCarStops> {

    List<TupleInput> tuples;

    private WindowCountStops() {
        tuples = new LinkedList<>();
    }

    @Override
    public void add(TupleInput t) {
        tuples.add(t);
    }

    @Override
    public TimeBasedSingleWindow<TupleInput, TupleCarStops> factory() {
        return new WindowCountStops();
    }

    @Override
    public TupleCarStops getAggregatedResult() {
        // TODO Auto-generated method stub
        throw new UnsupportedOperationException("Unimplemented method 'getAggregatedResult'");
    }

    @Override
    public void remove(TupleInput arg0) {
        // TODO Auto-generated method stub
        throw new UnsupportedOperationException("Unimplemented method 'remove'");
    }

    @Override
    public void setKey(String arg0) {
        // TODO Auto-generated method stub
        throw new UnsupportedOperationException("Unimplemented method 'setKey'");
    }

    @Override
    public void setStartTimestamp(long arg0) {
        // TODO Auto-generated method stub
        throw new UnsupportedOperationException("Unimplemented method 'setStartTimestamp'");
    }
    
}
