#!/bin/bash
# 哈威工具箱 APK 构建脚本（不依赖 Gradle，直接用 Android SDK 自带工具链）
# 2026-11-30 起支持 Material Components：libs/pkgs 里的 AAR 先各自链成静态库，
# 再逐级合并到最终 APK；库包名用 --extra-packages 生成 R.java。
# 用法：设置 ANDROID_HOME、HW_KS_PASS、HW_KS_DIR 后运行 bash build.sh
# 注意：路径统一写成 C:/... 形式，因为 java / aapt2 是 Windows 程序，不认 /c/...
set -e

if [ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ]; then
  echo "请先设置 ANDROID_HOME（或 ANDROID_SDK_ROOT）指向 Android SDK 目录"
  exit 1
fi
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
BT="$SDK/build-tools/36.0.0"
PLATFORM="$SDK/platforms/android-36/android.jar"
if command -v cygpath >/dev/null 2>&1; then
  ROOT="${HW_ANDROID_ROOT:-$(cygpath -m "$(cd "$(dirname "$0")" && pwd)")}"
else
  ROOT="${HW_ANDROID_ROOT:-$(cd "$(dirname "$0")" && pwd)}"
fi
B="$ROOT/build"
PKGS="$ROOT/libs/pkgs"

if [ ! -f "$PLATFORM" ]; then echo "找不到 android.jar: $PLATFORM"; exit 1; fi
if [ ! -f "$BT/aapt2.exe" ]; then echo "找不到 aapt2: $BT"; exit 1; fi

# 版本号直接从 Version.java 的 APP_VER 读，和网页版 DW_UPDATE.ver 保持一致
VER_JAVA="$ROOT/src/dev/jumaoqaq/toolbox/app/Version.java"
APP_VER=$(sed -n 's/.*APP_VER *= *"\([^"]*\)".*/\1/p' "$VER_JAVA" | head -1)
# 语义化版本 x.y.z → versionCode = x*10000 + y*100 + z（保证单调递增）
MAJ=$(printf '%s' "$APP_VER" | cut -d. -f1 | tr -dc '0-9')
MIN=$(printf '%s' "$APP_VER" | cut -d. -f2 | tr -dc '0-9')
PAT=$(printf '%s' "$APP_VER" | cut -d. -f3 | tr -dc '0-9')
[ -z "$MAJ" ] && MAJ=0
[ -z "$MIN" ] && MIN=0
[ -z "$PAT" ] && PAT=0
# 基数 1 亿：旧版是用日期当 versionCode（约 2026 万），必须保证新码更大才能覆盖升级
# 测试包偏移：2026-12-11 回退时已安装过 2.8.6(code 100020811)，后续构建必须更高，
# 避免 realme/ColorOS 以“降级/同版本”为由拒绝覆盖安装。
VER_CODE=$((100000000 + MAJ * 10000 + MIN * 100 + PAT + 6))
VER_NAME="$APP_VER"
[ "$VER_CODE" -lt 1 ] && VER_CODE=1
echo "版本：$APP_VER（code=$VER_CODE，name=$VER_NAME）"

echo "== 清理 =="
python - "$B" <<'PY'
import sys, shutil, os
b = sys.argv[1]
if os.path.isdir(b):
    shutil.rmtree(b, ignore_errors=True)
PY
mkdir -p "$B/res" "$B/gen" "$B/classes" "$B/dex" "$B/aar" "$B/flatas"

echo "== 1/9 编译本地资源 =="
"$BT/aapt2.exe" compile --dir "$ROOT/res" -o "$B/res.zip"

echo "== 2/9 解开 AAR =="
python - "$PKGS" "$B/aar" <<'PY'
import zipfile, os, sys
pkgs, out = sys.argv[1], sys.argv[2]
aar_list = []
for f in sorted(os.listdir(pkgs)):
    if not f.endswith('.aar'):
        continue
    name = f[:-4]
    d = os.path.join(out, name)
    os.makedirs(d, exist_ok=True)
    with zipfile.ZipFile(os.path.join(pkgs, f)) as z:
        z.extractall(d)
    has_res = os.path.isdir(os.path.join(d, 'res')) and any(
        os.scandir(os.path.join(d, 'res')))
    aar_list.append((name, has_res))
# 叶子在前、material 最后
order = ['interpolator','cursoradapter','cardview','viewpager','loader','slidingpanelayout',
         'customview','customview-poolingcontainer','coordinatorlayout','drawerlayout',
         'recyclerview','viewpager2','core-runtime','versionedparcelable',
         'lifecycle-livedata-core','lifecycle-livedata','lifecycle-viewmodel',
         'lifecycle-runtime','lifecycle-viewmodel-savedstate','lifecycle-process',
         'savedstate','activity','fragment','vectordrawable','vectordrawable-animated',
         'core','emoji2','emoji2-views-helper','exifinterface','startup-runtime',
         'profileinstaller','tracing','annotation-experimental','appcompat-resources',
         'transition','dynamicanimation','appcompat','constraintlayout','material']
def key(n):
    for i, o in enumerate(order):
        if n.startswith(o + '-') or n == o:
            return i
    return len(order)
aar_list.sort(key=lambda t: key(t[0]))
for name, has_res in aar_list:
    print('  %-40s res=%s' % (name, 'Y' if has_res else 'n'))
with open(os.path.join(out, 'list.txt'), 'w') as w:
    for name, has_res in aar_list:
        w.write('%s\t%d\n' % (name, 1 if has_res else 0))
PY

echo "== 3/9 合并库资源并编译 =="
python - "$B/aar" "$B/merged-res" <<'PY'
import os, re, shutil, sys

aar_dir, out = sys.argv[1], sys.argv[2]
if os.path.isdir(out):
    shutil.rmtree(out)
os.makedirs(out)

order = []
with open(os.path.join(aar_dir, 'list.txt'), encoding='utf-8') as f:
    for line in f:
        line = line.rstrip('\r\n')
        if line:
            name, has_res = line.split('\t')
            if has_res == '1':
                order.append(name)

TOP = re.compile(r'<([a-zA-Z][\w-]*)((?:[^>"\']|"[^"]*"|\'[^\']*\')*?)(/>|>.*?</\1>)', re.S)
# 裸 attr 引用：<attr name="x"/>，不带 format、不带子元素
BARE_ATTR = re.compile(r'^<attr\s+name="[^"]*"\s*/>\s*$', re.S)

def key_of(tag, attrs):
    m = re.search(r'name="([^"]*)"', attrs)
    t = re.search(r'\btype="([^"]*)"', attrs)
    return (tag, t.group(1) if t else '', m.group(1) if m else '')

merged = {}    # (values子目录, key) -> 元素文本
sty = {}       # (values子目录, name) -> (属性串, {子attr名: 文本}) 并集合并
files = {}     # 相对路径 -> 源文件（后写覆盖）
decls = {}     # 前缀 -> uri（首次见到为准）

for name in order:
    res = os.path.join(aar_dir, name, 'res')
    if not os.path.isdir(res):
        continue
    for root, dirs, fs in os.walk(res):
        rel = os.path.relpath(root, res)
        for fn in fs:
            src = os.path.join(root, fn)
            rp = os.path.normpath(os.path.join(rel, fn))
            if rel.startswith('values'):
                s = open(src, encoding='utf-8', errors='ignore').read()
                for d in re.findall(r'xmlns:(\w+)="([^"]*)"', s):
                    if d[0] not in decls:
                        decls[d[0]] = d[1]
                inner = re.sub(r'^.*?<resources[^>]*>', '', s, flags=re.S)
                inner = re.sub(r'</resources>\s*$', '', inner, flags=re.S)
                for m in TOP.finditer(inner):
                    tag = m.group(1)
                    if tag in ('resources', '?xml'):
                        continue
                    if tag == 'declare-styleable':
                        # styleable 冲突时并集合并子 attr；子 attr 保留完整文本
                        #（AAR 打包会把 format/flag 定义挪进 styleable 子 attr，
                        #  剥掉就丢定义，运行时样式值变字符串直接崩）
                        nm = re.search(r'name="([^"]*)"', m.group(2)).group(1)
                        slot = sty.setdefault((rel, nm), (m.group(2), {}))
                        for c in re.finditer(r'<attr\s[^>]*/>|<attr\s[^>]*>.*?</attr>', m.group(3), re.S):
                            cn = re.search(r'name="([^"]*)"', c.group(0)).group(1)
                            slot[1].setdefault(cn, c.group(0))
                        continue
                    k = key_of(tag, m.group(2))
                    txt = m.group(0)
                    # 裸 attr 引用不得覆盖已有完整定义（format/flag 可能只在这一处）
                    if tag == 'attr' and k in merged:
                        if BARE_ATTR.match(merged[k]) and not BARE_ATTR.match(txt):
                            merged[(rel, k)] = txt
                    else:
                        merged[(rel, k)] = txt
            else:
                files[rp] = src

# 写非 values 文件
for rp, src in files.items():
    dst = os.path.join(out, rp)
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    shutil.copyfile(src, dst)

# styleable 子 attr 若无独立声明，提升为顶层 <attr>（aapt2 不做隐式创建）
# 子 attr 若带 format/flag 定义，提升时保留完整文本；已有顶层裸声明也升级为完整定义
hoisted = 0
for (d, nm), (attrs, children) in sty.items():
    for cn, txt in children.items():
        if cn.startswith('android:'):
            continue
        k = (d, ('attr', '', cn))
        if k not in merged:
            merged[k] = txt
            hoisted += 1
        elif BARE_ATTR.match(merged[k]) and not BARE_ATTR.match(txt):
            merged[k] = txt
            hoisted += 1

# 写合并后的 values
bydir = {}
for (d, k), txt in merged.items():
    bydir.setdefault(d, []).append(txt)
for (d, nm), (attrs, children) in sty.items():
    # styleable 子元素一律输出裸引用，指向顶层的完整定义（避免隐式重复建 attr）
    kids = '\n    '.join('<attr name="%s"/>' % cn for cn in children)
    bydir.setdefault(d, []).append(
        '<declare-styleable%s>\n    %s\n    </declare-styleable>' % (attrs, kids))
for d, items in bydir.items():
    os.makedirs(os.path.join(out, d), exist_ok=True)
    head = '<?xml version="1.0" encoding="utf-8"?>\n<resources'
    for pre, uri in sorted(decls.items()):
        head += ' xmlns:%s="%s"' % (pre, uri)
    head += '>\n'
    open(os.path.join(out, d, 'values.xml'), 'w', encoding='utf-8').write(
        head + '\n'.join(items) + '\n</resources>\n')
print("  values 元素: %d  styleable: %d  提升: %d  文件: %d  目录: %d"
      % (len(merged), len(sty), hoisted, len(files), len(bydir)))
PY
"$BT/aapt2.exe" compile --dir "$B/merged-res" -o "$B/merged-res.zip"

echo "== 4/9 最终链接资源与清单 =="
EXTRA_PKGS=$(python - "$B/aar" <<'PY'
import re, os, sys
root = sys.argv[1]
pkgs = set()
for d in os.listdir(root):
    mp = os.path.join(root, d, 'AndroidManifest.xml')
    if os.path.isfile(mp):
        s = open(mp, encoding='utf-8', errors='ignore').read()
        m = re.search(r'package="([^"]+)"', s)
        if m:
            pkgs.add(m.group(1))
print(' '.join('--extra-packages %s' % p for p in sorted(pkgs)))
PY
)
"$BT/aapt2.exe" link \
  -o "$B/base.apk" \
  -I "$PLATFORM" \
  --manifest "$ROOT/AndroidManifest.xml" \
  --java "$B/gen" \
  --auto-add-overlay \
  --min-sdk-version 21 \
  --target-sdk-version 34 \
  --version-code "$VER_CODE" \
  --version-name "$VER_NAME" \
  $EXTRA_PKGS \
  "$B/merged-res.zip" \
  "$B/res.zip"

echo "== 5/9 展开库 class =="
python - "$PKGS" "$B" <<'PY'
import zipfile, os, sys
pkgs, b = sys.argv[1], sys.argv[2]
os.makedirs(os.path.join(b, 'libclasses'), exist_ok=True)
n_jar = 0
for f in sorted(os.listdir(pkgs)):
    src = os.path.join(pkgs, f)
    name = f.rsplit('.', 1)[0]
    try:
        with zipfile.ZipFile(src) as z:
            names = z.namelist()
        if f.endswith('.aar') and os.path.isfile(os.path.join(b, 'aar', name, 'classes.jar')):
            with zipfile.ZipFile(os.path.join(b, 'aar', name, 'classes.jar')) as z:
                names = z.namelist()
        else:
            names = z.namelist()
            # 普通 jar：解开到 libclasses
        dst = os.path.join(b, 'libclasses', name)
        os.makedirs(dst, exist_ok=True)
        z = zipfile.ZipFile(os.path.join(b, 'aar', name, 'classes.jar')) if (
            f.endswith('.aar') and os.path.isfile(os.path.join(b, 'aar', name, 'classes.jar'))
        ) else zipfile.ZipFile(src)
        for n in names:
            if 'R$' in n or n.endswith('/R.class') or '/R.' in n:
                continue  # 库自带的 R 用生成的替换
            if n.endswith('/BuildConfig.class') or n.endswith('BuildConfig.class'):
                continue
            if n.startswith('META-INF/') or n.endswith('module-info.class'):
                continue
            z.extract(n, dst)
        n_jar += 1
    except Exception as e:
        print('  skip', f, e)
print('  展开', n_jar, '个库')
PY

echo "== 6/9 编译 Java =="
find "$ROOT/src" "$B/gen" -name "*.java" > "$B/sources.txt"
echo "  源文件数: $(wc -l < "$B/sources.txt")"
CP=""
for j in "$PKGS"/*.jar; do CP="$CP;$j"; done
for c in "$B"/aar/*/classes.jar; do
  [ -f "$c" ] && CP="$CP;$(cygpath -w "$c")"
done
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options \
  -bootclasspath "$PLATFORM" \
  -classpath "$CP" \
  -d "$B/classes" @"$B/sources.txt"

echo "== 7/9 转 dex =="
find "$B/classes" "$B/libclasses" -name "*.class" > "$B/classes.txt"
echo "  class 文件数: $(wc -l < "$B/classes.txt")"
java -Xmx2g -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --lib "$PLATFORM" \
  --min-api 21 \
  --release \
  --output "$B/dex" \
  @"$B/classes.txt"
ls "$B/dex"

echo "== 8/9 组装 APK =="
cp "$B/base.apk" "$B/unsigned.apk"
python - "$B" <<'PY'
import sys, zipfile, os
b = sys.argv[1]
apk = os.path.join(b, 'unsigned.apk')
z = zipfile.ZipFile(apk, 'a', zipfile.ZIP_DEFLATED)
n = 0
for f in sorted(os.listdir(os.path.join(b, 'dex'))):
    if f.endswith('.dex'):
        z.write(os.path.join(b, 'dex', f), f)
        n += 1
        print('  已写入', f, os.path.getsize(os.path.join(b, 'dex', f)), 'B')
z.close()
PY

echo "== 9/9 对齐与签名 =="
"$BT/zipalign.exe" -f -p 4 "$B/unsigned.apk" "$B/aligned.apk"

# 签名密钥/口令都不进仓库；密钥放在仓库外，可用 HW_KS_DIR 指定目录。
if [ -z "${HW_KS_DIR:-}" ]; then
  if command -v cygpath >/dev/null 2>&1; then
    KS_DIR="$(cygpath -m "$HOME/.hawei-secrets")"
  else
    KS_DIR="$HOME/.hawei-secrets"
  fi
else
  KS_DIR="$HW_KS_DIR"
fi
KS="$KS_DIR/native.keystore"
KS_PASS="${HW_KS_PASS:?请先设置环境变量 HW_KS_PASS（签名密钥口令）}"
if [ ! -f "$KS" ]; then
  echo "找不到签名密钥: $KS"
  echo "请把 native.keystore 放到密钥目录，或设置 HW_KS_DIR"
  exit 1
fi

java -jar "$BT/lib/apksigner.jar" sign \
  --ks "$KS" \
  --ks-key-alias native \
  --ks-pass pass:"$KS_PASS" \
  --key-pass pass:"$KS_PASS" \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --out "$ROOT/hawei-native.apk" \
  "$B/aligned.apk"

echo ""
echo "== 校验 =="
java -jar "$BT/lib/apksigner.jar" verify --print-certs "$ROOT/hawei-native.apk" | head -5
echo ""
ls -lh "$ROOT/hawei-native.apk"
