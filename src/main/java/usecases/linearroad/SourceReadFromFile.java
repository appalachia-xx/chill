package usecases.linearroad;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.FileReader;
import java.io.IOException;
import java.util.Random;

import org.apache.commons.lang3.Validate;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import common.metrics.Metric;
import common.util.Util;
import component.source.SourceFunction;
import query.LiebreContext;


public class SourceReadFromFile implements SourceFunction<TupleInput> {
    private Logger logger = LogManager.getLogger();

    private final String path;
    private BufferedReader reader;

    private static final long IDLE_SLEEP = 1000;
    private InjectorType type;
    private final long nanoSleep;
    private final long watermarkInterval;
    private final boolean tsMills;

    private volatile boolean done = false;
    private boolean enabled;
    private Metric injectionRateMetric;

    private final Random random = new Random();
    private long lastSendNano = 0;
    private long lastEmittedWMWallClockTS = -1; // wall clock ms when last WM was emitted
    private long maxEventTime = -1; // latest event time the tuple was emitted
    private long maxBaseEventTime = -1; // latest event time of baseTS without shifting the tuple's ts
    private long lastWMTS = Long.MIN_VALUE; // last emitted WM'ts in event  time

    // for rewind the data
    private long tsOffset = 0;
    private long rewindCount = 0;

    // for REALRATE
    private long firstInvocationTSMs = -1;
    private long firstEventTS = -1;

    // unsorted control
    private final boolean outOfOrder; // enable out of order event time ts
    private final long maxSkewMs; // max back in ms
    private final long allowedLateness; // lateness allowness in ms
    private final double disorderProb; // disorder probs from (0,1]

    // sorted constructor
    public SourceReadFromFile(String path, InjectorType type, long nanoSleep, long watermarkInterval, boolean tsMills) {
        this (path, type, nanoSleep, watermarkInterval, tsMills, false, 0L, 0L, 0);

        injectionRateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("injectionrate", "rate");
        // logger.debug("SourceRandomLive init -> injector: " + type +
        // ", watermarkInterval: " + watermarkInterval + 
        // ", injection rate: " + (nanoSleep > 0 ? (1000000000 / nanoSleep) + " t/s": "MAX SPEED") + 
        // ", tsUnit: " + (tsMills ? "ms" : "sec") + 
        // ", outOfOrder: " + outOfOrder +
        // ", maxSkewMs: " + maxSkewMs + 
        // ", allowedLatenessMs: " + allowedLatenessMs);
    }
    
    // unsorted constrcutor
    public SourceReadFromFile(String path, InjectorType type, long nanoSleep, long watermarkInterval, boolean tsMills,
                                boolean outOfOrder, long maxSkewMs, long allowedLatenessMs, double disorderProb) {
        Validate.notBlank(path, "path");
        this.path = path;
        // r = new Random();
        this.type = type;
        this.nanoSleep = nanoSleep;
        this.watermarkInterval = watermarkInterval;
        this.tsMills = tsMills;
        this.outOfOrder = outOfOrder;
        this.maxSkewMs = maxSkewMs;
        this.allowedLateness = Math.max(0L, allowedLatenessMs);
        this.disorderProb = Math.max(0.0, Math.min(1.0, disorderProb));

        injectionRateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("injectionrate", "rate");
        logger.debug("SourceRandomLive init -> injector: " + type +
        " watermarkInterval: " + watermarkInterval + 
        ", injection rate: " + (nanoSleep > 0 ? (1000000000 / nanoSleep) + " t/s": " MAX SPEED") + 
        ", tsUnit: " + (tsMills ? "ms" : "sec") + 
        ", outOfOrder: " + outOfOrder +
        ", maxSkewMs: " + maxSkewMs + 
        ", allowedLatenessMs: " + allowedLatenessMs + 
        ", disorderProb: " + disorderProb);
    }

    @Override
    public TupleInput get() {
        if (done) {
            logger.debug("finished processing input, sleeping...");
            Util.sleep(IDLE_SLEEP);
            return null;
        }
        String t = readNextLine();
        // prevent 'null' from being passed to 'fromReading()'
        if (t == null) {
            logger.warn("(no more data to read, stop source.) skipping null input line");
            done = true;
            return null;
        }

        TupleInput result = TupleInput.fromReading(t);
        if (result == null) {
            return null;
        }
        // apply tsOffset
        result.setTimestamp(result.getTimestamp() + tsOffset);

        // update maxEventTime
        if (result.getTimestamp() > maxEventTime) {
            maxEventTime = result.getTimestamp();
        }
        // logger.debug("Source emitted tuple: " + result);

        switch (type) {
            case FIXEDRATE:
                if (nanoSleep > 0) {
                    if (lastSendNano == 0) {
                        lastSendNano = System.nanoTime(); // first tuple
                    } else {
                        long targetNano = lastSendNano + nanoSleep; // the ideal sending time for the next tuple
                        long sleepTime = targetNano - System.nanoTime();
                        if (sleepTime > 0) {
                            try {
                                Thread.sleep(sleepTime / 1000000, (int) (sleepTime % 1000000));
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        lastSendNano = targetNano;
                    }
                } else {
                    // nanoSleep == 0: don't sleep, send at max speed
                }
                break;
            case REALRATE:
                long currentEventTS = tsMills ? System.currentTimeMillis(): (System.currentTimeMillis() / 1000L);
                if (firstInvocationTSMs == -1) {
                    firstInvocationTSMs = System.currentTimeMillis();
                }
                if (firstEventTS == -1) {
                    firstEventTS = currentEventTS;
                }

                // busy wait until walclock time elasped >= eventtime elapsed
                while ((System.currentTimeMillis() - firstInvocationTSMs) < ((currentEventTS - firstEventTS) * (tsMills ? 1L : 1000L))) {
                    // busy wait
                }
                break;
            default:
                break;
        }

        // generate a watermark every 200 ms in wallclock time
        if (lastEmittedWMWallClockTS == -1) {
            lastEmittedWMWallClockTS = System.currentTimeMillis();
        }

        if (System.currentTimeMillis() - lastEmittedWMWallClockTS >= watermarkInterval) {
            long allowedLatenessUnits = tsMills ? allowedLateness : (allowedLateness / 1000L);
            long watermarkTSCandidate = (maxEventTime >= 0) ? (maxEventTime - allowedLatenessUnits) : (tsMills ? System.currentTimeMillis() : (System.currentTimeMillis() / 1000L));
            long watermarkTS = Math.max(lastWMTS, watermarkTSCandidate);

            TupleInput watermark = TupleInput.newWatermark(watermarkTS);
            lastWMTS = watermarkTS;
            lastEmittedWMWallClockTS = System.currentTimeMillis();
            logger.debug("source emitted watermark: " + watermark);
            return watermark; // not counted in the injectionrate
        }

        // disorder the normal tuple
        long baseTS = result.getTimestamp();
        if (baseTS > maxBaseEventTime) {
            maxBaseEventTime = baseTS;
        }
        long ts;
        // boolean shouldDisorder = outOfOrder && maxSkewMs > 0 && random.nextDouble() < disorderProb;
        // if (shouldDisorder) {
        //     // unsorted ts
        //     long maxSkewUnits = tsMills ? maxSkewMs : (maxSkewMs / 1000L);
        //     if (maxSkewUnits <= 0) {
        //         ts = baseTS;
        //     } else {
        //         long disorderTS = random.nextInt((int)(maxSkewUnits + 1)); // random within [0,maxSkewUnits] as how much the ts is back
        //         // long disorderTS = nextLongBound(random, maxSkewUnits + 1);
        //         ts = baseTS + disorderTS; // ts within [baseT, baseTS + maxSkewUnits]
        //         logger.debug("disorderTS = " + disorderTS + ", tuple's ts (" + ts + ") = System.currentTimeMillis (" + baseTS + ") + disorderTS (" + disorderTS + ")");
        //         // ts = baseTS - maxSkewUnits;
        //         if (ts < 0) {
        //             ts = 0; // avoid negative ts
        //         }
        //     }
        // } else {
        //     // sorted ts
        //     ts = baseTS;
        //     logger.debug("sorted/unchanged ts: " + ts);
        // }
        ts = baseTS;
        // logger.debug("tuple's ts: " + ts);

        result.setTimestamp(ts); // write back the final ts

        // update the maxEventTime again (for the watermark)
        if (ts > maxEventTime) {
            maxEventTime = ts;
        }

        injectionRateMetric.record(1);
        return result;
    }

    private String readNextLine() {
        if (reader == null) {
            logger.warn("bufferdReader is not initialized, file might be misssing");
            done = true;
            return null;
        }

        String nextLine = null;
        try {
            nextLine = reader.readLine();
            // logger.debug("read line from file: " + nextLine);
            if (nextLine == null) {
                // only suitable for the FIXEDRATE
                rewindCount++;
                logger.warn("end of the file reached, rewinding to the beginning, rewindCount = " + rewindCount);

                long offsetToAdd = maxEventTime - tsOffset + 1;
                tsOffset += offsetToAdd;
                logger.debug("offsetToAdd: " + offsetToAdd + ", tsOffset updated to: " + tsOffset);

                reader.close(); // close old BufferdReader

                reader = new BufferedReader(new FileReader(path)); // reopen the file
                nextLine = reader.readLine(); // re-read the first line
            }
        } catch (IOException e) {
            logger.warn("text Source failed to read", e);
            done = true;
        }
        // done = (nextLine == null);
        return nextLine;
    }

    @Override
    public boolean isInputFinished() {
        return done;
    }

    @Override
    public void enable() {
        try {
            this.reader = new BufferedReader(new FileReader(path));
        } catch (FileNotFoundException e) {
            throw new IllegalArgumentException(String.format("file not found: %s", path));
        }
        this.enabled = true;
        injectionRateMetric.enable();
    }

    @Override
    public boolean isEnabled() {
        return enabled;
    }

    @Override
    public void disable() {
        this.enabled = false;
        try {
            this.reader.close();
        } catch (IOException e) {
            logger.warn("problem closing file {}: {}", path, e);
        }
        injectionRateMetric.disable();
    }

    @Override
    public boolean canRun() {
        return !done;
    }

}
