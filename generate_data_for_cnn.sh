#!/bin/bash

# Exit immediately if a command exits with a non-zero status
set -e

# ==========================================
# Configuration Variables
# ==========================================
JAVA_BIN="java"
JVM_OPTS="-Xmx62g"
JAR_PATH="./cli/build/libs/cli-standalone.jar"
MAIN_CLASS="org.example.GenerateGamesMCTSKt"

# Run Settings
TOTAL_GAMES=500
THREADS=22

# Base command string
CMD="$JAVA_BIN $JVM_OPTS -cp $JAR_PATH $MAIN_CLASS"

# ==========================================
# Execution
# ==========================================

echo "Starting Run 1..."
$CMD

echo "Starting Run 2..."
$CMD

echo "Starting Run 3..."
$CMD

echo "Starting Run 4..."
$CMD

echo "Starting Run 5..."
$CMD

echo "All experiments completed successfully!"