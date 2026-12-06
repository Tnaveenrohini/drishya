#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
ffmpeg -hide_banner -loglevel error -f lavfi -i 'testsrc2=size=160x90:rate=24' -t 1 -c:v libx264 -pix_fmt yuv420p "$tmp/test.mp4"
java -m jdk.compiler/com.sun.tools.javac.Main -d "$tmp" \
  app/src/main/java/com/drishya/player/LocalVideoShareServer.java \
  tests/wifi-share/LocalVideoShareTest.java
java -cp "$tmp" com.drishya.player.LocalVideoShareTest "$tmp/test.mp4"
