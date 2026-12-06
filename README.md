# 在 Android 的 Termux + Ubuntu 中部署 DeepSeek Harness

本项目提供部署指南和启停脚本，让 DeepSeek Harness（DSH）在手机的 Termux / PRoot Ubuntu 中运行。服务仅监听本机。部署完成后，在手机浏览器中打开 DSH 即可配置模型并开始对话。项目另附一个可选的 Android WebView 客户端。

## 安装前准备

| 在哪里 | 准备什么 | 用来做什么 |
| --- | --- | --- |
| 电脑 | 本仓库、Android SDK Platform-Tools 中的 `adb` | 通过 USB 或无线调试连接手机、传输部署文件；选用专用 App 时还可以安装 APK。[下载 Platform-Tools](https://developer.android.com/tools/releases/platform-tools) |
| Android 手机 | Termux、手机浏览器 | 在 Termux 中安装和启动 Ubuntu，在浏览器里打开 DSH。[Termux 安装说明](https://github.com/termux/termux-app#installation) |
| 手机的 Termux | `proot-distro`、`python` | 安装 Ubuntu 24.04，运行本仓库的启停管理器。 |
| Termux 内的 Ubuntu | 普通用户、Node.js、npm 和 DSH | 运行 DSH 并连接模型。需要安装 DSH 插件时再准备 pnpm。 |

如计划使用 DeepSeek API，可提前准备好 API Key，首次使用时在 DSH 内填写。也可以在 DSH 内按提示登录 DeepSeek 账号。

**建议在电脑上用已配置好的 DSH、Codex 等有终端执行能力的工具协助部署。** 用 USB 连接时，在手机上启用 USB 调试并确认授权，在电脑运行 `adb devices -l`，确认目标手机状态为 `device`。如果全程在手机手动操作，也可以用文件管理器复制部署文件，直接从下方步骤开始。

电脑协助时，建议先配置[可选的 Termux SSH 通道](docs/deployment/ssh.md)，通过密钥登录和 USB 转发直接执行安装命令、查看退出码与日志，减少终端截屏识图。系统授权和最终手机页面仍需在设备上确认。[本次首次安装的问题与复验方法](docs/deployment/troubleshooting.md)可供排障参考。

全新部署先[比较下载源](docs/deployment/sources.md)：Termux 官方与清华测速后只安装 OpenSSH，建立 SSH 后再装大依赖；Ubuntu 和 npm 也分别比较实际下载、确认签名或完整性后选源。

在电脑上用工具打开本仓库，可直接发送下面这段话：

> 请阅读 README.md 和 docs/deployment/README.md，按指南在我的 Android 手机上部署 DSH。先确认 ADB 连接到目标手机，检查已有的 Termux、Ubuntu 和普通用户，复用现有环境。全新部署先按 docs/deployment/sources.md 比较 Termux 官方与清华下载速度并选源，再只安装 OpenSSH；按 docs/deployment/ssh.md 配置密钥登录的 SSH 通道后，再下载大量依赖，Ubuntu 和 npm 也分别测速、检查版本和完整性后选源。优先通过 SSH 执行安装和读取日志；系统授权及页面验收仍在手机完成。询问我希望使用的 Ubuntu 普通用户名，未指定时使用 deepseek-harness。自动完成你能执行的文件传输、安装和检查。需要我在手机上授权，或在 Termux 中运行你无法直接执行的命令时，请告诉我在哪个终端操作，等我完成后继续。沿用 DSH 当前的新对话权限设置。然后从手机日常入口启动服务，确认手机浏览器能打开 DSH 页面即完成安装。结束临时 SSH 和 ADB 转发，并提醒我首次使用时可在 DSH 内登录 DeepSeek 账号或填写准备好的 API Key。

`adb shell` 进入的是 Android 系统 shell。指南中标为 **Termux** 的命令应通过可用的 Termux 会话执行，再从该会话进入 **Ubuntu**。

也可以在手机自己的 PRoot Ubuntu 中配置 ADB，通过无线调试连接本机，完成 APK 安装和日志检查，无需另接电脑。安装、配对、重连和常见问题见 [Ubuntu 中使用 ADB 调试本机](docs/deployment/adb-in-ubuntu.md)。

## 从部署到第一次对话

1. **准备手机环境。** 在 Termux 安装 PRoot Ubuntu，创建普通用户，并把选定的 Android Documents 目录映射到 Ubuntu。新手机可从[部署指南第 1 节](docs/deployment/README.md#1-前提与适用范围)开始。
2. **在 Ubuntu 安装 DSH。** 按[完整部署指南](docs/deployment/README.md)第 2–5 节复制配套脚本、安装 Node.js 和 DSH，再回到 Termux 安装管理器。默认端口为 `3080`，计划使用专用 App 时请保留此端口。
3. **从 Termux 打开浏览器。** 执行下面的 `run` 命令，保持该会话运行。浏览器会自动打开当前认证链接。页面正常显示即完成安装。

```bash
~/.local/bin/dsh-phone run
```

4. **安装后开始使用。** 在 DSH 内按提示配置账号或 API Key，选择 `~/Documents/DSH` 工作区。从工作区名称旁的「＋」新建对话，发送“请用终端执行 `pwd` 并返回输出”，按当前权限设置处理审批，确认输出所选工作区路径。[权限设置说明](docs/deployment/README.md#设置新对话的默认权限)

日常可在另一个 Termux 会话执行 `~/.local/bin/dsh-phone status` 查看状态，或执行 `~/.local/bin/dsh-phone stop` 停止服务。需要桌面快捷方式时，按部署指南第 6 节配置 Termux:Widget。锁屏测试和故障排查见第 8–10 节。

## 可选入口：专用 Android App

这个非官方客户端使用系统 WebView，连接同一个 DSH 后端。只使用浏览器时，到上一步即可。

### 启动与认证

- 地址固定为 `http://127.0.0.1:3080/`，后端仍仅监听本机。前置部署见 [Termux Ubuntu 部署 DSH](docs/deployment/README.md)。
- 每次打开或从后台返回，先用当前 WebView Cookie 检查后端。已认证且后端可用时直接显示，不调用 Termux。
- 后端返回认证要求时，只通过 Termux 读取当前认证链接，不执行启动、停止或重启。
- 连接失败经过第二次确认后，才通过 Termux `RUN_COMMAND` 启动 `manager.py serve`；文件锁保证已有管理器不会重复启动。若旧管理器正在退出，会等待释放锁后再启动。随后等就绪并在 App 内完成认证，不跳到浏览器。
- 启动、认证和重试期间显示进度提示。“重试”和“打开 Termux”按钮仅在等待超时或连接失败时出现。超时不会终止已有管理器或其他 Termux 进程。
- 关闭 App 保留后端运行。原桌面浏览器入口和“停止 DSH”仍可使用。
- WebView 的 Cookie、皮肤选项等浏览器数据独立于 Chrome；同一后端的会话、工作目录和模型配置保持共用。DeepSea 的服务端选择生效后，App 也能加载该皮肤。

### 返回与退出

在设置页或插件页按系统返回键可回到对话页。在对话页第一次按返回键，屏幕底部会提示“再按一次返回退出”。两秒内再按一次，App 退到后台，Termux 中的 DSH 服务继续运行。超过两秒再按，会重新显示提示。

S24 Ultra 已实测从设置页返回原对话、首次返回显示提示，以及两秒内再次返回后回到三星桌面。

### 全屏与终端输入

专用 App 默认隐藏顶部状态栏，保留底部系统导航。从屏幕顶边向下滑动可以临时查看状态栏。

在 DSH 终端输入命令时，App 会请求输入法关闭联想、自动纠错和自动大写。这项设置只在终端命令行获得焦点时生效。软键盘弹出后，上方会显示两行快捷键，右侧四个方向键按倒 T 形排列：

```text
Esc   Tab   Home   End         ↑
Ctrl   /     |      -     ←    ↓    →
```

点一次 `Ctrl` 再按字母即可输入组合键，例如用 `Ctrl+C` 中断当前命令。`Tab` 用于补全，`Home` 和 `End` 可在 Bash 中移到行首和行尾。管道符 `|` 和参数前缀 `-` 均为半角字符。

### 构建与自定义图标

默认启动图标由 GPT Image 绘制。你可以修改或替换[图标 PNG](app/src/main/res/drawable/ic_launcher.png)。准备一张正方形 PNG，保留文件名 `ic_launcher.png`，再重新构建 APK，即可使用自己的图标。更新已安装的 App 时沿用原签名。Widget 的快捷方式图标可以单独更换，见部署指南第 6 节。

需要 JDK 17+、Android SDK Platform 36、Build Tools 36.0.0。没有第三方 Java 库、Gradle 或 npm 构建依赖。工具路径由环境变量传入，脚本不安装或切换全局 Java。

```bash
export JAVA_HOME=/absolute/path/to/jdk/Contents/Home
export ANDROID_JAR=/absolute/path/to/sdk/platforms/android-36/android.jar
export ANDROID_BUILD_TOOLS=/absolute/path/to/sdk/build-tools/36.0.0
bash build.sh
```

输出 `build/DeepSeek-Harness.apk`。首次构建生成 `signing/local-test.jks`，后续复用该签名以便保留应用数据更新。此文件和构建目录已忽略，不提交私钥。默认签名是本地测试用途，口令 `android`；不能作为公开发行的签名配置。以后更新保留此密钥，勿临时生成不同密钥覆盖。

在仓库根目录用现有 Python 3 环境运行桥接测试：

```bash
python -m unittest discover -s tests -v
```

### 安装桥接和 APK

1. 先完成既有 DSH 部署，确认 `~/.local/share/dsh-phone/manager.py` 和 `config.json` 可用，端口为 3080。
2. 把 `termux/` 中两个 Python 文件传到 Termux 私有临时目录，在 **Termux 而非 Ubuntu** 执行 `python /absolute/path/install-bridge.py`。安装器只为已识别的管理器增加 `serve` 模式，新增私有 `app-bridge.py`，并启用 `~/.termux/termux.properties` 中的 `allow-external-apps = true`。变更前保留私有备份，遇到未知版本或不同的同名桥接文件会停止。
3. 执行 `termux-reload-settings`。安装 APK：`adb -s DEVICE install --user 0 /absolute/path/DeepSeek-Harness.apk`。
4. 首次打开时，允许“在 Termux 环境中运行命令”。也可到此 App 的应用权限页授予。该权限属于 Termux 提供的命令执行权限，权限本身并不只限于某个脚本；本 App 代码只调用固定管理器和读取认证的脚本。
5. Termux 现有共享存储权限、Ubuntu Documents 绑定、DeepSeek 配置沿用原部署。App 不请求共享存储管理权限，选择附件走 Android 文件选择器。

启动器中选择真正的 App 图标。若还保留之前的 Termux:Widget 浏览器快捷方式，两者名称可能相同；Widget 入口通常带 Termux 小角标，App 图标没有该角标。无需删除旧入口即可测试 App。

`app-bridge.py` 的 stdout 是认证链接，只能交给 App 的私有 PendingIntent 回调，不要保存到共享目录、日志或截图。App 无导出的命令入口、JavaScript 原生命令桥，也不接受外部提供的 URL 或脚本。页面内的外部网页链接经确认后交给系统浏览器。

### App 验收

- 热启动：记下 DSH 管理器 PID，多次打开 App；PID 保持相同，日志应为 `BACKEND_READY_NO_START`。首次认证可出现 `BACKEND_ALIVE_AUTH_ONLY`，不能出现启动请求。
- 冷启动：在无任务运行时停止 DSH，再打开 App；应出现一次 `BACKEND_START_REQUESTED`，随后自动进入本机网页，Termux 不抢占前台。
- 后端重启后旧 Cookie 失效：App 只重新认证；已有正常后端 PID 不变。
- 检查 DeepSea 角色图、输入框、软键盘和返回行为；关闭 App 后，原后端继续可用。
- 不把短暂切后台或上述启动测试当作长时间锁屏保活通过。Termux 被系统回收后能否恢复，需要在相应手机上单独验证；本 App 不提供绕过 Android 后台策略的保证。

语音、摄像头、下载管理、第三方登录和完整浏览器多窗口不在首版验收范围。App 没有申请麦克风或摄像头权限。

本仓库的部署脚本和 Android 客户端采用 [MIT 许可证](LICENSE)。请按部署指南单独安装 DeepSeek Harness。

实现依据：[Android WebView](https://developer.android.com/develop/ui/views/layout/webapps/webview)、[Termux RUN_COMMAND](https://github.com/termux/termux-app/wiki/RUN_COMMAND-Intent)。
