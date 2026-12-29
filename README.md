# Vela

基于 [Clash Meta for Android](https://github.com/MetaCubeX/ClashMetaForAndroid) 定制的 Android 客户端，保留订阅、代理节点、规则、日志和设置功能，新增首页与 Android 桌面组件。

上游基线：**2.11.39 / `1ab81ff2d57b75358ce18c8eaa179afbbf6428fc`**（2026-12-24）。mihomo 子模块固定于 `d3dadabf36a8bc9b957f3b023e2b41d47cc17cd0`。上游说明保留在 [docs/UPSTREAM_README.md](docs/UPSTREAM_README.md)。

[下载 Vela ARM64 预览版](https://github.com/cos43/Aster/releases/download/v1.1.0-preview/Vela-arm64.apk) · [更新记录](https://github.com/cos43/Aster/releases/tag/v1.1.0-preview)

安装包使用调试签名，不附带节点或订阅。使用自己的配置即可连接。

## 界面与并排安装

首页使用 [Liquid Glass UI](https://liquidglass.onemorethink.dev/) 的 React 组件。连接开关、分流选择器、流量卡片和底栏分别采用 GlassButton、GlassTabs、GlassCard 和 GlassTabBar。组件和 WebGL2 引擎源码在 `ui/vendor`，首页代码在 `ui/home.tsx`。WebView 只加载 APK 内的文件，关闭网络、文件和内容访问。订阅更新、VPN 授权、服务控制和测速仍由 Android 处理。

使用 `./tools/build.sh -Paster.glassPreview=true` 构建可并排安装的调试版 Vela，包名为 `io.github.cos43.aster.glass`。原版与预览版各自保存配置，切换前请先断开另一版本的 VPN。常规构建仍使用原包名。

修改网页代码后，在 `ui` 下执行 `npm ci` 和 `npm run build`，一起提交生成的 `app/src/main/res/raw/aster_glass.html`。只构建 APK 时无需 Node.js。上游组件来自 [官方注册表](https://liquidglass.onemorethink.dev/r/liquid-glass.json)，许可证见 `ui/vendor/LICENSE` 和 `NOTICE`。

## 使用

从 [Releases](https://github.com/cos43/Aster/releases) 下载 ARM64 测试 APK，或本地构建 `dist/Aster-1.0-arm64.apk`。安装后，打开 Vela → 订阅 → 导入自己的 Clash YAML 配置或订阅 → 设为当前配置。首次连接按系统提示授权 VPN。APK 是个人测试用 Debug 构建，包名为 `io.github.cos43.aster`，可与原版 Clash Meta 共存。

首页直接展示代理组和节点，支持切换节点、查看延迟与测速；断开后保留最近的节点列表，并可预选下次连接使用的节点。首页开关即时显示操作状态，服务事件驱动刷新，不再等待原来的两秒轮询。

首页点右上角的组件加号，或长按安卓桌面空白处 → 小组件 → Vela · 连接。默认 4×2，可调整大小；具体尺寸以桌面启动器为准。

- 点右下角的胶囊开关即可连接或断开。连接中滑块显示进度环，连接成功后底色变绿。宽度足够时，右上角会显示本次连接时长。
- 只有右上角下拉箭头打开节点面板。点图标、标题、时长或顶栏空白处均可打开 Vela。规则模式显示第一个代理组的当前节点，实际请求仍按规则选路。
- 节点每行两个，可上下滑动。点组名切换手动代理组，勾号标出当前选择。点节点可立即切换，断开后有缓存时可以预选。面板上的刷新按钮重新读取列表，图层按钮打开订阅管理。
- 速率上方显示本次连接累计下载和上传量。点流量区切换最近 60 秒曲线，较高的组件可同时显示数字与图表。
- 桌面使用 Android RemoteViews，跟随系统深浅色模式。开关和图表切换使用系统布局过渡，具体效果取决于启动器。
- 首页和小组件分别在内存中保留当前窗口的采样。断开、配置切换或采样间隔过长时清空。
- 规则／全局／直连直接修改内核持久覆盖设置，保留其他 DNS、端口等设置。
- 常规连接开关通过私有 BroadcastReceiver 直接控制 VPN 服务，不启动页面、不闪屏；首次授权或没有当前配置时才打开设置页面。
- 组件只展示已有的延迟结果。刷新图标不发起额外测速。
- VPN / 代理服务运行且屏幕亮起时每 2 秒刷新；熄屏时暂停流量刷新。停止、配置改变等事件会主动刷新，系统还会约每 30 分钟兜底更新。

顶栏的双箭头按钮会下载并应用当前 URL 订阅，显示更新结果；节点面板上的圆形刷新只更新列表。全局模式会为默认的 GLOBAL → DIRECT 选择配置代理组。手动测速使用固定探测网址逐项测试；无测速历史显示 `— ms`，实际探测失败才显示超时。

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

已有 Geo 数据文件时复用，若需更新加 `-PrefreshGeoFiles=true`。每次安装包更新后，后台服务进程会解压随包附带的数据。仓库内保留的 GitHub Actions 工作流仅手动触发。发布版本应自行配置 `signing.properties` 与自己的签名，不要使用上游仓库中的示例密钥。

## 实现位置

- `app/.../AsterActivity.kt`、`app/.../WidgetControlActivity.kt`：定制首页、桌面添加入口、首次 VPN 授权。
- `service/.../widget/ConnectionWidget.kt`：原生 RemoteViews 组件、实际状态采集、模式与点击操作。
- `service/.../clash/module/WidgetModule.kt`：复用现有 VPN 服务生命周期更新组件，不额外常驻一个前台服务。
- `service/.../StatusProvider.kt`：首页通过私有 ContentProvider 从后台进程读取同一份组件状态。
- `service/src/test/.../WidgetFormattingTest.kt`：流量打包解码和单位边界测试。

## License

保留上游 [GPL-3.0 LICENSE](LICENSE) 与 [NOTICE](NOTICE)。Vela 的修改同样采用 GPL-3.0。源码中的原始包命名空间保留，以兼容 JNI、Binder 和 Room；安装应用 ID 已独立。
