package usecases.linearroad;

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

// import util.StrictPanePatternGenerator;
import util.ChangeThreadLogger;
import util.ThreadCPUMonitor;

import woost.WoostAggregate;
import woost.WoostAggregateWithPane;
import woost.RestartWoostAggregateWithPane;
import woost.StrictWoostAggregateWithPane;

public class QueryCountConsecutiveStops {
    private static final Logger logger = LogManager.getLogger(QueryCountConsecutiveStops.class);

    // for change the (wa, ws) pair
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
        options.addOption("policy", "policy", true, "Reconfiguration policy");
        options.addOption("watermark", "watermarkInterval", true, "watermark interval");
        options.addOption("initialwa", "initialwa", true, "Initial window size for the experiment");
        options.addOption("initialws", "initialws", true, "initial window size for the experiment");

        options.addOption("outOforder", "outOfOrder", true, "Generate out-of-order ts");
        options.addOption("maxSkewMs", "maxSkewMs", true, "Max back of out-of-order in ms");
        options.addOption("latenessMs", "allowedLatenessMs", true, "Allowed lateness (for watermark) in ms");
        options.addOption("tsMills", "tsMills", true, "Event time units");

        CommandLineParser parser = new DefaultParser();
        CommandLine cmd = parser.parse(options, args);

        String reportFolder = cmd.getOptionValue("s");
        String inputFile = cmd.getOptionValue("i");
        boolean paneEnabled = Boolean.parseBoolean(cmd.getOptionValue("e", "false"));
        // long paneBased = Long.parseLong(cmd.getOptionValue("d", String.valueOf(Long.MAX_VALUE)));
        long experimentLength = Long.parseLong(cmd.getOptionValue("l"));
        String outPath = cmd.getOptionValue("o", "");
        boolean writeOut = outPath.equals("") ? false : true;
        InjectorType type = InjectorType.valueOf(cmd.getOptionValue("t", String.valueOf(InjectorType.FIXEDRATE)));
        long nanoSleep = Long.valueOf(cmd.getOptionValue("n", String.valueOf(0)));
        String policy = cmd.getOptionValue("policy", "restart").toLowerCase();
        long watermarkInterval = Long.parseLong(cmd.getOptionValue("watermark"));

        boolean tsMills = Boolean.parseBoolean(cmd.getOptionValue("tsMills", "true"));
        boolean outOfOrder = Boolean.parseBoolean(cmd.getOptionValue("outOfOrder", "false"));
        long maxSkewMs = Long.parseLong(cmd.getOptionValue("maxSkewMs", "1000"));
        long allowedLatenessMs = Long.parseLong(cmd.getOptionValue("lateness", "0"));

        // set metrics before any operators are added
        LiebreContext.setUserMetrics(Metrics.file(reportFolder));

        Query q = new Query();
        
        Source<TupleInput> s = q.addBaseSource("in", new SourceReadFromFile(inputFile, type, nanoSleep, watermarkInterval, tsMills, outOfOrder, maxSkewMs, allowedLatenessMs));
        logger.debug("using SourceReadFromFile -> inputFile: " + inputFile + ", watermarkInterval: " + watermarkInterval + ", tsMills: " + tsMills + ", outOfOrder: " + outOfOrder + ", maxSkewMs: " + maxSkewMs + ", allowedLateness: " + allowedLatenessMs);
        // boolean useLive = "live".equalsIgnoreCase(inputFile);
        // if (useLive) {
        //     // set ts unit --> important!!
        //     s = q.addBaseSource("in", new SourceReadFromFile(type, nanoSleep, watermarkInterval, tsMills, outOfOrder, maxSkewMs, allowedLatenessMs));
        //     logger.debug("using SourceReadFromFile -> watermarkInterval: " + watermarkInterval + ", tsMills: " + tsMills + ", outOfOrder: " + outOfOrder + ", maxSkewMs: " + maxSkewMs + ", allowedLateness: " + allowedLatenessMs);
        // } else {
        //     s = q.addBaseSource("in", new SourceReadFromFile(inputFile, type, nanoSleep, watermarkInterval, tsMills, outOfOrder, maxSkewMs, allowedLatenessMs));
        //     logger.debug("using SourceReadFromFile -> inputFile: " + inputFile + ", watermarkInterval: " + watermarkInterval + ", tsMills: " + tsMills + ", outOfOrder: " + outOfOrder + ", maxSkewMs: " + maxSkewMs + ", allowedLateness: " + allowedLatenessMs);
        // }

        // AtomicReference<Operator<TupleInput, TupleCarStops>> aggRef = new AtomicReference<>();
        Operator<TupleInput, TupleCarStops> agg = null;
        // Thread reconfigThread = null;

        ChangeThreadLogger.init(reportFolder + "/changeThread.trace.csv");
        ThreadCPUMonitor threadCPUMonitor = new ThreadCPUMonitor(Arrays.asList("in", "agg","out"));
        threadCPUMonitor.createStatistics();

        if (paneEnabled) {
            List<Long> waList = Arrays.stream(cmd.getOptionValue("wa").split(",")).map(Long::parseLong).collect(Collectors.toList());
            List<Long> wsList = Arrays.stream(cmd.getOptionValue("ws").split(",")).map(Long::parseLong).collect(Collectors.toList());
            long initialwa = Long.parseLong(cmd.getOptionValue("initialwa"));
            long initialws = Long.parseLong(cmd.getOptionValue("initialws"));
            // long interval = Long.parseLong(cmd.getOptionValue("p"));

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
            WindowParam initialParam = new WindowParam(initialwa, initialws);

            if (policy.equals("strict")) {
                logger.debug("StrictPanePatternGenerator is initialized with " + policy + " policy");
                ChangeThreadLogger.log("QuerySynthetic-init", initialParam.wa, initialParam.ws);

                long maxWS = wsList.stream().max(Long::compare).get();
                agg = q.addOperator(new StrictWoostAggregateWithPane<>(
                "agg", 0, 1, initialParam.ws, initialParam.wa, new WindowLinearCounter(), maxWS, waList, wsList, outOfOrder));
                logger.debug("using StrictWoostAggregateWithPane, initial wa/ws: " + initialParam.wa + "/" + initialParam.ws + " with maxWS = " + maxWS);

                // reconfig thread
                // aggRef.set(agg);
                // reconfigThread = null;
                // reconfigThread = createReconfigThread(paramCombos, interval, aggRef, policy);
            } else if (policy.equals("restart")) {
                logger.debug("RestartWoostAggregateWithPane is initialized with " + policy + " policy");
                ChangeThreadLogger.log("QuerySynthetic-init", initialParam.wa, initialParam.ws);

                agg = q.addOperator(new RestartWoostAggregateWithPane<>(
                "agg", 0, 1, initialParam.ws, initialParam.wa, new WindowLinearCounter(), outOfOrder));
                logger.debug("using RestartWoostAggregateWithPane, initial wa/ws: " + initialParam.wa + "/" + initialParam.ws);

                // reconfig thread
                // aggRef.set(agg);
                // reconfigThread = null;
                // reconfigThread = createReconfigThread(paramCombos, interval, aggRef, policy);
            } else if (policy.equals("preliminary")) {
                ChangeThreadLogger.log("QuerySynthetic-init", initialParam.wa, initialParam.ws);

                agg = q.addOperator(new WoostAggregateWithPane<>(
                    "agg", 0, 1, initialParam.ws, initialParam.wa, new WindowLinearCounter()));
                
                // no reconfig
                // aggRef.set(agg);
                // reconfigThread = null;
                logger.debug("using WoostAggregateWithPane with fixed wa/ws: " + initialParam.wa + "/" + initialParam.ws + " for policy " + policy);
            } else {
                throw new IllegalArgumentException("unknown policy: " + policy);
            }
        } else {
            long wa = Long.parseLong(cmd.getOptionValue("wa"));
            long ws = Long.parseLong(cmd.getOptionValue("ws"));
            ChangeThreadLogger.log("QuerySynthetic-init", wa, ws);
            
            agg = q.addOperator(new WoostAggregate<>("agg", 0, 1, ws, wa, new WindowLinearCounter(), outOfOrder));
            logger.debug("using WoostAggregate with fixed wa/ws: " + wa + "/" + ws);
        }

        Sink<TupleCarStops> o1 = q.addSink(new SinkLogAndLatency("out", new SinkFunction<TupleCarStops>() {
            @Override
            public void accept(TupleCarStops arg0) {
            }

        }, writeOut, outPath));

        q.connect(s, agg).connect(agg, o1);

        q.activate();
        threadCPUMonitor.startMonitoring();

        Util.sleep(experimentLength);

        ChangeThreadLogger.close();
        threadCPUMonitor.stopMonitoring();
        q.deActivate();

        // logger.debug("experiment finished, exiting JVM");
        // System.exit(0); // force JVM to exit
    }

}




// package usecases.linearroad;

// import java.io.File;
// import java.io.IOException;
// import java.io.PrintStream;
// import java.util.ArrayList;
// import java.util.Arrays;
// import java.util.List;
// import java.util.stream.Collectors;
// import java.io.OutputStream;
// import java.util.concurrent.atomic.AtomicReference;

// import org.apache.commons.cli.CommandLine;
// import org.apache.commons.cli.CommandLineParser;
// import org.apache.commons.cli.DefaultParser;
// import org.apache.commons.cli.Option;
// import org.apache.commons.cli.Options;
// import org.apache.commons.cli.ParseException;
// import org.apache.logging.log4j.LogManager;
// import org.apache.logging.log4j.Logger;

// import common.metrics.Metrics;
// import common.util.Util;
// import component.operator.Operator;
// import component.sink.Sink;
// import component.sink.SinkFunction;
// import component.source.Source;
// import component.source.SourceFunction;
// import query.LiebreContext;
// import query.Query;

// import util.StrictPanePatternGenerator;
// import woost.WoostAggregate;
// import woost.RestartWoostAggregateWithPane;
// import woost.StrictWoostAggregateWithPane;

// public class QueryCountConsecutiveStops {
//     private static final Logger logger = LogManager.getLogger(QueryCountConsecutiveStops.class);

//     // for (wa, ws) pair
//     static class WindowParam {
//         public long wa, ws;
//         public WindowParam(long wa, long ws) {
//             this.wa = wa;
//             this.ws = ws;
//         }
//     }

//     public static void main(String[] args) throws InterruptedException, ParseException, IOException {
//         logger.debug("Starting the application ... ");

//         Options options = new Options();
//         options.addOption("i", "inputFile", true, "Input file path");
//         options.addOption("s", "statsFolder", true, "Output folder for stats");
//         options.addOption("h", "help", false, "Print usage");
//         options.addOption("e", "paneEnabled", true, "Defines whether pane should be enabled or not");
//         // options.addOption("pa", "paneBased", true, "Defines the pane-based window");
//         options.addOption("l", "experimentLength", true, "Length of the experiment in milliseconds");
//         options.addOption("wa", "windowAdvance", true, "Aggregate's window advance");
//         options.addOption("ws", "windowSize", true, "Aggregate's window size");
//         options.addOption("o", "outputFile", true, "File to output tuples");
//         options.addOption("t", "injectorType", true, "Type of injector");
//         options.addOption("n", "nanoSleep", true, "Sleeptime between sends in nanoseconds");
//         options.addOption("p", "period", true, "Interval in ms for switching wa/ws");
//         options.addOption("policy", "policy", true, "Reconfiguration policy");
//         options.addOption("watermark", "watermarkInterval", true, "watermark interval");

//         CommandLineParser parser = new DefaultParser();
//         CommandLine cmd = parser.parse(options, args);

//         String reportFolder = cmd.getOptionValue("s");
//         String inputFile = cmd.getOptionValue("i");
//         boolean paneEnabled = Boolean.parseBoolean(cmd.getOptionValue("e", "false"));
//         // long paneBased = Long.parseLong(cmd.getOptionValue("d", String.valueOf(Long.MAX_VALUE)));
//         long experimentLength = Long.parseLong(cmd.getOptionValue("l"));
//         long interval = Long.parseLong(cmd.getOptionValue("p"));
//         String outPath = cmd.getOptionValue("o", "");
//         boolean writeOut = outPath.equals("") ? false : true;
//         InjectorType type = InjectorType.valueOf(cmd.getOptionValue("t", String.valueOf(InjectorType.FIXEDRATE)));
//         long nanoSleep = Long.valueOf(cmd.getOptionValue("n", String.valueOf(0)));
//         String policy = cmd.getOptionValue("policy", "restart").toLowerCase();
//         long watermarkInterval = Long.parseLong(cmd.getOptionValue("watermark"));

//         List<Long> waList = Arrays.stream(cmd.getOptionValue("wa").split(",")).map(Long::parseLong).collect(Collectors.toList());
//         List<Long> wsList = Arrays.stream(cmd.getOptionValue("ws").split(",")).map(Long::parseLong).collect(Collectors.toList());
//         long maxWS = wsList.stream().max(Long::compare).get();

//         if (waList.isEmpty() || wsList.isEmpty()) {
//             throw new IllegalArgumentException("wa and ws lists cannot be empty!");
//         }

//         // initialize and generate all combinations of (wa, ws)
//         List<WindowParam> paramCombos = new ArrayList<>();
//         for (long wa: waList) {
//             for (long ws: wsList) {
//                 paramCombos.add(new WindowParam(wa, ws));
//             }
//         }

//         // use the first combo for initial config
//         WindowParam initialParam = paramCombos.get(0);

//         LiebreContext.setUserMetrics(Metrics.file(reportFolder));

//         if (policy.equals("strict")) {
//             // generate general pane pattern for all (wa, ws) pairs
//             List<int[]> wawsListForPaneGenerator = paramCombos.stream()
//             .map(p -> new int[]{(int)p.wa, (int)p.ws})
//             .collect(Collectors.toList());
//             StrictPanePatternGenerator.init(wawsListForPaneGenerator);
//             logger.debug("StrictPanePatternGenerator initialized with " + policy + " policy");
//         } else {
//             logger.debug("Skipping StrictPanePatternGenrator initialization (policy = " + policy + ")");
//         }

//         Query q = new Query();

//         Source<TupleInput> s = q.addBaseSource("in", new SourceReadFromFile(inputFile, type, nanoSleep, watermarkInterval));

//         AtomicReference<Operator<TupleInput, TupleCarStops>> aggRef = new AtomicReference<>();
//         Operator<TupleInput, TupleCarStops> agg = null;

//         if (paneEnabled) {
//             if (policy.equals("strict")) {
//                 agg = q.addOperator(new StrictWoostAggregateWithPane<>(
//                 "agg", 0, 1, initialParam.ws, initialParam.wa, new WindowCountStops(), maxWS));
//                 logger.debug("using StrictWoostAggregateWithPane, initial wa/ws: " + initialParam.wa + "/" + initialParam.ws);
//             } else {
//                 agg = q.addOperator(new RestartWoostAggregateWithPane<>(
//                 "agg", 0, 1, initialParam.ws, initialParam.wa, new WindowCountStops()));
//                 logger.debug("using RestartWoostAggregateWithPane, initial wa/ws: " + initialParam.wa + "/" + initialParam.ws);
//             }
//             aggRef.set(agg);
//         }

//         Sink<TupleCarStops> o1 = q.addSink(new SinkLogAndLatency("out", new SinkFunction<TupleCarStops>() {
//             @Override
//             public void accept(TupleCarStops arg0) {
//             }

//         }, writeOut, outPath));

//         q.connect(s, agg).connect(agg, o1);

//         // reconfig thread to switch wa/ws periodically
//         Thread reconfigThread = new Thread(() -> {
//             int index = 1;

//             while(true) {
//                 try {
//                     Thread.sleep(interval);
//                 } catch (InterruptedException e) {
//                     break;
//                 }
                
//                 WindowParam param = paramCombos.get(index);
//                 Operator<TupleInput, TupleCarStops> op = aggRef.get();
//                 if (policy.equals("strict") && op instanceof StrictWoostAggregateWithPane) {
//                     ((StrictWoostAggregateWithPane<TupleInput, TupleCarStops>) op).setWindowParams(param.ws, param.wa);
//                     logger.debug("policy " + policy + ": switched wa/ws to " + param.wa + "/" + param.ws);
//                 } else if (policy.equals("restart") && op instanceof RestartWoostAggregateWithPane) {
//                     ((RestartWoostAggregateWithPane<TupleInput, TupleCarStops>) op).setWindowParams(param.ws, param.wa);
//                     logger.debug("policy " + policy + ": switched wa/ws to " + param.wa + "/" + param.ws);
//                 }
//                 index = (index + 1) % paramCombos.size();
//             }
//         });

//         q.activate();
//         reconfigThread.start();
//         Util.sleep(experimentLength);
//         q.deActivate();
//         reconfigThread.interrupt();
//         // reconfigThread.join(); // ensure main thread waits for the child thread to finish before exiting
//     }

// }
