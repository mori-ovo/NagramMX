# NagramMX 构建与上游同步指南

## 1. 仓库远端拓扑

本仓库以 `NextAlone/Nagram` (`main`) 为长期上游基座，并保留 `risin42/NagramX` (`dev`) 作为只读参考源：

- `upstream`: `https://github.com/NextAlone/Nagram.git`（禁止直接 push）
- `nagramx`: `https://github.com/risin42/NagramX.git`（只读参考，禁止 push）
- `origin`: 你自己的 NagramMX Fork 仓库（配置方法：`git remote add origin https://github.com/<your-user>/NagramMX.git`）

## 2. 本地编译环境配置（Windows）

需要以下工具链版本（与 `TMessagesProj/build.gradle` 对齐）：
- **JDK 17**（推荐 Temurin 17 或 Android Studio 内置 JBR 17）
- **Android SDK 36** + **Build-Tools 36.0.0**
- **Android NDK `27.2.12479018`**
- **CMake `3.22.1`**

### 2.1 初始化子模块（首次本地完整编译 APK 时需要）
```powershell
git submodule update --init --recursive --depth=1
```

### 2.2 配置 `local.properties`（已被 `.gitignore` 忽略，勿提交）
在项目根目录创建 `local.properties`：
```properties
sdk.dir=C\:\\Users\\<User>\\AppData\\Local\\Android\\Sdk
ndk.dir=C\:\\Users\\<User>\\AppData\\Local\\Android\\Sdk\\ndk\\27.2.12479018
TELEGRAM_APP_ID=<your_telegram_app_id>
TELEGRAM_APP_HASH=<your_telegram_app_hash>
# 可选：自定义签名（不填则自动回退到 debug 签名）
# KEYSTORE_PASS=<password>
# ALIAS_NAME=<alias>
# ALIAS_PASS=<alias_password>
```

### 2.3 本地编译与单测命令
```powershell
# 运行单元测试
.\gradlew.bat :TMessagesProj:testDebugUnitTest

# 仅编译 arm64-v8a Debug APK（速度快）
$env:NATIVE_TARGET="arm64-v8a"
.\gradlew.bat :TMessagesProj:assembleDebug --build-cache
```

## 3. GitHub Actions 自动构建配置

工作流位于 `.github/workflows/nagrammx-build.yml`：
1. 若需要自定义签名，替换 `TMessagesProj/release.keystore`。
2. 准备包含 `TELEGRAM_APP_ID`、`TELEGRAM_APP_HASH`（及签名字段）的 `local.properties` 内容，做 Base64 编码后存入仓库 Secret `LOCAL_PROPERTIES`。
3. 推送到 `main` 或在 Actions 页面手动触发 `NagramMX Build` 即可下载 APK；推送 `v*` tag 会自动发布 GitHub Release。

## 4. 长期同步 NextAlone/Nagram 上游 SOP

所有 NagramMX 修改遵循薄 Hook 隔离规范：
- 新增代码独立位于 `com.radolyn.ayugram.*`、`tw.nekomimi.nekogram.filters.*`、`xyz.nextalone.nagram.mx.*` 等包；
- 新增字符串统一位于 `res/values*/strings_mx.xml`；
- 对 `org.telegram.*` 的所有修改均以 `// region NagramMX` 包裹。

同步步骤：
```powershell
git fetch upstream main --depth=20
git merge upstream/main
# 解决可能出现的少量 region NagramMX 钩子冲突后：
.\gradlew.bat :TMessagesProj:testDebugUnitTest
```
