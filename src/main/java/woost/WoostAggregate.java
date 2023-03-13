package woost;

import java.util.List;

import common.tuple.RichTuple;
import component.operator.in1.aggregate.TimeSWAggregate;
import component.operator.in1.aggregate.TimeWindowAddRemove;
import component.operator.in1.aggregate.TimeWindowAddSlide;

public class WoostAggregate<IN extends RichTuple, OUT extends RichTuple> extends TimeSWAggregate<IN, OUT> {

    public static volatile long latestTimestamp;

    public WoostAggregate(String id, int instance, int parallelismDegree, long windowSize, long windowSlide,
            TimeWindowAddRemove<IN, OUT> aggregateWindow) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow);
    }
    
    public WoostAggregate(String id, int instance, int parallelismDegree, long windowSize, long windowSlide,
            TimeWindowAddSlide<IN, OUT> aggregateWindow) {
        super(id, instance, parallelismDegree, windowSize, windowSlide, aggregateWindow);
    }

    @Override
    public List<OUT> processTupleIn1(IN t) {
        latestTimestamp = t.getStimulus();
        return super.processTupleIn1(t);
    }

    
}
