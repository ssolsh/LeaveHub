# 시연 스크립트 공통 설정
DB="${DEMO_DB:-leavehub}"
API="${DEMO_API:-http://localhost:8080/api}"
DEMO_PASSWORD="${DEMO_PASSWORD:-leave1234}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

title() { printf '\n== %s ==\n' "$1"; }
sql() { psql -X -d "$DB" -c "$1"; }
value() { psql -X -At -d "$DB" -c "$1"; }

login() { # login 사번 → 쿠키 파일 경로
  local code
  code=$(curl -s -o "$WORK/login" -w '%{http_code}' -c "$WORK/$1" -H 'Content-Type: application/json' \
    -d "{\"employeeId\":$1,\"password\":\"$DEMO_PASSWORD\"}" "$API/login")
  if [ "$code" != 200 ]; then
    echo "로그인 실패(HTTP $code). 백엔드가 켜져 있는지 확인하세요. $(cat "$WORK/login")" >&2
    exit 1
  fi
}
post() { # post 사번 경로 [JSON] [추가 헤더]
  local body="$3" header="$4"
  [ -n "$body" ] || body='{}'
  [ -n "$header" ] || header='X-Demo: 1'
  curl -s -w '  [HTTP %{http_code}]\n' -b "$WORK/$1" -X POST -H 'Content-Type: application/json' \
    -H "$header" -d "$body" "$API$2"
}
get() { curl -s -w '  [HTTP %{http_code}]\n' -b "$WORK/$1" "$API$2"; }

request_id() { # 신청 사유로 대기 중인 신청 번호 찾기
  local id
  id=$(value "SELECT request_id FROM leave_request WHERE reason='$1' AND status='PENDING'")
  if [ -z "$id" ]; then
    echo "'$1' 대기 신청이 없습니다. ./scripts/reset.sh로 초기화한 뒤 다시 실행하세요." >&2
    exit 1
  fi
  echo "$id"
}
