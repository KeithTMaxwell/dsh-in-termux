# Ubuntu 中使用 ADB 调试本机

本文介绍在 Android 手机上的 Termux / PRoot Ubuntu 中运行 ADB，再通过 Android 无线调试连接同一台手机。连接后，可以从 Ubuntu 安装本仓库的 APK、启动 App 和检查日志，无需另接电脑，也不要求 Android Root 权限。

无线调试配对流程适用于 Android 11 及以上；菜单名称和本机回环连接支持情况可能因系统而异。已验证的安装方式包括 Ubuntu 软件包和将软件包解压到用户目录。本文使用通用路径与交互输入，不记录实际地址、端口、配对码或设备标识。

## 1. 分清三个执行环境

| 环境 | 用途 |
| --- | --- |
| Android 设置 | 开启无线调试，查看配对码、配对端口和连接端口 |
| Termux | 启动已有的 PRoot Ubuntu；其 `pkg` 软件包不能直接当作 Ubuntu 软件包使用 |
| Ubuntu | 安装和运行 Linux 版 `adb`，执行本文其余终端命令 |

`adb shell` 打开的是 Android 系统 shell，不是 Termux 或 Ubuntu。无线调试授予的是 Android 调试权限，不代表获得 Root，也不自动获得其他 App 私有目录的访问权限。

## 2. 在 Ubuntu 中准备 ADB

先检查已有工具，正常可用时直接复用：

```bash
command -v adb
adb version
dpkg --print-architecture
```

ARM64 手机上的 Ubuntu 通常需要 `arm64` 软件包。下载工具时核对体系结构，不能仅根据“Linux”字样选择 x86-64 二进制。

### 方式 A：用 Ubuntu 包管理器安装

推荐有 Ubuntu 管理权限时使用。在 **Ubuntu root 会话**执行；这里的 root 只指 PRoot 内的 Ubuntu 用户：

```bash
apt-get update
apt-get install --no-install-recommends adb
```

安装完成后返回日常使用的 **Ubuntu 普通用户**：

```bash
adb version
```

配对、连接和安装 APK 都在这个普通用户下执行，让 ADB 服务及认证文件保持在同一用户环境中。

### 方式 B：只解压到用户目录

不希望修改 Ubuntu 的系统软件包时，可以下载 `.deb` 并解压到自己的目录。以下依赖列表以 Ubuntu 24.04 为参考，其他发行版需要核对 `apt-cache depends adb` 和缺失的动态库；此方式不会自动安装全部依赖。

在 **Ubuntu 普通用户**中执行：

```bash
(
set -eu
adb_prefix="$HOME/.local/opt/adb"
mkdir -p "$adb_prefix/packages" "$adb_prefix/root"
cd "$adb_prefix/packages"
apt-get download adb android-libbase android-libboringssl \
    android-libcutils android-liblog android-libziparchive libprotobuf32t64
for package in ./*.deb; do
    dpkg-deb -x "$package" "$adb_prefix/root"
done
)
```

如下载返回 404，先在 Ubuntu root 会话更新软件包索引，再返回普通用户重试。不要照抄其他设备缓存中的包版本或下载地址。

创建包装脚本，让 ADB 能找到解压出的 Android 动态库。以下步骤遇到已有同名入口会停止，先检查原入口再决定是否复用：

```bash
(
set -eu
mkdir -p "$HOME/.local/bin"
test ! -e "$HOME/.local/bin/adb"
test ! -L "$HOME/.local/bin/adb"
cat > "$HOME/.local/bin/adb" <<'EOF'
#!/bin/sh
adb_root="$HOME/.local/opt/adb/root"
adb_triplet=$(dpkg-architecture -qDEB_HOST_MULTIARCH 2>/dev/null) || {
    case $(dpkg --print-architecture) in
        arm64) adb_triplet=aarch64-linux-gnu ;;
        amd64) adb_triplet=x86_64-linux-gnu ;;
        *) echo 'Determine the library directory for this architecture first.' >&2; exit 1 ;;
    esac
}
export LD_LIBRARY_PATH="$adb_root/usr/lib/$adb_triplet/android:$adb_root/usr/lib/$adb_triplet${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
exec "$adb_root/usr/bin/adb" "$@"
EOF
chmod 700 "$HOME/.local/bin/adb"
)
export PATH="$HOME/.local/bin:$PATH"
adb version
```

需要在新会话使用此入口时，将 `export PATH="$HOME/.local/bin:$PATH"` 加入所用 shell 的启动配置；已有相同设置时不用重复添加。动态库路径只由包装脚本设置，不要全局修改 `LD_LIBRARY_PATH`。

如果仍提示缺少共享库，可检查：

```bash
adb_triplet=$(dpkg-architecture -qDEB_HOST_MULTIARCH)
LD_LIBRARY_PATH="$HOME/.local/opt/adb/root/usr/lib/$adb_triplet/android:$HOME/.local/opt/adb/root/usr/lib/$adb_triplet" \
    ldd "$HOME/.local/opt/adb/root/usr/bin/adb"
```

没有 `dpkg-architecture` 时，按架构手动设置上面的 `adb_triplet`，例如 ARM64 为 `aarch64-linux-gnu`。根据 `not found` 项查找对应的 Ubuntu 软件包，下载并解压到相同的 `root` 目录，再验证 `adb version`。

## 3. 开启无线调试并配对

在手机上启用开发者选项，连接 Wi-Fi，然后打开「开发者选项 → 无线调试」。按系统提示允许当前网络上的调试。

选择「使用配对码配对设备」，保持配对窗口打开。分屏显示设置与终端可以避免切换后配对窗口被关闭。在 **Ubuntu 普通用户**终端中输入该窗口显示的配对端口：

```bash
ADB_HOST=127.0.0.1
read -r -p '配对窗口中的端口：' ADB_PAIR_PORT
adb pair "$ADB_HOST:$ADB_PAIR_PORT"
```

在 ADB 的交互提示中输入配对码，成功时会出现 `Successfully paired`。不要把配对码作为命令参数写入 shell 历史、脚本或仓库。

这里的 `127.0.0.1` 适用于从手机内的 Ubuntu 连接本机。如果系统不接受回环连接，可将 `ADB_HOST` 改为无线调试页面显示的手机 IP。若 Ubuntu 实际运行在另一台电脑上，应使用手机 IP，并确保网络互通。

## 4. 使用连接端口连接

返回无线调试主页面，查看「IP 地址和端口」。**连接端口与配对窗口中的端口不同**，配对成功不等于已经建立调试连接。

```bash
read -r -p '无线调试主页面中的连接端口：' ADB_CONNECT_PORT
ADB_DEVICE="$ADB_HOST:$ADB_CONNECT_PORT"
adb connect "$ADB_DEVICE"
adb devices -l
adb -s "$ADB_DEVICE" get-state
adb -s "$ADB_DEVICE" shell id
```

确认设备状态为 `device`，并能得到 Android shell 的身份信息。后续明确使用 `-s "$ADB_DEVICE"` 指定目标，避免连接多个设备时操作错误对象。

不需要执行 `adb tcpip 5555`；这里使用的是 Android 自带无线调试的配对和连接流程。无需依赖 mDNS 自动发现，直接指定当前端口即可。

## 5. 安装和检查本仓库的 App

先按[仓库首页](../../README.md#构建与自定义图标)完成编译。在仓库根目录执行：

```bash
adb -s "$ADB_DEVICE" install -r --user 0 build/DeepSeek-Harness.apk
adb -s "$ADB_DEVICE" shell am start -W \
    -n cn.apeiria.dsh.android/.MainActivity
adb -s "$ADB_DEVICE" shell pidof cn.apeiria.dsh.android
adb -s "$ADB_DEVICE" logcat -d -t 1500 -s DshShell:I '*:S'
```

本例安装到 Android 主用户 `0`；使用其他用户或工作资料时，先确认目标用户再调整参数。`-r` 用于保留应用数据更新，但仍要求 APK 与已安装版本签名兼容。出现签名不匹配时，找回原密钥重新签名，不要为了完成安装直接卸载旧 App。

启动命令的 `Status: ok` 表示 Activity 启动成功；本仓库 App 的 `PAGE_READY` 日志表示本机 DSH 页面已加载。安装成功不代表后端已就绪；连接失败时再按[部署指南](README.md)检查 DSH、Termux 桥接和命令权限。

ADB 安装 APK 不会自动授予 Termux 命令权限。首次运行按手机提示授权，或在 App 的应用权限页面检查。仅做连通性检查时，执行上一节的 `get-state` 与 `shell id` 即可，无需启动 App。

## 6. 断线后重新连接

无线调试关闭、网络变化或系统重启后，连接可能断开，连接端口也可能改变。`adb devices -l` 为空只表示当前 ADB 服务没有已连接设备，不代表需要重装 ADB。

先在手机设置中确认无线调试已开启，重新读取主页面中的连接端口，然后执行：

```bash
ADB_HOST=127.0.0.1
read -r -p '当前连接端口：' ADB_CONNECT_PORT
ADB_DEVICE="$ADB_HOST:$ADB_CONNECT_PORT"
adb connect "$ADB_DEVICE"
adb devices -l
```

已配对且授权仍保留时，通常只需重新连接。只有设备已忘记该配对、认证文件变化或明确报告认证失败时，才重新执行配对流程。

## 7. 常见问题

| 现象 | 检查与处理 |
| --- | --- |
| `adb: command not found` | 检查安装位置与当前 `PATH`，新会话是否载入了用户入口 |
| `Exec format error` | 核对 ADB 二进制与 Ubuntu 架构，ARM64 不直接运行 x86-64 工具 |
| `error while loading shared libraries` | 用户目录解压方式需要包装脚本及相应依赖，按第 2 节检查动态库 |
| 配对失败或超时 | 保持配对窗口打开，使用当前配对端口和有效配对码；必要时重新打开窗口 |
| 已配对但设备列表为空 | 使用无线调试主页面中的连接端口执行 `adb connect` |
| `Connection refused` / `device not found` | 检查无线调试开关和当前连接端口；回环连接不可用时尝试设置页面显示的 IP |
| `offline` | 先对目标执行 `adb disconnect "$ADB_DEVICE"`，再按当前端口连接 |
| 认证失败或 `unauthorized` | 检查手机授权状态和运行 ADB 的 Ubuntu 用户；必要时在设置中忘记对应配对后重新配对 |
| ADB 服务版本冲突 | 用 `command -v adb` 和 `adb version` 确认入口；确认没有其他调试任务依赖后，才执行 `adb kill-server`、`adb start-server` 并重连 |
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | 签名不兼容，使用原签名密钥构建，不直接卸载旧 App |

ADB 服务通常使用本机 TCP 5037。多个客户端若连接同一个服务，重启服务会影响其他调试连接。不要把重启 ADB 服务作为每次连接前的固定步骤，也不要通过删除认证密钥来处理普通断线。

## 8. 公开仓库中保留什么

可以提交通用命令、占位参数、依赖说明和不含个人数据的故障结论。不要提交配对码、实际设备地址和标识、个人绝对路径、`~/.android/adbkey`、签名私钥、认证链接或未经检查的日志与截图。ADB 默认在当前用户的 `~/.android/` 下保存认证文件，应留在私有目录。

调试结束后，可执行 `adb disconnect "$ADB_DEVICE"` 断开此连接；它不会删除配对记录。需要撤销信任时，在手机无线调试设置中忘记对应配对设备。

参考：[Android 官方 ADB 文档](https://developer.android.com/tools/adb)，包含无线配对、连接、安装和日志命令。本文的同机回环连接与用户目录解压方式属于本仓库实践，具体设备仍需按上述步骤验证。
