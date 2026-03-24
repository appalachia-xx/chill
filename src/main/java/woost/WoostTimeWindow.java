package woost;

import common.tuple.RichTuple;
import component.operator.in1.aggregate.TimeWindowAddSlide;
import java.util.List;

public interface WoostTimeWindow<IN extends RichTuple, OUT extends RichTuple> extends
        TimeWindowAddSlide<IN, OUT> {

    public int getNumberOfTuples();

    public long getSizeInBytes();

    public WoostTimeWindow woostFactory();

    public void setLatestStimulus(long latestStimulus);

    public long getLastAddedTs();

    // public long getLastAddedStimulus();
    
    List<OUT> mergeSlidingWin(List<OUT> panes, long winStart, long stimulus);

    List<OUT> getAggregatedResultPerKey(long paneStartTime, long stimulus);

    OUT getAggregatedResult(long winStart, long winEnd);
}