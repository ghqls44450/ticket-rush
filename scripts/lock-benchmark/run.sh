#!/usr/bin/env bash
#
# 목적:
# 좌석 점유 락 전략마다 같은 트래픽(BURST, MALICIOUS)을 보내 결과를 표로 남긴다.
#
# 사용법 (back 디렉터리에서):
# ./scripts/lock-benchmark/run.sh                         # 4개 전략 모두
# ./scripts/lock-benchmark/run.sh OPTIMISTIC REDIS_LOCK   # 지정한 전략만
#
# 전략마다 다음 순서로 실행한다.
# 1. central-server를 SEAT_HOLD_LOCK_STRATEGY=<전략>으로 다시 띄우고 health와 시작 로그로 전략을 확인한다.
# 2. 워밍업 BURST를 한 번 보낸다. (서버 JIT, HikariCP 풀, HTTP 지표를 데우는 용도, 기록하지 않음)
# 3. ROUNDS번 반복: BURST(서로 다른 좌석) -> MALICIOUS(좌석 1개). 매 실행마다 처음 쓰는 좌석을 쓴다.
# 4. 실행마다 request-server 요약 로그와 central-server 지표(/actuator/prometheus)의 전후 차이를 기록한다.
#
# 실행 전 조건:
# - docker compose 스택이 떠 있다. (mysql-master, redis, central-server)
# - seat 테이블에 SEAT_ID_START부터 필요한 만큼 AVAILABLE 좌석이 있다. 부족하면 시작 전에 멈춘다.
#
# 환경 변수 (기본값):
# ROUNDS=3
# BURST_COUNT=2000  BURST_CONCURRENCY=100
# MALICIOUS_COUNT=300  MALICIOUS_CONCURRENCY=100
# WARMUP_COUNT=500  (전략마다 서버 JIT, 커넥션 풀을 데우는 BURST. BURST_CONCURRENCY로 보낸다)
# SEAT_ID_START=1
# CENTRAL_SERVER_URL=http://localhost:18080
#
# 결과:
# scripts/lock-benchmark/output/<시각>/runs.tsv   실행별 원본 값
# scripts/lock-benchmark/output/<시각>/summary.md 전략별 평균 표

set -euo pipefail

ROUNDS="${ROUNDS:-3}"
BURST_COUNT="${BURST_COUNT:-2000}"
BURST_CONCURRENCY="${BURST_CONCURRENCY:-100}"
MALICIOUS_COUNT="${MALICIOUS_COUNT:-300}"
MALICIOUS_CONCURRENCY="${MALICIOUS_CONCURRENCY:-100}"
WARMUP_COUNT="${WARMUP_COUNT:-500}"
SEAT_ID_START="${SEAT_ID_START:-1}"
CENTRAL_SERVER_URL="${CENTRAL_SERVER_URL:-http://localhost:18080}"

if [ "$#" -gt 0 ]; then
	STRATEGIES=("$@")
else
	STRATEGIES=(CONDITIONAL_UPDATE PESSIMISTIC OPTIMISTIC REDIS_LOCK)
fi

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
BACK_DIR="$(cd "${SCRIPT_DIR}/../.." && pwd)"
OUTPUT_DIR="${SCRIPT_DIR}/output/$(date +%Y%m%d-%H%M%S)"
RUNS_TSV="${OUTPUT_DIR}/runs.tsv"
SUMMARY_MD="${OUTPUT_DIR}/summary.md"

cd "${BACK_DIR}"
mkdir -p "${OUTPUT_DIR}"

log() {
	echo "[$(date +%H:%M:%S)] $*"
}

mysql_query() {
	docker compose exec -T mysql-master mysql -uroot -prootpassword ticket -N -B -e "$1" 2>/dev/null
}

# ---------------------------------------------------------------
# 좌석이 충분한지 확인
# ---------------------------------------------------------------
SEATS_PER_STRATEGY=$((WARMUP_COUNT + ROUNDS * (BURST_COUNT + 1)))
SEATS_NEEDED=$((SEATS_PER_STRATEGY * ${#STRATEGIES[@]}))
SEAT_ID_END=$((SEAT_ID_START + SEATS_NEEDED - 1))

available=$(mysql_query "SELECT COUNT(*) FROM seat WHERE id BETWEEN ${SEAT_ID_START} AND ${SEAT_ID_END} AND status = 'AVAILABLE'")
if [ "${available}" != "${SEATS_NEEDED}" ]; then
	echo "좌석 ${SEAT_ID_START}~${SEAT_ID_END} 중 AVAILABLE이 ${available}/${SEATS_NEEDED}개라 측정할 수 없습니다." >&2
	echo "더미 데이터를 다시 적재하거나 SEAT_ID_START를 바꾸세요. (scripts/data-load/README.md)" >&2
	exit 1
fi
log "좌석 ${SEAT_ID_START}~${SEAT_ID_END} (${SEATS_NEEDED}개) 사용"

# ---------------------------------------------------------------
# 빌드: central-server 이미지, request-server jar
# ---------------------------------------------------------------
log "central-server 이미지 빌드"
docker compose build -q central-server

log "request-server jar 빌드"
(cd request-server && ./gradlew bootJar -q)
REQUEST_SERVER_JAR="$(ls request-server/build/libs/*.jar | grep -v -- '-plain.jar' | head -1)"

# ---------------------------------------------------------------
# 함수
# ---------------------------------------------------------------
start_central_server() {
	local strategy="$1"

	log "central-server를 ${strategy} 전략으로 다시 시작"
	SEAT_HOLD_LOCK_STRATEGY="${strategy}" docker compose up -d --no-build --no-deps --force-recreate central-server >/dev/null 2>&1

	for _ in $(seq 1 60); do
		if curl -sf "${CENTRAL_SERVER_URL}/actuator/health" >/dev/null 2>&1; then
			break
		fi
		sleep 2
	done

	local server_log
	server_log="$(docker compose logs central-server 2>/dev/null)"
	if [[ "${server_log}" != *"좌석 점유 락 전략 - ${strategy}"* ]]; then
		echo "central-server가 ${strategy} 전략으로 시작되지 않았습니다." >&2
		docker compose logs --tail 50 central-server >&2
		exit 1
	fi
}

# 실행한 전략의 central-server 지표를 "이름 값" 줄로 출력한다.
snapshot_metrics() {
	curl -sf "${CENTRAL_SERVER_URL}/actuator/prometheus" \
		| grep -E '^seat_hold_(attempts|lock_conflicts)_total\{' \
		| python3 -I -c '
import re, sys
for line in sys.stdin:
    labels, value = line.rsplit(" ", 1)
    result = re.search(r"result=\"([a-z_]+)\"", labels)
    name = "conflicts" if "lock_conflicts" in labels else result.group(1)
    print(name, float(value))
'
}

# request-server를 실행하고 "모드 종료" 요약 줄을 돌려준다.
run_traffic() {
	local profile="$1" seat_id="$2" count="$3" concurrency="$4"

	java -jar "${REQUEST_SERVER_JAR}" \
		--spring.profiles.active="${profile}" \
		--traffic.seat-id-start="${seat_id}" \
		--traffic.request-count="${count}" \
		--traffic.concurrency="${concurrency}" 2>&1 \
		| grep "모드 종료" | tail -1
}

# 요약 줄, 지표 전후 값을 TSV 한 줄로 만든다.
record_run() {
	local strategy="$1" scenario="$2" round="$3" summary="$4" before="$5" after="$6"

	python3 -I - "${strategy}" "${scenario}" "${round}" "${summary}" "${before}" "${after}" >>"${RUNS_TSV}" <<'PY'
import re, sys

strategy, scenario, round_, summary, before, after = sys.argv[1:]

def parse_metrics(text):
    values = {}
    for line in text.splitlines():
        if line.strip():
            name, value = line.split()
            values[name] = float(value)
    return values

b, a = parse_metrics(before), parse_metrics(after)
delta = {k: int(a.get(k, 0) - b.get(k, 0)) for k in ("success", "rejected", "not_found", "conflicts")}
fields = dict(re.findall(r"(\w+)=([\d.]+)", summary))

row = [
    strategy, scenario, round_,
    fields.get("requestCount", ""), fields.get("successCount", ""),
    fields.get("rejectedCount", "0"), fields.get("failureCount", ""),
    fields.get("durationMs", ""), fields.get("tps", ""),
    fields.get("averageElapsedMs", ""), fields.get("p50Ms", ""), fields.get("p95Ms", ""),
    fields.get("p99Ms", ""), fields.get("maxElapsedMs", ""),
    str(delta["success"]), str(delta["rejected"]), str(delta["conflicts"]),
]
print("\t".join(row))
PY
}

# ---------------------------------------------------------------
# 측정
# ---------------------------------------------------------------
printf 'strategy\tscenario\tround\trequests\tsuccess\trejected\tfailure\tdurationMs\ttps\tavgMs\tp50Ms\tp95Ms\tp99Ms\tmaxMs\tserverSuccess\tserverRejected\tconflicts\n' >"${RUNS_TSV}"

next_seat="${SEAT_ID_START}"

for strategy in "${STRATEGIES[@]}"; do
	start_central_server "${strategy}"

	log "${strategy} 워밍업 (좌석 ${next_seat}부터 ${WARMUP_COUNT}건)"
	run_traffic burst "${next_seat}" "${WARMUP_COUNT}" "${BURST_CONCURRENCY}" >/dev/null
	next_seat=$((next_seat + WARMUP_COUNT))

	for round in $(seq 1 "${ROUNDS}"); do
		before="$(snapshot_metrics)"
		summary="$(run_traffic burst "${next_seat}" "${BURST_COUNT}" "${BURST_CONCURRENCY}")"
		sleep 1
		after="$(snapshot_metrics)"
		record_run "${strategy}" BURST "${round}" "${summary}" "${before}" "${after}"
		log "${strategy} BURST ${round}/${ROUNDS} - ${summary#*- }"
		next_seat=$((next_seat + BURST_COUNT))

		before="$(snapshot_metrics)"
		summary="$(run_traffic malicious "${next_seat}" "${MALICIOUS_COUNT}" "${MALICIOUS_CONCURRENCY}")"
		sleep 1
		after="$(snapshot_metrics)"
		record_run "${strategy}" MALICIOUS "${round}" "${summary}" "${before}" "${after}"
		log "${strategy} MALICIOUS ${round}/${ROUNDS} - ${summary#*- }"
		next_seat=$((next_seat + 1))
	done
done

# 측정이 끝나면 기본 전략으로 되돌린다.
start_central_server CONDITIONAL_UPDATE

# ---------------------------------------------------------------
# 요약
# ---------------------------------------------------------------
python3 -I - "${RUNS_TSV}" >"${SUMMARY_MD}" <<'PY'
import csv, sys
from collections import OrderedDict

rows = list(csv.DictReader(open(sys.argv[1]), delimiter="\t"))
groups = OrderedDict()
for row in rows:
    groups.setdefault((row["scenario"], row["strategy"]), []).append(row)

def avg(items, key):
    return sum(float(r[key]) for r in items) / len(items)

def total(items, key):
    return sum(int(r[key]) for r in items)

first = rows[0]
print(f"라운드 {max(int(r['round']) for r in rows)}회 평균. 응답 시간은 request-server가 잰 요청 왕복 시간(ms)이다.\n")

for scenario in ("BURST", "MALICIOUS"):
    items = [(k[1], v) for k, v in groups.items() if k[0] == scenario]
    if not items:
        continue
    print(f"### {scenario} (요청 {items[0][1][0]['requests']}건)\n")
    print("| 전략 | TPS | 평균 | P50 | P95 | P99 | 최대 | 성공(합계) | 거절(합계) | 오류(합계) | 락 충돌(합계) |")
    print("|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|")
    for strategy, runs in items:
        print(
            f"| {strategy} | {avg(runs, 'tps'):.1f} | {avg(runs, 'avgMs'):.0f} | {avg(runs, 'p50Ms'):.0f} | "
            f"{avg(runs, 'p95Ms'):.0f} | {avg(runs, 'p99Ms'):.0f} | {avg(runs, 'maxMs'):.0f} | "
            f"{total(runs, 'success')} | {total(runs, 'rejected')} | {total(runs, 'failure')} | {total(runs, 'conflicts')} |"
        )
    print()

mismatches = [r for r in rows if r["success"] != r["serverSuccess"]]
duplicated = [r for r in rows if r["scenario"] == "MALICIOUS" and r["success"] != "1"]
print("### 검증\n")
print(f"- MALICIOUS 성공이 1건이 아닌 실행: {len(duplicated)}건")
print(f"- request-server 성공 수와 central-server success counter가 다른 실행: {len(mismatches)}건")
PY

log "완료 - ${SUMMARY_MD}"
cat "${SUMMARY_MD}"
