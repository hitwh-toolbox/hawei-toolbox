# 生活点评 API

> 本文件覆盖生活点评的用户侧接口和运营管理员接口；通用认证与响应约定见 [客户端 API 总览](README.md)。

所有公开接口都走 `/api/life/` 前缀，成功返回 `{ok:true,...}`，失败返回 `{error,message}`。
时间均为毫秒时间戳；登录态用请求头 `Authorization: Bearer <token>`；服务端复用现有
`users / sessions`，不新建账号体系。

## 公开接口

| 用途 | 方法 / 路径 | 登录 | 说明 |
|---|---|---|---|
| 档案列表 | `GET /api/life/places` | 否 | `category? zone? keyword? sort? filter? offset? limit?` |
| 档案详情 | `GET /api/life/places/:id` | 否 | `place, images, my_review, can_edit, can_delete` |
| 评论分页 | `GET /api/life/places/:id/reviews` | 否 | `offset, limit, sort` |
| 上传图片 | `POST /api/life/images` | 是 | `multipart/form-data`：`file`、`purpose=place|review` |
| 新建档案 | `POST /api/life/places` | 是 | `name, category, zone, location, image_ids?` |
| 编辑档案 | `PATCH /api/life/places/:id` | 创建者/管理员 | 仅传变更字段 |
| 删除档案 | `DELETE /api/life/places/:id` | 创建者/管理员 | 有他人点评时创建者不可删 |
| 评分/补评/修改 | `POST /api/life/reviews` | 是 | `place_id, rating?, body?, image_ids?` |
| 删除本人点评 | `DELETE /api/life/reviews/:id` | 作者/管理员 | 返回重新计算后的 avg/count/top_review |
| 点赞/取消 | `PUT /api/life/reviews/:id/like` | 是 | `{liked:true|false}` |
| 收藏/取消 | `PUT /api/life/places/:id/favorite` | 是 | `{favorited:true|false}` |
| 举报 | `POST /api/life/reports` | 是 | `target_type=place|review, target_id, reason` |

### 列表/摘要字段

`place` 摘要：

```json
{
  "id": 1, "name": "炒饭窗口", "category": "学子餐厅", "zone": "校内",
  "location": "校内 · 学子餐厅三楼", "cover": null,
  "avg": null, "count": 0, "my_rating": null, "favorited": false,
  "top_review": null
}
```

- `cover` 是图片对象 `{id,url,thumbnail_url}` 或 `null`；不是 URL 字符串。
- 无评分时 `avg`、`my_rating` 为 `null`；`avg` 保留一位小数。
- `top_review` 只取有文字或图片的有效点评；纯星级点评不会成为热评。
- 列表默认 `limit=20`，最大 50；`has_more` 为布尔值。
- `sort`: `default`（档案 ID 正序）、`new`、`avg`、`count`、`unrated`。
- `filter`: `all`、`favorites`、`mine`；后两者需要登录，未登录返回 401。
- 关键词搜索名称、位置和已发布评论正文。

### 点评字段

```json
{
  "id": 1, "nickname": "昵称", "seq": 12, "rating": 4,
  "body": "文字", "images": [], "likes": 0, "liked": false,
  "updated_at": 1797330870385
}
```

`images` 内元素为 `{id,url,thumbnail_url}`。`thumbnail_url` 目前与 `url` 相同：
后端不生成缩略图，客户端可按自己的缓存策略处理。

## 重要行为

- **重复档案**：同分类、同名称、同位置已存在时，`POST /places` 返回
  `{ok:true,created:false,existing_id,place}`；不会新增重复行。
- **同名不同位置**：允许新建，同时返回
  `warning:"same_name_other_location"` 和 `similar:[{id,location}]`，客户端应提示核对。
- 前 3 个分类（学子餐厅、学苑餐厅、校园小店）的 `zone` 固定为 `校内`；
  餐厅本身和“几楼/几层”不能作为名称。
- 有他人点评后，创建者不能更改分类或删除档案；管理员可处理。
- **评分后立即补评**：5 秒冷却只在首次新建点评时生效；对已存在的本人点评补文字/图片不等待。
- **仅改分**：不刷新 `updated_at`，不重置点赞，也不改变人数。
- 修改文字或图片（含显式清空）会重置该条点评的点赞；显式空字符串/空数组才清空内容。
- 纯星级点评不能点赞（返回 400 `empty_review`）。
- 图片上传：单张最大 500 KB，只收 JPG/PNG/WebP，按文件头校验；未绑定图片 24 小时后清理。
  每条档案/点评最多 3 张；第 4 张在保存点评/档案时返回 400 `too_many_images`。
- 图片访问：根据绑定内容状态校验；隐藏/删除的档案或点评，其图片访问返回 404。
- 举报/管理：`life_reports` 独立于老师/课程举报。

## 运营管理员接口（Bearer）

运营管理员（`is_ops=1`）和完整管理员可以使用 `Authorization: Bearer <token>` 调用下面这组接口。iOS 客户端不接入后台管理口令。
接口统一在 `/api/admin/life/` 下：

| 方法 / 路径 | 用途 |
|---|---|
| `GET /api/admin/life/places?status=all|approved|hidden|merged&q=` | 档案管理列表 |
| `GET /api/admin/life/reviews?status=all|approved|hidden&place_id=` | 点评管理列表 |
| `GET /api/admin/life/reports?status=open|done|all` | 举报列表 |
| `POST /api/admin/life/place` | `{id,action:'hide'|'restore'|'delete'}` |
| `POST /api/admin/life/review` | `{id,action:'hide'|'restore'|'delete'}` |
| `POST /api/admin/life/image` | `{id}`，删除单张违规图片 |
| `POST /api/admin/life/place/merge` | `{id:保留档案, absorb_id:被合并档案}`，两档合计图片不能超过 3 张；同一用户两边都评过时返回冲突 |
| `POST /api/admin/life/report` | `{id,action:'resolve'|'reopen'}` |

## 实现参考

后端实现和数据结构见公开源码 [`backend/worker.js`](../../backend/worker.js) 与 [`backend/schema.sql`](../../backend/schema.sql)。客户端只需遵循上面的接口和字段约定。
