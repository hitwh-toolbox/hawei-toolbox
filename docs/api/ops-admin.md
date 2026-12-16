# iOS 客户端接入说明：运营管理员、反馈来源、操作日志与称号系统

> 接口已上线。iOS 工程不在本仓库，下面按功能列出修改点，不能给出具体文件名；按现有工程里的登录模型、管理员页面和接口封装对照修改即可。测试账号、后台管理口令和部署资料不在此仓库。
>
> 通用接口约定、认证头和测试账号约定见 [客户端 API 总览](README.md)。
> **本轮包含**：运营管理员（`is_ops`）、反馈来源、操作日志边界，以及**用户侧称号系统**（§6，所有登录用户都要能用，必须接）。

## 0. 接入前提

- 运营管理员账号由项目所有者私下提供，使用社区账号登录，请求使用 `Authorization: Bearer <token>`。
- iOS 客户端只使用社区账号 token；不要接入任何后台管理口令，后台创建账号和运维操作不由 iOS 客户端实现。

## 1. 登录用户模型增加 `is_ops`

`POST /api/auth/login` 和 `GET /api/me` 的 `user` 现在会返回：

```json
{ "id": 123, "seq": 99, "nickname": "ops-admin", "is_admin": 0, "is_ops": 1, "status": "active" }
```

Swift 模型加字段（字段名是下划线）：

```swift
struct SessionUser: Decodable {
    let id: Int
    let seq: Int?
    let nickname: String
    let isAdmin: Int
    let isOps: Int
    let status: String?

    enum CodingKeys: String, CodingKey {
        case id, seq, nickname, status
        case isAdmin = "is_admin"
        case isOps = "is_ops"
    }
}
```

权限判断不要只依赖 `is_admin`：

```swift
extension SessionUser {
    /// 能进入运营管理界面
    var canManage: Bool { isAdmin == 1 || isOps == 1 }
    /// 只是运营管理员，不是完整管理员
    var isOperatorOnly: Bool { isOps == 1 && isAdmin == 0 }
    /// 完整管理员仍保留原有全部后台能力
    var isFullAdmin: Bool { isAdmin == 1 }
}
```

**不要改掉原来的管理员逻辑**：`is_admin=1` 的账号仍然有全部权限。
运营管理员只开放下面的模块，其余入口隐藏；服务端也会校验，不能只靠隐藏界面。

## 2. 反馈来源必须带上 iOS 标记

### 提交反馈

`POST /api/feedback` 在原有 `body` / `images` 之外增加 `client` 字段：

```json
{ "body": "反馈内容", "client": "ios" }
```

建议所有 iOS 请求也带请求头：

```http
X-Client: ios
```

Swift 例子：

```swift
struct FeedbackRequest: Encodable {
    let body: String
    let client: String = "ios"
}

var req = URLRequest(url: URL(string: "https://teacher-rating-api.pages.dev/api/feedback")!)
req.httpMethod = "POST"
req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization")
req.setValue("ios", forHTTPHeaderField: "X-Client")
req.setValue("application/json", forHTTPHeaderField: "Content-Type")
req.httpBody = try JSONEncoder().encode(FeedbackRequest(body: text))
```

服务端保存 `feedback.source`：

- `ios` / `android` / `web` / `unknown`；
- 优先看 `body.client`、`platform`、`source`；
- 其次看请求头 `X-Client` / `X-Client-Platform` / `X-Platform`；
- 再按 User-Agent 兜底（iPhone/iPad/iPod、CFNetwork/Darwin 归为 `ios`）；
- 老反馈没有来源，归 `unknown`。

**不要在客户端自己按来源过滤**：运营管理员调用 `GET /api/feedback` 时服务端就只返回
`source='ios'` 的反馈；完整管理员账号返回全部。

### 反馈接口

```text
GET    /api/feedback                 运营管理员只看 iOS；完整管理员看全部
GET    /api/feedback?bin=1           回收站，同样按身份过滤
POST   /api/feedback/{id}/reply      body {"body":"回复内容"}
DELETE /api/feedback/{id}            软删除
POST   /api/feedback/{id}/restore    从回收站恢复
```

反馈列表每条会带 `source` 字段；运营管理员不显示发券入口。
所有反馈请求用 Bearer token，不用管理口令。

## 3. 需要打开的运营模块

这些接口后端已经存在，运营管理员账号现在有权限。iOS 端主要是把入口从
`isAdmin` 改为 `isAdmin || isOps`，并控制哪些按钮可见。

### 3.1 投票

```text
POST   /api/ideas              {"title":"标题","options":["选项A","选项B"]}
POST   /api/ideas/{id}/close
DELETE /api/ideas/{id}
```

现有投票页里的「新想法」「截止」「删除」对运营管理员开放。
目前没有修改投票标题/选项的接口。

`GET /api/ideas` 现在返回 `is_ops` 和 `can_manage`；运营管理员调用时 `can_manage=true`，
并且未截止 / 未投票的想法也能看到票数。客户端按钮建议用 `can_manage` 控制。

### 3.2 老师/课程档案（只能修改）

```text
PATCH /api/teachers/{id}                    {"name":"...", "subject":"..."}
POST  /api/teachers/{id}/subjects           {"name":"附加科目"}
DELETE /api/teachers/{id}/subjects/{sid}
PATCH /api/courses/{id}                     {"name":"...", "hours":32, "score_parts":"30%+70%", "majors":"..."}
```

只开放修改，**不要给运营管理员显示删除老师、删除课程、合并重复老师的按钮**；
这些操作仍只有完整管理员能做。老师/课程档案名称或科目校验失败时按返回的
`message` 提示即可。

### 3.3 老师/课程评价和评论（管理他人评价只能删，不能改）

```text
DELETE /api/reviews/{id}
DELETE /api/replies/{id}
DELETE /api/course-reviews/{id}
DELETE /api/course-replies/{id}
```

运营管理员作为普通用户仍可提交 / 修改**自己的**评价（`POST /api/reviews`、`POST /api/course-reviews`），
客户端不要因为 `is_ops=1` 隐藏「写评价 / 修改我的评价」入口。
这里限制的是不能修改**别人的**评价星级 / 正文，也不能修改评论内容；管理入口没有修改他人评价的接口。
管理列表里取消「编辑」按钮，仅保留删除（带二次确认）；删除后列表重新拉取。

### 3.4 数据面板

```text
GET /api/stats/overview
```

只读。运营管理员账号可以调用；返回结构和原来一样，不需要新增字段。

## 4. 生活点评全套管理

运营管理员可以调用普通 `/api/life/*` 和后台 `/api/admin/life/*`；
后台接口使用 Bearer token：

```text
GET  /api/admin/life/places?status=all|approved|hidden|merged&q=&limit=&offset=
GET  /api/admin/life/reviews?status=all|approved|hidden&place_id=
GET  /api/admin/life/reports?status=open|done|all
POST /api/admin/life/place        {"id":1,"action":"hide|restore|delete"}
POST /api/admin/life/review       {"id":1,"action":"hide|restore|delete"}
POST /api/admin/life/image        {"id":1}
POST /api/admin/life/place/merge  {"id":保留档案ID,"absorb_id":被合并档案ID}
POST /api/admin/life/report       {"id":1,"action":"resolve|reopen"}
```

如果 iOS 端目前只有用户侧生活点评页面，而运营管理员要在 App 里做管理，则新增：

- 档案管理列表（隐藏/恢复/删除、单个图片删除、合并）；
- 点评管理列表（隐藏/恢复/删除）；
- 举报列表（处理/重新打开）；
- 数据面板和反馈箱入口。

接口响应、图片对象、分页字段和管理动作语义见
[`life-review.md`](life-review.md)。
普通用户侧生活点评逻辑不需要改。

## 5. 操作日志不需要 iOS 端实现

操作日志只在网页后台的「操作日志」页签里给完整管理员看。运营管理员账号没有权限查看，也没有对应的 iOS 接口；iOS 端不需要接入操作日志页面。

为了能让日志里的来源端显示 `ios`，建议所有运营管理员相关请求都带
`X-Client: ios` 请求头。

## 6. 用户侧称号系统（iOS 必须接入，所有登录用户都能用）

> 称号系统 2.9.0 已上线（网页 / 安卓都有），iOS 端还没有，这一节补上。
> **所有登录用户都能用**（包括 `is_ops=1`、`is_admin=1` 的账号，用他们自己的普通用户身份）；不需要管理口令。
> 下列用户侧接口全部要求 `Authorization: Bearer <token>`（未登录 401）。
> 网页后台的称号管理（管理口令接口）仍只给完整管理员；2.12.0 起 App 内称号管理新增
> `GET /api/staff/titles`、`POST /api/staff/title`（管理员 / 运营管理员 Bearer 可用，支持新增 / 编辑 / 删除），见
> [2.12.0 同步说明](ios-2.12-sync.md) 和 §7。

### 6.1 入口与展示位置

| 位置 | iOS 要做什么 |
|---|---|
| 「我的」页 | 新增「我的称号」入口（与网页 / 安卓一致），进入称号页 |
| 我的称号页 | 顶部「我的兑换券 N 张」+ 称号目录（筛选：全部 / 未拥有 / 已拥有；每行 3 个；未拥有置灰；点称号弹底部操作栏：解锁 / 佩戴 / 卸下） |
| 评价与回复 | `GET /api/teachers/{id}` 和 `GET /api/courses/{id}` 返回的 `reviews[]`、`replies[]` 每条已带 5 个称号字段；在昵称前渲染已佩戴称号徽章（见 §6.4） |
| 贡献榜 | `GET /api/contribution/rank?board=total\|month` 的 `list[]` 每行也带同样 5 个字段；iOS 有榜单页就直接挂上（没有的话可后补，但「我的称号」页必须先做） |
| 消息中心 | `GET /api/notifications` 新增 `src="tk"`（兑换券到账）、`src="ti"`（获得称号）；点按跳到「我的称号」；红点用 `GET /api/badge?since=<上次已读毫秒>` 的 `notif.ticket` + `notif.title`。2.10.0 起还新增 `src="dm"` 管理员私信，见 [2.10.0 同步清单](ios-2.10-sync.md) |
| 生活点评 | 后端目前在生活点评行里**没有**挂称号字段，iOS 暂不显示（要显示的话需先加后端字段） |

**注意同名字段**：`/api/titles` 的 `titles[]` 是称号目录项（名称在 `name`）；评价 / 回复 / 榜单行里的 `title` 是「当前佩戴称号的显示名」（空串 = 没戴称号）。

### 6.2 接口

```text
GET  /api/titles                             称号目录 + 兑换券余额 + 当前佩戴（需登录）
POST /api/titles/{id}/redeem                 用 1 张兑换券兑换（需登录）
POST /api/me/title                           佩戴 / 卸下（需登录）
GET  /api/contribution                       我的贡献分（总榜 + 当前月榜周期）
GET  /api/contribution/rank?board=total|month  贡献榜（带已佩戴称号字段）
GET  /api/notifications                      消息中心（含 src="tk" 兑换券到账）
GET  /api/badge?since=<毫秒>                 红点计数（notif.ticket）
```

#### GET /api/titles

```json
{
  "ok": true,
  "tickets": 2,
  "equipped_title_id": 3,
  "titles": [
    {
      "id": 3, "name": "卷王", "icon": "🔥", "description": "……",
      "mode": "redeem", "board": "", "rank_min": 0, "rank_max": 0,
      "color_from": "#F6AD55", "color_to": "#DD6B20", "text_color": "#FFFFFF",
      "status": "active",
      "owned": true, "equipped": true,
      "acquired_at": 1765600000000, "expires_at": null,
      "can_redeem": false, "price": 1
    }
  ]
}
```

| 字段 | 含义 |
|---|---|
| `tickets` | 当前兑换券余额（流水求和） |
| `equipped_title_id` | 当前佩戴的称号 id；没戴为 `null`（每人同时最多戴 1 个） |
| `mode` | `redeem` 兑换券兑换 / `exclusive` 专属（管理员发放；个人定制也只对收件人可见） / `rank` 贡献榜自动发放与收回 |
| `status` | `active` 正常 / `disabled` 已停用；**已拥有的停用称号仍会出现在列表里** |
| `owned` / `equipped` | 是否拥有 / 是否正在佩戴 |
| `acquired_at` / `expires_at` | 毫秒时间戳；`expires_at` 非空表示限期（月榜称号到期自动清理），客户端显示「有效至 M 月 D 日」 |
| `can_redeem` | 是否可用兑换券解锁（= `mode=redeem` 且 `status=active` 且未拥有） |
| `price` | 固定 `1`（1 张兑换券） |

- 列表只返回 `status=active` 的称号 + 自己已拥有的（含已停用）称号。
- 个人定制称号（`exclusive` 且绑定收件人）**只在收件人自己的列表里出现**，别人的列表没有它，别在 UI 上留空位。
- 未登录返回 401；账号受限返回 403。

#### POST /api/titles/{id}/redeem

无请求体。成功（消耗 1 张券，**解锁后永久拥有，不会自动佩戴**）：

```json
{ "ok": true, "message": "兑换成功", "balance": 1, "title": { "id": 3, "name": "卷王", "...": "..." } }
```

| 失败 | 返回 |
|---|---|
| 没有这个称号 | 404 `not_found` |
| 不可兑换（专属 / 榜单称号） | 400 `not_redeemable`「这个称号不能用兑换券兑换」 |
| 称号已停用 | 400 `title_disabled`「这个称号已经停用了」 |
| 兑换券不足 | 400 `no_tickets`「兑换券不足」 |
| 已拥有 | 409 `already_owned`「你已经拥有这个称号了」 |

#### POST /api/me/title

```json
{ "title_id": 3 }    // 佩戴
{ "title_id": 0 }    // 卸下（传 0 / null / "" 都表示取消佩戴）
```

成功 `{ "ok": true, "title_id": 3, "message": "已佩戴" }` 或 `{ "ok": true, "title_id": null, "message": "已取消佩戴" }`。
未拥有 → 403 `not_owned`；`title_id` 不是非负整数 → 400 `bad_title`。

#### GET /api/contribution

```json
{
  "ok": true,
  "contribution": { "days": 14, "reviews": 6, "adds": 2, "bonus": 3, "votes": 3, "score": 29, "rank": 12 },
  "month": { "month": "2026-12-16", "login_days": 3, "reviews": 1, "adds": 0, "bonus": 0, "votes": 1, "score": 5.5, "rank": 8 }
}
```

- 总榜分 = 加入天数×1 + 有效评价×1.5 + 添加老师 / 课程×1 + 奖励分 + 投票数×1
- 月榜分 = 本周期登录分（每天至多 1 分，最多 15 分）+ 本周期有效评价×1.5 + 本周期新增老师 / 课程×1 + 本周期奖励分 + 本周期投票数×1
- 2.12.0 起 `contribution` / `month` 带 `votes`（投票数）和 `rank`（当前名次，0 表示未上榜）；历史投票按 `idea_votes` 直接统计
- 月榜周期为**每月 16 日 00:00 到次月 16 日 00:00（北京时间）**，`month` 是周期起始日 `YYYY-MM-16`；每月 16 日清零进下一周期
- 贡献榜称号由系统按名次自动发放 / 收回，用户端不能用券兑换

#### GET /api/contribution/rank?board=total|month

返回 `{ ok, board, month, list, updated_at, me }`（`month` 仅 `board=month` 时有值；`me` 是当前用户 id；`updated_at` 是缓存时间）。
每行：`id, nickname, avatar_ver, score` +（总榜 `days/reviews/adds/bonus/votes`；月榜 `login_days/reviews/adds/bonus/votes`）+ 称号字段 `title, title_icon, title_color_from, title_color_to, title_text_color`。榜单按自然日缓存，不是实时；投票后贡献分明细立即 +1，但榜单 / 个人排名在下一次每日缓存刷新时更新。未登录 401。

#### 消息中心与红点

- `GET /api/notifications` 的 `items[]` 新增 `src="tk"`：

```json
{ "src": "tk", "id": 12, "body": "反馈奖励", "created_at": 1765600000000,
  "amount": 2, "ticket_source": "feedback", "ticket_ref": "34" }
```

`body` 是发券理由，`amount` 是张数，`ticket_source` 为 `register`（新用户注册赠送）/ `feedback`（反馈奖励）/ `version`（版本发放）/ `manual`（管理员手动发放）。展示「发给你 N 张兑换券」，点按跳到「我的称号」页。已有的 `t/c/lt/lc/fr/rr` 解析不要改坏。

- 2.12.0 起 `items[]` 还新增 `src="ti"`（获得称号提醒）：

```json
{ "src": "ti", "id": 5, "body": "你获得了称号「xxx」", "created_at": 1765860000000,
  "title_id": 3, "title_name": "xxx", "title_kind": "rank_total" }
```

展示为称号提醒，点按跳到「我的称号」页；`title_kind` 可能为 `rank_total`、`rank_month`、`custom`、`exclusive`。

- `GET /api/badge?since=<毫秒>` 现在额外返回：

```json
{ "ok": true, "feedback": 0, "reports": 0,
  "notif": { "reply": 0, "like": 0, "ticket": 1, "title": 1, "total": 2 } }
```

  沿用现有红点轮询即可，不要另起新的轮询频率；2.12.0 起把 `notif.title` 也计入未读。

### 6.3 我的称号页交互（与网页 / 安卓 2.9.1 起一致）

- 进入先 `GET /api/titles`；未登录先去登录（复用现有登录页与 token 存储）
- 顶部卡片：「🎫 我的兑换券 N 张」+ 说明「新用户注册送 5 张；还可通过反馈建议或管理员发放获得。1 张兑换券解锁 1 个称号」
- 筛选：**全部 / 未拥有 / 已拥有**；三列网格
  - 已拥有：正常渐变 + `icon` + 名称，状态字：佩戴中 / 已拥有 / 已停用
  - 未拥有：灰色 chip（灰渐变，如 `#A0AEC0 → #718096`、字 `#F7FAFC`），状态字：未解锁
- 点称号弹底部操作栏：标题 chip + 状态、`description`（有则显示）、获取方式文案：
  - `exclusive` → 「专属 · 管理员发放」
  - `rank` → 「总榜 / 月榜 · 第 a–b 名」（`rank_min == rank_max` 时显示单个名次）
  - `redeem` → 「兑换券兑换（1 张）」
  - 已拥有且有 `expires_at` → 追加「 · 有效至 M 月 D 日」
- 操作按钮：
  - 已拥有：佩戴中 → 「卸下」；否则 → 「佩戴」；成功后就地刷新（重新 `GET /api/titles`）
  - 未拥有且 `can_redeem`：按钮「解锁（消耗 1 张兑换券）」；`tickets < 1` 时按钮禁用并提示「兑换券不足，还差 1 张」；未拥有时文案追加「 · 当前兑换券 N 张」
  - 点解锁先二次确认：**「用 1 张兑换券解锁「X」？解锁后永久拥有，不会自动佩戴。」** → 成功后关闭操作栏并重新 `GET /api/titles`
  - 未拥有且不能兑换的提示文案：
    - `exclusive`：专属称号由管理员发放给个人，不能用兑换券解锁。
    - `rank`：贡献榜称号按榜单自动发放与收回，不能用兑换券解锁。
    - 已停用：这个称号已停用，暂时不能获得。
- 不要在前端自己算文字颜色或修改拥有状态：一律以接口返回的 `owned / equipped / tickets / equipped_title_id` 为准

### 6.4 称号徽章渲染（评价 / 回复 / 榜单行）

行上的 5 个字段直接渲染，空串 `title` = 未佩戴、不显示徽章：

| 字段 | 用法 |
|---|---|
| `title` | 称号显示名 |
| `title_icon` | emoji 或短字符（可能为 `""`），显示在名字前 |
| `title_color_from` / `title_color_to` | `#RRGGBB`，横向渐变 `linearGradient(from → to)` 做 chip 背景 |
| `title_text_color` | 服务端按渐变平均亮度算好的文字色，直接用作文字颜色 |

头像仍用现有的 `/api/avatar/{id}?v={avatar_ver}`，与本功能无关。

### 6.5 Swift 模型参考（字段名都是下划线）

```swift
struct TitleItem: Decodable {
    let id: Int
    let name: String
    let icon: String?
    let desc: String?
    let mode: String          // redeem / exclusive / rank
    let board: String?
    let rankMin: Int?
    let rankMax: Int?
    let colorFrom: String
    let colorTo: String
    let textColor: String
    let status: String        // active / disabled
    let owned: Bool
    let equipped: Bool
    let acquiredAt: Int?
    let expiresAt: Int?
    let canRedeem: Bool
    let price: Int?

    enum CodingKeys: String, CodingKey {
        case id, name, icon, mode, board, status, owned, equipped, price
        case desc = "description"
        case rankMin = "rank_min"
        case rankMax = "rank_max"
        case colorFrom = "color_from"
        case colorTo = "color_to"
        case textColor = "text_color"
        case acquiredAt = "acquired_at"
        case expiresAt = "expires_at"
        case canRedeem = "can_redeem"
    }
}

struct TitleCenterResponse: Decodable {
    let ok: Bool
    let tickets: Int
    let equippedTitleId: Int?
    let titles: [TitleItem]

    enum CodingKeys: String, CodingKey {
        case ok, tickets, titles
        case equippedTitleId = "equipped_title_id"
    }
}
```

评价 / 回复 / 榜单行：在现有 Review / Reply / RankRow 模型里加可选字段 `title, title_icon, title_color_from, title_color_to, title_text_color`（`Int?` 时间戳字段如 `acquired_at` / `expires_at` 在 Swift 里按毫秒处理）。

### 6.6 权限与边界

- 运营管理员 / 完整管理员**作为普通用户**照常能用称号（兑换、佩戴、看自己的称号）；不要因为 `is_ops=1` 就隐藏「我的称号」
- 网页管理口令的「称号与兑换券」后台（`/api/admin/titles*`、`/api/admin/tickets*`）仍只给完整管理员；运营管理员调用会拒绝
- App 内称号管理走 `/api/staff/titles`、`/api/staff/title`（管理员 / 运营管理员 Bearer 可用，POST 支持新增 / 编辑 / 删除）；iOS 可选接入
- iOS 客户端不接入任何后台管理口令；只使用社区账号 token。

## 7. 客户端不要改动/不要显示的入口

运营管理员账号不应显示或调用：

- 用户与封禁、重置密码、删除账号；
- 网页管理口令的**称号与兑换券后台**（`/api/admin/titles*`、`/api/admin/tickets*`；用户侧「我的称号」不受此限，见 §6；App 内 `/api/staff/titles`、`/api/staff/title` 已在 2.12.0 对运营管理员开放，见 2.12.0 同步说明）；
- 老师/课程举报处理；
- 数据库备份；
- 其他 `/api/admin/*` 管理接口（生活点评 `/api/admin/life/*` 除外）。

完整管理员（`is_admin=1`）继续保留原有全部入口和逻辑。

## 8. 验收清单

1. 完整管理员用 `is_admin` 登录：原有功能不变，反馈箱仍能看到所有来源。
2. 运营管理员登录：登录/`/api/me` 返回 `is_ops=1`，只显示运营允许的模块。
3. 运营管理员提交反馈时带 `client:"ios"`；完整管理员能看到 `source:"ios"`。
4. 运营管理员调用 `/api/feedback`：只收到 iOS 反馈；能回复、删除、看回收站、恢复，
   不能处理非 iOS 反馈。
5. 运营管理员能发布/截止/删除投票，能修改老师/课程档案，能删评价和评论；
   看不到老师/课程删除按钮。
6. 运营管理员打开数据面板成功；运营管理员打开生活点评后台管理动作成功。
7. 运营管理员访问用户管理、网页管理口令的称号 / 券后台、备份时服务端返回 403 或 401；
 2.12.0 起 App 内 `/api/staff/titles`、`/api/staff/title` 对管理员 / 运营管理员开放；2.12.2 起 POST 支持新增 / 编辑 / 删除。
8. 所有运营管理员操作在网页后台「操作日志」中可见，记到具体账号、角色、动作、
   修改前后和来源；运营管理员自己看不到操作日志。
9. 未登录点「我的称号」引导登录；登录后进入称号页，看到「我的兑换券 N 张」和称号列表，
   可按 全部 / 未拥有 / 已拥有 筛选，三列网格，未拥有置灰。
10. 有券账号点击可兑换的未解锁称号：二次确认 → 解锁成功，余额 -1，该称号变已拥有并
    可佩戴；再次兑换返回 409「你已经拥有这个称号了」；券为 0 时按钮禁用并提示
    「兑换券不足，还差 1 张」。
11. 已拥有称号点「佩戴」成功，去老师详情 / 课程详情的评价与回复（或贡献榜）看：
    该用户昵称前出现对应渐变 + 图标称号徽章；点「卸下」后徽章消失。
12. 专属称号 / 贡献榜称号不能兑换，底部显示对应提示文案；已停用称号显示「已停用」。
13. 兑换券到账后消息中心出现 `src="tk"` 的「发给你 N 张兑换券」消息，点按跳到「我的称号」；
    红点 `notif.ticket` 能出现并随已读消失。
14. 运营管理员 / 完整管理员账号在 iOS 上同样能打开并使用「我的称号」；
    网页管理口令的称号 / 券后台仍不可调用。若 iOS 接入 2.12.0 App 称号管理，可按
    [`2.12.0 同步说明`](ios-2.12-sync.md) 使用 `/api/staff/titles`、`/api/staff/title`。
15. 2.12.0：`GET /api/contribution` 返回 `votes` / `rank`，投票后贡献值 +1，`GET /api/contribution/rank` 行内带 `votes`。
16. 2.12.0：获得贡献榜 / 定制 / 手动专属称号后，消息中心出现 `src="ti"`，`notif.title` 红点正确。
17. 2.12.0：运营管理员可以提交 / 修改自己的老师与课程评价；管理他人评价仍只能删除。

## 附：相关文档

- [`客户端 API 总览`](README.md)
- [`生活点评 API`](life-review.md)
- [`API 变更记录`](CHANGELOG.md)
