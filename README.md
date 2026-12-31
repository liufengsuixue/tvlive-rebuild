# TVLiveRebuild

面向雷鸟电视和其他 Android TV 设备的央视、卫视直播应用。

## 当前功能

- 内置 CCTV-1 至 CCTV-17、CCTV-4K、CCTV-5+、31 个省级卫视和凤凰中文/资讯
- 中文界面，遥控器方向键操作
- 频道列表、收藏、最近播放、上一个/下一个
- 每个频道最多保留 3 个备用源，播放失败自动切换
- 支持点击“更新源”从 GitHub 拉取最新 `channels.json`
- 台标地址预留，当前列表以频道名称为主

## 目录说明

- `app/`：Android TV 应用
- `data/channels.json`：更新脚本生成的频道数据
- `app/src/main/assets/channels.json`：APK 内置的兜底频道数据
- `tools/channel_templates.json`：需要维护的频道和别名
- `tools/update_sources.py`：公开源采集、匹配、测速、播放列表和音视频编码检测脚本
- `.github/workflows/update-and-build.yml`：每日更新源并构建 APK 的 Actions

## GitHub 上的工作方式

GitHub 只保存**频道名称和公开直播地址**，不保存视频文件。电视播放时直接连接原始直播服务器，流量不经过 GitHub。

推荐仓库地址：

```text
https://github.com/liufengsuixue/tvlive-rebuild
```

App 默认从下面的地址更新：

```text
https://raw.githubusercontent.com/liufengsuixue/tvlive-rebuild/main/data/channels.json
```

如果使用其他 GitHub 账号或仓库名，需要同步修改：

```text
app/src/main/java/com/tvlive/rebuild/ChannelStore.java
```

中的 `REMOTE_URL`。

## 首次发布到 GitHub

1. 在 GitHub 新建公开仓库，名称为 `tvlive-rebuild`。
2. 在本目录执行：

```bash
git init
git add .
git commit -m "init: Android TV live app"
git branch -M main
git remote add origin https://github.com/liufengsuixue/tvlive-rebuild.git
git push -u origin main
```

3. 打开 GitHub 的 `Actions` 页面，启用工作流。
4. 点击 `Run workflow` 手动运行一次。
5. 运行完成后，在本次工作流页面下载 `TVLiveRebuild-APK` artifact。

## 自动更新

工作流默认每天北京时间 16:30 执行：

1. 从多个公开 M3U 源采集地址
2. 按频道别名匹配央视和卫视
3. 检测播放列表和实际视频分片
4. 使用 `ffprobe` 检查编码，只保留 H.264/HEVC 视频和 AAC/MP3 音频，过滤 MP2 等不兼容源
5. 过滤直接视频分片、录播列表和过于陈旧的节目单
6. 每个频道保留最多 3 个可用源
7. 自动提交 `data/channels.json`
8. 构建新的 Debug APK 并上传 artifact

也可以在 GitHub 的 `Actions` 页面随时手动运行。

## 在任意一台电脑上更新

要求：安装 Python 3、FFmpeg（包含 `ffprobe`），并能访问 GitHub 和公开直播源。

如果 `ffprobe` 不在 PATH 中，可指定路径：

```bash
python tools/update_sources.py --ffprobe "D:/install/ffmpeg/bin/ffprobe.exe"
```

Windows：

```text
双击 update_sources.bat
```

macOS / Linux：

```bash
python3 tools/update_sources.py
cp data/channels.json app/src/main/assets/channels.json
```

常用参数：

```bash
python tools/update_sources.py --max-per-channel 3 --workers 16 --timeout 8
python tools/update_sources.py --no-probe
```

更新完成后提交并推送：

```bash
git add data/channels.json app/src/main/assets/channels.json
git commit -m "chore: update TV channels"
git push
```

## 添加或修改频道

编辑 `tools/channel_templates.json`：

- `id`：稳定且唯一的频道 ID
- `name`：App 显示名称
- `category`：央视或卫视
- `aliases`：公开源中可能出现的名称
- `logo`：台标地址

添加公开 M3U 来源时，编辑 `tools/update_sources.py` 中的 `SOURCES`。

## 构建 APK

推荐直接使用 GitHub Actions 构建。

本地构建需要：

- Android Studio 或 Android SDK 34
- JDK 17
- Gradle 8.7

使用 Android Studio 打开本目录后，执行 `assembleDebug` 即可。

## 使用说明

- 遥控器方向键选择频道，确认键播放
- 遥控器频道加/减键切换频道
- 长按频道或点击“收藏/取消”收藏频道
- 点击“收藏”只显示收藏频道
- 点击“更新源”从 GitHub 拉取最新频道表

## 注意事项

公开直播源可能随时失效、限流、限制地区或要求特定网络环境。本项目只整理公开地址，不托管、不转存、不保证任何频道的长期可用性。请确保所用内容符合当地法律法规和版权要求。
