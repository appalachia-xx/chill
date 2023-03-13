package linearroad;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import component.sink.BaseSink;
import component.sink.SinkFunction;
import query.LiebreContext;

public class SinkLogAndLatency extends BaseSink<TupleCarStops> {

    private Metric outrateMetric;
    private TimeMetric latencyMetric;

    public SinkLogAndLatency(String id, SinkFunction<TupleCarStops> function) {
        super(id, function);
        outrateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("outrate", "rate");
        latencyMetric = LiebreContext.userMetrics().newAverageTimeMetric("latency", "average");
    }

    @Override
    public void enable() {
        super.enable();
        outrateMetric.enable();
        latencyMetric.enable();
    }

    @Override
    public void disable() {
        super.disable();
        outrateMetric.disable();
        latencyMetric.disable();
    }

    @Override
    public void processTuple(TupleCarStops t) { 
        super.processTuple(t);
        outrateMetric.record(1);
        latencyMetric.record(System.currentTimeMillis()-t.getStimulus());
    }

}
