set -euo pipefail

async_profiler_bin="${HOME}/async-profiler-4.3-linux-x64/bin/asprof"
profile_event="${1:-wall}" # wall/cpu/alloc/lock
profile_duration="${2:-30}" # seconds
startup_wait="${3:-20}" # seconds
output_file="${4:-${profile_event}.html}"

usecase="synthetic"
sort="sorted"
policy="restart"
mode="pane"
agg="heavy"
group="group1"

main_class="usecases.synthetic.QuerySynthetic"

cleanup() {
  echo "stopping experiment process group..."
  if [[ -n "${launcher_pid:-}" ]]; then
    kill -- -"$launcher_pid" 2>/dev/null || true
    wait "$launcher_pid" 2>/dev/null || true
  fi
}

trap cleanup EXIT INT TERM

echo "starting syntheticquery via pane.sh in background..."
setsid ./scripts/pane.sh "${usecase}" "${sort}" "${policy}" "${mode}" "${agg}" "${group}" &
launcher_pid=$!

echo "launcher PID (also PGID) = ${launcher_pid}"
echo "waiting ${startup_wait} seconds for JVM to start..."
sleep "${startup_wait}"

echo "looking for Java PID of ${main_class} ..."
JAVA_PID="$(jps -l | awk -v mc="${main_class}" '$2 == mc {print $1; exit}')"
if [[ -z "${JAVA_PID}" ]]; then
  echo "jps did not show ${main_class}. Falling back to ps..."
  JAVA_PID="$(ps -eo pid,args | grep java | grep "${main_class}" | grep -v grep | awk 'NR==1{print $1}')"
fi

if [[ -z "${JAVA_PID}" ]]; then
  echo "ERROR: could not find Java PID for ${main_class}"
  echo "Try running: jps -l ; ps -ef | grep QuerySynthetic"
  exit 1
fi

echo "Java PID = ${JAVA_PID}"
echo "running async-profiler: event=${profile_event}, duration=${profile_duration}s, output=${output_file}"

"${async_profiler_bin}" -e "${profile_event}" -d "${profile_duration}" -f "${output_file}" "${JAVA_PID}"

echo "profiling complete, output saved to ${output_file}"
echo "exiting script, cleanup trap will stop pane.sh and its children."


# #!/usr/bin/env bash
# set -euo pipefail

# # ===== user config =====
# async_profiler_bin="${HOME}/async-profiler-4.3-linux-x64/bin/asprof"
# profile_event="${1:-wall}" # wall / cpu / alloc / lock ...
# profile_duration="${2:-30}" # seconds
# startup_wait="${3:-20}" # seconds
# output_file="${4:-profile.html}"

# # ===== experiment command =====
# usecase="synthetic"
# sort="sorted"
# policy="restart"
# mode="pane"
# agg="heavy"
# group="group1"

# main_class="usecases.synthetic.QuerySynthetic"

# echo "Starting query via pane.sh in background..."
# ./scripts/pane.sh "${usecase}" "${sort}" "${policy}" "${mode}" "${agg}" "${group}" &
# launcher_pid=$!

# echo "Launcher PID = ${launcher_pid}"
# echo "Waiting ${startup_wait}s for JVM to start..."
# sleep "${startup_wait}"

# echo "Looking for Java PID of ${main_class} ..."
# JAVA_PID="$(jps -l | awk -v mc="${main_class}" '$2 == mc {print $1; exit}')"

# if [[ -z "${JAVA_PID}" ]]; then
#   echo "jps did not show ${main_class}. Falling back to ps..."
#   JAVA_PID="$(ps -eo pid,args | grep java | grep "${main_class}" | grep -v grep | awk 'NR==1{print $1}')"
# fi

# if [[ -z "${JAVA_PID}" ]]; then
#   echo "ERROR: Could not find Java PID for ${main_class}"
#   echo "Try running: jps -l ; ps -ef | grep QuerySynthetic"
#   kill "${launcher_pid}" 2>/dev/null || true
#   exit 1
# fi

# echo "Java PID = ${JAVA_PID}"
# echo "Running async-profiler: event=${profile_event}, duration=${profile_duration}s, output=${output_file}"

# "${async_profiler_bin}" -e "${profile_event}" -d "${profile_duration}" -f "${output_file}" "${JAVA_PID}"

# echo "Profiling complete. Output saved to ${output_file}"

# echo "Stopping launcher PID ${launcher_pid} ..."
# kill "${launcher_pid}" 2>/dev/null || true

# echo "Done."