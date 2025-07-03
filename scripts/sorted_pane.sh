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
    input_file="/home/jingyu/data/chill_synthetic/synthetic.csv"
    main_class="usecases.synthetic.QuerySynthetic"
else
    echo "invalid usecase: $usecase"
    exit 1
fi

# Define lists of values
duration_list=(480000) # ms 
interval=(120000) # ms 
watermark_interval=(200) # ms
nanoSleep_list=(1000000) # rate=(1000) # t/s

wa_list=(1000 3000) # ms
ws_list=(13000 30000) # ms

run_exp() {
    local wa_list=("${!1}")
    local ws_list=("${!2}")

    wa=$(IFS=, ; echo "${wa_list[*]}")
    ws=$(IFS=, ; echo "${ws_list[*]}")

    wa_sec=$(for x in "${wa_list[@]}"; do echo -n "$((x / 1000)),"; done | sed 's/,$//')
    ws_sec=$(for x in "${ws_list[@]}"; do echo -n "$((x / 1000)),"; done | sed 's/,$//')

    # Iterate over all combinations of values
    for duration in "${duration_list[@]}"; do
        for nanoSleep in "${nanoSleep_list[@]}"; do
            
            rate=$((1000000000/nanoSleep))
            id1="${duration}/${wa_sec}/${ws_sec}/${rate}"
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
            -n ${nanoSleep} \
            -policy ${policy} \
            -watermark ${watermark_interval}"

            log_file="${target_folder}/output.log"                
            echo "starting experiment for ${id1}/${policy} (pane)"
            args="${args} -e true"

            mvn exec:java -Dexec.mainClass="${main_class}" \
                            -Dexec.args="${args}" \
                            -Dlog4j2.configurationFile=log4j-silent.xml
            # mvn exec:java -Dexec.mainClass="${main_class}" \
            #                 -Dexec.args="${args}" \
            #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
        done
    done

}
# run first group
run_exp wa_list[@] ws_list[@]


wa_list=(1000 5000) # ms
ws_list=(40000 60000) # ms 

#run second group
run_exp wa_list[@] ws_list[@]

wa_list=(5000 10000) # ms
ws_list=(60000 90000) # ms 

#run third group
run_exp wa_list[@] ws_list[@]


echo "all experiments are done"