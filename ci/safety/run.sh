#!/bin/sh
set -e
cd "$(dirname "$0")/../.."
J=app/src/main/java/com/atlascompany/aura
out=$(mktemp -d)
javac -encoding UTF-8 -d "$out" $J/Vault.java $J/FileOps.java ci/safety/Places.java ci/safety/SafetyTest.java
LANG=C.UTF-8 LC_ALL=C.UTF-8 java -Dsun.jnu.encoding=UTF-8 -Dfile.encoding=UTF-8 -cp "$out" com.atlascompany.aura.SafetyTest
javac -encoding UTF-8 -d "$out" $J/AudioTags.java ci/safety/TagsTest.java
java -cp "$out" com.atlascompany.aura.TagsTest
javac -encoding UTF-8 -d "$out" $J/Cloud.java ci/safety/CloudTest.java
LANG=C.UTF-8 LC_ALL=C.UTF-8 java -Dsun.jnu.encoding=UTF-8 -cp "$out" com.atlascompany.aura.CloudTest
