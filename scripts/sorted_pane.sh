#!/bin/bash

# Define base folder and input file
usecase=$1
sort=$2 # sorted/unsorted
policy=$3 # strict/restart
mode=$4 # pane/nopane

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
duration=(120000) # ms  
watermark_interval=(200) # ms
nanoSleep_list=(0 1000000) # rate=(1000) # t/s
repetition_list=(1 2 3 4 5)

wa_list=(3000 5000) # ms
ws_list=(13000 30000) # ms

run_exp() {
    local wa_list=("${!1}")
    local ws_list=("${!2}")

    if [ "$mode" == "nopane" ]; then
        policy="nopolicy"
    fi

    # iterate over all combinations of values
    for duration in "${duration[@]}"; do
        for nanoSleep in "${nanoSleep_list[@]}"; do
            for repetition in "${repetition_list[@]}"; do
                if [ "$nanoSleep" -eq 0 ]; then
                    rate="maxSpeed"
                else
                    rate=$((1000000000/nanoSleep))
                fi

                common_args="-i ${input_file} \
                -l ${duration} \
                -t FIXEDRATE \
                -n ${nanoSleep} \
                -watermark ${watermark_interval}"

                if [ "$mode" == "pane" ]; then
                    if [ "$policy" == "preliminary" ]; then
                        for wa in "${wa_list[@]}"; do
                            for ws in "${ws_list[@]}"; do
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

                                args="-s ${target_folder} \
                                -wa ${wa} \
                                -ws ${ws} \
                                -policy ${policy} \
                                -e true \
                                ${common_args}"

                                log_file="${target_folder}/output.log"                
                                echo "starting experiment for ${id1}/${policy}/${mode} (pane preliminary)"

                                mvn exec:java -Dexec.mainClass="${main_class}" \
                                            -Dexec.args="${args}" \
                                            -Dlog4j2.configurationFile=log4j-silent.xml
                                # mvn exec:java -Dexec.mainClass="${main_class}" \
                                #                 -Dexec.args="${args}" \
                                #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
                            done
                        done

                    else
                    # strict/restart
                        interval=(30000) # ms

                        wa=$(IFS=, ; echo "${wa_list[*]}")
                        ws=$(IFS=, ; echo "${ws_list[*]}")
                        wa_sec=$(for x in "${wa_list[@]}"; do echo -n "$((x / 1000)),"; done | sed 's/,$//')
                        ws_sec=$(for x in "${ws_list[@]}"; do echo -n "$((x / 1000)),"; done | sed 's/,$//')

                        id1="${duration}/${wa_sec}/${ws_sec}/${rate}/${repetition}"
                        target_folder="${base_folder}/${id1}"

                        if [ -d "$target_folder" ]; then
                            echo "cleaning stats files"
                            rm -rf "${target_folder:?}"/*
                        fi
                    
                        # Create folder with id in base folder
                        mkdir -p "$target_folder"

                        args="-s ${target_folder} \
                        -wa ${wa} \
                        -ws ${ws} \
                        -p ${interval} \
                        -policy ${policy} \
                        -e true \
                        ${common_args}"

                        log_file="${target_folder}/output.log"                
                        echo "starting experiment for ${id1}/${policy}/${mode}"
                        args="${args}"

                        mvn exec:java -Dexec.mainClass="${main_class}" \
                                        -Dexec.args="${args}" \
                                        -Dlog4j2.configurationFile=log4j-silent.xml
                        # mvn exec:java -Dexec.mainClass="${main_class}" \
                        #                 -Dexec.args="${args}" \
                        #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
                    fi

                elif [ "$mode" == "nopane" ]; then
                    for wa in "${wa_list[@]}"; do 
                        for ws in "${ws_list[@]}"; do
                            wa_sec=$((wa/1000))
                            ws_sec=$((ws/1000))

                            if [ "$nanoSleep" -eq 0 ]; then
                                rate="maxSpeed"
                            else
                                rate=$((1000000000/nanoSleep))
                            fi

                            id1="${duration}/${wa_sec}/${ws_sec}/${rate}/${repetition}"
                            target_folder="${base_folder}/${id1}"

                            if [ -d "$target_folder" ]; then
                                echo "cleaning stats files"
                                rm -rf "${target_folder:?}"/*
                            fi
                            
                            # Create folder with id in base folder
                            mkdir -p "$target_folder"

                            args="-s ${target_folder} \
                            -wa ${wa} \
                            -ws ${ws} \
                            -e false \
                            ${common_args}"

                            log_file="${target_folder}/output.log"                
                            echo "starting experiment for ${id1}/${policy}/${mode}"
                            args="${args}"

                            mvn exec:java -Dexec.mainClass="${main_class}" \
                                            -Dexec.args="${args}" \
                                            -Dlog4j2.configurationFile=log4j-silent.xml
                            # mvn exec:java -Dexec.mainClass="${main_class}" \
                            #                 -Dexec.args="${args}" \
                            #                 -Dexec.redirectOutput=true >> "$log_file" 2>&1
                        done
                    done
                else
                    echo "invalid mode: must be 'pane' or 'nopane'"
                    exit 1
                fi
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