# 先测速选源，再安装大依赖

电脑协助全新部署的顺序：**Termux 初始化 → 比较官方与清华源 → 仅安装 OpenSSH → 建立 SSH → 安装 Python／PRoot 等大依赖 → 导入 Ubuntu → 引导证书并选择 Ubuntu 源 → 安装 Node.js → 选择 npm registry → 安装 pnpm／DSH**。tmux 可在 SSH 建立后安装，让长任务在断线后继续。

测速在实际下载的手机环境执行，记录日期、网络和结果。不能用电脑测速代替手机，也不能只用首页或 `HEAD` 响应时间决定几十 MB 软件包的下载源。源不可达、目标版本缺失或校验失败时排除；不同软件仓库分别选择，不把一次选择当作永久最快。

## 1. 通用比较脚本

[assets/compare-sources.sh](assets/compare-sources.sh) 只依赖 Bash、curl、awk、sha256sum 等 Termux 基础工具，不要求先安装 Python。它按正序、反序各测一轮，下载完整的同一测试文件，记录 HTTP 状态、字节数、耗时、吞吐和 SHA-256；每次最长 15 秒、最大 8 MiB，两轮均成功的源才参与排名。输出 `SELECTED=标签`，**不会修改源配置**。

测试文件宜为约 0.5–2 MiB 的软件包。通过 `COMPARE_SHA256` 传入已信任的校验值时，内容不符的下载会被排除。首次还没有包索引时可先用软件包索引比较，再让包管理器验证签名；索引 SHA 不同可能是同步延迟，不能据此跳过签名校验。四次测试总流量有上限，使用流量网络前考虑所选文件大小。

## 2. Termux：选源后只安装 OpenSSH

首次打开 Termux 后，先用 `termux-setup-storage` 完成手机存储授权。通过 USB 或文件管理器传入比较脚本，例如放到 Android `Download/compare-sources.sh`；已有同名文件时先比较或另选文件名。

在 **Termux** 中，先比较当前架构的同一路径索引；这是引导阶段的小流量下载，不会安装 Python、Clang 或 Ubuntu：

```bash
SOURCE_PROBE="$HOME/storage/downloads/compare-sources.sh"
termux_index="dists/stable/main/binary-$(dpkg --print-architecture)/Packages.bz2"
bash "$SOURCE_PROBE" \
    official "https://packages-cf.termux.dev/apt/termux-main/$termux_index" \
    tuna "https://mirrors.tuna.tsinghua.edu.cn/termux/apt/termux-main/$termux_index"
```

根据结果设置 `TERMUX_MAIN_URL`，例如清华胜出时为 `https://mirrors.tuna.tsinghua.edu.cn/termux/apt/termux-main`，官方胜出时为 `https://packages-cf.termux.dev/apt/termux-main`。确认目标版本可用后再应用：先私有备份 `$PREFIX/etc/apt/sources.list`，只调整 `termux-main` 对应地址，保留其他源和注释。新安装也先检查文件，不复制其他设备的整份配置。

索引格式以仓库 `dists/stable/Release` 清单为准；本次仓库提供 `Packages.bz2`／`Packages.gz`，不提供 `Packages.xz`。若两个候选均失败，应检查实际索引路径后重测，不能从 404 的响应速度选源。

```bash
apt-get update
apt-get install -y openssh
```

`apt-get update` 必须成功通过仓库签名检查。这里直接使用选定源，避免再次全世界随机检测后又换到慢源。接着按 [SSH 指南](ssh.md)配置密钥登录和 USB 转发；SSH 成功后再安装 `tmux`、`proot-distro`、`python` 等依赖。

本次 Note10 测试是在安装完基础依赖后才补做包测速，不能把它记成已按上述优化顺序从头验证。补测同一 OpenSSH 包的两轮结果为：官方约 0.38–0.42 MB/s，清华约 1.76–2.63 MB/s，全部匹配签名索引的 SHA-256；据此选清华。该结果仅代表当时的手机网络。

<a id="ubuntu-apt"></a>

## 3. Ubuntu 镜像与软件源分别选择

Ubuntu 系统镜像与 `apt` 软件源是两件事。Docker Hub 超时可按[主指南](README.md#1-前提与适用范围)改用官方 Ubuntu Base 包，经电脑中转后在手机核对官方 SHA-256。给 `apt` 换源不会修复 Docker Hub 连接。

新 Ubuntu Base 可能没有 CA 证书。先在 **Ubuntu root** 通过镜像自带的已签名 APT 源安装最小引导依赖：

```bash
apt-get update
DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends ca-certificates curl
update-ca-certificates
```

原始官方源若使用 HTTP，仍须保留 APT 的 GPG 签名校验。没有 CA 时直接改为 HTTPS，可能报 `Certificate verification failed`；应先完成证书引导，再使用 HTTPS，不能加 `--insecure` 或关闭签名检查。

在安装其余大依赖前，使用 **Ubuntu** 的 `apt-cache show 包名` 查询当前版本的 `Filename`、`Size` 和 `SHA256`，选择同一个约 0.5–2 MiB 的 ARM64 包。此时可能还没有 Documents 绑定与 `GUIDE`，可在 **Termux** 直接把前面的比较脚本通过标准输入送入 Ubuntu 执行，不需要先复制到容器：

```bash
# 填入当前已签名索引中的实际值，不照抄另一台设备的版本。
PACKAGE_PATH='pool/实际路径/实际软件包_arm64.deb'
PACKAGE_SHA256='填入索引中的64位SHA256'
proot-distro login --isolated "$UBUNTU_DISTRO" -- \
    /usr/bin/env COMPARE_SHA256="$PACKAGE_SHA256" /bin/bash -s -- \
    official "https://ports.ubuntu.com/ubuntu-ports/$PACKAGE_PATH" \
    tuna "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-ports/$PACKAGE_PATH" < "$SOURCE_PROBE"
```

ARM64 使用 `ubuntu-ports`，不是 x86-64 的 `ubuntu` 仓库。选择后备份源文件：Ubuntu 24.04 通常为 `/etc/apt/sources.list.d/ubuntu.sources`，旧格式可能是 `/etc/apt/sources.list`。仅修改常规发行、updates、backports 条目的 URI；保留实际发行代号、组件、`Signed-By` 及其他条目，安全更新源保持官方地址。清华胜出时，常规条目的 URI 为 `https://mirrors.tuna.tsinghua.edu.cn/ubuntu-ports/`。

执行 `apt-get update`，核对签名和镜像同步状态，再安装其余依赖。若校验、目标版本或下载失败，先查明原因，必要时恢复备份后使用可用源；不在 dpkg 解包／配置中强杀包管理器。

本轮 Note10 的 Termux 中初测清华较快；进入 Ubuntu 后复测，清华有一次 DNS 超时，另一轮约 1.08 MB/s，官方两轮约 0.18–0.20 MB/s 且均完成。按“两轮均成功”的规则，Ubuntu 最终回退到官方源，保留签名校验及各次配置备份。记录应保留这种变化，而不是只摘录最快的一次。

<a id="npm-registry"></a>

## 4. npm：确认版本和完整性，再比较包下载

在 **Ubuntu 普通用户**安装好 Node.js 后，分别检查官方与实际提供 npm 镜像服务的候选；本例使用 `registry.npmjs.org` 和 `registry.npmmirror.com`。不要把 Ubuntu／Termux 的清华地址当作 npm registry：

```bash
for registry in https://registry.npmjs.org https://registry.npmmirror.com; do
    npm view @deepseek-ai/dsh@0.2.2-rc.1 version dist.integrity --registry="$registry"
    npm view pnpm@12.18.0 version dist.integrity --registry="$registry"
done
```

镜像必须有目标固定版本，完整性信息应与官方一致。再选一个实际依赖包测速，例如本次 DSH 使用的 `zod@4.4.3`。下面从官方取得并由 npm 校验测试包，候选下载再按其 SHA-256 检查；不安装或执行该包的脚本：

```bash
mkdir -p "$HOME/.cache"
probe_dir=$(mktemp -d "$HOME/.cache/dsh-npm-probe.XXXXXX")
npm pack zod@4.4.3 --ignore-scripts --registry=https://registry.npmjs.org \
    --pack-destination "$probe_dir"
expected=$(sha256sum "$probe_dir/zod-4.4.3.tgz")
expected=${expected%% *}
official_url=$(npm view zod@4.4.3 dist.tarball --registry=https://registry.npmjs.org)
mirror_url=$(npm view zod@4.4.3 dist.tarball --registry=https://registry.npmmirror.com)
COMPARE_SHA256="$expected" bash "$GUIDE/assets/compare-sources.sh" \
    official "$official_url" npmmirror "$mirror_url"
```

结合 metadata 请求速度、测试包吞吐和目标版本可用性选择；一两个包只能提供样本，完整安装仍可能受依赖解析、PRoot 解包及其他下载域名影响。安装异常时检查本次 npm 日志，不反复重装。

将选择传入当前安装命令，避免改动无关的全局 `.npmrc`：

```bash
# 下面仅为清华以外的 npm 镜像候选胜出时的例子；官方胜出则填官方地址。
export NPM_REGISTRY=https://registry.npmmirror.com
npm install --prefix "$HOME/.local/share/dsh-install" \
    --no-audit --no-fund --registry="$NPM_REGISTRY" @deepseek-ai/dsh@0.2.2-rc.1
```

## 5. 留下可复现的记录

记录执行环境、候选地址、测试包版本与校验值、两轮耗时／吞吐、选择及回退原因、配置备份位置和最终安装耗时。只记录公开包信息，不提交私钥、API Key 或认证日志。已完成的步骤不为优化顺序而重复清空；明确区分实际执行顺序和下一次推荐顺序。

依据：[Termux 官方镜像列表](https://github.com/termux/termux-packages/wiki/Mirrors)、[清华 Termux 说明](https://mirrors.tuna.tsinghua.edu.cn/help/termux/)、[清华 Ubuntu Ports 说明](https://mirrors.tuna.tsinghua.edu.cn/help/ubuntu-ports/)、[npm registry 文档](https://docs.npmjs.com/cli/v11/using-npm/registry/)、[npmmirror 使用说明](https://npmmirror.com/)。
