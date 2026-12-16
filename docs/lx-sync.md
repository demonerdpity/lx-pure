# 轻雪 Android 洛雪同步

打开「设置 → 同步 → 洛雪同步服务」，填写现有洛雪同步服务的 HTTPS 地址和连接码。可使用部署时的反向代理子路径。配对过后可以留空连接码；设备密钥由 Android Keystore 加密并保存在不参加备份的目录。不会保存原始连接码。

当前版本：
- 可以读取试听、收藏和自建列表，预览服务器上的歌单。第一次连接只读歌单，不回传本机音乐库。
- 可把看到的服务器歌单复制成一份**新的**本地歌单。保留支持的歌曲顺序，跳过远端本地文件和不支持的音源；不会覆盖原有歌单。
- 打开「允许手动上传」后，可将本机收藏或自建歌单中支持且目标歌单没有的歌曲显式追加。二次确认前不上传。动手前会再读取服务器；发现它变了就停止。服务器不支持原子化的条件更新，因此没有启用静默删除、覆盖、改名或排序，也不自动重试断线的上传。
- 不同步缓存、下载、音源脚本、播放历史和其他设置。超过轻雪容量或有重复 ID 的远端列表不允许回写。

基准协议：[洛雪同步服务 v2.1.2](https://github.com/lyswhut/lx-music-sync-server/tree/d47aca4284a7c4d9ef755df1f44fb0b0a5b2af36)，只声明歌单模块。公网务必用正常受信任证书的 HTTPS/WSS。

## 验证

普通 Android 单元测试：`./gradlew :app:testDebugUnitTest`。连接类实际联测只使用回环地址，默认跳过。

如要运行真实协议联测，将上述官方同步服务代码检出至单独目录，`npm ci --ignore-scripts --no-audit --no-fund && npm run build` 后，用一份独立的临时数据目录启动服务。在开发仓库根目录运行：

```bash
FIXTURE_SERVER=/完整路径/lx-music-sync-server
cd "$FIXTURE_SERVER"
RUN_DIR=$(mktemp -d)
BIND_IP=127.0.0.1 PORT=19527 DATA_PATH="$RUN_DIR/data" LOG_PATH="$RUN_DIR/log" LX_USER_fixture=fixture-only-0195 node ./index.js
```

另开一个终端，在轻雪工作区执行：

```bash
LX_FIXTURE_URL=http://127.0.0.1:19527 \
LX_FIXTURE_SERVER=/完整路径/lx-music-sync-server \
LX_FIXTURE_PEER="$PWD/tools/lx-sync-fixture-peer.cjs" \
./gradlew :app:testDebugUnitTest --tests 'com.lxpure.music.core.sync.*' --rerun-tasks
```

测试结束后关闭临时服务。不要把这些回归测试指向自己的生产服务。

## GitHub Release

独立 Android 安装包与原版可并装。发布前请在 fork 的 GitHub Actions Secrets 中配置并私下保管固定的签名密钥：

`RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`、`RELEASE_CERT_SHA256`。

最后一项是证书 SHA-256 指纹，不是 APK 文件的哈希。工作流只在本 fork 推送与 Android 版本一致的 `vX.Y.Z` 标签时运行；不使用 debug 签名代替。发布资产为 APK、文件 SHA-256 和签名证书指纹。不要提交密钥、凭据、歌单数据或音源脚本。
