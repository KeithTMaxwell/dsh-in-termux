# 首次安装问题与复现方法

依据 2026-11-15 的 OnePlus PLC110 / Android 16 首次部署和 Note10 / Android 12 清空重装整理。以下复验应在没有活动任务时进行，保留已有环境，不为复现故障清理配置或恢复已修好的后台限制。

| 现象／触发条件 | 定位与处理 | 复验标准 |
| --- | --- | --- |
| App 首页正常，但添加工作区报 `AbortSignal.any is not a function` | Note10 实际提供程序是 WebView 99，缺少所需 API。先更新系统实际启用的 WebView，再重开 App；Google Play 本机提示不兼容时，应核对备用更新包的 SDK、ABI 和 Google 签名，不以安装了浏览器代替更新 WebView。 | `dumpsys webviewupdate` 确认实际版本变化，并在 App 内重新打开目录选择、选定工作区；只看到 `PAGE_READY` 不足以验收。 |
| 下载页写 Android 10+，实际 APK 却要求 Android 12L | 本次默认 WebView 157.0.8103.50 包的 `aapt dump badging` 显示 `sdkVersion:'32'`，Note10 为 API 31，故未安装。网页说明不能替代 APK manifest；精确选择兼容变体并重验签名。 | 更新包最低 API 不高于手机，包含受支持 ABI，签名与现有系统包一致；不能改 manifest 或绕过安装校验强装。 |
| 已开 USB 调试，但 `adb devices -l` 没有 USB 设备 | 本次连 macOS USB 设备树也看不到手机，尚未进入 ADB 授权阶段。解锁手机、使用数据线直连、重新插拔；按提示允许 Mac 配件连接和手机 USB 调试，检查文件传输模式。离线无线记录不能代替 USB 已连接。 | 目标出现 `device` 状态和 USB transport，再执行安装；不要只看充电图标。 |
| 一加安装器没有立即完成 `adb install` | 本次 Termux 和 App 都进入「安装增强防护」。核实来源和签名后，在手机按提示进行单次深度扫描、继续安装确认。 | ADB 报告 `Success`，应用可以启动；不关闭全局安装防护。 |
| Termux 自动选源显示 `ok`，实际软件包下载很慢 | 后续 Note10 重装中自动选择了海外慢源。按[选源流程](sources.md)比较官方与清华的实际下载，私有备份后调整 termux-main；先只安装 OpenSSH，SSH 成功后再下载 Python／PRoot 等大依赖。 | 两轮下载均成功，包校验值或后续 APT 签名验证通过；不以一次 `HEAD` 成功判断吞吐。 |
| Ubuntu 安装停在 `Authenticating with registry (anonymous)...` | 分别检查手机和电脑的 Docker Hub 连接。此机直连超时，电脑正常；中断等待，确认无同名容器后，改用官方 Ubuntu Base ARM64 包，经官方 SHA-256 校验后 USB 中转、本地导入。步骤见[主指南](README.md#1-前提与适用范围)。 | `proot-distro list` 出现实际容器，能够登录、创建／复用普通账号；不是仅确认压缩包传输成功。 |
| `apt-get install -y` 等待 `Geographic area` 或 `Time zone` | Ubuntu Base 初次安装 `tzdata` 会要求交互，本次选择 Asia → Shanghai。自动安装在该条命令前加 `DEBIAN_FRONTEND=noninteractive`；需本地时区时随后用 `dpkg-reconfigure tzdata`。 | 安装返回，`python3`、`curl` 等命令可用；时区符合本机选择。 |
| 新 Ubuntu 切到 HTTPS 源后报 `Certificate verification failed` | Ubuntu Base 可能还没有 CA。先通过原始、仍验证 GPG 签名的 APT 源安装 ca-certificates／curl，更新证书后再切 HTTPS；不要关闭证书或签名校验。 | `apt-get update` 无证书错误，HTTPS 请求可完成；不能只验证 Termux 的 curl，因为其证书环境不同。 |
| 镜像一次很快，另一次 DNS 超时 | Note10 的清华源在 Termux 初测较快，但 Ubuntu 内复测有一次解析超时。保留两轮完整记录，按失败排除规则回退到可用官方源。 | 推荐结果只来自达到成功条件的源，版本可用、内容完整；换网络后重新测速。 |
| 引导测速两个候选都返回 404 | 查仓库 `Release` 中实际存在的索引路径。本次 Termux 提供 `Packages.bz2`／`Packages.gz`，没有 `Packages.xz`。比较脚本会拒绝从全部失败的候选中推荐。 | 修正路径后两轮完整下载；更新源后继续验证 APT 签名。 |
| npm 安装长时间没有新的终端输出 | 本次 DSH 增加 654 个包，耗时约 9 分钟；私有 npm 日志中的成功请求持续增长，包含解包耗时。查看本次日志、进程和空间，不重复从头安装。 | npm 正常退出，`dsh --version` 为选定版本，原生模块导入和真实 PTY 测试通过。 |
| npm 提示安装脚本尚未批准 | 本次按指南检查并执行固定版本的 `ensure-spawn-helper.mjs`，没有全局批准全部安装脚本。详见[原生依赖处理](README.md#npm-暂缓安装脚本时)。 | Koffi、node-pty 可导入，Bash PTY 能运行命令并正常退出；导入成功本身不足以证明终端可用。 |
| 新安装却已经存在 `cordis.patch.yml` | 本次运行 CLI 帮助后已生成带注释的 `[]`。先读取并私有备份，再按 `id` 合并 permission 条目，保留注释和其他配置；不要因“新装”就覆盖文件。 | 只有一个 permission 条目，默认值正确，新对话菜单与授权选择一致。 |
| 桥接第二次安装又改写配置、增加备份 | 原正则的 `\s*` 跨行匹配了前面的空行。已改为 `[ \t]*`，只匹配行内空白。 | 重复安装前后 `termux.properties` 的 SHA-256、备份数量均不变；本地安装器回归测试通过。 |
| App 一直启动中，但管理器和 Node 都存在 | 本次 OnePlus 的「智能优化后台运行」冻结 PRoot，HTTP 未就绪，`wchan` 为 `do_freezer_trap`。先检查日志和进程状态；经用户授权，仅将 Termux 改为「完全允许后台行为」，让旧任务恢复并正常停止，再冷启动。 | 此机调整后约 16 秒出现 `BACKEND_START_REQUESTED` → `AUTH_HANDOFF_RECEIVED` → `PAGE_READY`，App 保持前台。不能以进程存在判定成功，也不能据此声称长时保活通过。 |
| 通过 ADB 输入 `~/.local/bin/...` 变成 `//.local/bin/...` | 本次 Android shell 在输入注入前展开了开头的 `~`。这是输入通道问题；手动 Termux 的正常 `~` 不受影响。自动化优先改用 [SSH](ssh.md)，确需 ADB 注入时使用核实过的 Termux 绝对路径并检查引用。 | 命令在 Termux 环境执行，路径正确、退出码可读；不把 `adb shell` 当成 Termux shell。 |
| ADB `run-as` 能读状态，却报告 DSH 未运行或不能停止 | Note10 / Android 12 实测中，`run-as` 可读进程命令行，但 Python 的 `os.kill(pid, 0)` 返回 `PermissionError(13)`，管理器按无效状态处理。通过 SSH 的 Termux 环境或原生 Termux 执行管理器；必要时用 Termux 自带 Ctrl 键正常中断前台服务。 | 用真实 Termux 操作后状态归空、HTTP 不再响应。不能仅凭 `run-as` 的状态结果判断进程消失；不需要为此修改管理器进程校验。 |

## 不靠截图检查安装进度

建议先按 [SSH 通道指南](ssh.md)建立 Termux 连接，再执行以下检查。默认只读取状态，不打印完整配置、认证链接或服务日志：

```bash
# Termux 中
python --version
proot-distro list
~/.local/bin/dsh-phone status

# 进入 Ubuntu 普通用户后
id -un
printf '%s\n' "$HOME"
node --version
npm --version
pnpm --version
dsh --version
```

npm 安装进度日志通常在 Ubuntu 用户的 `~/.npm/_logs/`。先列文件，再对照本次安装时间读取对应日志末尾，核对退出状态；不要误把上一次安装日志当成本次进度。DSH 的 `entry-url` 和 `server.log` 可能包含访问凭据，排障输出应去除令牌、Cookie、Authorization 和 API Key。

## 启停复验顺序

1. 从原生 Termux 执行 `dsh-phone run`，确认手机浏览器认证后显示页面；未经认证的本机 HTTP 返回 401 只证明服务响应且认证存在。
2. 打开 App，记录首次认证链路和管理器 PID；再从桌面返回，确认 `BACKEND_READY_NO_START` 且 PID 不变。
3. 无活动任务时通过管理器正常停止，确认端口不可用、旧状态已清理；再打开 App，确认只请求一次启动，并最终显示页面。
4. 后端独立重启后返回 App，按实际日志区分“Cookie 仍有效，直接复用”和“需要重新认证”；本次重启后 Cookie 仍有效，不能声称已验收 Cookie 失效场景。
5. 停止临时 SSH 监听，移除本次 ADB 转发，再用手机日常入口复验。记录是否接 USB、是否锁屏及实际时长；模型对话和长时保活另行验收。
