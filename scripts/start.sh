# linear 
# ./scripts/sorted_pane_linearroad.sh linearroad sorted _ sw counter
./scripts/sorted_pane_linearroad.sh linearroad sorted _ sw heavy
# restart
# ./scripts/sorted_pane_linearroad.sh linearroad sorted restart pane counter
./scripts/sorted_pane_linearroad.sh linearroad sorted restart pane heavy
# ./scripts/sorted_pane_linearroad.sh linearroad unsorted restart pane counter
./scripts/sorted_pane_linearroad.sh linearroad unsorted restart pane heavy
# strict
# ./scripts/sorted_pane_linearroad.sh linearroad sorted strict pane counter
./scripts/sorted_pane_linearroad.sh linearroad sorted strict pane heavy
# ./scripts/sorted_pane_linearroad.sh linearroad unsorted strict pane counter 
./scripts/sorted_pane_linearroad.sh linearroad unsorted strict pane heavy
# synthetic 
# ./scripts/sorted_pane_synthetic.sh synthetic sorted _ sw counter
./scripts/sorted_pane_synthetic.sh synthetic sorted _ sw heavy
# restart
# ./scripts/sorted_pane_synthetic.sh synthetic sorted restart pane counter
./scripts/sorted_pane_synthetic.sh synthetic sorted restart pane heavy
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted restart pane counter
./scripts/sorted_pane_synthetic.sh synthetic unsorted restart pane heavy
# strict
# ./scripts/sorted_pane_synthetic.sh synthetic sorted strict pane counter
./scripts/sorted_pane_synthetic.sh synthetic sorted strict pane heavy
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted strict pane counter
./scripts/sorted_pane_synthetic.sh synthetic unsorted strict pane heavy

# window configuration space - 18.3 min each for 1 repeat
# ./scripts/pane_example.sh linearroad sorted restart pane heavy
# ./scripts/pane_example.sh linearroad unsorted restart pane heavy
# ./scripts/pane_example.sh linearroad sorted strict pane heavy
# ./scripts/pane_example.sh linearroad unsorted strict pane heavy
# ./scripts/pane_example.sh synthetic sorted restart pane heavy
# ./scripts/pane_example.sh synthetic unsorted restart pane heavy
# ./scripts/pane_example.sh synthetic sorted strict pane heavy
# ./scripts/pane_example.sh synthetic unsorted strict pane heavy

# run (1,90) and (20,150) separately for compasion with baselines
# synthetic
# ./scripts/sorted_pane_synthetic.sh synthetic sorted restart pane heavy
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted restart pane heavy 
# ./scripts/sorted_pane_synthetic.sh synthetic sorted strict pane heavy 
# ./scripts/sorted_pane_synthetic.sh synthetic unsorted strict pane heavy 