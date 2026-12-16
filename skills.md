# Ubuntu 常用操作手册

按 **Ctrl + Alt + T** 打开终端。以下命令适用于本机 Ubuntu 22.04、GNOME 和 X11，均以当前用户运行，无需 sudo。按需选择代码块，恢复命令只在需要撤销时执行。

## 1. 调整笔记本内屏亮度

本机内屏为 `eDP-1`，常用亮度系数为 **0.75**。这是软件调光，数值越小画面越暗。它不会改变系统亮度滑块的读数，0.75 也不代表面板的实际发光亮度为 75%。

### 临时调节

先确认会话类型和正在使用的屏幕。如果第一行是 `wayland`，请勿使用下面的 X11 调光命令。如果内屏名称不同，请替换命令中的 `eDP-1`。

```bash
echo "$XDG_SESSION_TYPE"
xrandr --listmonitors
```

立即应用。想再暗一些可把 0.75 改为 0.65，想亮一些可改为 0.85。只执行这条命令不会更改登录默认值。

```bash
xrandr --output eDP-1 --brightness 0.75
```

查看内屏当前系数，预期显示 `Brightness: 0.75`。

```bash
xrandr --verbose | awk '/^eDP-1 connected/{panel=1} panel && /Brightness:/{print; exit}'
```

### 设置重启登录后的默认亮度

本机已配置。需要修改或重建时，先用上面的临时命令试出合适的值，再修改下面第一行并整段执行。此操作会覆盖专用的自启动文件。

```bash
level=0.75
mkdir -p "$HOME/.config/autostart"
file="$HOME/.config/autostart/edp-brightness.desktop"
cat > "$file" <<DESKTOP
[Desktop Entry]
Type=Application
Name=内屏亮度 $level
Exec=/usr/bin/xrandr --output eDP-1 --brightness $level
X-GNOME-Autostart-enabled=true
X-GNOME-Autostart-Delay=5
DESKTOP
desktop-file-validate "$file" && gio launch "$file"
```

验证时，注销并重新登录 X11 桌面，等约 5 秒，再查看内屏系数。登录前的启动画面不受影响。若亮度又变了，先检查自启动文件里的 `Exec` 行，再确认内屏名称。

### 取消自动调光并恢复原画面

把自启动文件移出自动启动目录，保留备份，再把软件系数恢复为 1.0。

```bash
mv -i ~/.config/autostart/edp-brightness.desktop ~/.config/edp-brightness.desktop.bak
xrandr --output eDP-1 --brightness 1.0
```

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

## 3. 只保留 Clash Verge 的托盘图标

本机已安装用户服务 `hide-clash-dock`，依赖脚本 `~/.local/bin/hide-clash-dock`，仅适用于 X11。此规则也可能让窗口从 Alt + Tab 列表消失。

1. 如果图标已固定在左侧，右键选择从收藏夹移除。
2. 启用规则并检查状态，输出 `active` 表示服务正在运行。
3. 以后从右上角托盘打开 Clash Verge。

```bash
systemctl --user enable --now hide-clash-dock.service
systemctl --user is-active hide-clash-dock.service
```

恢复显示时先停用规则，再注销并重新登录，让窗口重新创建。需要常驻图标时，右键图标并添加到收藏夹。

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

---

后续新增操作时，按“适用环境 → 操作步骤 → 验证结果 → 恢复方法”记录。不要写入密码、令牌或私人文件内容。
