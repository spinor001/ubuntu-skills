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

## 桌面使用与验证

- 运行 `./start.sh` 或 `./start.sh /绝对路径/工程.json`。推荐工程内素材使用绝对路径。启动脚本会切换到工具目录。
- “提取原声”“生成字幕”“人声分离”分别选择本地文件，输出至该素材旁的 output 目录。字幕采用 Whisper Small，分离采用 HTDemucs。生成字幕后人工校对，再把 SRT 文件路径写入工程的 subtitle 字段。分离的 WAV 可用“添加音频”加入时间轴。
- 已安装 AI 依赖时，可单独运行 `.venv/bin/python models.py` 配置模型。模型目录分别为 ~/.local/share/video-editing/whisper-small 和 ~/.local/share/video-editing/htdemucs。只加载可信来源的模型。
- Ubuntu 22.04、Python 3.10 测试。运行 `.venv/bin/python -m unittest -v` 执行 7 项合成回归测试，不要求安装 AI。另以 7 秒合成视频、英文语音和正弦波做本地集成检查，自动化调用 8 个 GUI 按钮，模拟文件选择和确认框，预览使用虚拟音视频输出。英文样句转写与输入一致，分离得到两条非静音 WAV，720p 带字幕成片音画流时长差为 0。未评估真实素材上的识别率、分离质量与听感。
