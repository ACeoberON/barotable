# barotable-pagetest

프로젝트 소개·실행 방법·미구현 기능은 저장소 맨 위 README.md에 있습니다. 이 문서는 화면 판정 규칙, 패키지, 서버 API를 정리합니다.

## 정적 미리보기로 여는 방법 (서버 없이)
`src/main/resources/templates/index.html`을 브라우저로 열면 됩니다.
(입력값이 화면 사이에 안 이어지면 `src/main/resources`에서 `python -m http.server` 실행 후
`http://localhost:8000/templates/index.html`로 접속)

CSS·JS를 고쳐서 배포할 때는 레포 루트에서 `python tools/bump-asset-version.py <새 버전>`을 실행해 파일 주소의 `?v=` 값을 바꿔 주세요.
GitHub Pages가 파일을 약 10분 캐시해서, 안 바꾸면 휴대폰에서 새 HTML과 예전 CSS/JS가 섞여 기능이 동작하지 않을 수 있습니다.

### 자리 판정 규칙 (손님 · 점주 공통, `common.js`의 `BT.checkSeat`)
1. 지난 시간 · 휴무일 · 영업시간 밖 · 브레이크 → "선택 불가"
2. 좌석 수 부족, 2명 이하가 6인 이상·단체·룸 테이블, 구역 최소/최대 인원 → "인원 불가"
3. 같은 날 같은 테이블에서 시작 시각 차이가 이용 시간(기본 90분)보다 작은 유효 예약(취소·노쇼 제외) → "예약 완료"
4. 같은 시각 예약 수가 시간대별 한도에 참 → "예약 완료"

좌석을 누르면 막힌 정확한 이유가 나옵니다.

손님이 "예약 확정하기"를 누를 때 같은 판정으로 한 번 더 검사하고, 통과하면 예약 목록에 저장합니다(점주 대시보드·시간표에 바로 보임). 서버에서 열면 서버(`WebReservationService`)가 같은 규칙으로 다시 검사한 뒤 DB에 저장합니다.

## 화면
C-01 매장 입장 · C-03 좌석도 선택 · C-04/05 정보 확인 · C-06 예약 완료 · C-07 비회원 조회 ·
A-01 점주·관리자 로그인 · A-01-1 점주 회원가입·첫 설정 · A-02 서비스 관리자 · O-02 대시보드 · O-03 좌석도 편집 · O-04 운영 조건 · O-05 손님 배정

## 서버로 실행하기 (Spring Boot + MySQL)

10주차부터 이 폴더는 Spring Boot 프로젝트이기도 합니다. 위의 정적 미리보기(GitHub Pages)는 그대로 동작합니다.

- Java 21, Spring Boot 3.5, Gradle, MySQL 8.0
- DB 구조(ERD v2, 테이블 9개): `src/main/resources/db/schema.sql`, 시험 데이터: `db/data.sql`
  - 서버가 켜질 때 DB `barotable`과 테이블을 만들고(이미 있으면 그대로), 시험 데이터를 넣습니다(이미 있으면 건너뜀).
  - JPA는 `ddl-auto: validate`로 엔티티와 테이블이 맞는지만 검사합니다.

### 처음 한 번
1. MySQL 8.0을 켭니다.
2. `src/main/resources/application-local.yml.example`을 복사해 `application-local.yml`로 이름을 바꾸고 MySQL 비밀번호를 적습니다. (Git에 올라가지 않습니다)

### 실행
- 테스트: `./gradlew test` (Windows는 `gradlew.bat test`) → MySQL에 연결해 32개 테스트 (DB 연결 8, 화면 API 16, 좌석도 저장 6, 동시 예약 2)
- 서버: `./gradlew bootRun` → http://localhost:8080 (bootRun은 개발 모드 `dev` 프로필로 켜집니다)
- DB 연결 확인 화면: http://localhost:8080/dev/db (테이블 9개 행 수, 매장·좌석도·예약 조회, 예약 저장, 겹침 검사, 동시 예약 잠금 시연). 서비스 관리자 화면 왼쪽 "바로가기"에도 링크가 있습니다. 개발 모드(`dev` 프로필)에서만 열리고, jar로 실행하면 없는 주소(404)입니다.
- GitHub Pages에서는 서버가 없어서 같은 링크가 `templates/dev/db-snapshot.html`(실제 MySQL 실행 기록)로 열립니다.

### 패키지
| 패키지 | 테이블 |
|---|---|
| `account` | account (계정) |
| `store` | store (매장), store_rule (운영조건) |
| `layout` | floor (층), zone (구역), dining_table (테이블), facility (시설물) |
| `reservation` | reservation (예약), table_use (테이블이용), 예약 저장 서비스 |
| `web` | 화면 주소 → 템플릿 연결 |
| `api` | 화면이 쓰는 API (아래 표) |
| `devcheck` | DB 연결 확인 화면 (/dev/db) |

### 화면 ↔ DB 연결 (11주차)
서버에서 열면 화면이 하드코딩 데이터 대신 DB 값을 씁니다. GitHub Pages에서는 예전처럼 하드코딩 데이터로 동작합니다.

- 각 화면은 `data.js` 다음에 `/api/boot.js`(DB 값)와 `static/js/db-sync.js`(값 바꿔 끼우기)를 불러옵니다.
  기존 화면 코드는 그대로 두고 데이터만 DB 값으로 바뀝니다.
- 시연용 데이터: 서버를 켠 날(오늘)과 5일 뒤 예약이 `data.sql`에서 자동으로 들어갑니다.
- 시연용 회원: `member@example.com` / `barotable`
- 시연용 점주: `owner@example.com` / `barotable`, 서비스 관리자: `admin@example.com` / `barotable`
- 점주·관리자 화면(`/owner/**`, `/admin`)과 점주 API(`/api/owner/**`)는 로그인해야 열립니다. 로그인하지 않으면 화면은 로그인 화면으로 보내고, API는 401을 돌려줍니다.
- 로그인은 이메일+접속 IP 기준 5회 실패 시 5분 차단합니다. 변경 요청(POST·PUT·PATCH·DELETE)은 Origin/Referer가 다른 사이트면 거절합니다.

| 주소 | 하는 일 | 쓰는 화면 |
|---|---|---|
| `GET /api/boot.js` | 매장·운영조건·좌석도·예약(빈자리 계산용) | 손님 화면 전체 |
| `GET /api/boot.js?scope=owner` | 위 + 예약자 이름·연락처·요청사항, 노쇼 횟수 (점주 로그인 상태에서만, 아니면 손님용 값) | 점주 화면 |
| `POST /api/reservations` | 예약 저장 (운영조건 행 잠금 → 테이블 행 잠금 → 인원·구역·영업시간·겹침 확인 → 저장, 비회원은 조회 토큰 발급). 시간은 30분 단위, 끝나는 시각이 브레이크·영업 종료를 넘지 않아야 하고, 60일 뒤까지만 받음 | C-04 예약 확정 |
| `GET /api/reservations/lookup?t=` | 조회 링크(토큰)로 예약 보기 | C-07 |
| `POST /api/reservations/lookup` | 예약번호 + 연락처로 예약 보기 | C-07 |
| `POST /api/reservations/{no}/cancel` | 손님 취소 (토큰·연락처·회원 세션으로 본인 확인) | C-07 |
| `POST /api/member/signup` · `login` · `logout` | 회원가입(BCrypt 해시 저장)·로그인·로그아웃 (서버 세션) | M-01 |
| `GET /api/member/reservations` | 내 예약 (예약.계정_ID로 조회) | C-07 (로그인 시) |
| `POST /api/staff/login` · `logout` | 점주·서비스 관리자 로그인 (권한 OWNER/ADMIN, 승인된 계정만) | A-01 |
| `PATCH /api/owner/reservations/{no}` | 방문·노쇼·취소 처리, 테이블 이동. 방문 처리하면 테이블이용(착석 기록)이 생기고, 노쇼·취소를 되돌릴 때는 겹침을 다시 확인 | O-02, O-05 |
| `PUT /api/owner/layout` | 좌석도 저장(층·구역·테이블·시설물). 예약이 걸린 테이블은 지우지 않고 숨김 | O-03 |

아직 DB에 저장하지 않는 것: 운영 조건(O-04), 워크인 접수, 서비스 관리자 화면의 승인 처리
