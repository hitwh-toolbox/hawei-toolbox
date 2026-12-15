# 网页端

网页端是纯静态 HTML/CSS/JavaScript 站点，不需要构建工具。

## 页面

| 文件 | 说明 |
|---|---|
| `index.html` | 首页 |
| `lab.html` | 大物实验计算页 |
| `rate.html` | 教师/课程评价 |
| `course.html` | 课程评价 |
| `admin.html` | 管理后台 |
| `download.html` | 下载页 |

`lab-sw.js` 是实验页使用的 service worker；`manifest.webmanifest` 是 PWA 配置；`_headers` 是 Cloudflare Pages 的响应头配置。

## 本地预览

```bash
python -m http.server 8000 --directory web
```

本站的后端接口地址写在页面脚本中。自行部署时，请按你的环境修改 API 基地址。

## 不包含的资源

`books/` 下的教材/课程 PDF、黑板照片、实验数据照片和第三方软件截图因版权原因不在此仓库中；`images/` 仅保留站点图标 `icon192.png` 与 `icon512.png`。涉及这些文件的链接在自行部署时可能不可用。

`libs/` 中的第三方脚本保留其原始许可证；详见根目录 [`NOTICE`](../NOTICE)。
