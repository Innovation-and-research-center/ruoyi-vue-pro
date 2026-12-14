#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

if [[ $# -eq 1 && $1 == --with-minio ]]; then
    set -- --profile storage
elif [[ $# -ne 0 ]]; then
    echo "请运行 $0 或 $0 --with-minio" >&2
    exit 2
fi

umask 077
mkdir -p .local/spring .local/license
chmod 700 .local .local/spring
chmod 755 .local/license
volumes=$(docker volume ls --format '{{.Name}}')

prepare_password() {
    local file=$1 volume=$2
    if [[ ! -e $file ]]; then
        # Compose 单独启动文档服务时也可能预建空卷，不能据此判定已有数据。
        if grep -Fxq "oa-test_$volume" <<< "$volumes" && ! docker run --rm --network none \
                --mount "type=volume,source=oa-test_$volume,target=/probe,readonly,volume-nocopy" \
                --entrypoint /bin/sh redis:8.4-alpine -ec 'files=$(ls -A /probe); test -z "$files"'; then
            echo "已有 $volume 数据卷，请先找回 $file，不能重新生成。" >&2
            exit 1
        fi
        ( set -C; openssl rand -hex 24 | tr -d '\n' > "$file" )
    fi
    if [[ ! -f $file || ! -s $file || -L $file ]]; then
        echo "本地凭据文件异常，请检查 $file。" >&2
        exit 1
    fi
    # 宿主机上仅当前用户可进入父目录，容器中的非 root 用户可读挂载的单个文件。
    chmod 444 "$file"
}

prepare_password .local/spring/spring.datasource.dynamic.datasource.master.password kingbase-data
prepare_password .local/spring/spring.redis.password redis-data
if [[ $# -gt 0 ]]; then
    prepare_password .local/minio-password minio-data
fi

docker compose --env-file /dev/null -p oa-test -f compose.yaml "$@" up -d --wait --wait-timeout 480

# 容器内健康不保证 Docker Desktop 已把端口映射到宿主机。
for port in 54322 6380; do
    nc -z 127.0.0.1 "$port" || { echo "宿主机无法连接端口 $port" >&2; exit 1; }
done
check_http() {
    curl --noproxy '*' --max-time 10 --retry 5 --retry-delay 2 --retry-connrefused -fsS -o /dev/null "$1"
}
check_http http://127.0.0.1:8012/
check_http http://127.0.0.1:18080/web-apps/apps/api/documents/api.js
if [[ $# -gt 0 ]]; then
    check_http http://127.0.0.1:19000/minio/health/ready
fi
# 只在本机启用覆盖配置，不把个人路径或凭据打进 JAR。
printf 'oa.test.dir=%s\nspring.config.import=../backend.properties\n' "$PWD" > .local/active.properties
echo "oa-test 已就绪。未执行备份导入。"
