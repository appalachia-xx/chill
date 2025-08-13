#!/bin/bash

# Define base folder and input file
usecase=$1 # linearroad/synthetic
sort=$2 # sorted/unsorted
policy=$3 # strict/restart
mode=$4 # pane/sw (single window)

base_folder="/home/jingyu/chill/data/output/${usecase}/${sort}/${policy}/${mode}"

if [ "$usecase" == "linearroad" ]; then
    input_file="/home/vincenzo/woost/data/input/input.txt"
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
duration=(180000) # ms  
watermark_interval=(200) # ms
nanoSleep_list=(0 2500 5000 6250 100000) # rate=(max 400,000 200,000 160,000 10,000) # t/s
repetition_list=(1 2 3) 


run_exp() {
    local -a waws_list=("$@")

    if [ "$mode" == "sw" ]; then
        policy="nopolicy"
    fi

    declare -A wa_set=()
    declare -A ws_set=()
    for waws in "${waws_list[@]}"; do
        IFS=',' read -r wa ws <<<"$waws"
        wa_set["$wa"]=1
        ws_set["$ws"]=1
    done
    # concat to a string of commas
    local was=""
    local wss=""
    local first=1
    for wa in "${!wa_set[@]}"; do
        if [ $first -eq 1 ]; then was="$wa"; first=0; else was="${was},${wa}"; fi
    done
    first=1
    for ws in "${!ws_set[@]}"; do
        if [ $first -eq 1 ]; then wss="$ws"; first=0; else wss="${wss},${ws}"; fi
    done

    # iterate over all combinations of values
    for duration in "${duration[@]}"; do
        for nanoSleep in "${nanoSleep_list[@]}"; do
            for repetition in "${repetition_list[@]}"; do
                if [ "$nanoSleep" -eq 0 ]; then
                    rate="flowControl"
                else
                    rate=$((1000000000/nanoSleep))
                fi

                common_args="-i ${input_file} \
                -l ${duration} \
                -t FIXEDRATE \
                -n ${nanoSleep} \
                -watermark ${watermark_interval}"

                if [ "$sort" == "unsorted" ]; then
                    maxSkewMs=1500
                    latenessMs=0
                    disorderProb=0.3
                    if [ "$usecase" == "linearroad" ]; then
                        tsMills=false
                    else
                        tsMills=true
                    fi
                    common_args="${common_args} -outOfOrder true -maxSkewMs ${maxSkewMs} -latenessMs ${latenessMs} -disorderProb ${disorderProb} -tsMills ${tsMills}"
                else 
                    # sorted
                    if [ "$usecase" == "linearroad" ]; then
                        tsMills=false
                    else
                        tsMills=true
                    fi
                    common_args="${common_args} -outOfOrder false -maxSkewMs 0 -latenessMs 0 -disorderProb 0 -tsMills ${tsMills}"
                fi

                for waws in "${waws_list[@]}"; do
                    IFS=',' read -r wa ws <<<"$waws"
                    # if [ "$usecase" == "synthetic" ]; then
                    #     wa_sec=$((wa/1000))
                    #     ws_sec=$((ws/1000))
                    # else
                    #     wa_sec=$((wa))
                    #     ws_sec=$((ws))
                    # fi
                    # Define id variable with concatenation of values
                    id1="${duration}/${wa}/${ws}/${rate}/${repetition}"
                    target_folder="${base_folder}/${id1}"

                    if [ -d "$target_folder" ]; then
                        echo "cleaning stats files"
                        rm -rf "${target_folder:?}"/*
                    fi
                    # Create folder with id in base folder
                    mkdir -p "$target_folder"

                    if [ "$mode" == "pane" ]; then
                        if [ "$policy" == "nopolicy" ]; then
                            echo "invalid: pane mode with nopolicy"
                            exit 1
                        fi

                        args="-s ${target_folder} \
                        -wa ${was} \
                        -ws ${wss} \
                        -initialwa ${wa} \
                        -initialws ${ws} \
                        -policy ${policy} \
                        -e true \
                        ${common_args}"

                    else
                        args="-s ${target_folder} \
                        -wa ${wa} \
                        -ws ${ws} \
                        -policy ${policy} \
                        -e false \
                        ${common_args}"
                    fi
                    
                    log_file="${target_folder}/output.log"                
                    echo "starting experiment for ${usecase}/${sort}/${policy}/${mode}/${id1}"

                    mvn exec:java -Dexec.mainClass="${main_class}" \
                                -Dexec.args="${args}" \
                                -Dlog4j2.configurationFile=log4j-silent.xml
                    # mvn exec:java -Dexec.mainClass="${main_class}" \
                    #                 -Dexec.args="${args}" \
                    #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
                    # done
                done
            done
        done
    done
}
# run first group
run_exp \
  "1000,120000" \
  "4000,120000" \

# run second group
run_exp \
  "7000,50000" \
  "7000,130000" \

# run third group

echo "all experiments are done"