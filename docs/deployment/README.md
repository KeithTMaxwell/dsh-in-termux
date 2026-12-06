# 在 Termux/Ubuntu 中部署 DSH，供手机本机浏览器使用

整理日期：2026-11-15。

本工作流适用于在 Android 的 Termux 中运行 PRoot Ubuntu，再通过手机原生浏览器使用 DeepSeek Harness（DSH）的场景。DSH 直接连接 DeepSeek 官方 API，服务只监听 `127.0.0.1`；日常通过桌面图标启动和停止，不要求 SSH、自动发现、Docker、XFCE 或 VNC。

账号、容器名、共享目录和端口均按目标环境配置，不沿用其他设备的 UID、地址或用户目录。本文及配套脚本不包含 API Key、浏览器启动令牌、聊天记录或设备标识。

电脑协助部署时，建议在 Termux 初始化后尽早建立[可选 SSH 通道](ssh.md)：通过密钥登录与 USB 端口转发直接运行命令、传输脚本、读取输出和退出码。SSH 不是日常使用的前提，也不能替代手机授权、后台策略检查和最终入口验收。已遇到的问题及逐项复验方式见[首次安装排障记录](troubleshooting.md)。

需要在 Ubuntu 中通过无线调试连接这台手机、安装 APK 或查看 App 日志时，参见 [Ubuntu 中使用 ADB 调试本机](adb-in-ubuntu.md)。这不是运行 DSH 的必需步骤。

## 1. 前提与适用范围

准备一部装有 Termux 和浏览器的 Android 手机。计划使用 API 时可提前备好 DeepSeek API Key，安装完成后在 DSH 内填写。以下命令对应本文实测的 proot-distro 5.x。电脑端 ADB、手机端 Termux 的安装入口和自动部署提示见[仓库首页](../../README.md#安装前准备)。已有 Ubuntu 时，复用实际容器名，跳过镜像安装。

使用专用 App 前检查并更新系统实际启用的 Android System WebView。旧 Android 不一定带有足够新的网页 API；Note10 自带 WebView 99 可显示首页，但选择工作区时报 `AbortSignal.any is not a function`。浏览器能打开也不能证明 App 的 WebView 可用。优先通过系统／官方商店更新；商店不兼容时检查安装包的 Android 最低版本、ABI、包名及与现有系统包一致的签名，不卸载系统提供程序强行换包。更新后需重开 App 并复测工作区选择。

在下载大量软件包前，先按[测速选源](sources.md)比较官方与清华源。电脑协助时先只安装 OpenSSH、建立 [SSH 通道](ssh.md)，再在 SSH 的 **Termux** 会话中安装以下依赖；全程手机手动部署可在本机 Termux 操作。授予共享存储访问权限并查看已有容器：

```bash
pkg install proot-distro python
termux-setup-storage
proot-distro list
```

在 **Termux** 中选择日常使用的 Ubuntu 普通用户名。按回车使用默认名 `deepseek-harness`，也可以输入已有普通账号。后续在同一个 Termux 会话中执行，以便启动器沿用这次选择。

```bash
read -r -p 'Ubuntu 普通用户名 [deepseek-harness]：' UBUNTU_USER
UBUNTU_USER=${UBUNTU_USER:-deepseek-harness}
UBUNTU_DISTRO='ubuntu'  # 已有容器时填写 proot-distro list 中的名称
```

仅在新设备上首次安装 Ubuntu 24.04：

```bash
proot-distro install ubuntu:24.04
```

若停在 `Authenticating with registry (anonymous)...`，先检查手机能否访问 Docker Hub；这不代表 Ubuntu 或 DSH 不兼容。手机无法访问而电脑可以下载时，proot-distro 5.10.3 也支持导入官方 rootfs：

1. 在电脑从 [Ubuntu Base 官方目录](https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/)下载 `ubuntu-base-24.04.5-base-arm64.tar.gz` 和同目录的 `SHA256SUMS`，按官方清单核对 SHA-256。此文件只适用于 ARM64。
2. 中断仍在等待网络的安装，运行 `proot-distro list`，确认没有已安装的同名 `ubuntu` 容器。通过 USB 将镜像和清单传入手机；只传基础系统包，不复制其他设备的用户数据。
3. 在 **Termux** 中进入实际接收目录，再次校验并导入：

```bash
(
    set -o pipefail
    grep 'ubuntu-base-24.04.5-base-arm64.tar.gz$' SHA256SUMS | sha256sum -c -
) && proot-distro install --name ubuntu ./ubuntu-base-24.04.5-base-arm64.tar.gz
```

后续仍使用容器名 `ubuntu`。若在取得共享存储权限前传输，需先运行 `termux-setup-storage` 并完成手机授权。

在 **Termux** 运行下面的命令。它通过 Ubuntu root 安装系统依赖、创建或复用选定的普通账号，然后自动返回 Termux。用户名作为参数传入容器。

```bash
proot-distro login --isolated "$UBUNTU_DISTRO" -- /bin/bash -ec '
    name=$1
    if ! id -- "$name" >/dev/null 2>&1; then
        useradd --create-home --shell /bin/bash -- "$name"
    fi
    test "$(id -u -- "$name")" -ne 0
    test "$(getent passwd "$name" | cut -d: -f6)" = "/home/$name"
    id -- "$name"
    apt-get update
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ca-certificates curl
    update-ca-certificates
' setup "$UBUNTU_USER"
```

先完成 CA／curl 最小引导，再按[Ubuntu 选源说明](sources.md#ubuntu-apt)对比同一实际软件包、备份并应用所选源；Ubuntu Base 没有 CA 时不要直接切 HTTPS。选择后在 **Termux** 继续执行：

```bash
proot-distro login --isolated "$UBUNTU_DISTRO" -- /bin/bash -ec '
    apt-get update
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends git python3 procps xz-utils
'
```

`DEBIAN_FRONTEND=noninteractive` 避免新基础系统安装 `tzdata` 时停在时区选择；已有时区沿用原配置。新系统如需设置本地时区，可随后在 Ubuntu root 会话执行 `dpkg-reconfigure tzdata`，中国大陆选择 `Asia` → `Shanghai`。

返回 **Termux** 后检查 `python --version` 和 `proot-distro list`。第 2 节会创建并验证 Documents 映射和非交互启动入口。只在需要桌面快捷方式时安装与 Termux 同源的 Termux:Widget。

已验证的基础组合为 Android 12、ARM64、Ubuntu 24.04.5、proot-distro 5.10.3、Node.js 24.22.3、DSH 0.2.2-rc.1、Termux:Widget 0.15.0。它是兼容性参考，不是其他 Android 版本或处理器的验证结论。当前 DSH 版本要求 Node.js 至少为 24.9.0；升级前重新检查所选发行包的 `engines` 和安装文档。

## 2. 先确定账号、目录和启动入口

以下示例选择：

| 参数 | 示例 | 需要按目标环境确认的内容 |
| --- | --- | --- |
| 容器名 | `ubuntu` | `proot-distro` 中实际安装的名称 |
| Ubuntu 用户 | `deepseek-harness` | 使用第 1 节选定的普通账号 |
| Android 共享目录 | `/storage/emulated/0/Documents/Ubuntu` | Termux 具有读写权限 |
| Ubuntu 工作目录 | 该用户的 `~/Documents/DSH` | 在已映射的 Documents 中单独创建 DSH 子目录 |
| Termux 启动入口 | `~/.local/bin/ubuntu-dsh` | 可改为已有的等价入口 |
| 本机端口 | `3080` | 浏览器入口可改用空闲端口；专用 Android App 固定使用 3080 |

在 **Termux** 中沿用第 1 节的 `UBUNTU_USER` 和 `UBUNTU_DISTRO`。若新开了 Termux 会话，先重新执行第 1 节的用户名选择和容器名设置。新建或复用启动器都需要设置下列路径；复用时填写现有启动器的绝对路径及其绑定的 Android 目录。

```bash
LAUNCHER="$HOME/.local/bin/ubuntu-dsh"
SHARED='/storage/emulated/0/Documents/Ubuntu'
```

确认该用户的主目录确实是 `/home/$UBUNTU_USER`，并检查目标 `~/Documents` 不会因绑定而遮蔽原文件。首次创建入口时执行以下命令；复用已有启动器时跳过此代码块。

```bash
(
set -e
mkdir -p "$HOME/.local/bin" "$SHARED"
test ! -e "$LAUNCHER"
test ! -L "$LAUNCHER"
cat > "$LAUNCHER" <<EOF_ENTRY
#!/data/data/com.termux/files/usr/bin/bash
set -euo pipefail
shared='$SHARED'
if [[ ! -d "\$shared" || ! -r "\$shared" || ! -w "\$shared" || ! -x "\$shared" ]]; then
    echo "Cannot access \$shared; check Termux storage permissions." >&2
    exit 1
fi
exec /data/data/com.termux/files/usr/bin/proot-distro login \\
    --isolated --user '$UBUNTU_USER' \\
    --bind "\$shared:/home/$UBUNTU_USER/Documents" '$UBUNTU_DISTRO' "\$@"
EOF_ENTRY
chmod 700 "$LAUNCHER"
bash -n "$LAUNCHER"
"$LAUNCHER" -- /bin/bash -lc 'id -un; printf "%s\n" "$HOME"; test -w "$HOME/Documents"'
)
```

先验证身份、主目录和映射，再安装 DSH。不要把整个 `/sdcard` 作为默认工作区绑定进去。

DSH 的默认工作目录单独使用 `~/Documents/DSH`，对应上述示例中的 Android `Documents/Ubuntu/DSH`。共享目录绑定仍以 `~/Documents` 为边界；选择 DSH 子目录作为工作区不能替代文件访问权限控制。

在电脑或手机文件管理器中，将仓库的 `docs/deployment` 文件夹整体复制到所选共享目录的 `setup/` 下。按上面的默认绑定，手机上应能看到 `Documents/Ubuntu/setup/deployment/assets/start.mjs`。

在 **Termux** 设置并检查路径：

```bash
GUIDE="$SHARED/setup/deployment"
ls "$GUIDE/assets/setup-termux.sh" "$GUIDE/assets/manager.py"
```

执行 `"$LAUNCHER"` 进入 **Ubuntu 普通用户** 会话，再设置同一目录的 Ubuntu 路径。每次重新进入该 shell 时需重新设置变量：

```bash
GUIDE="$HOME/Documents/setup/deployment"
ls "$GUIDE/assets/start.mjs"
```

## 3. 在 Ubuntu 安装 Node.js 和 DSH

### Node.js

继续在第 2 节打开的 **Ubuntu 普通用户** 会话中执行。已有满足 DSH 要求的 Node.js 时直接复用，不覆盖原来的 `node`、`npm`、`npx`。

缺少合适版本时，可从 [Node.js 官方发行目录](https://nodejs.org/dist/) 下载 Linux 包。ARM64 示例：

```bash
NODE_VERSION='v24.22.3'
NODE_ARCH='arm64'
mkdir -p "$HOME/.cache/dsh-downloads" "$HOME/.local/share/node" "$HOME/.local/bin"
cd "$HOME/.cache/dsh-downloads"
base="https://nodejs.org/dist/$NODE_VERSION"
archive="node-$NODE_VERSION-linux-$NODE_ARCH.tar.xz"
curl -fL --retry 2 -o "$archive" "$base/$archive"
curl -fsSL -o SHASUMS256.txt "$base/SHASUMS256.txt"
grep " $archive\$" SHASUMS256.txt | sha256sum -c -
```

校验通过后再解包、创建新入口：

```bash
(
    set -e
    test ! -e "$HOME/.local/share/node/node-$NODE_VERSION-linux-$NODE_ARCH"
    for executable in node npm npx; do
        test ! -e "$HOME/.local/bin/$executable"
        test ! -L "$HOME/.local/bin/$executable"
    done
    tar -xJf "$archive" -C "$HOME/.local/share/node"
    for executable in node npm npx; do
        ln -s "$HOME/.local/share/node/node-$NODE_VERSION-linux-$NODE_ARCH/bin/$executable" \
            "$HOME/.local/bin/$executable"
    done
)
export PATH="$HOME/.local/bin:$PATH"
node --version
npm --version
```

如已存在任一入口，先检查其指向与版本，避免混用不同 Node 安装。将 `~/.local/bin` 加入普通用户的 shell PATH；已有 PATH 配置时合并。

Linux ARM64 Node 包要在 Ubuntu 中执行，不能直接在 Termux 的 Android 用户空间运行。

### 下载受限时的电脑中转

先分别测试手机能否访问 Node.js、npm 和 GitHub，不把安装文件下载失败等同于 DeepSeek API 不能直连。能直连 npm 时优先在 Ubuntu 正常安装依赖。

- Node.js 压缩包、官方校验清单和同源 Termux:Widget APK 可由电脑下载后经 USB 中转；传入后再校验，包的架构必须匹配 Ubuntu。
- 使用国内镜像下载 Node 包时，仍用官方发行清单核对 SHA-256，不因下载困难跳过校验。
- npm 访问受限时，可按环境选择经核实的镜像并通过单条命令的 `--registry` 指定，避免无关的全局配置变化。`npm pack` 的顶层 tarball 不包含全部依赖，不能把它当作完整离线安装包。
- 不为转运安装包复制其他设备的完整主目录、聊天记录或凭据备份。

### pnpm（插件安装必需）

安装 pnpm／DSH 前，先按 [npm 选源说明](sources.md#npm-registry)检查固定版本和完整性、比较实际包下载，在当前 Ubuntu 会话设置 `NPM_REGISTRY`；未另选时使用 `https://registry.npmjs.org`。仅通过安装命令传入，不改全局 npm 配置。

DSH 的插件管理器会执行 `pnpm view` 和 `pnpm add`；只安装 Node.js、npm 和 DSH，网页仍可能启动，但安装插件会报 `spawn pnpm ENOENT`。在 Ubuntu 普通用户中补齐 pnpm，并确保 DSH 启动环境的 PATH 包含 `~/.local/bin`。

先检查 `command -v pnpm` 和 `pnpm --version`，已有可用版本时复用。以下示例使用已在 Node.js 24.22.3 下验证的固定版本，安装到独立用户目录；入口已存在时先检查，不覆盖：

```bash
(
set -e
test ! -e "$HOME/.local/bin/pnpm"
test ! -L "$HOME/.local/bin/pnpm"
npm install --prefix "$HOME/.local/share/dsh-tools" \
    --no-audit --no-fund --registry="${NPM_REGISTRY:-https://registry.npmjs.org}" \
    pnpm@12.18.0
ln -s "$HOME/.local/share/dsh-tools/node_modules/.bin/pnpm" \
    "$HOME/.local/bin/pnpm"
pnpm --version
)
```

安装后在网页重试插件查询；安装管理器仍找不到命令时，核对服务的 PATH，再通过桌面入口重启 DSH。不要把命令缺失误判为代理或镜像故障。

### DSH

```bash
npm install --prefix "$HOME/.local/share/dsh-install" \
    --no-audit --no-fund --registry="${NPM_REGISTRY:-https://registry.npmjs.org}" \
    @deepseek-ai/dsh@0.2.2-rc.1
```

使用固定版本记录兼容性，后续更新应另做验证。依赖较多，首次安装可能耗时较长；结合 npm 日志判断进度，不因暂时没有终端输出就反复从头安装。

可创建一个新的 CLI 入口；已有同名文件时先比较：

```bash
(
set -e
test ! -e "$HOME/.local/bin/dsh"
test ! -L "$HOME/.local/bin/dsh"
cat > "$HOME/.local/bin/dsh" <<'DSH_ENTRY'
#!/bin/bash
exec "$HOME/.local/bin/node" "$HOME/.local/share/dsh-install/node_modules/@deepseek-ai/dsh/lib/bin.js" "$@"
DSH_ENTRY
chmod 700 "$HOME/.local/bin/dsh"
)
dsh --version
dsh web --help
```

如果复用的是系统 Node 而非 `~/.local/bin/node`，应在这里和 `assets/manager.py` 的执行命令中统一改成已核实的 Node 绝对路径。

### npm 暂缓安装脚本时

部分新版 npm 会提示 `install scripts not yet covered by allowScripts`。先检查具体包和脚本，不要把全局放开所有安装脚本当作固定步骤。

DSH 0.2.2-rc.1 的 `dsh-subprocess-local/scripts/ensure-spawn-helper.mjs` 用于恢复 node-pty 预编译辅助程序的执行位。在核实当前包内容后，执行：

```bash
cd "$HOME/.local/share/dsh-install"
node node_modules/@deepseek-ai/dsh-subprocess-local/scripts/ensure-spawn-helper.mjs
node -e 'console.log("koffi", require("koffi").version); require("node-pty"); console.log("native imports OK")'
```

模块成功导入还不等于子进程功能全部正常，应在配置好模型后测试一次实际终端操作。所选平台没有预编译文件或导入失败时，根据具体日志处理构建依赖，不直接套用其他平台的二进制。

## 4. 配置 DSH 工作环境

沿用 DSH 当前的新对话权限设置。首次使用时，在 DSH 页面中按提示登录 DeepSeek 账号或填写 API Key。

## 5. 安装启动器

### Ubuntu：安装运行入口

```bash
(
set -e
mkdir -p "$HOME/.local/share/dsh-phone"
test ! -e "$HOME/.local/share/dsh-phone/start.mjs"
test ! -L "$HOME/.local/share/dsh-phone/start.mjs"
cp "$GUIDE/assets/start.mjs" "$HOME/.local/share/dsh-phone/start.mjs"
chmod 700 "$HOME/.local/share/dsh-phone"
chmod 600 "$HOME/.local/share/dsh-phone/start.mjs"
)
```

入口使用实际用户的主目录，自动创建并进入 `~/Documents/DSH`；Node 编译缓存位于 `~/.cache/dsh-node-compile`。DSH 通过真正的 CLI 入口启动，不通过 `import bin.js` 绕过入口程序的 main 检查。

### Termux：安装管理器与快捷脚本

退出 Ubuntu，在 **Termux** 中执行；这里的 `GUIDE` 使用 Android 路径：

```bash
bash "$GUIDE/assets/setup-termux.sh" "$LAUNCHER" 3080
```

脚本只面向新部署，遇到已有配置、管理器或同名快捷脚本会停止，不能用它直接覆盖旧部署。已有部署更新时先比较差异，并在停服和保存工作后进行。

生成的私有配置为 `~/.local/share/dsh-phone/config.json`：

```json
{
  "ubuntu_launcher": "/data/data/com.termux/files/home/.local/bin/ubuntu-dsh",
  "port": 3080
}
```

更换账号、容器或共享目录时调整 `ubuntu_launcher` 指向的隔离入口；端口通过此 JSON 修改，管理器与 Ubuntu 运行入口自动使用同一值。启动器固定绑定 `127.0.0.1`。

```bash
~/.local/bin/dsh-phone run
~/.local/bin/dsh-phone status
~/.local/bin/dsh-phone stop
```

首次前台启动成功后再添加桌面图标。管理器会：

- 用文件锁避免重复启动，已运行时再次点击会打开现有服务。
- 从正常 Termux / Widget 会话启动 PRoot，并保留该会话管理服务生命周期。
- 从私有日志提取带认证信息的启动链接，再交给 Android 浏览器，不把它打印到日常提示中。
- 运行期间持有 Termux wake lock；正常停止时关闭所属进程组并释放 wake lock。

服务不是 systemd 服务，也未配置无人值守开机自启。手机重启后点击启动图标。不要把从 ADB `run-as` 临时启动的后台进程当作正式运行方式。

私有状态与日志位于 Termux 的 `~/.local/state/dsh-phone/`；其中 `entry-url` 和 `server.log` 可能含浏览器访问凭据，权限为 600，不上传原始内容。

## 6. 手机浏览器与桌面入口

1. 从与 Termux 同源的 [Termux:Widget 官方发行页](https://github.com/termux/termux-widget/releases)安装插件。
2. 使用 Widget 的快捷方式创建界面，将 `DeepSeek Harness` 和 `停止 DSH` 固定到主屏幕。
3. 如果 Android 拦截图标拉起 Termux，根据实际提示为 Termux 允许“显示在其他应用上层”。这是前台拉起所需的独立权限，存储权限不能代替它。
4. 点击 `DeepSeek Harness`，等待服务就绪后自动打开浏览器。冷启动可能需要一至两分钟，已有服务时应直接打开。
5. 浏览器正常显示 DSH 页面后即完成安装。首次使用时，由用户在 DSH 内按提示登录 DeepSeek 账号或配置 API Key，再选择工作区。
6. 结束使用可点击 `停止 DSH`。正常浏览器关闭不等于后端已经退出。

不要只固定一个永不更新的带令牌 URL：服务重启会生成新的启动令牌。主入口应运行管理器来取得当前链接，不手工长期保存旧令牌。

部分新 Android 版本会对旧目标版本或可调试的 Widget 插件显示 Play Protect、应用兼容性或 16 KB 对齐提示。先核实官方来源、签名兼容性与当前平台；由设备所有者决定是否继续该插件的单次安装，不关闭 Play Protect 总开关。安装成功后仍需实测图标执行和原生终端，不能把确认提示当作兼容性验证。

### 设置新对话的默认权限

从所选工作区旁的「＋」新建对话，在输入框的权限菜单中查看当前设置。发送“请用终端执行 `pwd` 并返回输出”，按页面提示处理命令审批，确认输出指向所选工作区。

如果 PRoot 中的命令沙箱无法运行，先记录具体报错。如需使用「完全权限」，可在「设置 → 通用设置 → 权限」中选择。此模式允许命令读写 Ubuntu 普通用户可访问的文件，包括已映射的 Android 共享目录。修改默认权限后，用新对话复验。

### 可选：自定义 Widget 图标

可以选用自己的 PNG，也可以使用[仓库随附的图标](../../app/src/main/res/drawable/ic_launcher.png)。将所选图片传到手机，在 Termux 中创建 `~/.shortcuts/icons/`，将图片以 `DeepSeek Harness.png` 为名放入其中。文件名需与 `~/.shortcuts/DeepSeek Harness` 的脚本名对应。先放图标，再创建快捷方式；若桌面仍显示旧图标，可用 Widget 重新创建快捷方式。

### 可选：使用专用 Android App 作为入口

仓库中的 [DeepSeek Harness Android](../../README.md) 提供独立 WebView 入口：后端可用时直接进入，仅在连接失败后通过 Termux 启动后端；认证失效只读取当前认证链接，不重启服务。安装、权限范围、构建和热／冷启动验收见该项目说明。

配套管理器增加了 `serve` 子命令，仅启动后端而不打开系统浏览器；原有 `run`、`open` 和 Widget 入口行为保留。专用 App 需要额外的 Termux 命令权限，属于可选配置，不作为纯浏览器部署的前置条件。

## 7. 按需处理浏览器认证跳转

特定浏览器从 Android 外部入口首次进入时，可能出现：启动链接有效、Cookie 已写入，但自动重定向后的页面仍提示 `dsh web authentication required`；从浏览器内部重新进入同一链接却正常。

在 DSH 0.2.2-rc.1 与三星浏览器的组合上观察到过此现象。配套修复仅把**有效浏览器启动令牌**分支的立即 303 重定向，改为一个禁止缓存的 HTML 过渡页，再从页面内跳回 `./`。它保留 `SameSite=Strict`、HttpOnly、令牌和签名 Cookie 检查，不通过放开匿名访问解决问题。

只在重现该问题时处理。在 **Ubuntu 普通用户** 中先检查：

```bash
python3 "$GUIDE/assets/patch-browser.py"
```

确认目标版本、代码结构匹配并保存当前工作后，停止 DSH，再执行：

```bash
python3 "$GUIDE/assets/patch-browser.py" --apply
```

重新启动，从桌面图标验证首次进入。脚本默认只检查；`--apply` 才修改已安装模块。它只接受 0.2.2-rc.1，遇到其他版本或意外代码拒绝修改；重复执行不会重复打补丁。

这属于本地发行包兼容修复，重装或升级 npm 包会覆盖它。不要对新版强行套用，也不要把删除所有浏览器 Cookie、关闭认证或改为监听全部网卡作为固定解决办法。

## 8. 后台与锁屏验收

### 先看 Termux 的现有电池设置

通过 Android 应用设置检查 Termux 是否允许后台运行、是否被限制电池使用。若系统已有电池优化豁免，不重复放宽设置。三星等系统还可能有厂商自己的休眠应用设置，需结合实际行为判断。

有 ADB 时可辅助检查，下面是只读命令：

```bash
adb -s <USB_SERIAL> shell dumpsys deviceidle whitelist
adb -s <USB_SERIAL> shell am get-standby-bucket com.termux
adb -s <USB_SERIAL> shell cmd appops get com.termux RUN_ANY_IN_BACKGROUND
adb -s <USB_SERIAL> shell dumpsys power
```

按需要只调整 Termux 对应应用的电池设置。wake lock 在服务运行时可能增加耗电；保留明确的停止入口。不要把关闭 Android 全局 phantom-process 监控作为每台设备的默认步骤。

OnePlus PLC110 / Android 16 的首次部署中，Termux 默认的「智能优化后台运行」会冻结 App 冷启动所创建的 PRoot 进程：管理器和 Node 仍在，HTTP 端口未就绪，PRoot 的 `/proc/<pid>/wchan` 为 `do_freezer_trap`。经设备所有者授权，在「Termux 应用详情 → 耗电管理」改为「完全允许后台行为」后，重新停止并冷启动，约 16 秒完成认证和页面加载。该设置可能增加耗电；仅在复现受限时调整 Termux，不把所有应用或全局后台限制一并放开。详见[首次安装排障指南](troubleshooting.md)。

### 长时锁屏测试方法

1. 保存当前工作，确认无人需要马上使用手机；记录测试开始时间、服务 PID、正常访问结果和供电状态。
2. 锁屏，连续保持 30 分钟或实际需要的更长时间。不要中途亮屏验证后仍声称是连续锁屏。
3. 间隔检查本机 HTTP 响应、进程是否变化，以及手机是否仍处于锁屏状态，避免发送项目文件或新的模型请求。
4. 未带凭据请求根地址返回 **401** 可以证明 HTTP 服务仍在响应且认证生效，不能证明已登录、模型可用或聊天请求成功。
5. 最后解锁，实际点击桌面图标，确认页面认证和工作区恢复；已配置模型时可再验证固定文本对话。若系统已结束服务，确认入口能重新启动。
6. 分别记录 USB 供电、真实电池供电的条件。一次短时或接电测试不能代替整夜离电保活结论。

USB 接电会影响省电策略。需要模拟离电时，ADB 的 `dumpsys battery unplug` 只是临时冻结并覆盖 Android 电池状态，并不是真正拔线；必须明确记录这一条件，并在正常结束、取消或异常退出时执行 `dumpsys battery reset`。不要让测试覆盖状态留在日常使用中；需要用户用手机时先取消并恢复。

本流程提取自已有真实部署中的网页对话、映射目录选择、重复点击复用服务、启停及短时息屏验证；本目录的参数化启动脚本也已在 Android 17、ARM64、Ubuntu 24.04.5 与 Chrome 的组合中完成安装和网页对话验证。**长时锁屏、整夜离电保活必须在目标设备上另行完成，不能继承短时测试的结论**。其他平台与新版本仍需按验收清单复现。

## 9. 完整验收清单

安装以本机服务启动、浏览器能打开 DSH 页面为通过条件。模型对话及实际命令执行可在用户完成账号或 API Key 配置后验证。

| 项目 | 通过标准 |
| --- | --- |
| 运行账号 | Ubuntu 普通用户，工作目录为该用户的 `~/Documents/DSH` |
| 新对话权限 | 新建对话后权限设置符合预期，按当前设置处理审批，终端执行 `pwd` 返回工作区路径 |
| 本机监听 | 启动参数绑定 `127.0.0.1`；服务就绪后从其他设备访问手机局域网 IP 的端口不可达 |
| 模型 | DSH 直接使用 DeepSeek；清除代理变量后固定文本对话成功 |
| 映射 | Web UI 选中的 DSH 子目录与指定 Android 共享目录下的 DSH 子目录一致；有明确授权后另验文件读写 |
| 启动 | 从桌面图标进入，无需手工输入命令或复制令牌 |
| 认证 | 新服务进程、首次浏览器进入都能完成认证；不依赖上一个进程的旧令牌 |
| 重复点击 | 打开现有服务，未创建第二个后端 |
| 停止与重启 | 无活动工作时停止，确认相关进程退出，再从图标重新启动 |
| 凭据 | API Key、认证链接和原始日志未进入共享目录或仓库 |
| 锁屏 | 记录实际时长、供电条件、PID、HTTP 与解锁后真实使用结果 |
| 设置恢复 | 临时息屏时间、电池模拟和 ADB 转发已恢复或移除 |

## 10. 维护与常见问题

| 现象 | 检查方向 |
| --- | --- |
| 点图标没有拉起 Termux | 核对 Widget 签名来源、脚本执行位、Termux 前台拉起权限和日志 |
| 显示 `正在启动` 很久 | 首次 Node 模块加载和 PRoot 开销可能较大；检查私有日志、进程和是否端口冲突 |
| Node / DSH 立即退出 | 检查在 Ubuntu 中执行、Node 版本、Linux 架构、真实 CLI 入口和原生模块 |
| `Permission denied` / 子进程失败 | 检查 node-pty 的 spawn-helper 执行位，做真实 PTY 验证 |
| 认证跳转后仍未登录 | 先验证当前启动链接，再判断是否属于第 7 节的浏览器兼容问题 |
| 401 / 403 | 区分 DSH 本机认证失败与 DeepSeek 远端请求失败，不因本机 401 就更换 API Key |
| 手机换网络后打不开 | 本机入口不应依赖 Wi-Fi IP；检查是否误保存了局域网地址或旧令牌 |
| 锁屏后失效 | 区分进程被杀、冻结和网络不可达，再调整 Termux 电池设置并重新计时测试 |
| 更新后复发 | 核对包版本、原生模块与本地认证修复；完整重做入口和锁屏验收 |

升级前保存工作并停止服务，检查差异，不覆盖其他用户修改。备份需要包含 DSH 用户数据及必要的私有配置，但不能把备份中的密钥、Cookie 或聊天记录提交到仓库。

参考：[DSH 官方项目](https://github.com/deepseek-ai/deepseek-harness)、[Web 界面说明](https://github.com/deepseek-ai/deepseek-harness/blob/master/packages/bundle/web-app/README.md)、[模型配置](https://github.com/deepseek-ai/deepseek-harness/blob/master/docs/user/guide/providers.md)、[Termux:Widget](https://github.com/termux/termux-widget)。线上文档可能对应新版，排障时优先核对已安装版本附带的 README、源码与 CLI 帮助。
