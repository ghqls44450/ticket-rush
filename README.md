# Ticket Rush Backend

대용량 트래픽 상황의 티켓 예매 시스템을 직접 설계하고 구현하는 백엔드 프로젝트다.
예매 서비스에서 실제로 문제가 되는 동시성, 읽기/쓰기 분리, 캐시, 모니터링을
로컬 환경에서 직접 재현하고 검증하는 데 목적이 있다.

## 한 줄 소개

공연 예매 오픈런 상황을 가정하고,
같은 좌석에 동시에 몰리는 요청을 안정적으로 처리하기 위한 백엔드 구조를 구현하는 프로젝트다.

## 왜 이 프로젝트를 만들었는가

일반적인 CRUD 중심 프로젝트만으로는
트래픽 폭주, 좌석 중복 예매, 복제 지연, 캐시 일관성 같은 문제를 깊게 다루기 어렵다.

이 프로젝트를 진행하면서 아래 문제들을 고민하며 해결하는 것을 목표로 한다.

- 같은 좌석에 여러 사용자가 동시에 요청하면 어떻게 막을 것인가
- 조회와 쓰기 부하를 어떻게 분리할 것인가
- 인기 공연 조회를 어떻게 캐싱할 것인가
- 성능 저하와 병목을 어떤 지표로 확인할 것인가

## 핵심 기술 과제

### 1. 동시성 제어

같은 좌석에 대한 중복 예매를 방지하기 위해
상태 전이와 락 전략을 비교하고 적용한다. ([좌석 점유 락 전략](#좌석-점유-락-전략))

### 2. 읽기/쓰기 분리

MySQL Master-Slave 레플리케이션을 직접 구성하고,
쓰기와 조회 트래픽을 분리해 부하 분산 구조를 검증한다.

### 3. 캐시와 임시 점유

Redis를 사용해 인기 조회 데이터를 캐싱하고,
좌석 임시 점유 상태를 TTL 기반으로 제어한다.

### 4. 관측 가능성

Prometheus와 Grafana를 연결해
TPS, 응답 시간, 병목 지점을 직접 확인할 수 있는 환경을 만든다.

## 시스템 구성

- `central-server`
  - 예매 비즈니스 로직을 담당하는 Spring Boot 애플리케이션
- `mysql-master`
  - 쓰기 처리용 DB
- `mysql-slave-1`, `mysql-slave-2`
  - 조회 처리용 DB
- `redis`
  - 캐시와 임시 점유 TTL 관리
- `prometheus`, `grafana`
  - 지표 수집과 시각화

## 아키텍처 방향

- 중앙 서버에서 예매 흐름과 상태 전이를 관리한다.
- MySQL Master-Slave 구조로 읽기/쓰기 분리를 실험한다.
- Redis TTL로 좌석 임시 점유 만료를 제어한다.
- 트래픽 발생 환경과 모니터링 환경을 함께 두고 병목을 관찰한다.

## 사용 기술

- Java 17
- Spring Boot 3
- MyBatis
- MySQL 8
- Redis 7
- Prometheus
- Grafana
- Docker Compose
- Gradle

## 로컬 실행

### 전체 서비스 실행

`docker compose`로 인프라와 `central-server`를 함께 기동할 수 있다.

```bash
docker compose up -d --build
```

실행 후 상태를 확인한다.

```bash
docker compose ps
curl http://localhost:18080/actuator/health
```

기본 포트는 아래와 같다.

- `central-server`: `18080`
- `mysql-master`: `13306`
- `mysql-slave-1`: `13307`
- `mysql-slave-2`: `13308`
- `redis`: `6379`
- `prometheus`: `9090`
- `grafana`: `3000`

### Central Server만 로컬에서 직접 실행

애플리케이션만 IDE 또는 터미널에서 직접 실행하고 싶다면 인프라를 먼저 띄운 뒤 `bootRun`을 사용할 수 있다.

```bash
docker compose up -d mysql-master mysql-slave-1 mysql-slave-2 redis prometheus grafana
cd central-server
DB_HOST=localhost DB_PORT=13306 \
DB_SLAVE1_HOST=localhost DB_SLAVE1_PORT=13307 \
DB_SLAVE2_HOST=localhost DB_SLAVE2_PORT=13308 \
./gradlew bootRun
```

`application-local.yml`의 기본값은 Compose 네트워크 안의 서비스 이름(`mysql-master`, `mysql-slave-1`, `mysql-slave-2`, 포트 `3306`)이다.
호스트에서 직접 실행할 때는 위처럼 각 DB를 `localhost`의 노출 포트로 지정한다. Redis는 기본값 `localhost:6379`를 그대로 사용한다.
Compose로 띄운 `central-server` 컨테이너가 `18080`을 쓰고 있다면 먼저 `docker compose stop central-server`로 멈춘다.

| 환경변수 | 기본값 | 설명 |
|---|---|---|
| `DB_HOST`, `DB_PORT` | `mysql-master`, `3306` | Master 접속 정보 |
| `DB_SLAVE1_HOST`, `DB_SLAVE1_PORT` | `mysql-slave-1`, `3306` | Slave 1 접속 정보 |
| `DB_SLAVE2_HOST`, `DB_SLAVE2_PORT` | `mysql-slave-2`, `3306` | Slave 2 접속 정보 |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Redis 접속 정보 |

## 좌석 점유 락 전략

좌석 점유(`POST /api/v1/seats/{seatId}/hold`)의 동시성 제어 방식을 설정으로 바꿔 가며 비교할 수 있다.
전략은 central-server 시작 때 한 번 정해지고, 시작 로그에 `좌석 점유 락 전략 - {전략}`으로 찍힌다.

| 전략 | 동작 | 경쟁에서 진 요청 |
|---|---|---|
| `CONDITIONAL_UPDATE` | `UPDATE ... WHERE status = 'AVAILABLE'` 한 번으로 검사와 변경을 같이 한다 | 앞 요청의 행 잠금이 풀릴 때까지 기다린 뒤 0건 UPDATE로 거절 |
| `PESSIMISTIC` | `SELECT ... FOR UPDATE`로 행을 잠그고 상태를 검사한 뒤 바꾼다 | 앞 트랜잭션이 끝날 때까지 기다렸다가 HELD를 보고 거절 |
| `OPTIMISTIC` (기본) | 잠금 없이 `version`을 읽고 `UPDATE ... WHERE version = 읽은값`으로 바꾼다 | version이 달라 0건이면 다시 읽어 재시도(기본 3회). HELD를 보거나 재시도를 다 쓰면 거절 |
| `REDIS_LOCK` | Redis `SET seat:lock:{id} NX`로 락을 얻은 요청만 DB를 검사하고 바꾼다. 커밋 뒤 내 token일 때만 락을 푼다 | 락을 못 얻으면 기다리지 않고 거절 |

`OPTIMISTIC`은 의도적으로 트랜잭션 없이 실행한다. MySQL 기본 격리 수준(REPEATABLE READ)에서는 한 트랜잭션 안에서 다시 읽어도 처음 읽은 스냅샷이 보여서, 재시도해도 계속 예전 version을 읽기 때문이다.

### 전략 바꾸기

```bash
SEAT_HOLD_LOCK_STRATEGY=PESSIMISTIC docker compose up -d --build central-server
docker compose logs central-server | grep "락 전략"
```

변수 없이 다시 띄우면 기본값 `OPTIMISTIC`으로 돌아간다.

| 환경 변수 | 설정 키 | 기본값 |
|---|---|---|
| `SEAT_HOLD_LOCK_STRATEGY` | `app.seat-hold.lock-strategy` | `OPTIMISTIC` |
| `SEAT_HOLD_OPTIMISTIC_MAX_RETRIES` | `app.seat-hold.optimistic-max-retries` | `3` |
| `SEAT_HOLD_REDIS_LOCK_TTL` | `app.seat-hold.redis-lock-ttl` | `3s` |

docker compose로 넘기는 것은 `SEAT_HOLD_LOCK_STRATEGY`뿐이다. 나머지는 central-server를 직접 실행할 때 쓴다.

### 기존 DB에 `version` 컬럼 추가

`OPTIMISTIC`은 `seat.version` 컬럼을 쓴다. `init.sql`에는 들어 있지만, 그 전에 만든 MySQL 볼륨에는 없으므로 master에서 한 번 실행한다. (slave에는 복제된다)

```bash
docker compose exec mysql-master mysql -uroot -prootpassword ticket \
  -e "ALTER TABLE seat ADD COLUMN version BIGINT NOT NULL DEFAULT 0 AFTER held_at, ALGORITHM=INSTANT"
```

### 전략별 부하 측정

`scripts/lock-benchmark/run.sh`가 전략마다 central-server를 다시 띄우고 같은 BURST, MALICIOUS를 보내 결과 표를 만든다. 사용법은 [scripts/lock-benchmark/README.md](scripts/lock-benchmark/README.md)를 본다.

로컬 측정(3회 평균) 결과, 경쟁이 없는 BURST에서는 네 전략의 차이가 측정 오차 안이었고, 좌석 하나에 몰리는 MALICIOUS에서 차이가 났다.

| 전략 | BURST TPS | BURST P95 | MALICIOUS TPS | MALICIOUS P95 |
|---|---:|---:|---:|---:|
| CONDITIONAL_UPDATE | 1020 | 152ms | 1099 | 148ms |
| PESSIMISTIC | 978 | 155ms | 1349 | 130ms |
| OPTIMISTIC | 1086 | 200ms | 2312 | 46ms |
| REDIS_LOCK | 908 | 155ms | 2171 | 54ms |

이 결과로 기본 전략을 `OPTIMISTIC`으로 정했다. 해석과 선택 근거는 [docs/domain/concurrency-strategy.md](docs/domain/concurrency-strategy.md#락-전략-측정-결과)에 있다.

### 검증

- `SeatHoldConcurrencyTest`가 네 전략 각각에 30개 스레드로 같은 좌석을 동시에 점유해, 성공 1건, 거절 29건, `version` 1, Redis 락 키 없음을 확인한다. 실제 MySQL과 Redis가 필요하다.
- 대시보드의 "락 전략 비교" 줄에서 전략별 결과와 락 충돌 수(`seat_hold_lock_conflicts_total`)를 본다.

## 트래픽 생성 (request-server)

`request-server`는 중앙 서버의 좌석 점유 API(`POST /api/v1/seats/{seatId}/hold`)를 호출해 트래픽 패턴을 재현하는 실행형 도구다.
웹 서버를 띄우지 않고, 설정된 요청을 모두 보낸 뒤 결과를 집계해 로그로 남기고 종료한다.

### 실행 전 준비

`central-server`가 `18080`에서 동작 중이어야 한다.

```bash
docker compose up -d --build
curl http://localhost:18080/actuator/health
```

### 모드

| 모드 | 프로필 | 요청 패턴 | 확인하려는 것 |
|---|---|---|---|
| `NORMAL` | `normal` | 서로 다른 좌석을 `interval-ms` 간격으로 순차 요청 | 평상시 응답 시간 기준선 |
| `BURST` | `burst` | 서로 다른 좌석에 `concurrency`개 요청을 동시에 출발 | 오픈런 순간 처리량과 응답 시간 |
| `MALICIOUS` | `malicious` | 같은 좌석 하나에 `concurrency`개 요청을 동시에 출발 | 중복 점유가 발생하지 않는지 |

### 실행

```bash
cd request-server
./gradlew bootRun --args='--spring.profiles.active=normal'
./gradlew bootRun --args='--spring.profiles.active=burst'
./gradlew bootRun --args='--spring.profiles.active=malicious'
```

프로필 값은 실행 인자로 덮어쓸 수 있다.

```bash
./gradlew bootRun --args='--spring.profiles.active=malicious --traffic.seat-id-start=21100 --traffic.request-count=500 --traffic.concurrency=200'
```

### 파라미터

| 키 | 기본값 | 적용 모드 | 설명 |
|---|---|---|---|
| `traffic.mode` | `NORMAL` | 전체 | 실행할 모드. 보통 프로필로 지정한다 |
| `traffic.request-count` | `10` | 전체 | 보낼 요청 수 |
| `traffic.seat-id-start` | `21023` | 전체 | 시작 좌석 ID. `MALICIOUS`는 이 좌석 하나만 요청한다 |
| `traffic.interval-ms` | `300` | `NORMAL` | 요청 사이 대기 시간 |
| `traffic.concurrency` | `0` | `BURST`, `MALICIOUS` | 동시에 요청하는 스레드 수. `0` 이하이면 `request-count`만큼 한꺼번에 출발하고, `request-count`보다 크면 `request-count`로 제한한다 |
| `central-server.base-url` | `http://localhost:18080` | 전체 | 중앙 서버 주소 |
| `central-server.timeout-ms` | `3000` | 전체 | 요청 응답 타임아웃 |

`concurrency < request-count`이면 첫 `concurrency`개만 동시에 출발하고, 나머지는 스레드가 비는 대로 이어서 출발한다. 동시 접속자 수를 고정한 부하가 된다.

### 결과 집계

모드가 끝나면 아래 형태의 요약 로그를 남긴다.

```text
MALICIOUS 모드 종료 - requestCount=50, targetSeatId=91222, successCount=1, rejectedCount=49, failureCount=0, durationMs=66, tps=757.6, averageElapsedMs=36, maxElapsedMs=54, p50Ms=38, p95Ms=48, p99Ms=54
```

| 항목 | 의미 |
|---|---|
| `successCount` | 2xx 응답으로 점유에 성공한 요청 수 |
| `rejectedCount` | `MALICIOUS` 전용. `error.code=SEAT_CANNOT_BE_HELD`로 정상 거절된 요청 수 |
| `failureCount` | 타임아웃, 연결 실패, 그 밖의 4xx/5xx 등 오류 요청 수 |
| `durationMs`, `tps` | 모든 요청이 동시에 출발한 순간부터 마지막 응답까지 걸린 시간과 초당 처리량. JVM 기동 시간은 들어가지 않는다 |
| `averageElapsedMs`, `maxElapsedMs` | 요청 하나의 왕복 시간 평균과 최댓값 |
| `p50Ms`, `p95Ms`, `p99Ms` | 요청 왕복 시간의 백분위수. 모든 값을 정렬해 구한 정확한 값이다 (Prometheus는 bucket으로 근사) |

`BURST`와 `MALICIOUS`는 측정 전에 동시 요청 수만큼 `/actuator/health`를 보내 커넥션을 미리 연다.
새 JVM의 첫 요청은 DNS 조회, Netty 초기화, TCP 연결을 기다리는데, 동시에 출발한 요청이 모두 이 비용을 치러 응답 시간이 서버와 무관하게 약 250ms 늘어나기 때문이다.

`MALICIOUS`에서 `successCount`가 2 이상이면 중복 점유가 발생한 것이므로 `ERROR` 로그를 남긴다.
`successCount`가 0이면 대상 좌석이 이미 `HELD`/`CONFIRMED` 상태였을 가능성이 크다. 점유된 좌석은 스케줄러가 5분 경과 후(1분 주기) `AVAILABLE`로 복구하므로, 바로 다시 실험하려면 `traffic.seat-id-start`를 바꾼다.

## 모니터링 (Prometheus, Grafana)

`docker compose up` 시 Prometheus datasource와 대시보드가 자동으로 생성된다. 별도 설정은 필요 없다.

| 도구 | 주소 | 비고 |
|---|---|---|
| Grafana | http://localhost:3000 | `admin` / `admin`. 비밀번호 변경 화면은 Skip 가능 |
| Prometheus | http://localhost:9090 | `Status > Targets`에서 `central-server`가 `UP`인지 확인 |
| 원본 지표 | http://localhost:18080/actuator/prometheus | central-server가 노출하는 지표 |

대시보드는 Grafana `Dashboards > Ticket Rush > Ticket Rush - 좌석 점유 트래픽`에 있다.

### 구성 파일

| 파일 | 역할 |
|---|---|
| `infra/prometheus/prometheus.yml` | scrape 대상. `central-server`는 짧은 BURST를 잡기 위해 5초 주기로 수집 |
| `infra/grafana/datasource.yml` | Prometheus datasource. uid를 `prometheus`로 고정하고 `timeInterval: 5s`로 수집 주기를 알려준다 |
| `infra/grafana/dashboard-provider.yml` | `/etc/grafana/dashboards`의 JSON을 `Ticket Rush` 폴더로 불러온다 |
| `infra/grafana/dashboards/ticket-rush-overview.json` | 대시보드 정의 |

Grafana UI에서 대시보드를 고쳐도 저장은 되지만, 다음 provisioning 때 JSON 파일 내용으로 되돌아갈 수 있다.
유지할 변경은 `Share > Export`로 JSON을 받아 파일에 반영한다.

### 패널 읽는 법

| 영역 | 패널 | 보는 것 |
|---|---|---|
| 좌석 점유 결과 | 점유 성공 / 점유 거절 / 좌석 없음 / 5xx 응답 | central-server 시작 이후 **누적** 건수. 실행 전후 값의 차이가 이번 실행 결과다 |
| 락 전략 비교 | 전략별 점유 결과 / 전략별 락 충돌 (누적) | `strategy` 라벨로 나눈 누적 건수. 전략을 바꿔 재시작해도 이전 전략 값은 시간 범위 안에서 마지막 값으로 남는다 |
| | 락 충돌 추이 (초당) | OPTIMISTIC은 version 불일치(재시도마다 1), REDIS_LOCK은 락 획득 실패. 나머지 두 전략은 항상 0 |
| 처리량과 응답 시간 | TPS (API별) | 초당 요청 수. actuator 요청은 제외 |
| | 좌석 점유 API 응답 시간 | `POST /api/v1/seats/{seatId}/hold`의 P50/P95/P99 (`histogram_quantile`) |
| | 응답 상태 코드별 비율 | 2xx/4xx/5xx 응답 수. 점유 거절은 400으로 잡힌다 |
| | 좌석 점유 결과 추이 (초당) | `seat_hold_attempts_total`의 결과별(success/rejected/not_found) 초당 증가량 |
| DB 커넥션과 Redis | HikariCP 커넥션 (active / pending) | 풀(`master`, `slave1`, `slave2`)별 사용 중·대기 커넥션 수 |
| | HikariCP 커넥션 획득 시간 (평균) | 커넥션을 얻기까지 기다린 시간. 풀 고갈의 신호 |
| | Redis 명령 처리량 / 평균 지연 | Lettuce 클라이언트 기준 명령 수와 지연 |
| JVM | CPU 사용률 / JVM 스레드 | 프로세스 CPU와 live 스레드 수 |

HTTP 상태코드만으로는 "이미 점유된 좌석이라 거절"과 "잘못된 요청"이 모두 400이라 구분되지 않는다.
비즈니스 결과는 `seat_hold_attempts_total{strategy, result="success|rejected|not_found"}` counter로 본다.

### 실험 절차

1. 스택을 띄우고 상태를 확인한다.

   ```bash
   docker compose up -d --build
   curl http://localhost:18080/actuator/health
   ```

2. **워밍업을 한 번 실행한다.** central-server를 (재)시작한 직후에는 HTTP 지표가 첫 요청 때 처음 생겨서, 첫 실행분이 TPS와 응답 시간 그래프에 잡히지 않는다.

   ```bash
   cd request-server
   ./gradlew bootRun --args='--spring.profiles.active=normal'
   ```

3. 대시보드 우측 상단 시간 범위를 `Last 15 minutes`(기본값)로 두고, 누적 패널의 현재 값을 적어 둔다.
4. 확인할 모드를 실행한다. 이미 점유된 좌석과 겹치지 않도록 `traffic.seat-id-start`를 바꿔 가며 실행한다.

   ```bash
   ./gradlew bootRun --args='--spring.profiles.active=burst --traffic.seat-id-start=40001 --traffic.request-count=2000 --traffic.concurrency=100'
   ./gradlew bootRun --args='--spring.profiles.active=malicious --traffic.seat-id-start=45001 --traffic.request-count=300'
   ```

5. 5~10초 뒤(다음 scrape 이후) 대시보드에서 확인한다.

| 모드 | 확인 기준 |
|---|---|
| `NORMAL` | TPS가 낮고 일정하다. P95가 기준선이 된다 |
| `BURST` | 점유 성공 누적이 `request-count`만큼 늘어난다. TPS 봉우리, P95/P99, master 커넥션 획득 시간을 본다 |
| `MALICIOUS` | 점유 성공 누적이 **정확히 1** 늘고, 점유 거절 누적이 `request-count - 1` 늘어난다. 성공이 2 이상 늘면 중복 점유다 |

참고로 로컬(Apple Silicon, Docker Desktop)에서 BURST 2,000건(concurrency 100)은 약 2초 만에 끝난다. request-server 요약 기준 TPS 약 1,000, P95 약 150~200ms다(전략별 값은 [전략별 부하 측정](#전략별-부하-측정)). Grafana TPS 패널은 `rate` 구간(약 20초) 평균이라 최대 140~150 req/s 정도로 낮게 보인다.

### 알아둘 점

- **HikariCP active/pending은 거의 0으로 보일 수 있다.** 5초마다 그 순간의 값만 수집하므로 1초 안에 끝나는 부하는 놓친다. 커넥션 경합은 "커넥션 획득 시간" 패널로 판단한다.
- **누적 패널은 `increase()`가 아니라 counter 원값을 보여준다.** `increase()`는 구간 끝을 보간해 실제 건수보다 크게 나올 수 있어서다. central-server를 재시작하면 0부터 다시 센다.
- **`slave2` 풀은 사용되지 않는다.** 현재 `RoutingDataSource`의 SLAVE가 `slave1`만 가리킨다.
- **초당 그래프는 짧은 부하를 낮게 보여준다.** `rate`가 `$__rate_interval`(약 20초) 구간의 평균이라, 1초 안에 끝난 요청도 그 구간에 나눠 잡힌다. 예를 들어 MALICIOUS 300건이 0.4초 만에 끝나도 rejected는 약 20 ops/s로 보인다. 실제 건수는 누적 패널의 차이로 본다.
- **Grafana에 `Ticket Rush` 폴더만 있고 대시보드가 없으면 컨테이너를 다시 만든다.** 오래 떠 있던 grafana 컨테이너는 브랜치 전환 등으로 `infra/grafana/dashboards` 폴더가 지워졌다 다시 생기면 예전 폴더를 계속 바라본다. 이때 폴더가 비어 보여서 provisioning이 대시보드를 지운다(`disableDeletion: false`). 볼륨(`grafana-data`)은 유지된다.

  ```bash
  docker compose up -d --force-recreate grafana
  ```

- 풀 이름을 지정하기 전의 `HikariPool-1/2/3` 시계열이 Prometheus 보관 기간 동안 남아 있을 수 있다. 대시보드는 `pool` 라벨로 구분하므로 무시해도 된다.
