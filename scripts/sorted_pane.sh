#!/bin/bash

# Define base folder and input file
usecase=$1 # linearroad/synthetic
sort=$2 # sorted/unsorted
policy=$3 # strict/restart
mode=$4 # pane/sw (single window)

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
# nanoSleep_list=(0 2500 5000 6250 20000 500000) # rate=(max 400,000 200,000 160,000 50,000 2,000) # t/s
nanoSleep_list=(0 25000 50000 100000 500000) # rate=(max 40,000 20,000 10,000 2,000) # t/s
repetition_list=(1 2 3) 


run_exp() {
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
                -watermark ${watermark_interval} \
                -p ${interval}"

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

                was=$(IFS=, ; echo "${wa_list[*]}")
                wss=$(IFS=, ; echo "${ws_list[*]}")
                id1="${duration}/${was}/${wss}/${rate}/${repetition}"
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
                    -policy ${policy} \
                    -e true \
                    ${common_args}"

                else
                    args="-s ${target_folder} \
                    -wa ${was} \
                    -ws ${wss} \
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
}

# run first group in sec
wa_list=(1 4)
ws_list=(120)
run_exp wa_list[@] ws_list[@]

# run second group
wa_list=(7)
ws_list=(100 130)
run_exp wa_list[@] ws_list[@]


# run third group

echo "all experiments are done"