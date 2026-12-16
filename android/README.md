# Android 客户端

哈威工具箱 Android 客户端使用原生 Android View 实现，不使用 Gradle，界面和计算逻辑以 Java 编写。

- 包名：`dev.jumaoqaq.toolbox.app`
- 最低系统：Android 5.0（API 21）
- 当前源码版本：2.14.1（以 `src/.../Version.java` 的 `APP_VER` 为准）

## 目录

- `src/`：Java 源码；
- `res/`：图标、字符串、颜色、菜单等资源；
- `AndroidManifest.xml`：应用清单；
- `libs/pkgs/`：离线 AAR/JAR 依赖；
- `build.sh`：不使用 Gradle 的命令行构建脚本。

测试脚本、诊断配置、构建日志、截图和历史交接文件不在公开快照中。
个人赞赏二维码和第三方平台 logo 已用中性占位图替代，保证资源引用仍可构建。

## 构建

需要：

- JDK 21；
- Android SDK，包含 Build Tools `36.0.0` 和 Platform `android-36`；
- Python 3；
- Bash（Windows 上推荐 Git Bash）。

```bash
cd android
export ANDROID_HOME="C:/path/to/Android/Sdk"
export HW_KS_DIR="C:/path/to/keys"
export HW_KS_PASS="your-keystore-password"
bash build.sh
```

构建脚本会生成 `hawei-native.apk`。如本机 SDK 版本不同，请修改 `build.sh` 中的 `BT` 和 `PLATFORM` 路径。

## 签名

官方签名密钥不在此仓库中。公开源码默认需要一个别名为 `native` 的 `native.keystore`，放在 `HW_KS_DIR` 目录下。

本地测试可以生成自己的开发密钥，例如：

```bash
keytool -genkeypair \
  -keystore "$HW_KS_DIR/native.keystore" \
  -alias native \
  -keyalg RSA -keysize 2048 -validity 10950 \
  -dname "CN=Hawei Dev"
```

注意：使用自建密钥构建的 APK 不能覆盖安装官方签名版本，也不能作为官方更新分发。

## 依赖

`libs/pkgs/` 中的 AndroidX、Material Components 等第三方库保留各自许可证；详见根目录 [`NOTICE`](../NOTICE)。
