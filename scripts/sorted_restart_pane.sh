#!/bin/bash

# Define base folder and input file
usecase=$1
sort=$2
policy=$3
base_folder="/home/jingyu/chill/data/output/${usecase}/${sort}/${policy}"

if [ "$usecase" == "linearroad" ]; then
    input_file="/home/vincenzo/woost/data/input/input.txt"
    main_class="usecases.linearroad.QueryCountConsecutiveStops"
elif [ "$usecase" == "synthetic" ]; then
    input_file="/home/jingyu/chill/src/main/java/synthetic.csv"
    main_class="usecases.synthetic.QuerySynthetic"
else
    echo "invalid usecase: $usecase"
    exit 1
fi

# Define lists of values
duration_list=(120000) # ms - 120s
interval=(30000) # ms - 30s
wa_list=(7 20) # sec
ws_list=(30 60) # sec
# wa_list=(90 180 270) # sec 1.5,3,4.5 min
# ws_list=(600 900) # sec 10,15 min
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

        mvn exec:java -Dexec.mainClass="${main_class}" \
                        -Dexec.args="${args}" \
                        -Dlog4j2.configurationFile=log4j-silent.xml
        # mvn exec:java -Dexec.mainClass="${main_class}" \
        #                 -Dexec.args="${args}" \
        #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
    done
done
echo "all experiments are done"