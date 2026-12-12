#!/usr/bin/env bash
# Retry a Gradle task when external Maven repositories temporarily throttle requests.
# Persistent build or test failures still fail the job after the configured attempts.
set -uo pipefail

if (( $# == 0 )); then
  echo "Usage: retry-gradle-task.sh <command> [args...]" >&2
  exit 64
fi

max_attempts="${MILA_GRADLE_MAX_ATTEMPTS:-3}"
if [[ ! "$max_attempts" =~ ^[1-9][0-9]*$ ]]; then
  echo "MILA_GRADLE_MAX_ATTEMPTS must be a positive integer." >&2
  exit 64
fi

attempt=1
while (( attempt <= max_attempts )); do
  echo "Gradle attempt ${attempt}/${max_attempts}: $*"
  if "$@"; then
    exit 0
  else
    status=$?
  fi

  if (( attempt == max_attempts )); then
    echo "Gradle task failed after ${max_attempts} attempts (exit ${status})." >&2
    exit "$status"
  fi

  delay=$((attempt * 30))
  echo "Gradle task failed with exit ${status}; retrying in ${delay}s." >&2
  sleep "$delay"
  attempt=$((attempt + 1))
done

exit 1
