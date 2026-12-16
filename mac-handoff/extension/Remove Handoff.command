#!/bin/sh
set -eu
folder=$(CDPATH= cd -P -- "$(dirname -- "$0")" && pwd -P)
exec "$folder/Install Handoff.command" --remove
