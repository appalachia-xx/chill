#!/bin/bash

# Define base folder and input file
usecase=$1
sort=$2 # sorted/unsorted
policy=$3 # strict/restart
mode=$4 # pane/sw (single window)

base_folder="/home/jingyu/chill/data/output/${usecase}/${sort}/${policy}/${mode}"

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

# global settings
duration=(180000) # ms  
watermark_interval=(200) # ms
nanoSleep_list=(0 2500 5000 10000 20000 100000) # rate=(max 400,000 200,000 100,000 50,000 10,000) # t/s
repetition_list=(1 2 3) 

wa_list=(1000 4000) # mss
ws_list=(40000 120000) # ms

waws_list=(
    "1000,40000"
    "1000,120000"
    "4000,40000"
    "4000,120000"
)

was=$(IFS=, ; echo "${wa_list[*]}")
wss=$(IFS=, ; echo "${ws_list[*]}")

run_exp() {
    if [ "$mode" == "sw" ]; then
        policy="nopolicy"
    fi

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

                # for wa in "${wa_list[@]}"; do
                #     for ws in "${ws_list[@]}"; do
                for waws in "${waws_list[@]}"; do
                    wa=${waws%,*}
                    ws=${waws#*,}
                    wa_sec=$((wa/1000))
                    ws_sec=$((ws/1000))
                    
                    # Define id variable with concatenation of values
                    id1="${duration}/${wa_sec}/${ws_sec}/${rate}/${repetition}"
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
                    echo "starting experiment for ${policy}/${mode}/${id1}"

                    mvn exec:java -Dexec.mainClass="${main_class}" \
                                -Dexec.args="${args}" \
                                -Dlog4j2.configurationFile=log4j-silent.xml
                    # mvn exec:java -Dexec.mainClass="${main_class}" \
                    #                 -Dexec.args="${args}" \
                    #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
                    # done

                    exit_code=$?
                    if [ $exit_code -ne 0 ]; then
                        echo "experiment failed for ${policy}/${mode}/${id1} with exit code $exit_code"
                        continue
                    fi
                done
            done
        done
    done
}
# run first group
run_exp wa_list[@] ws_list[@]


# wa_list=(4000 6000) # ms
# ws_list=(40000 60000) # ms 
# #run second group
# run_exp wa_list[@] ws_list[@]

# wa_list=(7000 10000) # ms
# ws_list=(60000 90000) # ms 
# #run third group
# run_exp wa_list[@] ws_list[@]


echo "all experiments are done"