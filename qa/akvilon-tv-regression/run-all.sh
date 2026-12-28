#!/usr/bin/env sh
set -eu
HERE=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
python3 "$HERE/run.py" --prove-legacy-failure
if [ "$#" -eq 3 ]; then
  # Native runner supplied separately: path, production source root, ecj.jar.
  sh "$1" "$2" "$3"
elif [ "$#" -ne 0 ]; then
  echo "usage: $0 [native-runner app-source-root ecj.jar]" >&2
  exit 2
fi

