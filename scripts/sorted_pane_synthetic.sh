#!/bin/bash

# Define base folder and input file
usecase=$1 # linearroad/synthetic
sort=$2 # sorted/unsorted
policy=$3 # strict/restart
mode=$4 # pane/sw (single window)
agg=$5 # counter/heavy

base_folder="/home/jingyu/chill/data/output/${usecase}/${sort}/${policy}/${mode}"

if [ "$usecase" == "linearroad" ]; then
    if [ "$sort" == "sorted" ]; then
        input_file="/home/vincenzo/woost/data/input/input.txt"
    else
        input_file="/home/jingyu/data/chill_linearroad/input_unsorted.txt"
    fi
    main_class="usecases.linearroad.QueryCountConsecutiveStops"
elif [ "$usecase" == "synthetic" ]; then
    # input_file="/home/jingyu/data/chill_synthetic/synthetic.csv"
    input_file="live"
    main_class="usecases.synthetic.QuerySynthetic"
else
    echo "invalid usecase: $usecase"
    exit 1
fi

# global settings
duration=(360000) # ms  
watermark_interval=(200) # ms
interval=(180000)
nanoSleep_list=(0 2500 6250 20000 500000) # rate=(max 400,000 160,000 50,000 2,000) # t/s synthetic
# nanoSleep_list=(0 25000 50000 100000 500000) # rate=(max 40,000 20,000 10,000 2,000) # t/s linear
repetition_list=(1 2 3) 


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
                local id1="${duration}/${was}/${wss}/${rate}/${repetition}/${agg}"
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

# sw: no swich, every (wa,ws) runs for interval
run_exp_sw() {
    local -a pairs=( "$@" )
    local per_run_len="${interval[0]}"

    for nanoSleep in "${nanoSleep_list[@]}"; do
        for repetition in "${repetition_list[@]}"; do
            for p in "${pairs[@]}"; do
                IFS=',' read -r wa ws <<< "$p"
                if [ "$nanoSleep" -eq 0 ]; then
                    rate="flowControl"
                else
                    rate=$((1000000000/nanoSleep))
                fi

                local common_args
                common_args=$(build_common_args "$nanoSleep" "$per_run_len")
                local id1="${per_run_len}/${wa}/${ws}/${rate}/${repetition}/${agg}"
                local target_folder="${base_folder}/${id1}"

                if [ -d "$target_folder" ]; then
                    echo "cleaning stats files"
                    rm -rf "${target_folder:?}"/*
                fi
                # Create folder with id in base folder
                mkdir -p "$target_folder"

                local args="-s ${target_folder} -wa ${wa} -ws ${ws} -policy ${policy} -e false -agg ${agg} ${common_args}"
                local log_file="${target_folder}/output.log"       

                echo "starting experiment for ${usecase}/${sort}/${policy}/${mode}/${id1}"

                mvn exec:java -Dexec.mainClass="${main_class}" \
                            -Dexec.args="${args}" \
                            -Dlog4j2.configurationFile=log4j-silent.xml
                # mvn exec:java -Dexec.mainClass="${main_class}" \
                #                 -Dexec.args="${args}" \
                #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
            
            done
        done
    done
}

group1=("1,120" "4,120")
group2=("7,100" "7 130")

if [ "$mode" == "pane" ]; then
    run_exp_pane "${group1[@]}"
    run_exp_pane "${group2[@]}"
else
    run_exp_sw "${group1[@]}"
    run_exp_sw "${group2[@]}"
fi

echo "all experiments are done"