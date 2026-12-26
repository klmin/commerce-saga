#!/usr/bin/env bash
# 의존성 저장소가 잠깐 429 를 줘도 Gradle 이 다시 받아 빌드가 이어지는지 확인한다 (루트 gradle.properties 의 재시도 설정).
# 처음 4번은 429 를 주는 가짜 저장소에서 작은 프로젝트가 의존성을 받는다. Gradle 기본(3번)이면 실패한다. 약 15초 기다린다.
# 필요: node, JDK. 로컬 Gradle 캐시는 건드리지 않는다
set -euo pipefail

ROOT=$(cd "$(dirname "$0")/.." && pwd)
work=$(mktemp -d)
server=""
trap '[ -z "$server" ] || kill "$server" 2> /dev/null || true; rm -rf "$work"' EXIT

cat > "$work/server.mjs" <<'EOF'
import { createServer } from 'node:http';
const REJECT = 4;
const POM = '<project><modelVersion>4.0.0</modelVersion><groupId>x</groupId><artifactId>y</artifactId><version>1</version></project>';
let pom = 0;
createServer((req, res) => {
  const isPom = req.url.endsWith('.pom');
  const status = isPom ? (++pom <= REJECT ? 429 : 200) : req.url.endsWith('.jar') ? 200 : 404;
  console.error(`${req.method} ${req.url} ${status}`);
  res.writeHead(status).end(status !== 200 ? '' : isPom ? POM : 'jar');
}).listen(0, '127.0.0.1', function () { console.log(this.address().port); });
EOF
node "$work/server.mjs" > "$work/port" 2> "$work/requests" &
server=$!
# 바쁜 러너에서는 node 가 뜨는 데 몇 초씩 걸린다. 포트를 모른 채 넘어가면 아래 검사가 엉뚱한 이유로 실패한다
for _ in $(seq 600); do
  [ -s "$work/port" ] && break
  kill -0 "$server" 2> /dev/null || break
  sleep 0.1
done
[ -s "$work/port" ] || { cat "$work/requests" >&2; echo "가짜 저장소가 뜨지 않아 재시도를 확인하지 못했다" >&2; exit 1; }

mkdir "$work/project" "$work/home"
cp "$ROOT/gradle.properties" "$work/project/"
echo "rootProject.name = 'retry'" > "$work/project/settings.gradle"
cat > "$work/project/build.gradle" <<EOF
configurations { probe }
repositories { maven { url = 'http://127.0.0.1:$(cat "$work/port")/'; allowInsecureProtocol = true } }
dependencies { probe 'x:y:1' }
tasks.register('resolve') { def files = configurations.probe; doLast { println "받음: \${files.files*.name}" } }
EOF

# 가짜 의존성이 캐시(CI 는 저장까지 한다)에 섞이지 않게 홈을 따로 두고, 이미 받은 Gradle 배포판만 같이 쓴다
"$ROOT/gradlew" --version > /dev/null
ln -s "${GRADLE_USER_HOME:-$HOME/.gradle}/wrapper" "$work/home/wrapper"
status=0
"$ROOT/gradlew" -g "$work/home" -p "$work/project" --no-daemon --quiet resolve || status=$?
cat "$work/requests"
[ "$status" = 0 ] || { echo "429 뒤에 다시 받지 못했다. Gradle 이 재시도 속성 이름을 바꿨는지 본다(gradle.properties)" >&2; exit 1; }
