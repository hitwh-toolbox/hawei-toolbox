# 客户端 API 变更记录

## 2026-12-17

- **2.14.1**：新增 `GET /api/staff/ideas/<id>/voters`（管理员 / 运营管理员），按选项返回投票人昵称、编号和头像版本；App 管理员投票卡片常显结果，点选项查看名单。
- **2.14.0**：`POST /api/ideas` 支持可选 `images` 数组（最多 3 张 base64 JPG/PNG/WebP，单张压缩后不超过 900KB）；`GET /api/ideas` 的每个想法新增 `images`；新增 `GET /api/idea/image/<key>` 出图。
- **2.14.0**：新增公开 `GET /api/announcement` 和仅管理员 `POST /api/staff/announcement`（`action=send` / `action=disable`）；网站 `/announcement.json` 会优先返回管理员公告，后端不可用时回退到静态文件。

## 2026-12-16

- **2.12.0**：`GET /api/contribution` 的 `contribution` / `month` 新增 `votes`、`rank`，贡献值评分加入每投一票 +1；
- **2.12.0**：`GET /api/contribution/rank` 的榜单行新增 `votes`，总榜 / 月榜评分同步包含投票分；
- **2.12.0**：`POST /api/ideas/{id}/vote` 成功响应新增 `contribution_point: 1`；
- **2.12.0**：`GET /api/notifications` 新增 `src="ti"` 称号提醒，带 `title_id`、`title_name`、`title_kind`；
- **2.12.0**：`GET /api/badge?since=` 的 `notif` 新增 `title`，`total` 已包含称号未读数；
- **2.12.0**：新增 `GET /api/staff/titles`、`POST /api/staff/title`，管理员 / 运营管理员 Bearer 会话可用（后续 2.12.2 支持编辑 / 删除）；
- **2.12.0**：明确运营管理员作为普通用户可提交 / 修改自己的老师 / 课程评价；
- **2.12.0**：`GET /api/admin/overview`（管理口令）新增 `approved_reviews`、`approved_teachers`（网页后台使用）；
- **2.12.0**：Android 接入 App 称号管理、贡献值排名、称号提醒；iOS 可选同步项见 [2.12.0 同步说明](ios-2.12-sync.md)。
- **2.12.1**：Android App 称号管理颜色固定为绿 / 蓝 / 紫 / 金 / 红五种预设；后端 API 无变化。
- **2.12.2**：`POST /api/staff/title` 对管理员 / 运营管理员支持创建、编辑（`id`）、停用（`status=disabled`）和删除（`action=delete`）；Android 称号管理页面同步加入编辑 / 删除按钮。
- **2.12.2 后端热修**：`GET /api/contribution` 的完整总榜 / 月榜改为按天缓存（`full:*` 槽位），不再每次请求全量重算；投票后榜单不即时重算，贡献分明细仍实时 +1，榜单 / 个人排名按每日缓存刷新。用于降低 D1 rows read。
- **2.13.0**：Android / 网页端新增实时公告弹窗，读取网站静态文件 `announcement.json`；不新增后端 API，也不读取 D1，发布公告不需要更新 App。

## 2026-12-15

- 新增运营管理员角色 `is_ops`，登录和 `/api/me` 返回该字段；
- 反馈提交支持 `client` / `X-Client`，反馈列表增加 `source`；
- 新增生活点评用户侧接口与运营管理员接口；
- 新增用户侧称号、兑换券、贡献榜和称号徽章字段；
- 明确运营管理员可访问的模块及不允许访问的后台能力；
- 新增 iOS 客户端接入说明和生活点评接口文档。
- **2.10.0**：新用户注册自动赠送 5 张兑换券；`/api/me` 增加当前佩戴称号字段；
- **2.10.0**：新增管理员 ↔ 用户私信接口；`/api/notifications` 增加 `src="dm"` 消息；
- **2.10.0**：新增 `DELETE /api/notifications` 清空消息；`/api/badge` 的 `notif` 增加 `dm`；
- **2.10.0**：`GET /api/users` 与网页后台 `GET /api/admin/users` 改为每页 20 人的分页接口；
- **2.10.0**：新增 [2.10.0 本轮 iOS 同步清单](ios-2.10-sync.md)（含导热拟合图纵坐标、关于 / 我的菜单调整）。
- **2.11.0**：`GET /api/ideas` 增加 `is_ops`、`can_manage`，运营管理员也能看到未截止想法的票数；
- **2.11.0**：`POST /api/me/profile` 的用户响应补充 `is_ops`，避免改名后运营管理员角色丢失；
- **2.11.0**：Android 接入运营管理员权限、雨课堂批量导出点击分区和下载缓冲优化；iOS 可选同步项见 [2.11.0 同步说明](ios-2.11-sync.md)。

后续 API 变更会继续在这里追加。客户端应忽略不认识的字段；涉及删除、改名或语义变化的破坏性变更会单独注明。
