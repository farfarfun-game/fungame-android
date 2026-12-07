# TODO: 签名

- [ ] 本地自签 keystore 仅用于开发，正式发布前由团队统一生成并集中保管，在 GitHub Secrets 配置以下变量：
  - `ANDROID_KEYSTORE_BASE64`：正式 release `.jks` 的 base64 编码
  - `ANDROID_KEYSTORE_PASSWORD`：keystore 密码
  - `ANDROID_KEY_ALIAS`：签名密钥别名
  - `ANDROID_KEY_PASSWORD`：密钥密码（与 keystore 相同时可省略）
- `.github/workflows/release.yml` 已强制校验 `ANDROID_KEYSTORE_BASE64` 非空，缺失时会自动拦截发版。
