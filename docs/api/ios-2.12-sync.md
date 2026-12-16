# iOS 客户端接入说明：2.12.0

> 状态：2026-12-16 网页 / 后端已上线，Android 2.12.2 已安装；2.12.1 固定五种颜色，2.12.2 支持称号编辑 / 删除  
> 覆盖版本：后端 2.12.0  
> 上一轮：[2.11.0 同步说明](ios-2.11-sync.md)

## 1. 本轮范围

2.12.0 的主要变化是贡献值投票分、称号消息提醒、App 内称号管理和运营管理员权限核对。iOS 需要关注的是**响应字段和消息类型**；Android 专属的雨课堂、后台计数、App 内称号管理页面不需要 iOS 实现。

1. 投票后贡献值 +1，历史投票也计入；贡献值 / 排行榜接口新增投票分和个人排名；
2. 获得贡献榜称号、个人定制称号、手动专属称号时，消息中心新增 `src="ti"` 提醒；
3. 新增管理员 / 运营管理员会话接口 `GET /api/staff/titles`、`POST /api/staff/title`，App 内可以查看、新增、编辑和删除称号（2.12.2 起支持编辑 / 删除）；
4. 运营管理员作为普通用户评价老师 / 课程的能力已核对，接口和客户端都不应按 `is_ops` 拦截；
5. 网页后台「已发布评价 / 老师」显示接口真实计数，不再显示 `200+`（iOS 无需接入）。

## 2. 贡献值与排行榜

### 2.1 `GET /api/contribution`

响应新增 `votes` 和 `rank`，评分公式加入投票分：

```json
{
  "ok": true,
  "contribution": {
    "days": 14,
    "reviews": 6,
    "adds": 2,
    "bonus": 3,
    "votes": 3,
    "score": 29,
    "rank": 12
  },
  "month": {
    "month": "2026-12-16",
    "login_days": 3,
    "reviews": 1,
    "adds": 0,
    "bonus": 0,
    "votes": 1,
    "score": 5.5,
    "rank": 8
  }
}
```

- 总榜分 = 加入天数×1 + 有效评价×1.5 + 添加老师 / 课程×1 + 奖励分 + 投票数×1；
- 月榜分 = 本周期登录分（每天至多 1 分，最多 15 分）+ 本周期有效评价×1.5 + 本周期新增老师 / 课程×1 + 本周期奖励分 + 本周期投票数×1；
- `rank` 是该用户在对应榜单中的名次，`0` 表示当前没有上榜；iOS 可在「我的」贡献值卡和贡献榜页显示「第 N 名」；
- `votes` 是累计 / 本周期参与投票的次数，不是被投票数；
- 历史投票直接按 `idea_votes` 统计，不需要额外补数据。

### 2.2 `GET /api/contribution/rank?board=total|month`

`list[]` 每行新增 `votes`，评分包含投票分：

```json
{"id": 6, "nickname": "同学", "score": 12.5, "votes": 2}
```

总榜行保留 `days/reviews/adds/bonus/votes`，月榜行保留 `login_days/reviews/adds/bonus/votes`。榜单按自然日缓存，不因投票即时重算；投票后贡献分明细会立即 +1，榜单 / 个人排名在下一次每日缓存刷新时更新。

### 2.3 `POST /api/ideas/{id}/vote`

成功响应新增 `contribution_point: 1`：

```json
{
  "ok": true,
  "voted": "a",
  "voted_option": 12,
  "a_count": 4,
  "b_count": 2,
  "total": 6,
  "contribution_point": 1
}
```

iOS 投票成功后可以提示「贡献值 +1」；重复投票仍返回 409 `already_voted`。

## 3. 称号消息提醒

### 3.1 `GET /api/notifications`

消息数组新增 `src="ti"`：

```json
{
  "src": "ti",
  "id": 5,
  "body": "你获得了称号「xxx」",
  "created_at": 1765860000000,
  "title_id": 3,
  "title_name": "xxx",
  "title_kind": "rank_total"
}
```

- 触发场景：贡献榜总榜 / 月榜称号自动获得、个人定制称号创建、管理员手动发放专属称号；
- `title_kind` 可能为 `rank_total`、`rank_month`、`custom`、`exclusive`；
- 点击该消息应跳到「我的称号」；与兑换券消息 `src="tk"` 类似；
- 其余字段沿用现有通知结构，`review_id`、`review_body` 为空。

### 3.2 `GET /api/badge?since=<毫秒>`

`notif` 新增 `title` 计数，`total` 已把它算进去：

```json
{"notif":{"reply":0,"like":0,"ticket":1,"dm":0,"title":2,"total":3}}
```

如果 iOS 自己累加未读数，请把 `notif.title` 加上；不传 `since` 时仍只返回 `feedback` / `reports`，保持旧行为。

## 4. App 称号管理接口

### 4.1 `GET /api/staff/titles`

需要 `Authorization: Bearer <token>`，且账号是完整管理员或运营管理员（`is_admin=1` 或 `is_ops=1`）。响应与网页后台称号列表一致：

```json
{
  "ok": true,
  "titles": [
    {
      "id": 3,
      "name": "xxx",
      "icon": "🎓",
      "description": "说明",
      "mode": "rank",
      "board": "total",
      "rank_min": 1,
      "rank_max": 3,
      "color_from": "#2B6CB0",
      "color_to": "#1A4E86",
      "text_color": "#FFFFFF",
      "status": "active",
      "owners": 2,
      "owner_id": 0,
      "owner_seq": 0,
      "owner_nickname": ""
    }
  ],
  "stats": {"total": 1, "active": 1, "disabled": 0, "redeem": 0, "exclusive": 0, "rank": 1, "custom": 0}
}
```

### 4.2 `POST /api/staff/title`

同一套管理员 / 运营管理员 Bearer 认证。新增称号时不传 `id`；编辑时传 `id` 和完整字段；停用用 `status=disabled`；删除传 `{"id":3,"action":"delete"}`。字段：

```json
{
  "name": "称号名",
  "icon": "🎓",
  "description": "说明",
  "mode": "redeem",
  "color_from": "#2B6CB0",
  "color_to": "#1A4E86",
  "status": "active",
  "personal": false
}
```

- `mode`：`redeem`（兑换券兑换）、`exclusive`（专属称号）、`rank`（贡献榜称号）；
- `mode=rank` 时还需 `board=total|month`、`rank_min`、`rank_max`（1-10）；
- `mode=exclusive` 且 `personal=true` 时需传 `owner_seq` 或 `owner_id`；称号会立即发给该用户，并产生 `src="ti"` 消息；
- 编辑时 `personal` 状态和收件人不能转换；普通专属称号还有用户拥有时不能删除，可改为停用；个人定制称号删除会连同拥有记录移除；
- 后台网页仍使用管理口令的 `/api/admin/title*`；`/api/staff/*` 只给 App 的登录会话使用，不暴露管理口令。

Android 2.12.0 已接入称号管理页面；iOS 如果也有管理员 / 运营管理员后台，可选择接入。普通用户调用这两个接口返回 403。

## 5. 运营管理员的普通用户权限

- 运营管理员（`is_ops=1`）和完整管理员（`is_admin=1`）作为普通用户都可以调用 `POST /api/reviews`、`POST /api/course-reviews` 提交 / 修改**自己的**老师评价、课程评价；
- 客户端不要因为 `is_ops=1` 隐藏「写评价 / 修改我的评价」入口；
- 运营管理员删除别人评价仍走 `DELETE /api/reviews/{id}`、`DELETE /api/course-reviews/{id}`；不能修改别人的评价星级或正文；
- `/api/admin/titles*`、`/api/admin/tickets*` 等管理口令接口仍只给完整管理员；App 称号管理使用 §4 的 `/api/staff/*`。

## 6. 网页后台字段（iOS 可忽略）

`GET /api/admin/overview`（管理口令）新增：

```json
{"approved_reviews": 257, "approved_teachers": 176}
```

网页后台用它显示真实数量，不再用列表长度显示 `200+`。

## 7. Android-only 或 iOS 可选同步

- Android 雨课堂「正在上课」改为点课自动进入；动态码提示去微信扫码后留在列表页；
- Android App 新增「称号管理」页面；2.12.1 把颜色选择收口为绿 / 蓝 / 紫 / 金 / 红五种预设；2.12.2 加入编辑 / 删除；
- Android「我的」贡献值卡和贡献值页显示排名；
- iOS 如果没有雨课堂、称号后台或评测管理模块，不需要实现这些页面，只需处理 §2-§5 的接口和消息字段。

## 8. 验收清单

1. `GET /api/contribution` 返回 `votes`、`rank`，投票后分数 +1；历史投票计入；
2. `GET /api/contribution/rank` 每行带 `votes`，投票后贡献分明细立即 +1，榜单 / 个人排名按每日缓存刷新；
3. `GET /api/notifications` 能看到 `src="ti"` 称号消息，`GET /api/badge?since=` 的 `notif.title` 正确；
4. 运营管理员 / 管理员调用 `GET /api/staff/titles` 成功；`POST /api/staff/title` 能新增、编辑、停用、删除；普通用户 403；
5. 运营管理员可以提交和修改自己的老师 / 课程评价；
6. iOS 贡献值页、贡献榜、消息中心、红点按新字段展示；忽略新增字段的旧客户端不会报错。

## 9. 兼容性

- 所有变化都是新增字段 / 新增消息类型，原有接口路径和请求参数不变；
- 旧客户端如果只处理 `tk` / `dm` / 回复 / 点赞，建议至少把未知 `src` 当作普通通知展示，避免称号消息显示成错误类型；
- 本轮没有修改 `is_admin` / `is_ops` 的数字语义，也没有修改生活点评接口。
