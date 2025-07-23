#!/bin/bash

# Define base folder and input file
base_folder="/home/jingyu/chill/data/output"
input_file="/home/vincenzo/woost/data/input/input.txt"

# Define lists of values
duration_list=(10000) # ms
wa_list=(3 5) # sec
ws_list=(13 30) # sec
nanoSleep_list=(1000000) # 1000 t/s
pane_list=("nopane" "pane")

# Iterate over all combinations of values
for duration in "${duration_list[@]}"; do
    for wa in "${wa_list[@]}"; do
        for ws in "${ws_list[@]}"; do
            for nanoSleep in "${nanoSleep_list[@]}"; do
                rate=$((1000000000/nanoSleep))
                
                # Define id variable with concatenation of values
                id1="nopanePre/${duration}/${wa}/${ws}/${rate}"
                target_folder="${base_folder}/${id1}"

                if [ -d "$target_folder" ]; then
                    echo "cleaning stats files"
                    rm -rf "${target_folder:?}"/*
                fi
                
                # Create folder with id in base folder
                mkdir -p "$target_folder"

                for pane in "${pane_list[@]}"; do
                    mkdir -p "${target_folder}/${pane}"
                    log_file="${target_folder}/${pane}/output.log"                

                    if [[ "$pane" == "nopane" ]]; then
                        echo "starting experiment for ${id1} (no pane)"
                        args="-s ${target_folder}/${pane} -i ${input_file} -l ${duration} -wa ${wa} -ws ${ws} -t FIXEDRATE -n ${rate}"
                        # mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="${args}" -Dlog4j2.configurationFile=log4j-silent.xml
                        mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="${args}" -Dexec.redirectOutput=true >> "$log_file" 2>&1
                    else
                        echo "starting experiment for ${id1} (pane)"
                        args="-s ${target_folder}/${pane} -i ${input_file} -l ${duration} -wa ${wa} -ws ${ws} -t FIXEDRATE -n ${rate} -e true"
                        # mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="${args}" -Dlog4j2.configurationFile=log4j-silent.xml
                        mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" -Dexec.args="${args}" -Dexec.redirectOutput=true >> "$log_file" 2>&1
                    fi
                done
            done
        done
    done
done
echo "all experiments are done"
# done