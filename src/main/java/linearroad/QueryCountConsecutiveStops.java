package linearroad;

import java.io.File;

import common.metrics.Metrics;
import common.util.Util;
import component.operator.Operator;
import component.sink.Sink;
import component.sink.SinkFunction;
import component.source.Source;
import component.source.SourceFunction;
import query.LiebreContext;
import query.Query;
import woost.WoostAggregate;

public class QueryCountConsecutiveStops {

    public static void main(String[] args) {
        final String reportFolder = args[0];
        final String inputFile = args[1];
        final String outputFile = reportFolder + File.separator + "temp.csv";

        long heapSize = Runtime.getRuntime().totalMemory();
        System.out.println("Heap Size = " + heapSize);

        LiebreContext.setUserMetrics(Metrics.file(reportFolder));

        Query q = new Query();

        Source<TupleInput> s = q.addBaseSource("in", new SourceReadFromFile(inputFile));

        Operator<TupleInput, TupleCarStops> agg = q
                .addOperator(new WoostAggregate<TupleInput, TupleCarStops>("agg", 0, 1, 60L * 60L * 1L, 60L * 10L,
                        new WindowCountStops()));

        Sink<TupleCarStops> o1 = q.addSink(new SinkLogAndLatency("out", new SinkFunction<TupleCarStops>() {

            @Override
            public void accept(TupleCarStops arg0) {
            }

        }));

        q.connect(s, agg).connect(agg, o1);

        q.activate();
        Util.sleep(120000);
        q.deActivate();
    }

}
