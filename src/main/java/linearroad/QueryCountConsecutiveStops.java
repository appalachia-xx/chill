package linearroad;

import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
import org.apache.commons.cli.Option;
import org.apache.commons.cli.Options;
import org.apache.commons.cli.ParseException;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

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
import woost.WoostAggregateWithPane;

public class QueryCountConsecutiveStops {
    private static final Logger logger = LogManager.getLogger(QueryCountConsecutiveStops.class);

    // for (wa, ws) pair
    static class WindowParam {
        public long wa, ws;
        public WindowParam(long wa, long ws) {
            this.wa = wa;
            this.ws = ws;
        }
    }

    public static void main(String[] args) throws InterruptedException, ParseException, IOException {
        logger.debug("Starting the application ... ");

        Options options = new Options();
        options.addOption("i", "inputFile", true, "Input file path");
        options.addOption("s", "statsFolder", true, "Output folder for stats");
        options.addOption("h", "help", false, "Print usage");
        options.addOption("e", "paneEnabled", true, "Defines whether pane should be enabled or not");
        // options.addOption("pa", "paneBased", true, "Defines the pane-based window");
        options.addOption("l", "experimentLength", true, "Length of the experiment in milliseconds");
        options.addOption("wa", "windowAdvance", true, "Aggregate's window advance");
        options.addOption("ws", "windowSize", true, "Aggregate's window size");
        options.addOption("o", "outputFile", true, "File to output tuples");
        options.addOption("t", "injectorType", true, "Type of injector");
        options.addOption("n", "nanoSleep", true, "Sleeptime between sends in nanoseconds");
        options.addOption("p", "period", true, "Interval in ms for switching wa/ws");

        CommandLineParser parser = new DefaultParser();
        CommandLine cmd = parser.parse(options, args);

        String reportFolder = cmd.getOptionValue("s");
        String inputFile = cmd.getOptionValue("i");
        boolean paneEnabled = Boolean.parseBoolean(cmd.getOptionValue("e", "false"));
        // long paneBased = Long.parseLong(cmd.getOptionValue("d", String.valueOf(Long.MAX_VALUE)));
        long experimentLength = Long.parseLong(cmd.getOptionValue("l"));
        long interval = Long.parseLong(cmd.getOptionValue("p"));
        // long wa = Long.parseLong(cmd.getOptionValue("wa"));
        // long ws = Long.parseLong(cmd.getOptionValue("ws"));
        String outPath = cmd.getOptionValue("o", "");
        boolean writeOut = outPath.equals("") ? false : true;
        InjectorType type = InjectorType.valueOf(cmd.getOptionValue("t", String.valueOf(InjectorType.FIXEDRATE)));
        long nanoSleep = Long.valueOf(cmd.getOptionValue("n", String.valueOf(0)));

        // AtomicReference<Operator<TupleInput, TupleCarStops>> aggRef = new AtomicReference<>();
        // AtomicReference<Long> latestEventTime = new AtomicReference<>(0L); // record the latest event time

        List<Long> waList = Arrays.stream(cmd.getOptionValue("wa").split(",")).map(Long::parseLong).collect(Collectors.toList());
        List<Long> wsList = Arrays.stream(cmd.getOptionValue("ws").split(",")).map(Long::parseLong).collect(Collectors.toList());

        if (waList.isEmpty() || wsList.isEmpty()) {
            throw new IllegalArgumentException("wa and ws lists cannot be empty!");
        }

        // initialize and generate all combinations of (wa, ws)
        List<WindowParam> paramCombos = new ArrayList<>();
        for (long wa: waList) {
            for (long ws: wsList) {
                paramCombos.add(new WindowParam(wa, ws));
            }
        }

        // use the first combo for initial config
        WindowParam initialParam = paramCombos.get(0);

        LiebreContext.setUserMetrics(Metrics.file(reportFolder));

        Query q = new Query();

        Source<TupleInput> s = q.addBaseSource("in", new SourceReadFromFile(inputFile, type, nanoSleep));

        AtomicReference<Operator<TupleInput, TupleCarStops>> aggRef = new AtomicReference<>();
        Operator<TupleInput, TupleCarStops> agg = null;

        if (paneEnabled) {
            agg = q.addOperator(new WoostAggregateWithPane<>(
                "agg", 0, 1, initialParam.ws, initialParam.wa, new WindowCountStops()));
            logger.debug("initial wa/ws: " + initialParam.wa + "/" + initialParam.ws);
            aggRef.set(agg);
        }

        Sink<TupleCarStops> o1 = q.addSink(new SinkLogAndLatency("out", new SinkFunction<TupleCarStops>() {
            @Override
            // public void accept(TupleCarStops tcs) {
            //     latestEventTime.set(tcs.getTimestamp()); // update event time when processing every tuple in the sink
            // }
            public void accept(TupleCarStops arg0) {
            }

        }, writeOut, outPath));

        q.connect(s, agg).connect(agg, o1);

        // reconfig thread to switch wa/ws periodically
        Thread reconfigThread = new Thread(() -> {
            int index = 0;
            boolean skipFirst = true; // skip the first switch for the initial wa/ws 
            
            // long lastEventTime = 0;
            // try {
            //     while (!Thread.currentThread().isInterrupted()) {
            //         long currentEventTime = latestEventTime.get();
            //         logger.debug("current event time: " +currentEventTime + ", waiting for: " + (lastEventTime + interval));
            //         if (currentEventTime >= (lastEventTime + interval)) {
            //             lastEventTime = currentEventTime;
    
            //             WindowParam param = paramCombos.get(index);
            //             if (skipFirst && param.wa == initialParam.wa && param.ws == initialParam.ws) {
            //                 logger.debug("skip reconfig for initial wa/ws: " + param.wa + "/" + param.ws + " at event time " + currentEventTime);
            //             } else {
            //                 Operator<TupleInput, TupleCarStops> op = aggRef.get();
            //                 if (op instanceof WoostAggregateWithPane) {
            //                     ((WoostAggregateWithPane<TupleInput,TupleCarStops>) op).setWindowParams(param.ws, param.wa);
            //                     logger.debug("switched wa/ws to " + param.wa + "/" + param.ws + " at event time " + currentEventTime);
            //                 }
            //             }
            //             skipFirst = false;
            //             index = (index + 1) % paramCombos.size();
            //         }
            //         Thread.sleep(10); // small sleep to avoid busy waiting
            //     }
            // } catch (InterruptedException e) {
            //     Thread.currentThread().interrupt(); // preserve interrupt status
            //     logger.debug("reconfiguration thread interrupted and terminating.");
            // }

            while(true) {
                try {
                    Thread.sleep(interval);
                } catch (InterruptedException e) {
                    break;
                }
                WindowParam param = paramCombos.get(index);
                if (skipFirst && param.wa == initialParam.wa && param.ws == initialParam.ws) {
                    logger.debug("skip reconfig for initial wa/ws: " + param.wa + "/" + param.ws);
                } else {
                    Operator<TupleInput, TupleCarStops> op = aggRef.get();
                    if (op instanceof WoostAggregateWithPane) {
                        ((WoostAggregateWithPane<TupleInput, TupleCarStops>) op).setWindowParams(param.ws, param.wa);
                        logger.debug("switched wa/ws to " + param.wa + "/" + param.ws);
                    }
                }
                skipFirst = false;
                index = (index + 1) % paramCombos.size();
            }
        });

        q.activate();
        reconfigThread.start();
        Util.sleep(experimentLength);
        q.deActivate();
        reconfigThread.interrupt();
        // reconfigThread.join(); // ensure main thread waits for the child thread to finish before exiting
    }

}
