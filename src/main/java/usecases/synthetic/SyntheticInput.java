package usecases.synthetic;

import java.io.Serializable;
// import java.util.Objects;
import java.util.regex.Pattern;

import common.tuple.RichTuple;

import util.WatermarkTuple;

public class SyntheticInput implements RichTuple, Serializable, WatermarkTuple {

  private int type;
  private long timestamp;
  private long stimulus;
  private long key;
  public static final transient Pattern DELIMITER_PATTERN = Pattern.compile(",");
  private long value;
  private long sourceEmitNS = -1L;

  public long getSize() {
    return 80;
  }

  public SyntheticInput() {
  }

  public static SyntheticInput fromReading(String reading) {
    if (reading == null || reading.trim().isEmpty()) {
      throw new IllegalArgumentException("Input data cannot be null or empty.");
    }
    try {
      String[] tokens = DELIMITER_PATTERN.split(reading.trim());
      return new SyntheticInput(tokens);
    } catch (Exception exception) {
      throw new IllegalArgumentException(String.format(
          "Failed to parse reading: %s", reading), exception);
    }
  }

  public static SyntheticInput newWatermark(long eventtime) {
    SyntheticInput wm = new SyntheticInput();
    wm.setType(-1);
    wm.setTimestamp(eventtime);
    wm.stimulus = System.currentTimeMillis();
    return wm;
  }

  protected SyntheticInput(String[] readings) {
    this(
      Integer
        .valueOf(readings[0]),
      Long
        .valueOf(readings[1]), 
      Long
        .valueOf(readings[2]),
      Long
        .valueOf(readings[3]), 
      System.currentTimeMillis());
  }

  protected SyntheticInput(int type, long time, long key, long value, long stimulus) {
    this.stimulus = stimulus;
    this.type = type;
    this.timestamp = time;
    this.key = key;
    this.value = value;
  }

  public int getType() {
    return type;
  }

  public void setType(int type) {
    this.type = type;
  }

  public String getKey() {
    return String.valueOf(key);
  }

  public void setKey(long key) {
    this.key = key;
  }

  public long getValue() {
    return value;
  }

  public void setValue(long value) {
    this.value = value;
  }

  @Override
  public boolean equals(Object obj) {
    if (this == obj) {
      return true;
    }
    if (obj == null) {
      return false;
    }
    if (getClass() != obj.getClass()) {
      return false;
    }
    SyntheticInput other = (SyntheticInput) obj;
    if (type != other.type) {
      return false;
    }
    if (timestamp != other.timestamp) {
      return false;
    }
    if (key != other.key) {
      return false;
    }
    if (value != other.value) {
      return false;
    }
    return true;
  }

  @Override
  public int hashCode() {
    final int prime = 31;
    int result = 1;
    result = prime * result + type;
    result = prime * result + (int) (timestamp ^ (timestamp >>> 32));
    result = prime * result + (int) (key ^ (key >>> 32));
    result = prime * result + (int) (value ^ (value >>> 32));
    return result;
  }

  public long getTimestamp() {
    return this.timestamp;
  }

  public void setTimestamp(long timestamp) {
    this.timestamp = timestamp;
  }

  public long getStimulus() {
    return this.stimulus;
  }

  @Override
  public String toString() {
    return type + "," + getTimestamp() + "," + key + "," + value;
  }

  public boolean isWatermark() {
    return this.type == -1; // make the watermark's 'type' is -1
  }

  // public void setSourceEmitNS (long ns) {
  //   this.sourceEmitNS = ns;
  // }

  // public long getSourceEmitNS() {
  //   return sourceEmitNS;
  // }
}