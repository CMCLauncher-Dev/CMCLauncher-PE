#!/usr/bin/env bash
set -euo pipefail

PROPS="gradle.properties"

CODE=$(sed -n 's/^launcher_version_code=//p' "$PROPS" | head -1)
NAME=$(sed -n 's/^launcher_version_name=//p' "$PROPS" | head -1)

if [[ -z "$CODE" || -z "$NAME" ]]; then
  echo "::error::launcher_version_code/launcher_version_name missing in $PROPS"
  exit 1
fi

NEW_CODE=$((CODE + 1))

if [[ "$NAME" =~ ^(.*-)(alpha|beta|rc)([0-9]+)$ ]]; then
  n=$((10#${BASH_REMATCH[3]} + 1))
  NEW_NAME="${BASH_REMATCH[1]}${BASH_REMATCH[2]}${n}"
elif [[ "$NAME" =~ ^([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
  p=$((10#${BASH_REMATCH[3]} + 1))
  NEW_NAME="${BASH_REMATCH[1]}.${BASH_REMATCH[2]}.${p}"
else
  echo "::error::Unsupported launcher_version_name: $NAME"
  exit 1
fi

sed -i "s/^launcher_version_code=.*/launcher_version_code=${NEW_CODE}/" "$PROPS"
sed -i "s/^launcher_version_name=.*/launcher_version_name=${NEW_NAME}/" "$PROPS"

echo "Bumped launcher version to ${NEW_NAME} (code ${NEW_CODE})"