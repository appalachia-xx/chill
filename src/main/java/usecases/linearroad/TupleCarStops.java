package usecases.linearroad;


import java.util.Objects;

import common.tuple.BaseRichTuple;

public class TupleCarStops extends BaseRichTuple {

  private int stops;
  private final boolean startStopped;
  private final boolean endStopped;
  // private long latestStimulus;

  public TupleCarStops(long time, String key, int stops, long stimulus) {
    this(time, key, stops, stimulus, false, false);
  }

  // for pane to get the stops
  public TupleCarStops(long time, String key, int stops, long stimulus, boolean startStopped, boolean endStopped) {
    super(stimulus,time,key);
    this.stops = stops;
    this.startStopped = startStopped;
    this.endStopped = endStopped;
  }

  public int getStops() {
    return stops;
  }

  public void setStops(int stops) {
    this.stops = stops;
  }

  public boolean isStartStopped() {
    return startStopped;
  }

  public boolean isEndStopped() {
    return endStopped;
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
    return stops == that.stops;
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), stops);
  }

  @Override
  public String toString() {
    return getTimestamp() + "," + key + "," + stops + "," + startStopped + "," + endStopped;
  }
}