#!/usr/bin/env bash
# EC2에서 실행되는 배포 스크립트. GitHub Actions가 SSM으로 부른다.
# 사용법: deploy.sh <배포할 이미지 주소>
set -euo pipefail
umask 022

export HOME=/root
export AWS_DEFAULT_REGION=ap-northeast-2

TTUK_IMAGE="${1:?이미지 주소가 필요하다}"
export TTUK_IMAGE

SOURCE_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_DIR=/opt/ttuk
REGISTRY="${TTUK_IMAGE%%/*}"

read_secret() {
  aws ssm get-parameter --name "$1" --with-decryption --query Parameter.Value --output text
}

echo "1. Docker 확인"
systemctl enable --now docker

echo "2. 배포 파일 복사"
mkdir -p "$APP_DIR"
cp -R "$SOURCE_DIR/." "$APP_DIR/"
cd "$APP_DIR"

echo "3. 비밀번호 읽기"
DB_PASSWORD="$(read_secret /ttuk/prod/db-password)"
MYSQL_ROOT_PASSWORD="$(read_secret /ttuk/prod/mysql-root-password)"
export DB_PASSWORD MYSQL_ROOT_PASSWORD

echo "4. 이미지 받기"
trap 'docker logout "$REGISTRY" > /dev/null' EXIT
aws ecr get-login-password | docker login --username AWS --password-stdin "$REGISTRY"
docker compose pull --quiet app

echo "5. 컨테이너 교체"
docker compose up -d --remove-orphans

echo "6. 앱 응답 확인"
# 로그인하지 않은 요청이라 앱이 떠 있으면 401로 답한다. 뜨는 중이면 Nginx가 502로 답한다.
status=""
for _ in {1..60}; do
  status="$(curl -s -o /dev/null -w '%{http_code}' --max-time 5 http://localhost/api/members/me || true)"
  if [ "$status" = "401" ]; then
    break
  fi
  sleep 3
done

if [ "$status" != "401" ]; then
  echo "앱이 제한 시간 안에 응답하지 않는다. 마지막 상태 코드: $status"
  docker compose ps
  exit 1
fi

echo "7. Nginx 설정 반영, 안 쓰는 이미지 정리"
docker compose exec -T nginx nginx -t
docker compose exec -T nginx nginx -s reload
docker image prune -af > /dev/null

echo "배포 완료"