# LeaveHub 휴가 관리 시스템

직원의 휴가 신청과 관리자의 승인·반려·취소, 연차 부여와 연말 정산을 처리하는 웹 시스템이다.
팀 LeaveHub, 이소희 (2024112167)

학교 실습 서버에도 배포해 두었다. http://203.252.136.17:60123 에서 바로 접속할 수 있다. (서버 SSH·DB 접속 정보는 비공개) 로컬에서 직접 켜려면 아래 실행 방법을 따른다.

## 기술 스택

| 영역 | 내용 |
|---|---|
| 백엔드 | Java 17, Spring Boot 3.5.16 (Web, JDBC, Security Crypto), Gradle |
| 프론트엔드 | React 19, TypeScript, Vite |
| DB | PostgreSQL 16 |
| 인증 | BCrypt 비밀번호 해시, 세션 쿠키 |
| API 문서 | springdoc-openapi (Swagger UI) |
| 테스트 | JUnit 5 (PostgreSQL 대상 통합 테스트 31개) |

## 폴더 구조

| 폴더 | 내용 |
|---|---|
| `backend` | Spring Boot API. `Sql.java`에 쿼리 전체, `LeaveService`에 트랜잭션·동시성 처리 |
| `frontend` | React + TypeScript 화면 |
| `db` | `schema.sql` 테이블, `seed.sql` 초기 데이터, `check.sql` 일관성 점검, `perf.sql` 인덱스 비교 |
| `scripts` | DB 초기화와 시연 스크립트 |
| `docs` | 시나리오, 명세서, ERD, API 명세 |

## 준비물

PostgreSQL 16, Java 17, Node.js 22 이상

## 실행 방법

모든 명령은 `LeaveHub` 폴더에서 시작한다.

**1. DB 만들기** (처음 한 번)

```bash
createdb leavehub
./scripts/reset.sh
```

마지막 표의 `violations`가 모두 0이면 된다.

**2. 백엔드** (터미널 1)

```bash
cd backend
LEAVEHUB_DEMO=true ./gradlew bootRun
```

`Started LeaveHubApplication`이 나오면 켜진 것이다. 진행률이 80%쯤에서 멈춰 있는 것은 실행 중이라는 뜻이다.
`LEAVEHUB_DEMO=true`는 동시 승인과 강제 오류 버튼을 켠다. 빼고 실행하면 일반 화면만 나온다.

**3. 화면** (터미널 2)

```bash
cd frontend
npm install
npm run dev
```

브라우저에서 http://localhost:5173 에 접속한다.

**API 명세(Swagger):** 백엔드를 켠 뒤 http://localhost:8080/swagger-ui/index.html 에 접속한다. `로그인`을 먼저 실행하면 다른 API도 바로 시험할 수 있다. 같은 내용을 파일로 정리한 것이 `docs/LeaveHub_openapi.yaml`이다. 실행 중인 서버에서 다시 뽑으려면 `LeaveHub` 폴더에서 아래를 실행한다.

```bash
curl http://localhost:8080/v3/api-docs.yaml -o docs/LeaveHub_openapi.yaml
```

**시연 계정:** 관리자 9001, 9002 / 직원 1001~1009, 2001~2012, 3001~3006, 4001~4003. 초기 비밀번호는 `db/seed.sql` 위쪽 주석에 있다.

## 자동 테스트

명세서 Test 시트의 항목(TEST-17 제외)을 실제 PostgreSQL에서 실행한다. 별도 DB를 쓰므로 시연 데이터는 바뀌지 않는다.

```bash
createdb leavehub_test     # 처음 한 번
cd backend
./gradlew test
```

TEST-17(인덱스 적용 전후)은 `psql -d leavehub -f db/perf.sql`로 확인한다.

## 설정

기본값은 Homebrew PostgreSQL(현재 사용자, 비밀번호 없음)이다. 다르면 환경변수로 지정한다.

| 환경변수 | 기본값 |
|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/leavehub` |
| `DB_USER` | 현재 컴퓨터 사용자 |
| `DB_PASSWORD` | 없음 |
| `PORT` | `8080` (바꾸면 `frontend/vite.config.ts`의 주소도 수정) |
| `LEAVEHUB_DEMO` | `false` |

## 문제가 생기면

| 증상 | 해결 |
|---|---|
| `permission denied: ./gradlew` | `chmod +x backend/gradlew scripts/*.sh` |
| 맥이 파일을 열 수 없다고 막음 | `xattr -dr com.apple.quarantine .` |
| `Port 8080 was already in use` | `lsof -i :8080`으로 확인해 이전에 켠 백엔드를 종료 |
| 화면에 "서버에 연결할 수 없습니다" | 터미널 1의 백엔드가 켜져 있는지 확인 |
| `Connection refused` (5432) | `brew services start postgresql@16` |
| `Unsupported class file major version` | `java -version`이 17인지 확인하고 터미널을 새로 열기 |

## 코드에서 볼 곳

- 트랜잭션과 잠금 순서: `LeaveService.approve`, `cancel`, `settle`
- 근무 인원 1/3 검증: `LeaveService.checkHeadcount`
- SQL 전체: `Sql.java` (명세서 Query 시트와 같은 ID)
- DB에서 막는 규칙: `db/schema.sql`의 `ex_request_overlap`, `trg_min_staff`
- 부서 이동: `OrganizationService.moveEmployee`
- 교착 상태 재시도: `DbErrors.retryOnDeadlock`
