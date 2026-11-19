#!/bin/sh
# Compiles and runs the concurrency experiments; results land in ../results/concurrency.
# Close other heavy programs first: timings are wall-clock on this laptop.
set -e
cd "$(dirname "$0")"
OUT=../results/concurrency
mkdir -p "$OUT"
rm -rf out && javac -d out src/*.java
java -cp out RegistryTest | tee "$OUT/registry_test_output.txt"
java -cp out Main full "$OUT" | tee "$OUT/final_run_output.txt"
java -cp out Main baseline1t "$OUT" | tee "$OUT/baseline_1thread_output.txt"
python3 plot_results.py
