# Aster

基于 [Clash Meta for Android](https://github.com/MetaCubeX/ClashMetaForAndroid) 定制的 Android 客户端，保留订阅、代理节点、规则、日志和设置功能，新增首页与 Android 桌面组件。

上游基线：**2.11.39 / `1ab81ff2d57b75358ce18c8eaa179afbbf6428fc`**（2026-12-24）。mihomo 子模块固定于 `d3dadabf36a8bc9b957f3b023e2b41d47cc17cd0`。上游说明保留在 [docs/UPSTREAM_README.md](docs/UPSTREAM_README.md)。

## 使用

从 [Releases](https://github.com/cos43/Aster/releases) 下载 ARM64 测试 APK，或本地构建 `dist/Aster-1.0-arm64.apk`。安装后，打开 Aster → 配置订阅 → 导入自己的 Clash YAML 配置或订阅 → 设为当前配置。首次连接按系统提示授权 VPN。APK 是个人测试用 Debug 构建，包名为 `io.github.cos43.aster`，可与原版 Clash Meta 共存。

首页直接展示代理组和节点，支持切换节点、查看延迟与测速；断开后保留最近的节点列表，并可预选下次连接使用的节点。首页开关即时显示操作状态，服务事件驱动刷新，不再等待原来的两秒轮询。

首页点「添加连接组件」，或长按安卓桌面空白处 → 小组件 → Aster · 连接。默认 4×2，可调整大小；具体尺寸以桌面启动器为准。

- **未启动：灰色卡片、灰色开关；已启动：浅蓝卡片、蓝色开关。** 正在连接也属于已启动状态，文字显示「正在连接」。
- 标题显示代理组选择的节点；点击组件标题或空白处进入 Aster 首页。规则模式显示第一个代理组的当前节点；实际请求仍按各条规则选择路线。
- 两行数据分别是本次运行的上下行累计流量、当前上下行速率，单位为 B / KB / MB / GB，速率为字节每秒。
- 规则／全局／直连直接修改内核持久覆盖设置，保留其他 DNS、端口等设置。
- 常规连接开关通过私有 BroadcastReceiver 直接控制 VPN 服务，不启动页面、不闪屏；首次授权或没有当前配置时才打开设置页面。
- 延迟来自最近一次节点健康检查；没有结果时显示 `— ms`。刷新图标刷新组件数据，不发起额外测速。
- VPN / 代理服务运行且屏幕亮起时每 2 秒刷新；熄屏时暂停流量刷新。停止、配置改变等事件会主动刷新，系统还会约每 30 分钟兜底更新。

顶栏「更新订阅」会下载并应用当前 URL 订阅，显示更新结果；卡片上的圆形刷新只更新状态。全局模式会为默认的 GLOBAL → DIRECT 选择配置代理组。手动测速使用固定探测网址逐项测试；无测速历史显示 `— ms`，实际探测失败才显示超时。

## 构建

需要 JDK 21、Android SDK 35、NDK `29.0.14206865`、CMake、Go 1.26（上游 MetaCubeX/go 构建及 `.github/patch` 补丁），并能访问 Google Maven、Maven Central 和 GitHub。

```sh
git submodule update --init --recursive
cp local.properties.example local.properties
# 按当前电脑修改 sdk.dir
./tools/build.sh
```

脚本默认构建 ARM64 并运行组件流量格式单元测试。默认使用独立的 `~/.cache/aster-gradle`，避免受其他项目的 Gradle 代理配置影响；可将匹配上游的 Go 工具链放在 `~/.cache/aster-toolchains/go`。构建脚本优先使用本机 Homebrew JDK 21，也可设置 `ASTER_JAVA_HOME`、`PATH`、`GRADLE_USER_HOME`。

其他架构：

```sh
./gradlew :app:assembleMetaDebug -Paster.abis=arm64-v8a,armeabi-v7a,x86,x86_64
```

已有 Geo 数据文件时复用，若需更新加 `-PrefreshGeoFiles=true`。每次安装包更新后，App 会按上游逻辑解压随包附带的数据。仓库内保留的 GitHub Actions 工作流仅手动触发。发布版本应自行配置 `signing.properties` 与自己的签名，不要使用上游仓库中的示例密钥。

## 实现位置

- `app/.../AsterActivity.kt`、`app/.../WidgetControlActivity.kt`：定制首页、桌面添加入口、首次 VPN 授权。
- `service/.../widget/ConnectionWidget.kt`：原生 RemoteViews 组件、实际状态采集、模式与点击操作。
- `service/.../clash/module/WidgetModule.kt`：复用现有 VPN 服务生命周期更新组件，不额外常驻一个前台服务。
- `service/.../StatusProvider.kt`：首页通过私有 ContentProvider 从后台进程读取同一份组件状态。
- `service/src/test/.../WidgetFormattingTest.kt`：流量打包解码和单位边界测试。

## License

保留上游 [GPL-3.0 LICENSE](LICENSE) 与 [NOTICE](NOTICE)。Aster 修改同样采用 GPL-3.0。源码中的原始包命名空间保留，以兼容 JNI、Binder 和 Room；安装应用 ID 已独立。
