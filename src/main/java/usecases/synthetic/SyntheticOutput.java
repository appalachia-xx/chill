package usecases.synthetic;


import java.util.Objects;

import common.tuple.BaseRichTuple;

public class SyntheticOutput extends BaseRichTuple {

  private long value;
  // private long latestStimulus;

  public SyntheticOutput(long time, long key, long value, long stimulus) {
    super(stimulus,time,String.valueOf(key));
    this.value = value;
  }

  public long getValue() {
    return value;
  }

  public void setStops(long value) {
    this.value = value;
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
    SyntheticOutput that = (SyntheticOutput) o;
    return value == that.value;
  }

  @Override
  public int hashCode() {
    return Objects.hash(super.hashCode(), value);
  }

  @Override
  public String toString() {
    return getTimestamp() + "," + key + "," + value;
  }
}