import re
import sys

log_file = "data/output_example_test/synthetic/sorted/strict/pane/281000/18,3/100/counter/flowControl/1/output.log"

pattern = re.compile(
    r"discardAvg:\s*(\d+).*?collectAvg[:;]\s*(\d+).*?mergeAvg:\s*(\d+).*?cleanupAvg:\s*(\d+).*?paneIterAvg:\s*(\d+)"
)

discard_sum = collect_sum = merge_sum = cleanup_sum = paneIter_sum= 0
count = 0

with open(log_file, "r", encoding="utf-8", errors="ignore") as f:
    for line in f:
        m = pattern.search(line)
        if m:
            discard, collect, merge, cleanup, paneIter = map(int, m.groups())
            discard_sum += discard
            collect_sum += collect
            merge_sum += merge
            cleanup_sum += cleanup
            paneIter_sum += paneIter
            count += 1

if count == 0:
    print("no matching lines found.")
    sys.exit(0)

print(f"lines count: {count}")
print(f"discardAvg: {discard_sum / count:.3f}, "
        f"collectAvg: {collect_sum / count:.3f}, "
        f"mergeAvg: {merge_sum / count:.3f}, "
        f"cleanupAvg: {cleanup_sum / count:.3f}, "
        f"paneIterAvg: {paneIter_sum / count:.3f}")