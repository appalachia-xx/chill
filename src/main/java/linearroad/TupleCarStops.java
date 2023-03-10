package linearroad;


import java.util.Objects;

import common.tuple.BaseRichTuple;

public class TupleCarStops extends BaseRichTuple {

  private long vid;
  private int stops;

  public TupleCarStops(long time, long vid, int stops, long stimulus) {
    super(stimulus,time,vid+"");
    this.vid = vid;
    this.stops = stops;
  }

  public long getVid() {
    return vid;
  }

  public void setVid(long vid) {
    this.vid = vid;
  }

  public int getStops() {
    return stops;
  }

  public void setStops(int stops) {
    this.stops = stops;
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
    TupleCarStops that = (TupleCarStops) o;
    return vid == that.vid && stops == that.stops;
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), vid, stops);
  }

  @Override
  public String toString() {
    return getTimestamp() + "," + vid + "," + stops;
  }
}