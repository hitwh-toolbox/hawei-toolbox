# 客户端 API 对接说明（iOS）

本目录供 iOS 客户端开发者了解后端接口，重点覆盖 2026-12-16 新增或变化的投票贡献分、贡献值排名、称号消息、App 内称号管理接口，以及 2026-12-15 的运营管理员、反馈来源、生活点评、用户侧称号系统。登录、教师/课程评价等既有客户端接口保持现有实现，不在本文档中重复展开。

> 这里只放客户端对接资料。测试账号、后台管理口令、部署和运维资料不在这个仓库中；测试账号由项目所有者私下提供。

## 基本信息

- **API Base URL**：`https://teacher-rating-api.pages.dev`
- **请求格式**：JSON；上传图片使用 `multipart/form-data`
- **认证**：除公开读取接口外，请求头使用 `Authorization: Bearer <token>`
- **来源标记**：建议所有 iOS 请求都带 `X-Client: ios`
- **时间格式**：毫秒时间戳
- **响应约定**：成功通常返回 `{"ok": true, ...}`；失败返回 `{"error": "...", "message": "..."}`
- **角色字段**：`is_admin`、`is_ops` 是数字 `0` / `1`，不要按布尔值强制解析
- **兼容性**：新增字段一般保持向后兼容，客户端应忽略不认识的字段；破坏性变更会记录在 [API 变更记录](CHANGELOG.md)

## 登录会话

现有流程保持不变：

```http
POST /api/auth/login
Content-Type: application/json

{"nickname":"社区账号昵称","password":"登录密码"}
```

返回中的 `user` 会包含 `is_admin` 和 `is_ops`：

```json
{
  "ok": true,
  "token": "<session-token>",
  "user": {
    "id": 6,
    "seq": 5,
    "nickname": "ops-admin",
    "is_admin": 0,
    "is_ops": 1,
    "status": "active"
  }
}
```

`GET /api/me` 返回同一套角色字段，并额外返回当前佩戴称号的 `title`、`title_icon`、`title_color_from`、`title_color_to`、`title_text_color` 字段；`title` 为空字符串表示没有佩戴称号，可直接显示在「我的」页昵称后。iOS 权限判断应使用 `is_admin == 1 || is_ops == 1` 表示具备管理入口，再根据 `is_ops` / `is_admin` 控制具体模块。

新账号通过 `POST /api/auth/register` 注册成功后，服务端会自动赠送 5 张称号兑换券（来源 `register`，理由「新用户注册赠送」）；无需新增请求参数。详细行为见 [2.10.0 同步清单](ios-2.10-sync.md)。

## 文档索引

- [运营管理员、反馈来源、操作日志边界与称号系统](ops-admin.md)
- [生活点评接口](life-review.md)
- [2.10.0 本轮 iOS 同步清单（私信、清空消息、成员分页、界面调整）](ios-2.10-sync.md)
- [2.11.0 本轮 iOS 同步说明（投票字段、改名保留运营管理员、Android 侧修复）](ios-2.11-sync.md)
- [2.12.0 本轮 iOS 同步说明（投票分、个人排名、称号消息、称号管理接口）](ios-2.12-sync.md)
- [API 变更记录](CHANGELOG.md)
- [新功能接入文档模板](TEMPLATE.md)

## 安全边界

- iOS 客户端只使用社区账号登录后的 Bearer token；
- 不要把后台管理口令、测试账号密码或任何密钥写进 iOS 工程或公开仓库；
- 运营管理员可访问的模块、不可访问的模块，以 [运营管理员接入说明](ops-admin.md) 和实际接口返回为准；
- 客户端隐藏入口不能代替服务端权限校验，服务端仍会校验角色。

## 相关源码

- 后端源码：[`backend/worker.js`](../../backend/worker.js)
- 数据库结构：[`backend/schema.sql`](../../backend/schema.sql)
