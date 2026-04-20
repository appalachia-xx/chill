package usecases.synthetic;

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
import util.OperatorCostProfiler;

public class SourceReadFromFile implements SourceFunction<SyntheticInput> {
    public Logger logger = LogManager.getLogger();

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

    private Random r;
    
    private long firstInvocationTs = -1;
    private long firstTupleTs = -1;
    private long lastSendNano = 0;
    
    private long lastEmittedWMTS = -1;
    private long maxEventTime = -1;
    private long tsOffset = 0;
    private long rewindCount = 0;
    private long baseTS = -1;

    public SourceReadFromFile(String path, InjectorType type, long nanoSleep, long watermarkInterval, boolean tsMills) {
        Validate.notBlank(path, "path");
        this.path = path;
        injectionRateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("injectionrate", "rate");
        r = new Random();
        this.type = type;
        this.nanoSleep = nanoSleep;
        this.watermarkInterval = watermarkInterval;
        this.tsMills = tsMills;
        logger.debug(
            "watermarkInterval = " + watermarkInterval + 
            ", injection rate: " + (nanoSleep > 0 ? (1000000000/nanoSleep) + " t/s": "MAX SPEED") + 
            ", injectiontype: " + type);
    }

    @Override
    public SyntheticInput get() {
        if (done) {
            logger.debug("finished processing input, sleeping...");
            Util.sleep(IDLE_SLEEP);
            return null;
        }
        String t = readNextLine();
        // prevent 'null' from being passed to 'fromReading()'
        if (t == null) {
            logger.warn("(no more data to read, stop source.) skipping null input line.");
            done = true;
            return null;
        }

        SyntheticInput result = SyntheticInput.fromReading(t);
        if (result == null) {
            return null;
        }
        if (baseTS == -1) {
            baseTS = result.getTimestamp();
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
                // firstInvocationTs; system time when sending the tuple in the first place
                // firstTupleTs: event ts for the first tuple
                // result.getTimestamp(): event ts for the current tuple
                if (firstInvocationTs == -1) {
                    firstInvocationTs = System.currentTimeMillis();
                }
                if (firstTupleTs == -1) {
                    firstTupleTs = result.getTimestamp();
                } else {
                    long targetElapsedTime = tsMills ? (result.getTimestamp() - firstTupleTs) : (result.getTimestamp() - firstTupleTs) * 1000L;
                    long actualElapsedTime = System.currentTimeMillis() - firstInvocationTs;
                    long sleepTime = targetElapsedTime - actualElapsedTime;
                    if (sleepTime > 0) {
                        try {
                            Thread.sleep(sleepTime);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }
                break;
            default:
                break;
        }

        // add watermark before returning the normal tuple if it reaches the 'watermarkInterval'
        if (System.currentTimeMillis() - lastEmittedWMTS >= watermarkInterval) {
            SyntheticInput watermark = SyntheticInput.newWatermark(maxEventTime);
            lastEmittedWMTS = System.currentTimeMillis();
            // logger.info("Source emitted watermark: " + watermark.getTimestamp());
            return watermark; // not counted in the injectionrate
        }
        
        // long sendTupleStartNS = System.nanoTime();
        injectionRateMetric.record(1);
        // long sendTupleEndNS = System.nanoTime();
        // OperatorCostProfiler.get().recordTupleSending(sendTupleEndNS - sendTupleStartNS);
    
        return result;
    }

    private String readNextLine() {
        if (reader == null) {
            logger.warn("bufferdReader is not initialized, file might be misssing.");
            done = true;
            return null;
        }

        String nextLine = null;
        try {
            nextLine = reader.readLine();
            if (nextLine == null) {
                rewindCount++;
                logger.warn("end of the file reached, rewinding to the beginning, rewindCount = " + rewindCount);
                
                // long offsetToAdd = maxEventTime - tsOffset + 1;
                // tsOffset += offsetToAdd;
                // logger.debug("offsetToAdd: " + offsetToAdd + ", tsOffset updated to: " + tsOffset);
                tsOffset = (maxEventTime + 1) - baseTS;
                logger.debug("baseTS: " + baseTS + ", tsOffset upated to " + tsOffset);
                reader.close(); // close old BufferdReader

                reader = new BufferedReader(new FileReader(path)); // reopen the file
                nextLine = reader.readLine(); // re-read the first line
                // reset pacing baseline after rewind
                if (type == InjectorType.REALRATE) {
                    firstInvocationTs = -1;
                    firstTupleTs = -1;
                }
                if (type == InjectorType.FIXEDRATE) {
                    lastSendNano = 0;
                }
            }
        } catch (IOException e) {
            logger.warn("text source failed to read", e);
            done = true;
        }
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
        this.lastEmittedWMTS = System.currentTimeMillis();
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
