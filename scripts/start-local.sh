#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
project_dir="$PWD"
mkdir -p .local

if curl --fail --silent http://127.0.0.1:5173/api/health >/dev/null 2>&1; then
  echo 'Rewind is already running: http://127.0.0.1:5173'
  exit 0
fi

bundled_node="$HOME/.cache/codex-runtimes/codex-primary-runtime/dependencies/node/bin"
if [ -x "$bundled_node/node" ]; then export PATH="$bundled_node:$PATH"; fi
if ! node --version >/dev/null 2>&1; then echo 'Install Node.js 22 or newer.'; exit 1; fi
if [ -z "${JAVA_HOME:-}" ]; then
  if /usr/libexec/java_home >/dev/null 2>&1; then
    export JAVA_HOME="$(/usr/libexec/java_home)"
  elif [ -x '/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/java' ]; then
    export JAVA_HOME='/Applications/Android Studio.app/Contents/jbr/Contents/Home'
  fi
fi
export PATH="${JAVA_HOME:-/usr}/bin:$PATH"
maven_command="$(command -v mvn || true)"
if [ -z "$maven_command" ] && [ -x ../../work/tools/apache-maven-3.9.9/bin/mvn ]; then
  maven_command="$project_dir/../../work/tools/apache-maven-3.9.9/bin/mvn"
fi
if [ -z "$maven_command" ]; then echo 'Install Maven 3.9 or newer.'; exit 1; fi
if [ ! -d node_modules ]; then npm ci; fi
if [ ! -d frontend/node_modules ]; then npm ci --prefix frontend; fi
if [ -d ../../work/m2 ]; then
  if ! "$maven_command" -q -f backend/pom.xml package -DskipTests "-Dmaven.repo.local=$project_dir/../../work/m2" >.local/build.log 2>&1; then cat .local/build.log; exit 1; fi
else
  if ! "$maven_command" -q -f backend/pom.xml package -DskipTests >.local/build.log 2>&1; then cat .local/build.log; exit 1; fi
fi

db_pid='';api_pid='';web_pid=''
cleanup() {
  for rewind_pid in "$web_pid" "$api_pid" "$db_pid"; do
    if [ -n "$rewind_pid" ]; then kill "$rewind_pid" 2>/dev/null || true; fi
  done
}
trap cleanup EXIT
trap 'exit 0' INT TERM
node scripts/database.mjs >.local/database.log 2>&1 & db_pid=$!
for _ in $(seq 1 60); do
  if grep -q 'Rewind PostgreSQL is ready' .local/database.log; then break; fi
  if ! kill -0 "$db_pid" 2>/dev/null; then cat .local/database.log; exit 1; fi
  sleep 1
done
if ! grep -q 'Rewind PostgreSQL is ready' .local/database.log; then cat .local/database.log; exit 1; fi
java -jar backend/target/rewind-tickets-1.0.0.jar >.local/api.log 2>&1 & api_pid=$!
for _ in $(seq 1 60); do
  if curl --fail --silent http://127.0.0.1:8080/api/health >/dev/null; then break; fi
  if ! kill -0 "$api_pid" 2>/dev/null; then cat .local/api.log; exit 1; fi
  sleep 1
done
if ! curl --fail --silent http://127.0.0.1:8080/api/health >/dev/null; then cat .local/api.log; exit 1; fi
(cd frontend && exec node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 5173 --strictPort) >.local/web.log 2>&1 & web_pid=$!
for _ in $(seq 1 30); do
  if curl --fail --silent http://127.0.0.1:5173 >/dev/null; then break; fi
  if ! kill -0 "$web_pid" 2>/dev/null; then cat .local/web.log; exit 1; fi
  sleep 1
done
if ! curl --fail --silent http://127.0.0.1:5173 >/dev/null; then cat .local/web.log; exit 1; fi
echo 'Rewind is ready: http://127.0.0.1:5173'
echo 'Logs: .local/database.log, .local/api.log, .local/web.log'
echo 'Press Ctrl+C to stop.'
while kill -0 "$web_pid" 2>/dev/null && kill -0 "$api_pid" 2>/dev/null && kill -0 "$db_pid" 2>/dev/null; do sleep 2; done
echo 'A Rewind service stopped. Check the logs in .local/.'
exit 1
