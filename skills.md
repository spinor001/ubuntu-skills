# Ubuntu 常用操作手册

按 **Ctrl + Alt + T** 打开终端。以下命令适用于本机 Ubuntu 22.04、GNOME 和 X11，请在当前用户的桌面终端运行。涉及系统软件包安装、卸载或回退的命令需要管理员认证。

**快速查找**　1 内屏亮度 · 2 磁盘图标 · 3 Clash Verge · 4 视频播放 · 5 MuJoCo · 6 HDMI · 7 联拼安装、迁移与记忆 · 8 USB 耳机 · 9 JEPA 高性能模式、RTX 5070、CUDA、温控与 Swap · 10 Codex 上下文与回退

按需选择代码块，恢复命令只在需要撤销时执行。

## 1. 内屏亮度滑块联动与持久化

**日常调节**　拖动 Ubuntu 右上角或“设置 → 电源”中的亮度滑块即可。登录 X11 桌面时默认为 **53%**。滑块调到 65%，内屏 `eDP-1` 的软件亮度系数就变为 0.65。低于 20% 时系数保持在 0.20，避免画面过暗。该系数不代表面板实际发光亮度的百分比。

### 验证滑块是否生效

调整一次亮度，稍等片刻后执行以下命令。第一项是 GNOME 滑块读数，第二项列出各屏幕的软件亮度。实测滑块依次设为 65%、78%、75% 时，内屏分别为 0.65、0.78、0.75，HDMI 外屏始终为 1.0。

```bash
gdbus call --session --dest org.gnome.SettingsDaemon.Power --object-path /org/gnome/SettingsDaemon/Power --method org.freedesktop.DBus.Properties.Get org.gnome.SettingsDaemon.Power.Screen Brightness
xrandr --current --verbose | grep -E ' connected|Brightness:'
```

### 联动原理与适用条件

本机原先能改变 Intel 驱动读数，屏幕却没有明显变化。用户服务 `edp-brightness.service` 监听 GNOME 的 D-Bus 亮度变化，合并连续拖动事件后调用 `xrandr`，只调整内屏。直接运行 `xrandr` 不会反向修改系统滑块。

- **登录或重启服务**时，加载 `EDP_BRIGHTNESS=0.53`。联动启用时也将系统滑块初始化为 53%。开机画面和登录界面不受影响。
- **唤醒或显示器布局变化**时，在约 0.3、2、6、12 秒后检查内屏，恢复当前会话最近的目标值。例如调到 65% 后唤醒会沿用 0.65，重新登录则回到 0.53。拖动滑块不会改写登录默认值。
- **联动没有反应**时，检查下面三项。服务仅用于 X11，且仅当本机 Intel 亮度上限为 `192000`、内核命令行不含 `i915.enable_dpcd_backlight=` 时启用滑块联动。这个判断针对本机。下次启动若进入 VESA 硬件调光测试，服务会暂停滑块联动，仍会应用默认软件系数。

```bash
echo "$XDG_SESSION_TYPE"
cat /sys/class/backlight/intel_backlight/max_brightness
cat /proc/cmdline
```

**临时手动调光**。先确认内屏名称为 `eDP-1`。此命令仅改变本次画面，下次拖动滑块或恢复显示配置时会被覆盖。

```bash
xrandr --output eDP-1 --brightness 0.53
```

### 服务管理与恢复

**检查服务**。前两条应分别显示 `enabled` 和 `active`。登录约 12 秒后，用上面的命令确认内屏为 0.53。

```bash
systemctl --user is-enabled edp-brightness.service
systemctl --user is-active edp-brightness.service
journalctl --user -u edp-brightness.service -n 10 --no-pager
```

**修改默认亮度**。编辑服务文件里的 `Environment=EDP_BRIGHTNESS=0.53`，保存后执行下面的命令。若只需重新启用，跳过编辑。

```bash
nano ~/.config/systemd/user/edp-brightness.service
systemctl --user daemon-reload
systemctl --user enable --now edp-brightness.service
systemctl --user restart edp-brightness.service
```

**只撤销滑块联动**。本机升级前已备份旧脚本。以下命令仅在备份存在时恢复，保留登录时自动调光的功能。重新启用联动可用下方的重建步骤。

```bash
backup="$HOME/.config/edp-brightness/session-before-slider.py"
if [ -s "$backup" ]; then
    install -m 755 "$backup" "$HOME/.local/bin/edp-brightness-session" &&
        systemctl --user restart edp-brightness.service
else
    echo "找不到旧脚本，未修改服务。"
fi
```

**完全停用联动和自动恢复**。停用服务后将内屏系数恢复为 1.0。

```bash
systemctl --user disable --now edp-brightness.service
xrandr --output eDP-1 --brightness 1.0
```

<details>
<summary>重建服务和脚本（文件丢失或重装系统时使用）</summary>

以下命令适用于本机的 `eDP-1` 和系统 Python 3，依赖 PyGObject、GTK 3 和 xrandr。它会覆盖下列两个专用文件。旧自启动项若仍存在，请先移出自启动目录，避免重复调光。

```bash
mkdir -p ~/.local/bin ~/.config/systemd/user ~/.config/edp-brightness
if [ -f ~/.config/autostart/edp-brightness.desktop ]; then
    mv -i ~/.config/autostart/edp-brightness.desktop ~/.config/edp-brightness/edp-brightness.desktop.bak
fi
cat > ~/.local/bin/edp-brightness-session <<'PYTHON'
#!/usr/bin/python3
import os, re, subprocess
from pathlib import Path
import gi
gi.require_version("Gdk", "3.0")
from gi.repository import Gdk, Gio, GLib

os.environ["LC_ALL"] = "C"
target = float(os.environ.get("EDP_BRIGHTNESS", "0.53"))
def restore():
    info = subprocess.run(["/usr/bin/xrandr", "--current", "--verbose"],
                          capture_output=True, text=True, check=True).stdout
    panel = re.search(r"^eDP-1 connected[^\n]*\n(?:[ \t].*\n)*?[ \t]+Brightness: ([\d.]+)", info, re.M)
    if panel and abs(float(panel[1]) - target) > 0.001:
        subprocess.run(["/usr/bin/xrandr", "--output", "eDP-1", "--brightness", str(target)], check=True)
        print("Restored eDP-1 brightness", target, flush=True)
    return False

pending = []
def schedule(*args):
    for source in pending:
        source.destroy()
    pending.clear()
    for delay in (300, 2000, 6000, 12000):
        source = GLib.timeout_source_new(delay)
        source.set_callback(lambda *_: restore())
        source.attach(None)
        pending.append(source)

def wake(bus, sender, path, interface, signal, params):
    if not params.unpack()[0]:
        schedule()

# Only bridge the known non-responsive PWM configuration. Let the
# one-shot VESA boot test and native DPCD configurations run independently.
limit = Path("/sys/class/backlight/intel_backlight/max_brightness")
bridge = (limit.exists() and limit.read_text().strip() == "192000"
          and "i915.enable_dpcd_backlight=" not in Path("/proc/cmdline").read_text())
power = "org.gnome.SettingsDaemon.Power"
path = "/org/gnome/SettingsDaemon/Power"
interface = power + ".Screen"
props = "org.freedesktop.DBus.Properties"
session = Gio.bus_get_sync(Gio.BusType.SESSION, None)
refresh = None

def brightness_changed(conn, sender, obj, iface, signal, params):
    global target, refresh
    name, changes, _ = params.unpack()
    level = changes.get("Brightness", -1)
    if name != interface or not 0 <= level <= 100:
        return
    target = max(0.20, level / 100.0)
    if refresh is not None:
        refresh.destroy()
    refresh = GLib.timeout_source_new(45)
    refresh.set_callback(lambda *_: restore())
    refresh.attach(None)

def initialize():
    try:
        session.call_sync(power, path, props, "Set",
            GLib.Variant("(ssv)", (interface, "Brightness",
                GLib.Variant("i", round(target * 100)))),
            None, Gio.DBusCallFlags.NONE, 2000, None)
    except GLib.Error as exc:
        print("Cannot initialize GNOME slider:", exc, flush=True)
    return False

if bridge:
    session.signal_subscribe(power, props, "PropertiesChanged", path, interface,
                             Gio.DBusSignalFlags.NONE, brightness_changed)
    GLib.timeout_add(800, initialize)

screen = Gdk.Screen.get_default()
screen.connect("monitors-changed", schedule)
bus = Gio.bus_get_sync(Gio.BusType.SYSTEM, None)
bus.signal_subscribe("org.freedesktop.login1", "org.freedesktop.login1.Manager",
                     "PrepareForSleep", "/org/freedesktop/login1", None,
                     Gio.DBusSignalFlags.NONE, wake)
schedule()
GLib.MainLoop().run()
PYTHON
chmod +x ~/.local/bin/edp-brightness-session
cat > ~/.config/systemd/user/edp-brightness.service <<'UNIT'
[Unit]
Description=Restore internal screen brightness on X11 login, display changes and resume
PartOf=graphical-session.target
ConditionEnvironment=XDG_SESSION_TYPE=x11

[Service]
Environment=EDP_BRIGHTNESS=0.53
ExecStart=%h/.local/bin/edp-brightness-session
Restart=on-failure
RestartSec=3

[Install]
WantedBy=graphical-session.target
UNIT
systemctl --user daemon-reload
systemctl --user enable edp-brightness.service
systemctl --user restart edp-brightness.service
```

</details>

## 2. 隐藏或显示 Dock 中的磁盘

隐藏所有磁盘图标，不会卸载磁盘。按 **Super + E** 打开文件管理器，仍可访问各个分区。

```bash
gsettings set org.gnome.shell.extensions.dash-to-dock show-mounts false
gsettings get org.gnome.shell.extensions.dash-to-dock show-mounts
```

输出 `false` 表示已隐藏。恢复显示用下面的命令。

```bash
gsettings set org.gnome.shell.extensions.dash-to-dock show-mounts true
```

## 3. Clash Verge 只保留托盘图标，修复「仪表板」打不开

适用于 Ubuntu 22.04 的 GNOME **X11** 会话。若 Clash Verge 已固定在左侧 Dock，先右键从收藏夹移除。本机的 `hide-clash-dock.service` 会隐藏运行中的 Dock 图标，也可能让窗口从 Alt + Tab 列表消失。日常从右上角托盘选择「仪表板」打开窗口。

### 判断窗口是否卡在最小化状态

本次点击「仪表板」后，Clash Verge 日志显示「窗口激活成功」，但 GNOME 仍将窗口标为最小化，并请求用户注意。此时代理进程仍在运行。下面的检查不改变窗口状态。

```bash
echo "$XDG_SESSION_TYPE"
pgrep -x clash-verge
pgrep -x verge-mihomo
journalctl --user -b _COMM=clash-verge --no-pager | grep -E '打开窗口|窗口激活成功' | tail -6
xwininfo -root -tree | grep -i '"Clash Verge"'
```

若第一行显示 `x11`，复制窗口行最左侧的十六进制编号，粘贴到下一条命令的提示处。每次启动时编号可能变化。

```bash
read -rp 'Clash Verge 主窗口编号（0x 开头）：' wid
xprop -id "$wid" WM_STATE _NET_WM_STATE _NET_WM_DESKTOP
xprop -root _NET_CURRENT_DESKTOP
```

若窗口与当前桌面编号相同，且点击后仍出现 `Iconic`、`HIDDEN` 和 `DEMANDS_ATTENTION`，就符合本次故障特征。`SKIP_TASKBAR` 表示隐藏 Dock 图标，单独出现是预期行为。若窗口位于其他工作区，先切换到该工作区。

### 恢复窗口并验证

本机已安装修复版。它只处理当前工作区中已最小化并请求注意的 Clash Verge 普通窗口。重启以下用户服务即可重新检查窗口，无需重启代理。

```bash
systemctl --user enable hide-clash-dock.service
systemctl --user restart hide-clash-dock.service
systemctl --user is-enabled hide-clash-dock.service
systemctl --user is-active hide-clash-dock.service
```

最后两行应分别显示 `enabled` 和 `active`。将窗口最小化，再从托盘点击「仪表板」。本机实测窗口恢复到前台，状态变成 `Normal` 和 `FOCUSED`，Dock 图标仍隐藏，代理进程编号未变。切回终端检查时，焦点可能已经转移，此时以窗口可见且状态为 `Normal` 为准。

<details>
<summary>重建修复脚本和登录自启动服务（文件缺失或仍使用旧版时）</summary>

使用系统 Python 3 和 PyGObject 的 Wnck、Gdk、GdkX11 绑定。以下命令从当前桌面账户运行，首次覆盖前会保留旧脚本。若第一条检查报错，请先解决依赖问题。

```bash
/usr/bin/python3 -c 'import gi; [gi.require_version(n, "3.0") for n in ("Wnck","Gdk","GdkX11")]; from gi.repository import Wnck, GLib, Gdk, GdkX11'
```

```bash
(
set -e
mkdir -p ~/.local/bin ~/.config/systemd/user
file="$HOME/.local/bin/hide-clash-dock"
if [ -f "$file" ]; then
    cp -n "$file" "$file.before-restore"
fi
cat > "$file" <<'PYTHON'
#!/usr/bin/python3
import gi
gi.require_version('Wnck','3.0')
gi.require_version('Gdk','3.0')
gi.require_version('GdkX11','3.0')
from gi.repository import Wnck, GLib, Gdk, GdkX11

def apply(window, *args):
    if not window.is_skip_tasklist():
        window.set_skip_tasklist(True)
    # GNOME may translate a tray activation into a request for attention.
    if (window.is_minimized() and window.get_state() & Wnck.WindowState.DEMANDS_ATTENTION
            and window.is_on_workspace(screen.get_active_workspace())):
        timestamp = GdkX11.x11_get_server_time(Gdk.get_default_root_window())
        window.unminimize(timestamp)
        window.activate(timestamp)
        Gdk.flush()

def watch(screen, window):
    if ((window.get_class_group_name() or '').lower() == 'clash-verge'
            and window.get_window_type() == Wnck.WindowType.NORMAL):
        window.connect('state-changed', apply)
        apply(window)

screen=Wnck.Screen.get_default()
screen.force_update()
for window in screen.get_windows():
    watch(screen, window)
screen.connect('window-opened', watch)
GLib.MainLoop().run()
PYTHON
chmod +x "$file"
cat > ~/.config/systemd/user/hide-clash-dock.service <<'UNIT'
[Unit]
Description=Hide Clash Verge windows from the X11 dock
PartOf=graphical-session.target
ConditionEnvironment=XDG_SESSION_TYPE=x11
[Service]
ExecStart=%h/.local/bin/hide-clash-dock
[Install]
WantedBy=graphical-session.target
UNIT
systemctl --user daemon-reload
systemctl --user enable hide-clash-dock.service
systemctl --user restart hide-clash-dock.service
)
```

</details>

### 回退或恢复 Dock 图标

**只撤销窗口恢复功能**。使用修复前的备份恢复旧脚本。旧版仍隐藏 Dock 图标，托盘打不开的问题可能重现。

```bash
file="$HOME/.local/bin/hide-clash-dock"
if [ -s "$file.before-restore" ]; then
    install -m755 "$file.before-restore" "$file" &&
        systemctl --user restart hide-clash-dock.service
else
    echo "没有旧版备份，未修改脚本。"
fi
```

**恢复 Dock 图标**。停用服务后，保存工作并注销、重新登录，让窗口重新创建。需要常驻图标时，右键添加到收藏夹。

```bash
systemctl --user disable --now hide-clash-dock.service
```

## 4. 播放飞书下载的 MOV 视频

本机已为当前用户安装 mpv 和 VLC。双击 MOV 默认使用 mpv。临时换播放器时，右键文件，选择“打开方式”中的 VLC。

查看默认播放器和可选应用。

```bash
gio mime video/quicktime
```

改用 VLC 打开 MOV 文件。

```bash
gio mime video/quicktime vlc-local.desktop
```

恢复默认使用 mpv。

```bash
gio mime video/quicktime mpv-local.desktop
```

如果打不开，先在终端输入 `ffprobe -hide_banner `，保留末尾空格，再把文件从文件管理器拖进终端并按回车。查看 `Video` 和 `Audio` 两行即可了解编码。

## 5. 使用 MuJoCo 仿真环境

每次打开新终端后先激活工作区的 Python 虚拟环境，再检查版本。本机安装时为 3.17.0。

```bash
source ~/codex/.venv/bin/activate
python -c 'import mujoco; print(mujoco.__version__)'
```

启动图形查看器，可将模型 XML 文件拖入窗口。

```bash
python -m mujoco.viewer
```

关闭查看器后，退出当前终端的虚拟环境。

```bash
deactivate
```

## 6. HDMI 已连接但外屏不亮

本机内屏由 Intel 核显驱动，HDMI 接在 NVIDIA RTX 5070 Laptop 上。先分清系统是否识别了显示器，再决定是否需要修复驱动。

### 第一步　检查连接和双显卡状态

```bash
grep -H . /sys/class/drm/card*-HDMI-*/{status,enabled}
xrandr --listproviders
xrandr --query | grep ' connected'
xrandr --listmonitors
journalctl -b --no-pager | grep -Ei '0x7d67|glamor initialization failed|llvmpipe' | tail -10
```

| 看到的结果 | 下一步 |
|---|---|
| HDMI 为 `disconnected` | 先查显示器电源、输入源、线材和接口 |
| HDMI 为 `connected`，但只有内屏在工作 | 检查下方的显卡能力和显示设置 |
| `modesetting` 缺少 `Source Output`，同时出现 `0x7d67` 不受支持和 `llvmpipe` | 按第三步确认图形驱动 |
| 两个输出都带分辨率和坐标 | 桌面已启用双屏，无需重复安装驱动 |

### 第二步　驱动正常时启用扩展屏

若设置里的“显示器”能看到两块屏幕，优先选择“扩展”，保留内屏为主屏。如果 `modesetting` 有 `Source Output`、`NVIDIA-G0` 有 `Sink Output`，但两者的 `associated providers` 都为 0，才需要手动关联。

```bash
xrandr --setprovideroutputsource NVIDIA-G0 modesetting
xrandr --query
```

确认输出名和可用分辨率后再执行。本机将外屏放在内屏右侧。只想关闭外屏时，在显示设置中停用它即可。

```bash
xrandr --output HDMI-1-0 --mode 1920x1080 --right-of eDP-1
xrandr --listmonitors
```

### 第三步　本机的 Mesa 修复及回退

旧版 Mesa 23.2.1 无法识别本机 Intel 核显，测试显示 CPU 软件渲染。此次用第三方 Kisak Turtle 为 Ubuntu 22.04 构建的 Mesa 25.0.7 和 libdrm 2.4.122，验证仓库签名、包校验值和独立目录中的核显渲染后安装。未永久添加软件源，NVIDIA 驱动保持不变。

**先验证**。本机修复后的探测结果包含 `Mesa Intel(R) Graphics (ARL)`。登录日志记录了当时的双屏状态，当前状态以第一步为准。

```bash
~/codex/hdmi-repair/probe
head -5 ~/codex/hdmi-repair/login-check.log
```

**仅在同机复发时考虑重新安装**。下列命令依赖本机保留的 `~/codex/hdmi-repair/`，GitHub 手册不包含这些包或脚本。系统已升级时不要直接套用旧包。先检查完整性并模拟安装。

```bash
(
    set -e
    cd ~/codex/hdmi-repair
    sha256sum -c checksums --quiet
    apt-get -s --no-remove --no-install-recommends install "$PWD"/new/*.deb
)
```

若校验失败、提示删除软件、降级或改动无关组件，请停止。确认模拟结果符合预期后才运行安装脚本。保存工作，注销并重新登录，再按第一步验证。首次修复时的登录检查只执行一次。

```bash
bash ~/codex/hdmi-repair/install.sh
```

**仅在升级造成故障时回退**。脚本会用本机保存的旧包降级并移除新增的 `mesa-libgallium`。先核对 APT 列表，再确认执行。完成后重新登录。

```bash
bash ~/codex/hdmi-repair/rollback.sh
```

## 7. 联拼输入法

本机使用 [联拼](https://github.com/spinor001/lianpin) 和 Fcitx5，源码位于 `~/codex/lianpin`。轻按**左 Shift** 切换中英文。中文模式下，想直接输入已键入的字母并切到英文，轻按左 Shift 即可。想输入字母后继续打中文，按 Enter。

| 目的 | 选择步骤 |
|---|---|
| 安装包下载、升级、旧版迁移、卸载和发布 | [7.11 安装包操作](#711-联拼安装包发布下载迁移与卸载) |
| 从源码新装联拼 | 7.1 安装 → 7.2 验证 → 有旧词库时按 7.5 迁移 |
| 升级源码版联拼 | 7.3 更新程序 → 7.2 验证 |
| 中文模式按左 Shift 后字母消失 | [7.2 左 Shift 使用与验证](#72-验证与个人配置)，源码版按 7.3 升级，安装包见 7.11 |
| 只保留联拼和英文键盘 | 7.4 预览后按需清理，本机已完成 |
| 迁移旧拼音词库 | 7.5 备份和导入，本机已完成 |
| 使用中文联想和检查长期记忆 | 7.8 查看学习规则和验证方法 |
| 每日备份个人记录 | 7.9 私有备份与公开数字汇总 |
| 右上角出现多个键盘或企鹅图标 | [7.10 清理重复的输入法托盘图标](#710-清理重复的输入法托盘图标) |
| 只能输入英文字母 | 7.6 检查 Fcitx5 |
| 用英文前缀补全单词 | [7.7 英文单词补全与词频学习](#77-英文单词补全与词频学习) |

以下步骤按 Ubuntu 22.04 x86_64、GNOME X11 和美式键盘布局编写，已核对[联拼版本 b0d05f3](https://github.com/spinor001/lianpin/tree/b0d05f34044e836e32033bb1419c760ce3773747)。在普通桌面账户下运行脚本，只有系统包管理命令需要管理员权限。

### 7.1 首次安装（源码版）

**准备环境**。已配置好 Fcitx5 的本机可跳过。新系统先安装依赖并选择 Fcitx5，保存工作后注销并重新登录。

```bash
sudo apt-get update &&
sudo apt-get install git curl g++ libboost-dev dbus-daemon python3-dbus python3-gi \
    im-config fcitx5 fcitx5-config-qt fcitx5-frontend-gtk3 fcitx5-frontend-qt5 \
    libimecore0 libimepinyin0 libime-data libime-data-language-model libime-bin &&
im-config -n fcitx5
```

打开 `fcitx5-configtool`，确认有美式英文键盘，将切换输入法快捷键设为左 Shift 并应用。安装脚本要求以下两个配置文件都存在且非空。若缺失，先启动 Fcitx5 并在配置工具中保存设置。

```bash
ls -l ~/.config/fcitx5/{config,profile}
```

**克隆和安装**。仅在目录不存在时克隆。编译脚本会从 Ubuntu 软件源下载开发包并核对摘要。隔离测试通过后才执行安装。安装会重设当前用户的输入法组并重启 Fcitx5，请先完成正在输入的文字。

```bash
(
    set -e
    mkdir -p ~/codex
    git clone https://github.com/spinor001/lianpin.git ~/codex/lianpin
    cd ~/codex/lianpin
    bash compile.sh
    bash isolated.sh
    bash install.sh
)
```

默认组只包含 `keyboard-us` 和 `lianpin`，安装不会卸载其他软件。如果已安装原版 Fcitx5 拼音且需要保留它，可将上面的安装命令替换为 `bash install.sh --keep-pinyin`。本机已卸载原版拼音，使用默认命令。

### 7.2 验证与个人配置

安装包用户按 7.11 检查加载路径，可跳过下方源码对比。源码版隔离测试应显示 `PASS after Fcitx restart`。下列命令检查引擎、输入法组和安装文件。最后一条没有输出且退出码为 0 表示编译产物与已安装插件一致。

```bash
fcitx5-remote -m lianpin
busctl --user call org.fcitx.Fcitx5 /controller org.fcitx.Fcitx.Controller1 InputMethodGroupInfo s Default
cmp ~/codex/lianpin/build/liblianpin.so ~/.local/lib/lianpin/liblianpin.so
```

#### 中文模式下用左 Shift 直接输入字母

旧版在切换到英文时会清空尚未确认的字母。[修复提交 b0d05f3](https://github.com/spinor001/lianpin/commit/b0d05f34044e836e32033bb1419c760ce3773747) 让联拼先把原文写入当前文本框，再切到英文。请在普通文本框中测试，每行都从中文模式开始。

| 操作 | 文本框中的结果 | 操作后的模式 |
|---|---|---|
| 输入 `nihao`，轻按左 Shift | 原样输入 `nihao` 一次，不选中文候选 | 英文 |
| 输入 `MuJoCo` 或 `ros2`，轻按左 Shift | 保留大小写或数字 | 英文 |
| 输入 `nihao`，按 Enter | 原样输入 `nihao` | 中文 |
| 输入 `nihao`，按空格 | 确认首选中文候选，通常为“你好” | 中文 |
| 没有待输入的字母时轻按左 Shift | 只切换模式，不提交联想词 | 英文 |

**轻按**指单独按下并松开左 Shift。按住 Shift 同时敲字母仍可输入大写，不会触发切换。切到英文后再轻按一次左 Shift，应回到中文，刚才的字母不会重复出现。

如果切换后仍丢字，按 7.3 更新源码、重新编译、测试并安装，再按本节验证。若单按左 Shift 完全不切换，按 7.1 检查 Fcitx5 的切换快捷键。

#### 个人配置

个人短语在 `~/.config/lianpin/phrases.txt`，每行写一个缩写和短语，例如 `fzcs=开始仿真测试`。保存后从下次输入起生效。个人词频以明文存放在 `~/.local/share/lianpin/frequency.tsv`，本机记忆和私有备份见 7.8。

### 7.3 从 GitHub 更新联拼程序

先检查分支和改动。以下命令仅在干净的 main 分支上快进更新，遇到本地改动或分支分叉时会停止。查看变更后再执行下一段。

```bash
(
    set -e
    cd ~/codex/lianpin
    git status -sb
    test "$(git branch --show-current)" = main
    test -z "$(git status --porcelain)"
    git fetch origin main
    git log --oneline HEAD..origin/main
    git diff --stat HEAD..origin/main
    git merge --ff-only origin/main
)
```

**重新编译、测试和安装**。只更新源码不会替换正在使用的插件。以下步骤先测试，再备份已安装的插件和当前输入配置。

```bash
(
    set -e
    cd ~/codex/lianpin
    bash compile.sh
    bash isolated.sh
    bash test-cleanup.sh
    mkdir -p ~/.local/state/lianpin
    backup=$(mktemp -d ~/.local/state/lianpin/pre-update.XXXXXXXX)
    cp -p ~/.local/lib/lianpin/liblianpin.so ~/.config/fcitx5/{config,profile} "$backup/"
    echo "升级前备份 $backup"
    bash install.sh
    git log -1 --oneline
)
```

完成后按 7.2 验证。若只需退回上一版插件，使用上一步打印的备份目录，先写入新文件再替换，避免覆盖进程正在使用的共享库。

```bash
(
    set -e
    read -rp '升级前备份目录的完整路径：' backup
    lib="$HOME/.local/lib/lianpin"
    install -m755 "$backup/liblianpin.so" "$lib/rollback.so"
    mv "$lib/rollback.so" "$lib/liblianpin.so"
    busctl --user call org.fcitx.Fcitx5 /controller org.fcitx.Fcitx.Controller1 Restart
)
```

### 7.4 可选卸载其他输入法

**影响全机所有账户**。先确认联拼能输入中文、左 Shift 能切英文，并确认其他账户不依赖 IBus。只想精简当前输入法菜单时，默认安装已满足需求，可以跳过卸载。

**先预览**。脚本只处理清单内的 IBus 主程序、IBus 拼音和五笔、Fcitx5 原版拼音、码表及相关组件。APT 若计划额外修改其他包，脚本会中止。

```bash
cd ~/codex/lianpin && bash remove-other-imes.sh --preview
```

**确认后执行**。按提示输入 YES，核对 APT 列表后再确认。脚本会保护联拼共用的词库和语言模型，重设当前用户的 GNOME 输入源和 Fcitx5 输入法组，并重启输入法。不要额外执行自动清理。

```bash
cd ~/codex/lianpin && bash remove-other-imes.sh --apply
```

**新版脚本的恢复方法**。使用清理时打印的备份名，例如 `cleanup.XXXXXXXX`。重新安装的包版本取决于当前软件源，手动安装标记会保留。

```bash
ls ~/.local/state/lianpin/
read -rp '输入 cleanup. 开头的备份名：' name
cd ~/codex/lianpin && bash remove-other-imes.sh --restore "$name"
```

**本机早期备份**。原来的 `before-cleanup.*` 目录与新版格式不同，不能直接传给 `--restore`。若需恢复当时卸载的八个包，可执行以下命令。此步骤仅恢复软件包，仍保留联拼为当前输入法。

```bash
sudo apt-get --no-remove install ibus ibus-libpinyin ibus-table ibus-table-wubi \
    fcitx5-chinese-addons fcitx5-module-pinyinhelper fcitx5-pinyin fcitx5-table
```

若还要撤销联拼，先确认原输入法已装回，再运行 `cd ~/codex/lianpin && bash restore.sh`。该脚本会恢复首次安装前的 Fcitx5 配置并停用联拼。它不会自动重装旧输入法。

### 7.5 迁移旧拼音历史词库

**本机已迁移，日常升级不用重复导入。** 联拼使用系统 libime 词库和本地语言模型。旧版 Fcitx5 拼音的 `user.dict` 提供自定义读音，`user.history` 提供选词次数和同一条历史内的相邻词。多音词无法确定读音时，只对已有的完整候选调整排序。

在旧电脑或新账户上迁移时，先把原版拼音的两个文件放在下方的 `old` 目录中。需要 7.1 中的 `libime-bin`。如有从其他输入法导出的纯中文词表，可在运行前设置 `extra` 为文件完整路径，每行一个词，每行计一次。本机首次迁移还使用了从 IBus 提取的附加词表。重复迁移时要使用相同来源，否则会丢失仅由附加词表提供的记录。

```bash
(
    set -e
    umask 077
    cd ~/codex/lianpin
    data="${XDG_DATA_HOME:-$HOME/.local/share}"
    old="$data/fcitx5/pinyin"
    test -s "$old/user.dict" && test -s "$old/user.history" || exit 1
    command -v libime_history
    command -v libime_pinyindict
    mkdir -p ~/.local/state/lianpin
    backup=$(mktemp -d ~/.local/state/lianpin/pre-import.XXXXXXXX)
    cp -p "$old"/{user.dict,user.history} "$backup/"
    if [ -d "$data/lianpin" ]; then cp -a "$data/lianpin" "$backup/"; fi
    echo "迁移前备份 $backup"
    args=()
    if [ -n "${extra:-}" ]; then args=(--extra-words "$extra"); fi
    python3 migrate.py "${args[@]}"
    test -s "$data/lianpin/imported.tsv"
    busctl --user call org.fcitx.Fcitx5 /controller org.fcitx.Fcitx.Controller1 Restart
)
```

运行前先确认正在输入的文字。导入会重建 `imported.tsv`，使用相同来源重复运行不会重复累计，也不会覆盖联拼自己学到的记录。重启后按 7.2 验证。若已有完整备份，可按 7.8 直接恢复，无需再次迁移。

### 7.6 只能输入拼音字母时如何恢复

先在普通文本框中轻按一次**左 Shift**。若仍没有候选词，检查当前会话的输入法框架。如果登录后 Fcitx5 没有运行，可按下列步骤恢复。

```bash
echo "$GTK_IM_MODULE $QT_IM_MODULE $XMODIFIERS"
pgrep -ax fcitx5
fcitx5-remote
```

本机环境应为 `fcitx fcitx @im=fcitx`。状态 0 表示未运行或当前没有可用输入上下文，1 表示未激活，2 表示已激活。状态跟随窗口变化。

**立即恢复**。本机已安装 Fcitx5 和联拼引擎，输入法组包含 `keyboard-us` 和 `lianpin`。

```bash
pgrep -x fcitx5 >/dev/null || /usr/bin/fcitx5 -d
sleep 1
fcitx5-remote -s lianpin
fcitx5-remote -o
busctl --user call org.fcitx.Fcitx5 /controller org.fcitx.Fcitx.Controller1 CurrentInputMethod
```

预期包含 `lianpin`。回到目标应用输入 `nihao`，确认出现“你好”候选词。若只有一个应用异常，保存工作后重新打开它。

**恢复登录自启**。本机已配置。文件丢失时再执行以下命令。

```bash
mkdir -p ~/.config/autostart
cat > ~/.config/autostart/fcitx5-login.desktop <<'DESKTOP'
[Desktop Entry]
Type=Application
Name=Fcitx 5 输入法
Exec=/usr/bin/fcitx5 -d
X-GNOME-Autostart-enabled=true
DESKTOP
desktop-file-validate ~/.config/autostart/fcitx5-login.desktop
```

若要撤销额外的自启动项，执行 `mv -i ~/.config/autostart/fcitx5-login.desktop ~/.config/fcitx5-login.desktop.bak`。这会保留拼音词库和用户配置。

### 7.7 英文单词补全与词频学习

在普通文本框中轻按**左 Shift** 切到英文模式，输入 `pyth`，看到候选后按 **Tab**，即可得到 `python`。前面输入的字母会直接写入应用，联拼只追加 `on`，不会重复前缀或自动加空格。

连续输入至少 3 个英文字母后，有匹配时最多显示 5 个候选。试试 `Hel` → `Hello`、`HEL` → `HELLO`、`compu` → `computer`。补全保留已输入的大小写，前缀全为大写时，后续字母也用大写。

| 想做什么 | 英文模式下的操作 |
|---|---|
| 接受当前候选 | 按 Tab，或直接点击候选单词 |
| 选择另一个单词 | 输入 `prog`，按 ↑ 或 ↓ 移动高亮，再按 Tab |
| 修改前缀 | 按退格键，候选随前缀更新 |
| 保留原文并收起候选 | 按 Esc，已输入的字母会保留 |
| 使用应用原来的 Tab 功能 | 有候选时先按 Esc，再按 Tab，例如在编辑器里缩进 |
| 输入空格、回车或数字 | 直接按对应键，不会接受补全候选 |

**中英文区别**　中文模式下，Tab 仍用于移动拼音候选光标。要补全英文单词，先切到英文再输入前缀。若中文模式已有待选字母，轻按左 Shift 会直接提交它们，已提交的字母不会进入英文补全列表。

**没有候选时**　先在普通文本编辑器里测试 `pyth`。应用标记为密码、敏感、终端、邮箱或网址的输入框会跳过补全。若普通文本框也没有候选，按 7.2 检查已安装的插件，旧版按 7.3 更新。

英文补全离线使用 Fcitx 英文词典，缺失时尝试系统美式英语词典。两者都不可用时仍有内置常用词和技术词。未确认的前缀不保存。

**让常用单词排到前面**　在普通文本框里输入 `prog`，选中 `programming` 后按 Tab，再输入空格。也可以完整输入词典中至少 3 个字母的单词，用空格、回车、英文逗号或句号结束。反复使用后，再输入 `prog` 比较候选排名。输入 `hello programming` 多次后，试试 `hello prog`，前一个词也会影响英文补全顺序。

### 7.8 上下文联想和长期记忆

**中文联想**　在同一个普通文本框连续确认“今天”和“机器人”，重复两次。再次确认“今天”后，“机器人”会优先出现在联想栏，可按对应数字键选取。两个词要分开确认，中间不要插入标点。相同拼写的中文候选累计确认两次后也会优先显示，个人短语仍排在前面。

**上下文边界**　联拼使用当前输入框里最近确认的一个词，间隔达到 30 秒、焦点切换或切换输入法后不再沿用。句末标点会断开联想。应用标记为密码或敏感的输入框会跳过学习。

**验证长期记忆**　练习后等约 2 秒，再执行以下命令。正常退出也会保存统计。重启后重新输入相同前缀或确认上一个词，检查学习后的排名。命令只显示文件权限和行数。

```bash
data="${XDG_DATA_HOME:-$HOME/.local/share}/lianpin"
for file in "$data"/{frequency,memory,imported}.tsv; do
    [ -f "$file" ] || continue
    stat -c '%a %n' "$file"
    wc -l < "$file"
done
busctl --user call org.fcitx.Fcitx5 /controller org.fcitx.Fcitx.Controller1 Restart
```

| 本机文件 | 内容 |
|---|---|
| `frequency.tsv` | 中文拼写、确认的中文词句和使用次数 |
| `memory.tsv` | 英文单词频率和中英文相邻词对，产生学习数据并保存后才有 |
| `imported.tsv` | 旧输入法迁移得到的词频和词对 |

**备份与恢复**　本机文件权限应为 `600`。自动备份位于私有手册仓库的 [lianpin-records](lianpin-records/) 目录。仓库读者能查看明文，Git 历史会保留副本。公开联拼仓库当前只保留 [summary.json](https://github.com/spinor001/lianpin/blob/main/lianpin-records/summary.json)。此前曾公开的明文可能仍存在于旧提交或其他副本中。

恢复前按 7.9 暂停同步，避免本机旧数据覆盖远端。恢复时先退出 Fcitx5，备份当前数据目录。只将所需的 TSV 文件用 `install -m600` 复制回上面的 `data` 目录，再启动 Fcitx5。恢复同名文件会替换快照之后学到的内容。只想撤销旧词库迁移时，退出 Fcitx5 后移走 `imported.tsv` 即可，保留其他两个文件。

### 7.9 每日私有备份与公开数字汇总

**本机已启用。** 每天按本机时间 21:00，用户级 systemd 定时器将本地统计单向同步到 `spinor001/ubuntu-skills` 的 `main` 分支。私有备份成功后，脚本再单独更新公开仓库 `spinor001/lianpin` 的 `lianpin-records/summary.json`。三个来源各保留两项数字，`entries` 表示记录行数，`total` 表示各行权重或次数之和。公开文件不含词句、拼写、词对或单词排名。各次提交间的差异可反映使用量变化。

关机或注销期间错过的任务会在用户服务下次启动时补跑一次。失败后每隔 15 分钟重试，2 小时内最多启动 4 次。

[同步脚本](automation/sync-lianpin.py) 只读取 7.8 列出的三个文件，遵循 `XDG_DATA_HOME`。缺失或空文件会跳过，已有远端副本保留。`memory.tsv` 生成并保存后会自动纳入。只有内容变化时才提交，每个仓库独立校验。任一来源缺失或为空时跳过公开更新。请只在一台电脑上启用，避免不同电脑相互覆盖。

**在新系统安装或更新任务**　准备好 Python 3、GitHub CLI 和对两个仓库均有写入权限的账户。使用桌面用户操作。若 `gh auth status` 显示尚未登录，先运行 `gh auth login --hostname github.com`。以下命令首次下载或快进更新私有手册，安装定时任务并立即同步。请先确认本机数据是要保留的版本。

```bash
(
    set -e
    umask 077
    gh auth status --hostname github.com
    mkdir -p ~/codex
    dir="$HOME/codex/ubuntu-skills"
    if [ ! -d "$dir" ]; then
        gh repo clone spinor001/ubuntu-skills "$dir"
    else
        git -C "$dir" pull --ff-only
    fi
    bash "$dir/automation/install.sh"
)
```

**检查、手动同步和查看日志**

```bash
systemctl --user is-enabled lianpin-records.timer
systemctl --user list-timers lianpin-records.timer --no-pager
systemctl --user start lianpin-records.service
journalctl --user -u lianpin-records.service -n 10 --no-pager
```

看到 `Verified updated files` 表示已回读校验，`Already synced` 表示没有变化。服务是一次性任务，完成后显示 inactive 属正常情况。脚本分别检查仓库编号、名称及预期可见性，无法确认就停止。若失败，先检查网络、GitHub CLI 登录状态和仓库权限。修复后运行 `systemctl --user reset-failed lianpin-records.service`，再手动同步。无需把令牌写入配置文件。可在私有手册仓库运行 `python3 automation/test-sync.py`，用合成数据离线检查公开输出。

**调整时间**　运行 `systemctl --user edit lianpin-records.timer`，写入以下内容可改成每天 22:30。第一行空的 OnCalendar 用于清除原计划。

```ini
[Timer]
OnCalendar=
OnCalendar=*-*-* 22:30:00
```

保存后运行 `systemctl --user daemon-reload` 和 `systemctl --user restart lianpin-records.timer`，再核对下次执行时间。

**暂停与恢复**　暂停不会删除 GitHub 中已提交的文件和历史。完成数据恢复并检查本机文件后，可用 `systemctl --user enable --now lianpin-records.timer` 重新启用。

```bash
systemctl --user disable --now lianpin-records.timer
systemctl --user stop lianpin-records.service
```

### 7.10 清理重复的输入法托盘图标

右上角同时出现多个键盘或企鹅图标时，先检查 Fcitx5 进程和 GNOME 托盘登记。本机曾只有一个进程，同一个托盘标识却出现了 3 次。刷新 Ubuntu AppIndicators 后只剩 1 次，Fcitx5 进程编号未变，联拼和美式键盘都保留了。

**1. 判断是否重复登记**　在当前桌面用户的终端运行，无需 sudo。

```bash
pgrep -ax fcitx5
busctl --user get-property org.kde.StatusNotifierWatcher /StatusNotifierWatcher \
    org.kde.StatusNotifierWatcher RegisteredStatusNotifierItems |
    grep -o 'org.fcitx.Fcitx5.StatusNotifierItem[^"]*' | sort | uniq -c
gnome-extensions info ubuntu-appindicators@ubuntu.com
```

第二条命令每行开头的数字是同一标识出现的次数。只有一个 Fcitx5 进程、同一标识出现多次且扩展状态为 `ENABLED` 时，才执行第 2 步。次数为 1 时无需刷新。若没有输出、进程有多个或标识不同，先检查托盘来源和 7.6 中的自启动配置，避免误关正常输入法。

**2. 刷新托盘扩展**　其他托盘图标会短暂消失。脚本临时停用扩展，随后恢复原来的禁用列表。保留其他扩展设置，无需重启输入法、卸载软件或清空词库。

```bash
/usr/bin/python3 - <<'PYTHON'
import time
from gi.repository import Gio

settings = Gio.Settings.new("org.gnome.shell")
key = "disabled-extensions"
ext = "ubuntu-appindicators@ubuntu.com"
original = settings.get_user_value(key)
disabled = settings.get_strv(key)
if ext in disabled:
    raise SystemExit("扩展原本已禁用，停止操作")
temporary = disabled + [ext]
try:
    if not settings.set_strv(key, temporary):
        raise SystemExit("无法修改扩展设置")
    Gio.Settings.sync()
    time.sleep(1.6)
finally:
    if settings.get_strv(key) == temporary:
        if original is None:
            settings.reset(key)
        else:
            settings.set_value(key, original)
        Gio.Settings.sync()
PYTHON
```

**3. 验证恢复情况**　等待约 4 秒，重新运行第 1 步。确认只剩一条 Fcitx5 登记，计数为 1，扩展重新显示 `ENABLED`。托盘标识末尾的编号可能变化。再检查输入法组。

```bash
fcitx5-remote -m lianpin
busctl --user call org.fcitx.Fcitx5 /controller org.fcitx.Fcitx.Controller1 InputMethodGroupInfo s Default
```

第一条应输出 `lianpin`，第二条应包含 `keyboard-us` 和 `lianpin`。在普通文本框轻按左 Shift 测试中英文切换。若脚本被强制中断且扩展仍处于禁用状态，运行 `gnome-extensions enable ubuntu-appindicators@ubuntu.com` 恢复托盘。

### 7.11 联拼安装包发布、下载、迁移与卸载

[联拼 v1.0.0 正式版](https://github.com/spinor001/lianpin/releases/tag/v1.0.0) 适用于 Ubuntu 22.04 amd64。可直接下载 [安装包](https://github.com/spinor001/lianpin/releases/download/v1.0.0/fcitx5-lianpin_1.0.0-1_amd64.deb)、[校验文件](https://github.com/spinor001/lianpin/releases/download/v1.0.0/SHA256SUMS) 和 [使用说明](https://github.com/spinor001/lianpin/releases/download/v1.0.0/GUIDE.txt)。安装包与源码版二选一。7.1 和 7.3 的编译、安装步骤仅适用于源码版。

#### 下载、校验和安装

也可用以下命令下载到独立目录。架构或校验不符时停止。已通过旧版 `install.sh` 安装的用户先安装系统包，再按下文迁移，最后重启输入法。

```bash
(
    set -e
    test "$(dpkg --print-architecture)" = amd64
    dir=$(mktemp -d "$HOME/lianpin-download.XXXXXXXX")
    cd "$dir"
    pwd
    base=https://github.com/spinor001/lianpin/releases/download/v1.0.0
    pkg=fcitx5-lianpin_1.0.0-1_amd64.deb
    for f in "$pkg" SHA256SUMS GUIDE.txt; do
        wget -O "$f" "$base/$f"
    done
    sha256sum -c SHA256SUMS
    echo "b60d1f485b6cca4135dcc27771f44d2c08a404222ec5bc253b16d344519c7db8  $pkg" | sha256sum -c -
    sudo apt install "./$pkg"
)
```

后续升级时从[最新发布页](https://github.com/spinor001/lianpin/releases/latest)下载同一版本的包和校验文件，在下载目录校验后用 `sudo apt install ./实际包名.deb` 安装。上面的固定哈希仅适用于 v1.0.0。

#### 从用户级源码版迁移到系统包

旧插件可能优先加载。先保存正在输入的文字，用普通桌面账户执行下列命令。它只移走两个用户级注册文件，保留原插件、输入法组、个人短语和学习记录。记下输出的备份路径。原版 Fcitx5 拼音历史导入另见 7.5，已有联拼记忆无需重复导入。

```bash
(
    set -e
    test "$(dpkg-query -W -f='${Status}' fcitx5-lianpin)" = "install ok installed"
    mkdir -p "$HOME/.local/state/lianpin"
    backup=$(mktemp -d "$HOME/.local/state/lianpin/pre-deb.XXXXXXXX")
    echo "$backup"
    for kind in addon inputmethod; do
        f="$HOME/.local/share/fcitx5/$kind/lianpin.conf"
        if [ -f "$f" ]; then mv "$f" "$backup/$kind.conf"; fi
    done
)
```

#### 启用与验证

首次使用 Fcitx5 时执行 `im-config -n fcitx5`，保存工作后注销再登录。已有 Fcitx5 时从托盘重启输入法即可。运行 `fcitx5-configtool`，必要时取消“仅显示当前语言”，把联拼加入当前组，保留英文键盘，按需将切换快捷键设为左 Shift。包不会自动替换输入法组。缺少配置工具时安装 `fcitx5-config-qt`。

```bash
dpkg-query -W fcitx5-lianpin
fcitx5-remote -m lianpin
grep -F /usr/lib/x86_64-linux-gnu/fcitx5/liblianpin.so "/proc/$(pgrep -u "$USER" -x -n fcitx5)/maps" | head -1
```

预期版本为 `1.0.0-1`，引擎名为 `lianpin`。先在普通文本框激活联拼，再确认加载路径为系统目录。按 7.2 测试左 Shift 和中文选词，按 7.7 测试英文补全。短语示例在 `/usr/share/doc/fcitx5-lianpin/phrases.txt`，复制到个人配置目录时避免覆盖已有文件。

#### 卸载或切回源码版

仅卸载系统包时先切换到可用的其他输入法，从输入法组移除联拼，执行 `sudo apt remove fcitx5-lianpin`，再重启 Fcitx5。个人数据仍在 `~/.local/share/lianpin/` 和 `~/.config/lianpin/`。无需运行 7.4 的其他输入法清理脚本。

如需切回原有源码版，卸载系统包后恢复下列注册文件，再重启 Fcitx5 并重新添加联拼。将路径替换为迁移时输出的实际目录。若已有同名文件，先检查内容，命令不会覆盖它。

```bash
(
    set -e
    backup="$HOME/.local/state/lianpin/pre-deb.XXXXXXXX"
    test -s "$HOME/.local/lib/lianpin/liblianpin.so"
    for kind in addon inputmethod; do
        if [ -f "$backup/$kind.conf" ]; then
            mkdir -p "$HOME/.local/share/fcitx5/$kind"
            cp -n "$backup/$kind.conf" "$HOME/.local/share/fcitx5/$kind/lianpin.conf"
        fi
    done
)
```

#### 维护者发布流程

本次从提交 `b0d05f3` 构建，标签为 `v1.0.0`。本机发布文件在 `~/codex/lianpin/build/releases/v1.0.0/`。以下是发布记录和后续版本检查步骤，已发布的版本无需重复创建。

1. 从目标提交的干净源码运行 `bash compile.sh` 和 `bash isolated.sh`。打包时将插件放到 `/usr/lib/x86_64-linux-gnu/fcitx5/liblianpin.so`，将 addon.conf 的 `@LIB@` 替换为 `liblianpin`，与 inputmethod.conf 分别安装到 `/usr/share/fcitx5/{addon,inputmethod}/lianpin.conf`。仅附带公开短语示例与指南，不打包用户目录、输入记录或密钥。
2. 用 `dpkg-shlibdeps` 检查动态库依赖，补充 Fcitx5、词库和语言模型依赖。准备好 DEBIAN/control 后使用 `dpkg-deb --root-owner-group --build` 构建。用 `dpkg-deb -c` 核对文件清单，执行 APT 模拟安装。用 `dpkg-deb -x` 解包，在隔离的 Fcitx5 会话加载解包插件，核对实际加载路径、输入和重启后的记忆。
3. 在新版本独立发布目录准备好安装包、GUIDE.txt 和发布说明 notes.md。设置新标签、目标提交完整 SHA 和包名，再执行以下命令。发布后重新下载安装包并与本地哈希对照。

```bash
(
    set -e
    : "${tag:?请先设置新标签}" "${commit:?请先设置提交 SHA}" "${pkg:?请先设置 deb 文件名}"
    repo=spinor001/lianpin
    sha256sum "$pkg" > SHA256SUMS
    gh release create "$tag" -R "$repo" --target "$commit" --title "联拼 $tag · Ubuntu 22.04 amd64" --notes-file notes.md "$pkg" GUIDE.txt SHA256SUMS
    check=$(mktemp -d)
    gh release download "$tag" -R "$repo" -D "$check"
    (cd "$check" && sha256sum -c -) < SHA256SUMS
    cmp GUIDE.txt "$check/GUIDE.txt"
    cmp SHA256SUMS "$check/SHA256SUMS"
)
```

## 8. AB13X USB 耳机没有声音

本机使用 PulseAudio。先把音量调低，检查系统是否识别耳机、默认输出和应用实际播放通道。

```bash
cat /proc/asound/cards
pactl get-default-sink
pactl list short sinks
pactl list short sink-inputs
```

- 声卡列表没有 `AB13X` 时，先重新插拔或换 USB 接口。
- 声卡存在但输出列表没有 `AB13X` 时，按下面的步骤重启音频服务。这次故障就属于这种情况。
- 已列出 USB 输出时，直接跳到“切换输出”。空闲时显示 `SUSPENDED` 属于正常现象。

### 重启音频服务

这会短暂中断播放和录音，请避开会议或录音。记录原麦克风并在重启后恢复，避免切换耳机时一并改变录音输入。

```bash
mic=$(pactl get-default-source)
systemctl --user restart pulseaudio.service
sleep 2
if [ -n "$mic" ] && pactl list short sources | cut -f2 | grep -Fxq "$mic"; then
    pactl set-default-source "$mic"
fi
pactl list short sinks
```

### 切换输出并验证

耳机可能显示为模拟立体声或数字立体声。下面按设备名查找可用输出，不依赖插拔后可能变化的编号。确认耳机音量合适后再播放。

```bash
usb=$(pactl list short sinks | awk '/AB13X/ {print $2; exit}')
if [ -n "$usb" ]; then
    pactl set-default-sink "$usb"
    pactl get-sink-volume "$usb"
    pactl get-sink-mute "$usb"
    pactl get-default-sink
else
    echo "未找到 AB13X 输出，请检查 USB 连接和声卡配置。"
fi
```

如已静音，在系统声音设置中解除耳机静音。确认默认输出包含 `AB13X` 后，播放低音量测试音。

```bash
if pactl get-default-sink | grep -q AB13X; then
    paplay --volume=16000 /usr/share/sounds/freedesktop/stereo/audio-volume-change.oga
fi
```

若测试音正常而某个应用仍无声，在该应用选择“系统默认”并重新播放。要切回扬声器，打开“设置 → 声音 → 输出”，选择内置扬声器。

---

## 9. JEPA 高性能模式、RTX 5070、CUDA、自动温控与 8 GiB Swap

本机为 Ubuntu 22.04、18 核 Core Ultra 7 251HX、RTX 5070 Laptop 和约 31 GiB 内存。项目在 `~/JEPA/ppo`，本次部署快照和回退脚本在 `~/.local/state/jepa-rtx.n6sGTjhl`，上一轮 Swap 工具在 `~/.local/state/jepa-opt.sYxEKMea`。这些目录仅在本机存在，克隆手册不会下载项目、权重或备份。以下检查和资源设置使用桌面账户，管理系统 Swap 时才需要管理员认证。

### 9.1 判断瓶颈

```bash
ps -C python -o pid,ppid,nlwp,pcpu,etime,comm --sort=-pcpu | head -20
sensors | grep 'Package id'
cat /sys/devices/system/cpu/cpu0/thermal_throttle/package_throttle_count
powerprofilesctl get
powerprofilesctl list-holds
free -h
cat /proc/pressure/memory
nvidia-smi
```

进程 CPU 占用 100% 大致相当于用满一颗逻辑核心。隔一段时间再读降频计数，看增量。用 `free` 的 available 列结合内存压力判断是否紧张。外接屏会使用独显，判断 CUDA 负载时还要看计算进程和显存。本机沿用原显示连接和 MuJoCo CPU 物理引擎。

### 9.2 保持高性能模式，按温度调节仿真负载

先用 9.1 的命令查看电源模式。若已经显示 `performance`，跳过第一行。当前 JEPA 配置不再请求整机节能，也不会强制覆盖用户之后选择的电源模式。重启后可再次核对。BIOS、风扇和硬件热保护保持原设置。

```bash
powerprofilesctl set performance
powerprofilesctl get
powerprofilesctl list-holds
systemctl --user is-enabled jepa-worker-budget.service
systemctl --user is-active jepa-worker-budget.service
journalctl --user -u jepa-worker-budget.service -n 15 --no-pager
```

**多进程仿真**　用户服务应返回 `enabled` 和 `active`，登录后自动运行。服务文件在 `~/.config/systemd/user/jepa-worker-budget.service`，调度脚本在 `~/.local/lib/jepa/worker_budget.py`。它按本机 CPU 拓扑设置亲和性，给桌面留出两个性能核。只处理本用户在项目目录下、父子命令行相同且加载了 MuJoCo 的 Python 工作进程，脚本名以 `blind_`、`pace_` 或 `pitch_` 开头，排除 `_view.py`。现有匹配进程无需重启。

| CPU 封装温度 | 所有匹配工作进程共享的逻辑核心数 |
|---|---|
| 刚开始工作 | 从 8 核起步，遇高温立即收紧 |
| 达到 86 / 92 / 96°C | 分别最多使用 8 / 6 / 4 核 |
| 持续回落 | 连续 5 次采样允许增加时，每次最多增加 2 核。降至 85°C 可从 4 恢复到 6，83°C 可到 8，80°C 可到 10 |

有负载时约每秒采样一次。日志中 `worker threads` 是匹配线程数，`shared CPUs` 是共享核心数，显示 0 表示本轮未匹配到工作线程。12 个工作进程可以共享 6 核。调度可能延长仿真时间，仍可能短暂超过 90°C，需结合降频计数的增量判断效果。

**OpenMP 仿真**　调用 `env.py` 的 `Env.reset` 或 `Env.step` 时，`jepa_budget.py` 独立调节 OpenMP 线程。约每 0.5 秒更新，超过 3 秒无活动的进程不参与分配。常温总预算最多 14 线程，单进程最多 12，受可用核心和原线程上限约束。达到 90°C 后总预算最多 8，低于 84°C 恢复。仅对单次启动关闭此机制，可在原命令前加 `JEPA_ADAPTIVE=0`，多进程调度服务仍会运行。

### 9.3 RTX 5070 回放渲染与 CUDA 推理

**独显回放**　已打开的窗口继续使用原显卡。等窗口正常关闭后，在桌面终端选一个启动器运行，避免重复启动相同服务。

```bash
cd ~/JEPA/ppo
./pitch_view.sh
# 如需查看 Stride，改用 ./stride_view.sh
nvidia-smi
```

检测到 `/dev/nvidia0` 时，两个启动器仅为回放服务设置 `__NV_PRIME_RENDER_OFFLOAD=1` 和 `__GLX_VENDOR_LIBRARY_NAME=nvidia`。可把 `systemctl --user show jepa-pitch-view -p MainPID` 的进程号与 `nvidia-smi` 图形进程对照。Stride 对应 `jepa-stride-view`。隔离场景已验证 NVIDIA 渲染器。无需切换整机显卡。

**模型推理**　新启动的 `sixth_train.py serve` 对 `pace8`、`blind9`、`crux` 默认按每次请求的输入条数选设备。小于 64 条使用 CPU，达到 64 条且 CUDA 可用时加载 GPU 模型。单条请求实测在 CPU 上更快。GPU 模型会留在显存中，后续小批次仍用 CPU。CUDA 不可用或显存不足时回退到 CPU。训练沿用原有 CUDA 路径。

| 加在原启动命令前的变量 | 用途 |
|---|---|
| `JEPA_INFER_DEVICE=auto` | 按批量选择，适用于上述三个模型 |
| `JEPA_INFER_DEVICE=cuda` | 小批次也优先用 CUDA，便于对照 |
| `JEPA_INFER_DEVICE=cpu` | 固定 CPU 推理，便于复现 |
| `JEPA_SERVE_THREADS=2` | 保持 wm-python.sh 的 serve 默认值，OpenMP 和 MKL 各 2 线程，OpenBLAS 为 1 |

未指定 `JEPA_INFER_DEVICE` 时，Crux 仍接受 `JEPA_CRUX_CUDA=1` 或 `0`。父程序启动推理服务时会继承环境变量，例如在项目目录执行 `export JEPA_INFER_DEVICE=auto`，再从同一终端按原流程启动任务。结束后用 `unset JEPA_INFER_DEVICE` 清除覆盖。不要重复启动写入同一目录的实验。

**验证范围**　PACE 和 Blind 已用 1、64、1 条连续请求对照 CPU，动作编号一致，特征在浮点容差内。用 `nvidia-smi --query-compute-apps=pid,process_name,used_memory --format=csv` 查看计算进程。短请求可能在采样间隔内完成。

正式闭环仿真继续用 CPU 版 MuJoCo 3.2.7。独立环境的 MuJoCo Warp 4.2.0 在固定控制量下并行运行 128 个世界，合计约 34.6 万物理步/秒。该测试未覆盖闭环反馈、长期稳定性或任务成功率，不能据此估算整套仿真的加速比。

### 9.4 按需回退与核对

- 仅恢复桌面默认显卡，在项目目录运行 `JEPA_VIEW_GPU=intel ./pitch_view.sh`，或同样指定变量启动 `./stride_view.sh`。
- 仅恢复 CPU 推理，在原启动命令前加 `JEPA_INFER_DEVICE=cpu`。
- 仅停用多进程调度，执行 `systemctl --user disable --now jepa-worker-budget.service`。服务正常退出时恢复仍由它管理的线程亲和性。重新启用用 `systemctl --user enable --now jepa-worker-budget.service`。

**回退本次部署**　先等当前实验结束，核对本机快照。下列检查全部一致时没有输出。若有差异，先比较 `before/`、`after/` 和现有文件，保留后续修改。

```bash
(
    set -e
    cd ~/JEPA/ppo
    d="$HOME/.local/state/jepa-rtx.n6sGTjhl"
    for f in pitch_view.sh stride_view.sh sixth_train.py jepa_budget.py; do
        cmp "$f" "$d/after/$f"
    done
    cmp ~/.local/lib/jepa/worker_budget.py "$d/after/worker_budget.py"
    cmp ~/.config/systemd/user/jepa-worker-budget.service "$d/after/jepa-worker-budget.service"
    bash -n "$d/rollback.sh"
)
```

确认需要完整回退后才运行以下命令。脚本已检查语法，未在运行中的实验上执行。它会停用并移走调度服务和脚本，恢复四个项目文件。服务文件或调度脚本有变化时会提前退出，项目文件有变化时会跳过该文件并报告，可能只完成部分回退。

```bash
bash "$HOME/.local/state/jepa-rtx.n6sGTjhl/rollback.sh"
powerprofilesctl get
powerprofilesctl list-holds
systemctl --user is-active jepa-worker-budget.service
```

回退后服务应不再活动。脚本不更改 Swap、模型或当前电源档位，但旧版 `jepa_budget.py` 会在新任务过热时再次请求整机节能。若需维持高性能模式，优先选择上面的单项回退。上一轮 `jepa-opt.sYxEKMea` 的项目快照更早，不要直接用它覆盖当前代码。

### 9.5 8 GiB Swap 的启用、验证与停用

本机已启用 `/jepaswap`，由系统单元 `/etc/systemd/system/jepaswap.swap` 管理，开机通过 `swap.target` 启动。无需在 `/etc/fstab` 重复添加。Swap 为内存紧张时提供缓冲，频繁换页仍可能拖慢仿真。

```bash
swapon --show
free -h
stat -c '%U %G %a %s' /jepaswap
systemctl is-active jepaswap.swap
systemctl is-enabled jepaswap.swap
systemctl list-dependencies swap.target | grep jepaswap
```

应看到约 8 GiB、`root root 600 8589934592`、`active` 和 `enabled`。下次正常重启后可重复检查，无需为此中断正在运行的任务。

**首次创建**　仅在没有其他活动 Swap、根分区为 ext4、可用空间大于 24 GiB 且文件和单元都不存在时运行。本机脚本以低 I/O 优先级分配 8192 MiB，设置权限、初始化 Swap、启动并启用系统单元。先核对脚本内容，已有文件时不要覆盖。

```bash
d="$HOME/.local/state/jepa-opt.sYxEKMea"
cat "$d/enable-swap.sh"
```

```bash
sudo bash "$HOME/.local/state/jepa-opt.sYxEKMea/enable-swap.sh"
```

**仅停用本次 Swap**　先等高内存任务结束，用 `free -h` 和 `swapon --show` 确认可用内存足以容纳已用交换数据并留有余量。停止失败时保留文件和单元，检查内存压力。以下命令保留磁盘文件，仍占约 8 GiB。

```bash
sudo systemctl stop jepaswap.swap && sudo systemctl disable jepaswap.swap
swapon --show
```

保留文件时，执行 `sudo systemctl enable --now jepaswap.swap` 即可重新启用，再按本节开头验证。

## 10. Codex 最大上下文与自动压缩

### 10.1 适用范围和计算方法

2026-12-22 本机模型目录中，`gpt-6.3-astra` 的默认窗口为 272,000 Token，标称最大窗口为 872,000 Token。本次按标称上限预留 15%，即 130,800 Token，自动压缩阈值为 **872,000 × 85% = 741,200 Token**。统计范围为整个活动上下文，包含前缀。

本机模型目录另列出 95% 的有效窗口比例。按此比例估算，可用窗口为 828,400 Token，距阈值还有 87,200 Token。15% 是相对于标称上限计算的。配置值已通过 Codex 应用服务读取验证，尚未通过长会话实测压缩触发点。

这是用户级全局设置，切换模型时不会按新模型的上限自动重算。换模型或升级客户端后，先核对所选模型的限制。以下命令只读取本机缓存中的相关字段。

```bash
python3.12 - <<'PYMODEL'
import json
from pathlib import Path
models = json.loads((Path.home()/".codex/models_cache.json").read_text())["models"]
m = next(m for m in models if m["slug"] == "gpt-6.3-astra")
print({k: m.get(k) for k in ("slug", "context_window", "max_context_window", "effective_context_window_percent")})
PYMODEL
```

### 10.2 持久化设置与验证

本机已配置，无需重复写入。其他时间修改前先备份，并记下输出路径。

```bash
(
    set -e
    cfg="$HOME/.codex/config.toml"
    backup=$(mktemp "$cfg.bak-context.XXXXXXXX")
    cp "$cfg" "$backup"
    echo "$backup"
)
```

打开 `~/.codex/config.toml`，在第一个 TOML 表头之前设置以下三个顶层键。已有同名键时修改原值，避免重复定义。保留其他配置。参见 [Codex 配置参考](https://developers.openai.com/codex/config-reference/)。

```toml
model_context_window = 872000
model_auto_compact_token_limit = 741200
model_auto_compact_token_limit_scope = "total"
```

保存后执行以下检查。应显示三个配置值和“Codex 配置读取成功”。等正在执行的任务结束后再完全退出并重新打开 Codex，新建会话查看上下文用量。旧会话已经压缩的内容不会因为扩大窗口自动恢复。

```bash
grep -E '^model_(context_window|auto_compact_token_limit(_scope)?) *=' ~/.codex/config.toml
codex features list >/dev/null && echo 'Codex 配置读取成功'
```

### 10.3 回退并保留后续改动

本次操作前的备份为 `~/.codex/config.toml.bak-context-20261222-204636`。已核对该备份未设置上述三个键。备份仅保存在本机。

**优先局部回退**　按 10.2 备份当前文件，在编辑器中只删除上述三行顶层配置，保存后重新执行验证命令。此时 grep 应无输出，Codex 仍应能读取配置。重新打开客户端后，由模型默认值或其他生效的配置层决定窗口与压缩策略。

**完整回退**　仅在确认没有其他需要保留的改动时使用。以下命令先比较删除三项设置后的文件与原备份，任何其他差异都会阻止覆盖。它会另外保存回退前的文件。

```bash
(
    set -e
    cfg="$HOME/.codex/config.toml"
    old="$cfg.bak-context-20261222-204636"
    test -s "$old"
    { printf '%s\n' 'model_context_window = 872000' 'model_auto_compact_token_limit = 741200' 'model_auto_compact_token_limit_scope = "total"' ''; cat "$old"; } |
        cmp -s - "$cfg" || { echo '配置布局或内容已变化，请按上文局部回退'; exit 1; }
    saved=$(mktemp "$cfg.before-restore.XXXXXXXX")
    cp "$cfg" "$saved"
    echo "$saved"
    install -m 600 "$old" "$cfg"
    cmp "$old" "$cfg"
    codex features list >/dev/null
)
```

---

后续新增操作时，按“适用环境 → 操作步骤 → 验证结果 → 恢复方法”记录。不要写入密码、令牌或私人文件内容。
