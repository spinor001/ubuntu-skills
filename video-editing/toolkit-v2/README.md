# Video Editing Toolkit V2.0（基础版）

Ubuntu 本地运行，GUI/CLI/Skill 使用同一个 engine.render(plan)。保留 V1.3 公式及 V1.4 人工确认原则。

## 安装
`bash install.sh` 创建 .venv 并安装 GUI；`bash install.sh --ai` 额外安装 CPU 版 PyTorch、Whisper、Demucs 并下载模型至 ~/.local/share/video-editing（仅下载模型，不上传媒体）。基础 CLI 仅需 Python 3、FFmpeg/FFprobe。

## 使用
```bash
./start.sh
python3 main.py render plan.json
python3 main.py batch plan1.json plan2.json
python3 main.py preview input.mp4
python3 main.py extract input.mp4 original.wav
python3 main.py library /path/to/media
.venv/bin/python main.py separate input.mp4 new_stems_dir --repo /local/demucs-models --model htdemucs
.venv/bin/python main.py subtitles rendered.mp4 rendered.srt --model /local/whisper-model
python3 -m unittest -v
```

时间轴采用秒，视频按列表顺序拼接；音频独立按 offset 叠加，空音轨生成静音。`start/end/speed/reverse` 可各自配置，音频另有 `volume/fade_in/fade_out/offset`，视频另有 `crop/delogo` 矩形 `[x,y,w,h]`（先裁剪后去标志，后者坐标相对裁剪后的图像）。必须人工确认 `confirmed:true`。`height` 为 720 或 1080，默认 16:9，可用 `width` 指定 4:3；等比缩放补边。`style` 可选 natural/cinema/retro/mono/bright/soft。`dehaze:true` 当前仅做对比度/饱和度增强，并非物理去雾。输出默认源文件目录/output/原始名_YYYYMMDD_HHMMSS_微秒.mp4，不覆盖文件。

音频短于画面补静音，长于画面需明确 `allow_end_trim:true`（先确认不会丢失有效对话）。`tail` 仅适用于一条独立对话音轨，`seconds/speed/crossfade` 按实际素材设置；补偿公式 p=A/(T-B/q+C)，边界微调默认最多 50ms。`copy_video:true` 仅适用于原始完整 H264 视频，不设尺寸、帧率、风格等。

自动字幕应对最终时间轴音频生成，并人工校对；将已对齐最终时间轴的 SRT 路径写入 `subtitle` 后渲染为可开关 MP4 字幕。默认无字幕。原声提取是无损 PCM 解码输出，人声分离为可选 Demucs 本地模型调用；分离结果可加入音频轨。GUI 为工程 JSON 编辑器、素材选择、预览和渲染日志，不是完整拖拽多轨编辑器。素材库目前是本地文件递归索引，不包含内置版权音乐或 SQLite 数据库。

去文字使用人工指定区域 delogo，不能真实恢复遮挡细节；不提供身份还原。倒放每段限制 30 秒且仍可能消耗大量内存；非零起始时间戳、可变帧率及非方形像素未经完整验证。音画流时长差 <=25ms 只是技术校验，不代表口型同步。真人听感和逐句口型同步需人工复核。批处理逐工程运行，单项失败继续后续且返回非零状态。全部媒体留在本地，不提交媒体到仓库。

## 目录设置与批处理

1. 在窗口顶部选择素材文件夹和默认输出文件夹，设置会保存在本机。“重置”恢复默认值，不会删除任何文件。未配置时从系统视频目录选素材，结果保存到各源文件旁的 output 文件夹。剪辑工程内的 output_dir 优先，CLI 不读取桌面设置。
2. 在“批量处理”中用“打开视频（多选）”选择文件，或用“打开视频文件夹”扫描目录。“导入素材目录”读取上方指定的素材目录。可勾选“包含子目录”，扫描时跳过隐藏项、符号链接、下级 output 和已配置的输出子目录。相同路径只加入一次。
3. 勾选要处理的条目。双击文件名慢速预览，点选一行后可打开所在文件夹。选择逐个导出 MP4、提取原声、生成字幕或人声分离，再点击“开始处理”。单项失败会继续处理后续文件。清空列表不会删除源文件。
4. MP4 批量导出按完整视频逐个处理，默认 1080p、24 fps、16:9 等比补边，原声同步变速或倒放。无音轨时补静音，超出画面的音频在确认后裁掉。倒放仍限 30 秒。需要拼接时切换到“剪辑工程”，添加视频和音频也支持多选。

## 桌面使用与验证

- 运行 `./start.sh` 或 `./start.sh /绝对路径/工程.json`。推荐工程内素材使用绝对路径。启动脚本会切换到工具目录。
- “提取原声”“生成字幕”“人声分离”分别选择本地文件，输出至默认输出目录，未设置时使用该素材旁的 output 目录。字幕采用 Whisper Small，分离采用 HTDemucs。生成字幕后人工校对，再把 SRT 文件路径写入工程的 subtitle 字段。分离的 WAV 可用“添加音频”加入时间轴。
- 已安装 AI 依赖时，可单独运行 `.venv/bin/python models.py` 配置模型。模型目录分别为 ~/.local/share/video-editing/whisper-small 和 ~/.local/share/video-editing/htdemucs。只加载可信来源的模型。
- Ubuntu 22.04、Python 3.10 测试。运行 `.venv/bin/python -m unittest -v` 执行 9 项合成回归测试（无 PySide6 时跳过 GUI 项），不要求安装 AI。另以 7 秒合成视频、英文语音和正弦波做本地集成检查，自动化调用 8 个 GUI 按钮，模拟文件选择和确认框，预览使用虚拟音视频输出。英文样句转写与输入一致，分离得到两条非静音 WAV，720p 带字幕成片音画流时长差为 0。未评估真实素材上的识别率、分离质量与听感。
