# Android 壳

最小 WebView 壳：单 Activity，全屏运行在**统一云端服务同源地址**（`fungameServer`），提供三个构建变体（Product Flavors）：

| 变体 (`mode`) | 应用名 | 包名 | 初始入口 | 架构与网络行为 |
| --- | --- | --- | --- | --- |
| `cloud` | 趣玩游戏·云端版 | `com.farfarfun.fungame` | `server.startUrl` | **UI 云端 + API 云端**：零内置前端资源，UI、API 与 Casdoor OIDC 均直连云端实时下发。 |
| `bundled` | 趣玩游戏·本地UI版 | `com.farfarfun.fungame.bundled` | `server.startUrl` | **UI 打包 + API 云端**：内置 `fungame-web/dist`（`app/src/bundled/assets/web/`），在原生云端源下通过 `BundledUiRouter` 拦截同源非 `/api` 的 `GET`/`HEAD` 请求零延迟响应（含 Rust/Wasm 与离线 JSON，拦截 `/sw.js`），并将 `/api/*`、非 `GET`/`HEAD` 与 Casdoor OIDC 原生透传 HTTPS。 |
| `offline` | 趣玩游戏·离线版 | `com.farfarfun.fungame.offline` | `${server.origin}/offline` | **完全离线版（零云端 API 依赖，类似 Steam 离线体验版）**：共享 `app/src/bundled/assets/web/`，入口直达离线活动页，加载 `index.html` 时同步注入 `window.__FUNGAME_OFFLINE__ = true`（自动隐藏在线登录入口），所有 `/api/*` 与跨域请求返回本地 HTTP 503（`{"detail":"Offline edition"}`），导航策略亦屏蔽 Casdoor 与外链。 |

## 配置服务地址

唯一配置项 `fungameServer`：IP / 主机名，可带端口与协议，缺省按 `http` 处理。

```bash
./gradlew assembleCloudDebug -PfungameServer=192.168.1.10:8080
./gradlew assembleBundledDebug -PfungameServer=https://game.example.com
./gradlew assembleOfflineDebug -PfungameServer=https://game.example.com
```

也可直接改 `gradle.properties`。默认值是 `https://fungame.farfarfun.com`。地址在构建期写入 `BuildConfig.SERVER_ADDRESS`（未做运行时修改入口，改地址 = 重新构建）。构建期会校验格式，不合法直接失败。

### 明文 HTTP

地址是 `http://` 时，构建任务 `genNetworkSecurityConfig` 会生成 `res/xml/network_security_config.xml`（已 gitignore），**只对配置的那个主机放行明文**，其余一律禁止。地址是 `https://` 时不放行任何明文。注意 `http://IP` 没有 secure context（无 Service Worker、部分浏览器 API 不可用），生产环境应使用 `https` 域名。

## 准备本地 UI 资源（`bundled` 与 `offline` 共用）

构建 `bundled` 或 `offline` 变体前，将 `fungame-web/dist` 拷贝或解压至 `app/src/bundled/assets/web/`（该目录已加入 `.gitignore`，不入库；`offline` 变体通过 `sourceSets` 直接复用此目录，无需重复拷贝）：

```bash
mkdir -p app/src/bundled/assets/web
cp -R ../fungame-web/dist/* app/src/bundled/assets/web/
```

## 安全基线

- 关闭 `allowFileAccess` / `allowContentAccess` / `allowFileAccessFromFileURLs` / `allowUniversalAccessFromFileURLs`；混合内容禁止（`MIXED_CONTENT_NEVER_ALLOW`）。
- 导航策略（`NavigationPolicy`）：
  - `cloud` / `bundled`：服务同源页面和 `https://id.farfarfun.com`（仅默认 443 端口）留在同一个 WebView 中打开，Casdoor 登录及返回服务域名的回调不启动系统浏览器，登录 Cookie 保留在 App 中；其它 http(s)、`mailto:`、`tel:` 交给系统处理；`file:` / `content:` / `intent:` / `javascript:` 等一律拦截。
  - `offline`（`offlineOnly = true`）：仅允许服务同源导航，Casdoor 与外链一律拦截。
- 本地资源拦截（`BundledUiRouter`）：
  - `bundled`：仅拦截同源 `GET`/`HEAD` 非 `/api` 请求，拒绝含 `..` 的路径穿越与 `/sw.js`，并为 `.wasm` 返回标准 `application/wasm` MIME。
  - `offline`：在 `bundled` 基础上额外阻断所有 `/api/*`、非 `GET`/`HEAD` 与跨域请求（返回本地 503），并对 `web/index.html` 注入 `window.__FUNGAME_OFFLINE__ = true`。
- 第三方身份提供方仍按外链处理；要求外部浏览器的第三方登录渠道不属于此内嵌 Casdoor 登录流程。

## 构建与测试

需要 JDK 17+ 与 Android SDK（`local.properties` 中 `sdk.dir`，或 `ANDROID_HOME`）。

```bash
# 纯 JVM 单测（ServerAddress、NavigationPolicy、BundledUiRouter）
./gradlew testCloudDebugUnitTest testBundledDebugUnitTest testOfflineDebugUnitTest

# 构建三个变体的 Debug APK
./gradlew assembleCloudDebug assembleBundledDebug assembleOfflineDebug

# 构建三个变体的 Release APK
./gradlew assembleCloudRelease assembleBundledRelease assembleOfflineRelease
```

产物路径：
- `app/build/outputs/apk/cloud/{debug,release}/`
- `app/build/outputs/apk/bundled/{debug,release}/`
- `app/build/outputs/apk/offline/{debug,release}/`

## 签名

release 签名按以下顺序取值：环境变量 `FUNGAME_KEYSTORE_FILE` / `FUNGAME_KEYSTORE_PASSWORD` / `FUNGAME_KEY_ALIAS` / `FUNGAME_KEY_PASSWORD`，其次 `keystore.properties`（字段 `storeFile` `storePassword` `keyAlias` `keyPassword`）。`keystore.properties` 路径依次为 `-PfungameKeystoreProps=...`、环境变量 `FUNGAME_KEYSTORE_PROPS`、默认 `~/.fungame-signing/android/keystore.properties`。都读不到时 release 回落到 debug 签名并打印警告，所以 CI 没有密钥也能出包（该包不可发布）。

本地生成开发用 keystore（放在仓库之外，口令随机）：

```bash
D=~/.fungame-signing/android; mkdir -p $D && chmod 700 $D
PW=$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 24)
keytool -genkeypair -keystore $D/fungame-release.jks -storetype PKCS12 -alias fungame \
  -keyalg RSA -keysize 2048 -validity 10000 -storepass "$PW" -keypass "$PW" \
  -dname "CN=FunGame Dev, O=FarFarFun, C=CN"
printf 'storeFile=%s\nstorePassword=%s\nkeyAlias=fungame\nkeyPassword=%s\n' "$D/fungame-release.jks" "$PW" "$PW" > $D/keystore.properties
chmod 600 $D/keystore.properties $D/fungame-release.jks
```

CI 中改用 Secrets：把 keystore 做 base64 存入 Secret，job 里解码到临时文件，再以 `FUNGAME_KEYSTORE_FILE`（解码后路径）、`FUNGAME_KEYSTORE_PASSWORD`、`FUNGAME_KEY_ALIAS`、`FUNGAME_KEY_PASSWORD` 环境变量传入。`*.jks` / `*.keystore` / `keystore.properties` 已被 `.gitignore` 排除，绝不入库。见 `TODO-signing.md`。

## 待用户决定

包名（目前占位 `com.farfarfun.fungame`）、应用名与图标、正式服务地址、正式发布 keystore。
