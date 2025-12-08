# bash -x ./scripts/sorted_pane.sh synthetic sorted _ nopane
# bash -x ./scripts/sorted_pane.sh synthetic sorted preliminary pane
# bash -x ./scripts/sorted_pane.sh synthetic sorted restart pane
# bash -x ./scripts/sorted_pane.sh synthetic sorted strict pane

# synthetic - 2 hrs each
# ./scripts/sorted_pane_synthetic.sh synthetic sorted _ sw counter
# ./scripts/sorted_pane_synthetic.sh synthetic sorted _ sw heavy
# ./scripts/sorted_pane_synthetic.sh synthetic sorted restart pane counter
# ./scripts/sorted_pane_synthetic.sh synthetic sorted restart pane heavy
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted restart pane counter
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted restart pane heavy

# ./scripts/sorted_pane_synthetic.sh synthetic sorted strict pane counter
# ./scripts/sorted_pane_synthetic.sh synthetic sorted strict pane heavy
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted strict pane counter
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted strict pane heavy

# linear - 1 hr each
# ./scripts/sorted_pane_linearroad.sh linearroad sorted _ sw counter
# ./scripts/sorted_pane_linearroad.sh linearroad sorted _ sw heavy
# ./scripts/sorted_pane_linearroad.sh linearroad sorted restart pane counter
# ./scripts/sorted_pane_linearroad.sh linearroad sorted restart pane heavy
# ./scripts/sorted_pane_linearroad.sh linearroad sorted strict pane counter
# ./scripts/sorted_pane_linearroad.sh linearroad sorted strict pane heavy

# ./scripts/sorted_pane_linearroad.sh linearroad unsorted restart pane counter
# ./scripts/sorted_pane_linearroad.sh linearroad unsorted restart pane heavy
# ./scripts/sorted_pane_linearroad.sh linearroad unsorted strict pane counter 
./scripts/sorted_pane_linearroad.sh linearroad unsorted strict pane heavy

# test
# ./scripts/pane_test.sh synthetic unsorted restart pane counter
# ./scripts/pane_test.sh synthetic unsorted restart pane heavy
# ./scripts/pane_test.sh synthetic unsorted strict pane counter
# ./scripts/pane_test.sh synthetic unsorted strict pane heavy

