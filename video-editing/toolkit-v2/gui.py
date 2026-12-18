import json
import sys
from media_batch import VIDEO, videos
from pathlib import Path

from PySide6.QtCore import QProcess, QSettings, Qt, QUrl, QStandardPaths
from PySide6.QtGui import QDesktopServices
from PySide6.QtWidgets import (QApplication, QWidget, QVBoxLayout, QHBoxLayout,
    QPushButton, QPlainTextEdit, QFileDialog, QMessageBox, QLabel, QTabWidget, QComboBox, QCheckBox, QDoubleSpinBox,
    QListWidget, QListWidgetItem, QLineEdit)

ROOT = Path(__file__).resolve().parent
FILTER = '视频 (' + ' '.join('*'+s for s in sorted(VIDEO)) + ');;全部文件 (*)'


def launch(project=None):
    app = QApplication(sys.argv[:1])
    app.setApplicationDisplayName('修狗剪辑')
    app.setDesktopFileName('video-editing-v2')
    window = create_window(project)
    window.show()
    app.exec()


def create_window(project=None):
    window = QWidget()
    settings = QSettings('VideoEditing', 'Toolkit')
    home = QStandardPaths.writableLocation(QStandardPaths.MoviesLocation) or str(Path.home())

    def folder(key):
        return settings.value(key, '', type=str)

    window.setWindowTitle('修狗剪辑 V2.0')
    window.setStyleSheet("""
        QWidget {background:#141920;color:#e4ebf5;font-size:15px}
        QLabel#title {font-size:23px;font-weight:bold}
        QLabel#status {color:#89d9c8}
        QPushButton {background:#283443;padding:10px 14px;border-radius:6px}
        QPushButton:hover {background:#3a5168}
        QPushButton#render {background:#66ddc3;color:#101d24;font-weight:bold}
        QTabBar::tab {padding:9px 20px;background:#283443}
        QTabBar::tab:selected {color:#66ddc3;border-bottom:2px solid #66ddc3}
        QComboBox,QDoubleSpinBox,QLineEdit {padding:5px;background:#202935}
        QListWidget,QPlainTextEdit {background:#0d1219;border:1px solid #364457;
                        border-radius:7px;padding:10px;font:15px monospace}
    """)
    layout = QVBoxLayout(window)
    layout.setContentsMargins(22, 20, 22, 20)
    layout.setSpacing(12)
    title = QLabel('修狗剪辑   /   V2.0')
    title.setObjectName('title')
    layout.addWidget(title)
    tabs = QTabWidget()
    panel = QWidget()
    batch_page = QVBoxLayout(panel)
    tabs.addTab(panel, '批量处理')
    project_page = QWidget()
    project_layout = QVBoxLayout(project_page)
    tabs.addTab(project_page, '剪辑工程')
    toolbar = QHBoxLayout()
    project_layout.addLayout(toolbar)
    project_layout.addWidget(QLabel('工程 JSON    ·    视频按顺序拼接，音频按 offset 叠加，时间单位为秒'))
    editor = QPlainTextEdit()
    if project:
        editor.setPlainText(Path(project).read_text())
        tabs.setCurrentIndex(1)
    project_layout.addWidget(editor, 4)
    actions = QHBoxLayout()
    project_layout.addLayout(actions)
    status = QLabel('就绪')
    status.setObjectName('status')

    log = QPlainTextEdit()
    log.setReadOnly(True)
    log.setPlaceholderText('任务日志与输出路径')
    log.setMaximumBlockCount(1500)
    process = QProcess(window)
    process.setProcessChannelMode(QProcess.MergedChannels)
    process.readyReadStandardOutput.connect(
        lambda: log.appendPlainText(bytes(process.readAllStandardOutput()).decode(errors='replace')))
    def finished(code, state):
        tabs.setEnabled(True)
        status.setText('任务完成' if code == 0 and state == QProcess.NormalExit
                       else '存在失败项，请查看日志')

    process.finished.connect(finished)
    process.errorOccurred.connect(lambda _: tabs.setEnabled(True))
    process.errorOccurred.connect(lambda _: status.setText(process.errorString()))

    def run(command, *args, job=None):
        tabs.setEnabled(False)
        log.clear()
        status.setText('执行中…')
        if job is not None:
            process.start(sys.executable, [str(ROOT / 'media_batch.py')])
            process.write(json.dumps(job).encode())
            process.closeWriteChannel()
        else:
            process.start(sys.executable, [str(ROOT / 'main.py'), command, *map(str, args)])

    def load():
        path, _ = QFileDialog.getOpenFileName(window, '打开工程', '', 'JSON (*.json)')
        if path:
            editor.setPlainText(Path(path).read_text())

    def media(kind):
        start = folder('media') or home
        if kind == 'preview':
            path, _ = QFileDialog.getOpenFileName(window, '选择预览素材', start)
            if path:
                run(kind, path)
            return
        paths, _ = QFileDialog.getOpenFileNames(window, '选择本地素材', start)
        if not paths:
            return
        if kind in ('video', 'audio'):
            plan = json.loads(editor.toPlainText() or '{}')
            plan.setdefault(kind, []).extend({'file': path, 'speed': 1} for path in paths)
            plan['confirmed'] = False
            editor.setPlainText(json.dumps(plan, ensure_ascii=False, indent=2))
        else:
            run(kind, job=dict(command=kind, paths=paths, output=folder('output')))

    def export():
        plan = json.loads(editor.toPlainText())
        if QMessageBox.question(window, '确认', '已人工核对所有剪辑点及轨道？',
                                QMessageBox.Yes | QMessageBox.No, QMessageBox.No) != QMessageBox.Yes:
            return
        path, _ = QFileDialog.getSaveFileName(window, '保存确认工程', 'project.json', 'JSON (*.json)')
        if path:
            if folder('output') and not plan.get('output_dir'):
                plan['output_dir'] = folder('output')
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
    actions.addWidget(QLabel('工程内 output_dir 优先于默认输出文件夹'))
    actions.addStretch()
    button(actions, '确认并渲染', export).setObjectName('render')
    def directory_row(key, label, fallback):
        row = QHBoxLayout()
        layout.addLayout(row)
        field = QLineEdit(folder(key))
        field.setReadOnly(True)
        field.setPlaceholderText(fallback)
        row.addWidget(QLabel(label))
        row.addWidget(field)

        def save(value):
            settings.setValue(key, value)
            settings.sync()
            field.setText(value)
            status.setText('目录设置已保存')

        def choose():
            directory = QFileDialog.getExistingDirectory(window, label, folder(key) or home)
            if directory:
                save(directory)

        def reveal():
            path = folder(key)
            if not path:
                if key == 'output' and queue.currentItem():
                    path = str(Path(queue.currentItem().text()).parent/'output')
                else:
                    path = home if key == 'media' else ''
            if not path or not Path(path).is_dir():
                raise ValueError('请先设置目录，或选中已有输出的视频')
            QDesktopServices.openUrl(QUrl.fromLocalFile(path))

        button(row, '选择', choose)
        button(row, '打开', reveal)
        button(row, '重置', lambda: save(''))

    directory_row('media', '素材文件夹', home)
    directory_row('output', '默认输出到', '每个源文件旁的 output 文件夹')
    layout.addWidget(tabs, 5)
    imports = QHBoxLayout()
    batch_page.addLayout(imports)
    recursive = QCheckBox('包含子目录')
    queue = QListWidget()
    batch_page.addWidget(queue, 1)
    count = QLabel()
    selection = QHBoxLayout()
    batch_page.addLayout(selection)
    selection.addWidget(count)
    selection.addStretch()

    def selected():
        return [queue.item(i).text() for i in range(queue.count())
                if queue.item(i).checkState() == Qt.Checked]

    def update_count():
        count.setText(f'已勾选 {len(selected())} / {queue.count()}')

    queue.itemChanged.connect(update_count)
    update_count()

    def add(paths):
        known = {queue.item(i).text() for i in range(queue.count())}
        added = 0
        for path in paths:
            path = str(Path(path).resolve())
            if path in known:
                continue
            known.add(path)
            item = QListWidgetItem(path)
            item.setToolTip(path)
            item.setCheckState(Qt.Checked)
            queue.addItem(item)
            added += 1
        update_count()
        status.setText(f'新增 {added} 个视频，重复路径已跳过')

    def preview_item(item):
        if process.state() == QProcess.NotRunning:
            run('preview', item.text())

    queue.itemDoubleClicked.connect(preview_item)
    queue.setToolTip('勾选要处理的视频，双击文件名以 0.25 倍速预览')

    def files():
        paths, _ = QFileDialog.getOpenFileNames(window, '打开视频', folder('media') or home, FILTER)
        if paths:
            add(paths)

    def scan(use_default=False):
        directory = (folder('media') or home) if use_default else QFileDialog.getExistingDirectory(
            window, '打开视频文件夹', folder('media') or home)
        if directory:
            add(videos(directory, folder('output'), recursive.isChecked()))

    def check_all(state):
        queue.blockSignals(True)
        for i in range(queue.count()):
            queue.item(i).setCheckState(state)
        queue.blockSignals(False)
        update_count()

    def clear():
        queue.clear()
        update_count()

    def open_source():
        if not queue.currentItem():
            raise ValueError('请先点选一行视频')
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(Path(queue.currentItem().text()).parent)))

    button(imports, '打开视频（多选）', files)
    button(imports, '打开视频文件夹', scan)
    button(imports, '导入素材目录', lambda: scan(True))
    imports.addWidget(recursive)
    imports.addStretch()
    button(selection, '所在文件夹', open_source)
    button(selection, '全选', lambda: check_all(Qt.Checked))
    button(selection, '全不选', lambda: check_all(Qt.Unchecked))
    button(selection, '清空列表', clear)
    options = QHBoxLayout()
    batch_page.addLayout(options)
    mode = QComboBox()
    for name, key in [('逐个导出 MP4','render'), ('提取原声','extract'),
                      ('生成字幕','subtitles'), ('人声分离','separate')]:
        mode.addItem(name, key)
    options.addWidget(mode)
    height = QComboBox()
    height.addItems(['1080p', '720p'])
    style = QComboBox()
    for name, key in [('自然','natural'), ('电影','cinema'), ('复古','retro'),
                      ('黑白','mono'), ('明亮','bright'), ('柔和','soft')]:
        style.addItem(name, key)
    speed = QDoubleSpinBox()
    speed.setRange(.25, 4)
    speed.setSingleStep(.25)
    speed.setValue(1)
    speed.setSuffix(' ×')
    reverse = QCheckBox('倒放 ≤30秒')
    for control in (height, style, speed, reverse):
        options.addWidget(control)
        mode.currentIndexChanged.connect(lambda i, widget=control: widget.setEnabled(i == 0))
    options.addStretch()

    def start_batch():
        paths = selected()
        if not paths:
            raise ValueError('请先导入并勾选视频')
        dest = folder('output')
        task = mode.currentData()
        message = f'{mode.currentText()} · {len(paths)} 个视频\n输出到 {dest or "各源文件旁的 output 文件夹"}'
        if task == 'render':
            message += ('\n每个视频独立导出完整片段，原声同步变速或倒放。'
                        '\n音频短则补静音，长则裁到画面末尾。已核对剪辑点并同意处理？')
        if QMessageBox.question(window, '确认批处理', message,
                                QMessageBox.Yes | QMessageBox.No, QMessageBox.No) != QMessageBox.Yes:
            return
        run(task, job=dict(command=task, paths=paths, output=dest, confirmed=True,
                           height=int(height.currentText()[:-1]), style=style.currentData(),
                           speed=speed.value(), reverse=reverse.isChecked(), allow_end_trim=True))

    button(options, '开始处理', start_batch).setObjectName('render')
    layout.addWidget(status)
    layout.addWidget(log, 1)
    window.resize(1020, 780)

    return window
