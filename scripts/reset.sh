#!/bin/bash
# 시연용 DB를 처음 상태로 되돌리고 일관성을 점검한다.
set -e
cd "$(dirname "$0")/../db"
DB="${DEMO_DB:-leavehub}"
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f schema.sql
psql -X -q -v ON_ERROR_STOP=1 -d "$DB" -f seed.sql > /dev/null
psql -X -d "$DB" -f check.sql
