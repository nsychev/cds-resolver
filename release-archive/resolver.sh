#!/bin/env bash

# Usage:
#   ./resolver.sh                 start the resolver
#   ./resolver.sh --local         one machine only: free port, opens the operator view in a browser
#   ./resolver.sh --help          list every option

PORT=8002
CONFIG_DIR=config
CREDS_FILE=creds.json

# Leave empty to let anyone who opens /host drive the resolving.
HOST_PASSWORD=

# Leave empty to let anyone who opens / watch the resolving.
VIEW_PASSWORD=

# Set when a reverse proxy serves this app under a prefix, e.g. /resolver. The proxy has to pass
# the prefix through; see examples/nginx_site.conf.
BASE_PATH=

if [[ "$#" -eq 0 ]]; then
  EXTRA_ARGS="--port=$PORT"
  if [[ -n "$HOST_PASSWORD" ]]; then
    EXTRA_ARGS="$EXTRA_ARGS --host-password=$HOST_PASSWORD"
  fi
  if [[ -n "$VIEW_PASSWORD" ]]; then
    EXTRA_ARGS="$EXTRA_ARGS --view-password=$VIEW_PASSWORD"
  fi
  if [[ -n "$BASE_PATH" ]]; then
    EXTRA_ARGS="$EXTRA_ARGS --base-path=$BASE_PATH"
  fi
fi

java -jar resolver.jar \
    ${EXTRA_ARGS-} \
    --config-directory=${CONFIG_DIR} \
    --creds=${CREDS_FILE} \
    "$@"
