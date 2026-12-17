# lock-benchmark

좌석 점유 락 전략(`CONDITIONAL_UPDATE`, `PESSIMISTIC`, `OPTIMISTIC`, `REDIS_LOCK`)에 같은 트래픽을 보내 결과를 표로 남긴다.

## 시나리오

| 시나리오 | 기본 조건 | 보는 것 |
|---|---|---|
| BURST | 서로 다른 좌석 2,000개, concurrency 100 | 경쟁이 없을 때 전략이 더하는 비용 |
| MALICIOUS | 좌석 1개에 300건, concurrency 100 | 경쟁이 심할 때 정합성(성공 1건), 응답 시간, 락 충돌 |

전략마다 워밍업 BURST 500건을 보낸 뒤, BURST와 MALICIOUS를 번갈아 3라운드 실행한다. 매 실행은 처음 쓰는 좌석을 쓴다.

## 실행 전 준비

1. docker compose 스택을 띄운다. (`mysql-master`, `redis`, `central-server`)
2. 좌석 데이터를 준비한다. 기본값으로 4개 전략을 돌리면 좌석 1~26,012가 `AVAILABLE`이어야 한다. 부족하면 스크립트가 시작 전에 멈춘다.
   - 적재 방법은 [scripts/data-load/README.md](../data-load/README.md)를 본다.
   - 측정이 끝난 좌석은 `HELD`로 남는다. 5분 뒤 스케줄러가 `AVAILABLE`로 되돌리므로, 바로 다시 측정하려면 `SEAT_ID_START`를 바꾼다.

## 실행

`back` 디렉터리에서 실행한다. 4개 전략 기본값 기준으로 약 5분 걸린다.

```bash
./scripts/lock-benchmark/run.sh
```

일부 전략만 실행할 수도 있다.

```bash
./scripts/lock-benchmark/run.sh OPTIMISTIC REDIS_LOCK
```

| 환경 변수 | 기본값 | 설명 |
|---|---|---|
| `ROUNDS` | `3` | 전략마다 반복 횟수 |
| `BURST_COUNT`, `BURST_CONCURRENCY` | `2000`, `100` | BURST 요청 수와 동시 요청 수 |
| `MALICIOUS_COUNT`, `MALICIOUS_CONCURRENCY` | `300`, `100` | MALICIOUS 요청 수와 동시 요청 수 |
| `WARMUP_COUNT` | `500` | 전략마다 측정 전에 보내는 BURST 요청 수 |
| `SEAT_ID_START` | `1` | 첫 좌석 ID |
| `CENTRAL_SERVER_URL` | `http://localhost:18080` | central-server 주소 |

스크립트는 central-server 이미지를 다시 빌드하고 전략마다 컨테이너를 다시 만든다. 끝나면 `CONDITIONAL_UPDATE`로 되돌린다.

## 결과

`output/<시각>/`에 남는다.

| 파일 | 내용 |
|---|---|
| `runs.tsv` | 실행 한 번마다 request-server 요약 값과 central-server 지표 차이 |
| `summary.md` | 전략, 시나리오별 라운드 평균 표와 검증 결과 |

- 응답 시간(평균, P50/P95/P99, 최대)과 TPS는 request-server가 잰 값이다.
- 락 충돌은 central-server `seat_hold_lock_conflicts_total`의 실행 전후 차이다.
- 검증 항목: MALICIOUS 성공이 1건이 아닌 실행 수, request-server 성공 수와 central-server success counter가 다른 실행 수. 둘 다 0이어야 한다.
