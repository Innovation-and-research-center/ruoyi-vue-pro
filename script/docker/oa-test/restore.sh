#!/usr/bin/env bash
set -euo pipefail

if [[ $# -ne 2 || ( $1 != check && $1 != restore ) ]]; then
    echo "请运行 $0 check /path/to/test.dmp 或 $0 restore /path/to/test.dmp" >&2
    exit 2
fi
file=$2
if [[ ! -f $file || ! -s $file || ! -r $file ]]; then
    echo "备份文件不存在、为空或不可读。" >&2
    exit 2
fi

here=$(cd "$(dirname "$0")" && pwd)
db_exec() {
    docker compose --env-file /dev/null -p oa-test -f "$here/compose.yaml" exec -T kingbase "$@"
}

# 仅输出统计，既不展开备份文件，也不把目录里的对象名和所有者写到日志。
if ! db_exec sys_restore --list < "$file" | awk '
    $1 ~ /^[0-9]+;$/ && $4 == "TABLE" {
        if ($5 == "DATA") data++
        else if ($5 != "ATTACH") {
            tables++
            if ($5 == "hist_wf") history++
        }
    }
    END {
        if (!tables || !data) exit 1
        printf "备份目录包含 %d 张表、%d 个表数据项，其中 hist_wf 有 %d 张表。\n", tables, data, history
        if (!history) print "未找到 hist_wf 表，请核对是否已备份历史流程。"
    }'; then
    echo "需要同版 sys_restore 可识别、含结构和数据的完整逻辑备份。未导入。" >&2
    exit 1
fi

if [[ $1 == check ]]; then
    echo "目录检查通过，尚未校验全部数据块，未写入数据库。"
    exit 0
fi

# 忽略数据库自带的系统对象和扩展视图。只接受本项目为空的 test 库。
guard=$(cat <<'SQL'
SELECT current_database() = 'test' AND current_user = 'kingbase'
   AND current_setting('database_mode') = 'pg'
   AND current_setting('server_encoding') = 'UTF8'
   AND current_setting('enable_ci') = 'off'
   AND NOT EXISTS (
       SELECT 1 FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
       WHERE n.nspname !~ '^pg_' AND n.nspname NOT IN ('sys_catalog', 'information_schema')
         AND c.relkind IN ('r','p','f','v','m','S')
         AND NOT EXISTS (SELECT 1 FROM pg_depend d
                         WHERE d.classid = 'pg_class'::regclass AND d.objid = c.oid AND d.deptype = 'e')
   );
SQL
)

# 在容器中持锁直到恢复结束。使用标准输入，避免再复制数 GiB 备份到容器。
db_exec bash -ec '
    exec 9>/home/kingbase/userdata/restore.lock
    flock -n 9 || { echo "另一个恢复进程正在运行。" >&2; exit 1; }
    ready=$(ksql -X -At -v ON_ERROR_STOP=1 -U kingbase -d test -c "$1" </dev/null)
    if [[ $ready != t ]]; then
        echo "test 已有业务对象或库参数不匹配，拒绝覆盖。" >&2
        exit 1
    fi
    echo "正在以单个事务恢复到 oa-test 的 test 库，请勿中断或启动后端。"
    exec sys_restore -U kingbase -d test --single-transaction --exit-on-error \
        --no-owner --no-privileges --no-tablespaces
' restore "$guard" < "$file"
echo "恢复完成。请核对业务表、附件及测试环境的外部服务地址。"
