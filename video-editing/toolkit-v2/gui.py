import json
import sys
from datetime import datetime
from pathlib import Path

from PySide6.QtCore import QProcess
from PySide6.QtWidgets import (QApplication, QWidget, QVBoxLayout, QHBoxLayout,
    QPushButton, QPlainTextEdit, QFileDialog, QMessageBox, QLabel)

ROOT = Path(__file__).resolve().parent
MODELS = Path.home() / '.local/share/video-editing'


def launch(project=None):
    app = QApplication(sys.argv[:1])
    window = QWidget()
    window.setWindowTitle('视频剪辑工具 V2.0')
    window.setStyleSheet("""
        QWidget {background:#141920;color:#e4ebf5;font-size:15px}
        QLabel#title {font-size:23px;font-weight:bold}
        QLabel#status {color:#89d9c8}
        QPushButton {background:#283443;padding:10px 14px;border-radius:6px}
        QPushButton:hover {background:#3a5168}
        QPushButton#render {background:#66ddc3;color:#101d24;font-weight:bold}
        QPlainTextEdit {background:#0d1219;border:1px solid #364457;
                        border-radius:7px;padding:10px;font:15px monospace}
    """)
    layout = QVBoxLayout(window)
    layout.setContentsMargins(22, 20, 22, 20)
    layout.setSpacing(12)
    title = QLabel('视频剪辑   /   V2.0')
    title.setObjectName('title')
    layout.addWidget(title)
    toolbar = QHBoxLayout()
    layout.addLayout(toolbar)
    layout.addWidget(QLabel('工程 JSON    ·    视频按顺序拼接，音频按 offset 叠加，时间单位为秒'))
    editor = QPlainTextEdit()
    if project:
        editor.setPlainText(Path(project).read_text())
    layout.addWidget(editor, 4)
    actions = QHBoxLayout()
    layout.addLayout(actions)
    status = QLabel('就绪')
    status.setObjectName('status')
    layout.addWidget(status)
    log = QPlainTextEdit()
    log.setReadOnly(True)
    log.setPlaceholderText('任务日志与输出路径')
    layout.addWidget(log, 1)
    process = QProcess(window)
    process.setProcessChannelMode(QProcess.MergedChannels)
    process.readyReadStandardOutput.connect(
        lambda: log.appendPlainText(bytes(process.readAllStandardOutput()).decode(errors='replace')))
    process.finished.connect(lambda code, state: status.setText(
        '任务完成' if code == 0 and state == QProcess.NormalExit else '任务失败，请查看日志'))
    process.errorOccurred.connect(lambda _: status.setText(process.errorString()))

    def run(command, *args):
        log.clear()
        status.setText('执行中…')
        if command in ('extract', 'separate', 'subtitles'):
            log.appendPlainText(f'目标位置  {args[1]}')
        process.start(sys.executable, [str(ROOT / 'main.py'), command, *map(str, args)])

    def load():
        path, _ = QFileDialog.getOpenFileName(window, '打开工程', '', 'JSON (*.json)')
        if path:
            editor.setPlainText(Path(path).read_text())

    def media(kind):
        path, _ = QFileDialog.getOpenFileName(window, '选择本地素材')
        if not path:
            return
        if kind in ('video', 'audio'):
            plan = json.loads(editor.toPlainText() or '{}')
            plan.setdefault(kind, []).append({'file': path, 'speed': 1})
            plan['confirmed'] = False
            editor.setPlainText(json.dumps(plan, ensure_ascii=False, indent=2))
        elif kind == 'preview':
            run(kind, path)
        else:
            src = Path(path)
            dest = src.parent / 'output'
            dest.mkdir(exist_ok=True)
            stem = dest / (src.stem + datetime.now().strftime('_%Y%m%d_%H%M%S_%f'))
            if kind == 'subtitles':
                run(kind, src, str(stem)+'.srt', '--model', MODELS/'whisper-small')
            elif kind == 'separate':
                run(kind, src, stem, '--repo', MODELS/'htdemucs')
            else:
                run(kind, src, str(stem)+'.wav')

    def export():
        plan = json.loads(editor.toPlainText())
        if QMessageBox.question(window, '确认', '已人工核对所有剪辑点及轨道？',
                                QMessageBox.Yes | QMessageBox.No, QMessageBox.No) != QMessageBox.Yes:
            return
        path, _ = QFileDialog.getSaveFileName(window, '保存确认工程', 'project.json', 'JSON (*.json)')
        if path:
            plan['confirmed'] = True
            Path(path).write_text(json.dumps(plan, ensure_ascii=False, indent=2))
            run('render', path)

    def button(row, label, callback):
        def invoke():
            if process.state() != QProcess.NotRunning:
                status.setText('请等待当前任务完成')
                return
            try:
                callback()
            except Exception as exc:
                QMessageBox.warning(window, '错误', str(exc))
        widget = QPushButton(label)
        widget.clicked.connect(invoke)
        row.addWidget(widget)
        return widget

    button(toolbar, '打开工程', load)
    for label, kind in [('添加视频','video'), ('添加音频','audio'), ('0.25× 预览','preview'),
                        ('提取原声','extract'), ('生成字幕','subtitles'), ('人声分离','separate')]:
        button(toolbar, label, lambda k=kind: media(k))
    actions.addWidget(QLabel('本地处理    ·    字幕和分离音轨保存到素材旁的 output 目录'))
    actions.addStretch()
    button(actions, '确认并渲染', export).setObjectName('render')
    window.resize(1000, 760)
    window.show()
    app.exec()
