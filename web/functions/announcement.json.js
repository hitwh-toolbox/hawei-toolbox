// 动态公告：管理员从 App 发出的公告优先；没有或后端失败时回落到静态 announcement.json。
export async function onRequest(context) {
  if (context.request.method !== 'GET') return context.next();
  try {
    const r = await fetch('https://teacher-rating-api.pages.dev/api/announcement', {
      headers: { accept: 'application/json' },
    });
    if (r.ok) {
      const a = await r.json();
      if (a && a.managed) {
        return new Response(JSON.stringify({
          enabled: a.enabled === true || a.enabled === 1,
          id: String(a.id || ''),
          title: String(a.title || '公告'),
          body: String(a.body || ''),
          updated_at: Number(a.updated_at || 0),
        }), {
          headers: {
            'content-type': 'application/json; charset=utf-8',
            'cache-control': 'no-cache',
          },
        });
      }
    }
  } catch (e) {
    // 后端或 D1 不可用时，保留静态公告兜底。
  }
  return context.next();
}
