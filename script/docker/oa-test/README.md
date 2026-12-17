# OA 本机测试环境

Docker Desktop 中的分组名是 `oa-test`。只运行测试依赖，前后端继续在 Mac 上启动。端口均绑定到 `127.0.0.1`，数据卷和网络与 `deploy-init`、旧金仓、旧 Redis 分开。

| 服务 | Mac 连接地址 | 用途 |
| --- | --- | --- |
| KingbaseES V008R006C009B0014 | `127.0.0.1:54322` | 库 `test`，用户 `kingbase`，PG，UTF8，大小写敏感，`Asia/Hong_Kong` |
| Redis 8.4 | `127.0.0.1:6380` | 第 4 库，启用 AOF。首次为空，需重新登录 OA |
| ONLYOFFICE 9.4 | [健康检查](http://127.0.0.1:18080/healthcheck) | 阅办单编辑，复用本机 kkFileView 镜像中的中文字体 |
| kkFileView 4.4 | [预览服务](http://127.0.0.1:8012/) | 附件预览，前端自动补上 `/onlinePreview` |
| MinIO（可选） | [控制台](http://127.0.0.1:19001/) · API `http://127.0.0.1:19000` | 本机归档测试，管理用户 `oa-test` |

## 启停

可在 Docker Desktop 直接启停整个分组。第一次创建或配置变更后，在项目根目录执行以下命令。

```bash
cd script/docker/oa-test
./start.sh --with-minio
docker compose --profile storage ps
```

只需四个核心服务时用 `./start.sh`，已经运行的 MinIO 会保持运行。需要整组停机时执行 `docker compose --profile storage stop`。启动和重启均不会导入数据库。保留 `oa-test_*` 数据卷及本目录下的 `.local/`，不要执行 `down -v`。

首次启动会为各服务生成独立的随机凭据，保存在仅当前用户可进入的 `.local/` 目录，已排除提交。后端会自动加载金仓和 Redis 的凭据。使用 KStudio 时，可在本目录执行以下命令把金仓密码复制到本机剪贴板，用完请清空剪贴板。

```bash
pbcopy < .local/spring/spring.datasource.dynamic.datasource.master.password
```

Redis 凭据文件是 `.local/spring/spring.redis.password`，MinIO 凭据文件是 `.local/minio-password`。有数据时不要删除或重新生成这些文件。

## 从 Windows 的 KStudio 迁入

1. 对整个 `test` 库做逻辑备份，选择含结构和数据的自定义二进制格式。保留全部业务模式和大对象，尤其是历史流程的 `hist_wf`。在旧机和 Mac 对同一个文件核对 SHA-256，备份保留在仓库外。可用 Windows 的 `Get-FileHash -Algorithm SHA256` 和 Mac 的 `shasum -a 256`。
2. 保持本机 OA 后端关闭。在本目录先运行 `check`。它用容器内同版 `sys_restore` 检查归档目录，不写库，无法替代完整性校验。

```bash
./restore.sh check "/绝对路径/test.dmp"
```

确认表数量、历史模式和备份来源后，才执行实际恢复。

```bash
./restore.sh restore "/绝对路径/test.dmp"
```

`restore` 只面向本组的 `test`，遇到已有业务表、视图或序列会停止。恢复使用一个事务，出错回滚。跳过旧机的对象所有者、授权和表空间，使用本机 `kingbase` 用户和默认表空间。不会先删表或重建数据库。若是纯 SQL、物理备份或加密归档，请先核对格式和对应工具，不要仅修改扩展名。

3. 本机 Linux 使用 `zh_CN.utf8`，与 Windows 的 `Chinese (Simplified)_China.936` 可能有排序差异。检查中文排序、唯一索引和显式指定的排序规则。若还原报排序规则错误，保留原备份，先定位对应对象。
4. 对照源库核实记录数量、序列、Flowable、Quartz 和历史流程。在本目录可以只读检查几个关键表是否可见。

```bash
docker compose exec -T kingbase ksql -X -U kingbase -d test -c "
  SELECT t, to_regclass(t) IS NOT NULL AS present
  FROM (VALUES ('system_users'), ('infra_file_config'), ('act_ge_property'),
               ('qrtz_job_details'), ('hist_wf.proinst'), ('hist_wf.actinst'),
               ('hist_wf.biz_project_map'), ('hist_wf.routeinst')) AS required(t);"
```

5. 确认文件存储和外部服务地址后再启动后端。核对 `infra_file_config` 的主存储和历史存储。若原附件在磁盘、FTP/SFTP 或 S3/MinIO，需要另外复制文件并保留原路径和对象键。新 MinIO 是空的，不会自动接管附件。归档任务另外使用 `archive.minio.endpoint`、`archive.minio.ak`、`archive.minio.sk` 和 `oagd` 桶。

## 连接项目

运行一次 `./start.sh` 后，在 IDEA 里直接启动或重启 `YudaoServerApplication`，使用默认的 `local` 环境即可。工作目录可以是项目根目录或 `yudao-server` 目录，无需额外的 JVM 参数。后端端口为 `48080`，连接本机金仓 `test` 库和 Redis 第 4 库。

`backend.properties` 让 Druid 为本机 OA 连接设置 `Asia/Hong_Kong` 时区和 `work_mem=32MB`，并将 BPM、系统、基础模块的 MyBatis 日志设为 `INFO`。工作内存按排序、哈希等操作分别使用，并发时可能叠加。若要恢复金仓默认值，从连接初始化语句中删去 `SET work_mem` 子句，保留时区设置。修改后重启后端即可，无需重启金仓。

`start.sh` 在服务就绪后生成 `.local/active.properties`。`application-local.yaml` 通过它加载 `backend.properties` 和 `.local/spring/` 下的凭据。项目移动后要重新执行 `./start.sh` 以更新目录。停止容器后，本机配置仍然生效。若启动时找不到这个文件，`local` 会沿用原有的远程连接配置。

本机配置暂停 Quartz 和 Flowable 异步执行器，关闭自动建表与数据库迁移。确认归档、短信、SSO、消息通知等都已切到测试端后，再决定是否启用任务。

下表适用于本机直连 OA 后端、文件经 OA 提供的情况。恢复后仅调整新测试库和本机前端，先检查旧值。前端环境变量变更后重启开发服务。

| 配置位置 | 名称 | 本机值 |
| --- | --- | --- |
| OA 参数配置 | `url.fileview.address` | `http://127.0.0.1:8012` |
| OA 参数配置 | `url.external.prefix` | `http://127.0.0.1:48080`，须匹配文件服务实际生成的 URL 前缀 |
| OA 参数配置 | `url.internal.prefix` | `http://host.docker.internal:48080` |
| Vue 前端 | `VITE_ONLYOFFICE_API_URL` | `http://127.0.0.1:18080/web-apps/apps/api/documents/api.js` |
| Vue 前端 | `VITE_ONLYOFFICE_BACKEND_URL` | `http://host.docker.internal:48080`，前端会追加回调路径 |

文档容器通过 [Docker Desktop 的宿主机地址](https://docs.docker.com/desktop/features/networking/)访问 OA。若文件直接来自对象存储，须让容器和浏览器分别能访问实际的文件 URL，不能把已签名的地址任意改成 OA 域名。联调时用测试附件检查预览、阅办单编辑及保存后重新打开。

当前前端的 `OnlyOfficePage.vue` 未提供 JWT，因此仅在这套回环地址测试配置中关闭 JWT，并[允许文档服务访问内网地址](https://github.com/ONLYOFFICE/Docker-DocumentServer)。不要把此配置暴露到局域网或公网。

## 镜像与金仓授权

这套配置面向 Apple 芯片的 Docker Desktop。[金仓 ARM64 镜像](https://hub.docker.com/r/xosdosys/kingbase_arm64/tags)来自社区仓库，已固定摘要，使用前可按需换成经认可的[金仓官方同版镜像](https://www.kingbase.com.cn/download.html)并核对安装路径。[MinIO](https://hub.docker.com/r/chainguard/minio) 使用固定摘要的 Chainguard 构建。两个文档镜像为本机已有的 AMD64 镜像，迁往其他机器时需一并保留 `kkfileview:4.4.0-intranet-amd64` 和 `oa-test/onlyoffice:9.4.0-129`。后者是本机 `onlyoffice/documentserver` 9.4.0-129 的版本标签。

在本目录查询授权有效天数。镜像自带授权有期限。

```bash
docker compose exec -T kingbase ksql -X -U kingbase -d test -Atc 'SELECT get_license_validdays();'
```

取得适用于该版本的授权后，用 `install -m 444 /授权文件路径/license.dat .local/license/license.dat` 存放，再执行 `docker compose up -d --no-deps --force-recreate --wait kingbase` 并复查有效天数。此操作会短暂中断连接，请避开备份和恢复时段。
