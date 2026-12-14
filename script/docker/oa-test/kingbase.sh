#!/bin/bash
set -euo pipefail

data=/home/kingbase/userdata/data
license=/opt/oa-test/license/license.dat
if [[ -e "$license" ]]; then
    test -s "$license" || { echo "金仓授权文件为空。" >&2; exit 1; }
    install -m 600 "$license" "$(dirname "$(command -v kingbase)")/license.dat"
fi

if [[ ! -s "$data/SYS_VERSION" ]]; then
    if [[ -d $data && -n $(ls -A "$data") ]]; then
        echo "数据目录非空且缺少 SYS_VERSION，已停止初始化。" >&2
        exit 1
    fi
    # V8 的 initdb 自带 test 库。默认大小写敏感，不传 --enable-ci。
    initdb -D "$data" -U kingbase -m pg -E UTF8 --locale=zh_CN.utf8 \
        --auth-host=scram-sha-256 --auth-local=trust \
        --pwfile=/run/secrets/kingbase_password
fi

# 直接以前台进程运行，让 Docker 负责信号传递和重启。
exec kingbase -D "$data" -c timezone=Asia/Hong_Kong -c log_timezone=Asia/Hong_Kong
