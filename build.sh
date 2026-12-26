#!/bin/bash
set -euo pipefail
cd "$(dirname "$0")"
if [ -z "${JAVA_HOME:-}" ] && [ -d /workspace/tools/jdk21 ]; then export JAVA_HOME=/workspace/tools/jdk21; fi
MVN=/workspace/tools/maven/bin/mvn
if command -v mvn >/dev/null 2>&1; then MVN=mvn; fi
"$MVN" -B clean package
cp target/RaksAttendance-1.0.0.jar ./RaksAttendance-1.0.0.jar
