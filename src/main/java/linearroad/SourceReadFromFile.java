package linearroad;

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

    private static final Logger LOGGER = LogManager.getLogger();
    private static final long IDLE_SLEEP = 1000;
    private final String path;
    private BufferedReader reader;
    private volatile boolean done = false;
    private boolean enabled;
    private Metric throughputMetric;

    private Random r;

    public SourceReadFromFile(String path) {
        Validate.notBlank(path, "path");
        this.path = path;
        throughputMetric = LiebreContext.userMetrics().newCountPerSecondMetric("throughput", "rate");
        r = new Random();
    }

    @Override
    public TupleInput get() {
      if (done) {
        LOGGER.debug("Finished processing input. Sleeping...");
        Util.sleep(IDLE_SLEEP);
        return null;
      }
      if (r.nextDouble()<0.01) {
        Util.sleep(1);
      }
      throughputMetric.record(1);
      String t = readNextLine();
      return t == null ? null : TupleInput.fromReading(t);
    }

    private String readNextLine() {
        String nextLine = null;
        try {
            nextLine = reader.readLine();
        } catch (IOException e) {
            LOGGER.warn("Text Source failed to read", e);
        }
        done = (nextLine == null);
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
    }

    @Override
    public boolean canRun() {
        return !done;
    }

}
