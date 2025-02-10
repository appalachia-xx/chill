package linearroad;

import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;

import common.metrics.Metric;
import common.metrics.TimeMetric;
import component.sink.BaseSink;
import component.sink.SinkFunction;
import query.LiebreContext;

public class SinkLogAndLatency extends BaseSink<TupleCarStops> {

    private Metric outrateMetric;
    private TimeMetric latencyMetric;
    private PrintWriter writer;
    private boolean writeOut;
    private String outPath;

    public SinkLogAndLatency(String id, SinkFunction<TupleCarStops> function, boolean writeOut, String outPath) {
        super(id, function);
        outrateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("outrate", "rate");
        latencyMetric = LiebreContext.userMetrics().newAverageTimeMetric("latency", "average");
        this.writeOut = writeOut;
        this.outPath = outPath;
    }

    @Override
    public void enable() {
        super.enable();
        outrateMetric.enable();
        latencyMetric.enable();
        if (writeOut) {
            try {
                this.writer = new PrintWriter(new FileWriter(outPath), true);
            } catch (IOException e) {
                throw new IllegalArgumentException(String.format("Cannot write to file :%s", outPath));
            }
        }
    }

    @Override
    public void disable() {
        super.disable();
        outrateMetric.disable();
        latencyMetric.disable();
        if (writeOut) {
            writer.flush();
            writer.close();
        }
    }

    @Override
    public void processTuple(TupleCarStops t) {
        // System.out.println("Sink received tuple: " + t);
        super.processTuple(t);
        outrateMetric.record(1);
        System.out.println("Processing tuple in sink: " + t);
        System.out.println("Stimulus time: " + t.getStimulus());
        System.out.println("Current time: " + System.currentTimeMillis());
        System.out.println("Latency: " + (System.currentTimeMillis() - t.getStimulus()));
        latencyMetric.record(System.currentTimeMillis() - t.getStimulus());
        if (writeOut) {
            writer.println(t);
        }
    }

}
