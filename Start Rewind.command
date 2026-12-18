#!/usr/bin/env bash
cd "$(dirname "$0")" || exit 1
./scripts/start-local.sh
result=$?
if [ "$result" -ne 0 ]; then
  echo
  echo 'Rewind could not start. See the error above and the logs in .local/.'
  read -r -p 'Press Enter to close this window.'
fi
exit "$result"
