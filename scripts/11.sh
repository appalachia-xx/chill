#!/bin/bash

# Define base folder and input file
base_folder="/home/jingyu/woost/data/output"
input_file="/home/vincenzo/woost/data/input/input.txt"

# Define lists of values
wa_list=(60) # sec
ws_list=(10800)
duration_list=(600000) # ms
d_list=("inf" 1200 600 60 15 0)
repetition_list=(1 2)
rate_list=(200000 100000 50000 40000 25000) # t/s

# Iterate over all combinations of values
for wa in "${wa_list[@]}"; do
    for ws in "${ws_list[@]}"; do
        for duration in "${duration_list[@]}"; do
            for repetition in "${repetition_list[@]}"; do
                for rate in "${rate_list[@]}"; do
                    
                    
                    # Define id variable with concatenation of values
                    id1="${wa}/${ws}/${duration}/${repetition}/${rate}"
                    
                    # Create folder with id in base folder
                    mkdir -p "${base_folder}/${id1}"
                    
                    for d in "${d_list[@]}"; do
                        # Create folder with id in base folder
                        mkdir -p "${base_folder}/${id1}/${d}"
                        
                        if [[ "$d" == "inf" ]]; then
                            echo "Starting experiment for ${id1} (no compression)"
                            args="-s ${base_folder}/${id1}/${d} -i ${input_file} -l ${duration} -wa ${wa} -ws ${ws} -t FIXEDRATE -n ${rate}"
                        else
                            echo "Starting experiment for ${id1} (compression)"
                            args="-s ${base_folder}/${id1}/${d} -i ${input_file} -l ${duration} -wa ${wa} -ws ${ws} -t FIXEDRATE -n ${rate} -c true -d ${d}"
                        fi
                        mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="${args}"
                    done
                done
            done
        done
    done
done