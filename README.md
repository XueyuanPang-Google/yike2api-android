# yike2api-android

手机端常驻的 OpenAI 兼容网关：把希沃一刻的账号池包成 `/v1`，直连上游，不依赖电脑。

## 下载

- Release：https://github.com/XueyuanPang-Google/yike2api-android/releases/tag/v0.1.0
- 直接下载：https://github.com/XueyuanPang-Google/yike2api-android/releases/download/v0.1.0/yike2api-0.1.0.apk

版本 0.1.0（versionCode 1），包名 `tool.yike2api`，minSdk 26 / targetSdk 35，AOSP testkey 签名，可直接覆盖安装。

校验信息：

| 项 | 值 |
|---|---|
| 大小 | 7,965,998 字节 |
| SHA-256 | `d20cd317aaa525b735bee351b4c3466af28636106498ce34df198e2d69413737` |
| 签名 | AOSP platform testkey，v2 签名方案 |

## 功能

- 多账号池（Keystore AES-GCM 加密存储）
- 多 sk 管理，默认 `sk-yike2api`
- `127.0.0.1` / `0.0.0.0` 切换，本机免鉴权
- `/v1/models`、`/v1/chat/completions`、`/v1/responses`（默认关）、`/v1/stats`、`/health`
- 模型列表 + `max_tokens=1` 连通性测试
- 前台服务、开机自启、wakelock、电池优化白名单引导
- 应用锁（PIN + 设备解锁）
- 账号与 sk 的 JSON 导出

## 构建

仅通过 GitHub Actions 构建，本地不编译。推送 `main` 即触发，APK 同时作为 artifact 与 Release 附件产出，签名使用 AOSP testkey（构建时现场转换为 JKS）。CI 日志固定回写 `ci-logs` 分支的 `ci/build.log`。

## 上游

`https://easywork-ai-server.seewo.com/agent-work-ai/v1/ai`，请求需带 `cookie: x-auth-token=<token>; x-auth-app=EasiNote5` 与桌面端 UA。

## 声明

仅供个人学习与协议研究，账号与额度属于希沃服务条款约束范围，请自行承担使用后果。
