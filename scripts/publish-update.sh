#!/usr/bin/env bash
# 새 버전 내보내기: 서명된 release APK 를 update/ 에 넣고 version.json 을 갱신한다.
# 사용: ./gradlew assembleRelease && scripts/publish-update.sh && git add update && git commit -m "업데이트 x.y.z" && git push
set -euo pipefail
cd "$(dirname "$0")/.."
APK=app/build/outputs/apk/release/app-release.apk
[ -f "$APK" ] || { echo "먼저 ./gradlew assembleRelease 를 실행하세요"; exit 1; }
CODE=$(grep -oP 'versionCode\s*=\s*\K[0-9]+' app/build.gradle.kts)
NAME=$(grep -oP 'versionName\s*=\s*"\K[^"]+' app/build.gradle.kts)
mkdir -p update
cp "$APK" update/modudoc.apk
SIZE=$(stat -c %s update/modudoc.apk)
SHA=$(sha256sum update/modudoc.apk | cut -d' ' -f1)
NOTES=$(cat RELEASE_NOTES.md 2>/dev/null || echo "모두문서 $NAME")
python3 - "$CODE" "$NAME" "$SIZE" "$SHA" "$NOTES" > update/version.json <<'PY'
import json, sys
code, name, size, sha, notes = sys.argv[1:6]
print(json.dumps({"versionCode": int(code), "versionName": name, "apk": "modudoc.apk",
                  "size": int(size), "sha256": sha, "notes": notes}, ensure_ascii=False, indent=2))
PY
echo "update/ 갱신: v$NAME (versionCode $CODE, $SIZE bytes)"
