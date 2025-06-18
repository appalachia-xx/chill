#!/bin/bash

# Define base folder and input file
folder1="$1"
folder2="$2"
base_folder="/home/jingyu/chill/data/output/${folder1}/${folder2}"
input_file="/home/vincenzo/woost/data/input/input.txt"

# Define lists of values
duration_list=(360000) # ms - 6min
interval=(30000) # ms - 30s
# wa_list=(7 13 20) # sec
# ws_list=(30 60) # sec
wa_list=(90 180 270) # sec 1.5,3,4.5 min
ws_list=(600 900) # sec 10,15 min
nanoSleep_list=(200000 100000 50000 40000 25000) # rate=(5000 10000 20000 25000 40000) # t/s

wa=$(IFS=, ; echo "${wa_list[*]}")
ws=$(IFS=, ; echo "${ws_list[*]}")

# Iterate over all combinations of values
for duration in "${duration_list[@]}"; do
    for nanoSleep in "${nanoSleep_list[@]}"; do
        # Define id variable with concatenation of values
        rate=$((1000000000/nanoSleep))
        id1="${duration}/${wa}/${ws}/${rate}"
        target_folder="${base_folder}/${id1}"

        if [ -d "$target_folder" ]; then
            echo "cleaning stats files"
            rm -rf "${target_folder:?}"/*
        fi
        
        # Create folder with id in base folder
        mkdir -p "$target_folder"

        args="-s ${target_folder} \
        -i ${input_file} \
        -l ${duration} \
        -p ${interval} \
        -wa ${wa} \
        -ws ${ws} \
        -t FIXEDRATE \
        -n ${nanoSleep}"

        log_file="${target_folder}/output.log"                
        echo "starting experiment for ${id1} (pane)"
        args="${args} -e true"

        mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" \
                        -Dexec.args="${args}" \
                        -Dlog4j2.configurationFile=log4j-silent.xml
        # mvn exec:java -Dexec.mainClass="linearroad.QueryCountConsecutiveStops" \
        #                 -Dexec.args="${args}" \
        #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
    done
done
echo "all experiments are done"