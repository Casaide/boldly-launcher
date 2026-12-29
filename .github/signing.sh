#!/bin/sh
# Writes the signing properties build.sh reads, from the repository's secrets,
# into the runner's temp folder (never the checkout), and prints their path.
set -e
umask 077
printf '%s' "$BOLDLY_KEYSTORE" | base64 -d > "$RUNNER_TEMP/boldly.p12"
cat > "$RUNNER_TEMP/boldly.properties" <<END
boldly.store=$RUNNER_TEMP/boldly.p12
boldly.storePassword=$BOLDLY_KEYSTORE_PASSWORD
boldly.alias=boldly
boldly.keyPassword=$BOLDLY_KEYSTORE_PASSWORD
END
echo "$RUNNER_TEMP/boldly.properties"
