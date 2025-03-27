#!/bin/bash

# Define base folder and input file
base_folder="/home/jingyu/chill/data/output"
input_file="/home/vincenzo/woost/data/input/input.txt"

# Define lists of values
duration_list=(60000) # ms
interval=(10000) #ms
wa_list=(3 5 7) # sec
ws_list=(13 30) # sec
rate_list=(5000)
# rate_list=(5000 10000 20000 33000 50000) # t/s
# pane_list=("pane" "nopane")

wa=$(IFS=, ; echo "${wa_list[*]}")
ws=$(IFS=, ; echo "${ws_list[*]}")

# Iterate over all combinations of values
for duration in "${duration_list[@]}"; do
    for rate in "${rate_list[@]}"; do
        # Define id variable with concatenation of values
        id1="${duration}/${wa}/${ws}/${rate}"
        target_folder="${base_folder}/${id1}"

        if [ -d "$target_folder" ]; then
            echo "cleaning stats files"
            rm -rf "${target_folder:?}"/*
        fi
        
        # Create folder with id in base folder
        mkdir -p "$target_folder"

        args="-s ${target_folder}/${pane} \
                -i ${input_file} \
                -l ${duration} \
                -p ${interval} \
                -wa ${wa} \
                -ws ${ws} \
                -t FIXEDRATE \
                -n ${rate}"

        log_file="${target_folder}/output.log"                
        echo "starting experiment for ${id1} (pane)"
        args="${args} -e true"

        # mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" \
        #                 -Dexec.args="${args}" \
        #                 -Dlog4j2.configurationFile=log4j-silent.xml
        mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" \
                        -Dexec.args="${args}" \
                        -Dexec.redirectOutput=true >> "$log_file" 2>&1
    done
done
echo "all experiments are done"