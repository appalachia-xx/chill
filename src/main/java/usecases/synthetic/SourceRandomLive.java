package usecases.synthetic;

import java.util.Random;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import common.metrics.Metric;
import common.util.Util;
import component.source.SourceFunction;
import query.LiebreContext;


public class SourceRandomLive implements SourceFunction<SyntheticInput> {
    public Logger logger = LogManager.getLogger();

    private static final long IDLE_SLEEP = 1000;
    private final InjectorType type;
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

    // for REALRATE
    private long firstInvocationTSMs = -1;
    private long firstEventTS = -1;

    // unsorted control
    private final boolean outOfOrder; // enable out of order event time ts
    private final long maxSkewMs; // max back in ms
    private final long allowedLatenessMs; // lateness allowness in ms
    private final double disorderProb; // disorder probs from [0,1]

    // sorted constructor
    public SourceRandomLive(InjectorType type, long nanoSleep, long watermarkInterval, boolean tsMills) {
        this (type, nanoSleep, watermarkInterval, tsMills, false, 0L, 0L, 0);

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
    public SourceRandomLive(InjectorType type, long nanoSleep, long watermarkInterval, boolean tsMills,
                                boolean outOfOrder, long maxSkewMs, long allowedLatenessMs, double disorderProb) {
        this.type = type;
        this.nanoSleep = nanoSleep;
        this.watermarkInterval = watermarkInterval;
        this.tsMills = tsMills;
        this.outOfOrder = outOfOrder;
        this.maxSkewMs = maxSkewMs;
        this.allowedLatenessMs = Math.max(0L, allowedLatenessMs);
        this.disorderProb = Math.max(0.0, Math.min(1.0, disorderProb));
        
        injectionRateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("injectionrate", "rate");
        logger.debug("SourceRandomLive init -> injector: " + type +
                    " watermarkInterval: " + watermarkInterval + 
                    ", injection rate: " + (nanoSleep > 0 ? (1000000000 / nanoSleep) + "t/s": "MAX SPEED") + 
                    ", tsUnit: " + (tsMills ? "ms" : "sec") + 
                    ", outOfOrder: " + outOfOrder +
                    ", maxSkewMs: " + maxSkewMs + 
                    ", allowedLatenessMs: " + allowedLatenessMs + 
                    ", disorderProb: " + disorderProb);
    }
    
    public SyntheticInput get() {
        if (done) {
            logger.debug("finished processing input, sleeping...");
            Util.sleep(IDLE_SLEEP);
            return null;
        }

        switch (type) {
            case FIXEDRATE:
                if (nanoSleep > 0) {
                    if (lastSendNano == 0) {
                        lastSendNano = System.nanoTime(); // first tuple
                    } else {
                        long targetNano = lastSendNano + nanoSleep;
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
        }
        
        // generate a watermark every 200 ms in wallclock time
        if (lastEmittedWMWallClockTS == -1) {
            lastEmittedWMWallClockTS = System.currentTimeMillis();
        }

        if (System.currentTimeMillis() - lastEmittedWMWallClockTS >= watermarkInterval) {
            long allowedLatenessUnits = tsMills ? allowedLatenessMs : (allowedLatenessMs / 1000L);
            long watermarkTSCandidate = (maxBaseEventTime >= 0) ? (maxBaseEventTime - allowedLatenessUnits) : (tsMills ? System.currentTimeMillis() : (System.currentTimeMillis() / 1000L));
            long watermarkTS = Math.max(lastWMTS, watermarkTSCandidate);

            SyntheticInput watermark = SyntheticInput.newWatermark(watermarkTS);
            lastWMTS = watermarkTS;
            lastEmittedWMWallClockTS = System.currentTimeMillis();
            // do not count watermark in injection rate
            logger.debug("emitted watermark: " + watermark);
            return watermark;
        }

        // build a normal live tuple
        long baseTS = tsMills ? System.currentTimeMillis() : (System.currentTimeMillis() / 1000L);
        if (baseTS > maxBaseEventTime) {
            maxBaseEventTime = baseTS;
        }
        long ts;
        boolean shouldDisorder = outOfOrder && maxSkewMs > 0 && random.nextDouble() < disorderProb;
        if (shouldDisorder) {
            // logger.debug("change the ts of this tuple");
            // unsorted ts
            long maxSkewUnits = tsMills ? maxSkewMs : (maxSkewMs / 1000L);
            if (maxSkewUnits <= 0) {
                ts = baseTS;
            } else {
                long disorderTS = random.nextInt((int)(maxSkewUnits + 1)); // random within [0,maxSkewUnits] as how much the ts is back
                // long disorderTS = nextLongBound(random, maxSkewUnits + 1);
                ts = baseTS + disorderTS; // ts within [baseT, baseTS + maxSkewUnits]
                logger.debug("disorderTS = " + disorderTS + ", tuple's ts (" + ts + ") = System.currentTimeMillis (" + baseTS + ") + disorderTS (" + disorderTS + ")");
                // ts = baseTS - maxSkewUnits;
                if (ts < 0) {
                    ts = 0; // avoid negative ts
                }
            }
        } else {
            // sorted/unchange ts
            ts = baseTS;
            logger.debug("sorted/unchanged ts: " + ts);
        }

        int type = 0;
        int key = random.nextInt(1000); // 1000 keys in total
        int value = random.nextInt();

        SyntheticInput tuple = new SyntheticInput(type, ts, key, value, System.currentTimeMillis());
        
        if (ts > maxEventTime) {
            maxEventTime = ts;
        }

        injectionRateMetric.record(1);
        return tuple;
    }

    public boolean isInputFinished() {
        return done;
    }

    public void enable() {
        enabled = true;
        injectionRateMetric.enable();
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void disable() {
        enabled = false;
        injectionRateMetric.disable();
    }

    public boolean canRun() {
        return !done;
    }

    public static long nextLongBound(Random r, long boundExclusive) {
        if (boundExclusive <= 0) {
            return 0L;
        }
        long bits, value;
        do {
            bits = r.nextLong() & Long.MAX_VALUE; // convert to non-negative integers
            value = bits % boundExclusive;
        } while (bits - value + (boundExclusive - 1) < 0L);
        
        return value;
    }
}
