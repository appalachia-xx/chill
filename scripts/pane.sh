#!/bin/bash

# Define base folder and input file
base_folder="/home/jingyu/chill/data/output"
input_file="/home/vincenzo/woost/data/input/input.txt"

# Define lists of values
repetition_list=(1)
duration_list=(5000) # ms
wa_list=(22 14 8) # [20, 100, 40] sec
ws_list=(60 30) # [1, 3, 2] h 
rate_list=(1000 2500 5000 5000 8000 10000) # t/s
pane_list=("nopane" "pane")

# Iterate over all combinations of values
for repetition in "${repetition_list[@]}"; do
    for duration in "${duration_list[@]}"; do
        for wa in "${wa_list[@]}"; do
            for ws in "${ws_list[@]}"; do
                for rate in "${rate_list[@]}"; do
                    
                    # Define id variable with concatenation of values
                    id1="${repetition}/${duration}/${wa}/${ws}/${rate}"
                    
                    # Create folder with id in base folder
                    mkdir -p "${base_folder}/${id1}"

                    for pane in "${pane_list[@]}"; do
                        mkdir -p "${base_folder}/${id1}/${pane}"
                        log_file="${base_folder}/${id1}/${pane}/output.log"

                        if [[ "$pane" == "nopane" ]]; then
                            echo "Starting experiment for ${id1} (no pane)"
                            args="-s ${base_folder}/${id1}/${pane} -i ${input_file} -l ${duration} -wa ${wa} -ws ${ws} -t FIXEDRATE -n ${rate}"
                        else
                            echo "Starting experiment for ${id1} (pane)"
                            args="-s ${base_folder}/${id1}/${pane} -i ${input_file} -l ${duration} -wa ${wa} -ws ${ws} -t FIXEDRATE -n ${rate} -e true"
                        fi
                        mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="${args}" -Dexec.redirectOutput=true >> "$log_file" 2>&1
                    done
                done
            done
        done
    done
done