# 배포 전 준비와 운영 절차

## 1. 범위

토스페이먼츠 테스트 결제만 사용하는 단일 서버 시연 환경입니다. 실제 돈을 받는 운영 환경으로 전환하려면 실결제 계약·키·결제수단별 상태·웹훅·환불 정책을 별도 설계하고 검증해야 합니다. 라이브 키는 demo 프로필에서 거절합니다.

준비할 것: Docker Engine과 Compose가 설치된 Linux 서버, 서버를 가리키는 도메인 A 레코드, 테스트 키 2개. 서버 사양·클라우드 요금·예산은 계정 생성 후 결정합니다. 아직 클라우드 자원은 생성하지 않았습니다.

보안 그룹은 웹 접속 80/443, 관리용 SSH는 본인 IP로만 제한합니다. 5432·6379·8080을 인터넷에 열지 않습니다. 서버의 다른 서비스와 포트 충돌도 확인합니다.

## 배포 승인 기준

자동 검사 또는 수동 증빙이 하나라도 실패하거나 누락되면 배포 준비 완료로 표시하지 않습니다. 증빙에는 Git 커밋, 앱 이미지 ID, 검증 시각과 환경, 결과, 해결하지 못한 항목을 기록합니다.

| 구분 | 통과 기준 |
| --- | --- |
| 빌드·자동 테스트 | CI의 Gradle 전체 테스트와 JAR 빌드 통과. 빈 PostgreSQL에서 Flyway 적용 및 Hibernate 검증 성공. |
| HTTPS·권한 | 새 이미지로 HTTPS 스모크 통과. 세션 쿠키에 Secure·HttpOnly 적용, CSRF 누락 거절, 관리자·민감한 Actuator 경로 차단, 재기동 후 세션 유지. |
| 예약·요청 제한 | 인증된 두 사용자의 동일 좌석 HTTP 체크아웃에서 1건만 성공. 자동·수동 체크아웃은 같은 계정의 요청 한도를 공유하며 한도 초과는 429. |
| 취약점 검사 | 앱·PostgreSQL·Redis·Caddy 이미지에 수정 가능한 HIGH 또는 CRITICAL 취약점이 있거나 스캐너가 실패하면 CI 실패. 수정 버전이 없는 HIGH·CRITICAL은 공개 전 영향과 완화 여부를 별도로 판단. |
| 브라우저·결제 | 실제 브라우저에서 테스트 결제 성공, 결제창 닫기 후 재선택, 예약 조회, 주문 전체 취소와 좌석 반환을 확인. Redis/DB의 주문 상태를 대조. |
| 동시 요청 | 격리한 시험용 시간대에서 공개와 동일한 HTTP 경로로 100석에 최대 200건을 제출. 중복·초과 점유 0건, 서버 오류·타임아웃 0건. 점유 성공·정상 거절·429·응답시간 분포와 DB 상태를 기록. |
| 장애·복구 | 실제 브라우저의 결제 검증과 별도로 테스트 더블로 결제 승인·취소 응답 유실 및 재처리를 확인. 격리 DB 백업 복원과 정합성 쿼리를 통과하고, 이전 이미지로 복귀하는 절차를 검증. |

GitHub에서 `Gate release checks`를 필수 상태 검사로 설정하면 해당 검사 실패 시 병합을 차단할 수 있습니다. 수동 검사에는 운영자 검토가 필요합니다. 첫 클라우드 검증은 제한된 시험 환경에서 진행하고, 공개 URL 공유는 위 기준이 통과한 뒤 진행합니다.

## 2. 최초 실행

프로젝트 폴더에서 다음을 실행합니다. Linux 셸 명령입니다.

```bash
cp .env.demo.example .env.demo
chmod 600 .env.demo
# 로컬 편집기로 .env.demo를 열어 실제 도메인, 긴 무작위 DB 비밀번호,
# 자신의 테스트 키를 설정한다. 비밀번호/키가 표시된 화면을 공유하지 않는다.
# GATE_IMAGE=gate:<배포할커밋해시> 처럼 변경 불가능한 태그를 정한다.
docker compose --env-file .env.demo -f compose.demo.yml config --quiet
docker compose --env-file .env.demo -f compose.demo.yml build --pull
docker compose --env-file .env.demo -f compose.demo.yml up -d --no-build
docker compose --env-file .env.demo -f compose.demo.yml ps
```

환경변수 파일을 Git에 추가하지 않습니다. `docker compose config`를 옵션 없이 출력하면 비밀 값이 펼쳐질 수 있으므로 공유하지 않습니다. 이미 DB 볼륨이 있으면 `DB_PASSWORD` 값을 바꾸는 것만으로 DB 비밀번호가 변경되지 않습니다.

Caddy는 도메인과 80/443 접근이 정상일 때 공개 인증서를 발급합니다. localhost용 `compose.verify.yml`/`Caddyfile.verify`는 PC 검증 전용이며 실제 배포에 사용하지 않습니다.

새 DB는 Flyway V1·V2로 생성되고 Hibernate가 스키마를 검증합니다. 기존 DB를 옮기는 경우 백업·복원과 스키마 확인을 먼저 수행하고 README의 baseline 절차를 적용합니다. `baseline-on-migrate`를 상시 켜 두지 않습니다.

## 3. 외부 공개 직후 확인

- 외부 기기에서 도메인 HTTPS 인증서와 `/actuator/health` 확인.
- 회원가입 → 로그인 → 날짜·좌석 선택 → 테스트 PG 결제 → 내 예약 확인.
- 4매 체크아웃에서 뒤로 이동 → 다른 좌석 선택 → 새 결제 진행.
- 주문 전체 취소 → PG 테스트 취소 상태·예약 상태·좌석 반환 확인.
- 로그인 후 새로고침과 앱 재시작에도 유지, 30분 서버 요청이 없으면 만료.
- 공개 관리자 API 경로가 403인지, 외부 DB·Redis 포트가 닫혔는지 확인.
- 휴대전화 화면, 빈 좌석·매진·지난 날짜, 잘못된 경로·만료 세션 안내 확인.

테스트 결제 성공은 실제 청구가 된다는 뜻이 아닙니다. 가상계좌 입금 대기/입금 통보 방식은 현재 지원하지 않습니다.

## 4. 백업과 복원

Windows 개발 DB 백업과 독립 DB 복원 검증:

```powershell
pwsh -File scripts/backup-db.ps1
pwsh -File scripts/verify-backup.ps1 -BackupPath 'backups/생성된파일.dump'
```

Linux 서버에서는 `scripts/backup-demo.sh`를 프로젝트 폴더에서 실행합니다. 기본 저장 위치는 `backups/server`입니다. 백업은 서버 밖의 접근 제한된 저장소에도 복제해야 서버 유실에 대비할 수 있습니다. 파일 생성만 확인하지 말고 주기적으로 별도 DB에 `pg_restore --exit-on-error --no-owner --no-privileges` 후 테이블·Flyway 이력·예약 정합성을 확인합니다. 원본 DB에 복원 검증을 실행하지 않습니다.

예: 매일 백업을 실행하려면 서버에서 `crontab -e`로 절대 프로젝트 경로를 지정합니다. 실패 알림과 보관 기간·디스크 용량은 운영자가 설정합니다. 보관 파일 자동 삭제는 포함하지 않습니다.

```cron
0 3 * * * cd /absolute/path/gate && /bin/bash scripts/backup-demo.sh >> backups/backup.log 2>&1
```

## 5. 업데이트와 롤백

1. 현재 커밋·이미지 태그·Flyway 버전을 기록하고 DB를 백업한다.
2. CI 테스트 통과한 커밋으로 새 이미지를 만든다. 기존 이미지 태그는 덮어쓰지 않는다.
3. `.env.demo`의 `GATE_IMAGE`를 새 태그로 바꾸고 `build app` 후 `up -d --no-build app` 실행.
4. healthy 상태·로그·외부 HTTPS·로그인 유지·예약 확인. 짧은 앱 교체 중 502가 생길 수 있다. 무중단 배포 구성은 아니다.
5. 앱 장애 시 `GATE_IMAGE`를 이전 태그로 돌리고 `up -d --no-build app` 실행.

Flyway가 적용한 DB 변경은 앱 이미지 롤백으로 되돌아가지 않습니다. 이전 앱과 호환되는 추가형 migration을 우선 사용합니다. 호환되지 않으면 서비스를 잠시 중단하고 별도 DB로 백업 복원 후 검증하여 전환해야 합니다. 기존 데이터 볼륨 삭제, `docker compose down -v`, Flyway clean은 복구 방법으로 사용하지 않습니다.

## 6. 상태 확인과 장애 대응

```bash
docker compose --env-file .env.demo -f compose.demo.yml ps
docker compose --env-file .env.demo -f compose.demo.yml logs --tail=100 app proxy
curl --fail https://본인도메인/actuator/health
```

- 앱 unhealthy: PostgreSQL·Redis 상태, Flyway 오류, 환경변수 누락을 먼저 확인.
- 502: 앱 기동 완료와 프록시 연결 확인. 도메인 인증서 문제는 DNS·80/443 접근 확인.
- 결제 결과 불명확: 같은 결제를 새로 승인하지 말고 `payment`, `payment_recovery`, PG 테스트 거래내역을 대조. 복구 워커는 30초 주기로 대상을 확인하며 재시도 한도 뒤 MANUAL_REVIEW로 남긴다. 이 상태는 운영자의 수동 확인이 필요하다.
- 정합성: `scripts/audit-reservations.sql`을 읽기 전용 실행. 개수가 0이 아닌 항목은 주문/PG 상태부터 조사하고 수치만 임의로 고치지 않는다.
- 로그인 유실: 쿠키 Secure/HTTPS, Redis AOF 볼륨, 세션 TTL 확인. 앱 컨테이너 교체는 Redis 볼륨을 지우지 않는다.

현재 자동 외부 알림·중앙 로그 수집·다중 서버 장애 전환은 없다. 공개 운영 시 외부 health 감시와 백업 실패·MANUAL_REVIEW 알림을 추가해야 한다. 로그/스크린샷에 API 키·쿠키·개인정보가 포함되지 않도록 확인한다.

## 7. PC에서 배포 구성 검증

CI는 격리 HTTPS에서 테스트 계정 25개를 준비하고 수동 체크아웃 200건을 제출합니다. 처음 25건으로 계정당 4석을 점유하고, 이어서 이미 점유된 좌석에 175건을 요청합니다. 체크아웃 결과, 서버 오류, 응답 지연과 DB의 좌석 점유를 대조합니다. 합성 계정과 예약을 생성하므로 CI처럼 새 검증 스택에서 한 번 실행합니다. 재실행 시 기존 IP 로그인 한도에 걸릴 수 있습니다. 로컬에서는 검증 URL과 CA 경로를 지정하고 `python scripts/verify-checkout-load.py --project gate-final-local`을 실행할 수 있습니다.


실제 클라우드에 공개하지 않고 별도 프로젝트와 DB 볼륨을 사용합니다.

```powershell
# .env.verify.local을 비밀 값으로 준비하고 GATE_IMAGE=gate:predeploy 설정
# 운영용 파일을 복사하되 SITE_ADDRESS=localhost 설정
docker compose --env-file .env.verify.local -p gate-predeploy -f compose.demo.yml -f compose.verify.yml build --pull
docker compose --env-file .env.verify.local -p gate-predeploy -f compose.demo.yml -f compose.verify.yml up -d --no-build
New-Item -ItemType Directory -Force backups/predeploy
docker cp gate-predeploy-proxy-1:/data/caddy/pki/authorities/local/root.crt backups/predeploy/caddy-root.crt
python scripts/verify-demo.py
docker compose --env-file .env.verify.local -p gate-predeploy -f compose.demo.yml -f compose.verify.yml restart redis app
# app이 healthy가 된 뒤
python scripts/verify-demo.py --after-restart
```

검증 스크립트는 지정한 CA로 인증서 검증을 수행합니다. 시스템에 인증서를 설치하거나 TLS 검증을 끄지 않습니다. 로컬 포트는 127.0.0.1:18080/18443만 열립니다. 종료는 동일 Compose 인수로 `stop`; `-v`는 사용하지 않습니다.
