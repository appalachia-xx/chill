package linearroad;

import java.io.File;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;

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

    public static void main(String[] args) throws ParseException {

        Options options = new Options();
        options.addOption("i", "inputFile", true, "Input file path");
        options.addOption("s", "statsFolder", true, "Output folder for stats");
        options.addOption("h", "help", false, "Print usage");
        options.addOption("c", "compressionEnabled", true, "Defines whether compression should be enabled or not");
        options.addOption("d", "compressionThreshold", true, "Defines the compression threshold");

        // long heapSize = Runtime.getRuntime().totalMemory();
        // System.out.println("Heap Size = " + heapSize);

        CommandLineParser parser = new DefaultParser();
        CommandLine cmd = parser.parse(options, args);
        String reportFolder = cmd.getOptionValue("s");
        String inputFile = cmd.getOptionValue("i");

        LiebreContext.setUserMetrics(Metrics.file(reportFolder));

        Query q = new Query();

        Source<TupleInput> s = q.addBaseSource("in", new SourceReadFromFile(inputFile));

        Operator<TupleInput, TupleCarStops> agg = q
                .addOperator(new WoostAggregate<TupleInput, TupleCarStops>("agg", 0, 1, 60L * 60L * 1L, 60L * 1L,
                        new WindowCountStops()));

        Sink<TupleCarStops> o1 = q.addSink(new SinkLogAndLatency("out", new SinkFunction<TupleCarStops>() {

            @Override
            public void accept(TupleCarStops arg0) {
            }

        }));

        q.connect(s, agg).connect(agg, o1);

        q.activate();
        Util.sleep(1200000);
        q.deActivate();
    }

}
