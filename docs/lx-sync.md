# 轻雪 Android 洛雪同步

打开「设置 → 同步 → 洛雪同步服务」，填写现有洛雪同步服务的 HTTPS 地址和连接码，点一次「连接并同步」。服务器的试听列表、收藏和自建歌单会直接出现在音乐库，不需要分别读取和复制。使用部署时的反向代理子路径没有问题。设备密钥由 Android Keystore 加密并保存在不参加备份的目录，不保存原始连接码。通常不必重复配对。

## 同步范围和保护

- 连接且应用在前台时，双向自动同步歌单创建、删除、改名、歌单排序、歌曲增删和移位。收藏会同步；本地音频文件、播放队列、音源脚本、播放历史、下载和离线缓存不参与同步。
- 支持的网易云、QQ、酷我、酷狗和咪咕歌曲按洛雪歌曲 ID 去重。其他类型或洛雪未知字段不会被写回替换，手机无法显示的歌曲仍留在服务器。新建歌单后自动共享兼容歌曲；不上传导入地址或本地文件路径。
- 首次连接保留服务器和手机原有收藏。同名的现有本地和远程歌单是不同 ID，不会互相覆盖。一次配对后的后续编辑保留 ID；断开不会删除歌单。修改先和本机变更一起写入 Room 队列，前台恢复连接后自动补传。收到另一端的广播不会再发回服务器。
- 传输使用[官方洛雪同步服务 v2.1.2](https://github.com/lyswhut/lx-music-sync-server/tree/d47aca4284a7c4d9ef755df1f44fb0b0a5b2af36)的歌单协议。在握手阶段只读取服务器快照；本机写入只发官方单项增量，不发「全量覆盖」，所以上传不覆盖服务端其他歌单。公网要求受信任证书的 HTTPS/WSS。
- 离线期间两边改了同一名称、排序，或待删除的列表已在另一端改动时，先保留服务器当前内容。可在设置处理冲突；取消待同步操作后可重新做该修改。官方 v2 没有对单项写入的原子版本条件，极少数并发发生在核对与发送之间时按服务器处理顺序生效。重连时若原先非空的服务突然返回空音乐库，会停下保护本地数据。
- 服务端或本机超过条数上限时，不会截断回写。超过本机显示容量的歌单或歌曲保留在服务端。手机在后台不保持持续联网；待发队列持久保存，回来自动补同步。

## 验证

普通回归测试：`./gradlew :app:testDebugUnitTest`。涉及服务的用例默认跳过，且只接受隔离回环环境。

真实协议联测：检出上述官方服务 v2.1.2，在独立临时数据目录启动。切勿套用生产数据或连接码：

```bash
FIXTURE_SERVER=/绝对路径/lx-music-sync-server
cd "$FIXTURE_SERVER"
npm ci --ignore-scripts --no-audit --no-fund && npm run build
RUN_DIR=$(mktemp -d)
BIND_IP=127.0.0.1 PORT=19527 DATA_PATH="$RUN_DIR/data" LOG_PATH="$RUN_DIR/log" LX_USER_fixture=fixture-only-0195 node ./index.js
```

另开终端在轻雪根目录运行：

```bash
LX_FIXTURE_URL=http://127.0.0.1:19527 \
LX_FIXTURE_SERVER=/绝对路径/lx-music-sync-server \
LX_FIXTURE_PEER="$PWD/tools/lx-sync-fixture-peer.cjs" \
LX_AUTO_FIXTURE_PEER="$PWD/tools/lx-auto-fixture-peer.cjs" \
./gradlew :app:testDebugUnitTest --rerun-tasks
```

联测启动独立 Node 桌面风格客户端，对比首连、双向增量、回声抑制、断线重试、重复操作和并发冲突。停止临时服务后清理假数据。

## GitHub Release

独立 Android 安装包与原版可并装。使用 `./gradlew :app:assembleRelease` 生成 R8 优化的安装包。 发布前在 fork 的 GitHub Actions Secrets 私下配置固定签名密钥：

`RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`、`RELEASE_CERT_SHA256`。

最后一项是证书 SHA-256 指纹，不是 APK 的哈希。工作流只在本 fork 推送与 Android 版本一致的 `vX.Y.Z` 标签时运行；不使用 Debug 签名代替。发布资产为 APK、文件 SHA-256 和签名证书指纹。不要提交密钥、凭据、歌单数据或音源脚本。
