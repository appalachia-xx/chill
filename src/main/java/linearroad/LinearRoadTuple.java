package linearroad;


import java.util.Objects;
import java.util.regex.Pattern;

public class LinearRoadTuple {

  public static final Pattern DELIMITER_PATTERN = Pattern.compile(",");
  private int type;
  private long time;
  private long vid;
  private int speed;
  private int xway;
  private int lane;
  private int dir;
  private int seg;
  private int pos;
  private long stimulus;

  public static LinearRoadTuple fromReading(String reading) {
    try {
      String[] tokens = DELIMITER_PATTERN.split(reading.trim());
      return new LinearRoadTuple(tokens);
    } catch (Exception exception) {
      throw new IllegalArgumentException(String.format(
          "Failed to parse reading: %s", reading), exception);
    }
  }

  protected LinearRoadTuple(String[] readings) {
    this(Integer
            .valueOf(readings[0]), Long.valueOf(readings[1]),
        Integer.valueOf(readings[2]), Integer
            .valueOf(readings[3]), Integer
            .valueOf(readings[4]), Integer
            .valueOf(readings[5]), Integer
            .valueOf(readings[6]), Integer
            .valueOf(readings[7]), Integer
            .valueOf(readings[8]), System.currentTimeMillis());
  }

  protected LinearRoadTuple(int type, long time, int vid, int speed,
      int xway, int lane, int dir, int seg, int pos, long stimulus) {
    this.type = type;
    this.time = time;
    this.vid = vid;
    this.speed = speed;
    this.xway = xway;
    this.lane = lane;
    this.dir = dir;
    this.seg = seg;
    this.pos = pos;
    this.stimulus = stimulus;
  }

  public int getType() {
    return type;
  }

  public void setType(int type) {
    this.type = type;
  }

  public long getTime() {
    return time;
  }

  public void setTime(long time) {
    this.time = time;
  }

  public long getVid() {
    return vid;
  }

  public void setVid(long vid) {
    this.vid = vid;
  }

  public int getSpeed() {
    return speed;
  }

  public void setSpeed(int speed) {
    this.speed = speed;
  }

  public int getXway() {
    return xway;
  }

  public void setXway(int xway) {
    this.xway = xway;
  }

  public int getLane() {
    return lane;
  }

  public void setLane(int lane) {
    this.lane = lane;
  }

  public int getDir() {
    return dir;
  }

  public void setDir(int dir) {
    this.dir = dir;
  }

  public int getSeg() {
    return seg;
  }

  public void setSeg(int seg) {
    this.seg = seg;
  }

  public int getPos() {
    return pos;
  }

  public void setPos(int pos) {
    this.pos = pos;
  }

  @Override
  public boolean equals(Object o) {
    if (this == o) {
      return true;
    }
    if (o == null || getClass() != o.getClass()) {
      return false;
    }
    if (!super.equals(o)) {
      return false;
    }
    LinearRoadTuple that = (LinearRoadTuple) o;
    return type == that.type &&
        vid == that.vid &&
        speed == that.speed &&
        xway == that.xway &&
        lane == that.lane &&
        dir == that.dir &&
        seg == that.seg &&
        pos == that.pos;
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), type, vid, speed, xway, lane, dir, seg, pos);
  }

  @Override
  public String toString() {
    return type + "," + time + "," + vid + "," + speed + ","
        + xway + "," + lane + "," + dir + "," + seg + "," + pos;
  }
}