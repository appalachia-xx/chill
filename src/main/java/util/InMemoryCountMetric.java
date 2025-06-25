package util;

import java.io.BufferedWriter;
import java.io.FileWriter;
import java.io.IOException;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class InMemoryCountMetric {
    private static final Logger logger = LogManager.getLogger();
    private BufferedWriter writer;

    public void open(String path) {
        try {
            writer = new BufferedWriter(new FileWriter(path));
        } catch (IOException e) {
            logger.debug("error initializing InMemoryCountMetric at " + path);
        }
    }

    public void log(long timestamp, long value) {
        try {
            if (writer != null) {
                writer.write(timestamp + "," + value + "\n");
            }
        } catch (IOException e) {
            logger.debug("error writing to InMemoryCountMetric");
        }
    }

    public void close() {
        try {
            if (writer != null) {
                writer.close();
            }
        } catch (IOException e) {
            logger.debug("error closing InMemoryCountMetric");
        }
    }
}
