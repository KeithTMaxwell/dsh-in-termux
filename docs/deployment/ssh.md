# 可选：用 SSH 操作 Termux

电脑协助部署时，建议在 Termux 完成首次初始化后尽早建立 SSH 通道。安装依赖、执行脚本、检查退出码和读取安装日志优先通过 SSH；系统授权、安装确认、电池设置和浏览器／App 的可见行为仍在手机上验收。

本节推荐 **USB ADB 转发 + SSH 密钥登录**：不要求同一 Wi-Fi，手机 sshd 只监听 `127.0.0.1:8022`。Note10 / Android 12 已实测密钥登录、SFTP、断开后重新连接 tmux，以及通过 SSH 安装 Ubuntu 与 DSH；结束时撤销临时公钥并关闭监听。该次安装先装了基础依赖，随后才调整指南顺序，尚未完整验证“仅安装 OpenSSH 后再装大依赖”的全新流程。OnePlus 首次安装未配置 SSH。

全新部署先按[选源说明](sources.md)比较 Termux 官方与清华源；只安装 OpenSSH 并建立本节通道，再下载 Python、PRoot 等大量依赖。无需为了配置 SSH 先装好整个 Ubuntu 环境。

## 1. 准备电脑公钥

在 **电脑** 上选择已有 SSH 密钥，或生成独立部署密钥。私钥保留在电脑，不传入手机或仓库。下面仅在该密钥不存在时生成；按提示设置口令：

```bash
mkdir -p "$HOME/.ssh"
SSH_KEY="$HOME/.ssh/dsh-phone-ed25519"
if [ ! -e "$SSH_KEY" ] && [ ! -e "$SSH_KEY.pub" ]; then
    ssh-keygen -t ed25519 -f "$SSH_KEY" -C dsh-phone-deploy
fi
ssh-keygen -lf "$SSH_KEY.pub"
```

确认 ADB 目标，传输的文件只有公钥。目标文件已存在时先比较或另选文件名，不覆盖：

```bash
adb devices -l
DEVICE='填入本次目标设备序列号'
adb -s "$DEVICE" shell 'test ! -e /sdcard/Download/dsh-deploy-client.pub' &&
    adb -s "$DEVICE" push "$SSH_KEY.pub" /sdcard/Download/dsh-deploy-client.pub
```

## 2. 在手机启动 SSH

以下命令在 **手机 Termux** 执行，不是在 `adb shell` 或 Ubuntu 中执行。已有 SSH 服务时先检查其端口、监听地址和认证方式，复用或另选空闲端口，不停止别人的服务。

```bash
termux-setup-storage
# 在选源说明中完成测速并应用源后：
apt-get update
apt-get install -y openssh
```

在手机完成存储授权，再核对传入公钥的指纹与电脑一致。以下操作保留已有 `authorized_keys`，同一公钥不重复追加；公钥文件应为从电脑传入的一行 OpenSSH 公钥：

```bash
(
set -e
pub='/storage/emulated/0/Download/dsh-deploy-client.pub'
ssh-keygen -lf "$pub"
umask 077
mkdir -p "$HOME/.ssh"
touch "$HOME/.ssh/authorized_keys"
chmod 700 "$HOME/.ssh"
chmod 600 "$HOME/.ssh/authorized_keys"
key=$(cat "$pub")
grep -qxF -- "$key" "$HOME/.ssh/authorized_keys" ||
    printf '\n%s\n' "$key" >> "$HOME/.ssh/authorized_keys"
)
ssh-keygen -A
whoami
ssh-keygen -lf "$PREFIX/etc/ssh/ssh_host_ed25519_key.pub"
```

记下 `whoami` 的 Termux 用户名（如 `u0_a123`）和手机主机公钥指纹；SSH 用户名不是 Ubuntu 的 `deepseek-harness`。`ssh-keygen -A` 仅补齐缺失的主机密钥，保留已有密钥。

在这个 Termux 会话中以前台方式启动临时 sshd，保持会话运行。使用独立命令参数，不修改既有 `sshd_config`；`-f /dev/null` 避免继承其他配置中的额外监听地址：

```bash
sshd -D -e -f /dev/null \
    -h "$PREFIX/etc/ssh/ssh_host_ed25519_key" \
    -p 8022 \
    -o ListenAddress=127.0.0.1 \
    -o 'Subsystem=sftp internal-sftp' \
    -o PubkeyAuthentication=yes \
    -o PasswordAuthentication=no \
    -o KbdInteractiveAuthentication=no
```

若端口占用，先检查已有 SSH 服务；不要用批量杀进程的方式抢占端口。若切到其他 App 后 SSH 无响应，也要检查[Termux 后台策略](README.md#先看-termux-的现有电池设置)，SSH 不会绕过厂商冻结机制。

## 3. 从电脑连接并安装

在 **电脑** 沿用前面的 `DEVICE`、`SSH_KEY`，填写实际 Termux 用户名。电脑本地 `18022` 已被占用时另选端口；`--no-rebind` 防止覆盖已有 ADB 映射：

```bash
adb -s "$DEVICE" forward --no-rebind tcp:18022 tcp:8022
TERMUX_USER='填入手机 whoami 的输出'
ssh -p 18022 -i "$SSH_KEY" \
    -o IdentitiesOnly=yes \
    -o UserKnownHostsFile="$HOME/.ssh/known_hosts-dsh-phone" \
    "$TERMUX_USER@127.0.0.1"
```

首次连接核对手机上显示的主机公钥指纹后再接受。换手机或重装后指纹变化时重新核验，不关闭主机密钥校验，也不自动清空已有记录。

进入的是 **Termux**，先运行 `whoami`、`printf '%s\n' "$HOME" "$PREFIX"` 确认环境。此时再用选定源安装 `tmux`、`proot-distro`、`python`。长安装可在 SSH 中执行 `tmux new-session -A -s dsh-deploy`，断线后重新连接并运行同一命令继续查看；`Ctrl+B` 后按 `D` 可以分离会话。再按[主指南](README.md#1-前提与适用范围)检查容器和选择 Ubuntu 用户。已有启动器时，用 `~/.local/bin/ubuntu-dsh` 进入 Ubuntu。

后续通过 SSH 执行安装命令、获取完整输出和退出码。安装脚本可用 `scp -P 18022 -i "$SSH_KEY" -o IdentitiesOnly=yes -o UserKnownHostsFile="$HOME/.ssh/known_hosts-dsh-phone" ./script.sh "$TERMUX_USER@127.0.0.1:script.sh"` 传到 Termux 私有主目录；同名文件已存在时先比较，不覆盖。SSH 直接读取的私有日志同样可能含认证链接，输出前脱敏，不把原始日志转存到共享目录。

SSH 连接成功不等于安装通过。最终仍从手机原生 Termux、Widget 或专用 App 启动管理器，测试浏览器认证、热启动及冷启动。不要以 SSH 会话里临时挂起的后端代替日常入口，也不要用 `nohup` 掩盖会话或后台策略问题。

## 4. 结束部署通道

安装／诊断完成后退出 SSH，在运行临时 `sshd -D` 的原 Termux 会话按 `Ctrl+C`，停止本次监听。在电脑移除本次映射：

```bash
adb -s "$DEVICE" forward --remove tcp:18022
```

确认日常入口仍能独立启动 DSH。公钥授权条目保留可供以后复用；需要撤销时仅移除本次公钥，保留其他授权。SSH 是可选维护通道，DSH 日常使用不依赖它。需要无线 SSH 时应另行确认监听地址和可信网络，不直接把本节的回环监听改为对所有网络开放。

依据：[Termux 仓库维护者对 SSH 端口与密钥登录的说明](https://github.com/termux/termux-packages/discussions/18318)、[OpenSSH sshd 参数](https://man.openbsd.org/sshd.8)、[sshd_config 监听与认证选项](https://man.openbsd.org/sshd_config)、[ADB 端口转发](https://developer.android.com/tools/adb#forwardports)。
