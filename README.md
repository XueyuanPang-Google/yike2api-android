# yike2api-android

手机端常驻的 OpenAI 兼容网关：把希沃一刻的账号池包成 `/v1`，直连上游，不依赖电脑。

## 现状

v0.1.0 骨架，正在通过 GitHub Actions 迭代构建。

- 多账号池（加密存储，Keystore AES-GCM）
- 多 sk 管理，默认 `sk-yike2api`
- `127.0.0.1` / `0.0.0.0` 切换，本机可免鉴权
- `/v1/models`、`/v1/chat/completions`、`/v1/stats`、`/health`
- `/v1/responses` 默认关闭
- 模型列表 + `max_tokens=1` 连通性测试
- 前台服务保活、开机自启、wakelock
- 应用锁（PIN + 设备解锁）

## 构建

仅通过 GitHub Actions 构建，本地不编译。推送 `main` 即触发，产物在 Actions 的 `apk` artifact 里，签名使用 AOSP testkey（每次构建时从 AOSP 拉取并转换）。

## 上游

`https://easywork-ai-server.seewo.com/agent-work-ai/v1/ai`，请求需带 `cookie: x-auth-token=<token>; x-auth-app=EasiNote5` 与桌面端 UA。

## 声明

仅供个人学习与协议研究，账号与额度属于希沃服务条款约束范围，请自行承担使用后果。
