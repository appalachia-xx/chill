package woost;

import common.tuple.RichTuple;
import component.operator.in1.aggregate.TimeWindowAddSlide;

public interface WoostTimeWindow<IN extends RichTuple, OUT extends RichTuple> extends
        TimeWindowAddSlide<IN, OUT> {

    public int getNumberOfTuples();

    public long getSizeInBytes();

    public WoostTimeWindow woostFactory();

    // Compression related
    // public boolean isCompressed();

    // public void compress();

    // public void decompress();

    public void setLatestStimulus(long latestStimulus);

    public long getLastAddedTs();

    // public void merge(WoostTimeWindow<IN, OUT> otherWindow);

}