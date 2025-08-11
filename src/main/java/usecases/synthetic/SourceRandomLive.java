package usecases.synthetic;

import java.util.Random;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import common.metrics.Metric;
import common.util.Util;
import component.source.SourceFunction;
import query.LiebreContext;

// enum InjectorType {
//     FIXEDRATE, REALRATE;
// }

public class SourceRandomLive implements SourceFunction<TupleInput> {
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

    // for REALRATE
    private long firstInvocationTSMs = -1;
    private long firstEventTS = -1;

    public SourceRandomLive(InjectorType type, long nanoSleep, long watermarkInterval, boolean tsMills) {
        this.type = type;
        this.nanoSleep = nanoSleep;
        this.watermarkInterval = watermarkInterval;
        this.tsMills = tsMills;
        
        injectionRateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("injectionrate", "rate");
        logger.debug("watermarkInterval = " + watermarkInterval + ", injection rate = " + (nanoSleep > 0 ? (1000000000 / nanoSleep) + "t/s": "MAX SPEED") + ", tsUnit = " + (tsMills ? "ms" : "sec"));
    }
    
    public TupleInput get() {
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
        
        // build a watermark every 200 ms in wallclock time
        if (lastEmittedWMWallClockTS == -1) {
            lastEmittedWMWallClockTS = System.currentTimeMillis();
        }

        if (System.currentTimeMillis() - lastEmittedWMWallClockTS >= watermarkInterval) {
            long watermarkTS;
            if (maxEventTime >= 0) {
                watermarkTS = maxEventTime;
            } else {
                // if no data yet, fall back to "now"
                watermarkTS = tsMills ? System.currentTimeMillis() : (System.currentTimeMillis() / 1000L);
            }
            TupleInput watermark = TupleInput.newWatermark(watermarkTS);
            lastEmittedWMWallClockTS = System.currentTimeMillis();
            // do not count watermark in injection rate
            return watermark;
        }

        // build a normal live tuple
        int type = 0;
        long ts = tsMills ? System.currentTimeMillis() : System.currentTimeMillis() / 1000L;
        int key = random.nextInt(1000); // 1000 keys in total
        int value = random.nextInt();

        TupleInput result = new TupleInput(type, ts, key, value, System.currentTimeMillis());

        injectionRateMetric.record(1);

        return result;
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

}
