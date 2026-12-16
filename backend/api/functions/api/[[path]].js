/**
 * 哈威工具箱 · Cloudflare Worker 后端（单文件，零依赖）
 *
 * 现在是「昵称 + 密码」注册，注册完直接可用（status=active），不发验证码、
 * 不需要管理员审核；发信相关变量只在管理员想用邮件通知时才需要。
 *
 * 绑定 / 变量（控制台 → Settings → Variables and Secrets）：
 *   DB            D1 数据库绑定        必填
 *   ADMIN_TOKEN   管理员口令           必填（随便一长串随机字符）
 *   SID_PEPPER    昵称哈希盐           必填（32 字节随机 base64；换掉等于所有人登录不上）
 *   ENC_KEY       加密密钥             必填（必须 32 字节 base64；换掉老数据解不开）
 *   ALLOW_ORIGIN  允许的站点           选填，默认 *；填 https://jumaoqaq.pages.dev
 *   SID_FROM_EMAIL 遗留变量           现在不参与注册校验，填不填都行
 *   MAIL_PROVIDER 发信通道            选填，brevo / resend；不配就不发信
 *   MAIL_API_KEY  发信密钥            选填（也认老的 BREVO_API_KEY）
 *   MAIL_FROM     发件邮箱            选填，配了发信才需要
 *   MAIL_FROM_NAME 发件人名称          选填
 *   DEV_MODE      设为 1 时错误信息带调试细节（仅本地测试用，别在生产开）
 *
 * 说明：AUTO_APPROVE 已经不看了——注册即 active 是硬编码的行为。
 */

const PBKDF2_ITER = 50000;
const SESSION_TTL_MS = 30 * 24 * 3600 * 1000;
const CODE_TTL_MS = 10 * 60 * 1000;
const EMAIL_RE = /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/;
const SID_RE = /^[A-Za-z0-9]{4,20}$/;

// 课程重名的固定提示（需求卡 2 · 决定 #2，文案不要改）
const COURSE_DUP_MSG =
  '已有同名课程；若确实是不同专业的两门同名课，请把专业写进课程名，例如「大学物理（机械）」';

const enc = new TextEncoder();
const dec = new TextDecoder();

/* ------------------------------- 入口 ------------------------------- */

const handler = {
  async fetch(request, env) {
    if (request.method === 'OPTIONS') {
      return withCors(request, env, new Response(null, { status: 204 }));
    }
    const missing = ['DB', 'SID_PEPPER', 'ENC_KEY', 'ADMIN_TOKEN'].filter((k) => !env[k]);
    // 健康检查必须放在配置检查前面：刚部署、还没配变量时也要能测连通性
    if (new URL(request.url).pathname.replace(/\/+$/, '') === '/api/health') {
      return withCors(request, env, json({ ok: true, configured: missing.length === 0, missing, time: Date.now() }));
    }
    if (missing.length) {
      return json({ error: 'not_configured', message: '还差这些变量没配：' + missing.join(', ') }, 500);
    }
    let res;
    try {
      res = await route(request, env);
    } catch (err) {
      if (err instanceof HttpError) {
        res = json({ error: err.code, message: err.message }, err.status);
      } else {
        console.error('unhandled:', err && err.stack ? err.stack : err);
        res = json({ error: 'server_error', message: '服务器开小差了，请稍后再试' }, 500);
      }
    }
    return withCors(request, env, res);
  },
};

async function route(req, env) {
  const url = new URL(req.url);
  const p = url.pathname.replace(/\/+$/, '') || '/';
  const m = req.method;

  // 读放大补丁：每个 isolate 首次请求补一次索引（flag 记着，之后零开销）
  await ensureIndexes(env);
  // 运营管理员 / 反馈来源 / 操作日志字段，首次请求懒补，避免老库漏迁移直接 500
  await ensureOpsSchema(env);
// 每月 16 日自动结算上一周期月榜称号；正常情况每个 isolate 每周期只查一次
  await maybeSettleMonthlyTitles(env);

  if (p === '/api/config' && m === 'GET') return publicConfig(env);
  if (p === '/api/announcement' && m === 'GET') return publicAnnouncement(env);

  // 雨课堂题图代理：App 直连雨课堂 CDN 在部分运营商网络下会整批卡死，
  // 走 CF 边缘中转（路径干净 + edge 缓存，题图是静态资源）
  if (p === '/api/imgproxy' && m === 'GET') return imgProxy(url);

  if (p === '/api/auth/send-code' && m === 'POST') return sendCode(req, env);
  if (p === '/api/auth/register' && m === 'POST') return register(req, env);
  if (p === '/api/auth/login' && m === 'POST') return login(req, env);
  if (p === '/api/auth/logout' && m === 'POST') return logout(req, env);
  if (p === '/api/me' && m === 'GET') return me(req, env);

  if (p === '/api/contribution' && m === 'GET') return myContribution(req, env);
  if (p === '/api/contribution/rank' && m === 'GET') return contributionRank(req, env);
  if (p === '/api/bonus' && m === 'POST') return giveBonus(req, env);
if (p === '/api/titles' && m === 'GET') return listTitles(req, env);
let titleHit = p.match(/^\/api\/titles\/(\d+)\/redeem$/);
if (titleHit && m === 'POST') return redeemTitle(req, env, Number(titleHit[1]));
if (p === '/api/staff/titles' && m === 'GET') return staffListTitles(req, env);
if (p === '/api/staff/title' && m === 'POST') return staffSaveTitle(req, env);
if (p === '/api/staff/announcement' && m === 'POST') return saveAnnouncement(req, env);

  if (p === '/api/teachers/duplicates' && m === 'GET') return teacherDuplicates(req, env);
  if (p === '/api/teachers' && m === 'GET') return listTeachers(req, env, url.searchParams.get('sort'), url.searchParams.get('dir'));
  if (p === '/api/teachers' && m === 'POST') return createTeacher(req, env);

  let hit = p.match(/^\/api\/teachers\/(\d+)$/);
  if (hit && m === 'GET') return teacherDetail(req, env, Number(hit[1]), url.searchParams.get('sort'));
  if (hit && m === 'PATCH') return updateTeacher(req, env, Number(hit[1]));
  if (hit && m === 'DELETE') return deleteTeacher(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/teachers\/(\d+)\/merge$/);
  if (hit && m === 'POST') return mergeTeacher(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/teachers\/(\d+)\/subjects$/);
  if (hit && m === 'POST') return addTeacherSubject(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/teachers\/(\d+)\/subjects\/(\d+)$/);
  if (hit && m === 'DELETE') return removeTeacherSubject(req, env, Number(hit[1]), Number(hit[2]));

  // 反馈图片：随机 key 直接出图，不经过登录（key 不可枚举，拿到链接才能看）
  hit = p.match(/^\/api\/feedback\/image\/([a-f0-9]{16,64})$/);
  if (hit && m === 'GET') return feedbackImage(env, hit[1]);

  if (p === '/api/feedback' && m === 'POST') return createFeedback(req, env);
  if (p === '/api/feedback' && m === 'GET') return listFeedback(req, env, url.searchParams.get('bin') === '1');
  hit = p.match(/^\/api\/feedback\/(\d+)\/tickets$/);
  if (hit && m === 'POST') return grantFeedbackTickets(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/feedback\/(\d+)\/reply$/);
  if (hit && m === 'POST') return replyFeedback(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/feedback\/(\d+)\/restore$/);
  if (hit && m === 'POST') return restoreFeedback(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/feedback\/(\d+)$/);
  if (hit && m === 'DELETE') return deleteFeedback(req, env, Number(hit[1]));

  if (p === '/api/auth/admin-bootstrap' && m === 'POST') return adminBootstrap(req, env);
  if (p === '/api/auth/ops-bootstrap' && m === 'POST') return opsBootstrap(req, env);

  // ---- 课程评价（与老师评价并存，各自独立的表与接口）----
  if (p === '/api/courses' && m === 'GET') return listCourses(req, env, url.searchParams.get('sort'), url.searchParams.get('dir'));
  if (p === '/api/courses' && m === 'POST') return createCourse(req, env);
  if (p === '/api/courses/import' && m === 'POST') return importCourses(req, env);
  hit = p.match(/^\/api\/courses\/(\d+)$/);
  if (hit && m === 'GET') return courseDetail(req, env, Number(hit[1]), url.searchParams.get('sort'));
  if (hit && m === 'PATCH') return updateCourse(req, env, Number(hit[1]));
  if (hit && m === 'DELETE') return deleteCourse(req, env, Number(hit[1]));

  if (p === '/api/course-reviews' && m === 'POST') return saveCourseReview(req, env);
  hit = p.match(/^\/api\/course-reviews\/(\d+)$/);
  if (hit && m === 'DELETE') return removeCourseReview(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/course-reviews\/(\d+)\/like$/);
  if (hit && m === 'POST') return toggleLike(req, env, 'c', Number(hit[1]));

  if (p === '/api/course-replies' && m === 'POST') return createCourseReply(req, env);
  hit = p.match(/^\/api\/course-replies\/(\d+)$/);
  if (hit && m === 'DELETE') return removeCourseReply(req, env, Number(hit[1]));

  if (p === '/api/reviews' && m === 'POST') return saveReview(req, env);
  hit = p.match(/^\/api\/reviews\/(\d+)$/);
  if (hit && m === 'DELETE') return removeReview(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/reviews\/(\d+)\/like$/);
  if (hit && m === 'POST') return toggleLike(req, env, 't', Number(hit[1]));

  if (p === '/api/replies' && m === 'POST') return createReply(req, env);
  hit = p.match(/^\/api\/replies\/(\d+)$/);
  if (hit && m === 'DELETE') return removeReply(req, env, Number(hit[1]));

  if (p === '/api/notifications' && m === 'GET') return listNotifications(req, env);
  if (p === '/api/notifications' && m === 'DELETE') return clearNotifications(req, env);
  if (p === '/api/messages' && m === 'GET') return listUserMessages(req, env);
  if (p === '/api/messages' && m === 'POST') return replyUserMessage(req, env);
  if (p === '/api/badge' && m === 'GET') return badgeCounts(req, env);

  // 首页两卡数字（2.4.5）：只跑两条 COUNT，不再拉全量列表 + 聚合子查询
  if (p === '/api/counts' && m === 'GET') return siteCounts(req, env);

  // ---- 想法投票（2.8.13，首页「大家来投票」）----
  if (p === '/api/ideas' && m === 'GET') return listIdeas(req, env);
  if (p === '/api/ideas' && m === 'POST') return createIdea(req, env);
  hit = p.match(/^\/api\/idea\/image\/([a-f0-9]{16,64})$/);
  if (hit && m === 'GET') return ideaImage(env, hit[1]);
  hit = p.match(/^\/api\/staff\/ideas\/(\d+)\/voters$/);
  if (hit && m === 'GET') return ideaVoters(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/ideas\/(\d+)\/vote$/);
  if (hit && m === 'POST') return voteIdea(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/ideas\/(\d+)\/close$/);
  if (hit && m === 'POST') return closeIdea(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/ideas\/(\d+)$/);
  if (hit && m === 'DELETE') return deleteIdea(req, env, Number(hit[1]));

  // ---- 生活点评（需求卡 3）----
  if (p === '/api/life/places' && m === 'GET') return lifeListPlaces(req, env, url);
  if (p === '/api/life/places' && m === 'POST') return lifeCreatePlace(req, env);
  hit = p.match(/^\/api\/life\/places\/(\d+)$/);
  if (hit && m === 'GET') return lifePlaceDetail(req, env, Number(hit[1]));
  if (hit && m === 'PATCH') return lifeUpdatePlace(req, env, Number(hit[1]));
  if (hit && m === 'DELETE') return lifeDeletePlace(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/life\/places\/(\d+)\/reviews$/);
  if (hit && m === 'GET') return lifeListReviews(req, env, Number(hit[1]), url.searchParams);
  if (p === '/api/life/reviews' && m === 'POST') return lifeSaveReview(req, env);
  hit = p.match(/^\/api\/life\/reviews\/(\d+)$/);
  if (hit && m === 'DELETE') return lifeDeleteReview(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/life\/reviews\/(\d+)\/like$/);
  if (hit && m === 'PUT') return lifeLikeReview(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/life\/places\/(\d+)\/favorite$/);
  if (hit && m === 'PUT') return lifeFavoritePlace(req, env, Number(hit[1]));
  if (p === '/api/life/images' && m === 'POST') return lifeUploadImage(req, env);
  hit = p.match(/^\/api\/life\/image\/([a-f0-9]{16,64})$/);
  if (hit && m === 'GET') return lifeImage(req, env, hit[1]);
  if (p === '/api/life/reports' && m === 'POST') return lifeCreateReport(req, env);

  if (p === '/api/me/password' && m === 'POST') return changePassword(req, env);
  if (p === '/api/me/profile' && m === 'POST') return updateProfile(req, env);
  if (p === '/api/me/title' && m === 'POST') return setEquippedTitle(req, env);
  if (p === '/api/me/avatar' && m === 'POST') return setAvatar(req, env);
  if (p === '/api/me/avatar' && m === 'DELETE') return clearAvatar(req, env);
  hit = p.match(/^\/api\/avatar\/(\d+)$/);
  if (hit && m === 'GET') return getAvatar(req, env, Number(hit[1]));

  // ---- 使用统计（App 启动上报 + 管理员看板，交接文档 6.7）----
  if (p === '/api/stats/ping' && m === 'POST') return statsPing(req, env);
  if (p === '/api/stats/overview' && m === 'GET') return statsOverview(req, env);

  // ---- 用户数据同步（网页↔安卓，交接文档 6.3）----
  if (p === '/api/data' && m === 'GET') return dataPull(req, env, url.searchParams.get('since'));
  if (p === '/api/data' && m === 'PUT') return dataPush(req, env);

  if (p === '/api/users' && m === 'GET') return listMembers(req, env);
  hit = p.match(/^\/api\/users\/(\d+)\/messages$/);
  if (hit && (m === 'GET' || m === 'POST')) return sessionAdminMessage(req, env, Number(hit[1]), m);
  hit = p.match(/^\/api\/users\/(\d+)\/password$/);
  if (hit && m === 'POST') return resetPassword(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/users\/(\d+)$/);
  if (hit && m === 'DELETE') return deleteMember(req, env, Number(hit[1]));

  if (p === '/api/reports' && m === 'GET') return listReports(req, env, url.searchParams.get('bin') === '1');
  hit = p.match(/^\/api\/reports\/(\d+)\/reply$/);
  if (hit && m === 'POST') return replyReport(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/reports\/(\d+)\/restore$/);
  if (hit && m === 'POST') return restoreReport(req, env, Number(hit[1]));
  hit = p.match(/^\/api\/reports\/(\d+)$/);
  if (hit && m === 'DELETE') return deleteReport(req, env, Number(hit[1]));

  if (p === '/api/reports' && m === 'POST') return createReport(req, env);

  if (p.startsWith('/api/admin/')) return adminRoute(req, env, p, m);

  throw new HttpError(404, 'not_found', '接口不存在');
}

/* ------------------------------ 注册登录 ----------------------------- */

async function sendCode(req, env) {
  throw new HttpError(400, 'email_disabled', '已经关闭邮箱验证，直接注册就行');
  // eslint-disable-next-line no-unreachable
  const b = await body(req);
  const email = String(b.email || '').trim().toLowerCase();
  const sid = String(b.sid || '').trim();
  if (!EMAIL_RE.test(email)) throw new HttpError(400, 'bad_email', '邮箱格式不对');
  if (!SID_RE.test(sid)) throw new HttpError(400, 'bad_sid', '学号格式不对（4-20 位字母或数字）');

  if (env.SID_FROM_EMAIL === '1' && email.split('@')[0] !== sid) {
    throw new HttpError(400, 'sid_email_mismatch', '学号要和自己学校邮箱的前缀一致，例如 2023123456@xxx.edu.cn');
  }

  const ip = clientIp(req);
  await limit(env, 'code:ip:' + ip, 5, 3600);
  await limit(env, 'code:mail:' + email, 1, 60);

  const sidHash = await hmacHex(sid, env.SID_PEPPER);
  const emailHash = await hmacHex(email, env.SID_PEPPER);

  if (await env.DB.prepare('SELECT 1 FROM users WHERE sid_hash=?').bind(sidHash).first()) {
    throw new HttpError(409, 'sid_taken', '这个学号已经注册过了，直接登录吧');
  }
  if (await env.DB.prepare('SELECT 1 FROM users WHERE email_hash=?').bind(emailHash).first()) {
    throw new HttpError(409, 'email_taken', '这个邮箱已经注册过了，直接登录吧');
  }

  const code = randomDigits(6);
  const now = Date.now();
  await env.DB.prepare('UPDATE email_codes SET used=1 WHERE email_hash=? AND used=0').bind(emailHash).run();
  await env.DB.prepare(
    'INSERT INTO email_codes (email_hash, code_hash, expires_at, tries, used, created_at) VALUES (?,?,?,0,0,?)'
  ).bind(emailHash, await sha256hex(code + ':' + emailHash), now + CODE_TTL_MS, now).run();

  await sendMail(
    env,
    email,
    '老师评价 · 注册验证码',
    '<div style="font:15px/1.8 system-ui,sans-serif;color:#2d3748">' +
      '你的验证码是 <b style="font-size:22px;letter-spacing:4px;color:#2b6cb0">' + code + '</b><br>' +
      '10 分钟内有效。如果不是你本人操作，忽略这封邮件即可。</div>'
  );

  return json(env.DEV_MODE === '1' ? { ok: true, dev_code: code } : { ok: true });
}

async function register(req, env) {
  const b = await body(req);
  const nickname = cleanNickname(b.nickname);
  const password = String(b.password || '');

  if (password.length < 8) throw new HttpError(400, 'weak_password', '密码至少 8 位');

  await limit(env, 'reg:ip:' + clientIp(req), 5, 3600);

  const sidHash = await hmacHex('nick:' + nickname, env.SID_PEPPER);
  if (await env.DB.prepare('SELECT 1 FROM users WHERE sid_hash=?').bind(sidHash).first()) {
    throw new HttpError(409, 'sid_taken', '这个昵称已经被用了，换一个');
  }

  const salt = randomB64(16);
  const pwHash = await pbkdf2(password, salt);
  const seqRow = await env.DB.prepare('SELECT COALESCE(MAX(seq),0)+1 AS n FROM users').first();
  const seq = seqRow && seqRow.n ? seqRow.n : 1;

  let userId;
  try {
    const r = await env.DB.prepare(
      'INSERT INTO users (sid_hash, sid_tail, email_hash, email_enc, nickname, realname_enc, pw_hash, pw_salt, status, is_admin, seq, created_at) ' +
        'VALUES (?,?,?,?,?,?,?,?,?,?,?,?)'
    ).bind(
      sidHash,
      nickname.slice(-2),
      'na:' + sidHash,
      '',
      nickname,
      null,
      pwHash,
      salt,
      'active',
      0,
      seq,
      Date.now()
    ).run();
    userId = r.meta.last_row_id;
  } catch (e) {
    const msg = String((e && e.message) || e);
    if (/UNIQUE/i.test(msg)) throw new HttpError(409, 'taken', '这个昵称已经被用了');
    throw e;
  }

  await ensureTitleTables(env);
  await env.DB.prepare(
    'INSERT OR IGNORE INTO ticket_ledger ' +
      '(user_id,delta,reason,source,source_ref,operator_id,op_key,created_at) ' +
      'VALUES (?,?,?,?,?,?,?,?)'
  ).bind(
    userId,
    5,
    '新用户注册赠送',
    'register',
    String(userId),
    null,
    'register:' + userId,
    Date.now()
  ).run();

  const token = await newSession(env, userId);
  await audit(env, 'user:' + userId, 'register', 'users', String(userId));
  return json({ ok: true, token, user: { id: userId, seq, nickname, is_admin: 0, is_ops: 0, status: 'active' } });
}

function publicConfig() {
  return json({ ok: true, mode: 'open' });
}

async function login(req, env) {
  const b = await body(req);
  const name = String(b.nickname || b.sid || '').trim();
  const password = String(b.password || '');
  if (!name || !password) throw new HttpError(400, 'bad_input', '请填写昵称和密码');

  const sidHash = await hmacHex('nick:' + name, env.SID_PEPPER);
  await limit(env, 'login:ip:' + clientIp(req), 30, 900);
  await limit(env, 'login:sid:' + sidHash.slice(0, 16), 10, 900);

  const u = await env.DB.prepare('SELECT * FROM users WHERE sid_hash=?').bind(sidHash).first();
  if (!u) throw new HttpError(401, 'bad_login', '昵称或密码不对');
  const okPw = (await pbkdf2(password, u.pw_salt)) === u.pw_hash;
  if (!okPw) throw new HttpError(401, 'bad_login', '昵称或密码不对');

  let status = u.status;
  if (status === 'banned') {
    if (u.ban_until && u.ban_until <= Date.now()) {
      await env.DB.prepare("UPDATE users SET status='active', ban_until=NULL, ban_reason=NULL WHERE id=?").bind(u.id).run();
      status = 'active';
    } else {
      const when = u.ban_until ? new Date(u.ban_until).toLocaleString('zh-CN') : '永久';
      throw new HttpError(403, 'banned', '你的账号已被限制（' + when + '）' + (u.ban_reason ? '：' + u.ban_reason : ''));
    }
  }

  const token = await newSession(env, u.id);
  return json({ ok: true, token, user: { id: u.id, seq: u.seq, nickname: u.nickname, is_admin: u.is_admin || 0, is_ops: u.is_ops || 0, status } });
}

async function logout(req, env) {
  const token = bearer(req);
  if (token) await env.DB.prepare('DELETE FROM sessions WHERE token_hash=?').bind(await sha256hex(token)).run();
  return json({ ok: true });
}

async function me(req, env) {
  // 2.5.0：和其它用户接口统一用 requireActive——被封禁的账号不该还能拉自己的数据，
  // 也让「未登录 401 / 账号受限 403」这套语义保持一致。
  const u = await requireActive(req, env);
  await ensureAvatarTable(env);
  const av = await env.DB.prepare('SELECT ver FROM avatars WHERE user_id=?').bind(u.id).first();
  const [mine, mineCourses] = await Promise.all([
    env.DB.prepare(
      'SELECT r.id, r.teacher_id, r.body, r.rating, r.status, r.created_at, r.updated_at, t.name AS teacher_name ' +
        'FROM reviews r JOIN teachers t ON t.id=r.teacher_id WHERE r.user_id=? ORDER BY r.updated_at DESC'
    ).bind(u.id).all(),
    // 2.5.0：我的评价要分老师/课程两栏，课程这边一并返回
    env.DB.prepare(
      'SELECT r.id, r.course_id, r.body, r.rating, r.status, r.created_at, r.updated_at, c.name AS course_name ' +
        'FROM course_reviews r JOIN courses c ON c.id=r.course_id WHERE r.user_id=? ORDER BY r.updated_at DESC'
    ).bind(u.id).all(),
  ]);
  const user = {
    id: u.id,
    seq: u.seq,
    nickname: u.nickname,
    is_admin: u.is_admin || 0,
    is_ops: u.is_ops || 0,
    status: statusOf(u),
    avatar_ver: (av && av.ver) || 0,
  };
  // 当前佩戴称号：让「我的」姓名后面可以直接显示，不必再单独拉 /api/titles。
  await attachTitles(env, [user], 'id');
  return json({
    ok: true,
    user,
    reviews: mine.results || [],
    course_reviews: mineCourses.results || [],
  });
}

/* ------------------------------ 头像（2.5.9） ---------------------------- */

// 头像单独放 avatars 表，不去 ALTER users：线上 D1 不用手进控制台迁移，
// 第一次用到时 CREATE TABLE IF NOT EXISTS 自己长出来（和 usage_days 一个思路）。
// 列表里只带 avatar_ver，图走 /api/avatar/<id>?v=<ver>，带 immutable 缓存。
let avatarReady = false;
async function ensureAvatarTable(env) {
  if (avatarReady) return;
  await env.DB.prepare(
    'CREATE TABLE IF NOT EXISTS avatars (' +
      'user_id INTEGER PRIMARY KEY, data TEXT NOT NULL, mime TEXT NOT NULL, ' +
      'ver INTEGER NOT NULL, updated_at INTEGER NOT NULL)'
  ).run();
  avatarReady = true;
}

const AVATAR_MIME = { 'image/jpeg': 1, 'image/png': 1, 'image/webp': 1 };
const AVATAR_MAX_CHARS = 200000; // base64 长度上限，约 150 KB 原图

async function setAvatar(req, env) {
  const u = await requireActive(req, env);
  await ensureAvatarTable(env);
  const b = await body(req);
  let raw = String(b.data || '').trim();
  let mime = String(b.mime || 'image/jpeg').toLowerCase();
  const hit = raw.match(/^data:(image\/[a-z+]+);base64,/i);
  if (hit) {
    mime = hit[1].toLowerCase();
    raw = raw.slice(hit[0].length);
  }
  raw = raw.replace(/[\r\n]/g, '');
  if (!raw) throw new HttpError(400, 'bad_data', '没收到图片');
  if (raw.length > AVATAR_MAX_CHARS) throw new HttpError(413, 'too_large', '图片太大了，换张小一点的');
  if (!/^[A-Za-z0-9+/=]+$/.test(raw)) throw new HttpError(400, 'bad_data', '图片数据不对');
  if (!AVATAR_MIME[mime]) mime = 'image/jpeg';
  await limit(env, 'avatar:' + u.id, 20, 3600);
  const ver = Date.now();
  await env.DB.prepare(
    'INSERT INTO avatars (user_id, data, mime, ver, updated_at) VALUES (?,?,?,?,?) ' +
      'ON CONFLICT(user_id) DO UPDATE SET data=?, mime=?, ver=?, updated_at=?'
  )
    .bind(u.id, raw, mime, ver, ver, raw, mime, ver, ver)
    .run();
  return json({ ok: true, ver });
}

async function clearAvatar(req, env) {
  const u = await requireActive(req, env);
  await ensureAvatarTable(env);
  await env.DB.prepare('DELETE FROM avatars WHERE user_id=?').bind(u.id).run();
  return json({ ok: true });
}

async function getAvatar(req, env, uid) {
  await ensureAvatarTable(env);
  const row = await env.DB.prepare('SELECT data, mime, ver FROM avatars WHERE user_id=?')
    .bind(uid)
    .first();
  if (!row) return new Response(null, { status: 404, headers: { 'cache-control': 'public, max-age=60' } });
  const asked = new URL(req.url).searchParams.get('v');
  const etag = '"' + row.ver + '"';
  const headers = {
    'content-type': row.mime || 'image/jpeg',
    etag,
    // 前端按 ver 取图：ver 对得上就是永不变化的地址，可以放心长缓存
    'cache-control':
      asked === String(row.ver) ? 'public, max-age=31536000, immutable' : 'public, max-age=60',
  };
  if (req.headers.get('if-none-match') === etag) return new Response(null, { status: 304, headers });
  const bin = atob(row.data);
  const bytes = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
  return new Response(bytes, { status: 200, headers });
}

/* ------------------------------ 贡献值（2.3.1） ---------------------------- */

// 贡献值 = 加入天数×1 + 发评价×1.5 + 添加老师/课程×1。
// 排行榜每天更新一次：结果缓存进 contribution_rank 缓存表，距上次计算
// 超过 24h 才重算（用户要求不用实时刷新）。
let contribReady = false;
async function ensureContributionTables(env) {
  if (contribReady) return;
  await env.DB.batch([
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS contribution_rank (' +
        'slot TEXT PRIMARY KEY, computed_at INTEGER NOT NULL, payload TEXT NOT NULL)'
    ),
    // 反馈/举报奖励分流水：UNIQUE(kind, ref_id) 保证一条记录只加一次分
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS bonus_log (' +
        'id INTEGER PRIMARY KEY AUTOINCREMENT, user_id INTEGER NOT NULL, ' +
        'kind TEXT NOT NULL, ref_id INTEGER NOT NULL, points REAL NOT NULL, ' +
        'created_at INTEGER NOT NULL, UNIQUE(kind, ref_id))'
    ),
  ]);
  // 老库补列：feedback/reports 标记是否已加过分（列已存在时 ALTER 会抛错，吞掉）
  for (const t of ['feedback', 'reports']) {
    try {
      await env.DB.prepare('ALTER TABLE ' + t + ' ADD COLUMN scored INTEGER DEFAULT 0').run();
    } catch (e) { /* 列已存在 */ }
  }
  contribReady = true;
}

/* ------------------------------ 称号 / 兑换券 ---------------------------- */

let titleReady = false;
async function ensureTitleTables(env) {
  if (titleReady) return;
  await env.DB.batch([
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS titles (
         id INTEGER PRIMARY KEY AUTOINCREMENT,
         name TEXT NOT NULL,
         icon TEXT NOT NULL DEFAULT '',
         description TEXT NOT NULL DEFAULT '',
         mode TEXT NOT NULL DEFAULT 'redeem',
         board TEXT,
         rank_min INTEGER,
         rank_max INTEGER,
         color_from TEXT NOT NULL DEFAULT '#2B6CB0',
         color_to TEXT NOT NULL DEFAULT '#1A4E86',
         status TEXT NOT NULL DEFAULT 'active',
         owner_id INTEGER,
         created_by INTEGER,
         created_at INTEGER NOT NULL,
         updated_at INTEGER NOT NULL
       )`
    ),
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS user_titles (
         user_id INTEGER NOT NULL,
         title_id INTEGER NOT NULL,
         acquired_at INTEGER NOT NULL,
         source TEXT NOT NULL DEFAULT '',
         source_ref TEXT NOT NULL DEFAULT '',
         expires_at INTEGER,
         PRIMARY KEY (user_id, title_id)
       )`
    ),
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS user_equipped_title (
         user_id INTEGER PRIMARY KEY,
         title_id INTEGER NOT NULL,
         updated_at INTEGER NOT NULL
       )`
    ),
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS ticket_ledger (
         id INTEGER PRIMARY KEY AUTOINCREMENT,
         user_id INTEGER NOT NULL,
         delta INTEGER NOT NULL,
         reason TEXT NOT NULL DEFAULT '',
         source TEXT NOT NULL DEFAULT '',
         source_ref TEXT NOT NULL DEFAULT '',
         operator_id INTEGER,
         op_key TEXT,
         created_at INTEGER NOT NULL
       )`
    ),
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS title_settlements (
        scope TEXT PRIMARY KEY,
        settled_at INTEGER NOT NULL,
        payload TEXT
      )`
    ),
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS title_notices (
        id INTEGER PRIMARY KEY AUTOINCREMENT,
        user_id INTEGER NOT NULL,
        title_id INTEGER NOT NULL,
        title_name TEXT NOT NULL DEFAULT '',
        kind TEXT NOT NULL DEFAULT '',
        source_ref TEXT NOT NULL DEFAULT '',
        created_at INTEGER NOT NULL
      )`
    ),
  ]);
  // 早期本地预览库可能没有 icon 列；ALTER 失败（列已存在）时忽略。
  try {
    await env.DB.prepare("ALTER TABLE titles ADD COLUMN icon TEXT NOT NULL DEFAULT ''").run();
  } catch (e) { /* 列已存在 */ }
  try {
    await env.DB.prepare('ALTER TABLE titles ADD COLUMN owner_id INTEGER').run();
  } catch (e) { /* 列已存在 */ }
  await env.DB.batch([
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_titles_mode ON titles(mode, status)'),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_user_titles_title ON user_titles(title_id)'),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_ticket_user ON ticket_ledger(user_id, created_at)'),
    env.DB.prepare('CREATE UNIQUE INDEX IF NOT EXISTS idx_ticket_op ON ticket_ledger(op_key)'),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_title_notices_user ON title_notices(user_id, created_at)'),
  ]);
  titleReady = true;
}

// 管理员↔用户私信：每个用户一条会话；另外单独存「消息清空时间」，
// 清空只隐藏旧消息，不删除真实回复/点赞/反馈记录。
let userMessageReady = false;
async function ensureUserMessageTables(env) {
  if (userMessageReady) return;
  await env.DB.batch([
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS user_messages (
         id INTEGER PRIMARY KEY AUTOINCREMENT,
         user_id INTEGER NOT NULL,
         from_admin INTEGER NOT NULL DEFAULT 0,
         body TEXT NOT NULL,
         admin_id INTEGER,
         created_at INTEGER NOT NULL
       )`
    ),
    env.DB.prepare(
      `CREATE TABLE IF NOT EXISTS user_notification_state (
         user_id INTEGER PRIMARY KEY,
         cleared_at INTEGER NOT NULL DEFAULT 0
       )`
    ),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_user_messages_user ON user_messages(user_id, id)'),
  ]);
  userMessageReady = true;
}

async function notificationClearedAt(env, uid) {
  const row = await env.DB.prepare(
    'SELECT cleared_at FROM user_notification_state WHERE user_id=?'
  ).bind(uid).first();
  return Number((row && row.cleared_at) || 0);
}

function cleanUserMessage(v) {
  const s = String(v == null ? '' : v).trim();
  if (!s) throw new HttpError(400, 'bad_message', '消息内容不能为空');
  if (s.length > 1000) throw new HttpError(400, 'too_long', '消息最多 1000 个字');
  return s;
}

const TITLE_NAME_MAX = 8;
const TITLE_DESC_MAX = 60;
const TITLE_ICON_MAX = 8;
const TITLE_MODES = new Set(['redeem', 'exclusive', 'rank']);
const TITLE_BOARDS = new Set(['total', 'month']);
const TITLE_HEX_RE = /^#[0-9a-fA-F]{6}$/;

function titleCodeLen(s) {
  return Array.from(String(s == null ? '' : s)).length;
}

function cleanTitleName(v) {
  const s = String(v == null ? '' : v).trim();
  if (!s || titleCodeLen(s) > TITLE_NAME_MAX) {
    throw new HttpError(400, 'bad_title', '称号名称 1-' + TITLE_NAME_MAX + ' 个字');
  }
  if (/[<>\r\n]/.test(s)) throw new HttpError(400, 'bad_title', '称号名称里有奇怪的字符');
  return s;
}

function cleanTitleDesc(v) {
  const s = String(v == null ? '' : v).trim();
  if (titleCodeLen(s) > TITLE_DESC_MAX) {
    throw new HttpError(400, 'bad_desc', '称号说明最多 ' + TITLE_DESC_MAX + ' 个字');
  }
  if (/[<>\r\n]/.test(s)) throw new HttpError(400, 'bad_desc', '称号说明里有奇怪的字符');
  return s;
}

function cleanTitleIcon(v) {
  const s = String(v == null ? '' : v).trim();
  if (titleCodeLen(s) > TITLE_ICON_MAX) {
    throw new HttpError(400, 'bad_icon', '称号图标最多 ' + TITLE_ICON_MAX + ' 个字符');
  }
  if (/[<>\r\n]/.test(s)) throw new HttpError(400, 'bad_icon', '称号图标里有奇怪的字符');
  return s;
}

async function titleOwnerTarget(env, b) {
  if (b.owner_seq != null && String(b.owner_seq).trim() !== '') {
    return env.DB.prepare('SELECT id, nickname, status FROM users WHERE seq=?')
      .bind(Number(b.owner_seq)).first();
  }
  if (b.owner_id != null && String(b.owner_id).trim() !== '') {
    return env.DB.prepare('SELECT id, nickname, status FROM users WHERE id=?')
      .bind(Number(b.owner_id)).first();
  }
  return null;
}

function cleanTitleColor(v, label) {
  const s = String(v == null ? '' : v).trim();
  if (!TITLE_HEX_RE.test(s)) throw new HttpError(400, 'bad_color', label + '要用 #RRGGBB 颜色');
  return s.toUpperCase();
}

function titleTextColor(from, to) {
  function lum(hex) {
    const m = /^#([0-9a-f]{6})$/i.exec(String(hex || ''));
    if (!m) return 0.5;
    const n = parseInt(m[1], 16);
    const r = (n >> 16) & 255, g = (n >> 8) & 255, b = n & 255;
    return (r * 0.299 + g * 0.587 + b * 0.114) / 255;
  }
  return (lum(from) + lum(to)) / 2 > 0.62 ? '#16202F' : '#FFFFFF';
}

function titleJson(t, extra) {
  const o = {
    id: Number(t.id),
    name: t.name,
    icon: t.icon || '',
    description: t.description || '',
    mode: t.mode || 'redeem',
    board: t.board || '',
    rank_min: t.rank_min == null ? 0 : Number(t.rank_min),
    rank_max: t.rank_max == null ? 0 : Number(t.rank_max),
    color_from: t.color_from || '#2B6CB0',
    color_to: t.color_to || '#1A4E86',
    text_color: titleTextColor(t.color_from || '#2B6CB0', t.color_to || '#1A4E86'),
    status: t.status || 'active',
  };
  if (extra) Object.assign(o, extra);
  return o;
}

async function ticketBalance(env, uid) {
  await ensureTitleTables(env);
  const r = await env.DB.prepare('SELECT COALESCE(SUM(delta),0) AS n FROM ticket_ledger WHERE user_id=?')
    .bind(uid).first();
  return Number((r && r.n) || 0);
}

/** 用户获得称号时记一条消息中心提醒；写入失败不影响称号发放本身。 */
async function notifyTitleAward(env, userId, titleId, titleName, kind, sourceRef) {
  try {
    await ensureTitleTables(env);
    await env.DB.prepare(
      'INSERT INTO title_notices (user_id, title_id, title_name, kind, source_ref, created_at) ' +
      'VALUES (?,?,?,?,?,?)'
    ).bind(userId, titleId, titleName || '', kind || '', sourceRef || '', Date.now()).run();
  } catch (e) {
    console.error('notifyTitleAward failed', e);
  }
}

async function cleanupExpiredTitles(env) {
  await ensureTitleTables(env);
  const now = Date.now();
  await env.DB.prepare('DELETE FROM user_titles WHERE expires_at IS NOT NULL AND expires_at<=?').bind(now).run();
  await env.DB.prepare(
    'DELETE FROM user_equipped_title WHERE NOT EXISTS (' +
      'SELECT 1 FROM user_titles ut WHERE ut.user_id=user_equipped_title.user_id AND ut.title_id=user_equipped_title.title_id)'
  ).run();
}

// 给一组带 user_id 或 id 的行附加当前佩戴的称号，前端只读这几个字段。
async function attachTitles(env, rows, idField) {
  if (!Array.isArray(rows) || !rows.length) return rows;
  await ensureTitleTables(env);
  const field = idField || 'user_id';
  const ids = [];
  const seen = {};
  for (const r of rows) {
    if (!r) continue;
    const v = Number(r[field] != null ? r[field] : r.id);
    if (v > 0 && !seen[v]) { seen[v] = 1; ids.push(v); }
  }
  const map = {};
  if (ids.length) {
    const now = Date.now();
    const rs = await env.DB.prepare(
      'SELECT e.user_id, t.name, t.icon, t.color_from, t.color_to ' +
        'FROM user_equipped_title e JOIN titles t ON t.id=e.title_id ' +
        'JOIN user_titles ut ON ut.user_id=e.user_id AND ut.title_id=e.title_id ' +
        'WHERE e.user_id IN (' + ids.map(() => '?').join(',') + ') ' +
        'AND (ut.expires_at IS NULL OR ut.expires_at>?)'
    ).bind(...ids, now).all();
    for (const x of rs.results || []) map[Number(x.user_id)] = x;
  }
  for (const r of rows) {
    if (!r) continue;
    const uid = Number(r[field] != null ? r[field] : r.id);
    const t = map[uid];
    if (t) {
      r.title = t.name;
      r.title_icon = t.icon || '';
      r.title_color_from = t.color_from;
      r.title_color_to = t.color_to;
      r.title_text_color = titleTextColor(t.color_from, t.color_to);
    } else {
      r.title = '';
      r.title_icon = '';
      r.title_color_from = '';
      r.title_color_to = '';
      r.title_text_color = '';
    }
  }
  return rows;
}

// 月榜周期：每月 16 日 00:00（北京时间）到下月 16 日 00:00。
// key 是周期起始日 YYYY-MM-16（如 2026-11-16 = 11-16 到 12-15）。
function shCycleKey(ts) {
  const d = new Date((ts || Date.now()) + 8 * 3600 * 1000);
  let y = d.getUTCFullYear();
  let m = d.getUTCMonth() + 1;
  if (d.getUTCDate() < 16) {
    m -= 1;
    if (m < 1) { m = 12; y--; }
  }
  return y + '-' + String(m).padStart(2, '0') + '-16';
}

function shCycleRange(key) {
  const p = String(key || '').split('-');
  const y = Number(p[0]), m = Number(p[1]);
  return [Date.UTC(y, m - 1, 16) - 8 * 3600 * 1000, Date.UTC(y, m, 16) - 8 * 3600 * 1000];
}

function prevCycleKey(key) {
  const p = String(key || '').split('-');
  let y = Number(p[0]), m = Number(p[1]) - 1;
  if (m < 1) { m = 12; y--; }
  return y + '-' + String(m).padStart(2, '0') + '-16';
}

function nextCycleKey(key) {
  const p = String(key || '').split('-');
  let y = Number(p[0]), m = Number(p[1]) + 1;
  if (m > 12) { m = 1; y++; }
  return y + '-' + String(m).padStart(2, '0') + '-16';
}

async function contributionStats(env, u) {
  await ensureIdeaTables(env);
  const days = Math.max(1, Math.floor((Date.now() - u.created_at) / 86400000) + 1);
  const rv = await env.DB.prepare(
    "SELECT (SELECT COUNT(*) FROM reviews WHERE user_id=?1 AND status='approved') + " +
      "(SELECT COUNT(*) FROM course_reviews WHERE user_id=?1 AND status='approved') AS n"
  ).bind(u.id).first();
  const ad = await env.DB.prepare(
    "SELECT (SELECT COUNT(*) FROM teachers WHERE created_by=?1 AND status='approved') + " +
      "(SELECT COUNT(*) FROM courses WHERE created_by=?1 AND status='approved') AS n"
  ).bind(u.id).first();
  const reviews = (rv && rv.n) || 0;
  const adds = (ad && ad.n) || 0;
  const bo = await env.DB.prepare(
    'SELECT COALESCE(SUM(points),0) AS n FROM bonus_log WHERE user_id=?1'
  ).bind(u.id).first();
  const bonus = Math.round(((bo && bo.n) || 0) * 10) / 10;
  const vo = await env.DB.prepare(
    'SELECT COUNT(*) AS n FROM idea_votes WHERE user_id=?1'
  ).bind(u.id).first();
  const votes = Number((vo && vo.n) || 0);
  const score = Math.round((days + reviews * 1.5 + adds + bonus + votes) * 10) / 10;
  return { days, reviews, adds, bonus, votes, score };
}

async function monthlyContributionStats(env, u, monthKey) {
  await ensureContributionTables(env);
  await ensureUsageTable(env);
  await ensureIdeaTables(env);
  const [start, end] = shCycleRange(monthKey);
  const usageEnd = nextCycleKey(monthKey);
  const r = await env.DB.prepare(
    "SELECT " +
      "(SELECT COUNT(DISTINCT day) FROM usage_days WHERE user_id=?1 AND day>=?2 AND day<?3) AS login_days, " +
      "(SELECT COUNT(*) FROM reviews WHERE user_id=?1 AND status='approved' AND created_at>=?4 AND created_at<?5) + " +
      "(SELECT COUNT(*) FROM course_reviews WHERE user_id=?1 AND status='approved' AND created_at>=?4 AND created_at<?5) AS reviews, " +
      "(SELECT COUNT(*) FROM teachers WHERE created_by=?1 AND status='approved' AND created_at>=?4 AND created_at<?5) + " +
      "(SELECT COUNT(*) FROM courses WHERE created_by=?1 AND status='approved' AND created_at>=?4 AND created_at<?5) AS adds, " +
    "(SELECT COALESCE(SUM(points),0) FROM bonus_log WHERE user_id=?1 AND created_at>=?4 AND created_at<?5) AS bonus, " +
    "(SELECT COUNT(*) FROM idea_votes WHERE user_id=?1 AND created_at>=?4 AND created_at<?5) AS votes"
  ).bind(u.id, monthKey, usageEnd, start, end).first();
  const loginDays = Math.min(15, Number((r && r.login_days) || 0));
  const reviews = Number((r && r.reviews) || 0);
  const adds = Number((r && r.adds) || 0);
  const bonus = Math.round(Number((r && r.bonus) || 0) * 10) / 10;
  const votes = Number((r && r.votes) || 0);
  return {
    month: monthKey,
    login_days: loginDays,
    reviews,
    adds,
    bonus,
    votes,
    score: Math.round((loginDays + reviews * 1.5 + adds + bonus + votes) * 10) / 10,
  };
}

// 我自己的贡献值明细（明细现算；完整总榜/月榜按天缓存，只用来取自己的名次）
async function myContribution(req, env) {
  const u = await requireActive(req, env);
  await ensureContributionTables(env);
  const s = await contributionStats(env, u);
  const monthKey = shCycleKey(Date.now());
  const month = await monthlyContributionStats(env, u, monthKey);
  const totalAll = await getContributionRankAll(env, 'total', null);
  const monthAll = await getContributionRankAll(env, 'month', monthKey);
  const rankOf = (list) => {
    const i = list.findIndex((x) => Number(x.id) === Number(u.id));
    return i >= 0 ? i + 1 : 0;
  };
  return json({
    ok: true,
    contribution: { ...s, rank: rankOf(totalAll) },
    month: { ...month, rank: rankOf(monthAll) },
  });
}

// 个人排名用的完整榜单缓存：每个榜单每天只全量计算一次，之后 /api/contribution 只读一条缓存行。
// 排行榜 / 称号仍走 getContributionRank 的前十缓存；这里不参与投票后即时刷新，避免每次投票都扫全量用户。
async function getContributionRankAll(env, board, monthKey) {
  await ensureContributionTables(env);
  const now = Date.now();
  const slot = board === 'total' ? 'full:total' : 'full:month:' + monthKey;
  const cached = await env.DB.prepare(
    'SELECT computed_at, payload FROM contribution_rank WHERE slot=?'
  ).bind(slot).first();
  if (cached && localDay(cached.computed_at) === localDay(now)) {
    try {
      const list = JSON.parse(cached.payload);
      if (Array.isArray(list)) return list;
    } catch (e) { /* fall through and rebuild */ }
  }
  const list = board === 'total'
    ? await computeTotalRank(env, true)
    : await computeMonthRank(env, monthKey, true);
  await env.DB.prepare(
    'INSERT INTO contribution_rank (slot, computed_at, payload) VALUES (?,?,?) ' +
    'ON CONFLICT(slot) DO UPDATE SET computed_at=excluded.computed_at, payload=excluded.payload'
  ).bind(slot, now, JSON.stringify(list)).run();
  return list;
}

// 管理员给反馈/举报的提交者加贡献值：反馈建议 +3、举报 +1（分值前端给，后端限 0~10）。
// UNIQUE(kind, ref_id) + scored 标记双保险，一条记录只能加一次。
async function giveBonus(req, env) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能加分');
  await ensureContributionTables(env);
  const b = await body(req);
  const kind = String(b.kind || '');
  const id = Number(b.id) || 0;
  const points = Number(b.points) || 0;
  if (kind !== 'feedback' && kind !== 'report') throw new HttpError(400, 'bad_kind', '类型不对');
  if (!(points > 0 && points <= 10)) throw new HttpError(400, 'bad_points', '分值要在 0~10 之间');
  const table = kind === 'feedback' ? 'feedback' : 'reports';
  const row = await env.DB.prepare('SELECT id, user_id, scored FROM ' + table + ' WHERE id=?')
    .bind(id).first();
  if (!row) throw new HttpError(404, 'not_found', '记录不存在');
  if (row.scored) return json({ ok: true, scored: true, message: '这条已经加过分了' });
  if (!row.user_id) throw new HttpError(400, 'no_user', '提交者已注销，没法加分');
  const tu = await env.DB.prepare("SELECT id FROM users WHERE id=? AND status='active'")
    .bind(row.user_id).first();
  if (!tu) throw new HttpError(400, 'no_user', '提交者已注销，没法加分');
  await env.DB.batch([
    env.DB.prepare(
      'INSERT OR IGNORE INTO bonus_log (user_id, kind, ref_id, points, created_at) VALUES (?,?,?,?,?)'
    ).bind(row.user_id, kind, id, points, Date.now()),
    env.DB.prepare('UPDATE ' + table + ' SET scored=1 WHERE id=?').bind(id),
  ]);
  await audit(env, 'admin:' + u.id, 'bonus_' + kind, table, String(id) + '+' + points);
  return json({ ok: true, scored: true, points });
}

async function computeTotalRank(env, all) {
  await ensureIdeaTables(env);
  const now = Date.now();
  const rows = await env.DB.prepare(
    "SELECT u.id, u.nickname, u.created_at, " +
      "(SELECT COUNT(*) FROM reviews r WHERE r.user_id=u.id AND r.status='approved') + " +
      "(SELECT COUNT(*) FROM course_reviews cr WHERE cr.user_id=u.id AND cr.status='approved') AS reviews, " +
      "(SELECT COUNT(*) FROM teachers t WHERE t.created_by=u.id AND t.status='approved') + " +
    "(SELECT COUNT(*) FROM courses c WHERE c.created_by=u.id AND c.status='approved') AS adds, " +
    "(SELECT COALESCE(SUM(b.points),0) FROM bonus_log b WHERE b.user_id=u.id) AS bonus, " +
    "(SELECT COUNT(*) FROM idea_votes iv WHERE iv.user_id=u.id) AS votes, " +
    "(SELECT ver FROM avatars av WHERE av.user_id=u.id) AS avatar_ver " +
    "FROM users u WHERE u.status='active'"
  ).all();
  const list = (rows.results || []).map((r) => {
    const days = Math.max(1, Math.floor((now - r.created_at) / 86400000) + 1);
    const bonus = Math.round((r.bonus || 0) * 10) / 10;
    const votes = Number(r.votes || 0);
    return {
      id: r.id, nickname: r.nickname, days,
      reviews: r.reviews || 0, adds: r.adds || 0, bonus, votes,
      avatar_ver: r.avatar_ver || 0,
      score: Math.round((days + (r.reviews || 0) * 1.5 + (r.adds || 0) + bonus + votes) * 10) / 10,
    };
  }).sort((a, b) => b.score - a.score || b.reviews - a.reviews || a.id - b.id);
  return all ? list : list.slice(0, 10);
}

async function computeMonthRank(env, monthKey, all) {
  await ensureContributionTables(env);
  await ensureUsageTable(env);
  await ensureIdeaTables(env);
  await ensureAvatarTable(env);
  const [start, end] = shCycleRange(monthKey);
  const usageEnd = nextCycleKey(monthKey);
  const rows = await env.DB.prepare(
    "SELECT u.id, u.nickname, " +
      "(SELECT COUNT(DISTINCT d.day) FROM usage_days d WHERE d.user_id=u.id AND d.day>=? AND d.day<?) AS login_days, " +
      "(SELECT COUNT(*) FROM reviews r WHERE r.user_id=u.id AND r.status='approved' AND r.created_at>=? AND r.created_at<?) + " +
      "(SELECT COUNT(*) FROM course_reviews cr WHERE cr.user_id=u.id AND cr.status='approved' AND cr.created_at>=? AND cr.created_at<?) AS reviews, " +
      "(SELECT COUNT(*) FROM teachers t WHERE t.created_by=u.id AND t.status='approved' AND t.created_at>=? AND t.created_at<?) + " +
    "(SELECT COUNT(*) FROM courses c WHERE c.created_by=u.id AND c.status='approved' AND c.created_at>=? AND c.created_at<?) AS adds, " +
    "(SELECT COALESCE(SUM(b.points),0) FROM bonus_log b WHERE b.user_id=u.id AND b.created_at>=? AND b.created_at<?) AS bonus, " +
    "(SELECT COUNT(*) FROM idea_votes iv WHERE iv.user_id=u.id AND iv.created_at>=? AND iv.created_at<?) AS votes, " +
    "(SELECT ver FROM avatars av WHERE av.user_id=u.id) AS avatar_ver " +
    "FROM users u WHERE u.status='active'"
  ).bind(monthKey, usageEnd, start, end, start, end, start, end, start, end, start, end, start, end).all();
  const list = (rows.results || []).map((r) => {
    const loginDays = Math.min(15, Number(r.login_days || 0));
    const reviews = Number(r.reviews || 0);
    const adds = Number(r.adds || 0);
    const bonus = Math.round(Number(r.bonus || 0) * 10) / 10;
    const votes = Number(r.votes || 0);
    return {
      id: r.id, nickname: r.nickname, login_days: loginDays,
      reviews, adds, bonus, votes,
      avatar_ver: r.avatar_ver || 0,
      score: Math.round((loginDays + reviews * 1.5 + adds + bonus + votes) * 10) / 10,
    };
  }).filter((x) => x.score > 0)
  .sort((a, b) => b.score - a.score || b.reviews - a.reviews || a.id - b.id);
  return all ? list : list.slice(0, 10);
}

// 总榜称号：当前在名次区间内拥有，掉出区间收回；称号处于停用状态时停止新发，但原有在榜者仍按掉榜规则处理。
async function reconcileTotalTitles(env, list) {
  await ensureTitleTables(env);
  const ts = await env.DB.prepare("SELECT * FROM titles WHERE mode='rank' AND board='total'").all();
  const titles = ts.results || [];
  if (!titles.length) return;
  const rankOf = {};
  for (let i = 0; i < list.length; i++) rankOf[Number(list[i].id)] = i + 1;
  for (const t of titles) {
    const min = Number(t.rank_min || 0);
    const max = Number(t.rank_max || 0);
    const expected = {};
    for (const x of list) {
      const rank = rankOf[Number(x.id)];
      if (rank && rank >= min && rank <= max) expected[Number(x.id)] = 1;
    }
    const hs = await env.DB.prepare(
      "SELECT user_id FROM user_titles WHERE title_id=? AND source='rank_total'"
    ).bind(t.id).all();
    const have = new Set((hs.results || []).map((x) => Number(x.user_id)));
    const remove = (hs.results || []).map((x) => Number(x.user_id)).filter((uid) => !expected[uid]);
    if (remove.length) {
      const ph = remove.map(() => '?').join(',');
      await env.DB.batch([
        env.DB.prepare(
          "DELETE FROM user_titles WHERE title_id=? AND source='rank_total' AND user_id IN (" + ph + ')'
        ).bind(t.id, ...remove),
        env.DB.prepare(
          'DELETE FROM user_equipped_title WHERE title_id=? AND user_id IN (' + ph + ')'
        ).bind(t.id, ...remove),
      ]);
    }
    if ((t.status || 'active') !== 'active') continue;
    const now = Date.now();
    const stmts = [];
    for (const uid of Object.keys(expected)) {
      stmts.push(env.DB.prepare(
        "INSERT OR IGNORE INTO user_titles (user_id,title_id,acquired_at,source,source_ref,expires_at) " +
          "VALUES (?,?,?,'rank_total','total',NULL)"
      ).bind(Number(uid), t.id, now));
      if (!have.has(Number(uid))) {
        stmts.push(env.DB.prepare(
          'INSERT INTO title_notices (user_id,title_id,title_name,kind,source_ref,created_at) ' +
            "VALUES (?,?,?,'rank_total','total',?)"
        ).bind(Number(uid), t.id, t.name || '', now));
      }
    }
    if (stmts.length) await env.DB.batch(stmts);
  }
}

// 月榜称号：每月 16 日结算上一周期最终前 10，称号在下一周期有效（到下次 16 日切换时到期）。
async function settleMonthlyTitles(env, force) {
  await ensureTitleTables(env);
  await ensureContributionTables(env);
  await ensureUsageTable(env);
  await ensureAvatarTable(env);
  const curKey = shCycleKey(Date.now());
  const prevKey = prevCycleKey(curKey);
  const scope = 'month:' + prevKey;
  const activeTitles = await env.DB.prepare(
    "SELECT * FROM titles WHERE mode='rank' AND board='month' AND status='active'"
  ).all();
  const titles = activeTitles.results || [];
  if (!titles.length) return { prevKey, curKey, awarded: 0 };
  if (!force) {
    const done = await env.DB.prepare('SELECT 1 FROM title_settlements WHERE scope=?').bind(scope).first();
    if (done) return { prevKey, curKey, awarded: 0, already: true };
  }
  const list = await computeMonthRank(env, prevKey);
  await cleanupExpiredTitles(env);
  const [, curEnd] = shCycleRange(curKey);
  const rankOf = {};
  for (let i = 0; i < list.length; i++) rankOf[Number(list[i].id)] = i + 1;
  let awarded = 0;
  const now = Date.now();
  for (const t of titles) {
    const min = Number(t.rank_min || 0);
    const max = Number(t.rank_max || 0);
    const expected = {};
    for (const x of list) {
      const rank = rankOf[Number(x.id)];
      if (rank && rank >= min && rank <= max) expected[Number(x.id)] = 1;
    }
    const hs = await env.DB.prepare(
      "SELECT user_id FROM user_titles WHERE title_id=? AND source='rank_month' AND source_ref=?"
    ).bind(t.id, prevKey).all();
    const have = new Set((hs.results || []).map((x) => Number(x.user_id)));
    const remove = (hs.results || []).map((x) => Number(x.user_id)).filter((uid) => !expected[uid]);
    if (remove.length) {
      const ph = remove.map(() => '?').join(',');
      await env.DB.batch([
        env.DB.prepare(
          "DELETE FROM user_titles WHERE title_id=? AND source='rank_month' AND source_ref=? AND user_id IN (" + ph + ')'
        ).bind(t.id, prevKey, ...remove),
        env.DB.prepare(
          'DELETE FROM user_equipped_title WHERE title_id=? AND user_id IN (' + ph + ')'
        ).bind(t.id, ...remove),
      ]);
    }
    const stmts = [];
    let newAwards = 0;
    for (const uid of Object.keys(expected)) {
      stmts.push(env.DB.prepare(
        "INSERT OR IGNORE INTO user_titles (user_id,title_id,acquired_at,source,source_ref,expires_at) " +
          "VALUES (?,?,?,'rank_month',?,?)"
      ).bind(Number(uid), t.id, now, prevKey, curEnd));
      if (!have.has(Number(uid))) {
        newAwards++;
        stmts.push(env.DB.prepare(
          'INSERT INTO title_notices (user_id,title_id,title_name,kind,source_ref,created_at) ' +
            "VALUES (?,?,?,'rank_month',?,?)"
        ).bind(Number(uid), t.id, t.name || '', prevKey, now));
      }
    }
    if (stmts.length) {
      await env.DB.batch(stmts);
      awarded += newAwards;
    }
  }
  await env.DB.prepare(
    'INSERT INTO title_settlements (scope, settled_at, payload) VALUES (?,?,?) ' +
      'ON CONFLICT(scope) DO UPDATE SET settled_at=excluded.settled_at, payload=excluded.payload'
  ).bind(scope, now, JSON.stringify({ month: prevKey, curMonth: curKey, list })).run();
  // 让月榜快照也走一遍贡献榜缓存，后台查看/手动结算都能看到同一份结果
  await env.DB.prepare(
    'INSERT INTO contribution_rank (slot, computed_at, payload) VALUES (?,?,?) ' +
      'ON CONFLICT(slot) DO UPDATE SET computed_at=excluded.computed_at, payload=excluded.payload'
  ).bind('month:' + prevKey, now, JSON.stringify(list)).run();
  return { prevKey, curKey, awarded };
}

let lastMonthlySettleTry = '';
async function maybeSettleMonthlyTitles(env) {
  const cur = shCycleKey(Date.now());
  if (lastMonthlySettleTry === cur) return;
  lastMonthlySettleTry = cur;
  try {
    await settleMonthlyTitles(env, false);
  } catch (e) {
    lastMonthlySettleTry = '';
    console.error('settleMonthlyTitles:', e && e.stack ? e.stack : e);
  }
}

async function getContributionRank(env, board, monthKey, force) {
  await ensureContributionTables(env);
  await ensureAvatarTable(env);
  await ensureUsageTable(env);
  const now = Date.now();
  const today = localDay(now);
  const slot = board === 'total' ? 'total' : 'month:' + monthKey;
  let list = null;
  let updatedAt = 0;
  if (!force) {
    const cached = await env.DB.prepare(
      'SELECT computed_at, payload FROM contribution_rank WHERE slot=?'
    ).bind(slot).first();
    if (cached) {
      try { list = JSON.parse(cached.payload); updatedAt = cached.computed_at; } catch (e) { list = null; }
    }
  }
  const staleNoVer = Array.isArray(list) && list.length && !('avatar_ver' in list[0]);
  // 2.12：旧缓存没有投票分字段，上线后首次访问强制按新规则重算一次。
  const staleNoVote = Array.isArray(list) && list.length && !('votes' in list[0]);
  if (force || !Array.isArray(list) || !list.length || staleNoVer || staleNoVote || !updatedAt || localDay(updatedAt) !== today) {
    list = board === 'total' ? await computeTotalRank(env) : await computeMonthRank(env, monthKey);
    updatedAt = now;
    await env.DB.prepare(
      'INSERT INTO contribution_rank (slot, computed_at, payload) VALUES (?,?,?) ' +
        'ON CONFLICT(slot) DO UPDATE SET computed_at=excluded.computed_at, payload=excluded.payload'
    ).bind(slot, now, JSON.stringify(list)).run();
    if (board === 'total') await reconcileTotalTitles(env, list);
  }
  return { list, updatedAt };
}

// 贡献值排行榜：总榜 / 月榜都是每天刷新一次，各取前十
async function contributionRank(req, env) {
  const u = await requireActive(req, env);
  const url = new URL(req.url);
  const board = url.searchParams.get('board') === 'month' ? 'month' : 'total';
  const monthKey = shCycleKey(Date.now());
  await maybeSettleMonthlyTitles(env);
  const got = await getContributionRank(env, board, monthKey, false);
  await attachTitles(env, got.list, 'id');
  return json({
    ok: true,
    board,
    month: board === 'month' ? monthKey : null,
    list: got.list,
    updated_at: got.updatedAt,
    me: u.id,
  });
}

/* ------------------------------ 称号 / 兑换券接口 ---------------------------- */

async function listTitles(req, env) {
  const u = await requireActive(req, env);
  await ensureTitleTables(env);
  await cleanupExpiredTitles(env);
  const now = Date.now();
  const ts = await env.DB.prepare('SELECT * FROM titles ORDER BY id ASC').all();
  const owned = await env.DB.prepare(
    'SELECT title_id, acquired_at, source, expires_at FROM user_titles ' +
      'WHERE user_id=? AND (expires_at IS NULL OR expires_at>?)'
  ).bind(u.id, now).all();
  const ownMap = {};
  for (const o of owned.results || []) ownMap[Number(o.title_id)] = o;
  // 2.9.2 热修：历史上个人定制称号只写进了 titles.owner_id，漏了 user_titles 时，
  // 下面的自定义可见性判断会把它当成「不拥有」直接过滤掉。这里在用户打开
  // 我的称号时做一次定向自愈，只补当前用户名下缺失的定制称号。
  for (const t of ts.results || []) {
    const tid = Number(t.id);
    if (Number(t.owner_id || 0) !== Number(u.id) || ownMap[tid]) continue;
    await env.DB.prepare(
      "INSERT OR IGNORE INTO user_titles (user_id,title_id,acquired_at,source,source_ref,expires_at) " +
        "VALUES (?,?,?,'custom','admin',NULL)"
    ).bind(u.id, tid, Number(t.created_at) || now).run();
    ownMap[tid] = {
      title_id: tid,
      acquired_at: Number(t.created_at) || now,
      source: 'custom',
      expires_at: null,
    };
  }
  const eq = await env.DB.prepare('SELECT title_id FROM user_equipped_title WHERE user_id=?').bind(u.id).first();
  const eqId = eq ? Number(eq.title_id) : 0;
  const tickets = await ticketBalance(env, u.id);
  const list = [];
  for (const t of ts.results || []) {
    const o = ownMap[Number(t.id)];
    if ((t.status || 'active') !== 'active' && !o) continue;
    if (Number(t.owner_id || 0) > 0) {
      if (Number(t.owner_id) !== Number(u.id) || !o) continue;
    }
    list.push(titleJson(t, {
      owned: !!o,
      equipped: !!o && eqId === Number(t.id),
      acquired_at: o ? o.acquired_at : null,
      expires_at: o ? (o.expires_at || null) : null,
      can_redeem: t.mode === 'redeem' && (t.status || 'active') === 'active' && !o,
      price: 1,
    }));
  }
  return json({
    ok: true,
    tickets,
    equipped_title_id: eqId || null,
    titles: list,
  });
}

async function redeemTitle(req, env, id) {
  const u = await requireActive(req, env);
  await ensureTitleTables(env);
  await cleanupExpiredTitles(env);
  const t = await env.DB.prepare('SELECT * FROM titles WHERE id=?').bind(id).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这个称号');
  if (t.mode !== 'redeem') throw new HttpError(400, 'not_redeemable', '这个称号不能用兑换券兑换');
  if ((t.status || 'active') !== 'active') throw new HttpError(400, 'title_disabled', '这个称号已经停用了');
  const now = Date.now();
  const owned = await env.DB.prepare(
    'SELECT 1 FROM user_titles WHERE user_id=? AND title_id=? AND (expires_at IS NULL OR expires_at>?)'
  ).bind(u.id, id, now).first();
  if (owned) throw new HttpError(409, 'already_owned', '你已经拥有这个称号了');
  const balance = await ticketBalance(env, u.id);
  if (balance < 1) throw new HttpError(400, 'no_tickets', '兑换券不足');
  const opKey = 'redeem:' + u.id + ':' + now + ':' + toHex(crypto.getRandomValues(new Uint8Array(8)));
  let res;
  try {
    // 两条语句在同一 D1 batch（事务）里：先按余额条件写 -1 流水，再凭同一 op_key 写拥有记录。
    // 任何一条失败都会整体回滚；同一用户的并发请求由 ledger 的唯一 op_key / 余额条件兜住。
    res = await env.DB.batch([
      env.DB.prepare(
        'INSERT INTO ticket_ledger (user_id,delta,reason,source,source_ref,operator_id,op_key,created_at) ' +
          "SELECT ?, -1, ?, 'redeem', ?, NULL, ?, ? " +
          'WHERE (SELECT COALESCE(SUM(delta),0) FROM ticket_ledger WHERE user_id=?) >= 1'
      ).bind(u.id, '兑换称号：' + t.name, String(id), opKey, now, u.id),
      env.DB.prepare(
        'INSERT INTO user_titles (user_id,title_id,acquired_at,source,source_ref,expires_at) ' +
          "SELECT ?,?,?, 'redeem', ?, NULL WHERE EXISTS (SELECT 1 FROM ticket_ledger WHERE op_key=?)"
      ).bind(u.id, id, now, opKey, opKey),
    ]);
  } catch (e) {
    if (/UNIQUE/i.test(String((e && e.message) || e))) {
      throw new HttpError(409, 'already_owned', '你已经拥有这个称号了');
    }
    throw e;
  }
  const changed = res && res[0] && res[0].meta && res[0].meta.changes;
  if (!changed) throw new HttpError(400, 'no_tickets', '兑换券不足');
  await audit(env, 'user:' + u.id, 'redeem_title', 'titles', String(id) + ':' + t.name);
  return json({
    ok: true,
    message: '兑换成功',
    balance: await ticketBalance(env, u.id),
    title: titleJson(t),
  });
}

async function setEquippedTitle(req, env) {
  const u = await requireActive(req, env);
  await ensureTitleTables(env);
  await cleanupExpiredTitles(env);
  const b = await body(req);
  const raw = b && b.title_id;
  const id = raw == null || raw === '' ? 0 : Number(raw);
  if (!id) {
    await env.DB.prepare('DELETE FROM user_equipped_title WHERE user_id=?').bind(u.id).run();
    return json({ ok: true, title_id: null, message: '已取消佩戴' });
  }
  if (!Number.isInteger(id) || id < 0) throw new HttpError(400, 'bad_title', '称号不对');
  const owned = await env.DB.prepare(
    'SELECT 1 FROM user_titles WHERE user_id=? AND title_id=? AND (expires_at IS NULL OR expires_at>?)'
  ).bind(u.id, id, Date.now()).first();
  if (!owned) throw new HttpError(403, 'not_owned', '还没有拥有这个称号');
  await env.DB.prepare(
    'INSERT INTO user_equipped_title (user_id,title_id,updated_at) VALUES (?,?,?) ' +
      'ON CONFLICT(user_id) DO UPDATE SET title_id=excluded.title_id, updated_at=excluded.updated_at'
  ).bind(u.id, id, Date.now()).run();
  return json({ ok: true, title_id: id, message: '已佩戴' });
}

async function grantFeedbackTickets(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能发兑换券');
  await ensureTitleTables(env);
  const fb = await env.DB.prepare('SELECT id, user_id FROM feedback WHERE id=?').bind(id).first();
  if (!fb) throw new HttpError(404, 'not_found', '这条反馈不存在');
  if (!fb.user_id) throw new HttpError(400, 'no_user', '提交者已注销，没法发券');
  const b = await body(req);
  const amount = Number(b && b.amount);
  const reason = String((b && b.reason) || '').trim() || '反馈奖励';
  if (!Number.isInteger(amount) || amount < 1 || amount > 100) {
    throw new HttpError(400, 'bad_amount', '兑换券数量要填 1-100 的整数');
  }
  if (titleCodeLen(reason) > 100 || /[<>\r\n]/.test(reason)) {
    throw new HttpError(400, 'bad_reason', '理由最多 100 个字，不能带尖括号或换行');
  }
  const target = await env.DB.prepare(
    "SELECT id, nickname FROM users WHERE id=? AND status='active'"
  ).bind(fb.user_id).first();
  if (!target) throw new HttpError(400, 'no_user', '提交者已注销或账号受限，没法发券');
  const opKey = 'feedback:' + id;
  const ins = await env.DB.prepare(
    'INSERT OR IGNORE INTO ticket_ledger (user_id,delta,reason,source,source_ref,operator_id,op_key,created_at) ' +
      "VALUES (?,?,?,'feedback',?,?,?,?)"
  ).bind(target.id, amount, reason, String(id), u.id, opKey, Date.now()).run();
  if (!ins || !ins.meta || !ins.meta.changes) {
    throw new HttpError(409, 'already_granted', '这条反馈已经发过兑换券了');
  }
  await audit(env, 'admin:' + u.id, 'ticket_feedback', 'feedback', String(id) + ':' + amount);
  return json({
    ok: true,
    amount,
    message: '已发放 ' + amount + ' 张兑换券',
    balance: await ticketBalance(env, target.id),
  });
}

/* ------------------------------ 称号后台管理（ADMIN_TOKEN） ---------------------------- */

async function adminListTitles(env) {
  await ensureTitleTables(env);
  const now = Date.now();
  const rs = await env.DB.prepare(
    'SELECT t.*, ' +
      '(SELECT COUNT(*) FROM user_titles ut WHERE ut.title_id=t.id AND (ut.expires_at IS NULL OR ut.expires_at>?)) AS owners, ' +
      'o.seq AS owner_seq, o.nickname AS owner_nickname ' +
      'FROM titles t LEFT JOIN users o ON o.id=t.owner_id ORDER BY t.id ASC'
  ).bind(now).all();
  const st = await env.DB.prepare(
    "SELECT COUNT(*) AS total, " +
      "SUM(CASE WHEN status='active' THEN 1 ELSE 0 END) AS active, " +
      "SUM(CASE WHEN status='disabled' THEN 1 ELSE 0 END) AS disabled, " +
      "SUM(CASE WHEN mode='redeem' THEN 1 ELSE 0 END) AS redeem, " +
      "SUM(CASE WHEN mode='exclusive' THEN 1 ELSE 0 END) AS exclusive, " +
      "SUM(CASE WHEN mode='rank' THEN 1 ELSE 0 END) AS rank, " +
      "SUM(CASE WHEN owner_id IS NOT NULL THEN 1 ELSE 0 END) AS custom FROM titles"
  ).first();
  return json({
    ok: true,
    titles: (rs.results || []).map((t) => titleJson(t, {
      owners: Number(t.owners || 0),
      owner_id: Number(t.owner_id || 0),
      owner_seq: Number(t.owner_seq || 0),
      owner_nickname: t.owner_nickname || '',
    })),
    stats: {
      total: Number((st && st.total) || 0),
      active: Number((st && st.active) || 0),
      disabled: Number((st && st.disabled) || 0),
      redeem: Number((st && st.redeem) || 0),
      exclusive: Number((st && st.exclusive) || 0),
      rank: Number((st && st.rank) || 0),
      custom: Number((st && st.custom) || 0),
    },
  });
}

// App 内称号管理：只允许管理员 / 运营管理员用登录会话访问，不暴露管理口令。
async function staffListTitles(req, env) {
  const u = await requireActive(req, env);
  if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员或运营管理员能看称号数据');
  return adminListTitles(env);
}

async function staffSaveTitle(req, env) {
  const u = await requireActive(req, env);
  if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员或运营管理员能添加称号');
  return adminSaveTitle(req, env, u);
}

async function adminSaveTitle(req, env, actor) {
  await ensureTitleTables(env);
  const b = await body(req);
  const auditTitle = async (action, targetType, detail) => {
    if (actor) await auditStaff(env, req, actor, action, targetType, null, detail);
    else await audit(env, 'admin', action, targetType, detail);
  };
  const action = String(b.action || 'save');
  const id = Number(b.id) || 0;
  if (action === 'delete') {
    if (!id) throw new HttpError(400, 'bad_input', '缺少称号 id');
    const row = await env.DB.prepare('SELECT id, name, mode, owner_id FROM titles WHERE id=?').bind(id).first();
    if (!row) throw new HttpError(404, 'not_found', '没有这个称号');
    if (Number(row.owner_id || 0) > 0) {
      await env.DB.batch([
        env.DB.prepare('DELETE FROM user_titles WHERE title_id=?').bind(id),
        env.DB.prepare('DELETE FROM user_equipped_title WHERE title_id=?').bind(id),
        env.DB.prepare('DELETE FROM titles WHERE id=?').bind(id),
      ]);
      await auditTitle('delete_title', 'titles', String(id) + ':' + row.name);
      return json({ ok: true, deleted: true });
    }
    await cleanupExpiredTitles(env);
    const own = await env.DB.prepare('SELECT COUNT(*) AS n FROM user_titles WHERE title_id=?').bind(id).first();
    if (own && own.n) throw new HttpError(409, 'owned', '还有用户拥有这个称号，不能删除；请改为停用');
    await env.DB.prepare('DELETE FROM titles WHERE id=?').bind(id).run();
    await auditTitle('delete_title', 'titles', String(id) + ':' + row.name);
    return json({ ok: true, deleted: true });
  }
  const old = id ? await env.DB.prepare('SELECT * FROM titles WHERE id=?').bind(id).first() : null;
  if (id && !old) throw new HttpError(404, 'not_found', '没有这个称号');
  const pick = (k, def) => (b[k] !== undefined ? b[k] : (old ? old[k] : def));
  const name = cleanTitleName(pick('name', ''));
  const icon = cleanTitleIcon(pick('icon', ''));
  const description = cleanTitleDesc(pick('description', ''));
  const mode = String(pick('mode', 'redeem'));
  if (!TITLE_MODES.has(mode)) throw new HttpError(400, 'bad_mode', '获取方式不对');
  const boolPersonal = (v) => v === true || v === 1 || v === '1' || v === 'true';
  let personal = (b.personal === undefined || b.personal === null)
    ? !!(old && Number(old.owner_id || 0) > 0)
    : boolPersonal(b.personal);
  if (id) {
    const oldPersonal = !!(old && Number(old.owner_id || 0) > 0);
    if (oldPersonal !== personal) {
      throw new HttpError(400, 'bad_personal', '个人定制只能在新建称号时设置，已有称号不能互相转换');
    }
    if (oldPersonal && mode !== 'exclusive') {
      throw new HttpError(400, 'bad_mode', '个人定制称号不能改获取方式');
    }
  }
  let ownerId = 0;
  if (personal) {
    if (mode !== 'exclusive') throw new HttpError(400, 'bad_personal', '只有专属称号可以设为个人定制');
    if (id && old && Number(old.owner_id || 0) > 0) {
      if (b.owner_seq != null || b.owner_id != null) {
        const target = await titleOwnerTarget(env, b);
        if (!target) throw new HttpError(404, 'not_found', '没有这个用户');
        if (Number(target.id) !== Number(old.owner_id)) {
          throw new HttpError(400, 'owner_locked', '个人定制称号创建后不能改收件人；如需更换请删除后重新创建');
        }
      }
      ownerId = Number(old.owner_id);
    } else {
      const target = await titleOwnerTarget(env, b);
      if (!target) throw new HttpError(400, 'bad_owner', '个人定制要填收件人的用户编号');
      if (target.status !== 'active') throw new HttpError(400, 'no_user', '这个账号现在不能拥有称号');
      ownerId = Number(target.id);
    }
  }
  let board = '';
  let rankMin = 0;
  let rankMax = 0;
  if (mode === 'rank') {
    board = String(pick('board', ''));
    if (!TITLE_BOARDS.has(board)) throw new HttpError(400, 'bad_board', '贡献榜称号要选择总榜或月榜');
    rankMin = Number(pick('rank_min', 0));
    rankMax = Number(pick('rank_max', 0));
    if (!Number.isInteger(rankMin) || !Number.isInteger(rankMax) ||
        rankMin < 1 || rankMax > 10 || rankMin > rankMax) {
      throw new HttpError(400, 'bad_rank', '名次范围要填 1-10，且起始名次不能大于结束名次');
    }
  }
  const colorFrom = cleanTitleColor(pick('color_from', '#2B6CB0'), '起始颜色');
  const colorTo = cleanTitleColor(pick('color_to', '#1A4E86'), '结束颜色');
  const status = String(pick('status', 'active'));
  if (status !== 'active' && status !== 'disabled') throw new HttpError(400, 'bad_status', '状态不对');
    const now = Date.now();
    if (id) {
      let personalWasOwned = true;
      if (personal) {
        const owned = await env.DB.prepare(
          'SELECT 1 FROM user_titles WHERE user_id=? AND title_id=?'
        ).bind(ownerId, id).first();
        personalWasOwned = !!owned;
      }
      await env.DB.prepare(
      'UPDATE titles SET name=?, icon=?, description=?, mode=?, board=?, rank_min=?, rank_max=?, ' +
        'color_from=?, color_to=?, status=?, owner_id=?, updated_at=? WHERE id=?'
    ).bind(
      name, icon, description, mode,
      mode === 'rank' ? board : null,
      mode === 'rank' ? rankMin : null,
      mode === 'rank' ? rankMax : null,
      colorFrom, colorTo, status, personal ? ownerId : null, now, id
    ).run();
      if (personal) {
        // 历史数据自愈：编辑定制称号时顺带补上缺失的拥有记录。
        await env.DB.prepare(
        "INSERT OR IGNORE INTO user_titles (user_id,title_id,acquired_at,source,source_ref,expires_at) " +
          "VALUES (?,?,?,'custom','admin',NULL)"
        ).bind(ownerId, id, now).run();
        if (!personalWasOwned) {
          await notifyTitleAward(env, ownerId, id, name, 'custom', 'admin');
          await auditTitle('grant_title', 'users', String(ownerId) + ':' + id);
        }
      }
      await auditTitle('save_title', 'titles', String(id) + ':' + name);
  } else {
    const insTitle = env.DB.prepare(
      'INSERT INTO titles (name, icon, description, mode, board, rank_min, rank_max, color_from, color_to, status, owner_id, created_by, created_at, updated_at) ' +
        'VALUES (?,?,?,?,?,?,?,?,?,?,?,0,?,?)'
    ).bind(
      name, icon, description, mode,
      mode === 'rank' ? board : null,
      mode === 'rank' ? rankMin : null,
      mode === 'rank' ? rankMax : null,
      colorFrom, colorTo, status, personal ? ownerId : null, now, now
    );
    let ins;
    if (personal) {
      // 称号和拥有记录放进同一个 D1 batch（事务）：不能再出现「称号建好了、
      // 对方却没有拥有记录」的半截状态。第二条按 owner_id 取刚插入的最新一条。
      const results = await env.DB.batch([
        insTitle,
        env.DB.prepare(
          "INSERT OR IGNORE INTO user_titles (user_id,title_id,acquired_at,source,source_ref,expires_at) " +
            "SELECT ?, id, ?, 'custom','admin',NULL FROM titles WHERE owner_id=? ORDER BY id DESC LIMIT 1"
        ).bind(ownerId, now, ownerId),
      ]);
      ins = results && results[0];
    } else {
      ins = await insTitle.run();
    }
    const newId = Number((ins && ins.meta && ins.meta.last_row_id) || 0);
    if (personal) {
      await notifyTitleAward(env, ownerId, newId, name, 'custom', 'admin');
      await auditTitle('grant_title', 'users', String(ownerId) + ':' + newId);
    }
    await auditTitle('create_title', 'titles', String(newId) + ':' + name);
    if (mode === 'rank' && board === 'month') lastMonthlySettleTry = '';
    if (mode === 'rank' && board === 'total') {
      await env.DB.prepare('DELETE FROM contribution_rank WHERE slot=?').bind('total').run();
    }
    return json({ ok: true, title: titleJson({ ...b, id: newId, name, icon, description, mode, board, rank_min: rankMin, rank_max: rankMax, color_from: colorFrom, color_to: colorTo, status }) });
  }
  // 月榜称号调整后，让下一次请求有机会按最新配置重新结算上一周期月榜
  if (mode === 'rank' && board === 'month') lastMonthlySettleTry = '';
  if (mode === 'rank' && board === 'total') {
    await env.DB.prepare('DELETE FROM contribution_rank WHERE slot=?').bind('total').run();
  }
  const row = await env.DB.prepare('SELECT * FROM titles WHERE id=?').bind(id).first();
  return json({ ok: true, title: titleJson(row) });
}

async function adminGrantTitle(req, env) {
  await ensureTitleTables(env);
  const b = await body(req);
  const titleId = Number(b.title_id) || 0;
  const action = String(b.action || 'grant');
  const t = await env.DB.prepare('SELECT * FROM titles WHERE id=?').bind(titleId).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这个称号');
  if (Number(t.owner_id || 0) > 0) {
    throw new HttpError(400, 'not_grantable', '个人定制称号不能手动发给别人；如需收回或删除请用管理后台');
  }
  if (t.mode !== 'exclusive') {
    throw new HttpError(400, 'not_exclusive', '只有专属称号可以由管理员直接发放或取消');
  }
  let target = null;
  if (b.seq != null && String(b.seq).trim() !== '') {
    target = await env.DB.prepare('SELECT id, nickname, status FROM users WHERE seq=?')
      .bind(Number(b.seq)).first();
  } else if (b.user_id != null && String(b.user_id).trim() !== '') {
    target = await env.DB.prepare('SELECT id, nickname, status FROM users WHERE id=?')
      .bind(Number(b.user_id)).first();
  }
  if (!target) throw new HttpError(404, 'not_found', '没有这个用户');
  const now = Date.now();
  if (action === 'revoke') {
    const own = await env.DB.prepare('SELECT 1 FROM user_titles WHERE user_id=? AND title_id=?')
      .bind(target.id, titleId).first();
    if (!own) return json({ ok: true, revoked: false, message: '这个用户本来就没有这个称号' });
    await env.DB.batch([
      env.DB.prepare('DELETE FROM user_titles WHERE user_id=? AND title_id=?').bind(target.id, titleId),
      env.DB.prepare('DELETE FROM user_equipped_title WHERE user_id=? AND title_id=?').bind(target.id, titleId),
    ]);
    await audit(env, 'admin', 'revoke_title', 'users', String(target.id) + ':' + titleId);
    return json({ ok: true, revoked: true, message: '已取消这个用户的专属称号' });
  }
  if (action !== 'grant') throw new HttpError(400, 'bad_action', '未知操作');
  if ((t.status || 'active') !== 'active') throw new HttpError(400, 'title_disabled', '这个称号已经停用了');
  if (target.status !== 'active') throw new HttpError(400, 'no_user', '这个账号现在不能领称号');
  const ins = await env.DB.prepare(
    'INSERT OR IGNORE INTO user_titles (user_id,title_id,acquired_at,source,source_ref,expires_at) ' +
      "VALUES (?,?,?,'exclusive','admin',NULL)"
  ).bind(target.id, titleId, now).run();
  await audit(env, 'admin', 'grant_title', 'users', String(target.id) + ':' + titleId);
  const granted = !!(ins && ins.meta && ins.meta.changes);
  if (granted) await notifyTitleAward(env, target.id, titleId, t.name, 'exclusive', 'admin');
  return json({ ok: true, granted, message: granted ? '已发放给 ' + target.nickname : '对方已经拥有这个称号' });
}

async function adminSettleTitles(req, env) {
  await ensureTitleTables(env);
  const b = await body(req);
  const board = String(b.board || '');
  if (board === 'total') {
    const got = await getContributionRank(env, 'total', null, true);
    await auditStaff(env, req, null, 'settle_titles', 'titles', 'total', '按总榜结算称号', {
      after: { board: 'total', count: got.list.length },
    });
    return json({ ok: true, board: 'total', count: got.list.length });
  }
  if (board === 'month') {
    lastMonthlySettleTry = '';
    const r = await settleMonthlyTitles(env, true);
    await auditStaff(env, req, null, 'settle_titles', 'titles', 'month', '结算上一周期月榜称号', {
      after: { board: 'month', prev_cycle: r.prevKey, awarded: r.awarded || 0 },
    });
    return json({ ok: true, board: 'month', prev_cycle: r.prevKey, awarded: r.awarded || 0 });
  }
  throw new HttpError(400, 'bad_board', '榜单只能是 total 或 month');
}

async function adminTicketLedger(req, env) {
  await ensureTitleTables(env);
  const url = new URL(req.url);
  const source = String(url.searchParams.get('source') || '').trim();
  const q = String(url.searchParams.get('q') || '').trim().slice(0, 40);
  let where = 'WHERE 1=1';
  const args = [];
  if (source) {
    where += ' AND l.source=?';
    args.push(source);
  }
  if (q) {
    where += ' AND (u.nickname LIKE ? OR CAST(u.seq AS TEXT) LIKE ? OR l.reason LIKE ? OR l.source_ref LIKE ?)';
    const like = '%' + q + '%';
    args.push(like, like, like, like);
  }
  const rs = await env.DB.prepare(
    'SELECT l.id, l.user_id, l.delta, l.reason, l.source, l.source_ref, l.operator_id, l.created_at, ' +
      'u.nickname, u.seq FROM ticket_ledger l LEFT JOIN users u ON u.id=l.user_id ' +
      where + ' ORDER BY l.id DESC LIMIT 300'
  ).bind(...args).all();
  const st = await env.DB.prepare(
    'SELECT COALESCE(SUM(CASE WHEN delta>0 THEN delta ELSE 0 END),0) AS issued, ' +
      'COALESCE(SUM(CASE WHEN delta<0 THEN -delta ELSE 0 END),0) AS spent, ' +
      'COALESCE(SUM(delta),0) AS outstanding, COUNT(*) AS entries FROM ticket_ledger'
  ).first();
  return json({
    ok: true,
    items: rs.results || [],
    stats: {
      issued: Number((st && st.issued) || 0),
      spent: Number((st && st.spent) || 0),
      outstanding: Number((st && st.outstanding) || 0),
      entries: Number((st && st.entries) || 0),
    },
  });
}

async function adminBatchTickets(req, env) {
  await ensureTitleTables(env);
  const b = await body(req);
  const version = String(b.version || '').trim();
  const amount = Number(b.amount);
  const note = String(b.note || '').trim();
  const all = !!b.all;
  if (!/^[A-Za-z0-9._-]{1,20}$/.test(version)) {
    throw new HttpError(400, 'bad_version', '版本号只能用字母、数字、点和横线（最多 20 位）');
  }
  if (!Number.isInteger(amount) || amount < 1 || amount > 100) {
    throw new HttpError(400, 'bad_amount', '每人券数要填 1-100 的整数');
  }
  if (titleCodeLen(note) > 50 || /[<>\r\n]/.test(note)) {
    throw new HttpError(400, 'bad_note', '备注最多 50 个字，不能带尖括号或换行');
  }
  let seqs = Array.isArray(b.seqs)
    ? b.seqs.map((x) => Number(String(x).replace(/^#/, '').trim())).filter((x) => Number.isInteger(x) && x > 0)
    : [];
  seqs = Array.from(new Set(seqs));
  if (!all && !seqs.length) throw new HttpError(400, 'bad_target', '要选全部活跃用户，或填写至少一个用户编号');
  if (seqs.length > 500) throw new HttpError(400, 'too_many', '指定用户一次最多 500 个');
  const reason = '版本更新福利（' + version + '）' + (note ? '：' + note : '');
  const now = Date.now();
  let sql;
  let binds;
  if (all) {
    sql =
      'INSERT OR IGNORE INTO ticket_ledger (user_id,delta,reason,source,source_ref,operator_id,op_key,created_at) ' +
      "SELECT id, ?, ?, 'version', ?, NULL, 'version:' || ? || '|' || ? || '|' || id, ? " +
      "FROM users WHERE status='active'";
    binds = [amount, reason, version, version, note, now];
  } else {
    const ph = seqs.map(() => '?').join(',');
    sql =
      'INSERT OR IGNORE INTO ticket_ledger (user_id,delta,reason,source,source_ref,operator_id,op_key,created_at) ' +
      "SELECT id, ?, ?, 'version', ?, NULL, 'version:' || ? || '|' || ? || '|' || id, ? " +
      "FROM users WHERE status='active' AND seq IN (" + ph + ')';
    binds = [amount, reason, version, version, note, now].concat(seqs);
  }
  const r = await env.DB.prepare(sql).bind(...binds).run();
  const inserted = Number((r && r.meta && r.meta.changes) || 0);
  await audit(
    env, 'admin', 'version_tickets', 'ticket_ledger',
    'version=' + version + ' amount=' + amount + ' inserted=' + inserted + (note ? ' note=' + note : '')
  );
  return json({
    ok: true,
    version,
    amount,
    note,
    target: all ? 'all' : seqs.length,
    inserted,
    message: '已发放给 ' + inserted + ' 人',
  });
}

async function adminManualTickets(req, env) {
  await ensureTitleTables(env);
  const b = await body(req);
  const amount = Number(b.amount);
  let seqs = Array.isArray(b.seqs)
    ? b.seqs.map((x) => Number(String(x).replace(/^#/, '').trim())).filter((x) => Number.isInteger(x) && x > 0)
    : [];
  seqs = Array.from(new Set(seqs));
  if (!seqs.length) throw new HttpError(400, 'bad_target', '请填写至少一个用户编号');
  if (seqs.length > 500) throw new HttpError(400, 'too_many', '一次最多发给 500 个用户');
  if (!Number.isInteger(amount) || amount < 1 || amount > 100) {
    throw new HttpError(400, 'bad_amount', '每人券数要填 1-100 的整数');
  }
  const reason = String(b.reason || b.note || '管理员发放').trim();
  if (titleCodeLen(reason) > 60 || /[<>\r\n]/.test(reason)) {
    throw new HttpError(400, 'bad_reason', '发放理由最多 60 个字，不能带尖括号或换行');
  }
  const batchKey = 'manual:' + Date.now().toString(36) + ':' + Math.random().toString(36).slice(2, 8);
  const now = Date.now();
  const ph = seqs.map(() => '?').join(',');
  const sql =
    'INSERT OR IGNORE INTO ticket_ledger (user_id,delta,reason,source,source_ref,operator_id,op_key,created_at) ' +
    "SELECT id, ?, ?, 'manual', ?, NULL, ? || ':' || id, ? " +
    "FROM users WHERE status='active' AND seq IN (" + ph + ')';
  const r = await env.DB.prepare(sql).bind(amount, reason, batchKey, batchKey, now, ...seqs).run();
  const inserted = Number((r && r.meta && r.meta.changes) || 0);
  await audit(
    env, 'admin', 'manual_tickets', 'ticket_ledger',
    'batch=' + batchKey + ' amount=' + amount + ' inserted=' + inserted
  );
  return json({
    ok: true,
    amount,
    reason,
    batch: batchKey,
    inserted,
    skipped: Math.max(0, seqs.length - inserted),
    message: '已发放给 ' + inserted + ' 人' + (seqs.length > inserted ? '（跳过 ' + (seqs.length - inserted) + ' 人）' : ''),
  });
}

/* ------------------------------ 老师 / 评价 ---------------------------- */

// 2.6.0：一个老师可以带多个科目。teachers.subject 继续当「主科目」（兼容老客户端与
// 排序/编辑），额外科目写 teacher_subjects；表在第一次用到时自己长出来，线上 D1 不用迁移。
let subjectReady = false;
async function ensureSubjectTable(env) {
  if (subjectReady) return;
  await env.DB.prepare(
    'CREATE TABLE IF NOT EXISTS teacher_subjects (' +
      'id INTEGER PRIMARY KEY AUTOINCREMENT, teacher_id INTEGER NOT NULL, ' +
      'name TEXT NOT NULL, created_by INTEGER, created_at INTEGER NOT NULL)'
  ).run();
  subjectReady = true;
}

/** 一位老师的全部科目：主科目（id=0）在前，后面是附加科目，按名字去重。 */
async function teacherSubjects(env, t) {
  const rs = await env.DB.prepare(
    'SELECT id, name, created_by FROM teacher_subjects WHERE teacher_id=? ORDER BY id ASC'
  ).bind(t.id).all();
  const out = [];
  const seen = {};
  const push = (name, id, by) => {
    const s = String(name || '').trim();
    const k = s.toLowerCase();
    if (!k || seen[k]) return;
    seen[k] = 1;
    out.push({ id: id || 0, name: s, created_by: by || 0 });
  };
  push(t.subject, 0, t.created_by);
  for (const r of rs.results || []) push(r.name, r.id, r.created_by);
  return out;
}

async function listTeachers(req, env, sort, dir) {
  const me = await currentUser(req, env);
  const myId = me ? me.id : 0;
  const asc = dir === 'asc';
  const mineSel =
    "(SELECT COUNT(*) FROM reviews mr WHERE mr.teacher_id=t.id AND mr.user_id=" +
    myId +
    " AND mr.status='approved') AS mine, ";
  const order =
    sort === 'count'
      ? (asc
          ? 'n ASC, (avg_rating IS NULL) ASC, avg_rating ASC, t.id ASC'
          : 'n DESC, (avg_rating IS NULL) ASC, avg_rating DESC, t.id ASC')
      : sort === 'new'
        ? (asc
            ? '(last_at IS NULL) ASC, last_at ASC, t.id ASC'
            : '(last_at IS NULL) ASC, last_at DESC, t.id ASC')
        : sort === 'mine'
          ? '(mine > 0) ASC, (avg_rating IS NULL) ASC, avg_rating DESC, n DESC, t.id ASC'
          : (asc
              ? '(avg_rating IS NULL) ASC, avg_rating ASC, n ASC, t.id ASC'
              : '(avg_rating IS NULL) ASC, avg_rating DESC, n DESC, t.id ASC');
  const rs = await env.DB.prepare(
    'SELECT t.id, t.name, t.subject, ' + mineSel +
      "SUM(CASE WHEN r.status='approved' THEN 1 ELSE 0 END) AS n, " +
      "AVG(CASE WHEN r.status='approved' THEN r.rating END) AS avg_rating, " +
      "MAX(CASE WHEN r.status='approved' THEN r.updated_at END) AS last_at " +
      'FROM teachers t LEFT JOIN reviews r ON r.teacher_id=t.id ' +
      "WHERE t.status='approved' GROUP BY t.id ORDER BY " + order
  ).all();
  // 2.6.0：列表也带上全部科目，卡片显示、按科目筛选用
  await ensureSubjectTable(env);
  const sr = await env.DB.prepare(
    'SELECT teacher_id, name FROM teacher_subjects ORDER BY id ASC'
  ).all();
  const extra = {};
  for (const r of sr.results || []) {
    (extra[r.teacher_id] = extra[r.teacher_id] || []).push(r.name);
  }
  const teachers = (rs.results || []).map((t) => {
    const subs = [];
    const seen = {};
    const push = (s) => {
      const v = String(s || '').trim();
      const k = v.toLowerCase();
      if (!k || seen[k]) return;
      seen[k] = 1;
      subs.push(v);
    };
    push(t.subject);
    for (const s of extra[t.id] || []) push(s);
    return {
      id: t.id,
      name: t.name,
      subject: t.subject,
      subjects: subs,
      n: t.n || 0,
      avg: t.avg_rating == null ? null : Math.round(t.avg_rating * 10) / 10,
      avg_raw: t.avg_rating == null ? null : t.avg_rating,
      last_at: t.last_at || null,
      last_at_raw: t.last_at || null,
      mine: (t.mine || 0) > 0,
    };
  });
  return json({ ok: true, teachers });
}

/* 姓名归一化：忽略空白，尾部一个或多个「老师」都算同一个名字。 */
function normTeacherName(name) {
  return String(name == null ? '' : name)
    .replace(/[\s\u3000]+/g, '')
    .replace(/(?:老师)+$/g, '');
}

/* 管理员：疑似重复老师——归一化后同名（已 approved）聚成一組返回，成员含评价数，点进详情可直接走合并。 */
async function teacherDuplicates(req, env) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能查重');
  const rs = await env.DB.prepare(
    'SELECT t.id, t.name, t.subject, ' +
      "(SELECT COUNT(*) FROM reviews r WHERE r.teacher_id=t.id AND r.status='approved') AS n " +
      "FROM teachers t WHERE t.status='approved' ORDER BY t.name COLLATE NOCASE, t.id"
  ).all();
  const map = {};
  for (const t of rs.results || []) {
    const key = normTeacherName(t.name);
    if (!key) continue;
    (map[key] || (map[key] = [])).push(t);
  }
  const groups = Object.keys(map)
    .filter((k) => map[k].length > 1)
    .map((k) => ({
      name: k,
      count: map[k].length,
      members: map[k].slice().sort((a, b) =>
        String(a.name).length - String(b.name).length || Number(a.id) - Number(b.id)
      ),
    }))
    .sort((a, b) => b.count - a.count || (a.name < b.name ? -1 : a.name > b.name ? 1 : 0));
  return json({ ok: true, groups });
}

async function teacherDetail(req, env, id, sort) {
  // created_by 一并返回：App 据此判断「编辑这位老师」是否对当前用户可见（2.4.5）
  const t = await env.DB.prepare("SELECT id, name, subject, created_by FROM teachers WHERE id=? AND status='approved'").bind(id).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这位老师');
  await ensureLikeTables(env);
  await ensureAvatarTable(env);
  await ensureSubjectTable(env);
  const subjects = await teacherSubjects(env, t);
  const me = await currentUser(req, env);
  // 2.4.2 详情页评价排序：sort=time 时间优先（自己的照样置顶），默认热度（点赞多在前）
  const order = sort === 'time'
    ? 'ORDER BY (r.user_id=?) DESC, r.updated_at DESC LIMIT 200'
    : 'ORDER BY (r.user_id=?) DESC, (r.body=\'\') ASC, likes DESC, r.updated_at DESC LIMIT 200';
  const rs = await env.DB.prepare(
    "SELECT r.id, r.body, r.rating, r.created_at, r.updated_at, r.user_id, u.nickname, u.seq, " +
      '(SELECT ver FROM avatars av WHERE av.user_id=u.id) AS avatar_ver, ' +
      '(SELECT COUNT(*) FROM review_likes l WHERE l.review_id=r.id) AS likes, ' +
      'EXISTS(SELECT 1 FROM review_likes l2 WHERE l2.review_id=r.id AND l2.user_id=?) AS liked ' +
      'FROM reviews r JOIN users u ON u.id=r.user_id ' +
      "WHERE r.teacher_id=? AND r.status='approved' " +
      order
  ).bind(me ? me.id : 0, id, me ? me.id : 0).all();
  const rows = rs.results || [];
  const ids = rows.map((r) => r.id);
  const byReview = {};
  if (ids.length) {
    const q = await env.DB.prepare(
      'SELECT p.id, p.review_id, p.user_id, p.body, p.created_at, u.nickname, u.seq, ' +
        '(SELECT ver FROM avatars av WHERE av.user_id=u.id) AS avatar_ver ' +
        'FROM replies p JOIN users u ON u.id=p.user_id ' +
        'WHERE p.review_id IN (' + ids.map(() => '?').join(',') + ') ORDER BY p.id ASC'
    ).bind(...ids).all();
    for (const p of q.results || []) {
      (byReview[p.review_id] = byReview[p.review_id] || []).push(p);
    }
  }
  for (const r of rows) r.replies = byReview[r.id] || [];
  const titleRows = rows.slice();
  for (const r of rows) for (const p of r.replies) titleRows.push(p);
  await attachTitles(env, titleRows, 'user_id');
  let sum = 0;
  let cnt = 0;
  const distribution = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 };
  for (const r of rows) {
    if (r.rating) {
      sum += r.rating;
      cnt++;
      distribution[r.rating] = (distribution[r.rating] || 0) + 1;
    }
  }
  return json({
    ok: true,
    teacher: { ...t, subjects },
    average: cnt ? Math.round((sum / cnt) * 10) / 10 : null,
    rating_count: cnt,
    distribution,
    reviews: rows,
  });
}

/* 创建/改名时也按归一化姓名判重，避免「张三」和「张三老师」共存。 */
async function findTeacherByNorm(env, key, excludeId) {
  let sql = 'SELECT id, name FROM teachers';
  if (excludeId) sql += ' WHERE id<>?';
  let stmt = env.DB.prepare(sql);
  if (excludeId) stmt = stmt.bind(excludeId);
  const rs = await stmt.all();
  for (const t of rs.results || []) {
    if (normTeacherName(t.name) === key) return t;
  }
  return null;
}

async function createTeacher(req, env) {
  const u = await requireActive(req, env);
  const b = await body(req);
  const name = String(b.name || '').trim();
  const subject = String(b.subject || '').trim().slice(0, 20);
  if (name.length < 2 || name.length > 20) throw new HttpError(400, 'bad_name', '老师姓名 2-20 个字');
  if (/[<>\r\n]/.test(name)) throw new HttpError(400, 'bad_name', '姓名里有奇怪的字符');
  if (hasBadWord(name)) throw new HttpError(400, 'bad_word', '这个名字不太合适');

  await limit(env, 'teacher:' + u.id, 5, 86400);

  const dup = await findTeacherByNorm(env, normTeacherName(name));
  if (dup) throw new HttpError(409, 'duplicate', '已经有「' + dup.name + '」了（「' + name + '」和它是同一位老师）');

  // 2.4.5：把新条目 id 还回去，App 添加成功后直接跳评价页，不用用户自己再找
  const ins = await env.DB.prepare("INSERT INTO teachers (name, subject, status, created_by, created_at) VALUES (?,?,'approved',?,?)")
    .bind(name, subject || null, u.id, Date.now()).run();
  return json({
    ok: true,
    message: '已添加',
    id: (ins.meta && ins.meta.last_row_id) || null,
    name,
    subject: subject || null,
  });
}

/** 改老师信息（2.4.5）：管理员或该词条创建者可改，只允许 name / subject。 */
async function updateTeacher(req, env, id) {
  const u = await requireActive(req, env);
  const t = await env.DB.prepare('SELECT id, name, subject, created_by FROM teachers WHERE id=?').bind(id).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这位老师');
  // created_by 可能是 NULL（早期导入的词条没有创建者），这时只有管理员能改
  const byId = Number(t.created_by || 0);
  if (!isStaffUser(u) && !(byId > 0 && byId === u.id)) {
    throw new HttpError(403, 'forbidden', '只有添加者或管理员能改这位老师');
  }

  const b = await body(req);
  let name = t.name;
  let subject = t.subject;
  if (b.name !== undefined) {
    name = String(b.name || '').trim();
    if (name.length < 2 || name.length > 20) throw new HttpError(400, 'bad_name', '老师姓名 2-20 个字');
    if (/[<>\r\n]/.test(name)) throw new HttpError(400, 'bad_name', '姓名里有奇怪的字符');
    if (hasBadWord(name)) throw new HttpError(400, 'bad_word', '这个名字不太合适');
    if (name !== t.name) {
      const dup = await findTeacherByNorm(env, normTeacherName(name), id);
      if (dup) throw new HttpError(409, 'duplicate', '已经有「' + dup.name + '」了；如果是同一人请用「合并重复老师」');
    }
  }
  if (b.subject !== undefined) {
    subject = String(b.subject || '').trim().slice(0, 20);
    if (/[<>\r\n]/.test(subject)) throw new HttpError(400, 'bad_input', '科目里有奇怪的字符');
  }

  await env.DB.prepare('UPDATE teachers SET name=?, subject=? WHERE id=?')
    .bind(name, subject || null, id)
    .run();
  await auditStaff(env, req, u, 'update_teacher', 'teachers', id, name, {
    before: { name: t.name, subject: t.subject },
    after: { name, subject: subject || null },
  });
  return json({ ok: true, teacher: { id, name, subject: subject || null } });
}

/** 2.6.0：给老师加一个科目。登录后谁都能加，按账号限流。 */
async function addTeacherSubject(req, env, id) {
  const u = await requireActive(req, env);
  await ensureSubjectTable(env);
  const b = await body(req);
  const name = String(b.name || '').trim().slice(0, 20);
  if (!name) throw new HttpError(400, 'bad_input', '科目不能为空');
  if (/[<>\r\n]/.test(name)) throw new HttpError(400, 'bad_input', '科目里有奇怪的字符');
  if (hasBadWord(name)) throw new HttpError(400, 'bad_word', '这个科目名不太合适');

  const t = await env.DB.prepare(
    "SELECT id, name, subject, created_by FROM teachers WHERE id=? AND status='approved'"
  ).bind(id).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这位老师');

  const subs = await teacherSubjects(env, t);
  const lower = name.toLowerCase();
  if (subs.some((s) => s.name.toLowerCase() === lower)) {
    throw new HttpError(409, 'duplicate', '这位老师已经有「' + name + '」了');
  }

  await limit(env, 'subj:' + u.id, 10, 86400);
  const ins = await env.DB.prepare(
    'INSERT INTO teacher_subjects (teacher_id, name, created_by, created_at) VALUES (?,?,?,?)'
  ).bind(id, name, u.id, Date.now()).run();
  await auditStaff(env, req, u, 'add_teacher_subject', 'teachers', id, name, {
    after: { subject: name },
  });
  return json({
    ok: true,
    id: (ins.meta && ins.meta.last_row_id) || 0,
    name,
    subjects: await teacherSubjects(env, t),
  });
}

/** 2.6.0：删附加科目。科目添加者、老师词条添加者或管理员可删（主科目不在这里删）。 */
async function removeTeacherSubject(req, env, id, sid) {
  const u = await requireActive(req, env);
  await ensureSubjectTable(env);
  const t = await env.DB.prepare(
    'SELECT id, name, subject, created_by FROM teachers WHERE id=?'
  ).bind(id).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这位老师');
  const row = await env.DB.prepare(
    'SELECT id, name, created_by FROM teacher_subjects WHERE id=? AND teacher_id=?'
  ).bind(sid, id).first();
  if (!row) throw new HttpError(404, 'not_found', '没有这个科目');

  const bySub = Number(row.created_by || 0);
  const byT = Number(t.created_by || 0);
  if (!isStaffUser(u) && !(bySub > 0 && bySub === u.id) && !(byT > 0 && byT === u.id)) {
    throw new HttpError(403, 'forbidden', '只有加这个科目的人、老师词条添加者或管理员能删');
  }
  await env.DB.prepare('DELETE FROM teacher_subjects WHERE id=?').bind(sid).run();
  await auditStaff(env, req, u, 'del_teacher_subject', 'teachers', id, row.name, {
    before: { subject: row.name },
  });
  return json({ ok: true, subjects: await teacherSubjects(env, t) });
}

async function saveReview(req, env) {
  // 管理员 / 运营管理员也是平台用户：这里只要求账号 active，不按 staff 角色拦截，
  // 他们同样可以给自己的老师评价（修改也只能改自己的）。
  const u = await requireActive(req, env);
  const b = await body(req);
  const teacherId = Number(b.teacher_id);
  const text = String(b.body || '').trim();
  const rating = Number(b.rating);
  if (!teacherId) throw new HttpError(400, 'bad_input', '缺少老师');
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) throw new HttpError(400, 'bad_rating', '请先选 1-5 颗星');
  // 2.3.0 起允许只打分不写文字（body 为空），写了就按老规矩校验
  if (text) {
    if (text.length < 5) throw new HttpError(400, 'too_short', '再多写几个字吧（至少 5 个字）');
    if (text.length > 2000) throw new HttpError(400, 'too_long', '评价最多 2000 字，删减一下再发吧');
    if (hasBadWord(text)) throw new HttpError(400, 'bad_word', '里面有不太合适的词，改一下再发吧');
  }

  const t = await env.DB.prepare("SELECT id FROM teachers WHERE id=? AND status='approved'").bind(teacherId).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这位老师');

  // 被管理员下架的评价不能靠「修改」自己恢复上架，避免审核形同虚设
  const old = await env.DB.prepare('SELECT status FROM reviews WHERE teacher_id=? AND user_id=?')
    .bind(teacherId, u.id).first();
  if (old && old.status === 'rejected') {
    throw new HttpError(403, 'rejected', '这条评价已被下架，不能自行修改；如有疑问请在反馈箱说明');
  }

  await cooldown(env, 'revcd:' + u.id, 5);
  await limit(env, 'review:' + u.id, 20, 86400);

  const now = Date.now();
  await env.DB.prepare(
    'INSERT INTO reviews (teacher_id, user_id, rating, body, status, created_at, updated_at) VALUES (?,?,?,?,?,?,?) ' +
      "ON CONFLICT(teacher_id,user_id) DO UPDATE SET rating=excluded.rating, body=excluded.body, status='approved', updated_at=excluded.updated_at"
  ).bind(teacherId, u.id, rating, text, 'approved', now, now).run();

  return json({ ok: true, message: '已发布' });
}

async function removeReview(req, env, id) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  const row = await env.DB.prepare('SELECT * FROM reviews WHERE id=?').bind(id).first();
  if (!row) throw new HttpError(404, 'not_found', '没有这条评价');
  if (row.user_id !== u.id && !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只能删自己的评价');
  await ensureLikeTables(env);
  await env.DB.prepare('DELETE FROM review_likes WHERE review_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM review_likes_first WHERE review_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM reviews WHERE id=?').bind(id).run();
  await auditStaff(env, req, u, 'delete_review', 'reviews', id, '删除老师评价', { before: row });
  return json({ ok: true });
}

async function createReply(req, env) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录再回复');
  if (statusOf(u) === 'banned') throw new HttpError(403, 'banned', '你的账号已被限制');
  const b = await body(req);
  const reviewId = Number(b.review_id);
  const text = String(b.body || '').trim();
  if (!reviewId) throw new HttpError(400, 'bad_input', '缺少评价');
  if (!text) throw new HttpError(400, 'too_short', '写几个字吧');
  if (text.length > 300) throw new HttpError(400, 'too_long', '回复最多 300 字');
  if (hasBadWord(text)) throw new HttpError(400, 'bad_word', '里面有不太合适的词，改一下再发吧');
  const r = await env.DB.prepare('SELECT id FROM reviews WHERE id=?').bind(reviewId).first();
  if (!r) throw new HttpError(404, 'not_found', '评价不存在');
  await limit(env, 'reply:' + u.id, 20, 600);
  await env.DB.prepare('INSERT INTO replies (review_id, user_id, body, status, created_at) VALUES (?,?,?,?,?)')
    .bind(reviewId, u.id, text, 'approved', Date.now()).run();
  return json({ ok: true });
}

async function removeReply(req, env, id) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  const row = await env.DB.prepare('SELECT * FROM replies WHERE id=?').bind(id).first();
  if (!row) throw new HttpError(404, 'not_found', '回复不存在');
  if (row.user_id !== u.id && !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只能删自己的回复');
  await env.DB.prepare('DELETE FROM replies WHERE id=?').bind(id).run();
  await auditStaff(env, req, u, 'delete_reply', 'replies', id, '删除老师评价回复', { before: row });
  return json({ ok: true });
}

// 「我的」页右上角小红点用：待处理反馈 + 待处理举报（管理员）；普通用户恒 0。
// 传 ?since=<客户端 last_seen 时间> 时，再返回比它新的消息分类计数供轻量轮询；
// 旧客户端不传 since 就不跑消息计数查询，响应保持原来的最小结构。
async function badgeCounts(req, env) {
  const u = await requireActive(req, env);
  let feedback = 0;
  let reports = 0;
  if (u.is_admin || u.is_ops) {
    const fbSql = u.is_admin
      ? "SELECT COUNT(*) AS n FROM feedback WHERE status='open'"
      : "SELECT COUNT(*) AS n FROM feedback WHERE status='open' AND source='ios'";
    const [fb, rp] = await Promise.all([
      env.DB.prepare(fbSql).first(),
      u.is_admin
        ? env.DB.prepare("SELECT COUNT(*) AS n FROM reports WHERE status='open'").first()
        : Promise.resolve({ n: 0 }),
    ]);
    feedback = Number((fb && fb.n) || 0);
    reports = Number((rp && rp.n) || 0);
  }
  const sinceRaw = new URL(req.url).searchParams.get('since');
  let since = null;
  if (sinceRaw !== null && String(sinceRaw).trim() !== '') {
    const n = Number(sinceRaw);
    if (Number.isFinite(n) && n >= 0) since = n;
  }
  if (since === null) return json({ ok: true, feedback, reports });
  await ensureLikeTables(env);
  await ensureFeedbackReplyTable(env);
  await ensureReportReplyTable(env);
  await ensureTitleTables(env);
  await ensureUserMessageTables(env);
  const clearedAt = await notificationClearedAt(env, u.id);
  const effectiveSince = Math.max(since, clearedAt);
  const replyQ =
    'SELECT COUNT(*) AS n FROM (' +
      "SELECT 1 FROM replies r JOIN reviews rv ON rv.id=r.review_id " +
      "JOIN users ru ON ru.id=r.user_id JOIN teachers t ON t.id=rv.teacher_id " +
      "WHERE rv.user_id=? AND r.user_id<>? AND r.status='approved' AND r.created_at>? " +
      'UNION ALL ' +
      "SELECT 1 FROM course_replies r JOIN course_reviews rv ON rv.id=r.review_id " +
      "JOIN users ru ON ru.id=r.user_id JOIN courses c ON c.id=rv.course_id " +
      "WHERE rv.user_id=? AND r.user_id<>? AND r.status='approved' AND r.created_at>? " +
      'UNION ALL ' +
      "SELECT 1 FROM feedback_replies fr JOIN feedback fb ON fb.id=fr.feedback_id " +
      'WHERE fb.user_id=? AND fr.admin_id<>? AND fr.created_at>? ' +
      'UNION ALL ' +
      "SELECT 1 FROM report_replies rr JOIN reports rp ON rp.id=rr.report_id " +
      'WHERE rp.user_id=? AND rr.admin_id<>? AND rr.created_at>?' +
    ')';
  const likeQ =
    'SELECT COUNT(*) AS n FROM (' +
      "SELECT 1 FROM review_likes l JOIN reviews rv ON rv.id=l.review_id " +
      "JOIN users ru ON ru.id=l.user_id JOIN teachers t ON t.id=rv.teacher_id " +
      "LEFT JOIN review_likes_first f ON f.user_id=l.user_id AND f.review_id=l.review_id " +
      "WHERE rv.user_id=? AND l.user_id<>? AND rv.status='approved' " +
      'AND COALESCE(f.first_at,l.created_at)>? ' +
      'UNION ALL ' +
      "SELECT 1 FROM course_review_likes l JOIN course_reviews rv ON rv.id=l.review_id " +
      "JOIN users ru ON ru.id=l.user_id JOIN courses c ON c.id=rv.course_id " +
      "LEFT JOIN course_review_likes_first f ON f.user_id=l.user_id AND f.review_id=l.review_id " +
      "WHERE rv.user_id=? AND l.user_id<>? AND rv.status='approved' " +
      'AND COALESCE(f.first_at,l.created_at)>?' +
    ')';
const [reply, like, ticket, dm, title] = await Promise.all([
    env.DB.prepare(replyQ).bind(
      u.id, u.id, effectiveSince, u.id, u.id, effectiveSince,
      u.id, u.id, effectiveSince, u.id, u.id, effectiveSince
    ).first(),
    env.DB.prepare(likeQ).bind(
      u.id, u.id, effectiveSince, u.id, u.id, effectiveSince
    ).first(),
    env.DB.prepare(
      'SELECT COUNT(*) AS n FROM ticket_ledger WHERE user_id=? AND delta>0 AND created_at>?'
    ).bind(u.id, effectiveSince).first(),
  env.DB.prepare(
    'SELECT COUNT(*) AS n FROM user_messages WHERE user_id=? AND from_admin=1 AND created_at>?'
  ).bind(u.id, effectiveSince).first(),
  env.DB.prepare(
    'SELECT COUNT(*) AS n FROM title_notices WHERE user_id=? AND created_at>?'
  ).bind(u.id, effectiveSince).first(),
]);
  const nReply = Number((reply && reply.n) || 0);
  const nLike = Number((like && like.n) || 0);
const nTicket = Number((ticket && ticket.n) || 0);
const nDm = Number((dm && dm.n) || 0);
const nTitle = Number((title && title.n) || 0);
return json({
  ok: true, feedback, reports,
  notif: { reply: nReply, like: nLike, ticket: nTicket, dm: nDm, title: nTitle, total: nReply + nLike + nTicket + nDm + nTitle },
});
}

/**
 * 首页两卡数字（2.4.5）。
 *
 * <p>原来 App 为了拿「多少位老师 / 多少门课」，去拉 /api/teachers?sort=avg 全量列表，
 * 每条还带「我的评价数」相关子查询，78 位老师光这一趟就够慢的，用完只取 .length。
 * 这里只跑两条 COUNT，返回体几十字节。</p>
 */
async function siteCounts(req, env) {
  const [t, c] = await Promise.all([
    env.DB.prepare("SELECT COUNT(*) AS n FROM teachers WHERE status='approved'").first(),
    env.DB.prepare("SELECT COUNT(*) AS n FROM courses WHERE status='approved'").first(),
  ]);
  return json({ ok: true, teachers: (t && t.n) || 0, courses: (c && c.n) || 0 });
}

// 我收到的回复（老师评价 + 课程评价合并，按时间倒序）。已读进度存客户端本地，
// 服务端不记已读状态——省一张表，换设备重新数一遍也无妨。
async function listNotifications(req, env) {
  const u = await requireActive(req, env);
  await ensureLikeTables(env);
  await ensureFeedbackReplyTable(env);
  await ensureReportReplyTable(env);
  await ensureTitleTables(env);
  await ensureUserMessageTables(env);
  const clearedAt = await notificationClearedAt(env, u.id);
  // D1 的 SQLite 把复合 SELECT 的段数卡在 5 段：第 6 段直接报
  // 「too many terms in compound SELECT」，整个接口 500（2.6.5 线上消息页就是这个原因）。
  // 所以拆成两条查询——评价相关 4 段 + 反馈/举报 2 段，再在 JS 里合并、按时间倒序取 100 条。
  const qA =
    "SELECT 't' AS src, r.id, r.body, r.created_at AS created_at, rv.id AS review_id, rv.body AS review_body, " +
    'ru.nickname AS nickname, ru.seq AS seq, t.name AS tname, NULL AS cname, rv.teacher_id AS teacher_id, NULL AS course_id ' +
    'FROM replies r JOIN reviews rv ON rv.id=r.review_id ' +
    'JOIN users ru ON ru.id=r.user_id JOIN teachers t ON t.id=rv.teacher_id ' +
    "WHERE rv.user_id=? AND r.user_id<>? AND r.status='approved' " +
    'UNION ALL ' +
    "SELECT 'c' AS src, r.id, r.body, r.created_at AS created_at, rv.id AS review_id, rv.body AS review_body, " +
    'ru.nickname AS nickname, ru.seq AS seq, NULL AS tname, c.name AS cname, NULL AS teacher_id, rv.course_id AS course_id ' +
    'FROM course_replies r JOIN course_reviews rv ON rv.id=r.review_id ' +
    'JOIN users ru ON ru.id=r.user_id JOIN courses c ON c.id=rv.course_id ' +
    "WHERE rv.user_id=? AND r.user_id<>? AND r.status='approved' " +
    'UNION ALL ' +
    "SELECT 'lt' AS src, NULL AS id, NULL AS body, COALESCE(f.first_at, l.created_at) AS created_at, rv.id AS review_id, rv.body AS review_body, " +
    'ru.nickname AS nickname, ru.seq AS seq, t.name AS tname, NULL AS cname, rv.teacher_id AS teacher_id, NULL AS course_id ' +
    'FROM review_likes l JOIN reviews rv ON rv.id=l.review_id ' +
    'JOIN users ru ON ru.id=l.user_id JOIN teachers t ON t.id=rv.teacher_id ' +
    'LEFT JOIN review_likes_first f ON f.user_id=l.user_id AND f.review_id=l.review_id ' +
    "WHERE rv.user_id=? AND l.user_id<>? AND rv.status='approved' " +
    'UNION ALL ' +
    "SELECT 'lc' AS src, NULL AS id, NULL AS body, COALESCE(f.first_at, l.created_at) AS created_at, rv.id AS review_id, rv.body AS review_body, " +
    'ru.nickname AS nickname, ru.seq AS seq, NULL AS tname, c.name AS cname, NULL AS teacher_id, rv.course_id AS course_id ' +
    'FROM course_review_likes l JOIN course_reviews rv ON rv.id=l.review_id ' +
    'JOIN users ru ON ru.id=l.user_id JOIN courses c ON c.id=rv.course_id ' +
    'LEFT JOIN course_review_likes_first f ON f.user_id=l.user_id AND f.review_id=l.review_id ' +
    "WHERE rv.user_id=? AND l.user_id<>? AND rv.status='approved' " +
    'ORDER BY created_at DESC LIMIT 100';
  const qB =
    "SELECT 'fr' AS src, fr.id, fr.body, fr.created_at AS created_at, fr.feedback_id AS review_id, fb.body AS review_body, " +
    "'哈威工具箱' AS nickname, 0 AS seq, NULL AS tname, NULL AS cname, NULL AS teacher_id, NULL AS course_id " +
    'FROM feedback_replies fr JOIN feedback fb ON fb.id=fr.feedback_id ' +
    // 2.4.5：只看别人发来的回复（管理员回复 / 管理员之后的再回复），自己追问的那条不用提醒自己
    'WHERE fb.user_id=? AND fr.admin_id<>? ' +
    'UNION ALL ' +
    // 2.6.3：举报也开回复。这里 review_id 列复用存 report_id，review_body 存举报理由。
    "SELECT 'rr' AS src, rr.id, rr.body, rr.created_at AS created_at, rp.id AS review_id, rp.reason AS review_body, " +
    "'哈威工具箱' AS nickname, 0 AS seq, t.name AS tname, NULL AS cname, rv.teacher_id AS teacher_id, NULL AS course_id " +
    'FROM report_replies rr JOIN reports rp ON rp.id=rr.report_id ' +
    'LEFT JOIN reviews rv ON rv.id=rp.review_id LEFT JOIN teachers t ON t.id=rv.teacher_id ' +
    'WHERE rp.user_id=? AND rr.admin_id<>? ' +
    'ORDER BY created_at DESC LIMIT 100';
  const rsA = await env.DB.prepare(qA)
    .bind(u.id, u.id, u.id, u.id, u.id, u.id, u.id, u.id)
    .all();
  const rsB = await env.DB.prepare(qB)
    .bind(u.id, u.id, u.id, u.id)
    .all();
  // 兑换券到账（反馈奖励 / 版本批量发放）：直接读流水，不走 UNION，避免挤占复合 SELECT 段数。
  const rsT = await env.DB.prepare(
    'SELECT id, delta, reason, source, source_ref, created_at FROM ticket_ledger ' +
      'WHERE user_id=? AND delta>0 ORDER BY id DESC LIMIT 100'
  ).bind(u.id).all();
  const ticketItems = (rsT.results || []).map((x) => ({
    src: 'tk',
    id: x.id,
    body: x.reason || '',
    created_at: x.created_at,
    review_id: null,
    review_body: '',
    nickname: '哈威工具箱',
    seq: 0,
    tname: null,
    cname: null,
    teacher_id: null,
    course_id: null,
    amount: Number(x.delta) || 0,
    ticket_source: x.source || '',
    ticket_ref: x.source_ref || '',
  }));
  // 管理员 ↔ 用户私信：双方消息都进消息中心；用户自己的回复不显示为“未读”。
const rsM = await env.DB.prepare(
  'SELECT id, from_admin, body, created_at FROM user_messages ' +
  'WHERE user_id=? ORDER BY id DESC LIMIT 100'
).bind(u.id).all();
  const dmItems = (rsM.results || []).map((x) => ({
    src: 'dm',
    id: x.id,
    body: x.body,
    created_at: x.created_at,
    review_id: null,
    review_body: '',
    nickname: '哈威工具箱',
    seq: 0,
    tname: null,
    cname: null,
    teacher_id: null,
    course_id: null,
  from_admin: Number(x.from_admin) || 0,
}));
const rsTi = await env.DB.prepare(
  'SELECT id, title_id, title_name, kind, source_ref, created_at FROM title_notices ' +
  'WHERE user_id=? ORDER BY id DESC LIMIT 100'
).bind(u.id).all();
const titleItems = (rsTi.results || []).map((x) => ({
  src: 'ti',
  id: x.id,
  body: '你获得了称号「' + (x.title_name || '') + '」',
  created_at: x.created_at,
  review_id: null,
  review_body: '',
  nickname: '哈威工具箱',
  seq: 0,
  tname: null,
  cname: null,
  teacher_id: null,
  course_id: null,
  title_id: Number(x.title_id || 0),
  title_name: x.title_name || '',
  title_kind: x.kind || '',
}));
const merged = (rsA.results || []).concat(rsB.results || [], ticketItems, dmItems, titleItems)
    .filter((x) => (x.created_at || 0) > clearedAt)
    .sort((x, y) => (y.created_at || 0) - (x.created_at || 0))
    .slice(0, 100);
  const items = merged.map((x) => ({
    src: x.src,
    reply_id: x.id,
    body: x.body,
    created_at: x.created_at,
    // 举报线程：review_id 列存的是 report_id，对外要把它挪到 report_id，
    // 免得客户端把举报 id 当成评价 id 去拼详情链接。
    review_id: x.src === 'rr' ? null : x.review_id,
    review_body: x.review_body,
    nickname: x.nickname,
    seq: x.seq,
    place: x.cname || x.tname || '',
    // 2.5.0：带上定位字段，客户端点消息可直接打开对应老师/课程详情
    teacher_id: x.teacher_id || null,
    course_id: x.course_id || null,
    // 反馈线程：src='fr' 时 review_id 存的就是 feedback_id（UNION 各分支列数必须一致，
    // 所以复用这一列而不是另加一列）。App 从这个 id 直接回那条反馈。
    feedback_id: x.src === 'fr' ? (x.review_id || null) : null,
    // 举报线程同理，用 report_id 标明是哪条举报；举报只做管理员→举报人单向，客户端不给追问入口
    report_id: x.src === 'rr' ? (x.review_id || null) : null,
    amount: x.src === 'tk' ? (x.amount || 0) : 0,
    ticket_source: x.src === 'tk' ? (x.ticket_source || '') : '',
  ticket_ref: x.src === 'tk' ? (x.ticket_ref || '') : '',
  from_admin: x.src === 'dm' ? (x.from_admin ? 1 : 0) : 0,
  title_id: x.src === 'ti' ? (x.title_id || 0) : 0,
  title_name: x.src === 'ti' ? (x.title_name || '') : '',
  title_kind: x.src === 'ti' ? (x.title_kind || '') : '',
}));
  // 2.5.8：管理员把反馈整理掉了（status='deleted'）之后，消息照旧留着，但不该再显示
  // 「继续回复」——那条线程管理员已经不看了，回了也没人看。
  const fids = items.filter((x) => x.src === 'fr' && x.feedback_id).map((x) => x.feedback_id);
  if (fids.length) {
    const fs = await env.DB.prepare(
      'SELECT id, status FROM feedback WHERE id IN (' + fids.map(() => '?').join(',') + ')'
    ).bind(...fids).all();
    const closed = {};
    for (const r of fs.results || []) if (r.status === 'deleted') closed[r.id] = 1;
    for (const x of items) if (x.src === 'fr') x.fb_closed = closed[x.feedback_id] ? 1 : 0;
  }
  return json({ ok: true, items });
}

// 一键清空消息：只记录每个用户自己的清空时间，不删除回复、点赞、反馈、私信原文。
async function clearNotifications(req, env) {
  const u = await requireActive(req, env);
  await ensureUserMessageTables(env);
  const now = Date.now();
  await env.DB.prepare(
    'INSERT INTO user_notification_state (user_id,cleared_at) VALUES (?,?) ' +
      'ON CONFLICT(user_id) DO UPDATE SET cleared_at=excluded.cleared_at'
  ).bind(u.id, now).run();
  return json({ ok: true, cleared_at: now });
}

// 用户查看管理员私信会话（只返回清空时间之后的消息）。
async function listUserMessages(req, env) {
  const u = await requireActive(req, env);
  await ensureUserMessageTables(env);
  const clearedAt = await notificationClearedAt(env, u.id);
  const rs = await env.DB.prepare(
    'SELECT id, from_admin, body, created_at FROM user_messages ' +
      'WHERE user_id=? AND created_at>? ORDER BY id ASC LIMIT 500'
  ).bind(u.id, clearedAt).all();
  const admin = await env.DB.prepare(
    'SELECT 1 FROM user_messages WHERE user_id=? AND from_admin=1 LIMIT 1'
  ).bind(u.id).first();
  return json({ ok: true, messages: rs.results || [], can_reply: !!admin });
}

// 用户回复管理员：必须先有管理员发起的消息，不能用户先开一个会话。
async function replyUserMessage(req, env) {
  const u = await requireActive(req, env);
  const b = await body(req);
  const text = cleanUserMessage(b.body);
  await ensureUserMessageTables(env);
  const admin = await env.DB.prepare(
    'SELECT 1 FROM user_messages WHERE user_id=? AND from_admin=1 LIMIT 1'
  ).bind(u.id).first();
  if (!admin) throw new HttpError(403, 'not_started', '管理员还没有给你发过消息，暂时不能回复');
  await limit(env, 'usermsg:' + u.id, 30, 86400);
  const now = Date.now();
  const r = await env.DB.prepare(
    'INSERT INTO user_messages (user_id,from_admin,body,admin_id,created_at) VALUES (?,0,?,NULL,?)'
  ).bind(u.id, text, now).run();
  return json({
    ok: true,
    message: { id: r.meta.last_row_id, from_admin: 0, body: text, created_at: now },
  });
}

async function adminMessageThread(env, uid) {
  const target = await env.DB.prepare(
    'SELECT id, nickname, seq, status, is_admin, is_ops FROM users WHERE id=?'
  ).bind(uid).first();
  if (!target) throw new HttpError(404, 'not_found', '这个用户不存在');
  await ensureUserMessageTables(env);
  const rs = await env.DB.prepare(
    'SELECT id, from_admin, body, created_at, admin_id FROM user_messages ' +
      'WHERE user_id=? ORDER BY id ASC LIMIT 500'
  ).bind(uid).all();
  return json({ ok: true, user: target, messages: rs.results || [] });
}

async function adminSendMessage(req, env, uid, actorUser) {
  if (actorUser && !actorUser.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能发消息');
  const target = await env.DB.prepare('SELECT id, nickname FROM users WHERE id=?').bind(uid).first();
  if (!target) throw new HttpError(404, 'not_found', '这个用户不存在');
  const b = await body(req);
  const text = cleanUserMessage(b.body);
  await ensureUserMessageTables(env);
  const now = Date.now();
  const r = await env.DB.prepare(
    'INSERT INTO user_messages (user_id,from_admin,body,admin_id,created_at) VALUES (?,1,?,?,?)'
  ).bind(uid, text, actorUser ? actorUser.id : null, now).run();
  await auditStaff(env, req, actorUser, 'send_user_message', 'users', uid, '发送管理员消息', {
    after: { message_id: r.meta.last_row_id },
  });
  return json({
    ok: true,
    message: { id: r.meta.last_row_id, from_admin: 1, body: text, created_at: now },
  });
}

async function sessionAdminMessage(req, env, uid, method) {
  const u = await currentUser(req, env);
  if (!u || !isAdminUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能管理成员消息');
  if (method === 'GET') return adminMessageThread(env, uid);
  return adminSendMessage(req, env, uid, u);
}

// 点赞表懒建：表在 D1 里不存在时首次用到自动补，之后每个隔离实例只跑一次。
// 免得要求管理员去 D1 控制台手动执行 SQL——那一步总要忘。
let likesReady = false;
async function ensureLikeTables(env) {
  if (likesReady) return;
  await env.DB.batch([
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS review_likes (' +
        'user_id INTEGER NOT NULL, review_id INTEGER NOT NULL, created_at INTEGER NOT NULL, ' +
        'PRIMARY KEY (user_id, review_id))'
    ),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS course_review_likes (' +
        'user_id INTEGER NOT NULL, review_id INTEGER NOT NULL, created_at INTEGER NOT NULL, ' +
        'PRIMARY KEY (user_id, review_id))'
    ),
    // 「首次点赞」表：unlike 不删。通知时间取首次点赞，反复 toggle 不会把
    // 已读过的通知重新变成未读（created_at 刷新是老病根）
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS review_likes_first (' +
        'user_id INTEGER NOT NULL, review_id INTEGER NOT NULL, first_at INTEGER NOT NULL, ' +
        'PRIMARY KEY (user_id, review_id))'
    ),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS course_review_likes_first (' +
        'user_id INTEGER NOT NULL, review_id INTEGER NOT NULL, first_at INTEGER NOT NULL, ' +
        'PRIMARY KEY (user_id, review_id))'
    ),
  ]);
  likesReady = true;
}

// 点赞/取消点赞（toggle）。再点一次就取消，计数现查现算不存冗余。
async function toggleLike(req, env, src, id) {
  await ensureLikeTables(env);
  const u = await requireActive(req, env);
  const table = src === 't' ? 'review_likes' : 'course_review_likes';
  const rvTable = src === 't' ? 'reviews' : 'course_reviews';
  const gone = await env.DB.prepare('DELETE FROM ' + table + ' WHERE user_id=? AND review_id=?')
    .bind(u.id, id)
    .run();
  if (gone.meta && gone.meta.changes > 0) {
    const c = await env.DB.prepare('SELECT COUNT(*) AS n FROM ' + table + ' WHERE review_id=?').bind(id).first();
    return json({ ok: true, liked: false, likes: c.n });
  }
  const rv = await env.DB.prepare(
    'SELECT id, user_id FROM ' + rvTable + " WHERE id=? AND status='approved'"
  ).bind(id).first();
  if (!rv) throw new HttpError(404, 'not_found', '评价不存在');
  // 允许给自己点赞（2.3.0 起）；通知聚合仍排除自己，自己赞自己不产生通知
  await limit(env, (src === 't' ? 'like:' : 'clike:') + u.id, 30, 600);
  const now = Date.now();
  await env.DB.prepare('INSERT INTO ' + table + ' (user_id, review_id, created_at) VALUES (?,?,?)')
    .bind(u.id, id, now)
    .run();
  // 首次点赞时间永久留档：unlike 不删，重新点赞 INSERT OR IGNORE 不覆盖
  await env.DB.prepare('INSERT OR IGNORE INTO ' + table + '_first (user_id, review_id, first_at) VALUES (?,?,?)')
    .bind(u.id, id, now)
    .run();
  const c = await env.DB.prepare('SELECT COUNT(*) AS n FROM ' + table + ' WHERE review_id=?').bind(id).first();
  return json({ ok: true, liked: true, likes: c.n });
}

async function adminBootstrap(req, env) {
  const token = req.headers.get('x-admin-token') || '';
  if (!safeEqual(token, env.ADMIN_TOKEN)) throw new HttpError(401, 'unauthorized', '管理口令不对');
  const b = await body(req);
  const nickname = cleanNickname(b.nickname);
  const password = String(b.password || '');
  if (password.length < 8) throw new HttpError(400, 'weak_password', '密码至少 8 位');
  const sidHash = await hmacHex('nick:' + nickname, env.SID_PEPPER);
  const salt = randomB64(16);
  const pwHash = await pbkdf2(password, salt);
  const exist = await env.DB.prepare('SELECT id FROM users WHERE sid_hash=?').bind(sidHash).first();
  if (exist) {
    await env.DB.prepare("UPDATE users SET pw_hash=?, pw_salt=?, is_admin=1, status='active' WHERE id=?")
      .bind(pwHash, salt, exist.id).run();
    await auditStaff(env, req, null, 'admin_bootstrap', 'users', exist.id, 'update', {
      after: { is_admin: 1, nickname },
    });
    return json({ ok: true, id: exist.id, updated: true });
  }
  const seqRow = await env.DB.prepare('SELECT COALESCE(MAX(seq),0)+1 AS n FROM users').first();
  const seq = seqRow && seqRow.n ? seqRow.n : 1;
  const r = await env.DB.prepare(
    'INSERT INTO users (sid_hash, sid_tail, email_hash, email_enc, nickname, realname_enc, pw_hash, pw_salt, status, is_admin, seq, created_at) ' +
      'VALUES (?,?,?,?,?,?,?,?,?,?,?,?)'
  ).bind(sidHash, nickname.slice(-2), 'na:' + sidHash, '', nickname, null, pwHash, salt, 'active', 1, seq, Date.now()).run();
  const newId = Number(r.meta.last_row_id);
  await auditStaff(env, req, null, 'admin_bootstrap', 'users', newId, 'create', {
    after: { is_admin: 1, nickname },
  });
  return json({ ok: true, id: newId, created: true });
}

// 配一个“运营管理员”账号：不是 is_admin，只拿 is_ops 权限。
// 由拥有 ADMIN_TOKEN 的所有者在服务端创建；同样只接受新的独立昵称，避免误改正式管理员。
async function opsBootstrap(req, env) {
  const token = req.headers.get('x-admin-token') || '';
  if (!safeEqual(token, env.ADMIN_TOKEN)) throw new HttpError(401, 'unauthorized', '管理口令不对');
  await ensureOpsSchema(env);
  const b = await body(req);
  const nickname = cleanNickname(b.nickname);
  const password = String(b.password || '');
  if (password.length < 8) throw new HttpError(400, 'weak_password', '密码至少 8 位');
  const sidHash = await hmacHex('nick:' + nickname, env.SID_PEPPER);
  const salt = randomB64(16);
  const pwHash = await pbkdf2(password, salt);
  const exist = await env.DB.prepare('SELECT id, is_admin, is_ops, seq FROM users WHERE sid_hash=?').bind(sidHash).first();
  let id = 0;
  let created = false;
  if (exist) {
    if (Number(exist.is_admin || 0)) {
      throw new HttpError(409, 'nickname_is_admin', '这个昵称已经是管理员，请换一个昵称');
    }
    id = exist.id;
    let seq = exist.seq;
    if (seq == null) {
      const seqRow = await env.DB.prepare('SELECT COALESCE(MAX(seq),0)+1 AS n FROM users').first();
      seq = seqRow && seqRow.n ? seqRow.n : 1;
      await env.DB.prepare(
        "UPDATE users SET pw_hash=?, pw_salt=?, is_ops=1, status='active', seq=? WHERE id=?"
      ).bind(pwHash, salt, seq, id).run();
    } else {
      await env.DB.prepare(
        "UPDATE users SET pw_hash=?, pw_salt=?, is_ops=1, status='active' WHERE id=?"
      ).bind(pwHash, salt, id).run();
    }
  } else {
    const seqRow = await env.DB.prepare('SELECT COALESCE(MAX(seq),0)+1 AS n FROM users').first();
    const seq = seqRow && seqRow.n ? seqRow.n : 1;
    const r = await env.DB.prepare(
      'INSERT INTO users (sid_hash, sid_tail, email_hash, email_enc, nickname, realname_enc, pw_hash, pw_salt, status, is_admin, is_ops, seq, created_at) ' +
        'VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)'
    ).bind(sidHash, nickname.slice(-2), 'na:' + sidHash, '', nickname, null, pwHash, salt, 'active', 0, 1, seq, Date.now()).run();
    id = Number((r.meta && r.meta.last_row_id) || 0);
    created = true;
  }
  await auditStaff(env, req, null, 'ops_bootstrap', 'users', id, created ? 'created=' + id : 'updated=' + id, {
    after: { id, nickname, is_ops: 1, created },
  });
  return json({ ok: true, id, created, updated: !created, role: 'ops' });
}

async function deleteTeacher(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能删老师');
  const t = await env.DB.prepare('SELECT id, name FROM teachers WHERE id=?').bind(id).first();
  if (!t) throw new HttpError(404, 'not_found', '没有这位老师');
  await ensureLikeTables(env);
  await ensureAvatarTable(env);
  await ensureSubjectTable(env);
  await env.DB.prepare('DELETE FROM teacher_subjects WHERE teacher_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM review_likes WHERE review_id IN (SELECT id FROM reviews WHERE teacher_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM review_likes_first WHERE review_id IN (SELECT id FROM reviews WHERE teacher_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM replies WHERE review_id IN (SELECT id FROM reviews WHERE teacher_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM reviews WHERE teacher_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM teachers WHERE id=?').bind(id).run();
  await audit(env, 'admin:' + u.id, 'delete_teacher', 'teachers', String(id) + ':' + t.name);
  return json({ ok: true, name: t.name });
}

/* 合并重复老师：把 src 的评价/回复/点赞全部并入 id（保留方），src 标记 merged 不再出现在列表。
   同一人在两边都评过：文字并成一条（〔合并自重复条目〕分隔），评分保留保留方的、缺了用被并方的。
   2.4.0 新增。 */
async function mergeTeacher(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能合并老师');
  const b = await body(req);
  const src = Number(b.absorb_id || 0);
  if (!src || src === id) throw new HttpError(400, 'bad_request', 'absorb_id 不能为空，也不能等于保留方');
  const tgt = await env.DB.prepare("SELECT id, name, subject, created_by FROM teachers WHERE id=? AND status='approved'").bind(id).first();
  if (!tgt) throw new HttpError(404, 'not_found', '保留的老师不存在或不是已上架状态');
  const srcT = await env.DB.prepare('SELECT id, name, subject, created_by, status FROM teachers WHERE id=?').bind(src).first();
  if (!srcT) throw new HttpError(404, 'not_found', '要合并的老师不存在');
  if (srcT.status !== 'approved') {
    throw new HttpError(400, 'bad_request', '要合并的老师必须是已上架状态（当前：' + srcT.status + '）');
  }

  const now = Date.now();
  // 1) 冲突用户（两边都评过）：源条目文字并进目标条目，评分 COALESCE
  const r1 = await env.DB.prepare(
    'UPDATE reviews SET ' +
      "body = body || char(10) || char(10) || '〔合并自重复条目〕' || char(10) || " +
      '(SELECT r2.body FROM reviews r2 WHERE r2.teacher_id=? AND r2.user_id=reviews.user_id), ' +
      'rating = COALESCE(rating, (SELECT r2.rating FROM reviews r2 WHERE r2.teacher_id=? AND r2.user_id=reviews.user_id)), ' +
      'updated_at = ? ' +
      'WHERE teacher_id=? AND user_id IN (SELECT user_id FROM reviews WHERE teacher_id=?)'
  ).bind(src, src, now, id, src).run();
  const merged = r1.meta.changes || 0;
  // 2) 将被删除的源条目下的回复挪到目标条目（按评价作者对应；reply 不动 user_id，作者不变）
  await env.DB.prepare(
    'UPDATE replies SET review_id = (' +
      'SELECT t2.id FROM reviews t2 WHERE t2.teacher_id=? AND ' +
      't2.user_id = (SELECT s.user_id FROM reviews s WHERE s.id = replies.review_id)) ' +
      'WHERE review_id IN (SELECT id FROM reviews WHERE teacher_id=? AND ' +
      'user_id IN (SELECT user_id FROM reviews WHERE teacher_id=?))'
  ).bind(id, src, id).run();
  // 3) 删冲突源条目（引用它们的 reports 随 CASCADE 清掉）
  await env.DB.prepare(
    'DELETE FROM reviews WHERE teacher_id=? AND user_id IN (SELECT user_id FROM reviews WHERE teacher_id=?)'
  ).bind(src, id).run();
  // 4) 其余条目整行搬过去（id 不变，回复/点赞/举报自动跟着走，不会撞 UNIQUE）
  const r2 = await env.DB.prepare('UPDATE reviews SET teacher_id=? WHERE teacher_id=?').bind(id, src).run();
  const moved = r2.meta.changes || 0;
  // 4.5) 科目并集：主科目 + 附加科目全搬过来，重名跳过（2.6.0）
  await ensureSubjectTable(env);
  const tgtSubs = await teacherSubjects(env, { ...tgt, id });
  const srcSubs = await teacherSubjects(env, { ...srcT, id: src });
  const haveSub = {};
  for (const s of tgtSubs) haveSub[s.name.toLowerCase()] = 1;
  for (const s of srcSubs) {
    const k = s.name.toLowerCase();
    if (haveSub[k]) continue;
    haveSub[k] = 1;
    await env.DB.prepare(
      'INSERT INTO teacher_subjects (teacher_id, name, created_by, created_at) VALUES (?,?,?,?)'
    ).bind(id, s.name, s.created_by || null, Date.now()).run();
  }
  await env.DB.prepare('DELETE FROM teacher_subjects WHERE teacher_id=?').bind(src).run();
  // 保留方没有主科目时，借源条目的主科目当主科目
  if (!tgt.subject && srcT.subject) {
    await env.DB.prepare('UPDATE teachers SET subject=? WHERE id=?').bind(srcT.subject, id).run();
  }
  // 5) 标记 merged（建库时预留的字段），列表只查 approved 所以自动消失
  await env.DB.prepare("UPDATE teachers SET status='merged', merged_into=? WHERE id=?").bind(id, src).run();
  await audit(env, 'admin:' + u.id, 'merge_teacher', 'teachers',
    src + '(' + srcT.name + ') -> ' + id + '(' + tgt.name + ') merged=' + merged + ' moved=' + moved);
  return json({ ok: true, merged, moved, kept: tgt.name });
}

/* ------------------------------ 课程评价 ------------------------------ */

async function listCourses(req, env, sort, dir) {
  const me = await currentUser(req, env);
  const myId = me ? me.id : 0;
  const asc = dir === 'asc';
  const mineSel =
    "(SELECT COUNT(*) FROM course_reviews mr WHERE mr.course_id=c.id AND mr.user_id=" +
    myId +
    " AND mr.status='approved') AS mine, ";
  const order =
    sort === 'count'
      ? (asc
          ? 'n ASC, (avg_rating IS NULL) ASC, avg_rating ASC, c.id ASC'
          : 'n DESC, (avg_rating IS NULL) ASC, avg_rating DESC, c.id ASC')
      : sort === 'new'
        ? (asc
            ? "COALESCE(MAX(CASE WHEN r.status='approved' THEN r.updated_at END), c.created_at) ASC, c.id ASC"
            : "COALESCE(MAX(CASE WHEN r.status='approved' THEN r.updated_at END), c.created_at) DESC, c.id ASC")
        : sort === 'mine'
          ? '(mine > 0) ASC, (avg_rating IS NULL) ASC, avg_rating DESC, n DESC, c.id ASC'
          : (asc
              ? '(avg_rating IS NULL) ASC, avg_rating ASC, n ASC, c.id ASC'
              : '(avg_rating IS NULL) ASC, avg_rating DESC, n DESC, c.id ASC');
  const rs = await env.DB.prepare(
    'SELECT c.id, c.name, c.hours, c.score_parts, c.majors, c.created_at, c.created_by, ' + mineSel +
      "SUM(CASE WHEN r.status='approved' THEN 1 ELSE 0 END) AS n, " +
      "AVG(CASE WHEN r.status='approved' THEN r.rating END) AS avg_rating, " +
      "MAX(CASE WHEN r.status='approved' THEN r.updated_at END) AS last_at " +
      'FROM courses c LEFT JOIN course_reviews r ON r.course_id=c.id ' +
      "WHERE c.status='approved' GROUP BY c.id ORDER BY " + order
  ).all();
  const courses = (rs.results || []).map((c) => ({
    id: c.id,
    name: c.name,
    hours: c.hours,
    score_parts: c.score_parts,
    majors: c.majors,
    n: c.n || 0,
    avg: c.avg_rating == null ? null : Math.round(c.avg_rating * 10) / 10,
    avg_raw: c.avg_rating == null ? null : c.avg_rating,
    last_at: c.last_at || c.created_at || null, // 决定 #3：无评价回落创建时间
    last_at_raw: c.last_at || null,
      created_by: c.created_by,
      mine: (c.mine || 0) > 0,
  }));
  return json({ ok: true, courses });
}

async function importCourses(req, env) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能批量导入');
  const b = await body(req);
  const lines = String(b.text || '')
    .split(/\r?\n/)
    .map((s) => s.trim())
    .filter(Boolean);
  if (!lines.length) throw new HttpError(400, 'empty', '没有可导入的内容');
  if (lines.length > 300) throw new HttpError(400, 'too_many', '一次最多 300 门，分几次导');
  const created = [];
  const skipped = [];
  const invalid = [];
  const seen = {};
  for (const name of lines) {
    if (name.length < 2 || name.length > 40 || /[<>\r\n]/.test(name) || hasBadWord(name)) {
      invalid.push(name);
      continue;
    }
    if (seen[name]) { skipped.push(name); continue; }
    seen[name] = 1;
    const dup = await env.DB.prepare('SELECT id FROM courses WHERE name=?').bind(name).first();
    if (dup) { skipped.push(name); continue; }
    await env.DB.prepare(
      "INSERT INTO courses (name, hours, score_parts, majors, status, created_by, created_at) VALUES (?,NULL,NULL,NULL,'approved',?,?)"
    ).bind(name, u.id, Date.now()).run();
    created.push(name);
  }
  await audit(env, 'admin:' + u.id, 'import_courses', 'courses', 'created=' + created.length + ' skipped=' + skipped.length);
  return json({
    ok: true,
    created: created.length,
    skipped: skipped.length,
    invalid: invalid.length,
    created_names: created.slice(0, 100),
    skipped_names: skipped.slice(0, 100),
    invalid_names: invalid.slice(0, 100),
  });
}
async function updateCourse(req, env, id) {
  const u = await requireActive(req, env);
  const c = await env.DB.prepare(
    'SELECT id, name, hours, score_parts, majors, created_by FROM courses WHERE id=?'
  ).bind(id).first();
  if (!c) throw new HttpError(404, 'not_found', '没有这门课程');
  if (!isStaffUser(u) && c.created_by !== u.id) {
    throw new HttpError(403, 'forbidden', '只有添加者或管理员能改这门课');
  }
  const b = await body(req);
  let name = c.name;
  let hours = c.hours;
  let scoreParts = c.score_parts;
  let majors = c.majors;
  if (b.name !== undefined) {
    name = String(b.name || '').trim();
    if (name.length < 2 || name.length > 40) throw new HttpError(400, 'bad_name', '课程名 2-40 个字');
    if (/[<>\r\n]/.test(name)) throw new HttpError(400, 'bad_name', '课程名里有奇怪的字符');
    if (hasBadWord(name)) throw new HttpError(400, 'bad_word', '这个名字不太合适');
    if (name !== c.name) {
      const dup = await env.DB.prepare('SELECT id FROM courses WHERE name=? AND id<>?').bind(name, id).first();
      if (dup) throw new HttpError(409, 'duplicate', '已有同名课程；若确实是不同专业的两门同名课，请把专业写进课程名，例如「大学物理（机械）」');
    }
  }
  if (b.hours !== undefined) {
    if (b.hours === null || String(b.hours).trim() === '') {
      hours = null;
    } else {
      hours = Number(b.hours);
      if (!Number.isInteger(hours) || hours < 1 || hours > 300) throw new HttpError(400, 'bad_hours', '课时填 1-300 的整数');
    }
  }
  if (b.score_parts !== undefined) {
    scoreParts = String(b.score_parts || '').trim();
    if (scoreParts.length > 60) throw new HttpError(400, 'bad_parts', '分数构成最多 60 个字');
    if (/[<>\r\n]/.test(scoreParts)) throw new HttpError(400, 'bad_input', '填写内容里有奇怪的字符');
    scoreParts = scoreParts || null;
  }
  if (b.majors !== undefined) {
    majors = String(b.majors || '').trim();
    if (majors.length > 60) throw new HttpError(400, 'bad_majors', '适用专业最多 60 个字');
    if (/[<>\r\n]/.test(majors)) throw new HttpError(400, 'bad_input', '填写内容里有奇怪的字符');
    majors = majors || null;
  }
  await env.DB.prepare('UPDATE courses SET name=?, hours=?, score_parts=?, majors=? WHERE id=?')
    .bind(name, hours, scoreParts, majors, id)
    .run();
  await auditStaff(env, req, u, 'update_course', 'courses', id, name, {
    before: { name: c.name, hours: c.hours, score_parts: c.score_parts, majors: c.majors },
    after: { name, hours, score_parts: scoreParts, majors },
  });
  return json({ ok: true, course: { id, name, hours, score_parts: scoreParts, majors } });
}
async function courseDetail(req, env, id, sort) {
  const c = await env.DB.prepare(
    "SELECT id, name, hours, score_parts, majors, created_by, created_at FROM courses WHERE id=? AND status='approved'"
  )
    .bind(id)
    .first();
  if (!c) throw new HttpError(404, 'not_found', '没有这门课程');
  await ensureLikeTables(env);
  await ensureAvatarTable(env);
  const me = await currentUser(req, env);
  // 2.4.2 详情页评价排序：sort=time 时间优先（自己的照样置顶），默认热度（点赞多在前）
  const order = sort === 'time'
    ? 'ORDER BY (r.user_id=?) DESC, r.updated_at DESC LIMIT 200'
    : 'ORDER BY (r.user_id=?) DESC, (r.body=\'\') ASC, likes DESC, r.updated_at DESC LIMIT 200';
  const rs = await env.DB.prepare(
    'SELECT r.id, r.body, r.rating, r.created_at, r.updated_at, r.user_id, u.nickname, u.seq, ' +
      '(SELECT ver FROM avatars av WHERE av.user_id=u.id) AS avatar_ver, ' +
      '(SELECT COUNT(*) FROM course_review_likes l WHERE l.review_id=r.id) AS likes, ' +
      'EXISTS(SELECT 1 FROM course_review_likes l2 WHERE l2.review_id=r.id AND l2.user_id=?) AS liked ' +
      'FROM course_reviews r JOIN users u ON u.id=r.user_id ' +
      "WHERE r.course_id=? AND r.status='approved' " +
      order
  )
    .bind(me ? me.id : 0, id, me ? me.id : 0)
    .all();
  const rows = rs.results || [];
  const ids = rows.map((r) => r.id);
  const byReview = {};
  if (ids.length) {
    const q = await env.DB.prepare(
      'SELECT p.id, p.review_id, p.user_id, p.body, p.created_at, u.nickname, u.seq, ' +
        '(SELECT ver FROM avatars av WHERE av.user_id=u.id) AS avatar_ver ' +
        'FROM course_replies p JOIN users u ON u.id=p.user_id ' +
        'WHERE p.review_id IN (' +
        ids.map(() => '?').join(',') +
        ') ORDER BY p.id ASC'
    )
      .bind(...ids)
      .all();
    for (const p of q.results || []) {
      (byReview[p.review_id] = byReview[p.review_id] || []).push(p);
    }
  }
  for (const r of rows) r.replies = byReview[r.id] || [];
  const titleRows = rows.slice();
  for (const r of rows) for (const p of r.replies) titleRows.push(p);
  await attachTitles(env, titleRows, 'user_id');
  let sum = 0;
  let cnt = 0;
  const distribution = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 };
  for (const r of rows) {
    if (r.rating) {
      sum += r.rating;
      cnt++;
      distribution[r.rating] = (distribution[r.rating] || 0) + 1;
    }
  }
  return json({
    ok: true,
    course: c,
    average: cnt ? Math.round((sum / cnt) * 10) / 10 : null,
    rating_count: cnt,
    distribution,
    reviews: rows,
  });
}

async function createCourse(req, env) {
  const u = await requireActive(req, env);
  const b = await body(req);
  const name = String(b.name || '').trim();
  const scoreParts = String(b.score_parts || '').trim();
  const majors = String(b.majors || '').trim();

  if (name.length < 2 || name.length > 40) throw new HttpError(400, 'bad_name', '课程名 2-40 个字');
  if (/[<>\r\n]/.test(name)) throw new HttpError(400, 'bad_name', '课程名里有奇怪的字符');
  if (hasBadWord(name)) throw new HttpError(400, 'bad_word', '这个名字不太合适');

  let hours = null;
  const rawHours = b.hours;
  if (rawHours !== undefined && rawHours !== null && String(rawHours).trim() !== '') {
    hours = Number(rawHours);
    if (!Number.isInteger(hours) || hours < 1 || hours > 300) {
      throw new HttpError(400, 'bad_hours', '课时填 1-300 的整数');
    }
  }
  if (scoreParts.length > 60) throw new HttpError(400, 'bad_parts', '分数构成最多 60 个字');
  if (majors.length > 60) throw new HttpError(400, 'bad_majors', '适用专业最多 60 个字');
  if (/[<>\r\n]/.test(scoreParts) || /[<>\r\n]/.test(majors)) {
    throw new HttpError(400, 'bad_input', '填写内容里有奇怪的字符');
  }

  await limit(env, 'course:' + u.id, 5, 86400);

  const dup = await env.DB.prepare('SELECT id FROM courses WHERE name=?').bind(name).first();
  if (dup) throw new HttpError(409, 'duplicate', COURSE_DUP_MSG);

  try {
    // 2.4.5：把新课程 id 还回去，App 添加成功后直接跳评价页
    const ins = await env.DB.prepare(
      "INSERT INTO courses (name, hours, score_parts, majors, status, created_by, created_at) VALUES (?,?,?,?,'approved',?,?)"
    )
      .bind(name, hours, scoreParts || null, majors || null, u.id, Date.now())
      .run();
    return json({
      ok: true,
      message: '已添加',
      id: (ins.meta && ins.meta.last_row_id) || null,
      name,
    });
  } catch (e) {
    // 并发下唯一索引兜底，仍然给同一句 409
    if (String((e && e.message) || '').toUpperCase().includes('UNIQUE')) {
      throw new HttpError(409, 'duplicate', COURSE_DUP_MSG);
    }
    throw e;
  }
}

async function saveCourseReview(req, env) {
  // 同 saveReview：运营管理员拥有普通用户的课程评价权限，不能因为 is_ops 拒绝。
  const u = await requireActive(req, env);
  const b = await body(req);
  const courseId = Number(b.course_id);
  const text = String(b.body || '').trim();
  const rating = Number(b.rating);
  if (!courseId) throw new HttpError(400, 'bad_input', '缺少课程');
  if (!Number.isInteger(rating) || rating < 1 || rating > 5) throw new HttpError(400, 'bad_rating', '请先选 1-5 颗星');
  // 2.3.0 起允许只打分不写文字（body 为空），写了就按老规矩校验
  if (text) {
    if (text.length < 5) throw new HttpError(400, 'too_short', '再多写几个字吧（至少 5 个字）');
    if (text.length > 2000) throw new HttpError(400, 'too_long', '评价最多 2000 字，删减一下再发吧');
    if (hasBadWord(text)) throw new HttpError(400, 'bad_word', '里面有不太合适的词，改一下再发吧');
  }

  const c = await env.DB.prepare("SELECT id FROM courses WHERE id=? AND status='approved'").bind(courseId).first();
  if (!c) throw new HttpError(404, 'not_found', '没有这门课程');

  const old = await env.DB.prepare('SELECT status FROM course_reviews WHERE course_id=? AND user_id=?')
    .bind(courseId, u.id).first();
  if (old && old.status === 'rejected') {
    throw new HttpError(403, 'rejected', '这条课程评价已被下架，不能自行修改；如有疑问请在反馈箱说明');
  }

  await cooldown(env, 'crevcd:' + u.id, 5);
  await limit(env, 'creview:' + u.id, 20, 86400);

  const now = Date.now();
  await env.DB.prepare(
    'INSERT INTO course_reviews (course_id, user_id, rating, body, status, created_at, updated_at) VALUES (?,?,?,?,?,?,?) ' +
      "ON CONFLICT(course_id,user_id) DO UPDATE SET rating=excluded.rating, body=excluded.body, status='approved', updated_at=excluded.updated_at"
  )
    .bind(courseId, u.id, rating, text, 'approved', now, now)
    .run();

  return json({ ok: true, message: '已发布' });
}

async function removeCourseReview(req, env, id) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  const row = await env.DB.prepare('SELECT * FROM course_reviews WHERE id=?').bind(id).first();
  if (!row) throw new HttpError(404, 'not_found', '没有这条评价');
  if (row.user_id !== u.id && !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只能删自己的评价');
  await ensureLikeTables(env);
  await env.DB.prepare('DELETE FROM course_review_likes WHERE review_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM course_review_likes_first WHERE review_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM course_replies WHERE review_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM course_reviews WHERE id=?').bind(id).run();
  await auditStaff(env, req, u, 'delete_course_review', 'course_reviews', id, '删除课程评价', {
    before: row,
  });
  return json({ ok: true });
}

async function createCourseReply(req, env) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录再回复');
  if (statusOf(u) === 'banned') throw new HttpError(403, 'banned', '你的账号已被限制');
  const b = await body(req);
  const reviewId = Number(b.review_id);
  const text = String(b.body || '').trim();
  if (!reviewId) throw new HttpError(400, 'bad_input', '缺少评价');
  if (!text) throw new HttpError(400, 'too_short', '写几个字吧');
  if (text.length > 300) throw new HttpError(400, 'too_long', '回复最多 300 字');
  if (hasBadWord(text)) throw new HttpError(400, 'bad_word', '里面有不太合适的词，改一下再发吧');
  const r = await env.DB.prepare('SELECT id FROM course_reviews WHERE id=?').bind(reviewId).first();
  if (!r) throw new HttpError(404, 'not_found', '评价不存在');
  await limit(env, 'creply:' + u.id, 20, 600);
  await env.DB.prepare('INSERT INTO course_replies (review_id, user_id, body, status, created_at) VALUES (?,?,?,?,?)')
    .bind(reviewId, u.id, text, 'approved', Date.now())
    .run();
  return json({ ok: true });
}

async function removeCourseReply(req, env, id) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  const row = await env.DB.prepare('SELECT * FROM course_replies WHERE id=?').bind(id).first();
  if (!row) throw new HttpError(404, 'not_found', '回复不存在');
  if (row.user_id !== u.id && !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只能删自己的回复');
  await env.DB.prepare('DELETE FROM course_replies WHERE id=?').bind(id).run();
  await auditStaff(env, req, u, 'delete_course_reply', 'course_replies', id, '删除课程评价回复', {
    before: row,
  });
  return json({ ok: true });
}

async function deleteCourse(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能删课程');
  const c = await env.DB.prepare('SELECT id, name FROM courses WHERE id=?').bind(id).first();
  if (!c) throw new HttpError(404, 'not_found', '没有这门课程');
  // 决定 #4：不依赖外键 CASCADE，显式三步删（外加点赞两张表，没有外键管）
  await ensureLikeTables(env);
  await env.DB.prepare('DELETE FROM course_review_likes WHERE review_id IN (SELECT id FROM course_reviews WHERE course_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM course_review_likes_first WHERE review_id IN (SELECT id FROM course_reviews WHERE course_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM course_replies WHERE review_id IN (SELECT id FROM course_reviews WHERE course_id=?)')
    .bind(id)
    .run();
  await env.DB.prepare('DELETE FROM course_reviews WHERE course_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM courses WHERE id=?').bind(id).run();
  await audit(env, 'admin:' + u.id, 'delete_course', 'courses', String(id) + ':' + c.name);
  return json({ ok: true, name: c.name });
}

async function createFeedback(req, env) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '登录后才能反馈');
  const b = await body(req);
  const text = String(b.body || '').trim();
  const imgs = feedbackImages(b.images);
  if (!text && !imgs.length) throw new HttpError(400, 'too_short', '写点内容或发张图吧');
  if (text.length > 500) throw new HttpError(400, 'too_long', '反馈最多 500 字');
  await limit(env, 'fb:' + u.id, 5, 3600);
  await ensureFeedbackImages(env);
  const stored = text || '（只发了图片，没写文字）';
  const source = requestSource(req, b);
  const ins = await env.DB.prepare(
    'INSERT INTO feedback (user_id, body, status, created_at, source) VALUES (?,?,?,?,?)'
  )
    .bind(u.id, stored, 'open', Date.now(), source).run();
  const fid = Number(ins.meta && ins.meta.last_row_id) || 0;
  if (fid && imgs.length) {
    for (const im of imgs) {
      const key = toHex(crypto.getRandomValues(new Uint8Array(16)));
      await env.DB.prepare(
        'INSERT INTO feedback_images (feedback_id, img_key, mime, bytes, created_at) VALUES (?,?,?,?,?)'
      ).bind(fid, key, im.mime, im.bytes, Date.now()).run();
    }
  }
  return json({ ok: true, message: '收到了，谢谢你的反馈' });
}

// 只收 App/网页发过来的 base64 图片：最多 3 张，单张解出来不超过 900 KB。
// 不信任前端声明的类型，按 data 重新解；太大直接拒，别把 D1 单行撑爆。
function feedbackImages(v) {
  if (!Array.isArray(v) || !v.length) return [];
  if (v.length > 3) throw new HttpError(400, 'too_many_images', '最多发 3 张图片');
  const out = [];
  for (const it of v) {
    let mime = String(it && it.mime || 'image/jpeg').toLowerCase();
    if (mime === 'image/jpg') mime = 'image/jpeg';
    if (mime !== 'image/jpeg' && mime !== 'image/png' && mime !== 'image/webp') {
      throw new HttpError(400, 'bad_image', '只支持 JPG / PNG / WebP 图片');
    }
    const data = String(it && it.data || '');
    if (!data) throw new HttpError(400, 'bad_image', '图片是空的');
    if (data.length > 1400000) throw new HttpError(400, 'image_too_large', '图片太大了，压一下再发');
    let bytes;
    try {
      bytes = b64dec(data);
    } catch (e) {
      throw new HttpError(400, 'bad_image', '图片数据不完整，重新选一次');
    }
    if (bytes.length > 900 * 1024) throw new HttpError(400, 'image_too_large', '图片太大了，压一下再发');
    out.push({ mime, bytes });
  }
  return out;
}

let fbImagesReady = false;
async function ensureFeedbackImages(env) {
  if (fbImagesReady) return;
  await env.DB.prepare(
    'CREATE TABLE IF NOT EXISTS feedback_images (' +
      'id INTEGER PRIMARY KEY AUTOINCREMENT, feedback_id INTEGER NOT NULL, ' +
      'img_key TEXT NOT NULL UNIQUE, mime TEXT NOT NULL, bytes BLOB NOT NULL, created_at INTEGER NOT NULL)'
  ).run();
  await env.DB.prepare(
    'CREATE INDEX IF NOT EXISTS idx_feedback_images_fid ON feedback_images(feedback_id)'
  ).run();
  fbImagesReady = true;
}

async function feedbackImage(env, key) {
  await ensureFeedbackImages(env);
  const row = await env.DB.prepare(
    'SELECT mime, bytes FROM feedback_images WHERE img_key=?'
  ).bind(key).first();
  if (!row) throw new HttpError(404, 'not_found', '图片不存在');
  let bytes = row.bytes;
  if (bytes instanceof ArrayBuffer) bytes = new Uint8Array(bytes);
  else if (Array.isArray(bytes)) bytes = new Uint8Array(bytes);
  else if (typeof bytes === 'string') bytes = b64dec(bytes);
  return new Response(bytes, {
    headers: {
      'Content-Type': row.mime || 'image/jpeg',
      'Cache-Control': 'public, max-age=31536000, immutable',
    },
  });
}

async function listFeedback(req, env, bin) {
  const u = await currentUser(req, env);
  if (!u || !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能看反馈');
  await ensureFeedbackReplyTable(env);
  await ensureContributionTables(env);
  await ensureFeedbackImages(env);
  // bin=true：回收站，只看被软删除的；否则只看正常箱里的
  let where = bin ? "f.status='deleted'" : "f.status<>'deleted'";
  const filterSource = !isAdminUser(u);
  if (filterSource) where += " AND f.source='ios'";
  const rs = await env.DB.prepare(
    'SELECT f.id, f.body, f.status, f.source, f.created_at, f.scored, u.id AS user_id, u.nickname, u.seq ' +
      'FROM feedback f LEFT JOIN users u ON u.id=f.user_id WHERE ' + where + ' ORDER BY f.id DESC LIMIT 200'
  ).all();
  const list = rs.results || [];
  const ids = list.map((x) => x.id);
  const byFb = {};
  const imgByFb = {};
  for (const x of list) x.images = [];
  if (ids.length) {
    // 图片只回随机 key，真正字节走 /api/feedback/image/<key>
    const ir = await env.DB.prepare(
      'SELECT feedback_id, img_key, mime FROM feedback_images WHERE feedback_id IN (' +
        ids.map(() => '?').join(',') + ') ORDER BY id ASC'
    ).bind(...ids).all();
    for (const r of ir.results || []) {
      (imgByFb[r.feedback_id] = imgByFb[r.feedback_id] || []).push({
        key: r.img_key, mime: r.mime,
      });
    }
    // 2.4.5：带上回复者身份——uid 等于 feedback.user_id 的是用户在追问，其余是管理员
    const rr = await env.DB.prepare(
      'SELECT p.id, p.feedback_id, p.body, p.created_at, p.admin_id, u.nickname, u.seq ' +
        'FROM feedback_replies p LEFT JOIN users u ON u.id=p.admin_id ' +
        'WHERE p.feedback_id IN (' + ids.map(() => '?').join(',') + ') ORDER BY p.id ASC'
    ).bind(...ids).all();
    const ownerOf = {};
    for (const x of list) ownerOf[x.id] = Number(x.user_id || 0);
    for (const r of rr.results || []) {
      const fromUser = Number(r.admin_id) === ownerOf[r.feedback_id];
      (byFb[r.feedback_id] = byFb[r.feedback_id] || []).push({
        id: r.id, body: r.body, created_at: r.created_at,
        from_user: fromUser,
        nickname: fromUser ? (r.nickname || '用户') : (r.nickname || '管理员'),
        seq: r.seq,
      });
    }
  }
  for (const x of list) {
    x.replies = byFb[x.id] || [];
    x.images = imgByFb[x.id] || [];
  }
  await ensureTitleTables(env);
  if (ids.length) {
    const tr = await env.DB.prepare(
      "SELECT source_ref, SUM(delta) AS n FROM ticket_ledger WHERE source='feedback' AND source_ref IN (" +
        ids.map(() => '?').join(',') + ') GROUP BY source_ref'
    ).bind(...ids.map(String)).all();
    const ticketMap = {};
    for (const r of tr.results || []) ticketMap[String(r.source_ref)] = Number(r.n || 0);
    for (const x of list) x.tickets_granted = ticketMap[String(x.id)] || 0;
  } else {
    for (const x of list) x.tickets_granted = 0;
  }
  await auditStaff(
    env,
    req,
    u,
    'view_feedback',
    'feedback',
    'list',
    (bin ? 'bin=1' : 'bin=0') + (filterSource ? '; source=ios' : '; source=all') + '; n=' + list.length
  );
  return json({ ok: true, feedback: list });
}

// 反馈回复表懒建（2.3.0）：管理员回复用户反馈，用户在消息中心看到。
// 2.4.5 起用户也能回这条线：admin_id 一列存的是「回复者 id」，
// 判断身份靠它和 feedback.user_id 比对——是本人就是用户在追问，否则是管理员。
// 这样不用加列、不用迁移，老数据（都来自管理员）语义也照旧成立。
let fbReplyReady = false;
async function ensureFeedbackReplyTable(env) {
  if (fbReplyReady) return;
  await env.DB.prepare(
    'CREATE TABLE IF NOT EXISTS feedback_replies (' +
      'id INTEGER PRIMARY KEY AUTOINCREMENT, feedback_id INTEGER NOT NULL, admin_id INTEGER NOT NULL, ' +
      'body TEXT NOT NULL, created_at INTEGER NOT NULL)'
  ).run();
  fbReplyReady = true;
}

/**
 * 回复反馈（2.4.5 起双向）。
 *
 * <p>管理员可以回任意一条；反馈发起人也可以回自己的那条（相当于追问/补充说明）。
 * 两个方向走同一个接口，靠 feedback.user_id 判断权限。</p>
 */
async function replyFeedback(req, env, id) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  await ensureFeedbackReplyTable(env);
  const fb = await env.DB.prepare('SELECT id, user_id, status, source FROM feedback WHERE id=?').bind(id).first();
  if (!fb || fb.status === 'deleted') throw new HttpError(404, 'not_found', '反馈不存在');
  const isOwner = Number(fb.user_id) === u.id;
  const staff = isStaffUser(u);
  if (staff && !isAdminUser(u) && fb.source !== 'ios') {
    throw new HttpError(403, 'forbidden', '只能处理 iOS 来源的反馈');
  }
  if (!staff && !isOwner) {
    throw new HttpError(403, 'forbidden', '只有管理员或反馈本人能回复');
  }
  const b = await body(req);
  const text = String(b.body || '').trim();
  if (!text) throw new HttpError(400, 'too_short', '写几个字吧');
  if (text.length > 500) throw new HttpError(400, 'too_long', '回复最多 500 字');
  await env.DB.prepare(
    'INSERT INTO feedback_replies (feedback_id, admin_id, body, created_at) VALUES (?,?,?,?)'
  ).bind(id, u.id, text, Date.now()).run();
  // 用户追问不该把状态改回 replied 以外的值；管理员回复统一置 replied
  if (staff) {
    await env.DB.prepare("UPDATE feedback SET status='replied' WHERE id=?").bind(id).run();
    await auditStaff(env, req, u, 'reply_feedback', 'feedback', id, '回复反馈', {
      before: { status: fb.status },
      after: { status: 'replied', body: text },
    });
  }
  return json({ ok: true, message: '已回复' });
}

async function deleteFeedback(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能删反馈');
  await ensureFeedbackReplyTable(env);
  const fb = await env.DB.prepare('SELECT id, status, source FROM feedback WHERE id=?').bind(id).first();
  if (!fb) throw new HttpError(404, 'not_found', '反馈不存在');
  if (!isAdminUser(u) && fb.source !== 'ios') {
    throw new HttpError(403, 'forbidden', '只能处理 iOS 来源的反馈');
  }
  // 2.5.8：改成软删除。以前连 feedback_replies 一起硬删，提交者「消息」里的
  // 管理员回复也跟着消失（管理员回复完习惯性点「已处理，删除」整理箱子就踩到）。
  // 现在只把状态标成 deleted：反馈箱不再列出，线程和回复仍留在提交者那边。
  await env.DB.prepare("UPDATE feedback SET status='deleted' WHERE id=?").bind(id).run();
  await auditStaff(env, req, u, 'delete_feedback', 'feedback', id, '删除反馈', {
    before: { status: fb.status, source: fb.source },
    after: { status: 'deleted' },
  });
  return json({ ok: true });
}

/**
 * 从回收站恢复反馈（2.6.3）。
 *
 * <p>删除只是把 status 标成 deleted，所以恢复不用重插数据、id 和对话都原样保留。
 * 还原状态按线程情况判断：管理员回过就回到 replied，否则回到 open 等处理。</p>
 */
async function restoreFeedback(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能恢复反馈');
  await ensureFeedbackReplyTable(env);
  const fb = await env.DB.prepare('SELECT id, user_id, status, source FROM feedback WHERE id=?').bind(id).first();
  if (!fb) throw new HttpError(404, 'not_found', '反馈不存在');
  if (!isAdminUser(u) && fb.source !== 'ios') {
    throw new HttpError(403, 'forbidden', '只能处理 iOS 来源的反馈');
  }
  if (fb.status !== 'deleted') throw new HttpError(400, 'not_deleted', '这条反馈不在回收站里');
  const cnt = await env.DB.prepare(
    'SELECT COUNT(*) AS n FROM feedback_replies WHERE feedback_id=? AND admin_id<>?'
  ).bind(id, Number(fb.user_id || 0)).first();
  const status = Number((cnt && cnt.n) || 0) > 0 ? 'replied' : 'open';
  await env.DB.prepare('UPDATE feedback SET status=? WHERE id=?').bind(status, id).run();
  await auditStaff(env, req, u, 'restore_feedback', 'feedback', id, '恢复反馈', {
    before: { status: fb.status, source: fb.source },
    after: { status },
  });
  return json({ ok: true, status });
}

/* --------------------------- 用户数据同步 ---------------------------- */

// 数据同步的常量与校验规则（交接文档 6.3）
const DATA_KINDS = new Set(['exp', 'fav', 'ui']);
const DATA_VALUE_MAX = 64 * 1024;          // 单条 value ≤ 64 KB（UTF-8 字节）
const DATA_BATCH_MAX = 100;                // 单次 PUT ≤ 100 条
const DATA_USER_MAX = 2 * 1024 * 1024;     // 单用户总量 ≤ 2 MB（按字符数近似）
const DATA_KEY_RE = /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,199}$/;

// GET /api/data?since=<ms> —— 拉取该用户 since 之后更新过的条目（含墓碑）
// since 缺省/非法按 0 处理，即首次同步拉全量
// 注意：这里用 currentUser 而不是 requireActive——pending 用户也要能同步
// 自己的实验数据，只拒绝未登录和封禁账号
async function dataPull(req, env, since) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  if (statusOf(u) === 'banned') throw new HttpError(403, 'banned', '你的账号已被限制');
  await limit(env, 'data_get:' + u.id, 60, 60);
  let s = Number(since);
  if (!Number.isFinite(s) || s < 0) s = 0;
  const rs = await env.DB.prepare(
    'SELECT kind, key, value, rev, updated_at, deleted FROM user_data WHERE user_id=? AND updated_at>? ORDER BY updated_at ASC'
  ).bind(u.id, s).all();
  const items = (rs.results || []).map((r) => ({
    kind: r.kind, key: r.key, value: r.value,
    rev: r.rev, updated_at: r.updated_at, deleted: !!r.deleted,
  }));
  return json({ ok: true, server_time: Date.now(), items });
}

// PUT /api/data —— body {items:[{kind,key,value,rev,updated_at,deleted?}]}
// 逐条 LWW：updated_at 大者胜，相等比 rev；服务端更旧时接受客户端，否则跳过。
// 返回每条 key 的最终状态，客户端据此对齐（被拒绝的条目拿回服务端版本）。
async function dataPush(req, env) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  if (statusOf(u) === 'banned') throw new HttpError(403, 'banned', '你的账号已被限制');
  await limit(env, 'data_put:' + u.id, 30, 60);
  const b = await body(req);
  const list = b.items;
  if (!Array.isArray(list) || list.length === 0) {
    throw new HttpError(400, 'bad_items', 'items 必须是非空数组');
  }
  if (list.length > DATA_BATCH_MAX) {
    throw new HttpError(400, 'too_many_items', '单次最多 ' + DATA_BATCH_MAX + ' 条');
  }
  // 先整体校验，任何一条不合法就整体拒绝（不静默丢弃）
  const norm = list.map((it, i) => {
    const kind = String(it && it.kind || '');
    const key = String(it && it.key || '');
    const value = String(it && it.value == null ? '' : it.value);
    const rev = Number(it && it.rev);
    const updated_at = Number(it && it.updated_at);
    if (!DATA_KINDS.has(kind)) throw new HttpError(400, 'bad_kind', '第 ' + (i + 1) + ' 条 kind 不合法');
    if (!DATA_KEY_RE.test(key)) throw new HttpError(400, 'bad_key', '第 ' + (i + 1) + ' 条 key 不合法');
    if (new TextEncoder().encode(value).length > DATA_VALUE_MAX) {
      throw new HttpError(413, 'value_too_large', '第 ' + (i + 1) + ' 条数据超过 64KB 上限');
    }
    if (!Number.isFinite(rev) || rev < 0) throw new HttpError(400, 'bad_rev', '第 ' + (i + 1) + ' 条 rev 不合法');
    if (!Number.isFinite(updated_at) || updated_at <= 0) {
      throw new HttpError(400, 'bad_time', '第 ' + (i + 1) + ' 条 updated_at 不合法');
    }
    return { kind, key, value, rev: Math.floor(rev), updated_at: Math.floor(updated_at), deleted: it.deleted ? 1 : 0 };
  });
  // 总量配额：近似按 value 字符数算，超出 2MB 拒绝
  const q = await env.DB.prepare('SELECT COALESCE(SUM(LENGTH(value)),0) AS total FROM user_data WHERE user_id=?')
    .bind(u.id).first();
  const incoming = norm.reduce((s, r) => s + r.value.length, 0);
  if ((q ? q.total : 0) + incoming > DATA_USER_MAX) {
    throw new HttpError(413, 'quota_exceeded', '你的同步数据总量超过 2MB 上限');
  }
  // LWW upsert：一条 SQL 同时完成"插入"与"服务端较旧才覆盖"
  const stmt = env.DB.prepare(
    'INSERT INTO user_data (user_id, kind, key, value, rev, updated_at, deleted) VALUES (?,?,?,?,?,?,?) ' +
    'ON CONFLICT(user_id, kind, key) DO UPDATE SET ' +
    'value=excluded.value, rev=excluded.rev, updated_at=excluded.updated_at, deleted=excluded.deleted ' +
    'WHERE excluded.updated_at > user_data.updated_at ' +
    '   OR (excluded.updated_at = user_data.updated_at AND excluded.rev > user_data.rev)'
  );
  for (const r of norm) {
    await stmt.bind(u.id, r.kind, r.key, r.value, r.rev, r.updated_at, r.deleted).run();
  }
  // 回读最终状态，客户端据此判断哪些条目被服务端版本拒绝
  const out = [];
  for (const r of norm) {
    const row = await env.DB.prepare(
      'SELECT value, rev, updated_at, deleted FROM user_data WHERE user_id=? AND kind=? AND key=?'
    ).bind(u.id, r.kind, r.key).first();
    out.push(row
      ? { kind: r.kind, key: r.key, value: row.value, rev: row.rev, updated_at: row.updated_at, deleted: !!row.deleted }
      : { kind: r.kind, key: r.key, value: r.value, rev: r.rev, updated_at: r.updated_at, deleted: !!r.deleted });
  }
  return json({ ok: true, server_time: Date.now(), items: out });
}

async function changePassword(req, env) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  const b = await body(req);
  const oldPw = String(b.old || '');
  const newPw = String(b.new || '');
  if (newPw.length < 8) throw new HttpError(400, 'weak_password', '新密码至少 8 位');
  if ((await pbkdf2(oldPw, u.pw_salt)) !== u.pw_hash) throw new HttpError(400, 'bad_old', '原密码不对');
  const salt = randomB64(16);
  const pwHash = await pbkdf2(newPw, salt);
  await env.DB.prepare('UPDATE users SET pw_hash=?, pw_salt=? WHERE id=?').bind(pwHash, salt, u.id).run();
  await env.DB.prepare('DELETE FROM sessions WHERE user_id=?').bind(u.id).run();
  const token = await newSession(env, u.id);
  return json({ ok: true, token });
}

/**
 * 改昵称。昵称不只是展示名——登录时按 sid_hash = hmac('nick:'+昵称) 查人，
 * 所以改名必须同步重算 sid_hash 与 sid_tail；只改 nickname 会导致
 * 「用新昵称登不上、用旧昵称还能登」。
 */
async function updateProfile(req, env) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  const b = await body(req);
  const nickname = cleanNickname(b.nickname);
  const sidHash = await hmacHex('nick:' + nickname, env.SID_PEPPER);
  if (nickname !== u.nickname) {
    const dup = await env.DB.prepare('SELECT id FROM users WHERE sid_hash=? OR nickname=?')
      .bind(sidHash, nickname).first();
    if (dup && dup.id !== u.id) throw new HttpError(409, 'nickname_taken', '这个昵称已经有人用了');
    await env.DB.prepare('UPDATE users SET nickname=?, sid_hash=?, sid_tail=? WHERE id=?')
      .bind(nickname, sidHash, nickname.slice(-2), u.id).run();
    await audit(env, 'user:' + u.id, 'rename', 'users', String(u.id));
  }
  return json({
    ok: true,
    user: {
      id: u.id, seq: u.seq, nickname,
      is_admin: u.is_admin || 0, is_ops: u.is_ops || 0,
      status: statusOf(u),
    },
  });
}

async function resetPassword(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能重置密码');
  const b = await body(req);
  const pw = String(b.password || '');
  if (pw.length < 8) throw new HttpError(400, 'weak_password', '新密码至少 8 位');
  const target = await env.DB.prepare('SELECT id, nickname FROM users WHERE id=?').bind(id).first();
  if (!target) throw new HttpError(404, 'not_found', '账号不存在');
  const salt = randomB64(16);
  const pwHash = await pbkdf2(pw, salt);
  await env.DB.prepare("UPDATE users SET pw_hash=?, pw_salt=?, status='active', ban_until=NULL, ban_reason=NULL WHERE id=?")
    .bind(pwHash, salt, id).run();
  await env.DB.prepare('DELETE FROM sessions WHERE user_id=?').bind(id).run();
  await audit(env, 'admin:' + u.id, 'reset_password', 'users', String(id) + ':' + target.nickname);
  return json({ ok: true });
}

async function listReports(req, env, bin) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能看举报');
  await ensureContributionTables(env);
  await ensureReportReplyTable(env);
  // bin=true：回收站里放的是「已处理」的举报（done 本来就是软状态，可恢复）
  const where = bin ? "rp.status='done'" : "rp.status='open'";
  const rs = await env.DB.prepare(
    'SELECT rp.id, rp.reason, rp.status, rp.created_at, rp.review_id, rp.scored, r.body AS review_body, t.name AS teacher_name, ' +
      'u2.id AS user_id, u2.nickname AS reporter ' +
      'FROM reports rp LEFT JOIN reviews r ON r.id=rp.review_id LEFT JOIN teachers t ON t.id=r.teacher_id ' +
      'LEFT JOIN users u2 ON u2.id=rp.user_id ' +
      'WHERE ' + where + ' ORDER BY rp.id DESC LIMIT 200'
  ).all();
  const list = rs.results || [];
  const ids = list.map((x) => x.id);
  const byRp = {};
  if (ids.length) {
    const rr = await env.DB.prepare(
      'SELECT p.id, p.report_id, p.body, p.created_at, p.admin_id, u.nickname, u.seq ' +
        'FROM report_replies p LEFT JOIN users u ON u.id=p.admin_id ' +
        'WHERE p.report_id IN (' + ids.map(() => '?').join(',') + ') ORDER BY p.id ASC'
    ).bind(...ids).all();
    for (const r of rr.results || []) {
      (byRp[r.report_id] = byRp[r.report_id] || []).push({
        id: r.id, body: r.body, created_at: r.created_at, from_user: false,
        nickname: r.nickname || '管理员', seq: r.seq,
      });
    }
  }
  for (const x of list) x.replies = byRp[x.id] || [];
  return json({ ok: true, reports: list });
}

// 举报回复表懒建（2.6.3）：管理员回复举报人，举报人在消息中心看到。
// 举报和反馈是两条线，没有理由共表，所以单独一张，结构照着 feedback_replies。
let rpReplyReady = false;
async function ensureReportReplyTable(env) {
  if (rpReplyReady) return;
  await env.DB.prepare(
    'CREATE TABLE IF NOT EXISTS report_replies (' +
      'id INTEGER PRIMARY KEY AUTOINCREMENT, report_id INTEGER NOT NULL, admin_id INTEGER NOT NULL, ' +
      'body TEXT NOT NULL, created_at INTEGER NOT NULL)'
  ).run();
  rpReplyReady = true;
}

/**
 * 回复举报（2.6.3）：目前只开管理员 → 举报人一个方向。
 *
 * <p>举报是「我看到一条不对的评价」，管理员查完后给个结果就行，不需要来回追问，
 * 所以不给举报人「继续回复」入口，权限也只放管理员。</p>
 */
async function replyReport(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能回复举报');
  await ensureReportReplyTable(env);
  const rp = await env.DB.prepare('SELECT id, status FROM reports WHERE id=?').bind(id).first();
  if (!rp) throw new HttpError(404, 'not_found', '这条举报不存在');
  if (rp.status !== 'open') throw new HttpError(400, 'done', '这条举报已经处理完，先恢复再回复');
  const b = await body(req);
  const text = String(b.body || '').trim();
  if (!text) throw new HttpError(400, 'too_short', '写几个字吧');
  if (text.length > 500) throw new HttpError(400, 'too_long', '回复最多 500 字');
  await env.DB.prepare(
    'INSERT INTO report_replies (report_id, admin_id, body, created_at) VALUES (?,?,?,?)'
  ).bind(id, u.id, text, Date.now()).run();
  return json({ ok: true, message: '已回复举报人' });
}

async function deleteReport(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能处理举报');
  await env.DB.prepare("UPDATE reports SET status='done' WHERE id=?").bind(id).run();
  return json({ ok: true });
}

/**
 * 恢复举报（2.6.3）：把 done 改回 open，对话记录原样还在。
 * 举报没有「已回复」这种状态，恢复就是重新回到待处理。
 */
async function restoreReport(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能恢复举报');
  const rp = await env.DB.prepare('SELECT id, status FROM reports WHERE id=?').bind(id).first();
  if (!rp) throw new HttpError(404, 'not_found', '这条举报不存在');
  if (rp.status !== 'done') throw new HttpError(400, 'not_done', '这条举报不在回收站里');
  await env.DB.prepare("UPDATE reports SET status='open' WHERE id=?").bind(id).run();
  return json({ ok: true });
}

async function listMembers(req, env) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能看成员列表');
  await ensureAvatarTable(env);
  const url = new URL(req.url);
  const page = Math.max(1, Math.floor(Number(url.searchParams.get('page')) || 1));
  const perPage = 20;
  const q = String(url.searchParams.get('q') || '').trim().slice(0, 40);
  const where = q ? ' WHERE (nickname LIKE ? OR CAST(seq AS TEXT) LIKE ?)' : '';
  const args = q ? ['%' + q + '%', '%' + q + '%'] : [];
  const totalRow = await env.DB.prepare('SELECT COUNT(*) AS n FROM users' + where).bind(...args).first();
  const total = Number((totalRow && totalRow.n) || 0);
  const totalPages = Math.max(1, Math.ceil(total / perPage));
  const rs = await env.DB.prepare(
    'SELECT id, seq, nickname, status, is_admin, ban_until, created_at, ' +
      '(SELECT ver FROM avatars av WHERE av.user_id=users.id) AS avatar_ver ' +
      'FROM users' + where + ' ORDER BY seq ASC, id ASC LIMIT ? OFFSET ?'
  ).bind(...args, perPage, (page - 1) * perPage).all();
  return json({
    ok: true,
    users: rs.results || [],
    page,
    per_page: perPage,
    total,
    total_pages: totalPages,
    has_more: page < totalPages,
  });
}

async function deleteMember(req, env, id) {
  const u = await currentUser(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能删账号');
  if (id === u.id) throw new HttpError(400, 'self', '不能删自己');
  const target = await env.DB.prepare('SELECT id, nickname FROM users WHERE id=?').bind(id).first();
  if (!target) throw new HttpError(404, 'not_found', '这个账号不存在');
  // 关联行全部清干净，不留孤儿：他点过的赞、他收到的赞、课程评价、
  // user_data、反馈、举报，都跟着人走
  await env.DB.prepare('DELETE FROM replies WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM review_likes WHERE review_id IN (SELECT id FROM reviews WHERE user_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM review_likes_first WHERE review_id IN (SELECT id FROM reviews WHERE user_id=?)').bind(id).run();
  // 先清「别人对他评价的举报」，再删评价；反过来的话子查询永远查不到行
  await ensureReportReplyTable(env);
  await env.DB.prepare(
    'DELETE FROM report_replies WHERE report_id IN (SELECT id FROM reports WHERE review_id IN (SELECT id FROM reviews WHERE user_id=?))'
  ).bind(id).run();
  await env.DB.prepare(
    'DELETE FROM reports WHERE review_id IN (SELECT id FROM reviews WHERE user_id=?)'
  ).bind(id).run();
  await env.DB.prepare('DELETE FROM reviews WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM course_replies WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM course_review_likes WHERE review_id IN (SELECT id FROM course_reviews WHERE user_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM course_review_likes_first WHERE review_id IN (SELECT id FROM course_reviews WHERE user_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM course_reviews WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM review_likes WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM review_likes_first WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM course_review_likes WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM course_review_likes_first WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM user_data WHERE user_id=?').bind(id).run();
  await ensureFeedbackReplyTable(env);
  await env.DB.prepare('DELETE FROM feedback_replies WHERE feedback_id IN (SELECT id FROM feedback WHERE user_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM feedback_replies WHERE admin_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM feedback WHERE user_id=?').bind(id).run();
  await ensureReportReplyTable(env);
  await env.DB.prepare('DELETE FROM report_replies WHERE admin_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM report_replies WHERE report_id IN (SELECT id FROM reports WHERE user_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM reports WHERE user_id=?').bind(id).run();
  await ensureTitleTables(env);
  await env.DB.prepare('DELETE FROM user_equipped_title WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM user_titles WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM ticket_ledger WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM user_titles WHERE title_id IN (SELECT id FROM titles WHERE owner_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM user_equipped_title WHERE title_id IN (SELECT id FROM titles WHERE owner_id=?)').bind(id).run();
  await env.DB.prepare('DELETE FROM titles WHERE owner_id=?').bind(id).run();
  await ensureUserMessageTables(env);
  await env.DB.prepare('DELETE FROM user_messages WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM user_notification_state WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM sessions WHERE user_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM users WHERE id=?').bind(id).run();
  await audit(env, 'admin:' + u.id, 'delete_user', 'users', String(id) + ':' + target.nickname);
  return json({ ok: true });
}

async function createReport(req, env) {
  const u = await requireActive(req, env);
  const b = await body(req);
  const reviewId = Number(b.review_id);
  const reason = String(b.reason || '').trim().slice(0, 200);
  if (!reviewId) throw new HttpError(400, 'bad_input', '缺少评价 id');
  await limit(env, 'report:' + u.id, 10, 86400);
  await env.DB.prepare('INSERT INTO reports (review_id, user_id, reason, status, created_at) VALUES (?,?,?,?,?)')
    .bind(reviewId, u.id, reason || null, 'open', Date.now()).run();
  return json({ ok: true, message: '已收到，管理员会处理' });
}

/* ------------------------------ 生活点评（需求卡 3） ------------------------------ */

const LIFE_CATEGORIES = {
  '学子餐厅': 1,
  '学苑餐厅': 1,
  '校园小店': 1,
  '实验室': 1,
  '生活服务': 1,
  '校外美食': 1,
  '出行住宿': 1,
  '景点打卡': 1,
  '社团活动': 1,
};
const LIFE_FIXED_ZONES = { '学子餐厅': '校内', '学苑餐厅': '校内', '校园小店': '校内' };
const LIFE_ZONES = { '校内': 1, '周边': 1 };
const LIFE_IMAGE_PURPOSES = { place: 1, review: 1 };
const LIFE_DEFAULT_LIMIT = 20;
const LIFE_MAX_LIMIT = 50;
const LIFE_MAX_IMAGES = 3;
const LIFE_MAX_IMAGE_BYTES = 500 * 1024;

let lifeTablesReady = false;

// 需求卡 3 的表全部带 life_ 前缀，第一次用到时懒建；老库不需要先跑迁移也能上线。
async function ensureLifeTables(env) {
  if (lifeTablesReady) return;
  await env.DB.batch([
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_places (' +
        'id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT NOT NULL, category TEXT NOT NULL, ' +
        "zone TEXT NOT NULL, location TEXT NOT NULL, created_by INTEGER NOT NULL, " +
        "status TEXT NOT NULL DEFAULT 'approved', created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL)"
    ),
    env.DB.prepare(
      "CREATE UNIQUE INDEX IF NOT EXISTS idx_life_places_active_uq ON life_places(category, name, location) WHERE status='approved'"
    ),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_life_places_status ON life_places(status)'),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_life_places_cat_zone ON life_places(category, zone)'),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_life_places_creator ON life_places(created_by)'),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_reviews (' +
        'id INTEGER PRIMARY KEY AUTOINCREMENT, place_id INTEGER NOT NULL, user_id INTEGER NOT NULL, ' +
        "rating INTEGER NOT NULL, body TEXT NOT NULL DEFAULT '', status TEXT NOT NULL DEFAULT 'approved', " +
        'created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL, UNIQUE(place_id, user_id))'
    ),
    env.DB.prepare(
      'CREATE INDEX IF NOT EXISTS idx_life_reviews_place_status ON life_reviews(place_id, status, updated_at)'
    ),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_life_reviews_user ON life_reviews(user_id)'),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_images (' +
        'id INTEGER PRIMARY KEY AUTOINCREMENT, owner_id INTEGER NOT NULL, purpose TEXT NOT NULL, ' +
        'img_key TEXT NOT NULL UNIQUE, mime TEXT NOT NULL, bytes BLOB NOT NULL, size INTEGER NOT NULL, ' +
        'created_at INTEGER NOT NULL)'
    ),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_life_images_created ON life_images(created_at)'),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_place_images (' +
        'place_id INTEGER NOT NULL, image_id INTEGER NOT NULL, sort INTEGER NOT NULL DEFAULT 0, ' +
        'PRIMARY KEY(place_id, image_id), UNIQUE(image_id))'
    ),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_review_images (' +
        'review_id INTEGER NOT NULL, image_id INTEGER NOT NULL, sort INTEGER NOT NULL DEFAULT 0, ' +
        'PRIMARY KEY(review_id, image_id), UNIQUE(image_id))'
    ),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_review_likes (' +
        'review_id INTEGER NOT NULL, user_id INTEGER NOT NULL, created_at INTEGER NOT NULL, ' +
        'PRIMARY KEY(review_id, user_id))'
    ),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_favorites (' +
        'user_id INTEGER NOT NULL, place_id INTEGER NOT NULL, created_at INTEGER NOT NULL, ' +
        'PRIMARY KEY(user_id, place_id))'
    ),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_life_favorites_place ON life_favorites(place_id)'),
    env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS life_reports (' +
        'id INTEGER PRIMARY KEY AUTOINCREMENT, target_type TEXT NOT NULL, target_id INTEGER NOT NULL, ' +
        "user_id INTEGER NOT NULL, reason TEXT, status TEXT NOT NULL DEFAULT 'open', created_at INTEGER NOT NULL)"
    ),
    env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_life_reports_status ON life_reports(status)'),
    env.DB.prepare(
      'CREATE INDEX IF NOT EXISTS idx_life_reports_target ON life_reports(target_type, target_id)'
    ),
  ]);
  lifeTablesReady = true;
}

function lifePaging(sp) {
  const rawLimit = sp && sp.get ? sp.get('limit') : null;
  const rawOffset = sp && sp.get ? sp.get('offset') : null;
  let limit = Number(rawLimit);
  if (!Number.isInteger(limit) || limit <= 0) limit = LIFE_DEFAULT_LIMIT;
  limit = Math.min(limit, LIFE_MAX_LIMIT);
  let offset = Number(rawOffset);
  if (!Number.isInteger(offset) || offset < 0) offset = 0;
  return { limit, offset };
}

function lifeLikeParam(s) {
  return '%' + String(s).replace(/[!%_]/g, '!$&') + '%';
}

function lifeImageUrl(req, key) {
  return new URL(req.url).origin + '/api/life/image/' + key;
}

function lifeImageObject(req, row) {
  const url = lifeImageUrl(req, row.img_key);
  return { id: row.id, url, thumbnail_url: url };
}

function lifeCleanPlaceName(v) {
  const s = String(v == null ? '' : v).trim();
  if (!s) throw new HttpError(400, 'bad_name', '请填写名称');
  if (s.length > 42) throw new HttpError(400, 'bad_name', '名称最多 42 个字');
  if (/[<>\r\n]/.test(s)) throw new HttpError(400, 'bad_name', '名称里有奇怪的字符');
  if (hasBadWord(s)) throw new HttpError(400, 'bad_word', '名称里有不太合适的词，改一下再发吧');
  return s;
}

function lifeCleanPlaceLocation(v) {
  const s = String(v == null ? '' : v).trim();
  if (!s) throw new HttpError(400, 'bad_location', '请填写位置');
  if (s.length > 70) throw new HttpError(400, 'bad_location', '位置最多 70 个字');
  if (/[<>\r\n]/.test(s)) throw new HttpError(400, 'bad_location', '位置里有奇怪的字符');
  if (hasBadWord(s)) throw new HttpError(400, 'bad_word', '位置里有不太合适的词，改一下再发吧');
  return s;
}

function lifeCleanPlaceCategory(v) {
  const s = String(v == null ? '' : v).trim();
  if (!LIFE_CATEGORIES[s]) throw new HttpError(400, 'bad_category', '请选择正确的分类');
  return s;
}

function lifePlaceZone(category, zone, fallback) {
  const fixed = LIFE_FIXED_ZONES[category];
  if (fixed) return fixed;
  const z =
    zone === undefined || zone === null || String(zone).trim() === '' ? fallback : String(zone).trim();
  if (!LIFE_ZONES[z]) throw new HttpError(400, 'bad_zone', '范围只能填校内或周边');
  return z;
}

function lifeCheckRestaurantPlace(category, name) {
  if (category !== '学子餐厅' && category !== '学苑餐厅') return;
  if (
    /^(?:学子|学苑)餐厅(?:[一二三四五六七八九十0-9]+(?:楼|层))?$/.test(name) ||
    /^(?:[一二三四五六七八九十0-9]+)(?:楼|层)$/.test(name)
  ) {
    throw new HttpError(400, 'bad_place', '餐厅和楼层本身不能建档，请填写具体档口');
  }
}

function lifeBuildPlaceFields(b, old) {
  const name = b.name === undefined && old ? old.name : lifeCleanPlaceName(b.name);
  const category = b.category === undefined && old ? old.category : lifeCleanPlaceCategory(b.category);
  const location =
    b.location === undefined && old ? old.location : lifeCleanPlaceLocation(b.location);
  const z = b.zone === undefined ? (old ? old.zone : '') : b.zone;
  const zone = lifePlaceZone(category, z, old ? old.zone : '');
  lifeCheckRestaurantPlace(category, name);
  return { name, category, zone, location };
}

function lifeImageIds(v) {
  if (!Array.isArray(v)) throw new HttpError(400, 'bad_images', '图片列表格式不对');
  if (v.length > LIFE_MAX_IMAGES) throw new HttpError(400, 'too_many_images', '最多 3 张图片');
  const out = [];
  for (const x of v) {
    const id = Number(x);
    if (!Number.isInteger(id) || id <= 0) throw new HttpError(400, 'bad_images', '图片 ID 不对');
    if (!out.includes(id)) out.push(id);
  }
  return out;
}

function lifeSameIds(a, b) {
  if (!a || !b || a.length !== b.length) return false;
  for (let i = 0; i < a.length; i++) if (a[i] !== b[i]) return false;
  return true;
}

function lifeBytesToUint8(bytes) {
  if (bytes instanceof ArrayBuffer) return new Uint8Array(bytes);
  if (Array.isArray(bytes)) return new Uint8Array(bytes);
  if (typeof bytes === 'string') return b64dec(bytes);
  return bytes;
}

function lifeMimeOfBytes(b) {
  if (b.length >= 3 && b[0] === 0xff && b[1] === 0xd8 && b[2] === 0xff) return 'image/jpeg';
  if (
    b.length >= 8 &&
    b[0] === 0x89 &&
    b[1] === 0x50 &&
    b[2] === 0x4e &&
    b[3] === 0x47 &&
    b[4] === 0x0d &&
    b[5] === 0x0a &&
    b[6] === 0x1a &&
    b[7] === 0x0a
  ) {
    return 'image/png';
  }
  if (
    b.length >= 12 &&
    b[0] === 0x52 &&
    b[1] === 0x49 &&
    b[2] === 0x46 &&
    b[3] === 0x46 &&
    b[8] === 0x57 &&
    b[9] === 0x45 &&
    b[10] === 0x42 &&
    b[11] === 0x50
  ) {
    return 'image/webp';
  }
  return '';
}

async function lifeImageIdsFor(env, table, col, ownerId) {
  const rs = await env.DB.prepare(
    'SELECT image_id FROM ' + table + ' WHERE ' + col + '=? ORDER BY sort ASC, image_id ASC'
  )
    .bind(ownerId)
    .all();
  return (rs.results || []).map((r) => r.image_id);
}

async function lifeImagesByOwnerMap(env, req, kind, ownerIds) {
  if (!ownerIds.length) return {};
  const join = kind === 'place' ? 'life_place_images' : 'life_review_images';
  const col = kind === 'place' ? 'place_id' : 'review_id';
  const rs = await env.DB.prepare(
    'SELECT j.' +
      col +
      ' AS owner_id, i.id, i.img_key FROM ' +
      join +
      ' j JOIN life_images i ON i.id=j.image_id WHERE j.' +
      col +
      ' IN (' +
      ownerIds.map(() => '?').join(',') +
      ') ORDER BY j.' +
      col +
      ' ASC, j.sort ASC, i.id ASC'
  )
    .bind(...ownerIds)
    .all();
  const map = {};
  for (const row of rs.results || []) {
    (map[row.owner_id] = map[row.owner_id] || []).push(lifeImageObject(req, row));
  }
  return map;
}

async function lifeValidateImageIds(env, u, ids, purpose, ownerKind, ownerId) {
  if (!ids.length) return;
  const ph = ids.map(() => '?').join(',');
  const rows =
    (await env.DB.prepare('SELECT id, owner_id, purpose FROM life_images WHERE id IN (' + ph + ')')
      .bind(...ids)
      .all()).results || [];
  if (rows.length !== ids.length) throw new HttpError(400, 'bad_images', '有图片不存在或已过期');
  for (const row of rows) {
    if (row.owner_id !== u.id) throw new HttpError(403, 'bad_images', '只能使用自己上传的图片');
    if (row.purpose !== purpose) throw new HttpError(400, 'bad_images', '图片用途不对');
  }
  const binds =
    (await env.DB.prepare(
      'SELECT image_id, place_id, NULL AS review_id FROM life_place_images WHERE image_id IN (' +
        ph +
        ') UNION ALL SELECT image_id, NULL AS place_id, review_id FROM life_review_images WHERE image_id IN (' +
        ph +
        ')'
    )
      .bind(...ids, ...ids)
      .all()).results || [];
  for (const b of binds) {
    const samePlace = ownerKind === 'place' && b.place_id === ownerId;
    const sameReview = ownerKind === 'review' && b.review_id === ownerId;
    if (!samePlace && !sameReview) throw new HttpError(400, 'bad_images', '图片已被其他内容使用');
  }
}

async function lifeSetImages(env, kind, ownerId, ids) {
  const join = kind === 'place' ? 'life_place_images' : 'life_review_images';
  const col = kind === 'place' ? 'place_id' : 'review_id';
  const oldIds = await lifeImageIdsFor(env, join, col, ownerId);
  const removeIds = oldIds.filter((id) => !ids.includes(id));
  const stmts = [env.DB.prepare('DELETE FROM ' + join + ' WHERE ' + col + '=?').bind(ownerId)];
  if (removeIds.length) {
    stmts.push(
      env.DB.prepare('DELETE FROM life_images WHERE id IN (' + removeIds.map(() => '?').join(',') + ')').bind(
        ...removeIds
      )
    );
  }
  ids.forEach((imageId, sort) =>
    stmts.push(
      env.DB.prepare('INSERT INTO ' + join + ' (' + col + ', image_id, sort) VALUES (?,?,?)').bind(
        ownerId,
        imageId,
        sort
      )
    )
  );
  await env.DB.batch(stmts);
}

async function lifeDeleteImagesFor(env, kind, ownerId) {
  const join = kind === 'place' ? 'life_place_images' : 'life_review_images';
  const col = kind === 'place' ? 'place_id' : 'review_id';
  const ids = await lifeImageIdsFor(env, join, col, ownerId);
  if (!ids.length) return;
  await env.DB.batch([
    env.DB.prepare('DELETE FROM ' + join + ' WHERE ' + col + '=?').bind(ownerId),
    env.DB.prepare('DELETE FROM life_images WHERE id IN (' + ids.map(() => '?').join(',') + ')').bind(...ids),
  ]);
}

async function lifeCleanupImages(env) {
  try {
    const cutoff = Date.now() - 24 * 3600 * 1000;
    await env.DB.prepare(
      'DELETE FROM life_images WHERE created_at < ? ' +
        'AND id NOT IN (SELECT image_id FROM life_place_images) ' +
        'AND id NOT IN (SELECT image_id FROM life_review_images)'
    )
      .bind(cutoff)
      .run();
  } catch (e) {
    console.error('life image cleanup skipped:', e && e.message);
  }
}

const LIFE_PLACE_SELECT =
  "p.id, p.name, p.category, p.zone, p.location, p.created_by, p.created_at, " +
  "(SELECT COUNT(*) FROM life_reviews r WHERE r.place_id=p.id AND r.status='approved') AS cnt, " +
  "(SELECT AVG(r.rating) FROM life_reviews r WHERE r.place_id=p.id AND r.status='approved') AS avg_rating, " +
  "(SELECT r.rating FROM life_reviews r WHERE r.place_id=p.id AND r.user_id=? AND r.status='approved') AS my_rating, " +
  "EXISTS(SELECT 1 FROM life_favorites f WHERE f.place_id=p.id AND f.user_id=?) AS favorited, " +
  "(SELECT r.id FROM life_reviews r WHERE r.place_id=p.id AND r.status='approved' " +
  "AND (TRIM(r.body)<>'' OR EXISTS(SELECT 1 FROM life_review_images ri WHERE ri.review_id=r.id)) " +
  "ORDER BY (SELECT COUNT(*) FROM life_review_likes l WHERE l.review_id=r.id) DESC, " +
  "r.updated_at DESC, r.id DESC LIMIT 1) AS top_review_id";

function lifeReviewOut(row) {
  return {
    id: row.id,
    nickname: row.nickname || '',
    seq: row.seq || 0,
    rating: row.rating,
    body: row.body || '',
    images: row.images || [],
    likes: row.likes || 0,
    liked: !!row.liked,
    updated_at: row.updated_at,
  };
}

function lifePlaceOut(row, images, topReview) {
  return {
    id: row.id,
    name: row.name,
    category: row.category,
    zone: row.zone,
    location: row.location,
    cover: images[0] || null,
    avg: row.avg_rating == null ? null : Math.round(row.avg_rating * 10) / 10,
    count: row.cnt || 0,
    my_rating: row.my_rating == null ? null : row.my_rating,
    favorited: !!row.favorited,
    top_review: topReview || null,
  };
}

async function lifePlaceRows(env, whereSql, params, orderSql, limit, offset, meId) {
  const rs = await env.DB.prepare(
    'SELECT ' +
      LIFE_PLACE_SELECT +
      ' FROM life_places p WHERE ' +
      whereSql +
      ' ORDER BY ' +
      orderSql +
      ' LIMIT ? OFFSET ?'
  )
    .bind(meId, meId, ...params, limit, offset)
    .all();
  return rs.results || [];
}

async function lifeFetchReviewRows(env, req, whereSql, params, meId, orderSql, limit, offset) {
  await ensureLifeTables(env);
  const rs = await env.DB.prepare(
    'SELECT r.id, r.place_id, r.user_id, r.rating, r.body, r.created_at, r.updated_at, u.nickname, u.seq, ' +
      '(SELECT COUNT(*) FROM life_review_likes l WHERE l.review_id=r.id) AS likes, ' +
      'EXISTS(SELECT 1 FROM life_review_likes l2 WHERE l2.review_id=r.id AND l2.user_id=?) AS liked ' +
      'FROM life_reviews r JOIN users u ON u.id=r.user_id WHERE ' +
      whereSql +
      ' ORDER BY ' +
      orderSql +
      ' LIMIT ? OFFSET ?'
  )
    .bind(meId, ...params, limit, offset)
    .all();
  const rows = rs.results || [];
  const images = await lifeImagesByOwnerMap(
    env,
    req,
    'review',
    rows.map((r) => r.id)
  );
  for (const r of rows) r.images = images[r.id] || [];
  return rows;
}

async function lifeFetchReviewById(env, req, id, meId) {
  const rows = await lifeFetchReviewRows(
    env,
    req,
    'r.id=?',
    [id],
    meId || 0,
    'r.id ASC',
    1,
    0
  );
  return rows[0] ? lifeReviewOut(rows[0]) : null;
}

async function lifeReviewForUser(env, req, placeId, userId, meId) {
  const rows = await lifeFetchReviewRows(
    env,
    req,
    "r.place_id=? AND r.user_id=? AND r.status='approved'",
    [placeId, userId],
    meId || userId,
    'r.id DESC',
    1,
    0
  );
  return rows[0] ? lifeReviewOut(rows[0]) : null;
}

async function lifeTopReviewId(env, placeId) {
  const row = await env.DB.prepare(
    "SELECT r.id FROM life_reviews r WHERE r.place_id=? AND r.status='approved' " +
      "AND (TRIM(r.body)<>'' OR EXISTS(SELECT 1 FROM life_review_images ri WHERE ri.review_id=r.id)) " +
      'ORDER BY (SELECT COUNT(*) FROM life_review_likes l WHERE l.review_id=r.id) DESC, ' +
      'r.updated_at DESC, r.id DESC LIMIT 1'
  )
    .bind(placeId)
    .first();
  return row ? row.id : null;
}

async function lifePlaceStats(env, req, placeId, meId) {
  const agg = await env.DB.prepare(
    "SELECT COUNT(*) AS cnt, AVG(rating) AS avg_rating FROM life_reviews WHERE place_id=? AND status='approved'"
  )
    .bind(placeId)
    .first();
  const topId = await lifeTopReviewId(env, placeId);
  const top = topId ? await lifeFetchReviewById(env, req, topId, meId || 0) : null;
  return {
    avg: agg && agg.avg_rating != null ? Math.round(agg.avg_rating * 10) / 10 : null,
    count: (agg && agg.cnt) || 0,
    top_review: top,
  };
}

async function lifePlaceRowsOut(env, req, rows, meId) {
  const ids = rows.map((r) => r.id);
  const images = await lifeImagesByOwnerMap(env, req, 'place', ids);
  const topIds = Array.from(new Set(rows.map((r) => r.top_review_id).filter(Boolean)));
  const topMap = {};
  if (topIds.length) {
    const topRows = await lifeFetchReviewRows(
      env,
      req,
      'r.id IN (' + topIds.map(() => '?').join(',') + ") AND r.status='approved'",
      topIds,
      meId || 0,
      'r.id ASC',
      topIds.length,
      0
    );
    for (const row of topRows) topMap[row.id] = lifeReviewOut(row);
  }
  return rows.map((row) =>
    lifePlaceOut(
      row,
      images[row.id] || [],
      row.top_review_id ? topMap[row.top_review_id] || null : null
    )
  );
}

async function lifePlaceSummary(env, req, placeId, meId) {
  const rows = await lifePlaceRows(
    env,
    "p.id=? AND p.status='approved'",
    [placeId],
    'p.id ASC',
    1,
    0,
    meId || 0
  );
  if (!rows.length) return null;
  const out = await lifePlaceRowsOut(env, req, rows, meId || 0);
  return out[0] || null;
}

async function lifeUploadImage(req, env) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  let fd;
  try {
    fd = await req.formData();
  } catch (e) {
    throw new HttpError(400, 'bad_form', '图片上传格式不对');
  }
  const purpose = String(fd.get('purpose') || '');
  if (!LIFE_IMAGE_PURPOSES[purpose]) throw new HttpError(400, 'bad_purpose', '图片用途只能是 place 或 review');
  const file = fd.get('file');
  if (!file || typeof file === 'string') throw new HttpError(400, 'bad_file', '没收到图片文件');
  let bytes;
  try {
    bytes = new Uint8Array(await file.arrayBuffer());
  } catch (e) {
    throw new HttpError(400, 'bad_file', '图片读取失败');
  }
  if (!bytes.length) throw new HttpError(400, 'bad_file', '图片是空的');
  if (bytes.length > LIFE_MAX_IMAGE_BYTES) {
    throw new HttpError(413, 'image_too_large', '图片太大了，单张最多 500 KB');
  }
  const mime = lifeMimeOfBytes(bytes);
  if (!mime) throw new HttpError(400, 'bad_image', '只支持 JPG / PNG / WebP 图片');
  await limit(env, 'lifeimg:' + u.id, 60, 3600);
  await lifeCleanupImages(env);
  const key = toHex(crypto.getRandomValues(new Uint8Array(16)));
  const now = Date.now();
  const ins = await env.DB.prepare(
    'INSERT INTO life_images (owner_id, purpose, img_key, mime, bytes, size, created_at) VALUES (?,?,?,?,?,?,?)'
  )
    .bind(u.id, purpose, key, mime, bytes, bytes.length, now)
    .run();
  const id = (ins.meta && ins.meta.last_row_id) || null;
  const url = lifeImageUrl(req, key);
  return json({ ok: true, id, url, thumbnail_url: url });
}

async function lifeImage(req, env, key) {
  await ensureLifeTables(env);
  const row = await env.DB.prepare('SELECT id, mime, bytes FROM life_images WHERE img_key=?')
    .bind(key)
    .first();
  if (!row) throw new HttpError(404, 'not_found', '图片不存在');
  const placeBind = await env.DB.prepare(
    'SELECT p.status FROM life_place_images pi JOIN life_places p ON p.id=pi.place_id WHERE pi.image_id=?'
  )
    .bind(row.id)
    .first();
  if (placeBind && placeBind.status !== 'approved') throw new HttpError(404, 'not_found', '图片不存在');
  const reviewBind = await env.DB.prepare(
    'SELECT r.status, p.status AS place_status FROM life_review_images ri ' +
      'JOIN life_reviews r ON r.id=ri.review_id JOIN life_places p ON p.id=r.place_id WHERE ri.image_id=?'
  )
    .bind(row.id)
    .first();
  if (reviewBind && (reviewBind.status !== 'approved' || reviewBind.place_status !== 'approved')) {
    throw new HttpError(404, 'not_found', '图片不存在');
  }
  const bytes = lifeBytesToUint8(row.bytes);
  if (!bytes) throw new HttpError(404, 'not_found', '图片不存在');
  return new Response(bytes, {
    status: 200,
    headers: {
      'content-type': row.mime || 'image/jpeg',
      'cache-control': 'no-store',
    },
  });
}

async function lifeListPlaces(req, env, url) {
  await ensureLifeTables(env);
  const sp = url.searchParams;
  const me = await currentUser(req, env);
  const myId = me ? me.id : 0;
  const paging = lifePaging(sp);
  const category = String(sp.get('category') || '').trim();
  const zone = String(sp.get('zone') || '').trim();
  const keyword = String(sp.get('keyword') || '').trim();
  const sort = String(sp.get('sort') || 'default').trim();
  const filter = String(sp.get('filter') || 'all').trim();
  if (category && !LIFE_CATEGORIES[category]) throw new HttpError(400, 'bad_category', '分类不存在');
  if (zone && !LIFE_ZONES[zone]) throw new HttpError(400, 'bad_zone', '范围只能填校内或周边');
  if (keyword.length > 80) throw new HttpError(400, 'bad_keyword', '关键词太长了');
  if (!['all', 'favorites', 'mine'].includes(filter)) throw new HttpError(400, 'bad_filter', '筛选条件不对');
  if ((filter === 'favorites' || filter === 'mine') && !me) {
    throw new HttpError(401, 'unauthorized', '请先登录');
  }
  const where = ["p.status='approved'"];
  const params = [];
  if (category) {
    where.push('p.category=?');
    params.push(category);
  }
  if (zone) {
    where.push('p.zone=?');
    params.push(zone);
  }
  if (keyword) {
    const like = lifeLikeParam(keyword);
    where.push(
      "(p.name LIKE ? ESCAPE '!' OR p.location LIKE ? ESCAPE '!' OR " +
        "EXISTS(SELECT 1 FROM life_reviews lr WHERE lr.place_id=p.id AND lr.status='approved' AND lr.body LIKE ? ESCAPE '!'))"
    );
    params.push(like, like, like);
  }
  if (filter === 'favorites') {
    where.push(
      'EXISTS(SELECT 1 FROM life_favorites lf WHERE lf.place_id=p.id AND lf.user_id=?)'
    );
    params.push(myId);
  } else if (filter === 'mine') {
    where.push(
      "EXISTS(SELECT 1 FROM life_reviews lr2 WHERE lr2.place_id=p.id AND lr2.user_id=? AND lr2.status='approved')"
    );
    params.push(myId);
  }
  let order = 'p.id ASC';
  if (sort === 'new') {
    order =
      "COALESCE((SELECT MAX(r.updated_at) FROM life_reviews r WHERE r.place_id=p.id AND r.status='approved'), p.created_at) DESC, p.id ASC";
  } else if (sort === 'avg') {
    order = '(avg_rating IS NULL) ASC, avg_rating DESC, p.id ASC';
  } else if (sort === 'count') {
    order = 'cnt DESC, p.id ASC';
  } else if (sort === 'unrated') {
    order = 'CASE WHEN cnt=0 THEN 0 ELSE 1 END ASC, p.id ASC';
  }
  const rows = await lifePlaceRows(
    env,
    where.join(' AND '),
    params,
    order,
    paging.limit + 1,
    paging.offset,
    myId
  );
  const hasMore = rows.length > paging.limit;
  const pageRows = hasMore ? rows.slice(0, paging.limit) : rows;
  const places = await lifePlaceRowsOut(env, req, pageRows, myId);
  return json({ ok: true, places, has_more: hasMore });
}

async function lifePlaceDetail(req, env, id) {
  await ensureLifeTables(env);
  const me = await currentUser(req, env);
  const myId = me ? me.id : 0;
  const rows = await lifePlaceRows(
    env,
    "p.id=? AND p.status='approved'",
    [id],
    'p.id ASC',
    1,
    0,
    myId
  );
  if (!rows.length) throw new HttpError(404, 'not_found', '没有这个档案');
  const p = rows[0];
  const placeList = await lifePlaceRowsOut(env, req, rows, myId);
  const place = placeList[0];
  const imagesMap = await lifeImagesByOwnerMap(env, req, 'place', [id]);
  const myReview = me ? await lifeReviewForUser(env, req, id, me.id, me.id) : null;
  const other = await env.DB.prepare(
    'SELECT COUNT(*) AS n FROM life_reviews WHERE place_id=? AND user_id<>?'
  )
    .bind(id, p.created_by)
    .first();
  const isAdmin = !!(me && isStaffUser(me));
  const canEdit = !!me && (isAdmin || me.id === p.created_by);
  const canDelete = !!me && (isAdmin || (me.id === p.created_by && !(other && other.n)));
  return json({
    ok: true,
    place,
    images: imagesMap[id] || [],
    my_review: myReview,
    can_edit: canEdit,
    can_delete: canDelete,
  });
}

async function lifeCreatePlace(req, env) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  const b = await body(req);
  const fields = lifeBuildPlaceFields(b, null);
  const imageIds = b.image_ids === undefined ? [] : lifeImageIds(b.image_ids);
  const existing = await env.DB.prepare(
    "SELECT id FROM life_places WHERE status='approved' AND category=? AND name=? AND location=?"
  )
    .bind(fields.category, fields.name, fields.location)
    .first();
  if (existing) {
    const place = await lifePlaceSummary(env, req, existing.id, u.id);
    return json({
      ok: true,
      created: false,
      existing_id: existing.id,
      place,
      message: '已有相同档案',
    });
  }
  const similar =
    (await env.DB.prepare(
      "SELECT id, location FROM life_places WHERE status='approved' AND category=? AND name=? AND location<>? " +
        'ORDER BY id ASC LIMIT 5'
    )
      .bind(fields.category, fields.name, fields.location)
      .all()).results || [];
  if (imageIds.length) await lifeValidateImageIds(env, u, imageIds, 'place', 'place', 0);
  await limit(env, 'lifeplace:' + u.id, 20, 86400);
  const now = Date.now();
  let ins;
  try {
    ins = await env.DB.prepare(
      'INSERT INTO life_places (name, category, zone, location, created_by, status, created_at, updated_at) ' +
        "VALUES (?,?,?,?,?,'approved',?,?)"
    )
      .bind(fields.name, fields.category, fields.zone, fields.location, u.id, now, now)
      .run();
  } catch (e) {
    if (String((e && e.message) || '').toUpperCase().includes('UNIQUE')) {
      const dup = await env.DB.prepare(
        "SELECT id FROM life_places WHERE status='approved' AND category=? AND name=? AND location=?"
      )
        .bind(fields.category, fields.name, fields.location)
        .first();
      if (dup) {
        const place = await lifePlaceSummary(env, req, dup.id, u.id);
        return json({
          ok: true,
          created: false,
          existing_id: dup.id,
          place,
          message: '已有相同档案',
        });
      }
    }
    throw e;
  }
  const id = (ins.meta && ins.meta.last_row_id) || null;
  if (imageIds.length && id) await lifeSetImages(env, 'place', id, imageIds);
  if (id && isStaffUser(u)) {
    await auditStaff(env, req, u, 'create_life_place', 'life_places', id, fields.name, {
      after: { name: fields.name, category: fields.category, zone: fields.zone, location: fields.location },
    });
  }
  const place = await lifePlaceSummary(env, req, id, u.id);
  const out = { ok: true, created: true, id, place };
  if (similar.length) {
    out.warning = 'same_name_other_location';
    out.similar = similar;
    out.message = '已有同名档案，但位置不同，请核对';
  }
  return json(out);
}

async function lifeUpdatePlace(req, env, id) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  const p = await env.DB.prepare('SELECT * FROM life_places WHERE id=?').bind(id).first();
  if (!p || p.status !== 'approved') throw new HttpError(404, 'not_found', '没有这个档案');
  if (!isStaffUser(u) && p.created_by !== u.id) throw new HttpError(403, 'forbidden', '只有创建者或管理员能改这个档案');
  const b = await body(req);
  const fields = lifeBuildPlaceFields(b, p);
  if (!isStaffUser(u) && fields.category !== p.category) {
    const other = await env.DB.prepare(
      'SELECT COUNT(*) AS n FROM life_reviews WHERE place_id=? AND user_id<>?'
    )
      .bind(id, p.created_by)
      .first();
    if (other && other.n) {
      throw new HttpError(403, 'has_reviews', '已有其他用户的点评，不能更改分类；请联系管理员处理');
    }
  }
  const imageIds = b.image_ids === undefined ? null : lifeImageIds(b.image_ids);
  if (imageIds !== null && imageIds.length) {
    await lifeValidateImageIds(env, u, imageIds, 'place', 'place', id);
  }
  const changed =
    fields.name !== p.name ||
    fields.category !== p.category ||
    fields.zone !== p.zone ||
    fields.location !== p.location;
  if (changed) {
    const dup = await env.DB.prepare(
      "SELECT id FROM life_places WHERE status='approved' AND category=? AND name=? AND location=? AND id<>?"
    )
      .bind(fields.category, fields.name, fields.location, id)
      .first();
    if (dup) {
      throw new HttpError(409, 'duplicate', '已有相同分类、名称和位置的档案');
    }
  }
  try {
    await env.DB.prepare(
      'UPDATE life_places SET name=?, category=?, zone=?, location=?, updated_at=? WHERE id=?'
    )
      .bind(fields.name, fields.category, fields.zone, fields.location, Date.now(), id)
      .run();
  } catch (e) {
    if (String((e && e.message) || '').toUpperCase().includes('UNIQUE')) {
      throw new HttpError(409, 'duplicate', '已有相同分类、名称和位置的档案');
    }
    throw e;
  }
  if (imageIds !== null) await lifeSetImages(env, 'place', id, imageIds);
  if (isStaffUser(u)) {
    await auditStaff(env, req, u, 'update_life_place', 'life_places', id, fields.name, {
      before: { name: p.name, category: p.category, zone: p.zone, location: p.location },
      after: { name: fields.name, category: fields.category, zone: fields.zone, location: fields.location },
    });
  }
  const place = await lifePlaceSummary(env, req, id, u.id);
  return json({ ok: true, place });
}

async function lifeDeletePlace(req, env, id) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  const p = await env.DB.prepare('SELECT * FROM life_places WHERE id=?').bind(id).first();
  if (!p) throw new HttpError(404, 'not_found', '没有这个档案');
  if (!isStaffUser(u) && p.created_by !== u.id) throw new HttpError(403, 'forbidden', '只有创建者或管理员能删这个档案');
  if (!isStaffUser(u)) {
    const other = await env.DB.prepare(
      'SELECT COUNT(*) AS n FROM life_reviews WHERE place_id=? AND user_id<>?'
    )
      .bind(id, p.created_by)
      .first();
    if (other && other.n) {
      throw new HttpError(409, 'has_reviews', '已有其他用户的点评，不能删除；请联系管理员处理');
    }
  }
  await lifeDeletePlaceCascade(env, id);
  await auditStaff(env, req, u, 'delete_life_place', 'life_places', id, '删除生活点评档案', {
    before: p,
  });
  return json({ ok: true });
}

async function lifeListReviews(req, env, placeId, sp) {
  await ensureLifeTables(env);
  const p = await env.DB.prepare("SELECT id FROM life_places WHERE id=? AND status='approved'")
    .bind(placeId)
    .first();
  if (!p) throw new HttpError(404, 'not_found', '没有这个档案');
  const me = await currentUser(req, env);
  const paging = lifePaging(sp);
  const sort = String(sp.get('sort') || 'new');
  const order =
    sort === 'likes' || sort === 'hot'
      ? '(SELECT COUNT(*) FROM life_review_likes l WHERE l.review_id=r.id) DESC, r.updated_at DESC, r.id DESC'
      : 'r.updated_at DESC, r.id DESC';
  const rows = await lifeFetchReviewRows(
    env,
    req,
    "r.place_id=? AND r.status='approved'",
    [placeId],
    me ? me.id : 0,
    order,
    paging.limit + 1,
    paging.offset
  );
  const hasMore = rows.length > paging.limit;
  const page = hasMore ? rows.slice(0, paging.limit) : rows;
  return json({ ok: true, reviews: page.map(lifeReviewOut), has_more: hasMore });
}

async function lifeSaveReview(req, env) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  const b = await body(req);
  const placeId = Number(b.place_id);
  if (!Number.isInteger(placeId) || placeId <= 0) throw new HttpError(400, 'bad_place', '缺少档案');
  const place = await env.DB.prepare("SELECT id FROM life_places WHERE id=? AND status='approved'")
    .bind(placeId)
    .first();
  if (!place) throw new HttpError(404, 'not_found', '没有这个档案');
  const old = await env.DB.prepare(
    'SELECT id, rating, body, status FROM life_reviews WHERE place_id=? AND user_id=?'
  )
    .bind(placeId, u.id)
    .first();
  if (old && old.status !== 'approved') {
    throw new HttpError(403, 'rejected', '这条点评已被下架，不能自行修改；如有疑问请在反馈箱说明');
  }
  let rating;
  if (b.rating !== undefined && b.rating !== null && String(b.rating).trim() !== '') {
    rating = Number(b.rating);
    if (!Number.isInteger(rating) || rating < 1 || rating > 5) {
      throw new HttpError(400, 'bad_rating', '请先选 1-5 颗星');
    }
  } else if (old) {
    rating = old.rating;
  } else {
    throw new HttpError(400, 'bad_rating', '请先选 1-5 颗星');
  }
  const hasBody = b.body !== undefined;
  const bodyText = hasBody ? String(b.body == null ? '' : b.body).trim() : old ? old.body : '';
  if (bodyText.length > 500) throw new HttpError(400, 'too_long', '文字最多 500 字');
  if (bodyText && hasBadWord(bodyText)) throw new HttpError(400, 'bad_word', '里面有不太合适的词，改一下再发吧');
  const hasImages = b.image_ids !== undefined;
  const imageIds = hasImages ? lifeImageIds(b.image_ids) : [];
  if (hasImages) {
    await lifeValidateImageIds(env, u, imageIds, 'review', 'review', old ? old.id : 0);
  }
  let savedId = old ? old.id : 0;
  if (!old) {
    // 需求卡的验收要求「先点星，随后立刻补文字和图片」，所以 5 秒冷却只在首次新建时做；
    // 已经存在的本人点评补充/修改不再被这段冷却拦住。
    await cooldown(env, 'lifereviewcd:' + u.id, 5);
    await limit(env, 'lifereview:' + u.id, 50, 86400);
    const now = Date.now();
    let ins;
    try {
      ins = await env.DB.prepare(
        'INSERT INTO life_reviews (place_id, user_id, rating, body, status, created_at, updated_at) ' +
          "VALUES (?,?,?,?,?,?,?)"
      )
        .bind(placeId, u.id, rating, bodyText, 'approved', now, now)
        .run();
    } catch (e) {
      if (String((e && e.message) || '').toUpperCase().includes('UNIQUE')) {
        throw new HttpError(409, 'already_reviewed', '你已经点评过这个档案，请刷新后修改');
      }
      throw e;
    }
    const id = (ins.meta && ins.meta.last_row_id) || null;
    savedId = id || 0;
    if (id && hasImages) await lifeSetImages(env, 'review', id, imageIds);
  } else {
    await limit(env, 'lifereview:' + u.id, 50, 86400);
    const oldImages = hasImages
      ? await lifeImageIdsFor(env, 'life_review_images', 'review_id', old.id)
      : null;
    const imagesChanged = hasImages && !lifeSameIds(oldImages, imageIds);
    const contentChanged = (hasBody && bodyText !== old.body) || imagesChanged;
    if (contentChanged) {
      await env.DB.prepare('UPDATE life_reviews SET rating=?, body=?, updated_at=? WHERE id=?')
        .bind(rating, bodyText, Date.now(), old.id)
        .run();
      await env.DB.prepare('DELETE FROM life_review_likes WHERE review_id=?').bind(old.id).run();
    } else {
      await env.DB.prepare('UPDATE life_reviews SET rating=? WHERE id=?').bind(rating, old.id).run();
    }
    if (contentChanged && hasImages) await lifeSetImages(env, 'review', old.id, imageIds);
  }
  if (isStaffUser(u)) {
    await auditStaff(env, req, u, 'save_life_review', 'life_reviews', savedId, '保存生活点评', {
      before: old || null,
      after: { place_id: placeId, rating, body: bodyText, image_ids: imageIds },
    });
  }
  const review = await lifeReviewForUser(env, req, placeId, u.id, u.id);
  const stats = await lifePlaceStats(env, req, placeId, u.id);
  return json({
    ok: true,
    review,
    avg: stats.avg,
    count: stats.count,
    top_review: stats.top_review,
  });
}

async function lifeDeleteReview(req, env, id) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  await ensureLifeTables(env);
  const row = await env.DB.prepare('SELECT * FROM life_reviews WHERE id=?')
    .bind(id)
    .first();
  if (!row) throw new HttpError(404, 'not_found', '没有这条点评');
  if (row.user_id !== u.id && !isStaffUser(u)) throw new HttpError(403, 'forbidden', '只能删自己的点评');
  await lifeDeleteReviewCascade(env, id);
  await auditStaff(env, req, u, 'delete_life_review', 'life_reviews', id, '删除生活点评', { before: row });
  const stats = await lifePlaceStats(env, req, row.place_id, u.id);
  return json({ ok: true, avg: stats.avg, count: stats.count, top_review: stats.top_review });
}

async function lifeLikeReview(req, env, id) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  const b = await body(req);
  if (typeof b.liked !== 'boolean') throw new HttpError(400, 'bad_liked', 'liked 必须是布尔值');
  const rv = await env.DB.prepare(
    'SELECT r.id, r.place_id, r.body, r.status, p.status AS place_status ' +
      'FROM life_reviews r JOIN life_places p ON p.id=r.place_id WHERE r.id=?'
  )
    .bind(id)
    .first();
  if (!rv || rv.status !== 'approved' || rv.place_status !== 'approved') {
    throw new HttpError(404, 'not_found', '点评不存在');
  }
  if (b.liked) {
    if (!String(rv.body || '').trim()) {
      const img = await env.DB.prepare('SELECT 1 FROM life_review_images WHERE review_id=? LIMIT 1')
        .bind(id)
        .first();
      if (!img) throw new HttpError(400, 'empty_review', '只有文字或图片点评可以点赞');
    }
    await limit(env, 'lifelike:' + u.id, 60, 600);
    await env.DB.prepare(
      'INSERT OR IGNORE INTO life_review_likes (review_id, user_id, created_at) VALUES (?,?,?)'
    )
      .bind(id, u.id, Date.now())
      .run();
  } else {
    await env.DB.prepare('DELETE FROM life_review_likes WHERE review_id=? AND user_id=?')
      .bind(id, u.id)
      .run();
  }
  const c = await env.DB.prepare('SELECT COUNT(*) AS n FROM life_review_likes WHERE review_id=?')
    .bind(id)
    .first();
  const stats = await lifePlaceStats(env, req, rv.place_id, u.id);
  return json({ ok: true, liked: b.liked, likes: (c && c.n) || 0, top_review: stats.top_review });
}

async function lifeFavoritePlace(req, env, id) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  const b = await body(req);
  if (typeof b.favorited !== 'boolean') throw new HttpError(400, 'bad_favorited', 'favorited 必须是布尔值');
  const p = await env.DB.prepare("SELECT id FROM life_places WHERE id=? AND status='approved'")
    .bind(id)
    .first();
  if (!p) throw new HttpError(404, 'not_found', '没有这个档案');
  if (b.favorited) {
    await env.DB.prepare(
      'INSERT OR IGNORE INTO life_favorites (user_id, place_id, created_at) VALUES (?,?,?)'
    )
      .bind(u.id, id, Date.now())
      .run();
  } else {
    await env.DB.prepare('DELETE FROM life_favorites WHERE user_id=? AND place_id=?')
      .bind(u.id, id)
      .run();
  }
  return json({ ok: true, favorited: b.favorited });
}

async function lifeCreateReport(req, env) {
  const u = await requireActive(req, env);
  await ensureLifeTables(env);
  const b = await body(req);
  const targetType = String(b.target_type || '').trim();
  const targetId = Number(b.target_id);
  const reason = String(b.reason || '').trim().slice(0, 200);
  if (targetType !== 'place' && targetType !== 'review') {
    throw new HttpError(400, 'bad_target', '只能举报档案或点评');
  }
  if (!Number.isInteger(targetId) || targetId <= 0) throw new HttpError(400, 'bad_target', '缺少举报对象');
  if (!reason) throw new HttpError(400, 'bad_reason', '请填写举报原因');
  if (targetType === 'place') {
    const p = await env.DB.prepare("SELECT id FROM life_places WHERE id=? AND status='approved'")
      .bind(targetId)
      .first();
    if (!p) throw new HttpError(404, 'not_found', '举报的档案不存在');
  } else {
    const r = await env.DB.prepare(
      "SELECT r.id FROM life_reviews r JOIN life_places p ON p.id=r.place_id " +
        "WHERE r.id=? AND r.status='approved' AND p.status='approved'"
    )
      .bind(targetId)
      .first();
    if (!r) throw new HttpError(404, 'not_found', '举报的点评不存在');
  }
  await limit(env, 'lifereport:' + u.id, 10, 86400);
  const ins = await env.DB.prepare(
    'INSERT INTO life_reports (target_type, target_id, user_id, reason, status, created_at) ' +
      "VALUES (?,?,?,?,'open',?)"
  )
    .bind(targetType, targetId, u.id, reason, Date.now())
    .run();
  return json({ ok: true, id: (ins.meta && ins.meta.last_row_id) || null });
}

async function lifeDeleteReviewCascade(env, id) {
  const imageIds = await lifeImageIdsFor(env, 'life_review_images', 'review_id', id);
  const stmts = [
    env.DB.prepare('DELETE FROM life_review_likes WHERE review_id=?').bind(id),
    env.DB.prepare("DELETE FROM life_reports WHERE target_type='review' AND target_id=?").bind(id),
    env.DB.prepare('DELETE FROM life_review_images WHERE review_id=?').bind(id),
  ];
  if (imageIds.length) {
    stmts.push(
      env.DB.prepare('DELETE FROM life_images WHERE id IN (' + imageIds.map(() => '?').join(',') + ')').bind(
        ...imageIds
      )
    );
  }
  stmts.push(env.DB.prepare('DELETE FROM life_reviews WHERE id=?').bind(id));
  await env.DB.batch(stmts);
}

async function lifeDeletePlaceCascade(env, id) {
  const reviews = await env.DB.prepare('SELECT id FROM life_reviews WHERE place_id=?').bind(id).all();
  for (const r of reviews.results || []) await lifeDeleteReviewCascade(env, r.id);
  await lifeDeleteImagesFor(env, 'place', id);
  await env.DB.batch([
    env.DB.prepare('DELETE FROM life_favorites WHERE place_id=?').bind(id),
    env.DB.prepare("DELETE FROM life_reports WHERE target_type='place' AND target_id=?").bind(id),
    env.DB.prepare('DELETE FROM life_places WHERE id=?').bind(id),
  ]);
}

function lifeAdminPaging(sp) {
  let limit = Number(sp && sp.get ? sp.get('limit') : null);
  if (!Number.isInteger(limit) || limit <= 0) limit = 100;
  limit = Math.min(limit, 200);
  let offset = Number(sp && sp.get ? sp.get('offset') : null);
  if (!Number.isInteger(offset) || offset < 0) offset = 0;
  return { limit, offset };
}

async function adminLifeRoute(req, env, p, m, actorUser) {
  await ensureLifeTables(env);
  const sp = new URL(req.url).searchParams;

  if (p === '/api/admin/life/places' && m === 'GET') {
    const status = String(sp.get('status') || 'all');
    if (!['all', 'approved', 'hidden', 'merged'].includes(status)) {
      throw new HttpError(400, 'bad_status', '状态参数不对');
    }
    const q = String(sp.get('q') || '').trim();
    const paging = lifeAdminPaging(sp);
    let where = '1=1';
    const params = [];
    if (status !== 'all') {
      where += ' AND p.status=?';
      params.push(status);
    }
    if (q) {
      const like = lifeLikeParam(q);
      where += " AND (p.name LIKE ? ESCAPE '!' OR p.location LIKE ? ESCAPE '!')";
      params.push(like, like);
    }
    const rs = await env.DB.prepare(
      'SELECT p.id, p.name, p.category, p.zone, p.location, p.created_by, p.status, ' +
        'p.created_at, p.updated_at, u.nickname AS creator, ' +
        '(SELECT COUNT(*) FROM life_reviews r WHERE r.place_id=p.id) AS review_count ' +
        'FROM life_places p LEFT JOIN users u ON u.id=p.created_by WHERE ' +
        where +
        ' ORDER BY p.id DESC LIMIT ? OFFSET ?'
    )
      .bind(...params, paging.limit + 1, paging.offset)
      .all();
    const rows = rs.results || [];
    const hasMore = rows.length > paging.limit;
    const page = hasMore ? rows.slice(0, paging.limit) : rows;
    const imgs = await lifeImagesByOwnerMap(
      env,
      req,
      'place',
      page.map((r) => r.id)
    );
    const places = page.map((r) => ({
      ...r,
      cover: (imgs[r.id] || [])[0] || null,
    }));
    return json({ ok: true, places, has_more: hasMore });
  }

  if (p === '/api/admin/life/reviews' && m === 'GET') {
    const status = String(sp.get('status') || 'all');
    if (!['all', 'approved', 'hidden'].includes(status)) {
      throw new HttpError(400, 'bad_status', '状态参数不对');
    }
    const placeId = Number(sp.get('place_id') || 0);
    const paging = lifeAdminPaging(sp);
    let where = '1=1';
    const params = [];
    if (status !== 'all') {
      where += ' AND r.status=?';
      params.push(status);
    }
    if (placeId) {
      where += ' AND r.place_id=?';
      params.push(placeId);
    }
    const rs = await env.DB.prepare(
      'SELECT r.id, r.place_id, r.user_id, r.rating, r.body, r.status, r.created_at, r.updated_at, ' +
        'u.nickname, u.seq, p.name AS place_name, p.status AS place_status, ' +
        '(SELECT COUNT(*) FROM life_review_likes l WHERE l.review_id=r.id) AS likes ' +
        'FROM life_reviews r JOIN users u ON u.id=r.user_id JOIN life_places p ON p.id=r.place_id ' +
        'WHERE ' +
        where +
        ' ORDER BY r.id DESC LIMIT ? OFFSET ?'
    )
      .bind(...params, paging.limit + 1, paging.offset)
      .all();
    const rows = rs.results || [];
    const hasMore = rows.length > paging.limit;
    const page = hasMore ? rows.slice(0, paging.limit) : rows;
    const imgs = await lifeImagesByOwnerMap(
      env,
      req,
      'review',
      page.map((r) => r.id)
    );
    for (const r of page) r.images = imgs[r.id] || [];
    return json({ ok: true, reviews: page, has_more: hasMore });
  }

  if (p === '/api/admin/life/reports' && m === 'GET') {
    const status = String(sp.get('status') || 'open');
    if (!['all', 'open', 'done'].includes(status)) {
      throw new HttpError(400, 'bad_status', '状态参数不对');
    }
    const paging = lifeAdminPaging(sp);
    const where = status === 'all' ? '1=1' : 'rp.status=?';
    const params = status === 'all' ? [] : [status];
    const rs = await env.DB.prepare(
      'SELECT rp.id, rp.target_type, rp.target_id, rp.reason, rp.status, rp.created_at, ' +
        'ru.nickname AS reporter, p.name AS place_name, p.location AS place_location, ' +
        'r.body AS review_body, r.rating AS review_rating, r.place_id AS review_place_id, ' +
        'rp2.name AS review_place_name, ru2.nickname AS review_nickname ' +
        'FROM life_reports rp LEFT JOIN users ru ON ru.id=rp.user_id ' +
        'LEFT JOIN life_places p ON rp.target_type=\'place\' AND p.id=rp.target_id ' +
        'LEFT JOIN life_reviews r ON rp.target_type=\'review\' AND r.id=rp.target_id ' +
        'LEFT JOIN life_places rp2 ON rp2.id=r.place_id ' +
        'LEFT JOIN users ru2 ON ru2.id=r.user_id ' +
        'WHERE ' +
        where +
        ' ORDER BY rp.id DESC LIMIT ? OFFSET ?'
    )
      .bind(...params, paging.limit + 1, paging.offset)
      .all();
    const rows = rs.results || [];
    const hasMore = rows.length > paging.limit;
    return json({
      ok: true,
      reports: hasMore ? rows.slice(0, paging.limit) : rows,
      has_more: hasMore,
    });
  }

  if (p === '/api/admin/life/place/merge' && m === 'POST') {
    const b = await body(req);
    const targetId = Number(b.id);
    const sourceId = Number(b.absorb_id);
    if (!Number.isInteger(targetId) || !Number.isInteger(sourceId) || targetId <= 0 || sourceId <= 0) {
      throw new HttpError(400, 'bad_input', '缺少 id 或 absorb_id');
    }
    if (targetId === sourceId) throw new HttpError(400, 'bad_input', '不能合并自己');
    const target = await env.DB.prepare('SELECT * FROM life_places WHERE id=?').bind(targetId).first();
    const source = await env.DB.prepare('SELECT * FROM life_places WHERE id=?').bind(sourceId).first();
    if (!target) throw new HttpError(404, 'not_found', '保留的档案不存在');
    if (!source) throw new HttpError(404, 'not_found', '要合并的档案不存在');
    if (target.status === 'merged' || source.status === 'merged') {
      throw new HttpError(400, 'merged', '已合并的档案不能再次合并');
    }
    const conflict = await env.DB.prepare(
      'SELECT COUNT(*) AS n FROM life_reviews s WHERE s.place_id=? ' +
        'AND EXISTS(SELECT 1 FROM life_reviews t WHERE t.place_id=? AND t.user_id=s.user_id)'
    )
      .bind(sourceId, targetId)
      .first();
    if (conflict && conflict.n) {
      throw new HttpError(409, 'merge_conflict', '有用户同时评价了这两条档案，请先处理重复点评再合并');
    }
    const targetImgs = await lifeImageIdsFor(env, 'life_place_images', 'place_id', targetId);
    const sourceImgs = await lifeImageIdsFor(env, 'life_place_images', 'place_id', sourceId);
    if (targetImgs.length + sourceImgs.length > LIFE_MAX_IMAGES) {
      throw new HttpError(409, 'merge_images', '两条档案合计超过 3 张照片，请先移除部分图片再合并');
    }
    const combined = targetImgs.concat(sourceImgs);
    const imgStmts = [
      env.DB.prepare('DELETE FROM life_place_images WHERE place_id IN (?,?)').bind(targetId, sourceId),
    ];
    combined.forEach((imageId, sort) =>
      imgStmts.push(
        env.DB.prepare(
          'INSERT INTO life_place_images (place_id, image_id, sort) VALUES (?,?,?)'
        ).bind(targetId, imageId, sort)
      )
    );
    await env.DB.batch(imgStmts);
    await env.DB.batch([
      env.DB.prepare('UPDATE life_reviews SET place_id=? WHERE place_id=?').bind(targetId, sourceId),
      env.DB.prepare(
        'INSERT OR IGNORE INTO life_favorites (user_id, place_id, created_at) ' +
          'SELECT user_id, ?, created_at FROM life_favorites WHERE place_id=?'
      ).bind(targetId, sourceId),
      env.DB.prepare('DELETE FROM life_favorites WHERE place_id=?').bind(sourceId),
      env.DB.prepare(
        "UPDATE life_reports SET target_id=? WHERE target_type='place' AND target_id=?"
      ).bind(targetId, sourceId),
      env.DB.prepare("UPDATE life_places SET status='merged', updated_at=? WHERE id=?").bind(
        Date.now(),
        sourceId
      ),
    ]);
    await auditStaff(env, req, actorUser, 'merge_life_place', 'life_places', sourceId, sourceId + '->' + targetId, {
      before: { target, source },
      after: { target_id: targetId, merged_id: sourceId },
    });
    return json({ ok: true, target_id: targetId, merged_id: sourceId, message: '已合并重复档案' });
  }

  if (p === '/api/admin/life/place' && m === 'POST') {
    const b = await body(req);
    const id = Number(b.id);
    const action = String(b.action || '');
    if (!Number.isInteger(id) || id <= 0) throw new HttpError(400, 'bad_input', '缺少 id');
    const row = await env.DB.prepare('SELECT id, status, category, name, location FROM life_places WHERE id=?')
      .bind(id)
      .first();
    if (!row) throw new HttpError(404, 'not_found', '档案不存在');
    if (action === 'hide') {
      if (row.status === 'merged') throw new HttpError(400, 'merged', '已合并的档案不能再操作');
      await env.DB.prepare("UPDATE life_places SET status='hidden', updated_at=? WHERE id=?")
        .bind(Date.now(), id)
        .run();
    } else if (action === 'restore') {
      if (row.status === 'merged') throw new HttpError(400, 'merged', '已合并的档案不能恢复');
      const dup = await env.DB.prepare(
        "SELECT id FROM life_places WHERE status='approved' AND id<>? AND category=? AND name=? AND location=?"
      )
        .bind(id, row.category, row.name, row.location)
        .first();
      if (dup) {
        throw new HttpError(409, 'duplicate', '已有相同档案，不能直接恢复；请先合并或删除重复档案');
      }
      await env.DB.prepare("UPDATE life_places SET status='approved', updated_at=? WHERE id=?")
        .bind(Date.now(), id)
        .run();
    } else if (action === 'delete') {
      await lifeDeletePlaceCascade(env, id);
    } else {
      throw new HttpError(400, 'bad_action', '未知操作');
    }
    await auditStaff(env, req, actorUser, action + '_life_place', 'life_places', id, row.name, {
      before: row,
      after: { status: action === 'delete' ? 'deleted' : action === 'hide' ? 'hidden' : 'approved' },
    });
    return json({ ok: true });
  }

  if (p === '/api/admin/life/review' && m === 'POST') {
    const b = await body(req);
    const id = Number(b.id);
    const action = String(b.action || '');
    if (!Number.isInteger(id) || id <= 0) throw new HttpError(400, 'bad_input', '缺少 id');
    const row = await env.DB.prepare('SELECT * FROM life_reviews WHERE id=?')
      .bind(id)
      .first();
    if (!row) throw new HttpError(404, 'not_found', '点评不存在');
    if (action === 'hide') {
      await env.DB.prepare("UPDATE life_reviews SET status='hidden', updated_at=? WHERE id=?")
        .bind(Date.now(), id)
        .run();
    } else if (action === 'restore') {
      await env.DB.prepare("UPDATE life_reviews SET status='approved', updated_at=? WHERE id=?")
        .bind(Date.now(), id)
        .run();
    } else if (action === 'delete') {
      await lifeDeleteReviewCascade(env, id);
    } else {
      throw new HttpError(400, 'bad_action', '未知操作');
    }
    await auditStaff(env, req, actorUser, action + '_life_review', 'life_reviews', id, '生活点评', {
      before: row,
      after: { status: action === 'delete' ? 'deleted' : action === 'hide' ? 'hidden' : 'approved' },
    });
    return json({ ok: true });
  }

  if (p === '/api/admin/life/image' && m === 'POST') {
    const b = await body(req);
    const id = Number(b.id);
    if (!Number.isInteger(id) || id <= 0) throw new HttpError(400, 'bad_input', '缺少图片 id');
    const img = await env.DB.prepare('SELECT id, img_key, mime, size, created_at FROM life_images WHERE id=?').bind(id).first();
    if (!img) throw new HttpError(404, 'not_found', '图片不存在');
    const placeBind = await env.DB.prepare('SELECT place_id FROM life_place_images WHERE image_id=?')
      .bind(id)
      .first();
    const reviewBind = await env.DB.prepare('SELECT review_id FROM life_review_images WHERE image_id=?')
      .bind(id)
      .first();
    const stmts = [];
    if (placeBind) {
      stmts.push(
        env.DB.prepare('DELETE FROM life_place_images WHERE image_id=?').bind(id)
      );
    }
    if (reviewBind) {
      stmts.push(
        env.DB.prepare('DELETE FROM life_review_likes WHERE review_id=?').bind(reviewBind.review_id),
        env.DB.prepare('DELETE FROM life_review_images WHERE image_id=?').bind(id),
        env.DB.prepare('UPDATE life_reviews SET updated_at=? WHERE id=?').bind(
          Date.now(),
          reviewBind.review_id
        )
      );
    }
    stmts.push(env.DB.prepare('DELETE FROM life_images WHERE id=?').bind(id));
    await env.DB.batch(stmts);
    await auditStaff(env, req, actorUser, 'delete_life_image', 'life_images', id, '删除违规图片', {
      before: { image: img, place_id: placeBind ? placeBind.place_id : null, review_id: reviewBind ? reviewBind.review_id : null },
    });
    return json({ ok: true });
  }

  if (p === '/api/admin/life/report' && m === 'POST') {
    const b = await body(req);
    const id = Number(b.id);
    const action = String(b.action || '');
    if (!Number.isInteger(id) || id <= 0) throw new HttpError(400, 'bad_input', '缺少 id');
    const row = await env.DB.prepare('SELECT id, status FROM life_reports WHERE id=?').bind(id).first();
    if (!row) throw new HttpError(404, 'not_found', '举报不存在');
    if (action === 'resolve' || action === 'done') {
      await env.DB.prepare("UPDATE life_reports SET status='done' WHERE id=?").bind(id).run();
    } else if (action === 'reopen' || action === 'open') {
      await env.DB.prepare("UPDATE life_reports SET status='open' WHERE id=?").bind(id).run();
    } else {
      throw new HttpError(400, 'bad_action', '未知操作');
    }
    await auditStaff(env, req, actorUser, action + '_life_report', 'life_reports', id, '处理生活点评举报', {
      before: row,
      after: { status: action === 'resolve' || action === 'done' ? 'done' : 'open' },
    });
    return json({ ok: true });
  }

  throw new HttpError(404, 'not_found', '管理接口不存在');
}

// 操作日志（仅所有者/管理口令可看；运营管理员看不到）
async function adminListOperations(req, env) {
  await ensureOpsSchema(env);
  const sp = new URL(req.url).searchParams;
  let limit = Number(sp.get('limit') || 100);
  if (!Number.isInteger(limit) || limit <= 0) limit = 100;
  limit = Math.min(limit, 200);
  let offset = Number(sp.get('offset') || 0);
  if (!Number.isInteger(offset) || offset < 0) offset = 0;
  let where = '1=1';
  const params = [];
  const role = String(sp.get('role') || '').trim();
  if (role) {
    where += ' AND l.actor_role=?';
    params.push(role);
  }
  const action = String(sp.get('action') || '').trim();
  if (action) {
    where += ' AND l.action LIKE ?';
    params.push(action + '%');
  }
  const q = String(sp.get('q') || '').trim();
  if (q) {
    const like = '%' + q.replace(/[%_]/g, '') + '%';
    where += " AND (l.action LIKE ? OR l.target LIKE ? OR l.detail LIKE ? OR l.actor LIKE ? OR u.nickname LIKE ?)";
    params.push(like, like, like, like, like);
  }
  const rs = await env.DB.prepare(
    'SELECT l.id, l.actor, l.actor_id, l.actor_role, l.action, l.target, l.target_type, ' +
      'l.target_id, l.detail, l.before_json, l.after_json, l.source, l.ip, l.created_at, ' +
      'u.nickname AS actor_nickname, u.seq AS actor_seq ' +
      'FROM audit_log l LEFT JOIN users u ON u.id=l.actor_id WHERE ' +
      where +
      ' ORDER BY l.id DESC LIMIT ? OFFSET ?'
  )
    .bind(...params, limit + 1, offset)
    .all();
  const rows = rs.results || [];
  const hasMore = rows.length > limit;
  return json({ ok: true, operations: hasMore ? rows.slice(0, limit) : rows, has_more: hasMore });
}

const BACKUP_TABLES = ['users', 'teachers', 'teacher_subjects', 'reviews', 'replies', 'reports', 'feedback', 'courses', 'course_reviews', 'course_replies', 'audit_log', 'sessions', 'rate_limits', 'email_codes', 'usage_days', 'titles', 'user_titles', 'user_equipped_title', 'ticket_ledger', 'title_settlements', 'user_messages', 'user_notification_state'];

function sqlLiteral(v) {
  if (v === null || v === undefined) return 'NULL';
  if (typeof v === 'number') return Number.isFinite(v) ? String(v) : 'NULL';
  if (typeof v === 'boolean') return v ? '1' : '0';
  return "'" + String(v).replace(/'/g, "''") + "'";
}

async function dumpDatabase(env) {
  const lines = ['-- teacher-rating D1 backup', '-- ' + new Date().toISOString(), 'PRAGMA foreign_keys=OFF;', 'BEGIN;'];
  const counts = {};
  for (const t of BACKUP_TABLES) {
    let rs;
    try { rs = await env.DB.prepare('SELECT * FROM ' + t).all(); } catch (e) { continue; }
    const rows = rs.results || [];
    counts[t] = rows.length;
    if (!rows.length) continue;
    lines.push('', '-- ' + t + ': ' + rows.length + ' rows');
    for (const r of rows) {
      const cols = Object.keys(r);
      lines.push('INSERT INTO ' + t + ' (' + cols.join(', ') + ') VALUES (' + cols.map((k) => sqlLiteral(r[k])).join(', ') + ');');
    }
  }
  lines.push('', 'COMMIT;');
  return { sql: lines.join('\n'), counts };
}
/* -------------------------------- 管理端 ------------------------------ */

async function adminRoute(req, env, p, m) {
  const token = req.headers.get('x-admin-token') || '';
  const tokenOk = safeEqual(token, env.ADMIN_TOKEN);

  // 生活点评的全套后台能力授予运营管理员：可以用社区账号 Bearer，也可以继续用管理口令。
  if (p.startsWith('/api/admin/life/')) {
    if (tokenOk) return adminLifeRoute(req, env, p, m, null);
    const u = await currentUser(req, env);
    if (!u) throw new HttpError(401, 'unauthorized', '管理口令不对');
    if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员或运营管理员能操作');
    if (statusOf(u) !== 'active') throw new HttpError(403, 'forbidden', '账号不可用');
    return adminLifeRoute(req, env, p, m, u);
  }

  if (!tokenOk) throw new HttpError(401, 'unauthorized', '管理口令不对');

  let messageHit = p.match(/^\/api\/admin\/users\/(\d+)\/messages$/);
  if (messageHit && m === 'GET') return adminMessageThread(env, Number(messageHit[1]));
  if (messageHit && m === 'POST') return adminSendMessage(req, env, Number(messageHit[1]), null);

  if (p === '/api/admin/titles' && m === 'GET') return adminListTitles(env);
  if (p === '/api/admin/title' && m === 'POST') return adminSaveTitle(req, env);
  if (p === '/api/admin/title/grant' && m === 'POST') return adminGrantTitle(req, env);
  if (p === '/api/admin/titles/settle' && m === 'POST') return adminSettleTitles(req, env);
  if (p === '/api/admin/tickets' && m === 'GET') return adminTicketLedger(req, env);
  if (p === '/api/admin/tickets/batch' && m === 'POST') return adminBatchTickets(req, env);
  if (p === '/api/admin/tickets/grant' && m === 'POST') return adminManualTickets(req, env);

if (p === '/api/admin/overview' && m === 'GET') {
  const one = async (sql) => (await env.DB.prepare(sql).first()) || {};
  const a = await one("SELECT COUNT(*) AS n FROM reviews WHERE status='pending'");
  const b = await one("SELECT COUNT(*) AS n FROM teachers WHERE status='pending'");
  const c = await one("SELECT COUNT(*) AS n FROM users WHERE status='pending'");
  const d = await one("SELECT COUNT(*) AS n FROM reports WHERE status='open'");
  const e = await one("SELECT COUNT(*) AS n FROM reviews WHERE status='approved'");
  const f = await one("SELECT COUNT(*) AS n FROM teachers WHERE status='approved'");
  return json({
    ok: true,
    pending_reviews: a.n || 0, pending_teachers: b.n || 0, pending_users: c.n || 0, open_reports: d.n || 0,
    approved_reviews: e.n || 0, approved_teachers: f.n || 0,
  });
}

  if (p === '/api/admin/reviews' && m === 'GET') {
    const rs = await env.DB.prepare(
      'SELECT r.id, r.body, r.created_at, r.status, r.teacher_id, t.name AS teacher_name, ' +
        'u.id AS user_id, u.nickname, u.sid_tail, u.realname_enc ' +
        'FROM reviews r JOIN teachers t ON t.id=r.teacher_id JOIN users u ON u.id=r.user_id ' +
        "WHERE r.status=? ORDER BY r.id DESC LIMIT 200"
    ).bind(new URL(req.url).searchParams.get('status') || 'pending').all();
    const rows = await Promise.all((rs.results || []).map(async (r) => ({
      ...r,
      realname: r.realname_enc ? await safeDec(env, r.realname_enc) : null,
      realname_enc: undefined,
    })));
    return json({ ok: true, reviews: rows });
  }

  if (p === '/api/admin/review' && m === 'POST') {
    const b = await body(req);
    const id = Number(b.id);
    const action = String(b.action || '');
    if (!id) throw new HttpError(400, 'bad_input', '缺少 id');
    const before = await env.DB.prepare(
      'SELECT id, teacher_id, user_id, rating, body, status, created_at, updated_at FROM reviews WHERE id=?'
    ).bind(id).first();
    if (action === 'approve') {
      await env.DB.prepare("UPDATE reviews SET status='approved', updated_at=? WHERE id=?").bind(Date.now(), id).run();
    } else if (action === 'reject') {
      await env.DB.prepare("UPDATE reviews SET status='rejected' WHERE id=?").bind(id).run();
    } else if (action === 'delete') {
      await env.DB.prepare('DELETE FROM reviews WHERE id=?').bind(id).run();
    } else {
      throw new HttpError(400, 'bad_action', '未知操作');
    }
    await auditStaff(env, req, null, action + '_review', 'reviews', id, action, {
      before,
      after: action === 'delete' ? { deleted: true } : { status: action === 'approve' ? 'approved' : 'rejected' },
    });
    return json({ ok: true });
  }

  if (p === '/api/admin/teachers' && m === 'GET') {
    const rs = await env.DB.prepare(
      'SELECT id, name, subject, status, created_at FROM teachers WHERE status=? ORDER BY id DESC LIMIT 200'
    ).bind(new URL(req.url).searchParams.get('status') || 'pending').all();
    return json({ ok: true, teachers: rs.results || [] });
  }

  if (p === '/api/admin/teacher' && m === 'POST') {
    const b = await body(req);
    const id = Number(b.id);
    const action = String(b.action || '');
    if (!id) throw new HttpError(400, 'bad_input', '缺少 id');
    const before = await env.DB.prepare('SELECT id, name, subject, status, created_at FROM teachers WHERE id=?')
      .bind(id).first();
    if (action === 'approve') {
      await env.DB.prepare("UPDATE teachers SET status='approved' WHERE id=?").bind(id).run();
    } else if (action === 'reject') {
      await env.DB.prepare("UPDATE teachers SET status='rejected' WHERE id=?").bind(id).run();
    } else {
      throw new HttpError(400, 'bad_action', '未知操作');
    }
    await auditStaff(env, req, null, action + '_teacher', 'teachers', id, action, {
      before,
      after: { status: action === 'approve' ? 'approved' : 'rejected' },
    });
    return json({ ok: true });
  }

  if (p === '/api/admin/users' && m === 'GET') {
    await ensureAvatarTable(env);
    const url = new URL(req.url);
    const page = Math.max(1, Math.floor(Number(url.searchParams.get('page')) || 1));
    const perPage = 20;
    const q = String(url.searchParams.get('q') || '').trim().slice(0, 40);
    const where = q ? ' WHERE (nickname LIKE ? OR CAST(seq AS TEXT) LIKE ?)' : '';
    const args = q ? ['%' + q + '%', '%' + q + '%'] : [];
    const totalRow = await env.DB.prepare('SELECT COUNT(*) AS n FROM users' + where).bind(...args).first();
    const total = Number((totalRow && totalRow.n) || 0);
    const totalPages = Math.max(1, Math.ceil(total / perPage));
    const rs = await env.DB.prepare(
      'SELECT id, seq, nickname, sid_tail, status, is_admin, is_ops, ban_until, ban_reason, realname_enc, created_at, ' +
        '(SELECT ver FROM avatars av WHERE av.user_id=users.id) AS avatar_ver ' +
        'FROM users' + where + ' ORDER BY id DESC LIMIT ? OFFSET ?'
    ).bind(...args, perPage, (page - 1) * perPage).all();
    const rows = await Promise.all((rs.results || []).map(async (u) => ({
      ...u,
      realname: u.realname_enc ? await safeDec(env, u.realname_enc) : null,
      realname_enc: undefined,
    })));
    return json({
      ok: true,
      users: rows,
      page,
      per_page: perPage,
      total,
      total_pages: totalPages,
      has_more: page < totalPages,
    });
  }

  if (p === '/api/admin/user' && m === 'POST') {
    const b = await body(req);
    const id = Number(b.id);
    const action = String(b.action || '');
    if (!id) throw new HttpError(400, 'bad_input', '缺少 id');
    const before = await env.DB.prepare(
      'SELECT id, nickname, status, ban_until, ban_reason FROM users WHERE id=?'
    ).bind(id).first();
    if (action === 'activate') {
      await env.DB.prepare("UPDATE users SET status='active' WHERE id=?").bind(id).run();
    } else if (action === 'ban') {
      const days = Math.max(0, Math.min(3650, Number(b.days) || 0));
      const until = days > 0 ? Date.now() + days * 86400000 : null;
      await env.DB.prepare("UPDATE users SET status='banned', ban_until=?, ban_reason=? WHERE id=?")
        .bind(until, String(b.reason || '').slice(0, 100) || null, id).run();
    } else if (action === 'unban') {
      await env.DB.prepare("UPDATE users SET status='active', ban_until=NULL, ban_reason=NULL WHERE id=?").bind(id).run();
    } else {
      throw new HttpError(400, 'bad_action', '未知操作');
    }
    const after = await env.DB.prepare('SELECT id, nickname, status, ban_until, ban_reason FROM users WHERE id=?')
      .bind(id).first();
    await auditStaff(env, req, null, action + '_user', 'users', id, action, { before, after });
    return json({ ok: true });
  }

  if (p === '/api/admin/reports' && m === 'GET') {
    const rs = await env.DB.prepare(
      'SELECT rp.id, rp.reason, rp.created_at, rp.review_id, r.body AS review_body, t.name AS teacher_name ' +
        'FROM reports rp LEFT JOIN reviews r ON r.id=rp.review_id LEFT JOIN teachers t ON t.id=r.teacher_id ' +
        "WHERE rp.status='open' ORDER BY rp.id DESC LIMIT 200"
    ).all();
    return json({ ok: true, reports: rs.results || [] });
  }

  if (p === '/api/admin/operations' && m === 'GET') return adminListOperations(req, env);

  if (p === '/api/admin/backup' && m === 'GET') {
    const dump = await dumpDatabase(env);
    await auditStaff(env, req, null, 'backup_database', 'audit_log', 'download', '导出数据库备份', {
      after: { counts: dump.counts },
    });
    const stamp = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
    return new Response(dump.sql, {
      headers: {
        'content-type': 'text/plain; charset=utf-8',
        'cache-control': 'no-store',
        'content-disposition': 'attachment; filename="backup-' + stamp + '.sql"',
        'x-backup-counts': JSON.stringify(dump.counts),
      },
    });
  }
  throw new HttpError(404, 'not_found', '管理接口不存在');
}

/* -------------------------------- 工具 -------------------------------- */

const BAD_WORDS = [
  '傻逼', '沙比', '煞笔', '傻b', 'sb东西', '脑残', '智障', '弱智',
  '贱人', '婊子', '操你', '草泥马', '尼玛的', '死全家', '去死吧',
  '垃圾老师', '狗东西', '畜生', '杂种',
];

function hasBadWord(s) {
  const t = String(s || '').toLowerCase().replace(/\s+/g, '');
  return BAD_WORDS.some((w) => t.includes(w));
}

class HttpError extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

/* ---------- 雨课堂图片代理：CDN 只校验 Referer/UA，无需会话 Cookie ---------- */

const IMG_UA = 'Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36 '
  + '(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36';

async function imgProxy(url) {
  const raw = url.searchParams.get('u') || '';
  let target;
  try {
    target = new URL(raw);
  } catch (e) {
    return json({ error: 'bad_url' }, 400);
  }
  if (target.protocol !== 'https:' && target.protocol !== 'http:') {
    return json({ error: 'bad_protocol' }, 400);
  }
  // 只代理雨课堂/学堂在线系域名，防止被当开放代理用
  const host = target.hostname;
  if (!/(^|\.)yuketang\.cn$/i.test(host) && !/(^|\.)xuetangx\.com$/i.test(host)) {
    return json({ error: 'host_not_allowed' }, 400);
  }

  const cache = caches.default;
  const ckey = new Request('https://imgproxy.edge/' + target.toString());
  const hit = await cache.match(ckey);
  if (hit) return hit;

  let up;
  try {
    up = await fetch(target.toString(), {
      headers: {
        'user-agent': IMG_UA,
        accept: 'image/avif,image/webp,image/*,*/*;q=0.8',
        'accept-language': 'zh-CN,zh;q=0.9',
        referer: 'https://changjiang.yuketang.cn/',
      },
      redirect: 'manual',
    });
  } catch (e) {
    return json({ error: 'upstream_fail' }, 502);
  }
  // 不跟 3xx：跟随跳转会把白名单校验绕过去，变成任人使用的代理
  if (up.status >= 300 && up.status < 400) {
    return json({ error: 'upstream_redirect' }, 502);
  }
  if (!up.ok) {
    return json({ error: 'upstream_' + up.status }, 502);
  }
  const tooBig = 8 * 1024 * 1024;
  const declared = Number(up.headers.get('content-length') || 0);
  if (declared > tooBig) return json({ error: 'too_large' }, 502);
  const buf = await up.arrayBuffer();
  if (buf.byteLength > tooBig) return json({ error: 'too_large' }, 502);
  const res = new Response(buf, {
    headers: {
      'content-type': up.headers.get('content-type') || 'image/jpeg',
      'cache-control': 'public, max-age=86400',
    },
  });
  // 边缘缓存（题图不变，缓存一天）；put 失败不影响返回
  try { await cache.put(ckey, res.clone()); } catch (e) { /* ignore */ }
  return res;
}

function json(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' },
  });
}

function withCors(req, env, res) {
  const origin = req.headers.get('origin') || '';
  const allow = String(env.ALLOW_ORIGIN || '*').split(',').map((s) => s.trim()).filter(Boolean);
  const ok = allow.includes('*') || allow.includes(origin);
  const h = new Headers(res.headers);
  if (ok) h.set('access-control-allow-origin', allow.includes('*') ? '*' : origin);
  h.set('vary', 'Origin');
  h.set('access-control-allow-methods', 'GET,POST,PUT,PATCH,DELETE,OPTIONS');
  h.set('access-control-allow-headers', 'content-type,authorization,x-admin-token');
  h.set('access-control-max-age', '86400');
  return new Response(res.body, { status: res.status, headers: h });
}

/* ------------------------------ 想法投票（2.8.13） ----------------------------- */

// 管理员从 App 发的公告：单行表，enabled=0 表示管理员已关闭；没有行时由网站静态文件兜底。
let announcementReady = false;
async function ensureAnnouncementTable(env) {
  if (announcementReady) return;
  await env.DB.prepare(
    `CREATE TABLE IF NOT EXISTS site_announcement (
       id INTEGER PRIMARY KEY CHECK (id = 1),
       announce_id TEXT NOT NULL DEFAULT '',
       enabled INTEGER NOT NULL DEFAULT 0,
       title TEXT NOT NULL DEFAULT '',
       body TEXT NOT NULL DEFAULT '',
       updated_at INTEGER NOT NULL,
       updated_by INTEGER
     )`
  ).run();
  announcementReady = true;
}

async function publicAnnouncement(env) {
  await ensureAnnouncementTable(env);
  const row = await env.DB.prepare(
    'SELECT announce_id, enabled, title, body, updated_at FROM site_announcement WHERE id=1'
  ).first();
  if (!row) return json({ ok: true, managed: false });
  return json({
    ok: true,
    managed: true,
    enabled: !!row.enabled,
    id: row.announce_id || '',
    title: row.title || '',
    body: row.body || '',
    updated_at: row.updated_at || 0,
  });
}

async function saveAnnouncement(req, env) {
  const u = await requireActive(req, env);
  if (!u || !u.is_admin) throw new HttpError(403, 'forbidden', '只有管理员能发公告');
  await ensureAnnouncementTable(env);
  const b = await body(req);
  const action = String((b && b.action) || 'send');
  const now = Date.now();
  if (action === 'disable') {
    const cur = await env.DB.prepare(
      'SELECT announce_id FROM site_announcement WHERE id=1'
    ).first();
    if (cur) {
      await env.DB.prepare(
        'UPDATE site_announcement SET enabled=0, updated_at=?, updated_by=? WHERE id=1'
      ).bind(now, u.id).run();
    } else {
      await env.DB.prepare(
        'INSERT INTO site_announcement (id, announce_id, enabled, title, body, updated_at, updated_by) ' +
        "VALUES (1,'',0,'','',?,?)"
      ).bind(now, u.id).run();
    }
    await auditStaff(env, req, u, 'disable_announcement', 'site_announcement', '1', '关闭公告', {
      after: { enabled: false },
    });
    return json({ ok: true, managed: true, enabled: false });
  }
  if (action !== 'send') throw new HttpError(400, 'bad_action', '公告操作不对');
  const title = String((b && b.title) || '').trim();
  const text = String((b && b.body) || '').trim();
  if (title.length < 2 || title.length > 80) {
    throw new HttpError(400, 'bad_title', '公告标题写 2–80 个字');
  }
  if (text.length < 1 || text.length > 3000) {
    throw new HttpError(400, 'bad_body', '公告正文写 1–3000 个字');
  }
  await limit(env, 'announcement:' + u.id, 20, 3600);
  const announceId = 'app-' + now + '-' + toHex(crypto.getRandomValues(new Uint8Array(4)));
  await env.DB.prepare(
    'INSERT INTO site_announcement (id, announce_id, enabled, title, body, updated_at, updated_by) ' +
    'VALUES (1,?,1,?,?,?,?) ' +
    'ON CONFLICT(id) DO UPDATE SET announce_id=excluded.announce_id, enabled=1, title=excluded.title, ' +
    'body=excluded.body, updated_at=excluded.updated_at, updated_by=excluded.updated_by'
  ).bind(announceId, title, text, now, u.id).run();
  await auditStaff(env, req, u, 'send_announcement', 'site_announcement', '1', title, {
    after: { id: announceId, enabled: true, title, body: text },
  });
  return json({
    ok: true, managed: true, enabled: true, id: announceId,
    title, body: text, updated_at: now,
  });
}

// 两张表懒建：和 avatars 一样，第一次用到自己长出来，线上不用手进 D1 控制台。
// 一人一票由 (idea_id, user_id) 主键保证；改票不做，投出去就是最终票。
let ideaReady = false;
async function ensureIdeaTables(env) {
  if (ideaReady) return;
  await env.DB.prepare(
    `CREATE TABLE IF NOT EXISTS ideas (
       id INTEGER PRIMARY KEY AUTOINCREMENT,
       title TEXT NOT NULL,
       opt_a TEXT NOT NULL,
       opt_b TEXT NOT NULL,
       status TEXT NOT NULL DEFAULT 'open',
       created_at INTEGER NOT NULL,
       created_by INTEGER NOT NULL,
       created_by_name TEXT,
       closed_at INTEGER
     )`
  ).run();
  await env.DB.prepare(
    `CREATE TABLE IF NOT EXISTS idea_votes (
       idea_id INTEGER NOT NULL,
       user_id INTEGER NOT NULL,
       choice TEXT NOT NULL,
       created_at INTEGER NOT NULL,
       PRIMARY KEY (idea_id, user_id)
     )`
  ).run();
  // 2.8.14：选项从固定 A/B 改成独立表，数量不再卡 10 个（防刷上限 100）。
  await env.DB.prepare(
    `CREATE TABLE IF NOT EXISTS idea_options (
       id INTEGER PRIMARY KEY AUTOINCREMENT,
       idea_id INTEGER NOT NULL,
       label TEXT NOT NULL,
       sort INTEGER NOT NULL DEFAULT 0,
       created_at INTEGER NOT NULL
     )`
  ).run();
  await env.DB.prepare(
    'CREATE UNIQUE INDEX IF NOT EXISTS idx_idea_options_sort ON idea_options(idea_id, sort)'
  ).run();
  // 投票配图：最多 3 张，图片字节单独存，列表只回随机 key。
  await env.DB.prepare(
    `CREATE TABLE IF NOT EXISTS idea_images (
       id INTEGER PRIMARY KEY AUTOINCREMENT,
       idea_id INTEGER NOT NULL,
       img_key TEXT NOT NULL UNIQUE,
       mime TEXT NOT NULL,
       bytes BLOB NOT NULL,
       created_at INTEGER NOT NULL
     )`
  ).run();
  await env.DB.prepare(
    'CREATE INDEX IF NOT EXISTS idx_idea_images_idea ON idea_images(idea_id)'
  ).run();
  // 老想法只有 opt_a / opt_b 两列，第一次升级时补进选项表；OR IGNORE 抗并发。
  const now = Date.now();
  await env.DB.prepare(
    'INSERT OR IGNORE INTO idea_options (idea_id,label,sort,created_at) ' +
    "SELECT id,opt_a,0,? FROM ideas WHERE opt_a IS NOT NULL AND opt_a<>''"
  ).bind(now).run();
  await env.DB.prepare(
    'INSERT OR IGNORE INTO idea_options (idea_id,label,sort,created_at) ' +
    "SELECT id,opt_b,1,? FROM ideas WHERE opt_b IS NOT NULL AND opt_b<>''"
  ).bind(now).run();
  ideaReady = true;
}

const IDEA_TITLE_MAX = 60;
const IDEA_OPT_MAX = 30;
const IDEA_OPTIONS_MAX = 100;

// 票数只给「投过的人 / 管理员 / 已截止」看：没投之前先看到结果会带偏投票。
async function listIdeas(req, env) {
  await ensureIdeaTables(env);
  const u = await requireActive(req, env);
  const staff = isStaffUser(u);
  const list = await env.DB.prepare(
    `SELECT id, title, opt_a, opt_b, status, created_at, closed_at FROM ideas
     ORDER BY (status='closed') ASC, created_at DESC LIMIT 100`
  ).all();
  const os = await env.DB.prepare(
    'SELECT id, idea_id, label, sort FROM idea_options ORDER BY idea_id, sort, id'
  ).all();
  const cs = await env.DB.prepare(
    'SELECT idea_id, choice, COUNT(*) AS n FROM idea_votes GROUP BY idea_id, choice'
  ).all();
  const mine = await env.DB.prepare(
    'SELECT idea_id, choice FROM idea_votes WHERE user_id=?'
  ).bind(u.id).all();
  const ids = (list.results || []).map((r) => r.id);
  let imageRows = [];
  if (ids.length) {
    const ir = await env.DB.prepare(
      'SELECT idea_id, img_key, mime FROM idea_images WHERE idea_id IN (' +
        ids.map(() => '?').join(',') + ') ORDER BY id ASC'
    ).bind(...ids).all();
    imageRows = ir.results || [];
  }

  const omap = {};
  for (const o of (os.results || [])) {
    if (!omap[o.idea_id]) omap[o.idea_id] = [];
    omap[o.idea_id].push({ id: o.id, label: o.label });
  }
  const cmap = {};
  for (const r of (cs.results || [])) cmap[r.idea_id + ':' + r.choice] = r.n;
  const vmap = {};
  for (const r of (mine.results || [])) vmap[r.idea_id] = r.choice;
  const imap = {};
  for (const r of imageRows) {
    (imap[r.idea_id] = imap[r.idea_id] || []).push({ key: r.img_key, mime: r.mime });
  }

  const ideas = (list.results || []).map((r) => {
    const opts = omap[r.id] || [];
    const counts = opts.map((o, idx) => {
      let n = cmap[r.id + ':' + o.id] || 0;
      // 兼容 2.8.13：老票存的是 a / b，分别归到前两个选项
      if (idx === 0) n += cmap[r.id + ':a'] || 0;
      if (idx === 1) n += cmap[r.id + ':b'] || 0;
      return n;
    });
    const total = counts.reduce((x, y) => x + y, 0);
    const rawVote = vmap[r.id] || null;
    let voted = null;
    let votedOption = null;
    if (rawVote === 'a') {
      voted = 'a';
      votedOption = opts[0] ? opts[0].id : null;
    } else if (rawVote === 'b') {
      voted = 'b';
      votedOption = opts[1] ? opts[1].id : null;
    } else if (rawVote) {
      const n = Number(rawVote);
      if (Number.isFinite(n) && opts.some((o) => o.id === n)) {
        votedOption = n;
        const idx = opts.findIndex((o) => o.id === n);
        // 1 / 2 对应老客户端的 A / B；第三个起给个非空标记，老客户端不会再放投票按钮
        voted = idx === 0 ? 'a' : (idx === 1 ? 'b' : 'v');
      } else {
        voted = 'v';
      }
    }
    const show = staff || r.status === 'closed' || !!rawVote;
    return {
      id: r.id, title: r.title, a: r.opt_a, b: r.opt_b, status: r.status,
      created_at: r.created_at, closed_at: r.closed_at || null,
      voted, voted_option: votedOption, visible: show,
      options: opts.map((o, idx) => ({
        id: o.id, label: o.label, count: show ? counts[idx] : null
      })),
      a_count: show ? (counts[0] || 0) : null,
      b_count: show ? (counts[1] || 0) : null,
      total: show ? total : null,
      images: (imap[r.id] || []).slice(0, 3)
    };
  });
  return json({
    ok: true,
    is_admin: !!u.is_admin,
    is_ops: !!u.is_ops,
    can_manage: staff,
    ideas,
  });
}

async function voteIdea(req, env, id) {
  await ensureIdeaTables(env);
  const u = await requireActive(req, env);
  const b = await body(req);
  const idea = await env.DB.prepare('SELECT id, status FROM ideas WHERE id=?').bind(id).first();
  if (!idea) throw new HttpError(404, 'not_found', '这个想法已经不在了');
  if (idea.status !== 'open') throw new HttpError(409, 'closed', '这个想法已经截止了，不能再投');
  const os = await env.DB.prepare(
    'SELECT id FROM idea_options WHERE idea_id=? ORDER BY sort, id'
  ).bind(id).all();
  const opts = os.results || [];
  if (opts.length < 2) throw new HttpError(500, 'no_options', '这个想法没有选项，暂时不能投');

  let optionId = 0;
  if (b && b.option_id != null) {
    optionId = Number(b.option_id);
  } else if (b && b.choice === 'a') {
    optionId = opts[0].id;
  } else if (b && b.choice === 'b') {
    optionId = opts[1].id;
  } else if (b && b.choice != null && /^\d+$/.test(String(b.choice))) {
    optionId = Number(b.choice);
  }
  if (!optionId || !opts.some((o) => o.id === optionId)) {
    throw new HttpError(400, 'bad_choice', '选项不对');
  }

  await limit(env, 'idea_vote:' + u.id, 60, 3600);
  const r = await env.DB.prepare(
    'INSERT INTO idea_votes (idea_id, user_id, choice, created_at) VALUES (?,?,?,?) ' +
    'ON CONFLICT(idea_id, user_id) DO NOTHING'
  ).bind(id, u.id, String(optionId), Date.now()).run();
  if (!r || !r.meta || r.meta.changes !== 1) {
    throw new HttpError(409, 'already_voted', '这个想法你已经投过了');
  }
  const cs = await env.DB.prepare(
    'SELECT choice, COUNT(*) AS n FROM idea_votes WHERE idea_id=? GROUP BY choice'
  ).bind(id).all();
  let first = 0, second = 0, all = 0;
  for (const x of (cs.results || [])) {
    all += x.n;
    if (x.choice === String(opts[0].id) || x.choice === 'a') first += x.n;
    else if (x.choice === String(opts[1].id) || x.choice === 'b') second += x.n;
  }
  const idx = opts.findIndex((o) => o.id === optionId);
  const voted = idx === 0 ? 'a' : (idx === 1 ? 'b' : 'v');
  return json({
    ok: true, voted, voted_option: optionId,
    a_count: first, b_count: second, total: all, contribution_point: 1
  });
}

async function createIdea(req, env) {
  const u = await requireActive(req, env);
  if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能加想法');
  await ensureIdeaTables(env);
  const b = await body(req);
  const title = String((b && b.title) || '').trim();
  let labels = [];
  if (b && Array.isArray(b.options)) {
    for (const v of b.options) {
      const s = String(v == null ? '' : v).trim();
      if (s.length > 0) labels.push(s);
    }
  } else {
    // 兼容旧客户端只传 a / b 两个字段
    for (const v of [b && b.a, b && b.b]) {
      const s = String(v == null ? '' : v).trim();
      if (s.length > 0) labels.push(s);
    }
  }
  if (title.length < 2 || title.length > IDEA_TITLE_MAX) {
    throw new HttpError(400, 'bad_title', '标题写 2–' + IDEA_TITLE_MAX + ' 个字');
  }
  if (labels.length < 2 || labels.length > IDEA_OPTIONS_MAX) {
    throw new HttpError(400, 'bad_option', '选项至少 2 个，最多 ' + IDEA_OPTIONS_MAX + ' 个');
  }
  if (labels.some((s) => s.length > IDEA_OPT_MAX)) {
    throw new HttpError(400, 'bad_option', '每个选项最多 ' + IDEA_OPT_MAX + ' 个字');
  }
  if (new Set(labels).size !== labels.length) {
    throw new HttpError(400, 'dup_option', '选项不能重复');
  }
  const imgs = feedbackImages(b && b.images);
  await limit(env, 'idea_new:' + u.id, 20, 3600);
  const now = Date.now();
  const r = await env.DB.prepare(
    'INSERT INTO ideas (title, opt_a, opt_b, status, created_at, created_by, created_by_name) ' +
    "VALUES (?,?,?,'open',?,?,?)"
  ).bind(title, labels[0], labels[1], now, u.id, u.nickname || '').run();
  const ideaId = (r && r.meta && r.meta.last_row_id) || null;
  if (!ideaId) throw new HttpError(500, 'insert_failed', '想法没存进去，请重试');
  const placeholders = labels.map(() => '(?,?,?,?)').join(',');
  const binds = [];
  labels.forEach((label, i) => {
    binds.push(ideaId, label, i, now);
  });
  try {
    await env.DB.prepare(
      'INSERT INTO idea_options (idea_id,label,sort,created_at) VALUES ' + placeholders
    ).bind(...binds).run();
  } catch (e) {
    await env.DB.prepare('DELETE FROM ideas WHERE id=?').bind(ideaId).run().catch(() => {});
    throw e;
  }
  if (imgs.length) {
    try {
      for (const im of imgs) {
        const key = toHex(crypto.getRandomValues(new Uint8Array(16)));
        await env.DB.prepare(
          'INSERT INTO idea_images (idea_id, img_key, mime, bytes, created_at) VALUES (?,?,?,?,?)'
        ).bind(ideaId, key, im.mime, im.bytes, now).run();
      }
    } catch (e) {
      await env.DB.prepare('DELETE FROM idea_images WHERE idea_id=?').bind(ideaId).run().catch(() => {});
      await env.DB.prepare('DELETE FROM idea_options WHERE idea_id=?').bind(ideaId).run().catch(() => {});
      await env.DB.prepare('DELETE FROM ideas WHERE id=?').bind(ideaId).run().catch(() => {});
      throw e;
    }
  }
  await auditStaff(env, req, u, 'create_idea', 'ideas', ideaId, title, {
    after: { title, options: labels, status: 'open', images: imgs.length },
  });
  return json({ ok: true, id: ideaId });
}

async function ideaImage(env, key) {
  await ensureIdeaTables(env);
  const row = await env.DB.prepare(
    'SELECT mime, bytes FROM idea_images WHERE img_key=?'
  ).bind(key).first();
  if (!row) throw new HttpError(404, 'not_found', '图片不存在');
  let bytes = row.bytes;
  if (bytes instanceof ArrayBuffer) bytes = new Uint8Array(bytes);
  else if (Array.isArray(bytes)) bytes = new Uint8Array(bytes);
  else if (typeof bytes === 'string') bytes = b64dec(bytes);
  return new Response(bytes, {
    headers: {
      'Content-Type': row.mime || 'image/jpeg',
      'Cache-Control': 'public, max-age=31536000, immutable',
    },
  });
}

// 管理员看每个选项的投票人；只返回昵称 / 编号 / 头像版本，不返回登录信息。
async function ideaVoters(req, env, id) {
  const u = await requireActive(req, env);
  if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能看投票人');
  await ensureIdeaTables(env);
  await ensureAvatarTable(env);
  const idea = await env.DB.prepare(
    'SELECT id, title, status FROM ideas WHERE id=?'
  ).bind(id).first();
  if (!idea) throw new HttpError(404, 'not_found', '这个想法已经不在了');
  const os = await env.DB.prepare(
    'SELECT id, label FROM idea_options WHERE idea_id=? ORDER BY sort, id'
  ).bind(id).all();
  const opts = os.results || [];
  const rs = await env.DB.prepare(
    'SELECT v.user_id, v.choice, v.created_at, u.nickname, u.seq, av.ver AS avatar_ver ' +
    'FROM idea_votes v LEFT JOIN users u ON u.id=v.user_id ' +
    'LEFT JOIN avatars av ON av.user_id=v.user_id ' +
    'WHERE v.idea_id=? ORDER BY v.created_at ASC, v.user_id ASC'
  ).bind(id).all();
  const by = {};
  for (const r of (rs.results || [])) {
    const raw = String(r.choice == null ? '' : r.choice);
    let target = null;
    if (raw === 'a') target = opts[0] || null;
    else if (raw === 'b') target = opts[1] || opts[0] || null;
    else target = opts.find((o) => String(o.id) === raw) || null;
    if (!target) continue;
    (by[target.id] = by[target.id] || []).push({
      id: r.user_id,
      nickname: r.nickname || '已注销用户',
      seq: r.seq || 0,
      avatar_ver: r.avatar_ver || 0,
      created_at: r.created_at,
    });
  }
  return json({
    ok: true,
    idea: { id: idea.id, title: idea.title, status: idea.status },
    options: opts.map((o) => ({
      id: o.id,
      label: o.label,
      count: (by[o.id] || []).length,
      voters: by[o.id] || [],
    })),
  });
}

async function closeIdea(req, env, id) {
  const u = await requireActive(req, env);
  if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能截止想法');
  await ensureIdeaTables(env);
  const idea = await env.DB.prepare('SELECT id, title, status, created_at FROM ideas WHERE id=?').bind(id).first();
  if (!idea) throw new HttpError(404, 'not_found', '这个想法已经不在了');
  if (idea.status !== 'open') return json({ ok: true, already: true });
  await env.DB.prepare("UPDATE ideas SET status='closed', closed_at=? WHERE id=?")
    .bind(Date.now(), id).run();
  await auditStaff(env, req, u, 'close_idea', 'ideas', id, idea.title || '截止投票', {
    before: { title: idea.title, status: idea.status },
    after: { title: idea.title, status: 'closed' },
  });
  return json({ ok: true });
}

async function deleteIdea(req, env, id) {
  const u = await requireActive(req, env);
  if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能删想法');
  await ensureIdeaTables(env);
  const idea = await env.DB.prepare(
    'SELECT id, title, opt_a, opt_b, status, created_by, created_at FROM ideas WHERE id=?'
  ).bind(id).first();
  if (!idea) throw new HttpError(404, 'not_found', '这个想法已经不在了');
  await env.DB.prepare('DELETE FROM idea_votes WHERE idea_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM idea_options WHERE idea_id=?').bind(id).run();
  await env.DB.prepare('DELETE FROM idea_images WHERE idea_id=?').bind(id).run();
  const r = await env.DB.prepare('DELETE FROM ideas WHERE id=?').bind(id).run();
  if (!r || !r.meta || r.meta.changes !== 1) {
    throw new HttpError(404, 'not_found', '这个想法已经不在了');
  }
  await auditStaff(env, req, u, 'delete_idea', 'ideas', id, idea.title || '', { before: idea });
  return json({ ok: true });
}

/* ------------------------------ 使用统计 ----------------------------- */

// 「哪一天」按中国时区算（用户都在国内），不然 UTC 的日期到早上 8 点才换天，
// 今天活跃的人会被记到昨天。
function localDay(ts) {
  return new Date(ts + 8 * 3600 * 1000).toISOString().slice(0, 10);
}

// 每用户每天每平台一行，重复 ping 只加次数。表要手动在 D1 控制台建（见 README）。
async function statsPing(req, env) {
  const u = await requireActive(req, env);
  // 2.5.0：每人每小时 30 次。网页端每个会话只在打开页面时报一次，正常用户远远用不到；
  // 但脚本刷这个接口会白白吃掉 D1 的每日写入额度，限一下成本很低。
  await limit(env, 'ping:' + u.id, 30, 3600);
  await ensureUsageTable(env);
  const b = await body(req).catch(() => ({}));
  const platform = b && b.platform === 'web' ? 'web' : 'app';
  const now = Date.now();
  await env.DB.prepare(
    'INSERT INTO usage_days (user_id, day, platform, first_at, last_at, hits) VALUES (?,?,?,?,?,1) ' +
    'ON CONFLICT(user_id, day, platform) DO UPDATE SET last_at=?, hits=hits+1'
  ).bind(u.id, localDay(now), platform, now, now, now).run();
  return json({ ok: true });
}

// 活跃表懒建：历史原因这张表只在线上的库里手工建过（schema.sql 2.5.0 前没有它），
// 新环境一部署，打卡和看板就全 500。这里兜底一次，漏建也能自己长出来。
// 按 isolate 记一次（和 ensureLikeTables 的 likesReady 一个套路）：一个部署只有一个 DB，
// 首次请求建表，后面直接跳过。
let usageReady = false;
async function ensureUsageTable(env) {
  if (usageReady) return;
  // 两条分开跑：索引语句依赖表已存在，别塞进同一个 batch 里赌执行顺序
  await env.DB.prepare(
    'CREATE TABLE IF NOT EXISTS usage_days (' +
      'user_id INTEGER NOT NULL, day TEXT NOT NULL, platform TEXT NOT NULL, ' +
      'first_at INTEGER NOT NULL, last_at INTEGER NOT NULL, hits INTEGER NOT NULL DEFAULT 1, ' +
      'PRIMARY KEY (user_id, day, platform))'
  ).run();
  await env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_usage_days_day ON usage_days(day)').run();
  usageReady = true;
}

// ---- 读放大补丁（2.6.7，2026-12-07）----
// D1 免费额度按「扫描的行数」计费，不是按返回行数。reviews / course_reviews 原来
// 只有 (teacher_id, status) 索引，于是所有 WHERE user_id=? 的查询都是全表扫描：
//   /api/me          → SCAN reviews + SCAN course_reviews，一次约 600 行
//   我的贡献          → SCAN reviews / course_reviews / teachers / courses / bonus_log
//   排行榜            → 265 位用户 × 每次两个全表扫描，一次约 15 万行
//   老师列表的科目栏   → SCAN teacher_subjects（整表）
// 表只有几百行时没人觉得慢，但按行计费就是「返回 2 条、收 400 行的钱」。
// 414 条评价的库，一次页面浏览约 2000-2500 行，5,000,000 行/天的免费额度
// 约等于每天 2000 次浏览——2026-12-07 23:17 收到 78% 告警，凌晨 3:30 就会触顶。
//
// 懒建表要先于索引：表不存在时 CREATE INDEX 直接抛「no such table」，而
// D1 的 batch 是一个事务，一句失败会整批回滚。所以先 ensure 五张懒建表，再批量建索引。
// 整个过程吞异常——索引只影响快慢，缺失不该让请求 500。
let idxReady = false;
async function ensureIndexes(env) {
  if (idxReady) return;
  idxReady = true;  // 先置位：失败也只在本次 isolate 里试一次，避免每请求重试烧额度
  try {
    await ensureAvatarTable(env);
    await ensureSubjectTable(env);
    await ensureLikeTables(env);
    await ensureContributionTables(env);
    await ensureFeedbackReplyTable(env);
    await ensureReportReplyTable(env);
    await env.DB.batch([
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_reviews_user ON reviews(user_id, status, updated_at)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_cr_user ON course_reviews(user_id, status, updated_at)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_teachers_creator ON teachers(created_by, status)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_courses_creator ON courses(created_by, status)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_replies_user ON replies(user_id)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_bonus_user ON bonus_log(user_id)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_ts_teacher ON teacher_subjects(teacher_id)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_rl_review ON review_likes(review_id)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_crl_review ON course_review_likes(review_id)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_fbrep_feedback ON feedback_replies(feedback_id)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_rprep_report ON report_replies(report_id)'),
    ]);
  } catch (e) {
    console.error('ensureIndexes skipped:', e && e.message);
  }
}

// 2.9.4 运营管理员相关字段：老库第一次请求时补列，尽量不要求先手工迁移。
// 这里只做加法，不改/删旧列；失败只记日志，不阻塞普通接口。
let opsSchemaReady = false;
async function ensureOpsSchema(env) {
  if (opsSchemaReady) return;
  try {
    // 如果旧库连 audit_log 都没有，先按老结构建出来，再统一补后面的新列
    await env.DB.prepare(
      'CREATE TABLE IF NOT EXISTS audit_log (' +
        'id INTEGER PRIMARY KEY AUTOINCREMENT, actor TEXT, action TEXT, target TEXT, ' +
        'detail TEXT, created_at INTEGER NOT NULL)'
    ).run();
    const cols = async (table) =>
      ((await env.DB.prepare('PRAGMA table_info(' + table + ')').all()).results || []).map((x) => x.name);
    const addColumn = async (table, name, ddl) => {
      const have = await cols(table);
      if (!have.includes(name)) {
        await env.DB.prepare('ALTER TABLE ' + table + ' ADD COLUMN ' + name + ' ' + ddl).run();
      }
    };
    await addColumn('users', 'is_ops', 'INTEGER NOT NULL DEFAULT 0');
    await addColumn('feedback', 'source', "TEXT NOT NULL DEFAULT 'unknown'");
    await addColumn('audit_log', 'actor_id', 'INTEGER');
    await addColumn('audit_log', 'actor_role', 'TEXT');
    await addColumn('audit_log', 'target_type', 'TEXT');
    await addColumn('audit_log', 'target_id', 'TEXT');
    await addColumn('audit_log', 'before_json', 'TEXT');
    await addColumn('audit_log', 'after_json', 'TEXT');
    await addColumn('audit_log', 'source', 'TEXT');
    await addColumn('audit_log', 'ip', 'TEXT');
    await env.DB.batch([
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_audit_created ON audit_log(created_at)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_audit_actor ON audit_log(actor_id)'),
      env.DB.prepare('CREATE INDEX IF NOT EXISTS idx_audit_action ON audit_log(action)'),
    ]);
    opsSchemaReady = true;
  } catch (e) {
    console.error('ensureOpsSchema failed:', e && e.message);
  }
}

// 管理员看板：今日活跃、总用户、近 30 天每日活跃。
async function statsOverview(req, env) {
  const u = await requireActive(req, env);
  if (!isStaffUser(u)) throw new HttpError(403, 'forbidden', '只有管理员能看数据');
  await ensureUsageTable(env);
  const now = Date.now();
  const today = localDay(now);
  const d30 = localDay(now - 30 * 86400000);
  const [platRows, usersRow, active30, days, todayAll] = await Promise.all([
    env.DB.prepare('SELECT platform, COUNT(*) n FROM usage_days WHERE day=? GROUP BY platform')
      .bind(today).all(),
    env.DB.prepare('SELECT COUNT(*) total, SUM(CASE WHEN status=\'active\' THEN 1 ELSE 0 END) active FROM users')
      .first(),
    env.DB.prepare('SELECT COUNT(DISTINCT user_id) n FROM usage_days WHERE day>=?').bind(d30).first(),
    env.DB.prepare('SELECT day, COUNT(DISTINCT user_id) n FROM usage_days WHERE day>=? GROUP BY day ORDER BY day ASC')
      .bind(d30).all(),
    // 同一个人可能 App 和网页都开过，今日活跃要按人去重
    env.DB.prepare('SELECT COUNT(DISTINCT user_id) n FROM usage_days WHERE day=?').bind(today).first(),
  ]);
  const plat = {};
  for (const r of platRows.results || []) plat[r.platform] = r.n;
  await auditStaff(env, req, u, 'view_dashboard', 'stats', 'overview', '查看数据面板');
  return json({
    ok: true,
    today: {
      app: plat.app || 0,
      web: plat.web || 0,
      all: todayAll ? todayAll.n || 0 : 0,
    },
    users: {
      total: usersRow ? usersRow.total || 0 : 0,
      active: usersRow ? usersRow.active || 0 : 0,
    },
    active30: active30 ? active30.n || 0 : 0,
    days: (days.results || []).map((r) => ({ day: r.day, dau: r.n })),
  });
}

async function body(req) {
  try {
    return await req.json();
  } catch {
    throw new HttpError(400, 'bad_json', '请求格式不对');
  }
}

function clientIp(req) {
  return req.headers.get('cf-connecting-ip') || req.headers.get('x-forwarded-for') || 'unknown';
}

function bearer(req) {
  const h = req.headers.get('authorization') || '';
  return h.startsWith('Bearer ') ? h.slice(7).trim() : '';
}

function statusOf(u) {
  if (u.status === 'banned' && u.ban_until && u.ban_until <= Date.now()) return 'active';
  return u.status;
}

function isAdminUser(u) { return !!(u && Number(u.is_admin)); }
function isOpsUser(u) { return !!(u && Number(u.is_ops)); }
function isStaffUser(u) { return isAdminUser(u) || isOpsUser(u); }

function normalizeClientSource(v) {
  const s = String(v || '').trim().toLowerCase();
  if (s === 'ios' || s === 'iphone' || s === 'ipad' || s === 'ipod') return 'ios';
  if (s === 'android') return 'android';
  if (s === 'web' || s === 'h5' || s === 'browser') return 'web';
  if (s === 'unknown') return 'unknown';
  return '';
}

// 请求来源：优先显式 client/platform/source（iOS 端请带 client=ios），再退到 User-Agent。
function requestSource(req, b) {
  let s = '';
  if (b && typeof b === 'object') s = normalizeClientSource(b.client || b.platform || b.source);
  if (!s) {
    s = normalizeClientSource(
      req.headers.get('x-client') ||
        req.headers.get('x-client-platform') ||
        req.headers.get('x-platform')
    );
  }
  if (s) return s;
  const ua = String(req.headers.get('user-agent') || '');
  if (/iPhone|iPad|iPod/i.test(ua)) return 'ios';
  if (/Android/i.test(ua)) return 'android';
  if (/CFNetwork|Darwin/i.test(ua)) return 'ios';
  if (/Mozilla|Chrome|Safari|Firefox|Edg\//i.test(ua)) return 'web';
  return 'unknown';
}

async function currentUser(req, env) {
  const token = bearer(req);
  if (!token) return null;
  const row = await env.DB.prepare(
    'SELECT u.* FROM sessions s JOIN users u ON u.id=s.user_id WHERE s.token_hash=? AND s.expires_at>?'
  ).bind(await sha256hex(token), Date.now()).first();
  return row || null;
}

async function requireActive(req, env) {
  const u = await currentUser(req, env);
  if (!u) throw new HttpError(401, 'unauthorized', '请先登录');
  const st = statusOf(u);
  if (st === 'banned') throw new HttpError(403, 'banned', '你的账号已被限制');
  if (st !== 'active') throw new HttpError(403, 'pending', '账号还在等待管理员审核，通过后就能评价了');
  return u;
}

async function newSession(env, userId) {
  const token = randomB64(32);
  const now = Date.now();
  await env.DB.prepare('INSERT INTO sessions (token_hash, user_id, expires_at, created_at) VALUES (?,?,?,?)')
    .bind(await sha256hex(token), userId, now + SESSION_TTL_MS, now).run();
  await env.DB.prepare('DELETE FROM sessions WHERE expires_at < ?').bind(now).run();
  return token;
}

async function limit(env, key, max, windowSec) {
  const now = Date.now();
  const w = Math.floor(now / (windowSec * 1000)) * windowSec;
  await env.DB.prepare(
    'INSERT INTO rate_limits (k, window_start, cnt) VALUES (?,?,1) ON CONFLICT(k,window_start) DO UPDATE SET cnt=cnt+1'
  ).bind(key, w).run();
  const row = await env.DB.prepare('SELECT cnt FROM rate_limits WHERE k=? AND window_start=?').bind(key, w).first();
  if (row && row.cnt > max) throw new HttpError(429, 'rate_limited', '操作太频繁，歇一会儿再试');
}

// 严格冷却：记录上一次成功提交的时间，距上次不足 seconds 秒就直接拒绝。
// 用 window_start=-1 作为专用行，避免和上面按时间片计数的 limit 混在一起。
async function cooldown(env, key, seconds) {
  const now = Date.now();
  const r = await env.DB.prepare(
    'INSERT INTO rate_limits (k, window_start, cnt) VALUES (?, -1, ?) ' +
    'ON CONFLICT(k, window_start) DO UPDATE SET cnt=excluded.cnt WHERE rate_limits.cnt <= ?'
  ).bind(key, now, now - seconds * 1000).run();
  if (!r || !r.meta || r.meta.changes !== 1) {
    throw new HttpError(429, 'rate_limited', '操作太频繁，' + seconds + ' 秒后再试');
  }
}

async function audit(env, actor, action, target, detail, extra) {
  try {
    await ensureOpsSchema(env);
    const x = extra || {};
    const m = /^(user|admin|ops):(\d+)$/.exec(String(actor || ''));
    let actorId = x.actorId;
    let actorRole = x.actorRole;
    if (actorId == null && m) {
      actorId = Number(m[2]);
      if (!actorRole) actorRole = m[1] === 'admin' ? 'admin' : m[1] === 'ops' ? 'ops' : 'user';
    }
    if (!actorRole && actor === 'admin') actorRole = 'admin-token';
    await env.DB.prepare(
      'INSERT INTO audit_log (actor, action, target, detail, created_at, actor_id, actor_role, ' +
        'target_type, target_id, before_json, after_json, source, ip) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)'
    )
      .bind(
        actor,
        action,
        target,
        detail,
        Date.now(),
        actorId == null ? null : actorId,
        actorRole || null,
        x.targetType || null,
        x.targetId == null ? null : String(x.targetId),
        x.before == null ? null : JSON.stringify(x.before),
        x.after == null ? null : JSON.stringify(x.after),
        x.source || null,
        x.ip || null
      )
      .run();
  } catch (e) {
    console.error('audit failed', e);
  }
}

// 管理/运营操作的统一入口：记录操作人、目标、前后快照和来源。
async function auditStaff(env, req, u, action, targetType, targetId, detail, extra) {
  const x = extra || {};
  const actor = u ? (isAdminUser(u) ? 'admin:' + u.id : isOpsUser(u) ? 'ops:' + u.id : 'user:' + u.id) : 'admin';
  const actorRole = u ? (isAdminUser(u) ? 'admin' : isOpsUser(u) ? 'ops' : 'user') : 'admin-token';
  const target = targetType
    ? String(targetType) + (targetId == null || targetId === '' ? '' : ':' + targetId)
    : '';
  await audit(env, actor, action, target, detail || '', {
    actorId: u ? u.id : null,
    actorRole,
    targetType: targetType || null,
    targetId: targetId == null ? null : targetId,
    source: req ? requestSource(req, null) : null,
    ip: req ? clientIp(req) : null,
    before: x.before,
    after: x.after,
  });
}

function cleanNickname(v) {
  const s = String(v || '').trim().replace(/\s+/g, ' ');
  if (s.length < 2 || s.length > 16) throw new HttpError(400, 'bad_nickname', '昵称 2-16 个字');
  if (/[<>\r\n]/.test(s)) throw new HttpError(400, 'bad_nickname', '昵称里有奇怪的字符');
  return s;
}

function randomDigits(n) {
  const a = crypto.getRandomValues(new Uint8Array(n));
  let s = '';
  for (let i = 0; i < n; i++) s += String(a[i] % 10);
  return s;
}

function randomB64(n) {
  return b64enc(crypto.getRandomValues(new Uint8Array(n)));
}

function b64enc(buf) {
  const a = new Uint8Array(buf);
  let s = '';
  for (let i = 0; i < a.length; i++) s += String.fromCharCode(a[i]);
  return btoa(s);
}

function b64dec(str) {
  const s = atob(str);
  const a = new Uint8Array(s.length);
  for (let i = 0; i < s.length; i++) a[i] = s.charCodeAt(i);
  return a;
}

function toHex(buf) {
  const a = new Uint8Array(buf);
  let s = '';
  for (let i = 0; i < a.length; i++) s += a[i].toString(16).padStart(2, '0');
  return s;
}

async function sha256hex(str) {
  return toHex(await crypto.subtle.digest('SHA-256', enc.encode(str)));
}

async function hmacHex(msg, keyStr) {
  const key = await crypto.subtle.importKey('raw', enc.encode(keyStr), { name: 'HMAC', hash: 'SHA-256' }, false, ['sign']);
  return toHex(await crypto.subtle.sign('HMAC', key, enc.encode(msg)));
}

async function pbkdf2(password, saltB64) {
  const km = await crypto.subtle.importKey('raw', enc.encode(password), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits(
    { name: 'PBKDF2', salt: b64dec(saltB64), iterations: PBKDF2_ITER, hash: 'SHA-256' },
    km,
    256
  );
  return b64enc(bits);
}

// 密文格式：v2:<base64(iv)>.<base64(ct)>
// 旧密文没有前缀，仍然能解；新写入一律带 v2:，密钥轮换时用它区分「已处理 / 未处理」
const ENC_PREFIX = 'v2:';

function isV2(blob) {
  return String(blob == null ? '' : blob).startsWith(ENC_PREFIX);
}

async function aesKeyFrom(keyB64) {
  const raw = b64dec(keyB64);
  if (raw.length !== 32) throw new HttpError(500, 'bad_key', 'ENC_KEY 必须是 32 字节 base64');
  return crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt', 'decrypt']);
}

async function aesEncWith(keyB64, text) {
  const iv = crypto.getRandomValues(new Uint8Array(12));
  const key = await aesKeyFrom(keyB64);
  const ct = await crypto.subtle.encrypt({ name: 'AES-GCM', iv }, key, enc.encode(text));
  return ENC_PREFIX + b64enc(iv) + '.' + b64enc(ct);
}

async function aesDecWith(keyB64, blob) {
  let b = String(blob);
  if (b.startsWith(ENC_PREFIX)) b = b.slice(ENC_PREFIX.length);
  const [ivB64, ctB64] = b.split('.');
  if (!ivB64 || !ctB64) throw new Error('密文格式不对');
  const key = await aesKeyFrom(keyB64);
  const pt = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: b64dec(ivB64) }, key, b64dec(ctB64));
  return dec.decode(pt);
}

async function aesEnc(env, text) {
  return aesEncWith(env.ENC_KEY, text);
}

async function aesDec(env, blob) {
  return aesDecWith(env.ENC_KEY, blob);
}

async function safeDec(env, blob) {
  try {
    return await aesDec(env, blob);
  } catch {
    return null;
  }
}

function safeEqual(a, b) {
  if (typeof a !== 'string' || typeof b !== 'string') return false;
  if (a.length !== b.length) return false;
  let r = 0;
  for (let i = 0; i < a.length; i++) r |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return r === 0;
}

/**
 * 发信。支持多家服务，用 MAIL_PROVIDER 切换：
 *   brevo | mailjet | sendgrid | smtp2go | resend
 * 需要的变量：
 *   MAIL_FROM       发件邮箱（必须是服务商那边验证过的）
 *   MAIL_FROM_NAME  发件人显示名（可选）
 *   MAIL_API_KEY    密钥（brevo / sendgrid / smtp2go / resend）
 *   MAIL_API_SECRET Mailjet 专用（它的 key 分两段）
 */
async function sendMail(env, to, subject, html) {
  if (env.DEV_MODE === '1') {
    console.log('DEV_MODE mail to', to, subject);
    return;
  }
  const provider = String(env.MAIL_PROVIDER || 'brevo').toLowerCase();
  const from = env.MAIL_FROM;
  const fromName = env.MAIL_FROM_NAME || '老师评价';
  if (!from) throw new HttpError(500, 'mail_not_configured', '没配 MAIL_FROM（发件邮箱）');

  const need = (name) => {
    if (!env[name]) throw new HttpError(500, 'mail_not_configured', '没配 ' + name + '（发信服务密钥）');
    return env[name];
  };

  let r;
  let smtp2goJson = null;

  if (provider === 'brevo') {
    const key = env.MAIL_API_KEY || env.BREVO_API_KEY;
    if (!key) throw new HttpError(500, 'mail_not_configured', '没配 MAIL_API_KEY / BREVO_API_KEY');
    r = await fetch('https://api.brevo.com/v3/smtp/email', {
      method: 'POST',
      headers: { 'api-key': key, 'content-type': 'application/json' },
      body: JSON.stringify({ sender: { name: fromName, email: from }, to: [{ email: to }], subject, htmlContent: html }),
    });
  } else if (provider === 'mailjet') {
    const key = need('MAIL_API_KEY');
    const secret = need('MAIL_API_SECRET');
    r = await fetch('https://api.mailjet.com/v3.1/send', {
      method: 'POST',
      headers: {
        authorization: 'Basic ' + btoa(key + ':' + secret),
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        Messages: [
          {
            From: { Email: from, Name: fromName },
            To: [{ Email: to }],
            Subject: subject,
            HTMLPart: html,
          },
        ],
      }),
    });
  } else if (provider === 'sendgrid') {
    const key = need('MAIL_API_KEY');
    r = await fetch('https://api.sendgrid.com/v3/mail/send', {
      method: 'POST',
      headers: { authorization: 'Bearer ' + key, 'content-type': 'application/json' },
      body: JSON.stringify({
        personalizations: [{ to: [{ email: to }] }],
        from: { email: from, name: fromName },
        subject,
        content: [{ type: 'text/html', value: html }],
      }),
    });
  } else if (provider === 'smtp2go') {
    const key = need('MAIL_API_KEY');
    r = await fetch('https://api.smtp2go.com/v3/email/send', {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ api_key: key, sender: from, to: [to], subject, html_body: html }),
    });
    try {
      smtp2goJson = await r.clone().json();
    } catch {}
  } else if (provider === 'resend') {
    const key = need('MAIL_API_KEY');
    r = await fetch('https://api.resend.com/emails', {
      method: 'POST',
      headers: { authorization: 'Bearer ' + key, 'content-type': 'application/json' },
      body: JSON.stringify({ from: fromName + ' <' + from + '>', to: [to], subject, html }),
    });
  } else {
    throw new HttpError(500, 'bad_mail_provider', '不认识的 MAIL_PROVIDER：' + provider);
  }

  if (!r.ok) {
    const t = await r.text().catch(() => '');
    console.error('mail fail', provider, r.status, t.slice(0, 300));
    throw new HttpError(502, 'mail_failed', '邮件没发出去（' + provider + ' ' + r.status + '），请稍后再试');
  }
  if (smtp2goJson && smtp2goJson.data && smtp2goJson.data.succeeded === 0) {
    console.error('smtp2go rejected', JSON.stringify(smtp2goJson).slice(0, 300));
    throw new HttpError(502, 'mail_failed', '邮件没发出去（smtp2go 拒绝），请稍后再试');
  }
}
/* 独立 Worker 部署用默认导出；Pages Functions 副本尾部另有 onRequest 导出行 */
export default handler;
export const onRequest = ({request, env}) => handler.fetch(request, env);
