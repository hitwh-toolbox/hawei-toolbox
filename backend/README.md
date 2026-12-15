# 后端

后端是 Cloudflare Pages Functions 应用，使用 D1 作为数据库。

客户端接口文档见 [`../docs/api/README.md`](../docs/api/README.md)。

## 文件说明

| 路径 | 说明 |
|---|---|
| `worker.js` | 后端主实现 |
| `api/worker.js` | `worker.js` 的副本，方便单独部署/校验 |
| `api/functions/api/[[path]].js` | Pages Functions 入口，由 `worker.js` 生成 |
| `admin.html` | 管理后台页面 |
| `schema.sql` | 全新建库脚本 |
| `d1/*.sql` | 增量迁移脚本 |

## 同步入口文件

修改 `worker.js` 后，需要同步生成另外两个文件：

```bash
cp worker.js api/worker.js
printf '%s\nexport const onRequest = ({request, env}) => handler.fetch(request, env);\n' \
  "$(cat worker.js)" > 'api/functions/api/[[path]].js'
```

## 环境变量

Cloudflare Pages / Functions 侧至少需要：

| 变量 | 用途 |
|---|---|
| `DB` | D1 数据库绑定 |
| `SID_PEPPER` | 会话/标识哈希 pepper |
| `ENC_KEY` | 敏感字段加密密钥（32 字节 base64） |
| `ADMIN_TOKEN` | 管理后台令牌 |

仓库不包含任何真实环境变量值。缺少必需配置时，接口会返回 `not_configured`。

## 数据库

- 全新数据库：执行 `schema.sql`；
- 已有数据库升级：按顺序执行 `d1/` 下的迁移；
- 迁移文件按日期/功能递增，请勿跳过未执行过的迁移。
- 含有真实老师姓名的两份 seed 文件未包含在公开快照中；如需演示数据，请自行准备。

## 公开范围

此目录只包含后端源码、管理后台页面和数据库迁移。内部部署说明、备份脚本、运行日志、历史备份和 iOS 对接文档不包含在公开快照中。
