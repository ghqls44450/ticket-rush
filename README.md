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
상태 전이와 락 전략을 비교하고 적용한다.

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
MALICIOUS 모드 종료 - requestCount=100, targetSeatId=21023, successCount=1, rejectedCount=99, failureCount=0, averageElapsedMs=274, maxElapsedMs=336
```

| 항목 | 의미 |
|---|---|
| `successCount` | 2xx 응답으로 점유에 성공한 요청 수 |
| `rejectedCount` | `MALICIOUS` 전용. `error.code=SEAT_CANNOT_BE_HELD`로 정상 거절된 요청 수 |
| `failureCount` | 타임아웃, 연결 실패, 그 밖의 4xx/5xx 등 오류 요청 수 |
| `averageElapsedMs`, `maxElapsedMs` | 요청 하나의 왕복 시간 평균과 최댓값 |

`MALICIOUS`에서 `successCount`가 2 이상이면 중복 점유가 발생한 것이므로 `ERROR` 로그를 남긴다.
`successCount`가 0이면 대상 좌석이 이미 `HELD`/`CONFIRMED` 상태였을 가능성이 크다. 점유된 좌석은 스케줄러가 5분 경과 후(1분 주기) `AVAILABLE`로 복구하므로, 바로 다시 실험하려면 `traffic.seat-id-start`를 바꾼다.

### 모니터링 확인

Prometheus는 Compose 네트워크 안의 `central-server:8080`을 scrape target으로 사용한다.

```bash
open http://localhost:9090
open http://localhost:3000
```
