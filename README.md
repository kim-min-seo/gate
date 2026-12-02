# Gate 좌석 예약 서비스

날짜와 입장 시간을 고르고, 좌석을 선택하거나 자동 배정받아 예약하는 서비스입니다. 결제 승인과 예약 확정, 전체 취소와 좌석 반환까지 하나의 흐름으로 제공합니다. 현재 결제는 **토스페이먼츠 테스트 환경**이며 실제 청구가 발생하지 않습니다.

## 주요 기능

| 영역 | 동작 |
|---|---|
| 계정 | 회원가입, BCrypt 비밀번호 해시, 로그인·로그아웃, Redis 세션 |
| 로그인 유지 | 마지막 서버 요청부터 30분, 앱 재시작 후에도 세션 유지 |
| 일정 | 한국 시간 기준 오늘부터 6개월 미만, 하루 09–18시 10타임 |
| 좌석 | 시간대별 100석, 직접 선택·무작위 자동 배정, 계정당 같은 시간대 최대 4매 |
| 결제 대기 | 좌석 10분 점유, 결제 전 다른 좌석으로 변경 가능, 만료 시 반환 |
| 결제 | 테스트 결제창, 서버 승인·금액·주문 소유자 검증, 중복 승인 방지 |
| 취소 | 주문 전체 취소·전액 취소만 지원, 부분 취소 미지원 |
| 장애 복구 | 결제 처리 이력 보관, 승인·취소 결과 재조회, 재시도 후 수동 확인 상태 |
| 보호 | CSRF, 로그인·회원가입·체크아웃 시도 제한, 관리자 API 차단, 공개 환경 Secure 쿠키 |
| 데이터 | Flyway 스키마 변경 관리, DB 제약·인덱스, 백업·독립 DB 복원 검증 |

지난 일정은 조회 대상에서 제외합니다. 과거 예약·결제 기록은 삭제하지 않습니다. 좌석 화면은 선택 시점의 상태이므로 다른 사용자가 먼저 점유하면 서버에서 거절합니다.

## 구성

Java 25 · Spring Boot 4.0.10 · Gradle Kotlin DSL · Spring MVC/Thymeleaf · Spring Data JPA · PostgreSQL 17 · Redis 8 · Spring Session · Flyway · Docker Compose · Caddy.

```text
브라우저 → Caddy(HTTPS) → Spring Boot → PostgreSQL(예약·결제)
                                      → Redis(세션·임시 주문)
                                      → Toss Payments 테스트 API
```

웹 체크아웃은 시간대 DB 비관적 락과 트랜잭션으로 좌석 점유를 처리합니다. DB에도 활성 예약의 좌석 중복을 막는 부분 유니크 인덱스를 둡니다. 결제 API와 DB는 하나의 원자적 트랜잭션이 될 수 없으므로, 별도 복구 레코드와 조회·취소 보상 절차를 사용합니다.

자동·수동 체크아웃은 Redis의 계정별 요청 한도를 공유합니다. Redis 분산 락과 대기열은 별도 예약 경로의 실험 구현이며, 웹 결제 흐름은 단일 앱 인스턴스 시연을 기준으로 합니다.

## 로컬 실행

JDK 25와 실행 중인 Docker Desktop이 필요합니다. Gradle은 Wrapper가 내려받습니다.

```powershell
docker compose up -d postgres redis
.\gradlew.bat bootRun
```

접속: http://localhost:8080/slots

테스트 결제에는 자신의 `TOSS_CLIENT_KEY`, `TOSS_SECRET_KEY` 환경변수가 필요합니다. 주문서형·결제창형 테스트 키 `test_gck_…`, `test_gsk_…`를 사용합니다. 키를 소스·README·GitHub에 기록하지 않습니다. 새 환경변수는 새 터미널에서 앱을 실행해야 반영됩니다.

빈 DB는 Flyway가 자동 생성합니다. 기존 Gate DB에 Flyway를 처음 도입할 때는 **백업과 기존 스키마 확인 후 1회만** 다음 옵션을 사용합니다. 새 DB에는 이 옵션을 쓰지 않습니다.

```powershell
.\gradlew.bat bootRun --args='--spring.flyway.baseline-on-migrate=true --spring.flyway.baseline-version=1'
```

그다음부터는 옵션 없이 실행합니다. `ddl-auto=validate`이므로 엔티티 변경은 새 Flyway migration과 함께 반영해야 합니다. 이미 적용된 migration 파일은 수정하지 않습니다.

## 검증

PowerShell 스크립트는 PowerShell 7에서 실행합니다. 로컬 PostgreSQL·Redis가 실행 중이어야 합니다.

```powershell
.\gradlew.bat test bootJar --console=plain
pwsh -File scripts/verify-local.ps1
pwsh -File scripts/verify-checkout-reselection.ps1
pwsh -File scripts/verify-session-forms.ps1
Get-Content scripts/audit-reservations.sql -Raw | docker exec -i gate-postgres-1 psql -U gate -d gate
pwsh -File scripts/backup-db.ps1
pwsh -File scripts/verify-backup.ps1 -BackupPath 'backups/생성된파일.dump'
```

동시성·경합, 금액 및 소유자 변조, 재전송, 결제 결과 불명확, 승인 후 좌석 만료, 취소 재시도, 체크아웃 변경 롤백, 세션 만료와 로그인 제한을 자동 검증합니다. 합성 계정·테스트 예약이 DB에 남을 수 있습니다. 실제 사용자 트래픽의 처리량을 보장하는 결과는 아닙니다.

재시작 세션 검증: `scripts/verify-session-restart.ps1 -Phase BeforeRestart` 실행 → 앱 재시작 → `-Phase AfterRestart` 실행.

HTTP 검증은 브라우저 JavaScript 실행이나 PG 인증 화면 조작을 대신하지 않습니다. 공개 전에는 실제 브라우저에서 테스트 결제 성공·실패·뒤로 가기·전체 취소를 확인해야 합니다.

## 배포 준비와 운영

배포 준비 완료 여부는 [배포 승인 기준](docs/predeployment-runbook.md#배포-승인-기준)으로 판단합니다.

- [배포·업데이트·복구 절차](docs/predeployment-runbook.md)
- [배포 전 검증 결과와 남은 확인](docs/validation/2026-12-02-predeployment.md)
- [개발 중 검증 기록](docs/validation/2026-11-05.md)

시연용 Compose는 DB·Redis·앱 포트를 호스트에 공개하지 않고 Caddy의 80/443만 공개합니다. 실제 클라우드 계정·도메인 연결·외부 HTTPS 접속은 별도 배포 작업입니다. 실결제 운영, 가상계좌 입금 웹훅, 부분 환불, 다중 앱 운영은 현재 지원 범위에 포함하지 않습니다.
