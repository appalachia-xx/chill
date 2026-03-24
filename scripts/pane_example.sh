#!/bin/bash

# Define base folder and input file
usecase=$1 # linearroad/synthetic
sort=$2 # sorted/unsorted
policy=$3 # strict/restart
mode=$4 # pane/sw (single window)
agg=$5 # counter/heavy

base_folder="./data/output_example/${usecase}/${sort}/${policy}/${mode}"

if [ "$usecase" == "linearroad" ]; then
    if [ "$sort" == "sorted" ]; then
        input_file="/home/vincenzo/woost/data/input/input.txt"
    else
        input_file="/home/jingyu/data/chill_linearroad/input_unsorted.txt"
    fi
    main_class="usecases.linearroad.QueryCountConsecutiveStops"
elif [ "$usecase" == "synthetic" ]; then
    input_file="live"
    main_class="usecases.synthetic.QuerySynthetic"
else
    echo "invalid usecase: $usecase"
    exit 1
fi

# global settings
duration=(220000) # ms  
watermark_interval=(200) # ms
interval=(220000)
# nanoSleep_list=(100000) # rate=(1000) # t/s
nanoSleep_list=(0) # flow control
repetition_list=(1 2 3 4 5)

build_common_args() {
    local nanoSleep="$1"
    local duration="$2"
    local tsMills
    local outOfOrder
    local maxSkewMs
    local latenessMs
    local disorderProb

    local common="-i ${input_file} -l ${duration} -t FIXEDRATE -n ${nanoSleep} -watermark ${watermark_interval} -p ${interval[0]}"

    if [ "$sort" == "unsorted" ]; then
        maxSkewMs=1500; 
        latenessMs=0; 
        disorderProb=0.3
        if [ "$usecase" == "linearroad" ]; then 
            tsMills=false; 
        else 
            tsMills=true; 
        fi
        common="${common} -outOfOrder true -maxSkewMs ${maxSkewMs} -latenessMs ${latenessMs} -disorderProb ${disorderProb} -tsMills ${tsMills}"
    else
        if [ "$usecase" == "linearroad" ]; then 
            tsMills=false; 
        else 
            tsMills=true; 
        fi
        common="${common} -outOfOrder false -maxSkewMs 0 -latenessMs 0 -disorderProb 0 -tsMills ${tsMills}"
    fi

    echo "$common"
}
uniq_append() {
  local -n arr=$1; local val=$2
  for x in "${arr[@]}"; do [[ "$x" == "$val" ]] && return; done
  arr+=("$val")
}

# pane: switch (wa,ws) within the duration
run_exp_pane() {
    local -a pairs=( "$@" )
    local wa_list=() ws_list=()
    for p in "${pairs[@]}"; do
        IFS=',' read -r wa ws <<< "$p"
        uniq_append wa_list "$wa"
        uniq_append ws_list "$ws"
    done
    local was wss
    was=$(IFS=, ; echo "${wa_list[*]}")
    wss=$(IFS=, ; echo "${ws_list[*]}")
    # iterate over all combinations of values
    for duration in "${duration[@]}"; do
        for nanoSleep in "${nanoSleep_list[@]}"; do
            for repetition in "${repetition_list[@]}"; do
                if [ "$nanoSleep" -eq 0 ]; then
                    rate="flowControl"
                else
                    rate=$((1000000000/nanoSleep))
                fi

                local common_args
                common_args=$(build_common_args "$nanoSleep" "$duration")
                local id1="${duration}/${was}/${wss}/${agg}/${rate}/${repetition}"
                local target_folder="${base_folder}/${id1}"

                if [ -d "$target_folder" ]; then
                    echo "cleaning stats files"
                    rm -rf "${target_folder:?}"/*
                fi
                # Create folder with id in base folder
                mkdir -p "$target_folder"

                if [ "$mode" == "nopane" ]; then
                    echo "invalid: pane mode with nolicy";
                    exit 1
                fi

                local args="-s ${target_folder} -wa ${was} -ws ${wss} -policy ${policy} -e true -agg ${agg} ${common_args}"
                local log_file="${target_folder}/output.log"

                echo "starting experiment for ${usecase}/${sort}/${policy}/${mode}/${id1}"
                
                mvn exec:java -Dexec.mainClass="${main_class}" \
                -Dexec.args="${args}" \
                -Dlog4j2.configurationFile=log4j-silent.xml
                # mvn exec:java -Dexec.mainClass="${main_class}" \
                # -Dexec.args="${args}" \
                # -Dexec.redirectOutput=true >> "$log_file" 2>&1
            done
        done
    done
}

if [ "$usecase" == "synthetic" ]; then
    group1=("20,90" "1,90")
    group2=("20,90" "20,150" "1,90" "1,150")
    group3=("20,90" "20,150" "7,90" "7,150" "1,90" "1,150")
    group4=("20,90" "20,120" "20,150" "7,90" "7,120" "7,150" "1,90" "1,120" "1,150")
    group5=("20,90" "20,120" "20,150" "15,90" "15,120" "15,150" "7,90" "7,120" "7,150" "1,90" "1,120" "1,150")
elif [ "$usecase" == "linearroad" ]; then
    group1=("20,90" "40,90")
    group2=("20,90" "20,150" "40,90" "40,150")
    group3=("20,90" "20,150" "40,90" "40,150" "60,90" "60,150")
    group4=("20,90" "20,120" "20,150" "40,90" "40,120" "40,150" "60,90" "60,120" "60,150")
    group5=("20,90" "20,110" "20,130" "20,150" "40,90" "40,110" "40,130" "40,150" "60,90" "60,110" "60,130" "60,150")
else
    echo "invalid usecase when defining groups: $usecase"
    exit 1
fi

if [ "$mode" == "pane" ]; then
    run_exp_pane "${group1[@]}"
    run_exp_pane "${group2[@]}"
    run_exp_pane "${group3[@]}"
    run_exp_pane "${group4[@]}"
    run_exp_pane "${group5[@]}"
else
    echo "wrong mode"
fi

echo "all experiments are done"