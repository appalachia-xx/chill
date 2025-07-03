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

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

enum InjectorType {
    FIXEDRATE, REALRATE;
}

public class SourceReadFromFile implements SourceFunction<TupleInput> {

    private static final Logger LOGGER = LogManager.getLogger();
    private static final long IDLE_SLEEP = 1000;
    private final String path;
    private BufferedReader reader;
    private volatile boolean done = false;
    private boolean enabled;
    private Metric throughputMetric;
    private Metric injectionRateMetric;

    private Random r;
    private InjectorType type;
    private long firstInvocationTs = -1;
    private long firstTupleTs = -1;
    private long lastSendNano = 0;
    private long nanoSleep;

    private long watermarkInterval;
    private long lastEmittedWMTS = -1;
    private long maxEventTime = -1;

    public Logger logger = LogManager.getLogger();

    public SourceReadFromFile(String path, InjectorType type, long nanoSleep, long watermarkInterval) {
        Validate.notBlank(path, "path");
        this.path = path;
        throughputMetric = LiebreContext.userMetrics().newCountPerSecondMetric("throughput", "rate");
        injectionRateMetric = LiebreContext.userMetrics().newCountPerSecondMetric("injectionrate", "rate");
        r = new Random();
        this.type = type;
        this.nanoSleep = nanoSleep;
        this.watermarkInterval = watermarkInterval;
        logger.debug("watermarkInterval = " + watermarkInterval);
    }

    @Override
    public TupleInput get() {
        if (done) {
            LOGGER.debug("Finished processing input. Sleeping...");
            Util.sleep(IDLE_SLEEP);
            return null;
        }
        String t = readNextLine();
        // prevent 'null' from being passed to 'fromReading()'
        if (t == null) {
            LOGGER.warn("(No more data to read, stop source.) Skipping null input line.");
            done = true;
            return null;
        }

        TupleInput result = TupleInput.fromReading(t);
        if (result == null) {
            return null;
        }
        // update maxEventTime
        if (result.getTimestamp() > maxEventTime) {
            maxEventTime = result.getTimestamp();
        }
        // logger.debug("Source emitted tuple: " + result);

        if (firstInvocationTs == -1) {
            firstInvocationTs = System.currentTimeMillis();
        }
        if (firstTupleTs == -1) {
            firstTupleTs = result.getTimestamp();
        }

        switch (type) {
            case FIXEDRATE:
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
                // while (System.nanoTime() - lastSendNano < nanoSleep) {
                // // busy wait
                // }
                // lastSendNano = System.nanoTime();
                break;
            case REALRATE:
                // firstInvocationTs; system time when sending the tuple in the first place
                // firstTupleTs: event ts for the first tuple
                // result.getTimestamp(): event ts for the current tuple
                while ((System.currentTimeMillis() - firstInvocationTs) < (result.getTimestamp()-firstTupleTs)*1000) {
                    // busy wait
                }
                break;
            default:
                break;
        }
        throughputMetric.record(1);

        // add watermark before returning the normal tuple if it reaches the 'watermarkInterval'
        if (System.currentTimeMillis() - lastEmittedWMTS >= watermarkInterval) {
            TupleInput watermark = TupleInput.newWatermark(maxEventTime);
            lastEmittedWMTS = System.currentTimeMillis();
            // logger.info("Source emitted watermark: " + watermark.getTimestamp());
            return watermark; // not counted in the injectionrate
        }
        injectionRateMetric.record(1);
        return result;
    }

    private String readNextLine() {
        if (reader == null) {
            LOGGER.warn("BufferdReader is not initialized. File might be misssing.");
            done = true;
            return null;
        }

        String nextLine = null;
        try {
            nextLine = reader.readLine();
            // logger.debug("Read line from file: " + nextLine);
            if (nextLine == null) {
                // LOGGER.warn("End of file reached.");
                // done = true;
                // only suitable for the FIXEDRATE
                logger.info("End of the file reached. Rewinding to the beginning...");
                reader.close(); // close ol BufferdReader
                reader = new BufferedReader(new FileReader(path)); // reopen the file
                nextLine = reader.readLine(); // re-read the first line
            }
        } catch (IOException e) {
            LOGGER.warn("Text Source failed to read", e);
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
            throw new IllegalArgumentException(String.format("File not found: %s", path));
        }
        this.enabled = true;
        throughputMetric.enable();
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
            LOGGER.warn("Problem closing file {}: {}", path, e);
        }
        throughputMetric.disable();
        injectionRateMetric.disable();
    }

    @Override
    public boolean canRun() {
        return !done;
    }

}
