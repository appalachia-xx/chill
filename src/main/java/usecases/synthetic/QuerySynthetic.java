package usecases.synthetic;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.atomic.AtomicReference;

import org.apache.commons.cli.CommandLine;
import org.apache.commons.cli.CommandLineParser;
import org.apache.commons.cli.DefaultParser;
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
import query.LiebreContext;
import query.Query;

import util.ChangeThreadLogger;
import util.OperatorCostProfiler;
import util.ThreadCPUMonitor;

import woost.WoostAggregate;
import woost.WoostAggregateWithPane;
import woost.WoostTimeWindow;
import woost.RestartWoostAggregateWithPane;
import woost.StrictWoostAggregateWithPane;

public class QuerySynthetic {
    private static final Logger logger = LogManager.getLogger(QuerySynthetic.class);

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
        options.addOption("disorderProb", "disorderProb", true, "Probability of disordered tuple's ts");
        options.addOption("agg", "aggregator", true, "aggregator: counter/heavy");

        options.addOption("pairs", "pairs", true, "(wa,ws) is pair or product");
        options.addOption("comboMode", "comboMode", true, "combination mode: product or pair");

        CommandLineParser parser = new DefaultParser();
        CommandLine cmd = parser.parse(options, args);

        String reportFolder = cmd.getOptionValue("s");
        String inputFile = cmd.getOptionValue("i");
        boolean paneEnabled = Boolean.parseBoolean(cmd.getOptionValue("e", "false"));
        long experimentLength = Long.parseLong(cmd.getOptionValue("l"));
        long interval = Long.parseLong(cmd.getOptionValue("p"));
        String outPath = cmd.getOptionValue("o", "");
        boolean writeOut = outPath.equals("") ? false : true;
        InjectorType type = InjectorType.valueOf(cmd.getOptionValue("t", String.valueOf(InjectorType.FIXEDRATE)));
        long nanoSleep = Long.valueOf(cmd.getOptionValue("n", String.valueOf(0)));
        String policy = cmd.getOptionValue("policy", "restart").toLowerCase();
        long watermarkInterval = Long.parseLong(cmd.getOptionValue("watermark"));

        boolean tsMills = Boolean.parseBoolean(cmd.getOptionValue("tsMills", "true"));
        boolean outOfOrder = Boolean.parseBoolean(cmd.getOptionValue("outOfOrder", "false"));
        long maxSkewMs = Long.parseLong(cmd.getOptionValue("maxSkewMs", "1000"));
        long allowedLatenessMs = Long.parseLong(cmd.getOptionValue("latenessMs", "0"));
        double disorderProb = Double.parseDouble(cmd.getOptionValue("disorderProb", "0"));
        String aggType = cmd.getOptionValue("agg","counter").toLowerCase();

        // List<Long> waList = Arrays.stream(cmd.getOptionValue("wa").split(",")).map(Long::parseLong).collect(Collectors.toList());
        // List<Long> wsList = Arrays.stream(cmd.getOptionValue("ws").split(",")).map(Long::parseLong).collect(Collectors.toList());
        // long initialwa = waList.get(0);
        // long initialws = wsList.get(0);

        // if (tsMills) {
        //     waList = waList.stream().map(v -> v * 1000).collect(Collectors.toList());
        //     wsList = wsList.stream().map(v -> v * 1000).collect(Collectors.toList());
        //     initialwa *= 1000;
        //     initialws *= 1000;
        // }

        // if (waList.isEmpty() || wsList.isEmpty()) {
        //     throw new IllegalArgumentException("wa and ws lists cannot be empty!");
        // }

        // // initialize and generate all combinations of (wa, ws)
        // List<WindowParam> paramCombos = new ArrayList<>();
        // for (long wa: waList) {
        //     for (long ws: wsList) {
        //         paramCombos.add(new WindowParam(wa, ws));
        //     }
        // }
        String comboMode = cmd.getOptionValue("comboMode", "product").toLowerCase();
        List<Long> waList = new ArrayList<>();
        List<Long> wsList = new ArrayList<>();
        List<Long> runtimeWaList = new ArrayList<>(); // scaled if tsMills = true
        List<Long> runtimeWsList = new ArrayList<>(); // scaled if tsMills = true
        List<WindowParam> paramCombos = new ArrayList<>();

        if (comboMode.equals("pair")) {
            String pairsOpt = cmd.getOptionValue("pairs", "").trim();
            if (pairsOpt.isEmpty()) {
                throw new IllegalArgumentException("pairs cannot be empty when comboMode=pair");
            }

            for (String pair : pairsOpt.split(",")) {
                String[] parts = pair.trim().split(":");
                if (parts.length != 2) {
                    throw new IllegalArgumentException("invalid pair format: " + pair + ", expected wa:ws");
                }

                long wa = Long.parseLong(parts[0].trim());
                long ws = Long.parseLong(parts[1].trim());

                waList.add(wa);
                wsList.add(ws);

                long runtimeWa = tsMills ? wa * 1000 : wa;
                long runtimeWs = tsMills ? ws * 1000 : ws;

                runtimeWaList.add(runtimeWa);
                runtimeWsList.add(runtimeWs);

                paramCombos.add(new WindowParam(runtimeWa, runtimeWs));
            }
        } else {
            waList = Arrays.stream(cmd.getOptionValue("wa").split(","))
                    .map(Long::parseLong)
                    .collect(Collectors.toList());
            wsList = Arrays.stream(cmd.getOptionValue("ws").split(","))
                    .map(Long::parseLong)
                    .collect(Collectors.toList());

            if (waList.isEmpty() || wsList.isEmpty()) {
                throw new IllegalArgumentException("wa and ws lists cannot be empty!");
            }

            runtimeWaList = tsMills 
                            ? waList.stream().map(v -> v * 1000).collect(Collectors.toList())
                            : new ArrayList<>(waList);
            runtimeWsList = tsMills
                            ? wsList.stream().map(v -> v * 1000).collect(Collectors.toList())
                            : new ArrayList<>(wsList);
  
            for (long wa : runtimeWaList) {
                for (long ws : runtimeWsList) {
                    paramCombos.add(new WindowParam(wa, ws));
                }
            }
        }

        if (paramCombos.isEmpty()) {
            throw new IllegalArgumentException("No valid (wa, ws) combinations found!");
        }

        long initialwa = paramCombos.get(0).wa;
        long initialws = paramCombos.get(0).ws;
        // log all supported (wa,ws) combinations
        String supportedWindowParams = paramCombos.stream().map(p -> {
            long supportedWA = tsMills ? p.wa / 1000 : p.wa;
            long supportedWS = tsMills ? p.ws / 1000 : p.ws;
            return "(" + supportedWA + "," + supportedWS + ")";
        }).collect(Collectors.joining(" "));
        logger.debug(paramCombos.size() + " (wa,ws) combinations: " + supportedWindowParams);

        // use the first combo for initial config
        WindowParam initialParam = paramCombos.get(0);

        // set metrics before any operators are added
        LiebreContext.setUserMetrics(Metrics.file(reportFolder));

        OperatorCostProfiler.init(reportFolder + "/op_costs.csv");
        Query q = new Query();
        Source<SyntheticInput> s;
        boolean useLive = "live".equalsIgnoreCase(inputFile);
        if (useLive) {
            // set ts unit --> important!!
            s = q.addBaseSource("in", new SourceRandomLive(type, nanoSleep, watermarkInterval, tsMills, outOfOrder, maxSkewMs, allowedLatenessMs, disorderProb));
            logger.debug("using SourceRandomLive -> watermarkInterval: " + watermarkInterval + ", tsMills: " + tsMills + ", outOfOrder: " + outOfOrder + ", maxSkewMs: " + maxSkewMs + ", allowedLateness: " + allowedLatenessMs + ", disorderProb: " + disorderProb);
        } else {
            s = q.addBaseSource("in", new SourceReadFromFile(inputFile, type, nanoSleep, watermarkInterval, tsMills));
            logger.debug("using SourceReadFromFile -> inputFile: " + inputFile + ", watermarkInterval: " + watermarkInterval + ", tsMills: " + tsMills + ", outOfOrder: " + outOfOrder + ", maxSkewMs: " + maxSkewMs + ", allowedLateness: " + allowedLatenessMs);
        }

        AtomicReference<Operator<SyntheticInput, SyntheticOutput>> aggRef = new AtomicReference<>();
        Operator<SyntheticInput, SyntheticOutput> agg = null;

        ChangeThreadLogger.init(reportFolder + "/changeThread.trace.csv");
        ThreadCPUMonitor threadCPUMonitor = new ThreadCPUMonitor(Arrays.asList("in", "agg","out"));
        threadCPUMonitor.createStatistics();

        if (paneEnabled) {
            if (policy.equals("strict")) {
                logger.debug("StrictPanePatternGenerator is initialized with " + policy + " policy");
                ChangeThreadLogger.log("QuerySynthetic-init", initialParam.wa, initialParam.ws);

                WoostTimeWindow<SyntheticInput, SyntheticOutput> windowType = makeWindow(aggType, paneEnabled);
                agg = q.addOperator(new StrictWoostAggregateWithPane<>(
                "agg", 0, 1, initialParam.ws, initialParam.wa, windowType, runtimeWaList, runtimeWsList, outOfOrder, tsMills));
                logger.debug("using StrictWoostAggregateWithPane with " + windowType + ", initial wa/ws: " + initialParam.wa + "/" + initialParam.ws);
                aggRef.set(agg);
            } else if (policy.equals("restart")) {
                logger.debug("RestartWoostAggregateWithPane is initialized with " + policy + " policy");
                ChangeThreadLogger.log("QuerySynthetic-init", initialParam.wa, initialParam.ws);

                WoostTimeWindow<SyntheticInput, SyntheticOutput> windowType = makeWindow(aggType, paneEnabled);
                agg = q.addOperator(new RestartWoostAggregateWithPane<>(
                "agg", 0, 1, initialParam.ws, initialParam.wa, windowType, outOfOrder, tsMills));
                logger.debug("using RestartWoostAggregateWithPane with " + windowType + ", initial wa/ws: " + initialParam.wa + "/" + initialParam.ws);
                aggRef.set(agg);
            } else if (policy.equals("preliminary")) {
                ChangeThreadLogger.log("QuerySynthetic-init", initialParam.wa, initialParam.ws);

                WoostTimeWindow<SyntheticInput, SyntheticOutput> windowType = makeWindow(aggType, paneEnabled);
                agg = q.addOperator(new WoostAggregateWithPane<>(
                    "agg", 0, 1, initialParam.ws, initialParam.wa, windowType));
                logger.debug("using WoostAggregateWithPane with " + windowType + ", fixed wa/ws: " + initialParam.wa + "/" + initialParam.ws + " for policy " + policy);
                aggRef.set(agg);
            } else {
                throw new IllegalArgumentException("unknown policy: " + policy);
            }
        } else {
            logger.debug("WoostAggregate is initialized with SW");
            ChangeThreadLogger.log("QuerySynthetic-init", initialwa, initialws);
            
            WoostTimeWindow<SyntheticInput, SyntheticOutput> windowType = makeWindow(aggType, paneEnabled);
            agg = q.addOperator(new WoostAggregate<>("agg", 0, 1, initialws, initialwa, windowType, outOfOrder));
            logger.debug("using WoostAggregate with " + windowType + ", fixed wa/ws: " + initialwa + "/" + initialws);
        }

        Sink<SyntheticOutput> o1 = q.addSink(new SinkLogAndLatency("out", new SinkFunction<SyntheticOutput>() {
            @Override
            public void accept(SyntheticOutput arg0) {
            }

        }, writeOut, outPath));

        q.connect(s, agg).connect(agg, o1);

        // reconfig thread to switch wa/ws periodically
        Thread reconfigThread = null;
        if (paneEnabled) {
            reconfigThread = new Thread(() -> {
                int index = 1;
    
                while (!Thread.currentThread().isInterrupted()) {
                    try {
                        Thread.sleep(interval);
                    } catch (InterruptedException e) {
                        break;
                    }
    
                    WindowParam param = paramCombos.get(index);
                    Operator<SyntheticInput, SyntheticOutput> op = aggRef.get();
                    if (policy.equals("strict") && op instanceof StrictWoostAggregateWithPane) {
                        ((StrictWoostAggregateWithPane<SyntheticInput, SyntheticOutput>) op).requestSwitch(param.ws, param.wa);
                        logger.debug("policy " + policy + ": switched wa/ws to " + param.wa + "/" + param.ws);
                    } else if (policy.equals("restart") && op instanceof RestartWoostAggregateWithPane) {
                        ((RestartWoostAggregateWithPane<SyntheticInput, SyntheticOutput>) op).requestSwitch(param.ws, param.wa);
                        logger.debug("policy " + policy + ": request switched wa/ws to " + param.wa + "/" + param.ws);
                    } 
                    // else if (!paneEnabled && op instanceof WoostAggregate) {
                    //     ((WoostAggregate<SyntheticInput, SyntheticOutput>) op).setWindowParams(param.ws, param.wa);
                    //     logger.debug("nopolicy with SW: switch wa/ws to " + param.wa + "/" + param.ws);
                    // }
                    index = (index + 1) % paramCombos.size(); 
                }
            });
        }

        q.activate();
        threadCPUMonitor.startMonitoring();
        if (reconfigThread != null) reconfigThread.start();

        Util.sleep(experimentLength);

        ChangeThreadLogger.log("QuerySynthetic-supportedWindowParams, " + paramCombos.size() + " (wa,ws) combinations: " + supportedWindowParams, initialwa, initialws);
        ChangeThreadLogger.close();
        if (reconfigThread != null) reconfigThread.interrupt();
        threadCPUMonitor.stopMonitoring();
        OperatorCostProfiler.closeProfiler();
        q.deActivate();
    }

    private static WoostTimeWindow<SyntheticInput, SyntheticOutput> makeWindow(String aggType, boolean paneEnabled) {
        switch(aggType) {
            case "heavy":
                // return new WindowSynthetic(); // heavy aggregator
                return paneEnabled ? new WindowSyntheticPane() : new WindowSyntheticSW(); // heavy aggregator
            case "counter":
            default:
                return paneEnabled ? new WindowSyntheticCounterPane() : new WindowSyntheticCounterSW(); // light aggregator
        }
    }
}
