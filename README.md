# 哈威工具箱 / Hawei Toolbox

哈威工具箱是面向哈工大（威海）学生的校园工具箱，包含教师/课程评价、实验数据计算、生活点评、反馈与管理后台等功能。

本仓库是 **2026-12-17 的源码快照（2.14.1 发布批次）**，用于公开查看、学习和审计，不是可直接部署的完整发行包。正式生产环境由项目所有者在私有仓库中维护。

> iOS 客户端不在本仓库中。iOS 源码由独立开发者自行维护，仅通过 HTTP API 与本后端对接；客户端对接资料从 [`docs/api/README.md`](docs/api/README.md) 开始。

## 仓库结构

| 目录 | 内容 | 技术 |
|---|---|---|
| `backend/` | HTTP API、管理后台页面、D1 数据库 schema 与迁移 | Cloudflare Pages Functions，JavaScript |
| `web/` | 网页端页面、样式、脚本、静态资源 | 原生 HTML / CSS / JavaScript，无前端构建 |
| `android/` | 安卓原生客户端源码与离线依赖缓存 | Java，Android 原生 View，无 Gradle |
| `.github/` | Issue / PR 模板 | GitHub |

详细说明见：

- [`backend/README.md`](backend/README.md)
- [`web/README.md`](web/README.md)
- [`android/README.md`](android/README.md)
- [`docs/api/README.md`](docs/api/README.md)（iOS 客户端接口说明）

## 客户端 API 文档

- [`docs/api/README.md`](docs/api/README.md)：认证、角色字段、响应约定和安全边界；
- [`docs/api/ops-admin.md`](docs/api/ops-admin.md)：运营管理员、反馈来源、操作日志边界、称号系统接入说明；
- [`docs/api/life-review.md`](docs/api/life-review.md)：生活点评接口；
- [`docs/api/ios-2.10-sync.md`](docs/api/ios-2.10-sync.md)：2.10.0 本轮 iOS 同步清单（新用户券、我的称号、私信、清空消息、成员分页、界面调整）；
- [`docs/api/ios-2.11-sync.md`](docs/api/ios-2.11-sync.md)：2.11.0 本轮 iOS 同步说明（投票字段、改名保留运营管理员、Android 侧修复）；
- [`docs/api/ios-2.12-sync.md`](docs/api/ios-2.12-sync.md)：2.12.0 本轮 iOS 同步说明（投票分、个人排名、称号消息、运营管理员与 App 称号管理接口）；
- [`docs/api/CHANGELOG.md`](docs/api/CHANGELOG.md)：客户端 API 变更记录。

测试账号不在此仓库中，由项目所有者私下提供。

## 不包含的内容

以下内容被有意排除在本公开源码快照之外：

- 教材、实验报告、课程 PDF、黑板照片、实验数据照片、第三方软件截图等教学资料（原 `web/books` 和 `web/images` 中的大部分内容不在此仓库，仅保留站点图标）；
- Android 签名密钥、APK、IPA 和构建产物；
- 用户数据、测试账号、管理员令牌和其他凭据；
- 真实老师种子数据和个人赞赏二维码；
- 内部部署文档、应急脚本和私有历史仓库的旧历史；
- iOS 客户端源码。

由于部分教学资料没有随仓库分发，网页端里涉及课本 PDF 的部分链接在自行部署后可能不可用。请只使用你有权使用的资料。

## 本地构建

### 后端

后端通过 Cloudflare Pages Functions 运行，数据库为 Cloudflare D1。代码入口是 `backend/worker.js`，Pages Functions 入口是 `backend/api/functions/api/[[path]].js`。

需要配置的环境变量：

| 变量 | 用途 |
|---|---|
| `DB` | D1 数据库绑定 |
| `SID_PEPPER` | 会话/标识哈希 pepper |
| `ENC_KEY` | 敏感字段加密密钥（32 字节 base64） |
| `ADMIN_TOKEN` | 管理后台令牌 |

请使用 `backend/schema.sql` 或 `backend/d1/` 下的迁移文件初始化数据库。不要在本仓库中写入任何真实环境变量值。

更多同步细节见 [`backend/README.md`](backend/README.md)。

### 网页端

`web/` 是纯静态站点，没有构建步骤：

```bash
python -m http.server 8000 --directory web
```

如使用自己的后端，请修改站点脚本中的 API 基地址，并检查 `web/_headers` 等部署配置。

### Android

需要 JDK 21、Android SDK（Build Tools `36.0.0`、Platform `android-36`）、Python 3 和 Bash。

```bash
cd android
export ANDROID_HOME="C:/path/to/Android/Sdk"
export HW_KS_DIR="C:/path/to/keys"
export HW_KS_PASS="your-keystore-password"
bash build.sh
```

`HW_KS_DIR` 下需要有别名为 `native` 的 `native.keystore`。官方签名密钥不随仓库分发，请使用自己的开发密钥测试构建。详见 [`android/README.md`](android/README.md)。

## 安全

- 请勿在 Issue、PR 或日志中提交密码、令牌、用户数据、签名密钥或私有数据库内容。
- 安全漏洞请按 [`SECURITY.md`](SECURITY.md) 私下报告。
- 公开仓库内不包含测试账号或管理员凭据。

## 参与

本项目是以维护者为主的个人项目，本仓库主要用于源码公开。Issue 欢迎；未经讨论的 PR 可能不会被合并。详见 [`CONTRIBUTING.md`](CONTRIBUTING.md)。

## 许可证

本仓库源代码使用 Apache License 2.0，详见 [`LICENSE`](LICENSE)。第三方组件和资料说明见 [`NOTICE`](NOTICE)。
