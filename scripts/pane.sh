#!/bin/bash

# Define base folder and input file
usecase=$1 # linearroad/synthetic
sort=$2 # sorted/unsorted
policy=$3 # strict/restart
mode=$4 # pane/sw (single window)
agg=$5 # counter/heavy
group_name=${6:-group1} # default run group1
combo_mode=${7:-product} # default product

base_folder="./data/output/${usecase}/${combo_mode}/${sort}/${policy}/${mode}"

if [ "$usecase" == "linearroad" ]; then
    if [ "$sort" == "sorted" ]; then
        input_file="./data/input/input.txt"
    else
        input_file="./data/input/input_unsorted.txt"
    fi
    main_class="usecases.linearroad.QueryCountConsecutiveStops"
elif [ "$usecase" == "synthetic" ]; then
    # input_file="live"
    # input_file="/home/jingyu/chill/data/input/synthetic_rate10000_key15000.csv"
    input_file="/home/jingyu/chill/data/input/synthetic_rate10000_key10000.csv"
    main_class="usecases.synthetic.QuerySynthetic"
else
    echo "invalid usecase: $usecase"
    exit 1
fi

# global settings
# duration=(360000) # ms
watermark_interval=200 # ms
interval=1000000
nanoSleep_list=(0) # rate: only flowControl
repetition_list=(1) 

build_common_args() {
    local nanoSleep="$1"
    local duration="$2"
    local tsMills
    local outOfOrder
    local maxSkewMs
    local latenessMs
    local disorderProb

    # local common="-i ${input_file} -l ${duration} -t FIXEDRATE -n ${nanoSleep} -watermark ${watermark_interval} -p ${interval}"
    local common="-i ${input_file} -l ${duration} -t REALRATE -n ${nanoSleep} -watermark ${watermark_interval} -p ${interval}"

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
local combo_mode="$1"
    shift
    local -a pairs=( "$@" )

    local wa_list=() ws_list=()
    local pair_list=()

    for p in "${pairs[@]}"; do
        IFS=',' read -r wa ws <<< "$p"
        uniq_append wa_list "$wa"
        uniq_append ws_list "$ws"
        pair_list+=("${wa}:${ws}")
    done
    
    local was wss pairs_arg
    was=$(IFS=, ; echo "${wa_list[*]}")
    wss=$(IFS=, ; echo "${ws_list[*]}")
    pairs_arg=$(IFS=, ; echo "${pair_list[*]}")

    # total duration = interval * number of (wa,ws) pairs in the group
    local pair_count=${#pairs[@]}
    local total_duration=$((interval * pair_count))

    # iterate over all combinations of values
    for nanoSleep in "${nanoSleep_list[@]}"; do
        for repetition in "${repetition_list[@]}"; do
            if [ "$nanoSleep" -eq 0 ]; then
                rate="flowControl"
            else
                rate=$((1000000000/nanoSleep))
            fi

            local common_args
            common_args=$(build_common_args "$nanoSleep" "$total_duration")
            local id1="${total_duration}/${was}/${wss}/${agg}/${rate}/${repetition}"
            local target_folder="${base_folder}/${id1}"

            if [ -d "$target_folder" ]; then
                echo "cleaning stats files"
                rm -rf "${target_folder:?}"/*
            fi
            # create folder with id in base folder
            mkdir -p "$target_folder"

            if [ "$mode" == "nopane" ]; then
                echo "invalid: pane mode with nolicy";
                exit 1
            fi

            local args
            if [ "$combo_mode" == "pair" ]; then
                args="-s ${target_folder} -pairs ${pairs_arg} -comboMode pair -policy ${policy} -e true -agg ${agg} ${common_args}"
            else
                args="-s ${target_folder} -wa ${was} -ws ${wss} -policy ${policy} -e true -agg ${agg} ${common_args}"
            fi

            local log_file="${target_folder}/output.log"

            echo "starting experiment for ${usecase}/${combo_mode}/${sort}/${policy}/${mode}/${id1}"
            echo "pair_count=${pair_count}, interval=${interval}, total_duration=${total_duration}"

            mvn exec:java -Dexec.mainClass="${main_class}" \
            -Dexec.args="${args}" \
            -Dlog4j2.configurationFile=log4j-silent.xml
            # mvn exec:java -Dexec.mainClass="${main_class}" \
            # -Dexec.args="${args}" \
            # -Dexec.redirectOutput=true >> "$log_file" 2>&1
        done
    done
}

# sw: no swich, every (wa,ws) runs for interval
run_exp_sw() {
    local -a pairs=( "$@" )
    local per_run_len="${interval}"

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
                local id1="${per_run_len}/${wa}/${ws}/${agg}/${rate}/${repetition}"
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

group1=("2,600" "2,750" "2,900" "4,600" "4,750" "4,900" "6,600" "6,750" "6,900")
group2=("1,90")
group3=("20,150")

case "$group_name" in
    group1)
        selected_group=( "${group1[@]}" )
        ;;
    group2)
        selected_group=( "${group2[@]}" )
        ;;
    group3)
        selected_group=( "${group3[@]}" )
        ;;
    all)
        ;;
    *)
        echo "invalid group_name: $group_name"
        echo "valid groups: group1 | group2 | group3 | all"
        exit 1
        ;;
esac

if [ "$group_name" == "all" ]; then
    if [ "$mode" == "pane" ]; then
        if [ "$combo_mode" == "pair" ]; then
            run_exp_pane pair "${group1[@]}"
            run_exp_pane pair "${group2[@]}"
            run_exp_pane pair "${group3[@]}"
        else
            run_exp_pane product "${group1[@]}"
            run_exp_pane product "${group2[@]}"
            run_exp_pane product "${group3[@]}"
        fi
    else
        run_exp_sw "${group1[@]}"
        run_exp_sw "${group2[@]}"
        run_exp_sw "${group3[@]}"
    fi
else
    if [ "$mode" == "pane" ]; then
        if [ "$combo_mode" == "pair" ]; then
            run_exp_pane pair "${selected_group[@]}"
        else
            run_exp_pane product "${selected_group[@]}"
        fi
    else
        run_exp_sw "${selected_group[@]}"
    fi
fi
echo "all experiments are done"